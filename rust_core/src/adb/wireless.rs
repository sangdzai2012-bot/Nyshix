//! ADB wireless pairing — PairingContext JNI.
//!
//! A faithful port of AOSP `pairing_auth/pairing_auth.cpp` on top of BoringSSL's
//! SPAKE25519 (`crypto/curve25519/spake25519.cc`):
//!
//!   1. SPAKE2 role alice (client) with the *fixed* M/N points from spake25519.cc
//!      (not hashed labels), identities `"adb pair client\0"` / `"adb pair server\0"`.
//!   2. password = pairing code ++ 64 bytes of TLS exported keying material.
//!   3. message key = SHA-512 over the length-prefixed transcript
//!      (my name, their name, my msg, their msg, DH point, password hash).
//!   4. AES-128-GCM key = HKDF-SHA256(message key, info = "adb pairing_auth aes-128-gcm key").
//!   5. 12-byte nonce = little-endian u64 counter in the first 8 bytes, rest zero,
//!      with independent encrypt/decrypt counters — same as `aes_128_gcm.cpp`.
//!
//! Kotlin still owns the TLS socket, the exporter, packet framing and the RSA key.

use crate::error::{NyshixError, NyshixResult};
use aes_gcm::{Aes128Gcm, KeyInit, aead::Aead};
use curve25519_dalek::constants::ED25519_BASEPOINT_POINT;
use curve25519_dalek::edwards::{CompressedEdwardsY, EdwardsPoint};
use curve25519_dalek::scalar::Scalar;
use hkdf::Hkdf;
use rand::rngs::OsRng;
use rand::RngCore;
use sha2::{Digest, Sha256, Sha512};

const HKDF_INFO: &[u8] = b"adb pairing_auth aes-128-gcm key";

/// `sizeof(kClientName)` in adb includes the trailing NUL.
const CLIENT_NAME: &[u8] = b"adb pair client\0";
const SERVER_NAME: &[u8] = b"adb pair server\0";

/// BoringSSL spake25519.cc, encoded M point.
const SPAKE2_M_ENCODED: [u8; 32] = [
    0x5a, 0xda, 0x7e, 0x4b, 0xf6, 0xdd, 0xd9, 0xad, 0xb6, 0x62, 0x6d, 0x32, 0x13, 0x1c, 0x6b, 0x5c,
    0x51, 0xa1, 0xe3, 0x47, 0xa3, 0x47, 0x8f, 0x53, 0xcf, 0xcf, 0x44, 0x1b, 0x88, 0xee, 0xd1, 0x2e,
];

/// BoringSSL spake25519.cc, encoded N point.
const SPAKE2_N_ENCODED: [u8; 32] = [
    0x10, 0xe3, 0xdf, 0x0a, 0xe3, 0x7d, 0x8e, 0x7a, 0x99, 0xb5, 0xfe, 0x74, 0xb4, 0x46, 0x72, 0x10,
    0x3d, 0xbd, 0xdc, 0xbd, 0x06, 0xaf, 0x68, 0x0d, 0x71, 0x32, 0x9a, 0x11, 0x69, 0x3b, 0xc7, 0x78,
];

fn fixed_point(encoded: &[u8; 32]) -> NyshixResult<EdwardsPoint> {
    CompressedEdwardsY::from_slice(encoded)
        .map_err(|_| NyshixError::WirelessPairingFailed("bad built-in SPAKE2 point".into()))?
        .decompress()
        .ok_or_else(|| NyshixError::WirelessPairingFailed("built-in SPAKE2 point off curve".into()))
}

/// Project a point onto the prime-order subgroup.
///
/// BoringSSL multiplies the password scalar by a value that is a multiple of the
/// cofactor, which kills the torsion component of the built-in M/N points; the mask
/// it uses is therefore `w * M'`, not `w * M`. curve25519-dalek has no unreduced
/// scalars, so the projection has to be done explicitly or both sides derive a
/// different shared point (and the PeerInfo AEAD fails).
fn prime_projection(point: &EdwardsPoint) -> EdwardsPoint {
    point.mul_by_cofactor() * Scalar::from(8u64).invert()
}

fn update_with_length_prefix(hasher: &mut Sha512, data: &[u8]) {
    hasher.update((data.len() as u64).to_le_bytes());
    hasher.update(data);
}

/// Holds the SPAKE2 state and, after `init_cipher`, the AES-128-GCM key + nonce counters.
pub struct PairingContextFull {
    x_scalar: Scalar,
    w_scalar: Scalar,
    our_msg: [u8; 32],
    password_hash: [u8; 64],
    cipher: Option<Aes128Gcm>,
    encrypt_counter: u64,
    decrypt_counter: u64,
}

impl PairingContextFull {
    /// `password` = pairing code bytes ++ 64 bytes of TLS exported keying material.
    pub fn new(password: &[u8]) -> NyshixResult<Self> {
        let password_hash: [u8; 64] = Sha512::digest(password).into();
        let w = Scalar::from_bytes_mod_order_wide(&password_hash);

        // BoringSSL reduces a 64-byte random value and multiplies it by the cofactor 8.
        let mut seed = [0u8; 64];
        OsRng.fill_bytes(&mut seed);
        let x = Scalar::from_bytes_mod_order_wide(&seed) * Scalar::from(8u64);

        let m = prime_projection(&fixed_point(&SPAKE2_M_ENCODED)?);
        let x_star = x * ED25519_BASEPOINT_POINT + w * m;

        Ok(Self {
            x_scalar: x,
            w_scalar: w,
            our_msg: x_star.compress().to_bytes(),
            password_hash,
            cipher: None,
            encrypt_counter: 0,
            decrypt_counter: 0,
        })
    }

    pub fn msg(&self) -> &[u8; 32] {
        &self.our_msg
    }

    /// Process the peer's SPAKE2 message and derive the AES-128-GCM session key.
    pub fn init_cipher(&mut self, their_msg: &[u8]) -> NyshixResult<()> {
        if their_msg.len() != 32 {
            return Err(NyshixError::WirelessPairingFailed(format!(
                "peer SPAKE2 msg must be 32 bytes, got {}",
                their_msg.len()
            )));
        }

        let peer_array: [u8; 32] = their_msg
            .try_into()
            .map_err(|_| NyshixError::WirelessPairingFailed("bad peer msg length".into()))?;
        let y_star = CompressedEdwardsY::from_slice(&peer_array)
            .map_err(|_| NyshixError::WirelessPairingFailed("bad peer point bytes".into()))?
            .decompress()
            .ok_or_else(|| NyshixError::WirelessPairingFailed("peer point not on curve".into()))?;

        let n = prime_projection(&fixed_point(&SPAKE2_N_ENCODED)?);
        let shared = self.x_scalar * (y_star - self.w_scalar * n);
        let shared_encoded = shared.compress().to_bytes();

        // BoringSSL SPAKE2_process_msg: SHA-512 over the length-prefixed transcript,
        // client order (my name, their name, my msg, their msg, DH, password hash).
        let mut hasher = Sha512::new();
        update_with_length_prefix(&mut hasher, CLIENT_NAME);
        update_with_length_prefix(&mut hasher, SERVER_NAME);
        update_with_length_prefix(&mut hasher, &self.our_msg);
        update_with_length_prefix(&mut hasher, their_msg);
        update_with_length_prefix(&mut hasher, &shared_encoded);
        update_with_length_prefix(&mut hasher, &self.password_hash);
        let key_material = hasher.finalize();

        let hkdf = Hkdf::<Sha256>::new(None, &key_material);
        let mut key = [0u8; 16];
        hkdf.expand(HKDF_INFO, &mut key)
            .map_err(|e| NyshixError::WirelessPairingFailed(format!("HKDF: {e}")))?;

        self.cipher = Some(
            Aes128Gcm::new_from_slice(&key)
                .map_err(|e| NyshixError::WirelessPairingFailed(format!("cipher init: {e}")))?,
        );
        Ok(())
    }

    pub fn encrypt(&mut self, plaintext: &[u8]) -> NyshixResult<Vec<u8>> {
        let cipher = self
            .cipher
            .as_ref()
            .ok_or_else(|| NyshixError::WirelessPairingFailed("cipher not ready".into()))?;
        let nonce = counter_nonce(self.encrypt_counter);
        self.encrypt_counter += 1;
        cipher
            .encrypt(&nonce.into(), plaintext)
            .map_err(|e| NyshixError::WirelessPairingFailed(format!("encrypt: {e}")))
    }

    pub fn decrypt(&mut self, ciphertext: &[u8]) -> NyshixResult<Vec<u8>> {
        let cipher = self
            .cipher
            .as_ref()
            .ok_or_else(|| NyshixError::WirelessPairingFailed("cipher not ready".into()))?;
        let nonce = counter_nonce(self.decrypt_counter);
        self.decrypt_counter += 1;
        cipher
            .decrypt(&nonce.into(), ciphertext)
            .map_err(|e| NyshixError::WirelessPairingFailed(format!("decrypt (wrong code?): {e}")))
    }
}

/// 12-byte nonce: little-endian u64 counter, then four zero bytes.
fn counter_nonce(counter: u64) -> [u8; 12] {
    let mut nonce = [0u8; 12];
    nonce[..8].copy_from_slice(&counter.to_le_bytes());
    nonce
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Minimal server-side (Bob) SPAKE2 counterpart matching BoringSSL spake25519.cc.
    fn server_exchange(password: &[u8], client_msg: &[u8]) -> ([u8; 32], Aes128Gcm) {
        let password_hash: [u8; 64] = Sha512::digest(password).into();
        let w = Scalar::from_bytes_mod_order_wide(&password_hash);
        let y = Scalar::from(13u64) * Scalar::from(8u64);
        let n = prime_projection(&fixed_point(&SPAKE2_N_ENCODED).unwrap());
        let y_star = y * ED25519_BASEPOINT_POINT + w * n;
        let server_msg = y_star.compress().to_bytes();

        let x_star = CompressedEdwardsY::from_slice(client_msg)
            .unwrap()
            .decompress()
            .unwrap();
        let m = prime_projection(&fixed_point(&SPAKE2_M_ENCODED).unwrap());
        let shared = y * (x_star - w * m);
        let shared_encoded = shared.compress().to_bytes();

        let mut hasher = Sha512::new();
        update_with_length_prefix(&mut hasher, CLIENT_NAME);
        update_with_length_prefix(&mut hasher, SERVER_NAME);
        update_with_length_prefix(&mut hasher, client_msg);
        update_with_length_prefix(&mut hasher, &server_msg);
        update_with_length_prefix(&mut hasher, &shared_encoded);
        update_with_length_prefix(&mut hasher, &password_hash);
        let key_material = hasher.finalize();

        let hkdf = Hkdf::<Sha256>::new(None, &key_material);
        let mut key = [0u8; 16];
        hkdf.expand(HKDF_INFO, &mut key).unwrap();
        (server_msg, Aes128Gcm::new_from_slice(&key).unwrap())
    }

    #[test]
    fn spake2_client_server_round_trip() {
        let password = b"123456\x01\x02\x03\x04";
        let mut client = PairingContextFull::new(password).unwrap();
        let (server_msg, server_cipher) = server_exchange(password, client.msg());
        client.init_cipher(&server_msg).unwrap();

        let plaintext = b"hello-peer-info";
        let ct = client.encrypt(plaintext).unwrap();
        let decrypted_by_server = server_cipher
            .decrypt(&counter_nonce(0).into(), ct.as_slice())
            .unwrap();
        assert_eq!(decrypted_by_server, plaintext);

        let reply_ct = server_cipher
            .encrypt(&counter_nonce(0).into(), b"server-ack".as_ref())
            .unwrap();
        assert_eq!(client.decrypt(&reply_ct).unwrap(), b"server-ack");
    }

    #[test]
    fn spake2_wrong_password_fails_decrypt() {
        let mut client = PairingContextFull::new(b"123456").unwrap();
        let (server_msg, server_cipher) = server_exchange(b"654321", client.msg());
        client.init_cipher(&server_msg).unwrap();

        let reply_ct = server_cipher
            .encrypt(&counter_nonce(0).into(), b"server-ack".as_ref())
            .unwrap();
        assert!(client.decrypt(&reply_ct).is_err());
    }
}
