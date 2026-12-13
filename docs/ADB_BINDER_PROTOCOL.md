# Nyshix ADB & Binder IPC Protocol Specification

Nyshix uses Android's native Binder IPC mechanism to provide third-party applications with elevated privileges without requiring root or repeated slow `su` / `adb shell` process spawns.

---

## 1. Server Bootstrap Architecture

Unlike normal Android apps initialized by Zygote, the Nyshix Server is bootstrapped through elevated processes:

1. **ADB Shell Transport (UID 2000)**:
   - Started via `app_process` command:
     ```sh
     CLASSPATH=/data/local/tmp/nyshix_starter.dex app_process /system/bin --nice-name=nyshix_server com.aether.systemmanager.starter.ServiceStarter &
     ```
2. **Root Transport (UID 0)**:
   - Started via `su`:
     ```sh
     su -c 'CLASSPATH=/data/local/tmp/nyshix_starter.dex app_process /system/bin --nice-name=nyshix_server com.aether.systemmanager.starter.ServiceStarter &'
     ```
3. **Samsung System UID Transport (UID 1000)**:
   - Initiated via `com.samsung.fotaagent.ACTION_START_UPDATE`.

---

## 2. Binder Token Distribution

1. The daemon process registers its `IBinder` proxy.
2. The `NyshixBinderProvider` (or compatible `moe.shizuku.manager.provider`) answers `call("getBinder")` with `Bundle` containing the binder token.
3. Client apps receive the Binder via `Shizuku.addBinderReceivedListener` or direct content provider query.

---

## 3. Security & Validation Handshake

```
Client App                   Nyshix Server (UID 2000 / 0)       Nyshix Manager UI
    │                                     │                              │
    │── 1. attachApplication(args) ──────>│                              │
    │                                     │── 2. Check UID in Store ────>│
    │                                     │   (If not granted):          │
    │                                     │   Show Permission Dialog ───>│
    │                                     │                              │
    │                                     │<── 3. Decision (Allow/Deny) ─│
    │<── 4. bindApplication(reply) ───────│                              │
    │                                     │                              │
    │── 5. transactRemote(code, parcel) ─>│                              │
    │      (Executes elevated sys API)    │                              │
```

- Every incoming transaction verifies `Binder.getCallingUid()` and `Binder.getCallingPid()`.
- Client package name is cross-referenced against `PackageManager.getPackagesForUid(callingUid)`.
