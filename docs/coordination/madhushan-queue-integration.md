# Madhushan Queue & NIO Server Integration Guide

Madhushan's module provides an in-memory, thread-safe queue engine (`QueueManager`) and a transport-independent protocol adapter (`QueueRequestHandler`). The handler maps all nine queue operations and `PING` to the shared `MessageProtocol` request and response objects.

## Current Integration Status (Completed)

`QueueManager` and `QueueRequestHandler` are now **fully wired** into Tharusha's Java NIO central server (`NioServer`, `ClientHandler`, and `RequestHandler`). All `[STUB]` placeholder responses in `RequestHandler` have been replaced with real queue operations.

### Default Server Queue Configuration

`RequestHandler` defines the default services and average service time used by `NioServer`:

```java
public static final Map<String, String> DEFAULT_SERVICE_PREFIXES = Map.of(
        "REGISTRATION", "A",
        "CASHIER", "B",
        "ADVISORY", "C"
);

public static final int DEFAULT_AVERAGE_SERVICE_TIME_MINUTES = 5;
```

- Each `NioServer` instance creates (or accepts via `new NioServer(port, queueManager)`) **one shared `QueueManager` and `QueueRequestHandler`** for the lifetime of the server.
- Every accepted `SocketChannel` receives a `ClientHandler` bound to that server's shared `QueueRequestHandler`.
- `RequestHandler.handle(Request)` and `RequestHandler.handle(Request, QueueRequestHandler)` delegate directly to `QueueRequestHandler.handle(request)`.

## API Additions & Refinements

No breaking changes were made to `MessageProtocol`, `TcpClient`, `CustomerClient`, `StaffClient`, `QueueManager`, or `QueueRequestHandler`. The following backward-compatible additions were introduced in `com.queueless.server`:

1. **`RequestHandler`:**
   - Added `DEFAULT_SERVICE_PREFIXES` (`REGISTRATION -> A`, `CASHIER -> B`, `ADVISORY -> C`) and `DEFAULT_AVERAGE_SERVICE_TIME_MINUTES` (`5`).
   - Added `createDefaultQueueManager()`, `configure(QueueManager)`, `reset()`, `getQueueManager()`, `getQueueRequestHandler()`, and `handle(Request, QueueRequestHandler)`.
   - Replaced all 9 `[STUB]` methods with delegation to `QueueRequestHandler.handle(request)`.
   - Preserved the multicast hook for Dehami's module on successful `CALL_NEXT_TOKEN` responses (`response.isSuccess()`).
2. **`NioServer`:**
   - Added overloaded constructor `public NioServer(int port, QueueManager queueManager)`.
   - Added `getQueueManager()` and `getQueueRequestHandler()`.
3. **`ClientHandler`:**
   - Added overloaded constructor `public ClientHandler(String remoteAddress, QueueRequestHandler queueRequestHandler)`.
   - Replaced chunk-level string decoding with a raw byte accumulator (`ByteArrayOutputStream`) so multi-byte UTF-8 characters split across TCP reads are decoded only after the `\n` frame delimiter is reached.
   - Delegated payload validation to `RequestHandler` / `QueueRequestHandler` after `MessageProtocol.deserializeRequest(json)` so that payload validation errors preserve the client's original `requestId`.

## Operation Mapping

| Request Type | Queue API |
|---|---|
| `JOIN_QUEUE` | `joinQueue(customerName, serviceId)` |
| `GET_TOKEN_INFO` | `getTokenInfo(tokenNumber)` |
| `GET_QUEUE_POSITION` | `getQueuePosition(tokenNumber)` |
| `GET_ESTIMATED_WAIT_TIME` | `getEstimatedWaitingTime(tokenNumber, optionalServiceId)` |
| `GET_QUEUE_STATUS` | `getQueueStatus(serviceId)` |
| `GET_WAITING_QUEUE` | `getWaitingQueue(serviceId)` |
| `CALL_NEXT_TOKEN` | `callNextToken(serviceId, counterId)` |
| `MARK_TOKEN_SERVED` | `markTokenServed(tokenNumber, counterId)` |
| `SKIP_TOKEN` | `skipToken(tokenNumber, counterId, optionalReason)` |
| `PING` | `SUCCESS` with message `"PONG"` and an empty payload |

## Queue State Conventions

- `WAITING` tokens have one-based positions; `CALLED`, `SERVED` and `SKIPPED` tokens have position `0`.
- Queue waiting time is integer minutes: customers ahead multiplied by the configured average duration (`5` minutes by default). Non-waiting tokens return `0`.
- `currentToken` in `GET_QUEUE_STATUS` is the latest called token still active, or `null` when no active calls remain.
- `GET_WAITING_QUEUE` returns immutable token-number snapshots in FIFO order; `waitingCount` is derived from the same list.
- Serving or skipping requires `CALLED` status and the matching counter assignment. Both release the counter, retain token history and leave waiting order unchanged.
- Validation failures, unknown IDs, empty queues, busy counters, invalid state transitions, and arithmetic overflow return correlated `ERROR` responses with empty payloads.

## Verification

Run the complete test suite (including `NioServerIntegrationTest`, `QueueRequestHandlerTest`, and `QueueRequestHandlerIntegrationTest`):

```powershell
mvn clean verify
```
