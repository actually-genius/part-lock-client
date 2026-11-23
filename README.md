# PartLock Android Client Applications

# This Branch has been discontinued. please move to the main branch

This repository contains the native Android applications for the **PartLock** study accountability ecosystem:

1. **`client-android` (Partner's Study Phone):** Foreground focus lock, restricted app enforcement, allowed apps launcher, 3-day hardware fail-safe, and anti-tamper monitoring.
2. **`controller-android` (Accountability Partner Phone):** Remote app manager, ECDSA P-256 cryptographic action signer, focus session duration manager, and real-time tamper alert receiver.

---

## 🏛️ Ecosystem Overview

```
┌─────────────────────────────────────────┐               ┌─────────────────────────────────────────┐
│             client-android              │  WebSocket /  │           controller-android            │
│         (Partner's Study Phone)         │     HTTPS     │        (Accountability Partner)         │
│                                         │ <===========> │                                         │
│ • UsageStats app monitoring service     │    (Server)   │ • ECDSA P-256 private key generation    │
│ • Jetpack Compose lock overlay          │               │ • Cryptographically signs lock actions  │
│ • Independent ECC signature verification│               │ • Remote Allow / Block app catalogue    │
│ • Hardware AlarmManager 3-day fail-safe │               │ • Session countdown & duration controls │
│ • Tamper detection & real-time alerts   │               │ • Real-time tamper notifications        │
└─────────────────────────────────────────┘               └─────────────────────────────────────────┘
```

---

## 📂 Project Structure

* **[`client-android/`](./client-android)** — Target app installed on the device being locked.
  * Foreground service with `UsageStatsManager` monitoring.
  * System overlay (`SYSTEM_ALERT_WINDOW`) displaying forbidden app block screens.
  * `EccVerifier.kt` for local validation of controller ECDSA signatures before enacting locks.
  * Offline-resilient 72-hour `AlarmManager` failsafe.
  * See [client-android/README.md](./client-android/README.md) for details.

* **[`controller-android/`](./controller-android)** — Controller app used by the accountability partner.
  * Hardware-backed / Android KeyStore ECDSA P-256 (`secp256r1`) key pair management.
  * Cryptographic signing for `LOCK_DEVICE`, `UNLOCK_DEVICE`, and `UPDATE_POLICY`.
  * Real-time WebSocket connection to server relay for alerts and app lists.
  * See [controller-android/README.md](./controller-android/README.md) for details.

---

## 🔐 Cryptography & Safety Guarantees

* **ECDSA with Curve P-256 (`secp256r1`) + SHA-256**: The controller's private key never leaves the controller device. Signed payloads include timestamps and single-use nonces to eliminate replay attacks.
* **3-Day Local Fail-Safe Guarantee**: To prevent accidental lockouts or emergency issues, locks are strictly capped at 72 hours. An independent hardware alarm wakes up the client phone to unlock even if offline or in airplane mode.
* **Tamper & Bypass Alerts**: Revoking permissions or attempting to force-stop the client app in Android Settings immediately dispatches high-priority push alerts to the controller.

---

## 🛠️ Requirements & Building

* **Android Studio:** Hedgehog (2023.1.1) or newer recommended.
* **Android SDK:** `compileSdk 34`, `minSdk 26` (Android 8.0+).
* **Kotlin:** `2.0.21` with Jetpack Compose compiler.
* **Gradle:** 8.5.2+

### Quick Start:
1. Clone the repository:
   ```bash
   git clone https://github.com/actually-genius/part-lock-client.git
   ```
2. Open either `client-android` or `controller-android` as a project in Android Studio.
3. Configure the backend server address under settings (supports local LAN, Android emulator `10.0.2.2:3001`, or public server URL).
4. Build and install via Gradle or Android Studio:
   ```bash
   # Build client APK
   cd client-android && ./gradlew assembleDebug

   # Build controller APK
   cd controller-android && ./gradlew assembleDebug
   ```

---

## 🔗 Related Repositories

* [part-lock](https://github.com/actually-genius/part-lock) — Node.js WebSocket relay, pairing PIN coordinator, and signature verification backend.
