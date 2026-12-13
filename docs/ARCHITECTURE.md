# Nyshix Architecture Specification

Nyshix is a next-generation Android system manager built with Rust and Kotlin/Jetpack Compose (the Flutter UI is legacy), designed to manage ADB and elevated system permissions via Binder IPC in the spirit of Shizuku, with enhanced automation, security, diagnostics, and modern Material 3 Expressive UI.

---

## 1. High-Level Architecture

The architecture consists of three core layers:

```
┌─────────────────────────────────────────────────────────────┐
│                    Flutter Presentation                     │
│    (Material 3 Expressive, Riverpod, Dynamic Color, GoRouter)│
└──────────────────────────────┬──────────────────────────────┘
                               │ MethodChannel & EventChannel
┌──────────────────────────────▼──────────────────────────────┐
│                    Android Native Bridge                    │
│   (Kotlin, Foreground Service, Binder Provider, Receivers)  │
└──────────────────────────────┬──────────────────────────────┘
                               │ JNI / C FFI
┌──────────────────────────────▼──────────────────────────────┐
│                          Rust Core                          │
│  (ADB Engine, Watchdog, Permission Store, Shell, Modules)   │
└─────────────────────────────────────────────────────────────┘
```

---

## 2. Core Subsystems

### 2.1. Rust Core (`rust_core/`)
- **ADB Transport Engine**: Handles TCP socket communication with the local ADB daemon and wireless debugging port.
- **Wireless Pairing**: Implements SPAKE2 pairing protocol for standalone on-device pairing on Android 11+.
- **Server Lifecycle Manager**: Manages server state machine: `Stopped` → `Starting` → `Running` → `Stopping` → `Error`.
- **Permission State Manager**: Manages granted, pending, denied, and revoked permissions per UID. Supports permanent and one-time grants with audit history.
- **Watchdog Engine**: Internal heartbeat monitor with exponential backoff algorithm to detect daemon hangs or binder deaths and auto-recover.
- **Command Security Filter**: Blocks dangerous commands (`rm -rf /`, raw disk partition writes) unless explicitly confirmed by the user.

### 2.2. Android Native Bridge (`android_bridge/` & `android/`)
- **NyshixForegroundService**: Keeps the daemon active in background on Android 8+ using a low-importance persistent notification.
- **NyshixBinderProvider**: ContentProvider compatible with Shizuku protocol (`moe.shizuku.manager.provider` and `com.nyshix.systemmanager.provider`), allowing third-party client apps to request and receive the Binder token.
- **RequestPermissionActivity**: Native confirmation dialog invoked when a client application requests permissions.
- **BootReceiver**: Handles `BOOT_COMPLETED` and `LOCKED_BOOT_COMPLETED` (Direct Boot) to launch the daemon when auto-start is enabled.

### 2.3. Flutter Presentation (`flutter_app/`)
- **Design System**: True Google Material 3 Expressive implementation with dynamic color, intentional shapes (up to 28dp radius), emphasized typography, and spring-based motion curves.
- **Dashboard**: Real-time server status card, quick actions, permissions overview, and hardware statistics.
- **Connection Center**: Multi-method setup (Wireless Debugging, USB Debugging, Root, Samsung System UID).
- **Permission Center**: Grouped lists, search, filtering, and detailed audit history.
- **App Manager**: Package inspector with AppOps support and system app toggles.
- **System Labs**: Interactive ADB shell terminal, display controls (DPI/resolution), power controls, and system diagnostics exporter.
- **Settings**: Grouped preferences for appearance, lifecycle, watchdog, security, and backup.
