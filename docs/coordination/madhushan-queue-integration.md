# Madhushan Queue Integration Guide

Madhushan's module provides an in-memory, thread-safe queue engine and a transport-independent QueueRequestHandler. The handler maps all nine queue operations and PING to the shared MessageProtocol request and response objects. Create one manager and handler for the lifetime of the central server and reuse them across client sessions.

## Initialize the queue module

~~~java
import com.queueless.queue.QueueManager;
import com.queueless.queue.QueueRequestHandler;
import java.util.Map;

QueueManager manager = new QueueManager(
        Map.of("REGISTRATION", "A", "CASHIER", "B"), 5);
QueueRequestHandler handler = new QueueRequestHandler(manager);
~~~

Service prefixes must be unique uppercase letters. Counter IDs are non-blank identifiers registered on assignment and are unique across services. All state and history last for this manager's lifetime.

## Server handoff

After the transport has accumulated a complete newline-delimited UTF-8 frame:

~~~java
MessageProtocol.Request request =
        MessageProtocol.deserializeRequest(completeUtf8Frame);
MessageProtocol.Response response = handler.handle(request);
String framedResponse = MessageProtocol.serializeFramedResponse(response);
~~~

The transport owns parsing failures, per-connection frame accumulation, partial SocketChannel writes, session lifecycle and any worker scheduling. Serialize and send responses after the handler returns, outside queue locks. The handler echoes the original parsed requestId on both SUCCESS and ERROR responses.

The queue adapter performs no socket I/O, UDP discovery or multicast publishing. Tharusha's NIO server and Dehami's publisher remain separate modules. For a successful CALL_NEXT_TOKEN response, the server can hand off payload.calledToken, payload.serviceId and payload.counterId to the publisher. Queue errors must not trigger announcements.

## Operation mapping

| Request type | Queue API |
|---|---|
| JOIN_QUEUE | joinQueue(customerName, serviceId) |
| GET_TOKEN_INFO | getTokenInfo(tokenNumber) |
| GET_QUEUE_POSITION | getQueuePosition(tokenNumber) |
| GET_ESTIMATED_WAIT_TIME | getEstimatedWaitingTime(tokenNumber, optionalServiceId) |
| GET_QUEUE_STATUS | getQueueStatus(serviceId) |
| GET_WAITING_QUEUE | getWaitingQueue(serviceId) |
| CALL_NEXT_TOKEN | callNextToken(serviceId, counterId) |
| MARK_TOKEN_SERVED | markTokenServed(tokenNumber, counterId) |
| SKIP_TOKEN | skipToken(tokenNumber, counterId, optionalReason) |
| PING | SUCCESS with message PONG and an empty payload |

Required fields must be non-blank JSON strings. Optional serviceId and reason must be strings when non-null. A token-specific waiting-time request always requires tokenNumber, even though the older shared validator also accepts serviceId-only requests. The adapter enforces the token-specific contract without changing the shared protocol implementation.

Validation, unknown IDs, empty queues, busy counters, invalid transitions and arithmetic overflow become ERROR responses with empty payloads. requestId correlates requests and responses; mutation requests are not deduplicated.

## Queue state conventions

- WAITING tokens have one-based positions; CALLED, SERVED and SKIPPED tokens have position zero.
- Queue waiting time is integer minutes: customers ahead multiplied by the configured average duration. Non-waiting tokens return zero. Active service duration and parallel counters are not included in this basic estimate.
- currentToken is the latest called token still active. It is null when no active calls remain, including when customers are waiting but none has been called.
- GET_WAITING_QUEUE returns immutable token-number snapshots in FIFO order; waitingCount is derived from the same list.
- Serving or skipping requires CALLED status and the matching counter assignment. Both release the counter, retain token history and leave waiting order unchanged.
- SKIP_TOKEN retains an optional trimmed reason locally. A blank reason is omitted. Its response payload keeps tokenNumber, counterId and tokenStatus only.
- manager.getSkipDetails(tokenNumber) retrieves skip metadata for server-side inspection; it is not a new network request type.

## Concurrency

A service monitor protects each queue's mutations, token-state snapshots, active calls and skip history. ConcurrentHashMap provides shared token lookup and atomic counter assignment across services. Conditional counter removal prevents a stale completion or skip from releasing a newer assignment. Competing served/skip requests for the same token allow exactly one terminal transition.

## Verification

The production QueueRequestHandler is exercised over real loopback TCP using the existing test-only MockTcpServer. Tests cover all queue operations, shared customer/staff state, split response writes, multiple concurrent client sessions, payload validation and response correlation.

Run the focused adapter tests from the project root in PowerShell:

~~~powershell
& 'C:\Program Files\JetBrains\IntelliJ IDEA 2026.2.4\plugins\maven-plugin\lib\maven3\bin\mvn.cmd' --offline '-Dtest=QueueRequestHandlerTest,QueueRequestHandlerIntegrationTest' test
~~~

These tests verify the queue integration boundary. Production NIO transport and multicast delivery must be verified when their owning modules are connected.
