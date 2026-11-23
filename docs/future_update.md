# PartLock Native Backend: Maintenance & Future Update Guide

**Author:** Android/Rust Integration Engineer (`@integrator`)  
**Status:** ACTIVE  
**Applies To:** `rust/`, `client-android/`, `controller-android/`  

---

## 1. Overview & Purpose

This guide provides operational runbooks and architectural standards for engineers maintaining, updating, or expanding the PartLock Kotlin-Rust hybrid architecture. It defines exact protocols for adding JNI endpoints, upgrading dependencies, maintaining binary compatibility, expanding to new platforms, and enforcing security standards.

---

## 2. Procedure for Adding New JNI Methods

When adding new native functionality (e.g. new cryptographic primitives, protocol messages, or local caching features), follow this four-step procedure.

### Step 1: Implement the Rust Core Logic
Implement the pure Rust business logic in the appropriate crate (`partlock-common`, `partlock-client`, or `partlock-controller`). Always accompany it with pure Rust unit tests in `tests/` or inline modules:

```rust
// rust/common/src/crypto.rs
pub fn compute_sha256(data: &[u8]) -> [u8; 32] {
    use sha2::{Digest, Sha256};
    let mut hasher = Sha256::new();
    hasher.update(data);
    hasher.finalize().into()
}
```

### Step 2: Export the JNI Function
In `rust/client/src/jni_bridge.rs` or `rust/controller/src/jni_bridge.rs`, export the function using standard JNI mangled names.

**Rules for JNI Exports:**
1. Annotate with `#[no_mangle]` and `pub extern "system"`.
2. Wrap operations in `std::panic::catch_unwind` or structured error returns to guarantee panics never cross the FFI boundary into the JVM.
3. Use `serde_json` for complex structs to minimize brittle manual JNI object manipulation.

```rust
use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;

#[no_mangle]
pub extern "system" fn Java_com_partlock_client_bridge_NativeClientBridge_nativeNewFeature(
    mut env: JNIEnv,
    _class: JClass,
    input_str: JString,
) -> jstring {
    let input: String = match env.get_string(&input_str) {
        Ok(js) => js.into(),
        Err(_) => return std::ptr::null_mut(),
    };

    let response_json = match do_feature(&input) {
        Ok(res) => serde_json::to_string(&res).unwrap_or_else(|e| format!(r#"{{"error":"{}"}}"#, e)),
        Err(e) => format!(r#"{{"error":"{}"}}"#, e),
    };

    match env.new_string(&response_json) {
        Ok(js) => js.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}
```

### Step 3: Declare Native Method in Kotlin
In `client-android` or `controller-android` within `com.partlock.*.bridge.Native*Bridge`:

```kotlin
package com.partlock.client.bridge

object NativeClientBridge {
    init {
        NativeLoader.loadLibrary("partlock_client")
    }

    external fun nativeNewFeature(inputStr: String): String
}
```

### Step 4: Write End-to-End JVM Unit Test
Add a test in `client-android/app/src/test/` or `controller-android/app/src/test/`:

```kotlin
@Test
fun testNativeNewFeature() {
    val result = NativeClientBridge.nativeNewFeature("sample_input")
    assertNotNull(result)
    assertFalse(result.contains("error"))
}
```

Verify with:
```bash
./gradlew test
```

---

## 3. Dependency & Toolchain Upgrade Guidelines

### Upgrading Rust & Cargo Dependencies
1. Run `cargo audit` in `rust/` to check for security advisories.
2. Update dependencies in `rust/Cargo.toml` workspace root:
   ```bash
   cd rust
   cargo update
   cargo test --all
   ```
3. Test Android cross-compilation:
   ```bash
   cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 build --release
   ```

### Upgrading Android NDK
When upgrading Android NDK (e.g. from r26 LTS to r27/r28):
1. Install new NDK via SDK manager:
   ```bash
   sdkmanager "ndk;<NEW_VERSION>"
   ```
2. Update `ndkVersion` in:
   - `client-android/app/build.gradle`
   - `controller-android/app/build.gradle`
   - `docs/rust-android-build.md`
3. Verify compilation across all ABIs (`arm64-v8a`, `armeabi-v7a`, `x86_64`).
4. Re-verify `./gradlew assembleDebug`.

### Upgrading Android Gradle Plugin (AGP)
1. When upgrading AGP (e.g. 8.5.2 to 8.6+):
   - Update `client-android/build.gradle` and `controller-android/build.gradle`.
   - Ensure `useLegacyPackaging = true` or `jniLibs.pickFirsts` rules are compatible with the new AGP version.

---

## 4. Multiplatform / Cross-Platform Roadmap

The PartLock Rust core was designed with clean boundary separation to allow non-Android platforms in future phases:

```mermaid
flowchart TD
    CORE["rust/common\nCrypto, Protocols, Models"] --> CONTROLLER_ENGINE["rust/controller\nEngine & Storage"]
    CORE --> CLIENT_ENGINE["rust/client\nEngine & Failsafe"]
    
    CONTROLLER_ENGINE --> JNI_C["JNI Layer\n(Android Controller)"]
    CONTROLLER_ENGINE --> CLI_C["CLI / Desktop\n(Linux/macOS/Windows)"]
    
    CLIENT_ENGINE --> JNI_L["JNI Layer\n(Android Client)"]
    CLIENT_ENGINE --> IOS["Swift FFI / UniFFI\n(Future iOS Client)"]
```

### Potential Multiplatform Expansions
1. **Desktop Controller App**:
   - `rust/controller` can be exposed via `Tauri` or native desktop UI without touching Android code.
2. **UniFFI / Swift FFI for iOS**:
   - Mozilla's `uniffi-rs` or direct C headers (`cbindgen`) can generate Swift bindings for `rust/client` and `rust/controller`.

---

## 5. Asynchronous Runtime & Threading Strategy

### Tokio Multi-Thread Runtime Lifecycle
- Both `partlock-client` and `partlock-controller` initialize a singleton Tokio runtime:
  ```rust
  static RUNTIME: OnceLock<tokio::runtime::Runtime> = OnceLock::new();
  ```
- **Configuration**: Multi-threaded runtime with worker threads scaled to available mobile CPU cores.
- **JVM Thread Attachment**:
  - For push notifications or WebSocket callbacks originating on background Rust worker threads, Rust acquires the Java VM handle via `JavaVM::attach_current_thread_permanently()` to invoke Kotlin listeners safely.
  - Rust threads must properly handle thread detachment if spawned dynamically.

---

## 6. Security Hardening & Release Optimization

### 1. Release Profile Optimization
In `rust/Cargo.toml`, optimize release builds for binary size and performance:
```toml
[profile.release]
opt-level = "z"        # Optimize for size
lto = true             # Link Time Optimization
codegen-units = 1      # Maximize optimizations across crates
panic = "abort"        # Minimize binary footprint
strip = true           # Automatically strip symbols from final cdylib
```

### 2. ProGuard / R8 Keep Rules
In `proguard-rules.pro` for both Android applications, ensure JNI method names are preserved:
```proguard
# Preserve JNI native method declarations
-keepclasseswithmembernames class * {
    native <methods>;
}

# Preserve Bridge classes
-keep class com.partlock.client.bridge.** { *; }
-keep class com.partlock.controller.bridge.** { *; }
```

### 3. Vulnerability Auditing & Memory Sanitizers
1. **Continuous CVE Monitoring**:
   ```bash
   cargo install cargo-audit
   cargo audit
   ```
2. **HWASan / ASan**:
   - For native memory bug detection on Android 10+ devices, pass `-Zsanitizer=hwaddress` when compiling for `aarch64-linux-android`.

---

## 7. Troubleshooting & FAQ

| Symptom | Probable Cause | Resolution |
|---|---|---|
| `java.lang.UnsatisfiedLinkError: no partlock_client in java.library.path` | `.so` missing from APK or not found on host test path | Ensure `./gradlew buildRustNdk` (for APK) or `buildRustHost` (for tests) has executed. |
| `symbol not found: __libc_init` during `./gradlew test` | Host JVM attempted to dlopen Android Bionic `.so` | Ensure host tests load the host GNU `.so` from `rust/target/release/` via `systemProperty "java.library.path"`. |
| `cargo-ndk: error: ANDROID_NDK_HOME not set` | NDK path not exported | Run `export ANDROID_NDK_HOME=/home/genie/tools/android-sdk/ndk/26.3.11579264`. |
| Outdated `.so` bundled in APK | Incremental build cache not invalidated | Run `./gradlew clean buildRustNdk assembleDebug`. |

---

## 8. Unified Application Architecture (`Part-lock app/`) Guidelines

### 1. Unified JNI Bridge Conventions
In the consolidated application:
- JNI bridges are located in `com.partlock.unified.bridge.NativeUnifiedBridge` and `NativeLoader`.
- Native library is single `libpartlock.so` built from `Part-lock app/rust/partlock`.
- Function signatures should provide both unified and role-prefixed names (`nativeDom*` / `nativeSub*`) to maintain flexibility across sub-modules.
- ProGuard rules must preserve:
  ```proguard
  -keep class com.partlock.unified.bridge.** { *; }
  -keep class com.partlock.unified.dom.bridge.** { *; }
  -keep class com.partlock.unified.sub.bridge.** { *; }
  ```

### 2. Multi-Profile Role Change Invariant
- Role switching between Dom and Sub is strictly guarded:
  ```kotlin
  fun canChangeRole(): Boolean = !isPaired && pairedDeviceId.isNullOrEmpty()
  ```
- Any new features modifying profile configuration must respect this invariant: an active pairing must be cleanly severed via `/api/devices/:id/disconnect` before a role transition is permitted.
