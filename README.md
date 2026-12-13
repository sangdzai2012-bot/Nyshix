# Nyshix System Manager

A next-generation Android system manager built with **Rust** and **Kotlin/Jetpack Compose (Material 3 Expressive UI)**, designed to manage ADB and elevated system permissions via Binder IPC in the spirit of Shizuku, with enhanced automation, security, diagnostics, and modern Material 3 Expressive UI.

## Overview

Nyshix is the spiritual successor to the legacy Flutter app, package ID **`moe.shizuku.privileged.api`** (intentionally matches Shizuku so client apps see the Shizuku dependency as installed). The Kotlin namespace remains `com.nyshix.*`.

### Key Features

- **Material 3 Expressive UI** - Modern Compose-based dashboard with dynamic color, intentional shapes (up to 28dp radius), and spring-based motion curves
- **Shizuku/Dhizuku Stub Management** - Install and hide Shevery (`com.hamondev.shevery`) and Dhizuku (`com.rosan.dhizuku`) stubs from the launcher
- **Material 3 Loading Gate** - Preload screen while server state, permission data, and installed-app data are prepared with timeouts
- **Tab Pre-composition** - All 5 tabs (Home, Connection, Permissions, Apps, Labs) composed ahead of time behind the loading surface, eliminating first-visit jank
- **Background Native Init** - Rust core initialization guarded and backgrounded; no native init on main thread
- **Lazy Permissions** - Permissions/App Manager create their shared ViewModel only when opened
- **mDNS Only On Demand** - Network discovery starts only when Connection tab is visible, not during cold start
- **Onboarding Flow** - First-time setup with notification + battery optimization permissions

### Version

- **Version**: 1.0
- **Version Code**: 1
- **Package**: `moe.shizuku.privileged.api`
- **Release**: Signed with certificate `CN=Aether, OU=System, O=Aether, ...`

### Architecture

```
┌─────────────────────────────────────────────────────┐
│  Flutter Presentation (Legacy)                      │
│  (Material 3 Expressive, Riverpod, Riverpod)       │
├─────────────────────────────────────────────────────┤
│  MethodChannel & EventChannel                       │
├─────────────────────────────────────────────────────┤
│  Android Native Bridge                              │
│  (Kotlin, Foreground Service, Binder Provider)      │
├─────────────────────────────────────────────────────┤
│  Rust Core                                          │
│  (ADB Engine, Watchdog, Permission Store, Shell)    │
└─────────────────────────────────────────────────────┘
```

### Supported Platforms

- **Android 7.0+** (minSdk 24)
- **Android 11+** (for `pm hide` feature to hide stubs from launcher)
- **Device**: Tested on OPPO CPH2237 (1080×2400, density 480)

### Build Instructions

```bash
# Debug build
cd compose_app
./gradlew :app:assembleDebug

# Release build
./gradlew :app:assembleRelease

# Install on device via ADB
adb install -r app/build/outputs/apk/debug/app-debug.apk

# Or install release
adb install -r app/build/outputs/apk/release/app-release.apk
```

### Directory Structure

```
compose_app/
├── app/                  # Main Compose module
│   ├── build.gradle.kts  # Build config, version 1.0
│   └── src/              # Kotlin source
│
├── core/                 # Rust + Kotlin core
│   ├── build.gradle.kts
│   └── src/              # Rust + Kotlin source
│
├── dist/                 # Distribution APKs
│   ├── Nyshix-3.0.0-compose-debug.apk
│   └── Nyshix-3.0.0-compose-release.apk
│
└── docs/                 # Additional documentation
```

### Roadmap

- [x] Version 1.0 - Base release with stub management and loading gate
- [ ] Version 1.1 - Sui API integration
- [ ] Version 1.2 - Advanced diagnostics and system labs
- [ ] Version 2.0 - Multi-user support and profile owner management

### License

Nyshix is open source software. Details about licensing are in the `LICENSE` file.

### Contact

- GitHub: [@your-username](https://github.com/your-username)
- Issues: [GitHub Issues](https://github.com/your-username/nyshix/issues)