# Team Coordination & Integration Guide (Gajanthan's Module)

**Author:** Gajanthan – TCP Client Communication and Shared Message Protocol  
**Branch:** `feature/project-setup`

---

## 1. Summary of Completed Work

I have implemented and tested the **TCP Client Communication Layer** and **Shared Message Protocol**:
- `com.queueless.common.MessageProtocol`: Dependency-free UTF-8 JSON request/response structures, validation, serialization/deserialization, and newline (`\n`) stream framing (`FrameReader`).
- `com.queueless.client.TcpClient`: Persistent TCP socket client with configurable host, port, connect/read timeouts, request-ID correlation, and automatic resource cleanup.
- `com.queueless.client.CustomerClient`: High-level API for customer queue operations (`joinQueue`, `requestTokenInfo`, `requestQueuePosition`, `requestEstimatedWaitingTime`, `requestQueueStatus`).
- `com.queueless.client.StaffClient`: High-level API for staff counter operations (`requestWaitingQueue`, `callNextToken`, `markTokenServed`, `skipToken`, `requestQueueStatus`).

---

## 2. Exact Integration Tasks for Other Team Members

### 2.1 Tharusha – Java NIO Central Server (`com.queueless.server` / `com.queueless.network`)
1. **Frame Reassembly on `SocketChannel`:**
   - Maintain a per-connection byte buffer (`ByteBuffer` / accumulator) for each connected `SocketChannel` registered with the NIO `Selector`.
   - Accumulate incoming bytes until `\n` (`MessageProtocol.MESSAGE_DELIMITER`) is encountered. Do **not** assume a single `SocketChannel.read(buffer)` yields a complete JSON message.
2. **Deserializing Requests:**
   - Pass each complete UTF-8 line to `MessageProtocol.deserializeRequest(rawLine)` and optionally validate with `MessageProtocol.validateRequestPayload(request)`.
3. **Serializing & Sending Responses:**
   - Construct responses using `MessageProtocol.Response.success(request.getRequestId(), message, payload)` or `MessageProtocol.Response.error(request.getRequestId(), errorMessage)`.
   - Convert to wire bytes via `MessageProtocol.serializeFramedResponse(response).getBytes(StandardCharsets.UTF_8)` and write all bytes to the `SocketChannel`.
   - Always echo the exact `request.getRequestId()` so `TcpClient` can correlate the response.
4. **Error Handling:**
   - If a client sends malformed JSON or an unsupported payload, catch `MessageProtocol.ProtocolException` and return a `Response.error(...)` frame rather than crashing the selector loop.

### 2.2 Madhushan – Queue Management & Concurrency (`com.queueless.queue` / `com.queueless.model`)
1. **Handler Mapping for `MessageProtocol.RequestType`:**
   - Expose thread-safe queue manager methods that Tharusha's NIO server can invoke for each `RequestType`:
     - `JOIN_QUEUE`: takes `customerName`, `serviceId` -> returns `tokenNumber`, `position`, `estimatedWaitingTime`.
     - `GET_TOKEN_INFO`: takes `tokenNumber` -> returns `tokenNumber`, `serviceId`, `status`, `position`.
     - `GET_QUEUE_POSITION`: takes `tokenNumber` -> returns `tokenNumber`, `position`.
     - `GET_ESTIMATED_WAIT_TIME`: takes `tokenNumber` (and optional `serviceId`) -> returns `tokenNumber`, `estimatedWaitingTime`.
     - `GET_QUEUE_STATUS`: takes `serviceId` -> returns `serviceId`, `waitingCount`, `currentToken`.
     - `GET_WAITING_QUEUE`: takes `serviceId` -> returns `serviceId`, `waitingCount`, `waitingTokens` (`List<String>`).
     - `CALL_NEXT_TOKEN`: takes `serviceId`, `counterId` -> returns `serviceId`, `counterId`, `calledToken`.
     - `MARK_TOKEN_SERVED`: takes `tokenNumber`, `counterId` -> returns `tokenNumber`, `counterId`, `tokenStatus: "SERVED"`.
     - `SKIP_TOKEN`: takes `tokenNumber`, `counterId`, optional `reason` -> returns `tokenNumber`, `counterId`, `tokenStatus: "SKIPPED"`.

### 2.3 Umesha – UDP Broadcast Server Discovery (`com.queueless.network`)
1. **Endpoint Hand-off to TCP Clients:**
   - Once the UDP Broadcast discovery client receives the server's IP address and TCP port, pass those values directly into:
     - `new CustomerClient(discoveredHost, discoveredPort)`
     - `new StaffClient(discoveredHost, discoveredPort)`
2. **Fallback:**
   - If UDP Broadcast discovery times out on restricted networks, fall back to `TcpClient.DEFAULT_HOST` (`127.0.0.1`) and `TcpClient.DEFAULT_PORT` (`9090`) or user-supplied host/port.

### 2.4 Dehami – UDP Multicast Announcements (`com.queueless.network`)
1. **Triggering Announcements on Staff Actions:**
   - When Tharusha's server processes `CALL_NEXT_TOKEN` (sent by `StaffClient.callNextToken(serviceId, counterId)`), the server should invoke Dehami's UDP Multicast publisher to broadcast the called `tokenNumber`, `serviceId`, and `counterId` to all listening customer displays.
2. **Shared Payload Naming:**
   - Reuse field names (`tokenNumber`, `serviceId`, `counterId`, `currentToken`, `waitingCount`) for consistency with `MessageProtocol`.

---

## 3. Protocol Decisions Requiring Team Sign-Off

- [ ] Confirm default TCP server port (`9090`) vs environment/CLI override.
- [ ] Confirm exact payload key names in `docs/architecture/message-protocol.md` for Madhushan's queue responses.
- [ ] Confirm whether `GET_WAITING_QUEUE` returns token strings (`["A023", "A024"]`) or maps of token details. (`MessageProtocol` supports both `List<String>` and `List<Map<String, Object>>`).
