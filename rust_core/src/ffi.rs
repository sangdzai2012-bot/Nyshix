use std::ffi::{CStr, CString};
use std::os::raw::{c_char, c_int};
use crate::NyshixEngine;
use crate::server::state::StartMethod;

fn android_log(msg: &str) {
    #[cfg(target_os = "android")]
    {
        let tag = CString::new("NyshixRust").unwrap_or_default();
        let msg_c = CString::new(msg).unwrap_or_default();
        unsafe { __android_log_write(3, tag.as_ptr(), msg_c.as_ptr()); }
    }
    #[cfg(not(target_os = "android"))]
    let _ = msg;
}

#[cfg(target_os = "android")]
extern "C" {
    fn __android_log_write(prio: c_int, tag: *const c_char, text: *const c_char) -> c_int;
}

// ── C FFI ─────────────────────────────────────────────────────────────────────

#[no_mangle]
pub unsafe extern "C" fn nyshix_core_init(data_dir_ptr: *const c_char) -> *mut NyshixEngine {
    if data_dir_ptr.is_null() { return std::ptr::null_mut(); }
    let data_dir = match CStr::from_ptr(data_dir_ptr).to_str() {
        Ok(s) => s.to_string(), Err(_) => return std::ptr::null_mut(),
    };
    Box::into_raw(Box::new(NyshixEngine::new(data_dir)))
}

#[no_mangle]
pub unsafe extern "C" fn nyshix_core_free(p: *mut NyshixEngine) {
    if !p.is_null() { drop(Box::from_raw(p)); }
}

#[no_mangle]
pub unsafe extern "C" fn nyshix_string_free(s: *mut c_char) {
    if !s.is_null() { drop(CString::from_raw(s)); }
}

#[no_mangle]
pub unsafe extern "C" fn nyshix_server_get_status_json(p: *mut NyshixEngine) -> *mut c_char {
    if p.is_null() { return std::ptr::null_mut(); }
    let e = &*p;
    let info = e.rt.block_on(async { e.server_manager.read().await.get_info().await });
    match serde_json::to_string(&info) {
        Ok(j) => CString::new(j).map(|c| c.into_raw()).unwrap_or(std::ptr::null_mut()),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub unsafe extern "C" fn nyshix_server_start(
    p: *mut NyshixEngine, method_code: c_int, adb_port: c_int,
) -> c_int {
    if p.is_null() { return -1; }
    let e = &*p;
    let method = match method_code {
        0 => StartMethod::WirelessDebugging, 1 => StartMethod::UsbAdb,
        2 => StartMethod::Root, 3 => StartMethod::SamsungSystemUid,
        _ => StartMethod::WirelessDebugging,
    };
    let port: u16 = if adb_port > 0 && adb_port <= u16::MAX as c_int {
        adb_port as u16
    } else {
        0
    };
    if e.rt.block_on(async { e.server_manager.read().await.start(method, port).await }).is_ok() { 0 } else { -1 }
}

/// Report that the daemon published a live Binder. Promotes Starting -> Running.
#[no_mangle]
pub unsafe extern "C" fn nyshix_server_attached(
    p: *mut NyshixEngine, uid: u32, pid: u32,
    se_context_ptr: *const c_char, version_ptr: *const c_char,
) -> c_int {
    if p.is_null() { return -1; }
    let se_context = if se_context_ptr.is_null() { "unknown".to_string() }
                     else { CStr::from_ptr(se_context_ptr).to_string_lossy().into_owned() };
    let version = if version_ptr.is_null() { "2.0.0".to_string() }
                  else { CStr::from_ptr(version_ptr).to_string_lossy().into_owned() };
    let e = &*p;
    match e.rt.block_on(async {
        e.server_manager.read().await
            .on_server_attached(uid, pid, se_context, version).await
    }) {
        Ok(()) => 0,
        Err(_) => -1,
    }
}

#[no_mangle]
pub unsafe extern "C" fn nyshix_server_stop(p: *mut NyshixEngine) -> c_int {
    if p.is_null() { return -1; }
    let e = &*p;
    if e.rt.block_on(async { e.server_manager.read().await.stop().await }).is_ok() { 0 } else { -1 }
}

#[no_mangle]
pub unsafe extern "C" fn nyshix_permission_check(p: *mut NyshixEngine, uid: u32) -> c_int {
    if p.is_null() { return 0; }
    let e = &*p;
    if e.rt.block_on(async { e.permission_manager.read().await.is_uid_allowed(uid).await }) { 1 } else { 0 }
}

#[no_mangle]
pub unsafe extern "C" fn nyshix_permission_grant(
    p: *mut NyshixEngine, uid: u32,
    pkg_ptr: *const c_char, name_ptr: *const c_char, onetime: c_int,
) -> c_int {
    if p.is_null() || pkg_ptr.is_null() { return -1; }
    let pkg = match CStr::from_ptr(pkg_ptr).to_str() { Ok(s) => s.to_string(), Err(_) => return -1 };
    let name = if name_ptr.is_null() { pkg.clone() }
               else { CStr::from_ptr(name_ptr).to_str().unwrap_or(&pkg).to_string() };
    let e = &*p;
    if e.rt.block_on(async { e.permission_manager.read().await.grant_permission(uid, pkg, name, onetime != 0).await }).is_ok() { 0 } else { -1 }
}

#[no_mangle]
pub unsafe extern "C" fn nyshix_permission_revoke(p: *mut NyshixEngine, uid: u32) -> c_int {
    if p.is_null() { return -1; }
    let e = &*p;
    if e.rt.block_on(async { e.permission_manager.read().await.revoke_permission(uid).await }).is_ok() { 0 } else { -1 }
}

#[no_mangle]
pub unsafe extern "C" fn nyshix_permission_get_all_json(p: *mut NyshixEngine) -> *mut c_char {
    if p.is_null() { return std::ptr::null_mut(); }
    let e = &*p;
    let records = e.rt.block_on(async { e.permission_manager.read().await.get_all_records().await });
    match serde_json::to_string(&records) {
        Ok(j) => CString::new(j).map(|c| c.into_raw()).unwrap_or(std::ptr::null_mut()),
        Err(_) => std::ptr::null_mut(),
    }
}

// ── JNI exports (NyshixNative) ────────────────────────────────────────────────

use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::{jint, jlong, jstring};

fn string_to_jstring(env: &mut JNIEnv, value: String) -> jstring {
    match env.new_string(value) { Ok(s) => s.into_raw(), Err(_) => std::ptr::null_mut() }
}
fn jstring_to_string(env: &mut JNIEnv, value: &JString) -> Option<String> {
    match env.get_string(value) { Ok(s) => Some(s.into()), Err(_) => None }
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativeInitCore(
    mut env: JNIEnv, _class: JClass, data_dir_jstr: JString,
) -> jlong {
    let data_dir: String = match env.get_string(&data_dir_jstr) { Ok(s) => s.into(), Err(_) => return 0 };
    Box::into_raw(Box::new(NyshixEngine::new(data_dir))) as jlong
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativeFreeCore(
    _env: JNIEnv, _class: JClass, ptr: jlong,
) {
    if ptr != 0 { drop(Box::from_raw(ptr as *mut NyshixEngine)); }
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativeServerStart(
    _env: JNIEnv, _class: JClass, ptr: jlong, method: jint, adb_port: jint,
) -> jint {
    if ptr == 0 { return -1; }
    nyshix_server_start(ptr as *mut NyshixEngine, method as c_int, adb_port as c_int) as jint
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativeServerAttached(
    mut env: JNIEnv, _class: JClass, ptr: jlong, uid: jint, pid: jint,
    se_context_j: JString, version_j: JString,
) -> jint {
    if ptr == 0 { return -1; }
    let se_context = jstring_to_string(&mut env, &se_context_j)
        .unwrap_or_else(|| "unknown".to_string());
    let version = jstring_to_string(&mut env, &version_j)
        .unwrap_or_else(|| "2.0.0".to_string());
    let se_c = CString::new(se_context).unwrap_or_default();
    let ver_c = CString::new(version).unwrap_or_default();
    nyshix_server_attached(
        ptr as *mut NyshixEngine, uid as u32, pid as u32,
        se_c.as_ptr(), ver_c.as_ptr(),
    ) as jint
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativeServerStop(
    _env: JNIEnv, _class: JClass, ptr: jlong,
) -> jint {
    if ptr == 0 { return -1; }
    nyshix_server_stop(ptr as *mut NyshixEngine) as jint
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativePermissionCheck(
    _env: JNIEnv, _class: JClass, ptr: jlong, uid: jint,
) -> jint {
    if ptr == 0 { return 0; }
    nyshix_permission_check(ptr as *mut NyshixEngine, uid as u32) as jint
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativePermissionGrant(
    mut env: JNIEnv, _class: JClass, ptr: jlong, uid: jint,
    pkg_j: JString, name_j: JString, onetime: jint,
) -> jint {
    if ptr == 0 { return -1; }
    let pkg = match jstring_to_string(&mut env, &pkg_j) { Some(s) => s, None => return -1 };
    let name = jstring_to_string(&mut env, &name_j).unwrap_or_else(|| pkg.clone());
    let e = &*(ptr as *mut NyshixEngine);
    if e.rt.block_on(async { e.permission_manager.read().await.grant_permission(uid as u32, pkg, name, onetime != 0).await }).is_ok() { 0 } else { -1 }
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativePermissionDeny(
    mut env: JNIEnv, _class: JClass, ptr: jlong, uid: jint,
    pkg_j: JString, name_j: JString,
) -> jint {
    if ptr == 0 { return -1; }
    let pkg = match jstring_to_string(&mut env, &pkg_j) { Some(s) => s, None => return -1 };
    let name = jstring_to_string(&mut env, &name_j).unwrap_or_else(|| pkg.clone());
    let e = &*(ptr as *mut NyshixEngine);
    if e.rt.block_on(async { e.permission_manager.read().await.deny_permission(uid as u32, pkg, name).await }).is_ok() { 0 } else { -1 }
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativePermissionRevoke(
    _env: JNIEnv, _class: JClass, ptr: jlong, uid: jint,
) -> jint {
    if ptr == 0 { return -1; }
    nyshix_permission_revoke(ptr as *mut NyshixEngine, uid as u32) as jint
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativePermissionGetAll(
    mut env: JNIEnv, _class: JClass, ptr: jlong,
) -> jstring {
    if ptr == 0 { return string_to_jstring(&mut env, "[]".to_string()); }
    let raw = nyshix_permission_get_all_json(ptr as *mut NyshixEngine);
    if raw.is_null() { return string_to_jstring(&mut env, "[]".to_string()); }
    let value = unsafe { CStr::from_ptr(raw).to_string_lossy().into_owned() };
    nyshix_string_free(raw);
    string_to_jstring(&mut env, value)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativeServerGetStatus(
    mut env: JNIEnv, _class: JClass, ptr: jlong,
) -> jstring {
    if ptr == 0 { return string_to_jstring(&mut env, "{}".to_string()); }
    let e = &*(ptr as *mut NyshixEngine);
    let json = e.rt.block_on(async { e.server_manager.read().await.status_json().await });
    string_to_jstring(&mut env, json)
}

// ── Shizuku server policy (JNI) ───────────────────────────────────────────────
// The privileged Binder lives in the shell starter; these exports are the decisions it
// asks the app for, and they are backed by the same permission store as the Nyshix UI.

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativeShizukuIsAllowed(
    _env: JNIEnv, _class: JClass, ptr: jlong, uid: jint,
) -> jint {
    if ptr == 0 { return 0; }
    let e = &*(ptr as *mut NyshixEngine);
    let allowed = e.rt.block_on(async {
        e.permission_manager.read().await.is_uid_allowed(uid as u32).await
    });
    if allowed { 1 } else { 0 }
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativeShizukuAttach(
    mut env: JNIEnv, _class: JClass, ptr: jlong, uid: jint, pid: jint,
    pkg_j: JString, api_version: jint,
) -> jint {
    if ptr == 0 { return 0; }
    let package = jstring_to_string(&mut env, &pkg_j).unwrap_or_default();
    let e = &*(ptr as *mut NyshixEngine);
    let allowed = e.rt.block_on(async {
        let allowed = e.permission_manager.read().await.is_uid_allowed(uid as u32).await;
        e.shizuku.write().await.attach(uid as u32, pid as u32, package, api_version, allowed);
        allowed
    });
    if allowed { 1 } else { 0 }
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativeShizukuRequestPermission(
    mut env: JNIEnv, _class: JClass, ptr: jlong, uid: jint, pid: jint,
    pkg_j: JString, request_code: jint,
) -> jint {
    if ptr == 0 { return -1; }
    let package = jstring_to_string(&mut env, &pkg_j).unwrap_or_default();
    let e = &*(ptr as *mut NyshixEngine);
    e.rt.block_on(async {
        e.shizuku.write().await.request(uid as u32, pid as u32, package, request_code);
    });
    0
}

/// Apply a user decision and return the attached clients as JSON, so the starter can push
/// `bindApplication` / `dispatchRequestPermissionResult` to each of them.
#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativeShizukuResolvePermission(
    mut env: JNIEnv, _class: JClass, ptr: jlong, uid: jint, request_code: jint, granted: jint,
) -> jstring {
    if ptr == 0 { return string_to_jstring(&mut env, "[]".to_string()); }
    let e = &*(ptr as *mut NyshixEngine);
    let clients = e.rt.block_on(async {
        e.shizuku.write().await.resolve(uid as u32, request_code, granted != 0)
    });
    let json = serde_json::to_string(&clients).unwrap_or_else(|_| "[]".to_string());
    string_to_jstring(&mut env, json)
}

/// Update cached decisions after a grant/revoke made in the Nyshix UI (no request code).
#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativeShizukuSetAllowed(
    mut env: JNIEnv, _class: JClass, ptr: jlong, uid: jint, granted: jint,
) -> jstring {
    if ptr == 0 { return string_to_jstring(&mut env, "[]".to_string()); }
    let e = &*(ptr as *mut NyshixEngine);
    let clients = e.rt.block_on(async {
        e.shizuku.write().await.set_allowed(uid as u32, granted != 0)
    });
    let json = serde_json::to_string(&clients).unwrap_or_else(|_| "[]".to_string());
    string_to_jstring(&mut env, json)
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_NyshixNative_nativeShizukuClients(
    mut env: JNIEnv, _class: JClass, ptr: jlong,
) -> jstring {
    if ptr == 0 { return string_to_jstring(&mut env, "[]".to_string()); }
    let e = &*(ptr as *mut NyshixEngine);
    let clients = e.rt.block_on(async { e.shizuku.read().await.clients() });
    let json = serde_json::to_string(&clients).unwrap_or_else(|_| "[]".to_string());
    string_to_jstring(&mut env, json)
}

// nativePairWireless no longer needed — Kotlin AdbPairingClient handles pairing directly.

// ── PairingContext JNI  (mirrors Shizuku's adb_pairing.cpp) ──────────────────
// Java class: com.nyshix.app.native_bridge.PairingContext

use crate::adb::wireless::PairingContextFull;
use jni::sys::jbyteArray;

unsafe fn vec_to_jbytearray(env: &mut JNIEnv, data: &[u8]) -> jbyteArray {
    match env.new_byte_array(data.len() as i32) {
        Ok(arr) => {
            let i8s = std::slice::from_raw_parts(data.as_ptr() as *const i8, data.len());
            let _ = env.set_byte_array_region(&arr, 0, i8s);
            arr.into_raw()
        }
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_PairingContext_nativeConstructor(
    env: JNIEnv, _class: JClass,
    _is_client: jni::sys::jboolean,
    password_j: jni::objects::JByteArray,
) -> jlong {
    let password = match env.convert_byte_array(&password_j) {
        Ok(b) => b,
        Err(_) => { android_log("PairingContext: bad password"); return 0; }
    };
    android_log(&format!("PairingContext::new password_len={}", password.len()));
    match PairingContextFull::new(&password) {
        Ok(ctx) => { android_log("PairingContext::new OK"); Box::into_raw(Box::new(ctx)) as jlong }
        Err(e)  => { android_log(&format!("PairingContext::new FAIL: {e}")); 0 }
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_PairingContext_nativeMsg(
    mut env: JNIEnv, _class: JClass, ptr: jlong,
) -> jbyteArray {
    if ptr == 0 { return std::ptr::null_mut(); }
    let ctx = &*(ptr as *mut PairingContextFull);
    vec_to_jbytearray(&mut env, ctx.msg())
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_PairingContext_nativeInitCipher(
    env: JNIEnv, _class: JClass, ptr: jlong,
    their_msg_j: jni::objects::JByteArray,
) -> jni::sys::jboolean {
    if ptr == 0 { return 0; }
    let their_msg = match env.convert_byte_array(&their_msg_j) {
        Ok(b) => b,
        Err(_) => { android_log("nativeInitCipher: bad array"); return 0; }
    };
    android_log(&format!("nativeInitCipher: len={}", their_msg.len()));
    let ctx = &mut *(ptr as *mut PairingContextFull);
    match ctx.init_cipher(&their_msg) {
        Ok(()) => { android_log("nativeInitCipher: OK"); 1 }
        Err(e) => { android_log(&format!("nativeInitCipher FAIL: {e}")); 0 }
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_PairingContext_nativeEncrypt(
    mut env: JNIEnv, _class: JClass, ptr: jlong,
    plaintext_j: jni::objects::JByteArray,
) -> jbyteArray {
    if ptr == 0 { return std::ptr::null_mut(); }
    let pt = match env.convert_byte_array(&plaintext_j) { Ok(b) => b, Err(_) => return std::ptr::null_mut() };
    let ctx = &mut *(ptr as *mut PairingContextFull);
    match ctx.encrypt(&pt) {
        Ok(ct) => { android_log(&format!("nativeEncrypt: len={}", ct.len())); vec_to_jbytearray(&mut env, &ct) }
        Err(e) => { android_log(&format!("nativeEncrypt FAIL: {e}")); std::ptr::null_mut() }
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_PairingContext_nativeDecrypt(
    mut env: JNIEnv, _class: JClass, ptr: jlong,
    ciphertext_j: jni::objects::JByteArray,
) -> jbyteArray {
    if ptr == 0 { return std::ptr::null_mut(); }
    let ct = match env.convert_byte_array(&ciphertext_j) { Ok(b) => b, Err(_) => return std::ptr::null_mut() };
    let ctx = &mut *(ptr as *mut PairingContextFull);
    match ctx.decrypt(&ct) {
        Ok(pt) => { android_log(&format!("nativeDecrypt: len={}", pt.len())); vec_to_jbytearray(&mut env, &pt) }
        Err(e) => { android_log(&format!("nativeDecrypt FAIL: {e}")); std::ptr::null_mut() }
    }
}

#[no_mangle]
pub unsafe extern "system" fn Java_com_nyshix_app_native_1bridge_PairingContext_nativeDestroy(
    _env: JNIEnv, _class: JClass, ptr: jlong,
) {
    if ptr != 0 {
        drop(Box::from_raw(ptr as *mut PairingContextFull));
        android_log("PairingContext destroyed");
    }
}
