# PartLock Kotlin-to-Rust Backend Migration: Execution Plan & Tracking
**Author:** Lead Architect (`lead`)  
**Status:** ACTIVE  
**Last Updated:** Phase 1 Initialization  

---

## 1. Migration Strategy & Scope

This document defines the step-by-step roadmap for migrating the backend logic of PartLock's Android applications (`client-android` and `controller-android`) from Kotlin to Rust, while strictly preserving all Android UI, OS system integrations, and server protocols.

### Guiding Principles
- **Strict Preservation**: Android UI (Jetpack Compose screens, themes, dialogs) and Android OS services/receivers (`FocusEnforcementService`, `XiaomiHelper`, `VpnHelper`, `BootReceiver`) remain in Kotlin.
- **Backend Migration**: All HTTP/REST API calls, WebSocket real-time messaging, cryptographic key generation and signing, symmetric AES-GCM encryption, hashing, and lock/sync state logic migrate to the `rust/` workspace.
- **Server Immutability**: The Node.js server (`server/server.js`, `server/store.js`) is completely untouched. All client/controller REST & WebSocket communications remain 100% protocol-compatible.
- **Continuous Verifiability**: At every milestone, unit tests and builds must pass.

---

## 2. File-by-File Migration Matrix

### Client Android (`client-android`)

| Source File (Kotlin) | Action | Target Location | Description |
|---|---|---|---|
| `network/ApiClient.kt` | Refactor to Bridge | `rust/client/src/api_client.rs`, `rust/client/src/ws_client.rs`, `bridge/NativeClientBridge.kt` | Network REST and WebSocket calls move to Rust. `ApiClient.kt` delegates to native methods. |
| `utils/CryptoHelper.kt` | Migrate to Rust | `rust/common/src/crypto.rs` | AES-256-GCM encryption/decryption, SHA-256 key derivation implemented in Rust. |
| `sync/AutoSyncManager.kt` | Refactor / Delegate | `rust/client/src/sync_engine.rs` | Package list hashing (SHA-256) and debounce change detection logic migrate to Rust. |
| `data/PreferencesManager.kt` | Retain & Integrate | `client-android/**/PreferencesManager.kt` | Retains Android `SharedPreferences` persistence; passes tokens and settings across JNI bridge. |
| `service/FocusEnforcementService.kt` | **RETAIN IN KOTLIN** | Unchanged | Android Foreground service, window overlay, usage stats monitoring. |
| `receiver/BootReceiver.kt` | **RETAIN IN KOTLIN** | Unchanged | Android OS broadcast receiver. |
| `receiver/PackageChangeReceiver.kt` | **RETAIN IN KOTLIN** | Unchanged | Android OS package broadcast receiver. |
| `receiver/FailsafeAlarmReceiver.kt` | **RETAIN IN KOTLIN** | Unchanged | Android OS AlarmManager receiver. |
| `utils/XiaomiHelper.kt` | **RETAIN IN KOTLIN** | Unchanged | Xiaomi/MIUI auto-start and battery intent handlers. |
| `utils/VpnHelper.kt` | **RETAIN IN KOTLIN** | Unchanged | Android VpnService status detection and settings navigation. |
| `utils/AppScanner.kt` | **RETAIN IN KOTLIN** | Unchanged | Android PackageManager query interface. |
| `utils/IconHelper.kt` | **RETAIN IN KOTLIN** | Unchanged | Android Drawable/Bitmap extraction into Base64 PNG strings. |
| `ui/**` (Screens, Components, Theme) | **RETAIN IN KOTLIN** | Unchanged | Jetpack Compose UI, Liquid Glass theme, Settings, Lock overlay. |

---

### Controller Android (`controller-android`)

| Source File (Kotlin) | Action | Target Location | Description |
|---|---|---|---|
| `network/ControllerApiClient.kt` | Refactor to Bridge | `rust/controller/src/api_client.rs`, `rust/controller/src/ws_client.rs`, `bridge/NativeControllerBridge.kt` | REST API calls and WebSocket event handling move to Rust. |
| `utils/CryptoHelper.kt` | Migrate to Rust | `rust/common/src/crypto.rs` | Canonical JSON serialization, NIST P-256 ECDSA key generation & signing, AES-GCM decryption migrate to Rust. |
| `data/AccountManager.kt` | Refactor / Delegate | `rust/controller/src/account_store.rs` | Account model and crypto key persistence logic coordinate with Rust engine. |
| `sync/ControllerSyncManager.kt` | Refactor / Delegate | `rust/controller/src/sync_engine.rs` | Polling loop, state diffing, and refresh scheduling migrate to Rust. |
| `ui/screens/*` | **RETAIN IN KOTLIN** | Unchanged | Jetpack Compose screens (`FocusControlScreen`, `PairingScreen`, `AppManagerScreen`, `AlertsScreen`). |
| `ui/components/*`, `ui/theme/*` | **RETAIN IN KOTLIN** | Unchanged | Liquid Glass design system, theme tokens, buttons, top bars. |
| `utils/IconLoader.kt` | **RETAIN IN KOTLIN** | Unchanged | Android UI icon decoding and caching. |

---

## 3. Migration Milestones & Execution Schedule

```mermaid
flowchart TD
    M1["Milestone 1: Workspace & Common Crate\n(@rust-arch, @lead)"] --> M2["Milestone 2: Native Engines & JNI Exports\n(@rust-arch, @controller, @client)"]
    M2 --> M3["Milestone 3: NDK & Gradle Build Integration\n(@integrator)"]
    M3 --> M4["Milestone 4: Kotlin App Native Integration\n(@controller, @client, @integrator)"]
    M4 --> M5["Milestone 5: Verification & Full Builds\n(@qa, @lead)"]
```

### Milestone 1: Workspace & Common Crate Setup
- **Owner**: `@rust-arch` (Supervised by `@lead`)
- **Deliverables**:
  - `rust/Cargo.toml` workspace manifest created.
  - `rust/common/` established with Serde models, Canonical JSON serializer, NIST P-256 ECDSA, and AES-256-GCM cipher.
  - `cargo test` passing in `rust/common/`.
- **Exit Criteria**: Pure Rust unit tests for crypto (oracle parity with Node.js) and JSON protocols pass.

### Milestone 2: Native Engines & JNI Exports
- **Owner**: `@rust-arch`, `@controller`, `@client`
- **Deliverables**:
  - `rust/controller/` crate: API client, WebSocket client, command signer, pairing logic, and JNI exports.
  - `rust/client/` crate: API client, WebSocket client, auto-sync hashing, failsafe logic, and JNI exports.
  - Crate tests passing in `rust/controller/` and `rust/client/`.
- **Exit Criteria**: All standalone Rust controller and client tests pass under `cargo test --all`.

### Milestone 3: NDK & Gradle Build Integration
- **Owner**: `@integrator`
- **Deliverables**:
  - Cargo NDK build scripts configured for `aarch64-linux-android`, `armv7-linux-androideabi`, `x86_64-linux-android`.
  - Host desktop target (`x86_64-unknown-linux-gnu`) configured for local JVM `./gradlew test`.
  - `client-android/app/build.gradle` and `controller-android/app/build.gradle` integrated with native `.so` packaging.
  - `docs/rust-android-build.md` and `docs/future_update.md` authored.
- **Exit Criteria**: Native libraries compile cleanly and bundle into APKs via `./gradlew assembleDebug`.

### Milestone 4: Kotlin App Native Integration
- **Owner**: `@controller`, `@client`, `@integrator`
- **Deliverables**:
  - `NativeClientBridge.kt` and `NativeControllerBridge.kt` implemented and wired to `ApiClient.kt` and `ControllerApiClient.kt`.
  - Android UI and services seamlessly communicate with the Rust backend engines.
  - Unit tests in `client-android` and `controller-android` updated and passing.
- **Exit Criteria**: Both `client-android` and `controller-android` build and pass all unit tests.

### Milestone 5: Verification, Regressions & Sign-Off
- **Owner**: `@qa`, `@lead`
- **Deliverables**:
  - Full automated test run across Node server suites (`test-ecc-flow.js`, `test-icon-flow.js`, E2E suites).
  - All unit tests in `rust/`, `client-android/`, and `controller-android/` verified passing.
  - `docs/testing.md` completed with comprehensive test reports.
  - Final architectural review and sign-off by `@lead`.
- **Exit Criteria**: 100% test pass rate across all suites; APKs successfully generated; zero regressions against Node.js server.

---

## 4. Current Milestone Status Tracker

| Milestone | Target Owner | Status | Notes |
|---|---|---|---|
| **M0: Baseline Verification** | `@qa` | 🟢 COMPLETED | 10/10 server ECC flow, 10/10 icon flow, 44/44 Android unit tests verified passing. Documented in `docs/testing.md`. |
| **M1: Workspace & Common** | `@rust-arch` | 🟢 COMPLETED | Rust workspace initialized with `common`, `controller`, and `client` crates. 16/16 unit and cross-platform Node oracle tests passed. |
| **M2: Native Engines** | `@rust-arch`, `@controller`, `@client` | 🟢 COMPLETED | Rust engines for controller and client complete. All crypto, API client, WS client, failsafe clamp, and JNI bridges implemented. 31/31 tests pass (`cargo test --all`). |
| **M3: NDK & Build Integration** | `@integrator` | 🟢 COMPLETED | NDK 26.3, cargo-ndk, Gradle tasks (`buildRustNdk`, `buildRustHost`), .so packaging for arm64-v8a, armeabi-v7a, x86_64 verified. `docs/rust-android-build.md` & `docs/future_update.md` authored. |
| **M4: Kotlin Integration** | `@controller`, `@client` | 🟢 COMPLETED | Both apps integrated with native Rust bridges (`NativeClientBridge`, `NativeControllerBridge`, `NativeLoader`). 27/27 client unit tests pass, 29/29 controller unit tests pass. UI 100% preserved. |
| **M5: Full Verification** | `@qa`, `@lead` | 🟢 COMPLETED | Verified 31/31 Rust tests, 56/56 Android unit tests, 20/20 server flow tests, zero regressions. Full architecture sign-off granted. |

---

## 5. Architectural Review & Lead Sign-Off

### Final Verification Results
1. **Repository Layout**:
   - `rust/`: Cargo workspace containing `common`, `controller`, and `client` crates.
   - `server/`: Completely untouched, running authoritative REST and WebSocket protocol.
   - `client-android/` & `controller-android/`: Android UI (Jetpack Compose, Liquid Glass design system, Activities) and OS integrations (Services, Receivers, XiaomiHelper, VpnHelper) strictly preserved in Kotlin.
2. **Build and Packaging Integrity**:
   - `buildRustNdk` generates stripped native libraries (`libpartlock_client.so`, `libpartlock_controller.so`) packaged into APKs across all supported ABIs (`arm64-v8a`, `armeabi-v7a`, `x86_64`).
   - `buildRustHost` enables desktop JVM test execution via `java.library.path` on developer machines.
   - Both debug APKs generated at 21MB in `client-android/app/build/outputs/apk/debug/app-debug.apk` and `controller-android/app/build/outputs/apk/debug/app-debug.apk`.
3. **Test Suite Parity**:
   - Rust: 31/31 tests passing (`cargo test --all`), including cross-platform Node.js cryptographic oracle tests.
   - Android JVM: 56/56 unit tests passing (`27` in client-android, `29` in controller-android).
   - Server Flow: 20/20 tests passing (`test-ecc-flow.js`, `test-icon-flow.js`).
4. **Conclusion**:
   The Kotlin-to-Rust Android backend migration is fully accomplished without regressions and satisfies all architectural invariants. Migration APPROVED.

