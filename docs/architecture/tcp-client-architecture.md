# TCP Client Architecture (`com.queueless.client`)

**Owner:** Gajanthan – TCP Client Communication and Shared Message Protocol

---

## 1. Architectural Overview

The QueueLess TCP client layer provides a clean, reusable, and protocol-aware communication interface for both the **Customer Application** and the **Staff Application**. It strictly separates low-level socket lifecycle and byte-stream framing (`TcpClient`) from domain-level operations (`CustomerClient` and `StaffClient`) and wire serialization (`MessageProtocol`).

```text
+-------------------------------------------------------------------+
|               Future Swing UI / CLI Controllers                   |
+---------------------------------+---------------------------------+
                                  |
            +---------------------+---------------------+
            |                                           |
            v                                           v
+-----------------------+                   +-----------------------+
|    CustomerClient     |                   |      StaffClient      |
|  - joinQueue()        |                   |  - requestWaitingQueue|
|  - requestTokenInfo() |                   |  - callNextToken()    |
|  - requestQueuePos()  |                   |  - markTokenServed()  |
|  - requestWaitTime()  |                   |  - skipToken()        |
|  - requestQueueStatus |                   |  - requestQueueStatus |
+-----------+-----------+                   +-----------+-----------+
            |                                           |
            +---------------------+---------------------+
                                  |
                                  v
+-------------------------------------------------------------------+
|                            TcpClient                              |
|  - Socket lifecycle (connect, isConnected, close / AutoCloseable) |
|  - Configurable host, port, connectTimeoutMs, readTimeoutMs       |
|  - Synchronized request/response exchange over persistent socket  |
|  - Request ID correlation and timeout/disconnection recovery      |
+---------------------------------+---------------------------------+
                                  |
                                  v
+-------------------------------------------------------------------+
|              MessageProtocol & FrameReader (common)               |
|  - UTF-8 single-line JSON serialization & validation              |
|  - Newline ('\n') byte-stream framing & partial read reassembly   |
+-------------------------------------------------------------------+
```

---

## 2. Core Components

### 2.1 `TcpClient`
- **Configurable Endpoint & Timeouts:** Supports configurable `host` (default `127.0.0.1`), `port` (default `9090`), `connectTimeoutMs` (default `5000` ms), and `readTimeoutMs` (`SO_TIMEOUT`, default `5000` ms).
- **Persistent Connection Support:** Maintains an open TCP `Socket` with `TCP_NODELAY` and `SO_KEEPALIVE` enabled so multiple sequential requests can be sent over a single connection without reconnecting per request.
- **Byte-Stream Framing:** Uses a stateful `MessageProtocol.FrameReader` bound to the socket's `InputStream` to handle TCP stream fragmentation (partial reads across multiple packets) and coalescing (multiple newline-delimited frames arriving in a single read buffer).
- **Resource Management:** Implements `AutoCloseable` for safe `try-with-resources` usage and automatically closes the underlying socket when an unrecoverable I/O error or unexpected server EOF occurs.

### 2.2 `CustomerClient`
Provides customer-facing operations without embedding any server-side queue generation logic:
- `joinQueue(String customerName, String serviceId)` (`JOIN_QUEUE`)
- `requestTokenInfo(String tokenNumber)` (`GET_TOKEN_INFO`)
- `requestQueuePosition(String tokenNumber)` (`GET_QUEUE_POSITION`)
- `requestEstimatedWaitingTime(String tokenNumber)` / `requestEstimatedWaitingTime(String tokenNumber, String serviceId)` (`GET_ESTIMATED_WAIT_TIME`)
- `requestQueueStatus(String serviceId)` (`GET_QUEUE_STATUS`)

### 2.3 `StaffClient`
Provides service-counter staff operations:
- `requestWaitingQueue(String serviceId)` (`GET_WAITING_QUEUE`)
- `callNextToken(String serviceId, String counterId)` (`CALL_NEXT_TOKEN`)
- `markTokenServed(String tokenNumber, String counterId)` (`MARK_TOKEN_SERVED`)
- `skipToken(String tokenNumber, String counterId)` / `skipToken(String tokenNumber, String counterId, String reason)` (`SKIP_TOKEN`)
- `requestQueueStatus(String serviceId)` (`GET_QUEUE_STATUS`)

---

## 3. Communication Flows

### 3.1 Customer Flow
1. Obtain server host and port (either configured directly or discovered via Umesha's UDP Broadcast module).
2. Instantiate `CustomerClient(host, port)` and invoke `connect()`.
3. Call `joinQueue("Customer Name", "REGISTRATION")` to receive a `Response` containing `tokenNumber`, `position`, and `estimatedWaitingTime`.
4. Periodically or on demand call `requestQueuePosition(tokenNumber)`, `requestEstimatedWaitingTime(tokenNumber)`, or `requestQueueStatus(serviceId)` over the same connection.
5. Call `close()` when leaving the application.

### 3.2 Staff Flow
1. Instantiate `StaffClient(host, port)` and invoke `connect()`.
2. Call `requestWaitingQueue("REGISTRATION")` to inspect waiting tokens.
3. Call `callNextToken("REGISTRATION", "COUNTER-1")` to summon the next customer.
4. Call `markTokenServed(tokenNumber, "COUNTER-1")` when service completes, or `skipToken(tokenNumber, "COUNTER-1", "Customer absent")` if the customer does not appear.
5. Call `close()` when ending the staff session.

---

## 4. Connection Lifecycle & Error Handling

1. **Unconnected State:** Calling `sendRequest` before `connect()` throws `TcpClientException`.
2. **Connection Failure / Refusal:** If the server is unreachable or refuses connections, `connect()` closes the candidate socket and throws `TcpClientException`.
3. **Read Timeout:** If the server does not send a complete newline-terminated frame within `readTimeoutMs`, `SocketTimeoutException` is caught and wrapped in `TcpClientException`.
4. **Unexpected Server Disconnection:** If the server closes the TCP stream (`readFrame()` returns `null` or throws `IOException`), `TcpClient` immediately closes its local socket and throws `TcpClientException`.
5. **Application-Level Server Errors (`ResponseStatus.ERROR`):** When the server returns a valid JSON response with `"status": "ERROR"`, `CustomerClient` and `StaffClient` store the error message in `getLastServerError()` and return the `Response`. Callers can either inspect `response.isError()` / `response.getMessage()` or call `client.requireSuccess(response)` to raise a `TcpClientException`.

---

## 5. GUI / Swing Integration Guideline (Non-Blocking EDT)

All `TcpClient`, `CustomerClient`, and `StaffClient` network calls perform synchronous socket I/O. When integrating with Java Swing views (`com.queueless.ui`), **never invoke `connect()` or request methods directly on the Swing Event Dispatch Thread (EDT)**. Always execute client calls inside a `SwingWorker`, background `ExecutorService`, or virtual thread (`Thread.startVirtualThread(...)`) and marshal UI updates back to `SwingUtilities.invokeLater(...)`.

---

## 6. Independent Testing Approach

To test the TCP client and protocol without depending on Tharusha's NIO server or Madhushan's queue engine:
- `MessageProtocolTest` tests JSON serialization, deserialization, field validation, and `FrameReader` byte fragmentation in memory.
- `MockTcpServer` (`src/test/java/com/queueless/client/MockTcpServer.java`) binds to an ephemeral localhost port (`127.0.0.1:0`) and simulates normal responses, server errors, multi-chunk fragmented TCP writes, abrupt disconnections, and slow responses.
- `TcpClientIntegrationTest` exercises all `TcpClient`, `CustomerClient`, and `StaffClient` scenarios end-to-end against `MockTcpServer`.
