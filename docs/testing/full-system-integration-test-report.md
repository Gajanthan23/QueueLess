# QueueLess – Full System Integration Test Report

**Test Date:** 2026-12-01  
**Branch:** `feature/project-setup` (synced with `main` at `d4bb58b`, plus `QueueLessServer` startup cleanup fix and `FullSystemIntegrationTest`)  
**Java / Maven Environment:** Java `21.0.7` (`--release 21`), Apache Maven `3.9.9`  
**Build & Test Command:** `mvn clean verify`  
**Result:** `BUILD SUCCESS` — **220 tests run, 0 failures, 0 errors, 0 skipped** across 34 test classes

---

## 1. Integrated Modules Verified

| Module | Package / Entry Point | Role in Full System |
| :--- | :--- | :--- |
| **TCP Client & Message Protocol** | `com.queueless.client`, `com.queueless.common.MessageProtocol` | Newline-delimited UTF-8 JSON framing (`65,536`-byte max frame), `requestId` correlation, `CustomerClient`, `StaffClient`, `TcpClient` |
| **Java NIO Central Server** | `com.queueless.server.QueueLessServer`, `NioServer`, `ClientHandler`, `RequestHandler` | Single-threaded `Selector` event loop on TCP port `9090`, raw-byte per-channel frame reassembly, lifecycle coordination |
| **Queue Engine & Adapter** | `com.queueless.queue.QueueManager`, `QueueRequestHandler`, `com.queueless.model.*` | Authoritative in-memory thread-safe FIFO queue state, per-service locks, token lifecycle (`WAITING`, `CALLED`, `SERVED`, `SKIPPED`) |
| **UDP Broadcast Discovery** | `com.queueless.network.discovery.*` | Zero-configuration LAN server discovery on UDP port `8888`, advertising actual bound TCP port |
| **UDP Multicast Announcements** | `com.queueless.network.multicast.*` | Real-time `TOKEN_CALLED` and `COUNTER_ASSIGNED` announcements on `230.0.0.1:8889` (TTL `1`) |
| **Java Swing + FlatLaf Frontend** | `com.queueless.ui.CustomerApplication`, `StaffApplication` | Blue-and-white FlatLaf desktop portals executing all network calls off the Swing EDT via `SwingWorker` |

---

## 2. Automated Full-System Test Cases (`FullSystemIntegrationTest`)

All 8 full-system test scenarios in `src/test/java/com/queueless/integration/FullSystemIntegrationTest.java` run against the real `QueueLessServer` stack (no mocked server components):

| # | Test Case | Expected Result | Actual Result |
| :--- | :--- | :--- | :--- |
| 1 | `configurationIsConsistentAcrossModules` | TCP (`9090`), UDP Discovery (`8888`), and UDP Multicast (`230.0.0.1:8889`) ports are distinct; server, customer UI, and staff UI share exact service IDs (`REGISTRATION`, `CASHIER`, `ADVISORY`) and `TokenStatus` values; all 10 `RequestType`s are supported. | **PASS** (`0.033s`) |
| 2 | `completeCustomerAndStaffWorkflowThroughSwingApplications` | Customer discovers server via UDP Broadcast, connects over TCP to the advertised port, selects `REGISTRATION`, enters name, joins queue (`A001`), views position/wait time, Staff discovers & views `A001` in waiting table, calls next token to `COUNTER-1`, `QueueManager` transitions `A001` to `CALLED`, server publishes UDP Multicast, Customer banner displays `YOUR TOKEN A001 IS CALLED`, Staff marks `A001` `SERVED` and skips `A002` with reason `"Customer absent"`. | **PASS** (`1.254s`) |
| 3 | `concurrentCustomersAndStaffStayConsistent` | 24 simultaneous customer joins across `REGISTRATION` and `CASHIER` produce 24 unique sequential tokens (`A001`–`A012`, `B001`–`B012`); 4 racing staff `callNextToken` calls receive distinct FIFO tokens (`A001`–`A004`); 6 threads racing on one counter allow exactly 1 winner; 6 duplicate `markTokenServed` calls succeed exactly once. | **PASS** (`0.068s`) |
| 4 | `rawTcpFramingAndRobustness` | A single `JOIN_QUEUE` split across 3 TCP writes is reassembled; 3 coalesced frames in 1 write return 3 correlated responses in order; malformed JSON, unknown request type, missing payload field, invalid service, and blank customer name return `ERROR` without breaking the connection; abrupt mid-frame disconnect and `>64 KiB` oversized frames close only the offending channel while healthy clients continue working. | **PASS** (`0.191s`) |
| 5 | `multicastReachesAllSubscribersAndOnlyOnSuccess` | 3 concurrent `MulticastListener` subscribers each receive `TOKEN_CALLED` (`B001`, `CASHIER`, `CASH-1`); failed `CALL_NEXT_TOKEN` calls (empty queue, busy counter) emit zero multicast datagrams. | **PASS** (`1.468s`) |
| 6 | `serverShutdownIsHandledByClientsAndUi` | Stopping `QueueLessServer` causes connected `CustomerClient`, `StaffClient`, and `CustomerApplication` UI to detect disconnection cleanly and display `ERROR` state without crashing; UDP discovery times out, TCP port is released, and restarting `QueueLessServer` on the same port succeeds with fresh in-memory state. | **PASS** (`0.690s`) |
| 7 | `discoveryTimeoutAndManualFallback` | Discovery against an unreachable port times out cleanly (`Optional.empty()` / `TcpClientException`); TCP connection to a closed port fails cleanly; `discoverAndConnectWithFallback` connects to the fallback host/port and executes queue operations. | **PASS** (`1.338s`) |
| 8 | `failedStartReleasesResourcesAndCanBeRetried` | When the configured TCP port is already bound, `QueueLessServer.start()` throws `IOException` and leaves no orphaned `DiscoveryServer` running; once the port is freed, calling `start()` again succeeds. | **PASS** (`0.098s`) |

---

## 3. Manual Cross-Process Verification

In addition to the automated JUnit suite, the system was manually verified across separate OS processes using the default production ports (`9090`, `8888`, `230.0.0.1:8889`):

1. **Central Server Process (`QueueLessServer`):** Started via `java -cp target\classes com.queueless.server.QueueLessServer`. Confirmed binding of UDP Discovery (`8888`), UDP Multicast (`230.0.0.1:8889`), and Java NIO TCP (`9090`).
2. **Separate Client Driver (`ManualDriver.java`):**
   - Discovered `QueueLessCentralServer` via `DiscoveryClient` (`latency=26ms`, `fallback=false`).
   - Joined `REGISTRATION` queue as `"Manual Tester"` -> issued `A001` (`position=1`, `wait=0min`).
   - Staff retrieved waiting queue (`[A001]`), called `A001` to `COUNTER-1`.
   - `MulticastListener` received `{"type":"TOKEN_CALLED","tokenNumber":"A001","serviceId":"REGISTRATION","counterId":"COUNTER-1"}`.
   - Staff marked `A001` as `SERVED`.
   - Verified error paths: duplicate `markTokenServed` (`ERROR: Token A001 must be CALLED before marking served`), empty queue `callNextToken` (`ERROR: No waiting tokens for serviceId: REGISTRATION`), invalid service (`ERROR: Unknown serviceId: NOPE`), and unknown token (`ERROR: Unknown tokenNumber: Z999`).
   - Process exited cleanly with `JAVA EXIT CODE: 0` (`MANUAL RUN: OK`).
3. **Desktop GUI Launch Smoke Check:** Launched `CustomerApplication` and `StaffApplication` with FlatLaf (`flatlaf-3.5.4.jar`) on Java 21; both processes initialized cleanly with zero stdout/stderr exceptions.

---

## 4. Fix Applied During Integration Testing

- **`QueueLessServer.start()` Resource Cleanup on Bind Failure:**
  - Updated `src/main/java/com/queueless/server/QueueLessServer.java` so that if `nioServer.bind()` throws an `IOException` (e.g., port already in use), `stop()` is called immediately to reset `started = false` and release resources, allowing `start()` to be safely retried once the port is available.

---

## 5. Known Limitations & Operational Notes

1. **In-Memory Queue Persistence:** `QueueManager` stores all queues, tokens, and skip history in memory for the lifetime of the server process; restarting `QueueLessServer` resets token sequences to `001`.
2. **Multicast Singleton Port Sharing in Same JVM:** `QueueLessServer` uses `MulticastManager.getInstance()` (`230.0.0.1:8889`). Running multiple `QueueLessServer` instances concurrently inside the same JVM shares that singleton publisher, though in normal deployment one central server runs per host.
3. **LAN / Wi-Fi Multicast & Broadcast Filtering:** Physical multi-machine LAN deployments require Windows Defender Firewall rules allowing TCP `9090`, UDP `8888`, and UDP `8889`, as well as a router/hotspot without AP Client Isolation.
4. **Swing GUI Visual Inspection:** Automated tests and smoke launches verify Swing component state, EDT threading, and process startup, while visual pixel/layout inspection requires interactive desktop viewing.
