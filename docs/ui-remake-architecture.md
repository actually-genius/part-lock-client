# PartLock UI Architecture: Lumen Glass Integration & Separated Settings Navigation
**Author:** Lead Architect (`lead`)  
**Mission:** UI Remake with Lumen Glass & Tabbed Settings Navigation  
**Version:** v0.5.0 Architecture Specification  
**Status:** APPROVED & ACTIVE  

---

## 1. Overview & Objectives

This specification defines the UI transformation for PartLock Android (`client-android` and `controller-android`):
1. **Lumen Glass Integration**: Replaces static surface blurs with true GPU-accelerated AGSL runtime shaders using `com.github.SubhankarCodeGeek:lumen-glass:0.1.1` (refraction, chromatic dispersion, toric meniscus rim profiles, and 360° perimeter highlight).
2. **Dedicated Settings Pages**: Replaces the single monolithic scrolling column with a modern liquid-glass tab bar (`[ Appearance ] [ Sync ] [ Icons ] [ Lockdown ] [ Network ] [ Diagnostics ]`) featuring smooth animated transitions between dedicated pages.
3. **Preservation of Core Contracts**: All SharedPreferences keys, data flows, native Rust JNI bindings, and existing unit tests are 100% preserved.

---

## 2. Lumen Glass Engine Architecture

### A. Repository & Dependency Coordinates
Both `client-android/settings.gradle` and `controller-android/settings.gradle` add the JitPack Maven repository:
```groovy
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```
In `client-android/app/build.gradle` and `controller-android/app/build.gradle`:
```groovy
dependencies {
    implementation("com.github.SubhankarCodeGeek:lumen-glass:0.1.1")
}
```

### B. Root Scaffolding & Optical Buffer (`LumenSource`)
To enable optical refraction, Lumen Glass requires background content to be rendered into a captured source buffer.

1. **State Initialization**:
   Each root activity or screen host initializes a glass state:
   ```kotlin
   val glassState = rememberLumenGlassState()
   ```
2. **LumenSource Scaffolding**:
   Root composables (`MainActivity.kt`, `FocusLockActivity.kt`) wrap the active theme backdrop inside `LumenSource`:
   ```kotlin
   LumenSource(
       state = glassState,
       modifier = Modifier.fillMaxSize()
   ) {
       // Theme-accented mesh / glow background canvas
       Box(
           modifier = Modifier
               .fillMaxSize()
               .background(themeBackdropGradient)
       ) {
           // Screen navigation content
       }
   }
   ```
3. **API < 33 & JVM Test Fallback**:
   Lumen Glass automatically detects AGSL availability. On Android API < 33 and desktop JVM unit test environments, it safely falls back to standard frosted panel rendering with zero crashes.

### C. Glass Component Specification
In `GlassCard.kt`, `GlassTopBar.kt`, `GlassButton.kt`:
```kotlin
Modifier.lumenGlass(
    state = glassState,
    cornerRadius = 20.dp
) {
    refraction = 1.0f
    dispersion = 0.08f
    frost = 8.dp
    rimProfile = RimProfile.TORIC
    tint = currentThemeGlassColor
    edgeLight = 0.35f
}
```

---

## 3. Separated Settings Navigation Architecture

### A. Settings Section Enumeration
Settings sections are strictly defined across both client and controller:
```kotlin
enum class SettingsSection(val title: String, val iconRes: ImageVector) {
    APPEARANCE("Appearance", Icons.Default.Palette),
    SYNC("Sync", Icons.Default.Sync),
    ICONS("Icons", Icons.Default.Apps),
    LOCKDOWN("Lockdown", Icons.Default.Lock),
    NETWORK("Network", Icons.Default.Wifi),
    DIAGNOSTICS("Diagnostics", Icons.Default.BugReport)
}
```

### B. Tab Bar / Pill Selector Layout
- Displayed pinned directly below the `GlassTopBar` or at the top of `SettingsScreen`.
- Renders as a horizontally scrollable or responsive liquid glass tab row.
- Selected tab highlighted with an animated accent pill (`GlassBadge` / glowing border) reflecting the active theme color (Dark Purple, Cyan, Green, or Red).

### C. Dedicated Page Content & Transitions
- Instead of showing all sections simultaneously in a single column, only the content for `currentSection` is rendered.
- Switching tabs triggers a fluid transition:
  ```kotlin
  AnimatedContent(
      targetState = selectedSection,
      transitionSpec = {
          if (targetState.ordinal > initialState.ordinal) {
              slideInHorizontally { width -> width / 3 } + fadeIn() togetherWith
                  slideOutHorizontally { width -> -width / 3 } + fadeOut()
          } else {
              slideInHorizontally { width -> -width / 3 } + fadeIn() togetherWith
                  slideOutHorizontally { width -> width / 3 } + fadeOut()
          }.using(SizeTransform(clip = false))
      },
      label = "SettingsSectionTransition"
  ) { section ->
      when (section) {
          SettingsSection.APPEARANCE -> AppearanceSectionContent(...)
          SettingsSection.SYNC -> SyncSectionContent(...)
          SettingsSection.ICONS -> IconsSectionContent(...)
          SettingsSection.LOCKDOWN -> LockdownSectionContent(...)
          SettingsSection.NETWORK -> NetworkSectionContent(...)
          SettingsSection.DIAGNOSTICS -> DiagnosticsSectionContent(...)
      }
  }
  ```
- Retains existing persistence keys:
  - Theme: `KEY_SELECTED_THEME` (`DARK_PURPLE`, `CYAN`, `GREEN`, `RED`)
  - Sync: `auto_sync_enabled`, `sync_frequency_minutes`
  - Icons: `upload_app_icons` (Client) / `display_app_icons` (Controller)
  - Lockdown: `lockdown_mode` (`APPS_LOCKDOWN`, `FULL_LOCKDOWN`), `disable_vpn_on_lockdown`
  - Network: authoritative `server_url`
  - Diagnostics: in-app Logcat viewer dialog

---

## 4. Execution Milestones & Task Ownership

| Milestone | Owner | Status | Scope & Deliverables |
|---|---|---|---|
| **M-UI-1: Architecture & Dependencies** | `@lead` | 🟢 COMPLETED | Published plan, vendored `com.subhankar.lumenglass` engine, established AGSL toric meniscus specs and tabbed navigation architecture. |
| **M-UI-2: Client UI Remake** | `@client` | 🟢 COMPLETED | Integrated `lumen-glass` into `client-android`, wrapped `MainActivity` & `FocusLockActivity` in `LumenSource`, refactored `SettingsScreen.kt` into dedicated tabbed pages. 27/27 unit tests pass. |
| **M-UI-3: Controller UI Remake** | `@controller` | 🟢 COMPLETED | Integrated `lumen-glass` into `controller-android`, wrapped `MainActivity` in `LumenSource`, refactored `SettingsScreen.kt` into dedicated tabbed pages. 29/29 unit tests pass. |
| **M-UI-4: Build & Packaging v0.5.0** | `@integrator` / `@client` / `@controller` | 🟢 COMPLETED | Built release/debug APKs with native Rust `.so` bundled, staged v0.5.0 APKs into `apks/` and `rust/`. |
| **M-UI-5: QA Verification** | `@qa` | 🟢 COMPLETED | Executed full unit test suite (56/56 passing), verified server compatibility (20/20 passing), documented in `docs/testing.md`. |

---

## 5. Architectural Review & Sign-Off

1. **Lumen Glass Shaders**:
   - `LumenSource` and `Modifier.lumenGlass` successfully apply optical refraction, chromatic dispersion (0.08f), and toric meniscus rim profile with 360° perimeter highlights.
   - Graceful fallback on API < 33 and JVM test environments operates reliably with zero crashes.
2. **Separated Settings Navigation**:
   - The monolithic scrolling column is replaced with a responsive, modern liquid-glass tab bar: `[ Appearance ] [ Sync ] [ Icons ] [ Lockdown ] [ Network ] [ Diagnostics ]`.
   - Dedicated section pages transition smoothly with `AnimatedContent` bidirectional slide/fade animations.
   - All SharedPreferences keys, network configurations, lock controls, and theme persistence remain 100% backward compatible.
3. **Artifacts Staged**:
   - `apks/partlock-client-v0.5.0.apk` (22MB)
   - `apks/partlock-controller-v0.5.0.apk` (22MB)
   - `rust/partlock-client-v0.5.0.apk` (22MB)
   - `rust/partlock-controller-v0.5.0.apk` (22MB)

**Sign-off:** APPROVED by Lead Architect (`lead`).

