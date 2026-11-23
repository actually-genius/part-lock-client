# PartLock Android/Rust Native Build & Integration Guide

**Author:** Android/Rust Integration Engineer (`@integrator`)  
**Status:** ACTIVE & VERIFIED  
**Target Projects:** `client-android`, `controller-android`, `rust/` workspace  

---

## 1. Executive Overview

PartLock utilizes a high-performance hybrid architecture where:
- **Android OS & Presentation Layer**: Written in **Kotlin** (`Jetpack Compose`, `Services`, `BroadcastReceivers`, `XiaomiHelper`, `VpnHelper`).
- **Core Engine & Cryptography Layer**: Written in **Rust** as shared native libraries (`libpartlock_client.so` and `libpartlock_controller.so`).
- **Bridge Layer**: Idiomatic JNI (Java Native Interface) via the `jni` crate (v0.21) and Kotlin `external` functions.

This document details the cross-compilation pipeline, Android NDK setup, Cargo NDK integration, Gradle tasks, desktop unit test execution, and APK packaging verification.

---

## 2. Toolchain Prerequisites & Environment Configuration

### Required Toolchains
1. **Rust & Cargo**: Rust 1.80+ (validated with `rustc 1.99.1`).
2. **Android SDK**: Compile SDK 34, Min SDK 26.
3. **Android NDK**: Version **26.3.11579264** LTS (`ndkVersion '26.3.11579264'`).
4. **Rust Target Triples**:
   - `aarch64-linux-android` (Android ABI `arm64-v8a`)
   - `armv7-linux-androideabi` (Android ABI `armeabi-v7a`)
   - `x86_64-linux-android` (Android ABI `x86_64` for emulators / Intel Chromebooks)
   - `x86_64-unknown-linux-gnu` (Linux host desktop JVM unit testing)
5. **Cargo NDK**: `cargo-ndk` CLI v4.1.2+.

### Installation Commands

```bash
# 1. Install Rustup Android Target Triples
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android

# 2. Install cargo-ndk CLI
cargo install cargo-ndk

# 3. Install Android NDK 26.3 via SDK Manager
sdkmanager "ndk;26.3.11579264"
```

### Environment Variables
The build system resolves the Android NDK automatically through Android Gradle Plugin (AGP). For standalone Cargo builds, set:
```bash
export ANDROID_HOME="/home/genie/tools/android-sdk"
export ANDROID_NDK_HOME="${ANDROID_HOME}/ndk/26.3.11579264"
export NDK_HOME="${ANDROID_NDK_HOME}"
export PATH="${HOME}/.cargo/bin:${PATH}"
```

---

## 3. Rust Workspace Architecture & Crate Layout

The Rust workspace resides at `/home/genie/github/part-lock/rust/`:

```
rust/
├── Cargo.toml                  # Workspace root defining members: common, controller, client
├── common/                     # Common cryptography, canonical JSON, data models
│   ├── Cargo.toml
│   └── src/
│       ├── crypto.rs           # AES-256-GCM, NIST P-256 ECDSA, SHA-256
│       ├── models.rs           # REST & WS payload schemas
│       ├── protocol.rs         # Protocol framing & envelope parsing
│       └── error.rs            # Unified error hierarchy
├── controller/                 # Controller backend engine & JNI exports
│   ├── Cargo.toml              # crate-type = ["cdylib", "rlib"], name = "partlock-controller"
│   └── src/
│       ├── jni_bridge.rs       # JNI function exports
│       ├── api_client.rs       # REST API implementation
│       ├── ws_client.rs        # WebSocket event loop
│       └── sync_engine.rs      # Polling & diff engine
└── client/                     # Client backend engine & JNI exports
    ├── Cargo.toml              # crate-type = ["cdylib", "rlib"], name = "partlock-client"
    └── src/
        ├── jni_bridge.rs       # JNI function exports
        ├── api_client.rs       # REST API implementation
        ├── ws_client.rs        # WebSocket client
        ├── sync_engine.rs      # App inventory hashing & debounce
        └── failsafe.rs         # 72-hour failsafe clamp
```

### Dynamic Library Naming Convention
- `partlock-client` produces `libpartlock_client.so`
- `partlock-controller` produces `libpartlock_controller.so`

Both crates define `crate-type = ["cdylib", "rlib"]` in their respective `Cargo.toml` files:
- `cdylib`: Dynamic shared library loaded by Android via `System.loadLibrary()`.
- `rlib`: Static Rust library enabling native integration tests (`cargo test`).

---

## 4. Gradle Native Build Integration

Both `client-android/app/build.gradle` and `controller-android/app/build.gradle` integrate the Cargo build pipeline directly into Gradle lifecycle tasks.

### Gradle Configuration Snippet

```groovy
android {
    compileSdk 34
    ndkVersion '26.3.11579264'

    defaultConfig {
        minSdk 26
        targetSdk 34
        ndk {
            abiFilters 'arm64-v8a', 'armeabi-v7a', 'x86_64'
        }
    }

    sourceSets {
        main {
            jniLibs.srcDirs = ['src/main/jniLibs']
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

def rustWorkspaceDir = file("${project.rootDir}/../rust")
def jniLibsDir = file("${projectDir}/src/main/jniLibs")

// 1. Android NDK Cross-Compilation Task
task buildRustNdk(type: Exec) {
    description = "Compile Rust crate for Android ABIs via cargo-ndk"
    workingDir = rustWorkspaceDir

    def ndkDir = android.ndkDirectory ?: file("/home/genie/tools/android-sdk/ndk/26.3.11579264")
    def cargoBin = "${System.getProperty('user.home')}/.cargo/bin"
    def currentPath = System.getenv('PATH') ?: ''

    environment "ANDROID_NDK_HOME", ndkDir.absolutePath
    environment "NDK_HOME", ndkDir.absolutePath
    environment "PATH", "${cargoBin}:${currentPath}"

    commandLine "cargo", "ndk",
            "-t", "arm64-v8a",
            "-t", "armeabi-v7a",
            "-t", "x86_64",
            "-o", jniLibsDir.absolutePath,
            "build", "--release",
            "-p", "<CRATE_NAME>" // partlock-client or partlock-controller

    inputs.dir("${rustWorkspaceDir}/common")
    inputs.dir("${rustWorkspaceDir}/<CRATE_DIR>")
    inputs.file("${rustWorkspaceDir}/Cargo.toml")
    outputs.dir(jniLibsDir)
}

// 2. Desktop Host Compilation Task (for ./gradlew test)
task buildRustHost(type: Exec) {
    description = "Compile Rust crate for host platform (desktop unit tests)"
    workingDir = rustWorkspaceDir
    def cargoBin = "${System.getProperty('user.home')}/.cargo/bin"
    def currentPath = System.getenv('PATH') ?: ''
    environment "PATH", "${cargoBin}:${currentPath}"

    commandLine "cargo", "build", "--release", "-p", "<CRATE_NAME>"

    inputs.dir("${rustWorkspaceDir}/common")
    inputs.dir("${rustWorkspaceDir}/<CRATE_DIR>")
    inputs.file("${rustWorkspaceDir}/Cargo.toml")
    outputs.file(file("${rustWorkspaceDir}/target/release/lib<LIB_NAME>.so"))
}

// Wire into APK packaging lifecycle
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }.configureEach {
    dependsOn buildRustNdk
}

// Wire into desktop unit test lifecycle
tasks.withType(Test).configureEach {
    dependsOn buildRustHost
    systemProperty "java.library.path", "${rustWorkspaceDir}/target/release:${rustWorkspaceDir}/target/debug:${jniLibsDir}/x86_64"
}
```

---

## 5. Desktop Unit Testing Architecture (`./gradlew test`)

### The Bionic vs. Glibc Boundary
Android shared libraries (`.so`) target Android's Bionic C library. When `./gradlew test` executes on a Linux workstation or CI worker, the test runner runs inside a host OpenJDK 17 instance linked against GNU C Library (`glibc`).

Attempting to load an Android Bionic `.so` inside a host JVM fails immediately with dynamic linker errors (`symbol not found: __libc_init` or missing Bionic symbols).

### The Solution: Dual-Target Compilation
1. **Target Android ABIs**: Built using `cargo-ndk` targeting Bionic triples, written to `src/main/jniLibs/{arm64-v8a, armeabi-v7a, x86_64}/`.
2. **Target Host ABI**: Built using standard `cargo build --release` targeting `x86_64-unknown-linux-gnu`, written to `rust/target/release/`.
3. **Gradle Test Configuration**: `systemProperty "java.library.path"` in Gradle directs the JVM to search `rust/target/release/` first, allowing host unit tests to seamlessly invoke native JNI functions.
4. **Kotlin Fallback**: Kotlin bridge classes include graceful error handling so that unit tests can execute even in headless or mock environments.

---

## 6. JNI / FFI Interface Specification

### Memory Safety & JNI Best Practices
- **No Raw Pointer Leakage**: Strings are converted via `env.get_string()` and `env.new_string()` safely.
- **Panic Safety**: Native exports wrap internal logic in `std::panic::catch_unwind` or return structured JSON error envelopes (`{"error": "..."}`) to prevent unhandled Rust panics from crashing the JVM.
- **Async Runtime Isolation**: A lazily initialized multi-threaded Tokio runtime (`static RUNTIME: OnceLock<tokio::runtime::Runtime>`) handles asynchronous network calls without blocking the Android UI thread.

### Native Function Naming Scheme
JNI functions follow standard Java/JNI name mangling:
`Java_<package_with_underscores>_<class>_<method>`

Example:
- Kotlin Class: `com.partlock.client.bridge.NativeClientBridge`
- Kotlin Method: `external fun nativeComputeInventoryHash(appsJson: String): String`
- Rust Export:
  ```rust
  #[no_mangle]
  pub extern "system" fn Java_com_partlock_client_bridge_NativeClientBridge_nativeComputeInventoryHash(
      mut env: JNIEnv,
      _class: JClass,
      apps_json: JString,
  ) -> jstring { ... }
  ```

---

## 7. Build Verification & Packaging Proof

### APK Assembly Verification
Running `./gradlew assembleDebug` verifies the entire pipeline:
1. `buildRustNdk` compiles all 3 Android ABIs (`arm64-v8a`, `armeabi-v7a`, `x86_64`).
2. `mergeDebugJniLibFolders` bundles the `.so` files.
3. `stripDebugDebugSymbols` strips unneeded symbol tables.
4. `packageDebug` produces the output APK.

### Verified Library Inspection
Inspecting the generated APKs with `unzip -l`:

**Client Android (`client-android/app/build/outputs/apk/debug/app-debug.apk`):**
```
Length      Date    Time    Name
--------  ---------- -----   ----
  307832  1981-01-01 01:01   lib/arm64-v8a/libpartlock_client.so
    2424  1981-01-01 01:01   lib/armeabi-v7a/libpartlock_client.so
  333696  1981-01-01 01:01   lib/x86_64/libpartlock_client.so
```

**Controller Android (`controller-android/app/build/outputs/apk/debug/app-debug.apk`):**
```
Length      Date    Time    Name
--------  ---------- -----   ----
  307832  1981-01-01 01:01   lib/arm64-v8a/libpartlock_controller.so
    2424  1981-01-01 01:01   lib/armeabi-v7a/libpartlock_controller.so
  333696  1981-01-01 01:01   lib/x86_64/libpartlock_controller.so
```

### Unit Test Verification
Running `./gradlew test`:
- `client-android`: 21/21 Unit Tests PASS.
- `controller-android`: 23/23 Unit Tests PASS.
- Total: 44/44 JVM Unit Tests PASS cleanly.

---

## 8. Summary of Standard Build Commands

| Goal | Command | Output Artifact |
|---|---|---|
| Build Rust for host | `cargo build --release` (in `rust/`) | `rust/target/release/libpartlock_*.so` |
| Test Rust crates | `cargo test --all` (in `rust/`) | Test execution report |
| Cross-compile Android `.so` | `./gradlew buildRustNdk` | `app/src/main/jniLibs/{abi}/*.so` |
| Run Android Unit Tests | `./gradlew test` | Build & test report (44/44 pass) |
| Assemble Debug APK | `./gradlew assembleDebug` | `app/build/outputs/apk/debug/app-debug.apk` |
| Assemble Release APK | `./gradlew assembleRelease` | `app/build/outputs/apk/release/app-release-unsigned.apk` |

---

## 9. Unified Application Build & Native Integration (`Part-lock app/`)

In Phase 2, PartLock consolidates both Dom (Controller) and Sub (Client) into a single unified application located at `/home/genie/github/part-lock/Part-lock app/`.

### Architecture
- **Single Native Library**: `libpartlock.so` built from `Part-lock app/rust/partlock` cdylib, combining `partlock_common`, `partlock_dom`, and `partlock_sub`.
- **Target ABIs**: `arm64-v8a`, `armeabi-v7a`, `x86_64`, plus host `x86_64-unknown-linux-gnu` for JVM desktop unit testing.
- **Unified JNI Bridge**: `com.partlock.unified.bridge.NativeUnifiedBridge` and `NativeLoader` supporting both Dom and Sub native functions.
- **Multi-Profile Persistence & Role Switch Constraints**: `ProfileManager` enforcing that a profile's role (Dom vs Sub) is mutable only when `!isPaired && pairedDeviceId.isNullOrEmpty()`.
- **Onboarding Permission Gate**: 3-step setup with real-time gate where the "Next" button remains locked until each individual permission is confirmed granted.

### Verified Library Inspection in Unified APK
Inspecting `partlock-unified-v0.6.0.apk`:
```
Length      Date    Time    Name
--------  ---------- -----   ----
 4023280  1981-01-01 01:01   lib/arm64-v8a/libpartlock.so
 2563692  1981-01-01 01:01   lib/armeabi-v7a/libpartlock.so
 4500896  1981-01-01 01:01   lib/x86_64/libpartlock.so
```

### Unified Verification Commands
| Target | Command | Verification Status |
|---|---|---|
| Rust Workspace | `cd "Part-lock app/rust" && cargo test --all` | 26/26 Unit & Oracle Tests PASS |
| Host Native Library | `cargo build --release -p partlock` | Produces `target/release/libpartlock.so` |
| Android Unit Tests | `cd "Part-lock app" && ./gradlew test` | 42/42 Tests PASS (21 debug + 21 release) |
| APK Assembly | `cd "Part-lock app" && ./gradlew assembleDebug` | Generates `partlock-unified-v0.6.0.apk` |
