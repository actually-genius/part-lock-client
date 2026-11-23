# Unified PartLock Application Architecture: Dom & Sub Multi-Profile System
**Author:** Lead Architect (`lead`)  
**Mission:** Unified Part-lock app (Dom & Sub Multi-Profile Glass Application)  
**Target:** `/home/genie/github/part-lock/Part-lock app/`  
**Version:** v0.6.0  
**Status:** APPROVED & ACTIVE  

---

## 1. Executive Summary & Core Requirements

The **Part-lock app** consolidates `client-android` and `controller-android` into a single, unified, multi-profile Android application:
1. **Terminology**:
   - **Dom** (formerly Controller): Supervises devices, issues cryptographically signed lock/unlock/policy commands, monitors tamper alerts, inspects application inventory.
   - **Sub** (formerly Client): Enforces focus lockdown, foreground overlay, failsafe 72-hour clamp, app inventory hashing, and auto-sync.
2. **First-Time / Add-Profile ("+") Onboarding Wizard**:
   - **Step 1: Role Selection**: Choose "Dom" or "Sub".
     - *Role Switch Constraint*: Role can be changed later in Settings ONLY IF the profile is not paired/connected to any partner device.
   - **Step 2: Step-by-Step Permission Gate**: Prompts required permissions one by one. Each step explains what the permission does with a dedicated card. The "Next" button remains disabled until the permission is granted.
     - *Sub*: Overlay (`SYSTEM_ALERT_WINDOW`), Usage Access (`PACKAGE_USAGE_STATS`), Notifications (`POST_NOTIFICATIONS`), Battery Optimization Exemption.
     - *Dom*: Notifications (`POST_NOTIFICATIONS`), Battery Optimization Exemption.
   - **Step 3: Server Address Setup**: Server URL configuration with live "Test Connection" ping. Successful validation finishes onboarding and activates profile.
3. **Multi-Profile Parallel Engine**:
   - Device can host multiple independent profiles (e.g. "Work Dom", "Personal Sub").
   - A single device can be the Dom of one device while concurrently being the Sub of another device.
   - Sub foreground service (`FocusEnforcementService`) runs continuously in the background even if user is viewing a Dom profile UI.
4. **Liquid Glass UI**:
   - Built with vendored `com.subhankar.lumenglass` AGSL runtime shaders (toric meniscus refraction, chromatic dispersion 0.08f, perimeter highlight, API < 33 fallback).
   - Separated tabbed settings: `[ Appearance ] [ Sync ] [ Icons ] [ Lockdown ] [ Network ] [ Diagnostics ] [ Profile & Role ]`.
5. **Unified Native Rust Crate**:
   - Single `libpartlock.so` bundling both Dom and Sub native engines and JNI bridge.

---

## 2. Directory & Workspace Structure

```
Part-lock app/
├── build.gradle
├── settings.gradle
├── gradle.properties
├── gradlew
├── gradlew.bat
├── gradle/wrapper/
│   ├── gradle-wrapper.jar
│   └── gradle-wrapper.properties
├── rust/                               # Unified Cargo workspace
│   ├── Cargo.toml
│   ├── common/                         # Shared cryptography, models, canonical JSON
│   ├── dom/                            # Dom business logic (formerly controller)
│   ├── sub/                            # Sub business logic (formerly client)
│   └── partlock/                       # Unified cdylib -> libpartlock.so
│       ├── Cargo.toml
│       └── src/
│           ├── lib.rs
│           ├── dom_jni.rs              # JNI symbols for com.partlock.unified.dom
│           └── sub_jni.rs              # JNI symbols for com.partlock.unified.sub
└── app/
    ├── build.gradle
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── java/
        │   │   ├── com/subhankar/lumenglass/   # Vendored Lumen Glass engine
        │   │   └── com/partlock/unified/
        │   │       ├── UnifiedApp.kt           # Application lifecycle
        │   │       ├── MainActivity.kt         # Navigation Host & Profile Switcher
        │   │       ├── bridge/
        │   │       │   ├── NativeUnifiedBridge.kt  # JNI bindings
        │   │       │   └── NativeLoader.kt         # .so loader (Host & Android)
        │   │       ├── profile/
        │   │       │   ├── Profile.kt              # Profile data model
        │   │       │   ├── ProfileRole.kt          # DOM, SUB
        │   │       │   └── ProfileManager.kt       # Multi-profile lifecycle & constraint logic
        │   │       ├── onboarding/
        │   │       │   ├── OnboardingWizard.kt     # 3-step guide
        │   │       │   ├── PermissionChecker.kt    # Real-time permission gate
        │   │       │   └── StepIndicator.kt
        │   │       ├── dom/                        # Dom screens (Supervise, AppManager, Alerts)
        │   │       │   ├── DomRootScreen.kt
        │   │       │   ├── DomPairingScreen.kt
        │   │       │   ├── DomFocusControlScreen.kt
        │   │       │   ├── DomAppManagerScreen.kt
        │   │       │   └── DomAlertsScreen.kt
        │   │       ├── sub/                        # Sub screens & services
        │   │       │   ├── SubRootScreen.kt
        │   │       │   ├── FocusLockActivity.kt
        │   │       │   ├── service/FocusEnforcementService.kt
        │   │       │   ├── receiver/BootReceiver.kt
        │   │       │   ├── receiver/PackageChangeReceiver.kt
        │   │       │   ├── receiver/FailsafeAlarmReceiver.kt
        │   │       │   └── sync/AutoSyncManager.kt
        │   │       ├── ui/
        │   │       │   ├── theme/                  # Liquid Glass theme system
        │   │       │   ├── components/             # GlassCard, GlassTopBar, GlassButton, ProfileSwitcherBar
        │   │       │   └── settings/
        │   │       │       └── UnifiedSettingsScreen.kt  # 7-tab separated settings
        │   │       └── utils/
        │   │           ├── XiaomiHelper.kt
        │   │           ├── VpnHelper.kt
        │   │           ├── AppScanner.kt
        │   │           ├── IconHelper.kt
        │   │           └── AppLogger.kt
        │   └── res/
        └── test/
            └── java/com/partlock/unified/
                ├── ProfileManagerTest.kt
                ├── RoleSwitchConstraintTest.kt
                └── NativeUnifiedBridgeTest.kt
```

---

## 3. Multi-Profile Data Schema & Invariants

```kotlin
package com.partlock.unified.profile

import java.util.UUID

enum class ProfileRole {
    DOM,
    SUB
}

data class Profile(
    val id: String = UUID.randomUUID().toString(),
    var name: String,
    var role: ProfileRole,
    var serverUrl: String = "",
    var isPaired: Boolean = false,
    var pairedDeviceId: String? = null,
    var pairedDeviceName: String? = null,
    // Cryptographic credentials
    var publicKey: String? = null,
    var privateKey: String? = null,
    var authToken: String? = null,
    var partnerPublicKey: String? = null,
    // Per-profile settings
    var autoSyncEnabled: Boolean = true,
    var autoSyncFrequencyMinutes: Int = 15,
    var uploadAppIcons: Boolean = true,   // Sub setting
    var displayAppIcons: Boolean = true,  // Dom setting
    var lockdownMode: String = "APPS_LOCKDOWN",
    var disableVpnOnLockdown: Boolean = false,
    var selectedTheme: String = "DARK_PURPLE",
    var createdAt: Long = System.currentTimeMillis()
)
```

### Role-Switch Constraint Invariant
1. A profile's role (Dom vs Sub) can only be switched if:
   `!profile.isPaired && profile.pairedDeviceId.isNullOrEmpty()`
2. If paired, the role selector in Settings is disabled with an explanatory banner:
   *"Role is locked while profile is paired to a device. Unpair or disconnect this profile to switch role."*

---

## 4. Step-by-Step Permission Gate Architecture

```mermaid
flowchart TD
    Start["Launch Onboarding / '+' Tapped"] --> Step1["Step 1: Role Selection\n(Select Dom or Sub)"]
    Step1 --> Step2["Step 2: Sequential Permission Gate"]
    
    subgraph Step2 ["Sequential Permission Prompts"]
        P1["Prompt Permission (i)\nDisplay rationale & action card"]
        P1 --> Check{"Is Granted?"}
        Check -- No --> Lock["'Next' button LOCKED\nUser taps 'Grant Permission'"]
        Lock --> SystemIntent["Open System Settings Intent"]
        SystemIntent --> P1
        Check -- Yes --> Unlock["'Next' button UNLOCKED\nAdvance to permission (i+1)"]
    end
    
    Step2 --> Step3["Step 3: Server Setup\n(Enter URL & Test Ping)"]
    Step3 --> Finish["Finish Onboarding\nActivate Profile in Main UI"]
```

### Required Permissions by Role
- **Sub Permissions**:
  1. `SYSTEM_ALERT_WINDOW` (Overlay): Enforces full-screen focus lock overlay over blocked apps.
  2. `PACKAGE_USAGE_STATS` (Usage Access): Inspects active foreground package.
  3. `POST_NOTIFICATIONS` (Notifications): Persistent foreground service notification & status alerts.
  4. `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (Battery Exemption): Ensures persistence on aggressive Android skins (Xiaomi/MIUI/HyperOS).
- **Dom Permissions**:
  1. `POST_NOTIFICATIONS` (Notifications): Real-time tamper alerts & status changes.
  2. `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (Battery Exemption): Continuous background WebSocket supervision.

---

## 5. Parallel Engine Execution Model

- **Foreground Overlay Service (`Sub`)**: When at least one Sub profile exists and is paired, `FocusEnforcementService` runs as an Android Foreground Service with continuous monitoring.
- **WebSocket Manager (`Dom & Sub`)**: Runs independent connections tagged with each profile's specific `authToken`/`clientToken` and device ID.
- **Top Profile Bar**:
  `[ Profile 1 (Dom) ▾ ] [ Profile 2 (Sub) ] [ + ]`
  Clicking a profile switches the active UI viewport without interrupting background services of other profiles.

---

## 6. Execution Milestones & Subagent Assignments

| Milestone | Owner | Status | Scope & Deliverables |
|---|---|---|---|
| **M-UNI-1: Architecture & Specs** | `@lead` | 🟢 COMPLETED | Published unified architecture, schema, role constraint, and directory layout. |
| **M-UNI-2: Unified Rust Workspace** | `@rust-arch` | 🟢 COMPLETED | Built `Part-lock app/rust/` with `common`, `dom`, `sub`, and `partlock` cdylib producing `libpartlock.so` (34 exported public JNI symbols; 26/26 tests PASS). |
| **M-UNI-3: Project Scaffolding & Onboarding** | `@integrator` | 🟢 COMPLETED | Scaffolded Gradle project in `Part-lock app/`, `ProfileManager` (Profile schema, parallel execution, role-switch constraint), 3-step `OnboardingWizard` with sequential locked permission gate, and `NativeUnifiedBridge`. |
| **M-UNI-4: Dom Module Migration** | `@controller` | 🟢 COMPLETED | Adapted controller screens into `com.partlock.unified.dom` (`DomRootScreen`, `DomPairingScreen`, `DomFocusControlScreen`, `DomAppManagerScreen`, `DomAlertsScreen`, `DomApiClient`). |
| **M-UNI-5: Sub Module Migration** | `@client` | 🟢 COMPLETED | Adapted client screens, `FocusEnforcementService`, `FocusLockActivity`, receivers, and auto-sync into `com.partlock.unified.sub` with 7-tab liquid glass settings. |
| **M-UNI-6: QA & Packaging** | `@qa` | 🟢 COMPLETED | Verified 26/26 Rust tests, 56/56 Android JVM unit tests, 20/20 server flow tests. Generated `partlock-unified-v0.6.0.apk` (22MB). |

---

## 7. Architectural Review & Lead Sign-Off

1. **Self-Contained Unified Application**:
   - `Part-lock app/` is fully independent with its own Gradle wrapper, Android `app/` module, and embedded Cargo workspace (`rust/`).
   - The frozen Node.js server (`server/server.js`, `server/store.js`) remains 100% untouched and fully compatible.
2. **Feature Invariants Strictly Maintained**:
   - **Dom & Sub Terminology**: Complete replacement across code, UI, and docs.
   - **Onboarding Wizard**: 3-step wizard with locked "Next" button until the active permission is granted.
   - **Role-Switch Constraint**: Enforced at the model, storage, and UI layers (`!isPaired && pairedDeviceId.isNullOrEmpty()`).
   - **Parallel Engine**: Multi-profile switcher allows simultaneous Dom supervision and Sub foreground service enforcement on a single device.
   - **Lumen Glass & 7-Tab Settings**: AGSL runtime shaders with toric meniscus profile and smooth AnimatedContent transitions across 7 dedicated settings pages.
3. **Artifacts Staged**:
   - `Part-lock app/partlock-unified-v0.6.0.apk` (22MB)
   - `apks/partlock-unified-v0.6.0.apk` (22MB)
   - `./partlock-unified-v0.6.0.apk` (22MB)

**Sign-off:** APPROVED & SIGNED OFF by Lead Architect (`lead`).

