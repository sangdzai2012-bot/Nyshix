# Nyshix

<table>
  <tr>
    <td width="190" align="center" valign="middle">
      <img src="screenshots/logo.png" width="168" height="168" alt="Nyshix logo">
    </td>
    <td valign="middle">
      Android system manager in the spirit of Shizuku. It gives shell-level power to other apps through Binder IPC. The app uses a <b>Rust</b> core and a <b>Kotlin / Jetpack Compose (Material 3 Expressive)</b> user interface.
      <br><br>
      <a href="https://github.com/sangdzai2012-bot/Nyshix/stargazers"><img src="https://img.shields.io/github/stars/sangdzai2012-bot/Nyshix?style=flat-square&label=STARS&labelColor=4a4a4a&color=d9b600" alt="Stars"></a>
      <a href="https://github.com/sangdzai2012-bot/Nyshix/forks"><img src="https://img.shields.io/github/forks/sangdzai2012-bot/Nyshix?style=flat-square&label=FORKS&labelColor=4a4a4a&color=e8663a" alt="Forks"></a>
      <a href="https://github.com/sangdzai2012-bot/Nyshix/releases"><img src="https://img.shields.io/github/downloads/sangdzai2012-bot/Nyshix/total?style=flat-square&label=DOWNLOADS&labelColor=4a4a4a&color=6aa800" alt="Downloads"></a>
      <br>
      <img src="https://img.shields.io/badge/BUILD-PASSING-3fb950?style=flat-square&labelColor=4a4a4a" alt="Build">
      <a href="https://github.com/sangdzai2012-bot/Nyshix/releases"><img src="https://img.shields.io/badge/VERSION-1.1.2-1f6feb?style=flat-square&labelColor=4a4a4a" alt="Version"></a>
      <img src="https://img.shields.io/badge/ANDROID-7.0%2B-3ddc84?style=flat-square&labelColor=4a4a4a" alt="Android">
    </td>
  </tr>
</table>

Nyshix installs as `moe.shizuku.privileged.api`, the same package ID as Shizuku. Other apps then see the Shizuku dependency as installed and can request shell permission. The Kotlin namespace stays `com.nyshix.*`.

## Screenshots

| | |
|:--:|:--:|
| ![Screenshot](screenshots/screen-02.jpg) | ![Screenshot](screenshots/screen-03.jpg) |
| ![Screenshot](screenshots/screen-04.jpg) | ![Screenshot](screenshots/screen-05.jpg) |
| ![Screenshot](screenshots/screen-06.jpg) | ![Screenshot](screenshots/screen-07.jpg) |

## Features

- **Material 3 Expressive UI**: dynamic color, rounded shapes up to 28dp, spring motion.
- **Two languages**: Vietnamese and English, switched in Settings. No app restart needed.
- **Wireless debugging**: pair with a 6-digit code, or connect with host and port.
- **Stub management**: install the Shevery stub (`com.hamondev.shevery`) from a copy bundled in the APK. Nyshix installs it through the shell channel, and falls back to the system installer when that fails.
- **Permission manager**: grant, revoke and inspect the Shizuku permission of each app.
- **App manager**: see all installed apps with package name and UID. Force-stop an app, freeze it, clear its data, uninstall it through the paired ADB connection, and on Android 11 or newer hide it and unhide it.
- **System tools**: ADB shell terminal with command history, system diagnostics (CPU, RAM, pins, kernel, SELinux), display density (DPI), advanced power menu (reboot, recovery, bootloader), AppOps.
- **Watchdog**: checks the server every 15 seconds, restarts it with backoff (20 s, 40 s, 80 s, 120 s), stops after 3 failed restarts and sends one notification.
- **Update check**: the app compares the installed version with the latest GitHub release each time it starts. A small line under the title bar appears when a newer release exists; tap it to download and install the new APK in the app, with no browser. Settings has a row to check again by hand.
- **Loading gate**: a preload screen stays until server state, permissions and installed apps are ready.
- **Rust core**: ADB engine, wireless pairing crypto and the permission store are written in Rust and called from Kotlin over JNI.
- **Responsive layout**: bottom navigation bar on phones, navigation rail on wide screens (600dp wide and 480dp tall or more).

## Requirements

- Android 7.0 or newer (minSdk 24).
- Android 11 or newer to hide an app.
- Wireless debugging, a USB ADB connection, or root to start the server.
- Tested on OPPO CPH2237 (1080×2400, density 480).

## Build

### Requirements

- JDK 17 (the build uses `sourceCompatibility 17`)
- Android SDK with platform 37 and build-tools (set `ANDROID_HOME`, or add `sdk.dir` to `compose_app/local.properties`)
- Gradle 9.8.2: the wrapper downloads it, no separate install
- No Rust toolchain needed. The native libraries are already in `compose_app/core/src/main/jniLibs/`

### Debug APK

```bash
cd compose_app
./gradlew :app:assembleDebug
```

Output: `compose_app/app/build/outputs/apk/debug/app-debug.apk`

Install it:

```bash
adb install -r compose_app/app/build/outputs/apk/debug/app-debug.apk
```

### Release APK

The release build is signed when `compose_app/nyshix-release.jks` exists and these
variables are set:

| Variable | Value |
| --- | --- |
| `NYSHIX_KEYSTORE_PASSWORD` | keystore password |
| `NYSHIX_KEY_ALIAS` | key alias, `aether` in the bundled keystore |
| `NYSHIX_KEY_PASSWORD` | key password |

```bash
cd compose_app
export NYSHIX_KEYSTORE_PASSWORD="your-keystore-password"
export NYSHIX_KEY_ALIAS="aether"
export NYSHIX_KEY_PASSWORD="your-key-password"
./gradlew :app:assembleRelease
```

Output: `compose_app/app/build/outputs/apk/release/app-release.apk`

If the keystore file is missing, the release build falls back to the debug key.
Do not publish an APK signed with the debug key.

### Release on GitHub

Push a tag that starts with `v`. The workflow `.github/workflows/release.yml`
builds the APK, signs it with the keystore in the repository secrets, and attaches
it to the GitHub Release.

```bash
git tag v1.1.1
git push origin v1.1.1
```

Repository secrets: `KEYSTORE_BASE64` (the `.jks` file encoded with
`base64 -w0 nyshix-release.jks`), `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

## Architecture

```
┌─────────────────────────────────────────────────────┐
│  Presentation                                       │
│  Jetpack Compose, Material 3 Expressive             │
├─────────────────────────────────────────────────────┤
│  Android native bridge                              │
│  Kotlin, foreground service, Binder provider        │
├─────────────────────────────────────────────────────┤
│  Rust core                                          │
│  ADB engine, watchdog, permission store, shell      │
└─────────────────────────────────────────────────────┘
```

### What runs in Rust

Most of the system work used to sit in Kotlin. It now lives in Rust
(`rust_core/`) and ships as `libnyshix_core.so`. Kotlin keeps the UI, the
foreground service, the Binder provider and the server starter. It reaches the
library through `NyshixNative` (`System.loadLibrary("nyshix_core")`) and a small
set of JNI calls.

| Part | Where | Replaces |
| --- | --- | --- |
| ADB client, protocol and shell calls | `adb/client.rs`, `adb/protocol.rs` | Kotlin ADB socket code |
| Wireless debugging and TLS identity | `adb/wireless.rs` | Kotlin pairing code |
| Pairing crypto: SPAKE2 over curve25519, HKDF, AES-GCM | `shizuku/` plus the JNI bridge | Kotlin crypto calls |
| Permission policy: grant, deny, revoke, one-time grant, persistence | `permission/` | Kotlin permission map |
| Server lifecycle and status JSON | `server/` | Kotlin server state |
| Watchdog, shell executor, diagnostics, automation, module manager | `watchdog/`, `shell/`, `diagnostics/`, `automation/`, `module_mgr/` | Kotlin helpers |

The whole engine runs on one shared Tokio runtime, so JNI calls do not start a
new runtime each time. Rebuild the library only after you change `rust_core/src/`.
The complete steps are in [Build](#build).

## Directory layout

```
compose_app/
├── app/                  # UI module (Compose screens, view models)
├── core/                 # Kotlin services, settings store, Rust bridge
└── dist/                 # Built APKs

rust_core/                # Rust engine: ADB, pairing crypto, permissions, watchdog
screenshots/              # App screenshots
```

## Credits

Nyshix follows the design of [Shizuku](https://github.com/RikkaApps/Shizuku) by RikkaApps and [Shevery](https://github.com/HmnDev-Tech/shevery). The package ID is the same on purpose, so client apps accept Nyshix as a Shizuku provider.

## License

The license is in the `LICENSE` file.
