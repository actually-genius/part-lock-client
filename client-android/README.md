# PartLock Client (Partner Android App)

The Android focus application installed on the partner's study phone.

## Key Capabilities
1. **FocusEnforcementService:** Foreground monitoring service that tracks active applications using `UsageStatsManager`.
2. **FocusLockActivity:** Fullscreen dark-mode Jetpack Compose overlay shown when a restricted application is opened.
3. **Allowed Apps Access:** Allows the user to launch permissible applications (such as Phone, Calculator, Notes) directly from the lock overlay.
4. **Offline 3-Day Fail-Safe:** Built-in hardware `AlarmManager` triggers local unlock after 72 hours, guaranteeing the partner is never trapped.
5. **Tamper & Bypass Monitor:** Detects when overlay permissions are revoked or when Settings is opened to force-stop the app, immediately dispatching alerts to the controller.
6. **Xiaomi / MIUI Optimization Helper:** Guides user to enable Autostart and set Battery Saver to "No Restrictions".
