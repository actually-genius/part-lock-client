# Part-Lock E2E Test Infrastructure Specification

## 1. Overview & Architecture

The Part-Lock End-to-End (E2E) Test Suite is an opaque-box, requirement-driven automated testing infrastructure designed to rigorously validate all security, cryptographic, multi-account, and lifecycle requirements across the system.

### Core Design Principles
1. **Zero External Dependencies (100% MIT Compliant)**:
   The entire test suite (`tests/e2e/`) is built exclusively on pure Node.js runtime built-ins:
   - `node:test`: Test execution runner, test stream composition, and native lifecycle hooks (`describe`, `it`, `before`, `after`).
   - `node:test/reporters`: Standard reporters (`spec`, `junit`, `tap`).
   - `node:assert/strict`: Strict type, deep equality, regex, and exception assertions.
   - `node:crypto`: NIST P-256 (`prime256v1`) keypair generation, ECDH key agreement, SHA-256 KDF, AES-256-GCM authenticated encryption/decryption, and ECDSA digital signatures.
   - `node:http`: Ephemeral port allocation, native HTTP requests, and streaming transfers.
   - `globalThis.WebSocket` & `globalThis.fetch`: Built-in Web standards for real-time and REST communications.
2. **Opaque-Box Testing**:
   Tests interact with the backend server and client/controller entities via exposed public network interfaces (HTTP REST APIs, `/ws` WebSocket frames) and standard cryptographic envelopes without inspecting or altering private internal implementation state.
3. **Progressive Testability & Isolation**:
   Every test file and test tier is fully self-contained. The test harness dynamically provisions ephemeral servers on auto-allocated TCP ports with isolated temporary database files, ensuring zero state pollution or port collisions between test executions.

---

## 2. Directory Layout & Test Artifacts

```
tests/e2e/
├── runner.js                      # Primary test runner CLI with tier routing, metrics, and summary reporting
├── helpers.js                     # Cryptographic primitives, ClientActor, ControllerActor, and server daemon lifecycle
├── tier1_features.test.js         # Tier 1: Feature Coverage (F1-F16 in isolation, 80 tests)
├── tier2_boundary.test.js         # Tier 2: Boundary & Corner Cases (Limits, malformed inputs, 80 tests)
├── tier3_combinations.test.js     # Tier 3: Cross-Feature Interactions (Pairwise combinations, 15 tests)
└── tier4_realworld.test.js        # Tier 4: Real-World Scenarios (End-to-end multi-actor workflows, 5 tests)
```

---

## 3. Test Runner CLI Usage

The primary entry point is `tests/e2e/runner.js`.

### Running All Tiers
```bash
node tests/e2e/runner.js --all
```

### Running Individual Tiers
```bash
# Tier 1: Feature Coverage (80 tests)
node tests/e2e/runner.js --tier=1

# Tier 2: Boundary & Corner Cases (80 tests)
node tests/e2e/runner.js --tier=2

# Tier 3: Cross-Feature Interactions (15 tests)
node tests/e2e/runner.js --tier=3

# Tier 4: Real-World Application Scenarios (5 tests)
node tests/e2e/runner.js --tier=4
```

### Supported CLI Flags
| Flag | Short | Description | Default |
|---|---|---|---|
| `--all` | `-a` | Run all test tiers (Tiers 1 through 4) | Active by default |
| `--tier=<1\|2\|3\|4>` | `-t <1-4>` | Filter execution to a single tier | All tiers |
| `--reporter=<spec\|junit\|tap>` | `-r` | Reporter format | `spec` |
| `--output=<file>` | `-o` | Redirect report output to a file | stdout |
| `--filter=<regex>` | `-f` | Filter test files or test descriptions | None |
| `--bail` | `-b` | Abort test run immediately upon first failure | false |
| `--port=<port>` | `-p` | Bind test server to a custom static port | Auto-allocated ephemeral port |
| `--no-server` | | Execute against an already running server daemon | false |
| `--verbose` | `-v` | Enable verbose process logging | false |

---

## 4. Feature Inventory Coverage Mapping

| Feature ID | Feature Name | Tier 1 (Coverage) | Tier 2 (Boundaries) | Tier 3 (Combinations) | Tier 4 (Real-World) |
|---|---|:---:|:---:|:---:|:---:|
| **F1** | Client ECC Keypair Generation | T1-F1-01 to 05 (5) | T2-B01-01 to 05 (5) | T3-COMB-01, 08 | T4-SCEN-01 |
| **F2** | Mutual Pairing Protocol | T1-F2-01 to 05 (5) | T2-B02-01 to 05 (5) | T3-COMB-02, 08, 09 | T4-SCEN-01, 02 |
| **F3** | Controller Verification Gate | T1-F3-01 to 05 (5) | T2-B03-01 to 05 (5) | T3-COMB-03, 07, 14 | T4-SCEN-01, 04 |
| **F4** | End-to-End App Encryption | T1-F4-01 to 05 (5) | T2-B04-01 to 05 (5) | T3-COMB-04, 12, 13 | T4-SCEN-01, 02 |
| **F5** | End-to-End App Decryption | T1-F5-01 to 05 (5) | T2-B05-01 to 05 (5) | T3-COMB-07, 12, 13 | T4-SCEN-01, 02 |
| **F6** | Pairing Backdoor Removal | T1-F6-01 to 05 (5) | T2-B06-01 to 05 (5) | T3-COMB-03 | T4-SCEN-04 |
| **F7** | Pure MIT Server Architecture | T1-F7-01 to 05 (5) | T2-B07-01 to 05 (5) | T3-COMB-11, 12 | T4-SCEN-01, 03 |
| **F8** | Multi-Account Data Model | T1-F8-01 to 05 (5) | T2-B08-01 to 05 (5) | T3-COMB-10, 13 | T4-SCEN-02 |
| **F9** | AccountManager Store | T1-F9-01 to 05 (5) | T2-B09-01 to 05 (5) | T3-COMB-01, 10 | T4-SCEN-02 |
| **F10** | Account Switcher UI | T1-F10-01 to 05 (5) | T2-B10-01 to 05 (5) | T3-COMB-01, 04, 06 | T4-SCEN-02 |
| **F11** | Clean State Reset on Switch | T1-F11-01 to 05 (5) | T2-B11-01 to 05 (5) | T3-COMB-01, 04, 06 | T4-SCEN-02 |
| **F12** | Client APK Build | T1-F12-01 to 05 (5) | T2-B12-01 to 05 (5) | T3-COMB-15 | — |
| **F13** | Controller APK Build | T1-F13-01 to 05 (5) | T2-B13-01 to 05 (5) | T3-COMB-15 | — |
| **F14** | Local Server Daemon Execution | T1-F14-01 to 05 (5) | T2-B14-01 to 05 (5) | T3-COMB-05, 10, 15 | T4-SCEN-01, 05 |
| **F15** | Waydroid Environment & Installation | T1-F15-01 to 05 (5) | T2-B15-01 to 05 (5) | — | — |
| **F16** | MIT License Verification | T1-F16-01 to 05 (5) | T2-B16-01 to 05 (5) | — | — |

**Total Test Count**:
- Tier 1: 80 Tests
- Tier 2: 80 Tests
- Tier 3: 15 Tests
- Tier 4: 5 Scenarios
- **Total**: **180 Comprehensive Automated Tests**

---

## 5. Simulators & Test Utilities (`tests/e2e/helpers.js`)

### 5.1 `ClientActor`
Simulates the Android client device (`com.partlock.client`):
- Generates NIST P-256 EC keypair using standard SPKI/PKCS#8 encodings.
- Initiates mutual pairing via `POST /api/pair/init`.
- Completes ECDH key agreement with verified controller public key.
- Computes SHA-256 KDF: $\text{AesKey} = \text{SHA-256}(\text{SharedSecret} \mathbin{\Vert} \text{UTF-8}("PartLock-E2E-v1"))$.
- Encrypts app inventory via AES-256-GCM with 12-byte random IV and 16-byte authentication tag.
- Posts encrypted payloads to `POST /api/devices/:id/apps`.
- Connects to `/ws` and handles `PAIRING_SUCCESS` and `COMMAND` events.
- Reports tamper events to `POST /api/devices/:id/alerts`.

### 5.2 `ControllerActor`
Simulates the supervisor controller app (`com.partlock.controller`):
- Manages multiple `ControllerAccount` profiles with isolated keypairs and server URLs.
- Executes clean account switching: closes WebSocket (code 1000), wipes in-memory caches, rebinds API credentials, and reconnects.
- Proves key ownership during pairing by signing confirmation payloads with ECDSA SHA-256.
- Obtains scoped `authToken` and passes `Authorization: Bearer <authToken>`.
- Fetches and decrypts opaque app inventories using derived ECDH symmetric key.
- Digitally signs `LOCK_DEVICE`, `UNLOCK_DEVICE`, and `UPDATE_POLICY` mutations.
- Receives live `TAMPER_ALERT` and `APPS_UPDATED` WebSocket events.

### 5.3 `startTestServer()`
Automated process supervisor:
- Dynamically finds an unoccupied TCP port.
- Creates an isolated ephemeral temporary directory with a fresh `data.json`.
- Spawns `node server/server.js` with `PORT` and `DATA_FILE`.
- Polls `/api/health` until HTTP 200 is returned.
- Provides `stop()` (clean SIGTERM/SIGKILL teardown) and `restart()` (for persistence and recovery testing).

---

## 6. Verification and Audit Rules

1. All tests must pass with zero failures:
   ```bash
   node tests/e2e/runner.js --all
   ```
2. Zero external npm dependencies in `tests/e2e/`:
   Only Node.js built-ins (`node:test`, `node:assert/strict`, `node:crypto`, `node:http`, etc.) are permitted.
3. 100% MIT compliance:
   Dependency trees must be completely free of non-MIT licensed software.
