# PartLock Controller (Controller Android App)

The supervisor application installed on the accountability partner's Android phone.

## Key Capabilities
1. **App Manager:**
   - Visual catalog of all apps installed on the partner's phone.
   - Search bar and category filters (Social, Games, Entertainment, Productivity, System).
   - Instant allow/block toggles with "Study Mode" and "Allow All" presets.
   - Cryptographically signs policy updates with ECC before pushing to partner's phone.
2. **Focus Session Controller:**
   - Live session timer with countdown.
   - 3-Day Fail-Safe indicator.
   - Duration picker (1h, 2h, 4h, 8h, 24h, max 72h).
   - "Cryptographically Sign & Lock" and "Sign & Unlock" buttons.
3. **Tamper Alert Feed:**
   - Real-time notification feed of bypass attempts.
   - Emits high-priority Android notifications with sound and vibration.
4. **ECC Cryptographic Management:**
   - Generates and stores ECDSA P-256 (`secp256r1`) key pair.
   - Displays key fingerprint for one-to-one identity verification.
