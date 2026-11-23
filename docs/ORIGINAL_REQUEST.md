# Original User Request

## Initial Request — 2026-11-18T17:01:00Z

The user wants to overhaul the PartLock communication system because the current E2E implementation is unstable.

1. **Remove E2E Encryption**: Replace the E2E communication (which uses AES-256-GCM and ECDH P-256) with a more "reliable" communication method (e.g., standard secure HTTP with TLS/HTTPS, potentially with simpler token-based authentication if needed, but not full E2E payload encryption if it's causing stability issues).
2. **Fix Xiaomi Stability Issue**: The user reports that the previous (pre-E2E) version randomly stopped working on Xiaomi devices. This is likely due to Xiaomi's aggressive battery optimization, background service killing, or custom permission management. Please investigate the `client-android` code to identify why it might be failing on Xiaomi and implement a fix (e.g., better background service handling, request for specific permissions, or foreground service usage).

Current workspace: /home/genie/github/part-lock
Server entry: server/server.js
Client code: client-android/app/src/main/java/com/partlock/client/

## Follow-up — 2026-11-18T20:50:00Z

Approved task prompt:
The user wants to overhaul the PartLock communication system to replace unstable E2E encryption with standard secure HTTPS, and to resolve background service failures on Xiaomi devices.

Working directory: /home/genie/github/part-lock
Integrity mode: development

## Requirements

### R1. Communication Overhaul
Replace the existing E2E encryption (AES-256-GCM and ECDH P-256) with standard HTTPS/TLS communication. Propose and implement a suitable token-based authentication mechanism (e.g., JWT, simple API tokens). Any open-source code utilized must be MIT licensed.

### R2. Xiaomi Stability Fix
Investigate and resolve stability issues on Xiaomi devices, specifically focusing on background service management, battery optimization handling, and permission requirements. Utilize error logs and diagnostic methods for verification.

## Acceptance Criteria

### R1 Verification
- [ ] E2E encryption removed from both server and client.
- [ ] Communication secured via TLS/HTTPS.
- [ ] Token-based authentication implemented based on proposal.
- [ ] All utilized open-source dependencies are MIT licensed.

### R2 Verification
- [ ] Reproducible failure case identified for Xiaomi devices through logs and diagnostics.
- [ ] Fix implemented for background service/battery optimization.
- [ ] Stability fix verified using diagnostic logs and error report analysis.

## Follow-up — 2026-11-18T18:55:00Z

The previous Teamwork run performed an HTTPS migration, removing E2E encryption and implementing token-based authentication. Please:

1. Verify these changes were applied correctly to both the server and the client codebase in `/home/genie/github/part-lock`.
2. Build the project and generate the new APK files.
3. Provide the path to the APK files for the user.
4. Start the updated server and confirm it is running successfully.
