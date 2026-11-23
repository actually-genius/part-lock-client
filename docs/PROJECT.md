# Project: PartLock Overhaul

## Architecture
- Client-Controller-Server Android architecture.
- Replacing legacy E2E encryption (ECDH/AES) with HTTPS/TLS.
- Fixing background service management on Xiaomi/MIUI.

## Feature Inventory
| # | Feature | Description | Milestone | Source |
|---|---------|-------------|-----------|--------|
| 1 | TLS/HTTPS | Secure comms channel | M1 | Request |
| 2 | Token Auth | JWT/API token authentication | M1/M2 | Request |
| 3 | Remove E2E | Remove `ecc.js`, `ClientEccManager`, `ControllerEccManager` | M2 | Request |
| 4 | Xiaomi Fix | Xiaomi background persistence fix | M3 | Request |

## Milestones
| # | Name | Scope | Dependencies | Status |
|---|------|-------|-------------|--------|
| 1 | TLS & Auth Infra | Server API/TLS, Basic Client Conn | none | DONE |
| 2 | E2E Removal | Remove legacy crypto, Auth integration | M1 | DONE |
| 3 | Xiaomi Fix | FocusEnforcementService, XiaomiHelper | none | DONE |
| 4 | Integration | E2E Verification | M2, M3 | DONE |

## Interface Contracts
### Client ↔ Server
- REST API over HTTPS/TLS (Port 443/8443)
- Token Header `Authorization: Bearer <token>`
