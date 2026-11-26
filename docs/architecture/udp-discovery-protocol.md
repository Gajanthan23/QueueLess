# QueueLess UDP Broadcast Server Discovery Protocol Specification

**Owner:** Umesha – UDP Broadcast Automatic Server Discovery  
**Implementation Package:** `com.queueless.network.discovery`  
**Target Branch:** `feature/udp-discovery`  

---

## 1. Module Overview

In the QueueLess distributed virtual queue system, customer applications (`CustomerClient`) and service counter staff stations (`StaffClient`) must establish a TCP connection with the central queue server (`QueueLessServer`). Hardcoding server IP addresses or requiring non-technical users to manually enter network coordinates is error-prone and impractical in environments with dynamic IP assignment (DHCP).

The **UDP Broadcast Server Discovery Module** delivers plug-and-play network discovery:
1. When launched, clients broadcast a lightweight discovery query over the local area network (LAN).
2. Any active `QueueLessServer` listening on the designated discovery port intercepts the query.
3. The server immediately replies with a unicast response containing its identity, its **actual active TCP listening port**, and an optional advertised IP address.
4. Clients validate the response, extract the server's IP address and actual TCP port, and hand them off to `CustomerClient` or `StaffClient`.
5. **No Automatic Localhost Fallback:** If discovery fails, the module reports a discovery failure. It **does not** automatically or silently connect to `localhost`, as doing so could mask network configuration issues or connect clients to unintended local services. An explicitly configured fallback is purely optional and strictly controlled by the calling application.

```text
+---------------------------------------------------------------------------------------+
|                                  LOCAL AREA NETWORK (LAN)                             |
|                                                                                       |
|   +-----------------------+  UDP Broadcast (Port 8888 - Prov) +-------------------+   |
|   |    DiscoveryClient    | ================================> |  DiscoveryServer  |   |
|   |  (Customer / Staff)   | <-------------------------------- | (Background Daemon|   |
|   +-----------+-----------+      Unicast UDP Response         +---------+---------+   |
|               |                                                         |             |
|               | (Hands off host & actual TCP port)                      | (Hosts TCP) |
|               v                                                         v             |
|   +-----------------------+     TCP Connection (Actual Port)  +-------------------+   |
|   |  CustomerClient /     | --------------------------------> |  QueueLessServer  |   |
|   |  StaffClient (TCP)    | <-------------------------------- |  (Java NIO Server)|   |
|   +-----------------------+                                   +-------------------+   |
+---------------------------------------------------------------------------------------+
```

---

## 2. Protocol Specification

### 2.1 Network Transport Parameters

| Parameter | Specification | Description |
| :--- | :--- | :--- |
| **Transport Protocol** | UDP (`java.net.DatagramSocket` / `DatagramPacket`) | Connectionless, low-overhead datagram communication. |
| **Default Discovery Port** | `8888` *(Provisional)* | Standard UDP port dedicated to QueueLess discovery. Subject to final team confirmation. |
| **Broadcast Target** | `255.255.255.255` | IPv4 limited broadcast address (reaches all hosts on the local subnet). |
| **Character Encoding** | UTF-8 (`StandardCharsets.UTF_8`) | Standard encoding consistent across the QueueLess codebase. |
| **Payload Format** | Single-line JSON | Human-readable, extensible, and uniform with `MessageProtocol`. |
| **Maximum Packet Size** | `512` bytes | Well below the standard 1500-byte Ethernet MTU to prevent IP fragmentation. |
| **Protocol Identifier** | `"QUEUETCP_DISCOVERY"` | Magic signature preventing cross-talk with other UDP services. |
| **Protocol Version** | `"1.0"` | Guards against protocol mismatches between client and server builds. |
| **Total Discovery Deadline** | `3000` ms (3.0 seconds) | Hard cumulative deadline for discovery attempts before returning failure. |

---

### 2.2 Discovery Request Message Format

The discovery request is sent by `DiscoveryClient` as a UDP broadcast datagram.

#### JSON Schema
```json
{
  "protocol": "QUEUETCP_DISCOVERY",
  "version": "1.0",
  "type": "DISCOVERY_REQUEST"
}
```

#### Field Definitions
| Field | Type | Required | Value / Description |
| :--- | :--- | :--- | :--- |
| `protocol` | `String` | Yes | Must equal `"QUEUETCP_DISCOVERY"`. Identifies the packet as a QueueLess discovery frame. |
| `version` | `String` | Yes | Must equal `"1.0"`. The discovery protocol version. |
| `type` | `String` | Yes | Must equal `"DISCOVERY_REQUEST"`. Distinguishes queries from responses. |

On the wire, the request is transmitted as an unindented UTF-8 string:
```text
{"protocol":"QUEUETCP_DISCOVERY","version":"1.0","type":"DISCOVERY_REQUEST"}
```

---

### 2.3 Discovery Response Message Format

The discovery response is returned by `DiscoveryServer` as a **direct unicast** UDP datagram to the sender's IP address and source port (`packet.getAddress()`, `packet.getPort()`).

#### JSON Schema
```json
{
  "protocol": "QUEUETCP_DISCOVERY",
  "version": "1.0",
  "type": "DISCOVERY_RESPONSE",
  "serverName": "QueueLessCentralServer",
  "tcpPort": 9090,
  "advertisedAddress": "192.168.1.100"
}
```

#### Field Definitions
| Field | Type | Required | Value / Description |
| :--- | :--- | :--- | :--- |
| `protocol` | `String` | Yes | Must equal `"QUEUETCP_DISCOVERY"`. |
| `version` | `String` | Yes | Must equal `"1.0"`. Must match the client's supported protocol version. |
| `type` | `String` | Yes | Must equal `"DISCOVERY_RESPONSE"`. |
| `serverName` | `String` | Yes | Human-readable name or identifier of the server instance (e.g., `"QueueLessCentralServer"`). |
| `tcpPort` | `Integer` | Yes | The **actual active TCP listening port** on which Tharusha's Java NIO server is accepting connections (`1`-`65535`). Must not be assumed or hardcoded. |
| `advertisedAddress` | `String` | Optional | Explicit IP or hostname advertised by the server. If omitted, empty, or null, the client uses the packet's source IP (`packet.getAddress().getHostAddress()`). |

On the wire (without optional advertised address):
```text
{"protocol":"QUEUETCP_DISCOVERY","version":"1.0","type":"DISCOVERY_RESPONSE","serverName":"QueueLessCentralServer","tcpPort":9090}
```

> **Server IP Resolution & Multi-Interface Support:** By default, the client uses the packet's network source IP address (`packet.getAddress().getHostAddress()`). For multi-interface servers (e.g., multi-NIC servers, virtual adapters, or containerized environments), `DiscoveryServer` supports a configurable `advertisedAddress`. When provided, the client prioritizes this address.

---

## 3. Communication Sequences

### 3.1 Successful Discovery Flow

```mermaid
sequenceDiagram
    autonumber
    actor Customer as Customer / Staff Client
    participant DC as DiscoveryClient
    participant DS as DiscoveryServer (Daemon Thread)
    participant QLS as QueueLessServer (NIO TCP)

    Note over DS,QLS: Server starts up on actual TCP Port (e.g., 9090) & UDP Port 8888
    DS->>DS: Bind to 0.0.0.0:8888 (SO_REUSEADDR)
    
    Customer->>DC: discoverServer()
    DC->>DC: Create DatagramSocket, set SO_BROADCAST
    DC->>DS: UDP Broadcast to 255.255.255.255:8888<br/>{"protocol":"QUEUETCP_DISCOVERY","version":"1.0","type":"DISCOVERY_REQUEST"}
    
    Note over DS: Inspects packet, validates protocol & version
    DS->>DC: UDP Unicast to ClientIP:ClientPort<br/>{"protocol":"QUEUETCP_DISCOVERY","version":"1.0","type":"DISCOVERY_RESPONSE","serverName":"QueueLessCentralServer","tcpPort":9090}
    
    DC->>DC: Determine IP (packet source IP or advertisedAddress)<br/>Validate actual TCP port (9090)<br/>Calculate response latency
    DC-->>Customer: Return DiscoveryResult("192.168.1.100", 9090, "QueueLessCentralServer", 12ms)
    
    Customer->>QLS: new CustomerClient("192.168.1.100", 9090).connect()
    Note over Customer,QLS: TCP connection established successfully
```

---

### 3.2 Discovery Timeout & Optional Fallback Flow

```mermaid
sequenceDiagram
    autonumber
    actor Customer as Customer / Staff Client
    participant DC as DiscoveryClient

    Customer->>DC: discoverServer()
    
    Note over DC: 3-second cumulative deadline split across attempts<br/>(e.g., 3 attempts x 1000ms each = 3000ms total)
    loop Attempt 1 to 3 (within 3000ms total deadline)
        DC->>DC: Broadcast DISCOVERY_REQUEST
        Note over DC: Wait up to attempt timeout (1000ms)
        DC--xDC: SocketTimeoutException (No server responded)
    end
    
    Note over DC: Total deadline expired without response.<br/>Do NOT automatically connect to localhost.
    DC-->>Customer: Return Optional.empty() / DiscoveryTimeoutException
    
    alt Caller opted into explicit fallback
        Customer->>Customer: new CustomerClient(userConfiguredHost, userConfiguredPort).connect()
    else Caller did not configure fallback
        Customer->>Customer: Display "QueueLess server not found on local network" to user
    end
```

---

## 4. Proposed Java Class Architecture (`com.queueless.network.discovery`)

```text
com.queueless.network.discovery
├── DiscoveryConfig.java      (Constants, protocol parameters, validation, and payload builders)
├── DiscoveryResult.java      (Immutable value object containing discovered endpoint)
├── DiscoveryClient.java      (Client broadcast sender, deadline management, and retries - Stage 4)
└── DiscoveryServer.java      (Background daemon responder running alongside NIO server - Stage 3)
```

---

### 4.1 `DiscoveryConfig`

Centralizes all network constants, magic headers, validation, and payload generation without external dependencies.

#### Key Parameters & API
* `DEFAULT_DISCOVERY_PORT`: `8888` *(Provisional until team confirmation)*
* `DEFAULT_BROADCAST_ADDRESS`: `"255.255.255.255"`
* `PROTOCOL_IDENTIFIER`: `"QUEUETCP_DISCOVERY"`
* `PROTOCOL_VERSION`: `"1.0"`
* `TYPE_REQUEST`: `"DISCOVERY_REQUEST"`
* `TYPE_RESPONSE`: `"DISCOVERY_RESPONSE"`
* `TOTAL_DISCOVERY_DEADLINE_MS`: `3000` (3.0 seconds total deadline)
* `DEFAULT_MAX_ATTEMPTS`: `3` (Attempts must fit within total deadline: e.g., 1000ms each)
* `MAX_PACKET_SIZE`: `512` bytes
* Validation helpers:
  * `isValidRequest(String message)`: Validates protocol identifier, version, and request type.
  * `isValidPort(int port)`: Ensures port is in the valid TCP range `[1, 65535]`.
  * `buildRequestPayload()`: Generates compliant request JSON.
  * `buildResponsePayload(String serverName, int tcpPort, String advertisedAddress)`: Generates compliant response JSON with actual TCP port and optional advertised address.

---

### 4.2 `DiscoveryServer`

Runs as a lightweight, non-blocking daemon thread alongside Tharusha's central server.

#### Responsibilities
1. Binds to the configured UDP discovery port (`8888` by default) with `SO_REUSEADDR`.
2. Listens for incoming datagram packets on all local network interfaces (`0.0.0.0`).
3. Validates incoming packets using `DiscoveryConfig.isValidRequest(message)`. Safely ignores any malformed or third-party traffic.
4. Generates a response containing the **actual TCP listening port** and optional advertised address.
5. Sends the response as a direct unicast datagram to the requesting client's address and port.
6. Operates on a dedicated background thread so it **never blocks** Tharusha's NIO selector loop.
7. Provides clean lifecycle management (`start()`, `stop()`, `isRunning()`, and `AutoCloseable`), handling socket closure during shutdown without logging misleading error traces.

---

## 5. Concurrency & Java NIO Server Decoupling

1. **Independent Execution Thread:** `DiscoveryServer` executes inside its own dedicated worker thread marked as a daemon (`thread.setDaemon(true)`). It does **not** register channels with or interact with Tharusha's Java NIO `Selector`.
2. **Socket Configuration:**
   - Binds to `new InetSocketAddress(0.0.0.0, discoveryPort)` to listen across all local network interfaces.
   - Sets `SO_REUSEADDR` to `true` to avoid `BindException` when restarting or testing.
3. **Clean Teardown:** When `QueueLessServer` shuts down, invoking `discoveryServer.stop()` immediately closes the datagram socket, safely interrupting any blocking `socket.receive()` call.

---

## 6. Error Handling & Edge Case Behavior

| Edge Case / Scenario | Behavior & Recovery Strategy |
| :--- | :--- |
| **Discovery Failure** | If no response is received within the 3-second deadline, `DiscoveryClient` returns empty/fails. It **must not** automatically connect to `127.0.0.1`. |
| **Optional Fallback** | Fallback is strictly caller-controlled. If the caller explicitly provides fallback coordinates, they are used only after discovery fails. |
| **Port 8888 Already in Use** | `DiscoveryServer` fails fast on `start()` by throwing an `IllegalStateException` or logging a clear message so the administrator knows UDP discovery could not bind, while allowing the core TCP server to run if desired. |
| **Foreign / Corrupt UDP Traffic** | Any UDP datagram arriving on port 8888 that does not match `PROTOCOL_IDENTIFIER` and `PROTOCOL_VERSION` is silently ignored. |
| **Multi-Interface Servers** | If configured, `DiscoveryServer` includes `advertisedAddress` in the response payload to guide clients to the correct reachable IP. |
| **Shutdown during Receive** | When `stop()` closes the socket, `SocketException` is caught as a normal shutdown event and does not produce error stack traces. |

---

## 7. Integration Matrix & Team Coordination

### 7.1 Gajanthan (TCP Client Communication)
* **Status:** Complete.
* **Handoff:** `DiscoveryResult.getHost()` and `DiscoveryResult.getTcpPort()` supply parameters to `new CustomerClient(host, port)` and `new StaffClient(host, port)`.
* **No Forced Localhost:** Gajanthan's clients will be pointed to the actual discovered server endpoint.

### 7.2 Tharusha (Java NIO Central Server)
* **Status:** Skeleton initialized (`QueueLessServer.java`).
* **Handoff:** Once Tharusha's NIO server binds its TCP port (e.g., dynamically or via configuration), it initializes and starts `DiscoveryServer`:
  ```java
  DiscoveryServer discoveryServer = new DiscoveryServer(actualTcpPort, "QueueLessCentralServer");
  discoveryServer.start();
  ```
* **Thread Safety:** `DiscoveryServer` runs on a separate daemon thread and will never interfere with the NIO selector loop.

### 7.3 Dehami (UDP Multicast Announcements)
* **Status:** Planned.
* **Port Separation:**
  * **UDP Broadcast Discovery:** Port `8888` *(Provisional)*.
  * **UDP Multicast Announcements:** Dedicated multicast group and port (e.g., `230.0.0.1:8889`).

---

## 8. Team Decisions Requiring Confirmation

- [ ] **UDP Discovery Port (Provisional 8888):** Confirm UDP port 8888 with Tharusha and Dehami to guarantee no port conflicts with multicast or server diagnostics.
- [ ] **Dynamic TCP Port Configuration:** Confirm how Tharusha's `QueueLessServer` passes its bound TCP port to `DiscoveryServer`.
- [ ] **Advertised IP Configuration:** Confirm whether the server will accept an optional CLI parameter (e.g., `--advertised-ip`) for complex multi-NIC deployment environments.
