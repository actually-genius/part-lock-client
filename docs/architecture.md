# PartLock Android Backend Migration: Architecture Specification
**Author:** Lead Architect (`lead`)  
**Status:** APPROVED & ACTIVE  
**Targets:** `client-android`, `controller-android`, `rust/` workspace, `server` (Untouched)  

---

## 1. Executive Summary & Migration Goals

PartLock is transitioning its Android backend business logic, cryptographic operations, state management, and network communication from Kotlin to high-performance, memory-safe Rust.

### Core Tenets
1. **Zero Server Modifications**: The existing Node.js server (`server/server.js`, `server/store.js`) is frozen and authoritative. All REST APIs, WebSocket protocols, JSON structures, and cryptographic handshakes must be 100% byte-and-contract compatible.
2. **Clear Separation of Concerns**:
   - **Android UI & OS Integrations**: Remain strictly in **Kotlin** (Jetpack Compose UI, Themes, Activities, Foreground Services, BroadcastReceivers, Xiaomi/MIUI battery optimizations, VpnHelper).
   - **Backend Engine, State, Cryptography & Networking**: Migrate to **Rust** in the `rust/` workspace (`rust/common`, `rust/controller`, `rust/client`).
3. **Cross-Platform Host & Target Parity**: The native libraries must build for all required Android ABIs (`aarch64-linux-android`, `armv7-linux-androideabi`, `x86_64-linux-android`) AND build for the Linux host (`x86_64-unknown-linux-gnu`) so that JVM `./gradlew test` suites execute cleanly on development/CI machines.

---

## 2. Component Migration Classification

| Component / Layer | Language | Location | Migration Responsibility |
|---|---|---|---|
| **Compose UI & Themes** | Kotlin | `*/ui/**` | **REMAINS KOTLIN**. `MainActivity`, `FocusLockActivity`, Liquid Glass theme, screens, components, dialogs. |
| **Android OS Lifecycle & Hooks** | Kotlin | `*/service/*`, `*/receiver/*`, `*/utils/*` | **REMAINS KOTLIN**. `FocusEnforcementService`, `BootReceiver`, `PackageChangeReceiver`, `XiaomiHelper`, `VpnHelper`, `AppScanner`, `EmergencyHelper`. |
| **Common Protocol & Cryptography** | Rust | `rust/common/` | **MIGRATES TO RUST**. AES-256-GCM encryption/decryption, NIST P-256 ECDSA verification/signing, Canonical JSON serialization, shared REST/WS data models. |
| **Controller Backend Engine** | Rust | `rust/controller/` | **MIGRATES TO RUST**. REST client, WebSocket client, account state management, device pairing flow, command signing (Lock/Unlock/Policy), inventory decryption. |
| **Client Backend Engine** | Rust | `rust/client/` | **MIGRATES TO RUST**. REST client, WebSocket client, pairing initiation, token management, app inventory hashing (SHA-256) & AES-GCM encryption, 72h failsafe clamping, policy enforcement. |
| **JNI / FFI Bridge** | Rust & Kotlin | `rust/*/src/jni.rs` & `*/bridge/` | **NEW COMPONENT**. Exposes native Rust functions to Kotlin via `jni` crate and Java/Kotlin native declarations (`System.loadLibrary`). |

---

## 3. Rust Workspace Topology (`rust/`)

```
rust/
├── Cargo.toml                  # Workspace root manifest
├── common/                     # Common protocol, cryptography, JSON models
│   ├── Cargo.toml
│   └── src/
│       ├── lib.rs
│       ├── crypto.rs           # AES-256-GCM, SHA-256, P-256 ECDSA, Canonical JSON
│       ├── models.rs           # Serde models for Device, Policy, LockState, Apps, Alerts
│       ├── protocol.rs         # WebSocket envelope types & message parsers
│       └── error.rs            # Common typed Result and Error definitions
├── controller/                 # Controller native engine & JNI bridge
│   ├── Cargo.toml              # crate-type = ["cdylib", "rlib"]
│   └── src/
│       ├── lib.rs
│       ├── api_client.rs       # HTTP client for /api/pair/confirm, /api/devices, etc.
│       ├── ws_client.rs        # WebSocket connection & event loop (/ws)
│       ├── account_store.rs    # Multi-account state & key persistence abstraction
│       ├── sync_engine.rs      # Periodic & debounced state polling
│       └── jni_bridge.rs       # JNI exports for Controller Android
└── client/                     # Client native engine & JNI bridge
    ├── Cargo.toml              # crate-type = ["cdylib", "rlib"]
    └── src/
        ├── lib.rs
        ├── api_client.rs       # HTTP client for /api/pair/init, /api/devices/:id/apps, etc.
        ├── ws_client.rs        # WebSocket connection & event loop (/ws)
        ├── token_store.rs      # ClientToken & controller auth tokens state
        ├── sync_engine.rs      # Inventory SHA-256 hashing & change detection
        ├── failsafe.rs         # 72-hour lock clamping & policy checks
        └── jni_bridge.rs       # JNI exports for Client Android
```

### Dependencies Standard
- Serialization: `serde = { version = "1.0", features = ["derive"] }`, `serde_json = "1.0"`
- Cryptography: `aes-gcm = "0.10"`, `sha2 = "0.10"`, `p256 = { version = "0.13", features = ["ecdsa", "pkcs8", "std"] }`, `base64 = "0.22"`
- Networking: `ureq = { version = "2.10", features = ["json", "tls"] }` or `reqwest` (blocking/async according to thread model), `tungstenite` or `tokio-tungstenite` for WebSockets.
- JNI: `jni = { version = "0.21", default-features = false }`

---

## 4. Cryptographic & Protocol Invariants

### 1. Canonical JSON Serialization
The Node.js server verifies ECDSA P-256 signatures over canonicalized JSON strings:
- Keys must be sorted alphabetically in ASCII order at each nested level.
- The `signature` property is excluded from canonicalization.
- No extra whitespace between tokens (`:` and `,`).
- Escaped characters: `\`, `"`, `\n`, `\r`, `\t`.
The Rust `common::crypto::canonicalize_json` module must match this deterministic behavior identically.

### 2. NIST P-256 ECDSA Key Pairs & Signatures
- Controller signs commands (`LOCK_DEVICE`, `UNLOCK_DEVICE`, `UPDATE_POLICY`) using SHA256withECDSA.
- Signatures are DER-encoded ASN.1, then Base64-encoded.
- Public keys are exported as SPKI DER in Base64 (`MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE...`).
- Private keys are stored as PKCS#8 DER in Base64 (`MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQg...`).

### 3. AES-256-GCM App Inventory Encryption
- Key derivation: `SHA-256(authToken)` -> 32-byte AES key.
- IV: 12-byte cryptographically secure random bytes, Base64-encoded.
- Ciphertext: AES-GCM ciphertext bytes, Base64-encoded.
- Authentication Tag: 16-byte (128-bit) tag, Base64-encoded.
- Payload envelope:
  ```json
  {
    "e2e": true,
    "iv": "<base64_12_bytes>",
    "ciphertext": "<base64_ciphertext>",
    "tag": "<base64_16_bytes>"
  }
  ```

### 4. 72-Hour Failsafe Clamp
Any lock request with duration exceeding `3 * 24 * 60 * 60 * 1000` ms (72 hours) is clamped to `now + 72 hours`. This invariant is strictly verified by both client failsafe logic and the authoritative server.

---

## 5. JNI / Native Bridge Architecture

### Dynamic Library Loading
- Client: `System.loadLibrary("partlock_client")`
- Controller: `System.loadLibrary("partlock_controller")`

### Native Interface Contracts

#### Client Bridge: `com.partlock.client.bridge.NativeClientBridge`
- `nativeInit(storageDir: String, serverUrl: String, deviceId: String): Long` (returns native context handle)
- `nativeTestConnection(serverUrl: String): Long` (returns latency ms or negative on failure)
- `nativeInitPairing(): String` (returns JSON `{ success, pairingCode, clientToken, expiresIn }`)
- `nativeEncryptAppInventory(authToken: String, appsJson: String): String` (returns `{ e2e: true, iv, ciphertext, tag }`)
- `nativeComputeInventoryHash(appsJson: String): String` (returns SHA-256 hex string)
- `nativeUploadAppInventory(serverUrl: String, deviceId: String, clientToken: String, payloadJson: String): Boolean`
- `nativeUploadIcons(serverUrl: String, deviceId: String, clientToken: String, iconsJson: String): Boolean`
- `nativeReportAlert(serverUrl: String, deviceId: String, clientToken: String, alertType: String, details: String): Boolean`
- `nativeDisconnect(serverUrl: String, deviceId: String, token: String): Boolean`
- `nativeConnectWebSocket(serverUrl: String, deviceId: String, clientToken: String, callback: NativeWsCallback)`
- `nativeDisconnectWebSocket()`

#### Controller Bridge: `com.partlock.controller.bridge.NativeControllerBridge`
- `nativeInit(storageDir: String): Long`
- `nativeGenerateKeyPair(): String` (returns JSON `{ publicKey, privateKey }`)
- `nativeConfirmPairing(serverUrl: String, pairingCode: String, controllerPubKey: String, controllerPrivKey: String): String`
- `nativeFetchDevices(serverUrl: String, authToken: String): String` (returns JSON devices list)
- `nativeFetchDevice(serverUrl: String, deviceId: String, authToken: String): String`
- `nativeFetchAppInventory(serverUrl: String, deviceId: String, authToken: String): String` (returns decrypted apps list JSON)
- `nativeLockDevice(serverUrl: String, deviceId: String, authToken: String, controllerPrivKey: String, durationMs: Long, allowedPackagesJson: String, blockedPackagesJson: String): String`
- `nativeUnlockDevice(serverUrl: String, deviceId: String, authToken: String, controllerPrivKey: String): String`
- `nativeUpdatePolicy(serverUrl: String, deviceId: String, authToken: String, controllerPrivKey: String, allowedPackagesJson: String, blockedPackagesJson: String): String`
- `nativeAckAlerts(serverUrl: String, deviceId: String, authToken: String): Boolean`
- `nativeConnectWebSocket(serverUrl: String, deviceId: String, authToken: String, callback: NativeWsCallback)`
- `nativeDisconnectWebSocket()`

### Dual-Environment Execution (Host vs Target)
To support `./gradlew test` on development/CI workstations without an Android device:
1. Native libraries (`libpartlock_client.so` and `libpartlock_controller.so`) are compiled for Linux x86_64 and placed where Java `java.library.path` loads them during `./gradlew test`, OR
2. Kotlin bridge layers provide safe fallback mocks / loaders that permit unit testing on desktop environments when `.so` files are not found.
