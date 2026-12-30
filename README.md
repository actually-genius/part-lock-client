# PartLock — Unified Android Application

[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-purple.svg)](https://kotlinlang.org)
[![Rust](https://img.shields.io/badge/Rust-1.80%2B-orange.svg)](https://www.rust-lang.org)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-2024.10.00-blue.svg)](https://developer.android.com/jetpack/compose)
[![Liquid Glass](https://img.shields.io/badge/UI-Lumen%20Glass%20AGSL-cyan.svg)](https://github.com/SubhankarCodeGeek/lumen-glass)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)

**PartLock** is a mutual study accountability and digital focus ecosystem. This repository contains the **Unified PartLock Android Application**, which brings both **Dom** (Controller) and **Sub** (Client) roles together into a single application with multi-profile parallel concurrency, a sequential permission gate, and an embedded native Rust core.

> [!NOTE]
> The legacy standalone separate applications are preserved on the [`Legacy`](https://github.com/actually-genius/part-lock-client/tree/Legacy) branch.

---

## 📱 Previews

| Dom Profile | Sub Device | Focus Lock Control |
| :---: | :---: | :---: |
| <img src="docs/01-launch.png" width="220" alt="Dom Profile" /> | <img src="docs/02-sub-device.png" width="220" alt="Sub Device" /> | <img src="docs/03-lock-controls.png" width="220" alt="Lock Controls" /> |

| App Inventory & Rules | Tamper & Security Alerts |
| :---: | :---: |
| <img src="docs/04-app-rules.png" width="220" alt="App Inventory & Rules" /> | <img src="docs/05-tamper-alerts.png" width="220" alt="Tamper Alerts" /> |

---

## 🌟 Key Features

### 1. 🎭 Dom & Sub Dual Role Engine
- **Dom (Supervising Partner):** Pairs with partner devices, reviews installed apps, cryptographically signs lock/unlock commands via NIST P-256 ECDSA, and monitors real-time tamper alerts.
- **Sub (Study Device):** Enforces foreground app restrictions, displays floating focus lock overlays (`SYSTEM_ALERT_WINDOW`), launches allowed apps, and enforces an offline-resilient 72-hour hardware failsafe timer.

### 2. ⚡ Multi-Profile Parallel Architecture
- A single physical phone can host **multiple profiles** concurrently.
- Each profile is assigned either the **Dom** or **Sub** role.
- **True Parallel Execution:** A device can act as the **Dom of device A** and simultaneously as the **Sub of device B**. The Sub foreground service continues running its lock enforcement and 72-hour timer in the background without interruption while the user operates their Dom dashboard.

### 3. 🛡️ 3-Step Onboarding Wizard with Sequential Permission Gate
On first launch or when tapping **`+` (Add Profile)**:
1. **Role Selection:** Choose between **Dom** or **Sub**. (Role is changeable later in Settings **only if the profile is currently unpaired**).
2. **Step-by-Step Permission Gate:** Permissions are requested **strictly one by one** with informative guidance cards. The **"Next"** button remains locked until the current permission is confirmed granted:
   - **Sub:** Overlay (`SYSTEM_ALERT_WINDOW`), Usage Access (`PACKAGE_USAGE_STATS`), Notifications (`POST_NOTIFICATIONS`), Battery Optimization exemption.
   - **Dom:** Notifications (high-priority tamper alerts), Battery Optimization exemption.
3. **Server Setup:** Enter the relay server URL with an instantaneous live latency ping test before finishing onboarding.

### 4. 💎 Liquid Glass UI with Lumen Glass
- Powered by `com.subhankar.lumenglass` AGSL runtime shaders with toric meniscus refraction, `0.08f` chromatic dispersion, 360° perimeter highlights, and automatic frost fallback on API < 33.
- **7-Tab Separated Settings:** `[ Appearance ] [ Sync ] [ Icons ] [ Lockdown ] [ Network ] [ Diagnostics ] [ Profile & Role ]`.

### 5. 🦀 Embedded Native Rust Core (`rust/`)
- Compiled via `cargo-ndk` into a single unified shared library `libpartlock.so` across `arm64-v8a`, `armeabi-v7a`, and `x86_64`.
- **`common`:** NIST P-256 ECDSA key generation & verification, AES-256-GCM encryption/decryption, SHA-256 Canonical JSON hashing.
- **`dom`:** Multi-account persistence, pairing confirmation, and signed action dispatch.
- **`sub`:** 72-hour failsafe clamp bounds, inventory delta hashing, and token storage.

---

## 🏛️ System Architecture

```text
┌────────────────────────────────────────────────────────────────────────┐
│                        PartLock Unified Android                        │
│                 (Jetpack Compose + Lumen Glass Engine)                 │
├───────────────────────────────────┬────────────────────────────────────┤
│           Dom Profiles            │            Sub Profiles            │
│   • Multi-Device Supervision      │   • Floating Lock Overlay          │
│   • App Whitelist/Blacklist Push  │   • UsageStats Foreground Monitor  │
│   • Real-Time Tamper Alerts       │   • 72h Offline Failsafe Clamp     │
│   • Cryptographic Action Signer   │   • Encrypted App Auto-Sync        │
├───────────────────────────────────┴────────────────────────────────────┤
│             com.partlock.unified.bridge.NativeUnifiedBridge            │
│                                  │ (JNI)                               │
│                                  ▼                                     │
│                     rust/partlock (libpartlock.so)                     │
│      [partlock-common]     [partlock-dom]     [partlock-sub]           │
└──────────────────────────────────┬─────────────────────────────────────┘
                                   │ HTTPS / WebSockets
                                   ▼
                ┌─────────────────────────────────────┐
                │        Node.js Relay Server         │
                │ (https://github.com/actually-genius/│
                │             part-lock)              │
                └─────────────────────────────────────┘
```

---

## 📂 Project Structure

```text
.
├── app/                  # Android application module (Kotlin + Compose)
│   ├── src/main/java/com/partlock/unified/
│   │   ├── bridge/       # NativeUnifiedBridge JNI bindings & loader
│   │   ├── dom/          # Dom screens, pairing, app manager, focus control
│   │   ├── sub/          # Sub screens, overlay manager, focus service, sync
│   │   ├── onboarding/   # 3-step wizard with sequential permission gates
│   │   ├── profile/      # Multi-profile manager & role-switch invariants
│   │   └── ui/           # Lumen Glass components, theme, & 7-tab Settings
│   └── src/test/         # 56 JVM unit tests (Dom, Sub, Profile, JNI)
├── rust/                 # Embedded Rust Cargo workspace
│   ├── Cargo.toml        # Workspace manifest
│   ├── common/           # NIST P-256, AES-256-GCM, Canonical JSON
│   ├── dom/              # Dom account store, pairing, command signing
│   ├── sub/              # Sub token store, 72h failsafe clamping, sync engine
│   └── partlock/         # Unified cdylib generating libpartlock.so (34 JNI exports)
├── docs/                 # Architecture diagrams, migration logs, & specifications
├── build.gradle          # Root Gradle build script
├── settings.gradle       # Root settings configuration
└── gradle.properties     # JVM & AndroidX compiler properties
```

---

## 🛠️ Building & Running

### Requirements
- **Android Studio:** Hedgehog (2023.1.1) or newer.
- **Android SDK:** `compileSdk 34`, `minSdk 26` (Android 8.0+).
- **Rust Toolchain:** `stable` with `cargo-ndk` (for native compilation).
- **NDK:** 26.3.11579264 or compatible.

### Open in Android Studio
1. Clone the repository:
   ```bash
   git clone https://github.com/actually-genius/part-lock-client.git
   ```
2. Open the cloned folder directly in Android Studio (`File > Open...`).
3. Android Studio will automatically configure the Gradle project and detect the `:app` module.

### Command-Line Build & Testing
```bash
# Run all JVM unit tests (56 tests)
./gradlew test

# Run native Rust workspace tests (26 tests)
cd rust && cargo test --all && cd ..

# Assemble debug APK (bundles libpartlock.so for arm64-v8a, armeabi-v7a, x86_64)
./gradlew assembleDebug
```

---

## 📦 Releases

Prebuilt APKs are available on the [Releases](https://github.com/actually-genius/part-lock-client/releases)
