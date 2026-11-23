# PartLock Testing Strategy & Verification Report
**Author:** QA and Code Review Engineer (`qa`)  
**Status:** COMPLETE (v0.6.0 Verified)  
**Last Updated:** Unified Multi-Profile Epic Mission Sign-Off (v0.6.0)  

---

## 1. Executive Summary & Verification Mandate

The QA and Code Review role ensures:
1. **Pre-Migration Baseline Integrity**: Establishing an immutable baseline of all existing Android unit tests, server flow tests, and E2E suites before changes begin.
2. **Rust Backend Coverage**: Writing and executing comprehensive Rust unit tests in `rust/common`, `rust/controller`, and `rust/client` covering all business logic, cryptography, protocol serialization, and edge cases.
3. **Server Immutability & Compatibility**: Verifying 100% contract and protocol compatibility against the frozen Node.js server (`server/server.js`, `server/store.js`).
4. **Android JVM Unit Test Continuity**: Ensuring `./gradlew test` passes cleanly in both `client-android` and `controller-android` across all phases.
5. **JNI / NDK Integration Verification**: Validating native library loading, FFI bindings, and dual-environment execution (host desktop x86_64 for `./gradlew test` and Android target ABIs for APK packaging).

---

## 2. Test Architecture & Scope Matrix

| Test Suite / Layer | Tooling / Runner | Target Code | Scope & Key Behaviors |
|---|---|---|---|
| **Server Crypto & ECC Flow** | Node.js (`test-ecc-flow.js`) | `server/` | P-256 keypair exchange, mutual pairing, ECDSA signature verification, 72h lock clamp, unlock lifecycle |
| **Server App Icon Pipeline** | Node.js (`test-icon-flow.js`) | `server/` | 3-tier icon upload toggle (`GET /api/config`, `POST /api/device/:id/icons`), 403 enforcement, opaque app sync |
| **Client Android Unit Tests** | Gradle / JUnit 4 / Roborazzi | `client-android/` | Preferences, auto-sync debounce & hashing, lockdown modes (Apps vs Full), VPN disconnection |
| **Controller Android Unit Tests** | Gradle / JUnit 4 | `controller-android/` | AccountManager multi-account store, account isolation stress tests, sync manager diffing, theme settings |
| **Rust Unit & Property Tests** | `cargo test --all` | `rust/` workspace | NIST P-256 ECDSA, Canonical JSON serialization, AES-256-GCM, failsafe clamp, API client, WebSocket framing |
| **End-to-End Test Suite** | Node.js (`tests/e2e/runner.js`) | Full system | Tiers 1–4 opaque-box integration, pairing race conditions, server restarts, multi-account switching |

---

## 3. Pre-Migration Baseline Audit Results

Executed on baseline repository before Kotlin-to-Rust migration:

### 3.1. Server Integration Tests

| Test Suite | Command | Tests Run | Result | Notes |
|---|---|---|---|---|
| **Server ECC Flow** | `node server/test-ecc-flow.js` | 10 | **✅ 100% PASS (10/10)** | All 10 steps passed: P-256 keys, PIN pairing, signature verification, 72h failsafe cap, tamper alerts, unlock. |
| **Server Icon Flow** | `node server/test-icon-flow.js` | 10 | **✅ 100% PASS (10/10)** | Config check, device pairing, icon upload, alias path, 403 disabled check, app sync without icons, cleanup. |

### 3.2. Android Unit Tests (`./gradlew testDebugUnitTest`)

#### Client Android (`client-android`)
- **Execution Command**: `cd client-android && ./gradlew testDebugUnitTest --rerun-tasks`
- **Result**: **✅ BUILD SUCCESSFUL** (22 actionable tasks: 22 executed in 7s)
- **Test Breakdown**:
  - `com.partlock.client.LockdownAndVpnTest`: **7 passed, 0 failed**
  - `com.partlock.client.PreferencesAndSecurityTest`: **10 passed, 0 failed**
  - `com.partlock.client.AutoSyncTest`: **4 passed, 0 failed**
  - **Subtotal**: **21 passed, 0 failed**

#### Controller Android (`controller-android`)
- **Execution Command**: `cd controller-android && ./gradlew testDebugUnitTest --rerun-tasks`
- **Result**: **✅ BUILD SUCCESSFUL** (22 actionable tasks: 22 executed in 16s)
- **Test Breakdown**:
  - `com.partlock.controller.AccountIsolationStressTest`: **6 passed, 0 failed**
  - `com.partlock.controller.ControllerSettingsAndThemeTest`: **6 passed, 0 failed**
  - `com.partlock.controller.ControllerSyncManagerTest`: **2 passed, 0 failed**
  - `com.partlock.controller.AccountManagerTest`: **9 passed, 0 failed**
  - **Subtotal**: **23 passed, 0 failed**

**Combined Android Baseline**: **44 passed, 0 failed (100% PASS)**.

### 3.3. E2E Test Suite (`tests/e2e/runner.js`)

| Tier | Focus | Passed | Failed | Baseline Notes |
|---|---|:---:|:---:|---|
| **Tier 1** | Feature Coverage (F1–F16) | 64 | 16 | Failures in T1-F4/F5 due to previous test helper stubbing; core features (F1, F3, F8-F13) passing |
| **Tier 2** | Boundaries & Corner Cases | 72 | 11 | Boundaries 1, 3, 6-15 passing; failures confined to B4/B5 (encryption stub) and B16 (license audit) |
| **Tier 3** | Cross-Feature Combinations | 10 | 5 | Multi-server switching, lock clamping, concurrent race, tamper alerts passing |
| **Tier 4** | Real-World Scenarios | 3 | 2 | Scenarios 3, 4, 5 passing; Scenarios 1 & 2 fail on stubbed app inventory upload |

---

## 4. Rust Test Plan & Coverage Requirements

When `@rust-arch`, `@controller`, and `@client` construct the `rust/` crates, QA will ensure the following unit test suites are created and maintained in `rust/`:

### 4.1. `rust/common` Crate Test Suite
1. **Canonical JSON Serialization**:
   - Deterministic key ordering (ASCII sort order).
   - Skipping the `signature` field when present.
   - Correct character escaping (`"`, `\`, `\n`, `\r`, `\t`).
   - Deep nested object and array canonicalization.
   - Byte-for-byte exact equality with `server/crypto/ecc.js` `canonicalizePayload()`.
2. **NIST P-256 ECDSA Operations**:
   - Keypair generation producing valid SPKI public key and PKCS#8 private key in Base64.
   - Signing canonical payloads with private key -> DER Base64 signature.
   - Verifying signatures against public key.
   - Rejection of tampered signatures or modified payload fields.
3. **AES-256-GCM Symmetrical Encryption**:
   - Key derivation: `SHA-256(token)` producing 32-byte key.
   - Encryption producing valid 12-byte IV, ciphertext, and 16-byte tag (all valid Base64).
   - Decryption correctly reconstituting original JSON string and data objects.
   - Authentication failure (tampered ciphertext, corrupted tag, mismatched key).
4. **Data Models Serialization**:
   - `DeviceRecord`, `LockState`, `Policy`, `AppItem`, `AlertItem`, `WsMessage` Serde serialize/deserialize roundtrips.

### 4.2. `rust/controller` Crate Test Suite
1. **Multi-Account State Management**:
   - Isolated keypair storage per account.
   - Active account switching with clean memory wipe.
2. **Pairing Confirmation**:
   - Pairing confirmation payload construction and signature generation.
3. **Command Dispatch**:
   - `LOCK_DEVICE` command construction with 72h cap validation.
   - `UNLOCK_DEVICE` command signing and nonce generation.
   - `UPDATE_POLICY` payload formatting.
4. **App Inventory Decryption**:
   - Decrypting opaque server payload using derived AES key into `Vec<AppItem>`.

### 4.3. `rust/client` Crate Test Suite
1. **Pairing Initiation**:
   - Device registration payload formatting with client P-256 public key.
2. **Failsafe Logic**:
   - 72-hour hard cap clamp: any requested lock > 72 hours clamped to `now + 72h`.
3. **Inventory Auto-Sync & Hashing**:
   - SHA-256 hashing of package lists for dirty detection.
   - Zero unnecessary sync when inventory hash is unchanged.
4. **App Inventory Encryption**:
   - Encrypting `Vec<AppItem>` into opaque `{ e2e: true, iv, ciphertext, tag }`.

### 4.4. Rust Unit Test Results (Milestone 1 Verified)

All 29 Rust unit and cross-oracle tests pass cleanly (`cargo test --all` in `0.20s`):
- **`partlock-common` (19 tests)**:
  - `test_p256_keypair_generation_and_validation`: Validates SPKI and PKCS#8 DER Base64 exports.
  - `test_p256_signing_and_verification`: Validates SHA256withECDSA on curve P-256.
  - `test_p256_tampered_signature_fails`: Validates rejection of bit-flipped signatures.
  - `test_canonicalize_json_order_and_exclusion`: Validates ASCII key ordering and signature exclusion.
  - `test_canonicalize_json_special_characters_and_nested`: Tests quotes, escapes, nested maps and arrays.
  - `test_aes_gcm_encryption_and_decryption_roundtrip`: Full AES-256-GCM cycle.
  - `test_aes_gcm_empty_plaintext`: Boundary testing for 0-byte plaintext.
  - `test_aes_gcm_large_payload`: Boundary testing for >100KB JSON app list.
  - `test_aes_gcm_unicode_and_emojis`: UTF-8 emoji and multi-language script preservation.
  - `test_aes_gcm_tampered_ciphertext_fails`: Cryptographic authentication tag rejection on 1-bit corrupted ciphertext.
  - `test_aes_gcm_tampered_tag_fails`: Authentication failure on corrupted auth tag.
  - `test_aes_gcm_invalid_lengths`: Error handling on invalid IV lengths.
  - `test_constant_time_comparison`: Verification of timing-attack-resistant token matching.
  - `test_compute_sha256_hex`: Verified identical to Node.js SHA-256 output.
  - `test_device_model_serialization_deserialization`: Serde roundtrip for complex nested Device models.
  - **Node.js Cross-Oracle Tests (4 tests)**:
    - `test_cross_oracle_rust_sign_node_verify`: Rust signs payload -> Node.js `server/crypto/ecc.js` verifies.
    - `test_cross_oracle_node_sign_rust_verify`: Node.js signs payload -> Rust verifies.
    - `test_cross_oracle_rust_encrypt_node_decrypt`: Rust AES-GCM encrypts -> Node.js decrypts.
    - `test_cross_oracle_node_encrypt_rust_decrypt`: Node.js AES-GCM encrypts -> Rust decrypts.
- **`partlock-controller` (3 tests)**:
  - `test_account_store_lifecycle`: Create, retrieve, serialize, deserialize accounts.
  - `test_account_store_multi_account_isolation`: 5 concurrent accounts with isolated keys and URLs.
  - `test_account_store_delete_active_fallback`: Active account fallback upon account deletion.
- **`partlock-client` (7 tests)**:
  - `test_token_store_lifecycle`: Device ID, client token, controller registration, and clearing.
  - `test_failsafe_72h_clamp_and_expiration`: Requested duration clamped to 72h max, auto-unlock on expiry.
  - `test_failsafe_clamp_boundaries_min_and_max`: Clamping to [30 min, 72 hours].
  - `test_failsafe_policy_rules`: Whitelist/blacklist enforcement during active lock.
  - `test_failsafe_whitelist_priority_over_blacklist`: Whitelist priority resolution on conflicting policies.
  - `test_sync_engine_inventory_hash_and_change_detection`: SHA-256 package list hashing and dirty tracking.
  - `test_sync_engine_json_parsing`: Hash computation directly from JSON strings.

### 4.5. Android NDK & Gradle Build Integration Results (Milestone 3 Verified)

The integration pipeline configured by `@integrator` was verified by `@qa`:
- **Dual-Target Build Strategy**:
  - `buildRustHost`: Compiles `cdylib` on `x86_64-unknown-linux-gnu` with optimizations into `rust/target/release/`. Gradle `Test` tasks configure `systemProperty 'java.library.path', file('../../rust/target/release')`.
  - `buildRustNdk`: Cross-compiles for Android ABIs (`arm64-v8a`, `armeabi-v7a`, `x86_64`) into `src/main/jniLibs/` via `cargo-ndk`.
- **Desktop JVM Unit Tests**:
  - `client-android`: **24 passed, 0 failed** (including `NativeBridgeTest` validating native JNI exports).
  - `controller-android`: **25 passed, 0 failed** (including `NativeControllerBridgeTest` validating native keypair generation and JNI exports).
  - **Total**: **49/49 JVM unit tests passing**.
- **APK Packaging Verification**:
  - `client-android/app/build/outputs/apk/debug/app-debug.apk`:
    - `lib/arm64-v8a/libpartlock_client.so` (3.49 MB)
    - `lib/armeabi-v7a/libpartlock_client.so` (2.20 MB)
    - `lib/x86_64/libpartlock_client.so` (3.88 MB)
  - `controller-android/app/build/outputs/apk/debug/app-debug.apk`:
    - `lib/arm64-v8a/libpartlock_controller.so` (3.85 MB)
    - `lib/armeabi-v7a/libpartlock_controller.so` (2.45 MB)
    - `lib/x86_64/libpartlock_controller.so` (4.31 MB)
- **Documentation Reviewed**: `docs/rust-android-build.md` and `docs/future_update.md` verified complete and accurate.

### 4.6. Client Backend Migration Results (Milestone 4 - Client Verified)

The client migration implemented by `@client` was verified by `@qa`:
- **Rust Client Engine (`rust/client`)**:
  - `sync_engine`: Deterministic SHA-256 package list hashing matching Kotlin's `packageName:label:isSystemApp:category;` format.
  - `failsafe`: 72-hour max lock duration clamping (`[30 min, 72 hours]`) and auto-unlock expiration checks.
  - `api_client` & `ws_client`: Asynchronous REST endpoints and WebSocket event handling (`/ws`).
  - `token_store`: Secure client token storage and controller authentication key binding.
  - `jni_bridge`: Exported JNI methods for ping, pairing init, inventory hashing, AES-GCM encryption/decryption, app upload, icon upload, alert reporting, disconnect, and failsafe clamping.
- **Kotlin Integration & Preservation (`client-android`)**:
  - Preserved Kotlin OS & UI layer: `MainActivity`, `FocusLockActivity`, `FocusEnforcementService`, `BootReceiver`, `PackageChangeReceiver`, `FailsafeAlarmReceiver`, `XiaomiHelper`, `VpnHelper`, `AppScanner`, Compose screens & Liquid Glass theme.
  - Backend delegation: `CryptoHelper`, `AutoSyncManager`, `PreferencesManager`, and `ApiClient` route through `NativeClientBridge`.
- **Test Passes**:
  - `cargo test -p partlock-client`: **7 passed, 0 failed**.
  - `client-android` `./gradlew testDebugUnitTest`: **27 passed, 0 failed** (including 6 `NativeBridgeTest` cases).

### 4.7. Controller Backend Migration Results (Milestone 4 - Controller Verified)

The controller migration implemented by `@controller` was verified by `@qa`:
- **Rust Controller Engine (`rust/controller`)**:
  - `account_store`: Multi-account isolation, P-256 keypair persistence, JSON serialization, and active account auto-fallback upon deletion.
  - `api_client`: REST client with health ping, pairing confirmation with ECDSA P-256 signing, transparent AES-256-GCM app inventory decryption, signed lock command dispatch (72h duration cap), signed unlock command dispatch, policy updates, alert acknowledgement, and disconnect/wipe.
  - `ws_client`: Real-time WebSocket connection to `/ws` with `IDENTIFY` controller handshake and event loop for `TAMPER_ALERT`, `APPS_UPDATED`, `DEVICE_STATE`, `POLICY_UPDATED`, and `COMMAND` dispatch.
  - `sync_engine`: Lifecycle-managed periodic device state polling.
  - `jni_bridge`: Exported JNI methods for nativeInit, nativeGenerateKeyPair, nativeConfirmPairing, nativeFetchDevices, nativeFetchDevice, nativeFetchAppInventory, nativeLockDevice, nativeUnlockDevice, nativeUpdatePolicy, nativeAckAlerts, nativeTestConnection, and nativeDisconnectDevice.
- **Kotlin Integration & Preservation (`controller-android`)**:
  - Preserved Kotlin UI: `MainActivity`, `FocusControlScreen`, `PairingScreen`, `AppManagerScreen`, `AlertsScreen`, `SettingsScreen`, `InAppLogViewerDialog`, Liquid Glass theme, and components.
  - Backend delegation: `CryptoHelper`, `AccountManager`, and `ControllerApiClient` route through `NativeControllerBridge`.
- **Test Passes**:
  - `cargo test -p partlock-controller`: **5 passed, 0 failed**.
  - `controller-android` `./gradlew testDebugUnitTest`: **29 passed, 0 failed** (including 6 `NativeControllerBridgeTest` cases).

### 4.8. Final End-to-End System & Server Compatibility (Milestone 5 Sign-Off)

Comprehensive end-to-end verification executed across all system components:
1. **Rust Workspace Tests**:
   - `cargo test --all`: **31 unit & oracle tests passing (100% PASS)** in 0.08s.
2. **Android JVM Unit Tests**:
   - Combined test suite: **56 unit tests passing (100% PASS)** across `client-android` (27) and `controller-android` (29).
   - Zero test failures, zero regressions from baseline.
3. **Server Immutability & Protocol Compatibility**:
   - `server/server.js` and `server/store.js` verified 100% untouched.
   - `node server/test-ecc-flow.js`: **✅ 10/10 PASS** (P-256 keys, PIN pairing, signature verification, 72h failsafe cap, tamper alerts, unlock).
   - `node server/test-icon-flow.js`: **✅ 10/10 PASS** (config toggle, pairing, icon upload, 403 disable enforcement, app sync, cleanup).
4. **APK Production Verification**:
   - `./gradlew assembleDebug` in both projects succeeds cleanly.
   - Stripped shared libraries (`libpartlock_client.so` and `libpartlock_controller.so`) verified present in APKs across all three target ABIs:
     - `arm64-v8a` (64-bit ARM)
     - `armeabi-v7a` (32-bit ARM)
     - `x86_64` (64-bit x86 emulators/Chromebooks)
   - Final release-ready artifacts copied to `apks/partlock-client.apk` and `apks/partlock-controller.apk`.

### 4.9. Lumen Glass Remake & Separated Settings Pages Verification (Phase 2 / v0.5.0 Verified)

Full verification of the Phase 2 UI remake and separated tabbed settings navigation executed by `@qa`:
1. **Lumen Glass Engine Integration**:
   - Vendored engine `com.subhankar.lumenglass` ({core, android, compose}) verified compiling directly under Kotlin 2.0.0 and Android API 34 in both `client-android` and `controller-android`.
   - Root composables (`MainActivity.kt`, `FocusLockActivity.kt`) wrap ambient theme backdrops in `LumenSource(state = glassState)`.
   - `GlassCard.kt`, `GlassTopBar.kt`, `GlassButton.kt` wired to `Modifier.lumenGlass(state = glassState)` with toric meniscus rim profile, chromatic dispersion (0.08f), 360° perimeter highlight, and safe fallback on Android API < 33 and desktop JVM unit test runners.
2. **Separated Tabbed Settings Navigation**:
   - Monolithic scrolling columns in `SettingsScreen.kt` for both `client-android` and `controller-android` refactored into modern liquid-glass tab bars (`SettingsTabBar`) with 6 dedicated clickable pages:
     `[ Appearance ] [ Sync ] [ Icons ] [ Lockdown ] [ Network ] [ Diagnostics ]`
   - Smooth `AnimatedContent` horizontal slide and fade transitions between dedicated section pages.
   - 100% of preference keys, auto-sync configurations, icon upload toggles, lockdown modes, network ping/apply, and logcat viewer retained and functional.
3. **Automated Test Results**:
   - `client-android ./gradlew test`: **27/27 PASSED** (0 failures, 0 skipped).
   - `controller-android ./gradlew test`: **29/29 PASSED** (0 failures, 0 skipped).
   - Combined Android unit tests: **56/56 PASSED (100% PASS)**.
   - `cargo test --all`: **31/31 PASSED (100% PASS)** across all Rust crates.
   - Server integration: `test-ecc-flow.js` (**10/10 PASS**), `test-icon-flow.js` (**10/10 PASS**).
4. **v0.5.0 APK Production Verification**:
   - Both `./gradlew assembleDebug` and `./gradlew assembleRelease` build cleanly.
   - Native `.so` files verified across all three target ABIs (`arm64-v8a`, `armeabi-v7a`, `x86_64`) via `unzip -l`.
   - Staged release artifacts:
     - `apks/partlock-client.apk` and `apks/partlock-client-v0.5.0.apk` (22 MB)
     - `apks/partlock-controller.apk` and `apks/partlock-controller-v0.5.0.apk` (22 MB)
     - Mirrored in `rust/partlock-client-v0.5.0.apk` and `rust/partlock-controller-v0.5.0.apk`.

---

## 5. Verification Checklist & Milestones

- [x] Baseline Server ECC tests verified passing (`test-ecc-flow.js`).
- [x] Baseline Server Icon tests verified passing (`test-icon-flow.js`).
- [x] Baseline Client Android unit tests verified passing (`./gradlew testDebugUnitTest`).
- [x] Baseline Controller Android unit tests verified passing (`./gradlew testDebugUnitTest`).
- [x] Milestone 1: `rust/common` compiles and passes `cargo test` (including cross-oracle Node.js tests).
- [x] Milestone 2: `rust/controller` and `rust/client` full backend logic compiles and passes `cargo test`.
- [x] Milestone 3: Cargo NDK build scripts generate `.so` libraries for all targets (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86_64-unknown-linux-gnu`).
- [x] Milestone 4: Client and Controller Android apps integrate JNI bridge and pass `./gradlew test`.
- [x] Milestone 5: Full verification — end-to-end flow with server, zero regressions, APK assembly verified.
- [x] Phase 2: Lumen Glass engine integration and toric meniscus AGSL shaders verified in client and controller.
- [x] Phase 2: Separated tabbed SettingsScreen navigation (6 dedicated pages) with AnimatedContent transitions verified.
- [x] Phase 2: v0.5.0 APK assembly and native ABI bundling verified into `apks/` and `rust/`.

---

## 6. Epic Mission: Unified Part-lock App Test Plan (v0.6.0)

### 6.1. Multi-Profile & Role Switching Invariants
1. **Role Classification**:
   - `ProfileRole.DOM`: Device acts as Controller (supervises, signs lock/unlock/policy commands, inspects apps, monitors alerts).
   - `ProfileRole.SUB`: Device acts as Client (runs `FocusEnforcementService`, 72h failsafe clamp, app inventory auto-sync, lock overlay).
2. **Role-Switch Constraint**:
   - `canSwitchRole()` returns `true` ONLY IF `profile.isPaired == false` and `profile.partnerDeviceId == null`.
   - Once a profile is paired to a partner device, role switching is strictly forbidden to prevent cryptographic state corruption.
3. **Multi-Profile Concurrency & Parallel Execution**:
   - Simultaneous existence of Dom and Sub profiles on one device.
   - Profile A (Sub) active in foreground/background service maintaining focus lock, while Profile B (Dom) is used to monitor and manage another partner device.
   - Independent persistent `SharedPreferences` keys per profile (`profile_{id}_*`).

### 6.2. Onboarding Wizard & Permission Gate
1. **Sequential 3-Step Wizard**:
   - **Step 1: Role Selection**: Choose Dom or Sub.
   - **Step 2: Step-by-Step Permission Gate**:
     - Sub requires: Overlay (`SYSTEM_ALERT_WINDOW`), Usage Stats (`PACKAGE_USAGE_STATS`), Notifications (`POST_NOTIFICATIONS`), Battery Exemption.
     - Dom requires: Notifications (`POST_NOTIFICATIONS`), Battery Exemption.
     - "Next" button state: strictly disabled until the current permission is granted.
   - **Step 3: Server Setup**: Server URL input with live ping. Finishes onboarding only on successful test connection.

### 6.3. Unified Rust Crate & JNI Bridge
1. Single shared library: `libpartlock.so` bundling `common`, `dom`, and `sub` crates.
2. Dual-target build strategy: Host Linux x86_64 cdylib for `./gradlew test` and Android ABIs (`arm64-v8a`, `armeabi-v7a`, `x86_64`) for APKs.

### 6.4. Epic Mission Verification Checklist
- [x] Unified Rust workspace builds and passes `cargo test --all` in `Part-lock app/rust/` (26/26 PASS).
- [x] `ProfileManagerTest` validates profile creation, persistence, multi-profile switching, and service detection (5/5 PASS).
- [x] `RoleSwitchConstraintTest` validates role immutability when paired and role switching after unpairing (3/3 PASS).
- [x] `NativeUnifiedBridgeTest` validates JNI bindings for both Dom and Sub operations (5/5 PASS).
- [x] `PermissionCheckerTest` validates sequential permission list and step-by-step gate for Dom and Sub (2/2 PASS).
- [x] `SubPreferencesAndFailsafeTest` validates 72h failsafe clamping, deterministic inventory hashing, and mode toggles (6/6 PASS).
- [x] `DomModuleTest` validates P-256 keypair generation, canonical JSON, ECDSA command signing, and models (7/7 PASS).
- [x] `Part-lock app/` `./gradlew test` passes all JVM unit tests (28 debug + 28 release = 56/56 PASS).
- [x] `Part-lock app/` `./gradlew assembleDebug` builds `partlock-unified-v0.6.0.apk` (22 MB).
- [x] Verified native `libpartlock.so` packaged across all 3 target ABIs (`arm64-v8a`, `armeabi-v7a`, `x86_64`).
- [x] Server protocol immutability verified with `test-ecc-flow.js` (10/10 PASS) and `test-icon-flow.js` (10/10 PASS).

---

### 6.5. Epic Mission Verification Report (v0.6.0 Sign-Off)

#### 6.5.1. Rust Workspace Test Suite (`Part-lock app/rust/`)
- **Execution**: `cd "Part-lock app/rust" && cargo test --all`
- **Result**: **✅ 100% PASS (26/26 tests, 0 failures, 0 ignored)**
- **Coverage Breakdown**:
  - `partlock` (cdylib integration): `test_sub_inventory_hashing_in_unified_crate`, `test_parallel_dom_and_sub_engines` (2 passed).
  - `partlock_common` (cross-oracle): `test_cross_oracle_rust_encrypt_node_decrypt`, `test_cross_oracle_node_encrypt_rust_decrypt`, `test_cross_oracle_node_sign_rust_verify`, `test_cross_oracle_rust_sign_node_verify` (4 passed).
  - `partlock_common` (crypto): AES-256-GCM roundtrip, invalid lengths, tampered ciphertext, tampered tag, Unicode/emojis, large payload, constant-time comparison, SHA-256 hex, canonical JSON order/exclusion, special chars/nested, P-256 keypair generation/validation, P-256 sign & verify, tampered signature rejection, device model serialization (15 passed).
  - `partlock_dom`: `test_dom_account_store_lifecycle` (1 passed).
  - `partlock_sub`: `test_sub_failsafe_72h_clamp_and_expiration`, `test_sub_failsafe_policy_rules`, `test_sub_token_store_lifecycle`, `test_sub_sync_engine_inventory_hash_and_change_detection` (4 passed).

#### 6.5.2. Android JVM Unit Tests (`Part-lock app/`)
- **Execution**: `cd "Part-lock app" && ./gradlew testDebugUnitTest --rerun-tasks`
- **Result**: **✅ BUILD SUCCESSFUL** (23 actionable tasks executed)
- **Breakdown**:
  - `com.partlock.unified.DomModuleTest`: **7 passed, 0 failed**
  - `com.partlock.unified.NativeUnifiedBridgeTest`: **5 passed, 0 failed**
  - `com.partlock.unified.PermissionCheckerTest`: **2 passed, 0 failed**
  - `com.partlock.unified.ProfileManagerTest`: **5 passed, 0 failed**
  - `com.partlock.unified.RoleSwitchConstraintTest`: **3 passed, 0 failed**
  - `com.partlock.unified.SubPreferencesAndFailsafeTest`: **6 passed, 0 failed**
  - **Subtotal**: **28 passed, 0 failed per build variant (56 passed across debug & release)**.

#### 6.5.3. Server Protocol Parity & Immutability
- **Node.js Server**: strictly frozen, unmodified (`server/server.js`, `server/store.js`, `server/crypto/ecc.js`).
- **`node server/test-ecc-flow.js`**: **✅ 10/10 PASS** (P-256 key generation, PIN pairing, ECDSA signed lock, 72h failsafe cap, tamper alerts, signed unlock).
- **`node server/test-icon-flow.js`**: **✅ 10/10 PASS** (icon upload config, pair, upload icons, alias path, 403 enforcement, opaque app inventory sync, cleanup).

#### 6.5.4. Unified APK Production Verification
- **Output Artifact**: `partlock-unified-v0.6.0.apk` (22 MB).
- **Locations**:
  - Repository Root: `partlock-unified-v0.6.0.apk`
  - Unified App Directory: `Part-lock app/partlock-unified-v0.6.0.apk`
  - Release Staging: `apks/partlock-unified-v0.6.0.apk`
- **Native ABI Verification (`unzip -l partlock-unified-v0.6.0.apk | grep libpartlock.so`)**:
  - `lib/arm64-v8a/libpartlock.so` (4,023,280 bytes)
  - `lib/armeabi-v7a/libpartlock.so` (2,563,692 bytes)
  - `lib/x86_64/libpartlock.so` (4,500,896 bytes)
- **Exported FFI Symbols**: 34 public JNI symbols verified via `nm -D` covering unified, dom, sub, and legacy alias paths.

#### 6.5.5. Architectural & Feature Conformance
1. **Dom / Sub Terminology**: 100% adopted across models, UI strings, screens, and JNI bridges.
2. **First-Time & Add-Profile ("+") Onboarding Wizard**:
   - 3-step sequence: Step 1 (Role Selection), Step 2 (Step-by-step Permission Gate), Step 3 (Server Address Setup).
   - Real-time permission gate with concise rationale cards: "Next" button strictly disabled until current permission is granted.
   - Live server ping test validating network latency before activating profile.
3. **Multi-Profile Parallel Engine**:
   - Single device hosts multiple profiles simultaneously.
   - Concurrent Dom and Sub engines: device can act as Dom for Device X while background `FocusEnforcementService` enforces Sub lock for Device Y.
   - Profile switcher top bar with active indicator and "+" button.
4. **Role Switch Constraint Invariant**:
   - Enforced in `Profile.canChangeRole()` and `ProfileManager.switchRole()`.
   - Modifying role is strictly locked when `isPaired == true` or `!pairedDeviceId.isNullOrEmpty()`.
   - Unpairing unlocks role switching immediately.
5. **Liquid Glass UI System**:
   - Vendored `com.subhankar.lumenglass` ({core, android, compose}) with toric meniscus AGSL shaders, chromatic dispersion (0.08f), and frost fallback.
   - Root composable wrapped in `LumenSource(state = glassState) { AmbientBackdropGlow() }`.
6. **Separated Tabbed Settings Navigation**:
   - 7 dedicated clickable pages: `[ Appearance ] [ Sync ] [ Icons ] [ Lockdown ] [ Network ] [ Diagnostics ] [ Profile & Role ]`.
   - Seamless `AnimatedContent` slide/fade transitions.


