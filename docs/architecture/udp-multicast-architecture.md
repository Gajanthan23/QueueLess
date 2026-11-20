# QueueLess UDP Multicast Announcement Architecture

**Owner:** Dehami – UDP Multicast Announcements  
**Package:** `com.queueless.network`  
**Branch:** `feature/udp-multicast`

---

## 1. Overview & Architectural Motivation

In a smart queue management system, when a service counter staff member calls the next token, multiple display screens (waiting hall TV displays, counter screens) and dozens or hundreds of waiting customers' mobile/desktop client applications need to be notified in real-time.

### Why UDP Multicast?
- **Zero Server Degradation with Scale:** If 200 customers are waiting in a hall, sending 200 individual TCP messages requires the server to perform 200 I/O write operations. With **UDP Multicast**, the server publishes **a single datagram packet** to the multicast group. The network switch/router or local network stack automatically replicates the packet to all subscribed hosts with minimal CPU and network overhead.
- **Instant Latency:** Fire-and-forget datagram transmission provides sub-millisecond announcement latency.
- **Autonomous Display Screens:** Public display screens and waiting room monitors do not need complex bidirectional TCP sessions or authentication; they simply join the multicast group and render called tokens instantly.

---

## 2. Network Configuration & Group Parameters

The network parameters are defined in `com.queueless.network.MulticastConfig`:

| Parameter | Default Value | Specification | Purpose |
| :--- | :--- | :--- | :--- |
| **Multicast Group Address** | `230.0.0.1` | Class D IPv4 (`224.0.0.0` - `239.255.255.255`) | Administratively scoped, site-local multicast address (RFC 2365 / RFC 5771). |
| **Multicast Port** | `4446` | UDP port (1 - 65535) | Dedicated announcement port for QueueLess. |
| **Max Datagram Size** | `4096` bytes | 4 KiB buffer | Well below typical Ethernet MTU (1500 bytes) to prevent IP fragmentation. |
| **Time-To-Live (TTL)** | `1` | Integer (0 - 255) | Constrains datagrams to the local subnet/LAN, preventing leakage across WAN/Internet. |

---

## 3. Announcement Types & Message Protocol

All announcements are encapsulated by `com.queueless.network.AnnouncementMessage` using UTF-8 JSON encoding.

### Supported Notification Types (`AnnouncementType`)

1. `TOKEN_CALLED`: Staff called a token to a specific counter.
2. `COUNTER_ASSIGNED`: A counter was opened, assigned, or reassigned to a service queue.
3. `QUEUE_ANNOUNCEMENT`: Live queue metrics broadcast (waiting count, estimated wait time, general announcements).
4. `TOKEN_SERVED`: Service for a token was successfully completed.
5. `TOKEN_SKIPPED`: A token was skipped due to customer absence / no-show.
6. `GENERAL_ANNOUNCEMENT`: Administrative or emergency message broadcast to all waiting customers.

### JSON Schema & Field Definitions

```json
{
  "announcementId": "f9a2b1c3-4d5e-6f7a-8b9c-0d1e2f3a4b5c",
  "type": "TOKEN_CALLED",
  "timestamp": 1700000000000,
  "serviceId": "REGISTRATION",
  "tokenNumber": "A014",
  "counterId": "COUNTER-1",
  "message": "Token A014, please proceed to COUNTER-1 for REGISTRATION",
  "payload": {
    "waitingCount": 5
  }
}
```

- Field naming strictly adheres to the team's shared `MessageProtocol` standards (`tokenNumber`, `serviceId`, `counterId`, `currentToken`, `waitingCount`).
- The parser and serializer in `AnnouncementMessage` are completely self-contained with **zero external library dependencies**, maintaining full Java 21 standard library portability.

---

## 4. Component Architecture

```text
       +-------------------------------------------------------------+
       |                  Central QueueLess Server                   |
       |  (Processes staff actions e.g. CALL_NEXT_TOKEN / SKIP_TOKEN) |
       +------------------------------+------------------------------+
                                      |
                         invokes      | publishTokenCalled(...)
                                      v
       +-------------------------------------------------------------+
       |               MulticastPublisher (Server-Side)              |
       |  - DatagramSocket / MulticastSocket                         |
       |  - Serializes AnnouncementMessage to UTF-8 JSON bytes       |
       |  - Sends single UDP Datagram to 230.0.0.1:4446 (TTL=1)      |
       +------------------------------+------------------------------+
                                      |
         ======================= UDP MULTICAST =======================
                  (Group: 230.0.0.1 | Port: 4446 | Subnet)
         =============================================================
             /                        |                        \
            v                         v                         v
+-----------------------+ +-----------------------+ +-----------------------+
|  Customer Client A    | |  Customer Client B    | | Public Display Screen |
|  - MulticastListener  | |  - MulticastListener  | |  - MulticastListener  |
|  - Subscribed to A014 | |  - Subscribed to B002 | |  - Subscribed to ALL  |
|  * NOTIFIED! (Ring!)  | |  (Ignores A014)       | |  * Updates Board      |
+-----------------------+ +-----------------------+ +-----------------------+
```

### 1. `MulticastPublisher`
- Used on the server side.
- Thread-safe, non-blocking announcement broadcast.
- Methods:
  - `publish(AnnouncementMessage message)`
  - `publishTokenCalled(serviceId, tokenNumber, counterId)`
  - `publishCounterAssigned(serviceId, counterId, staffName)`
  - `publishQueueAnnouncement(serviceId, waitingCount, currentToken, text)`
  - `publishTokenServed(serviceId, tokenNumber, counterId)`
  - `publishTokenSkipped(serviceId, tokenNumber, counterId, reason)`

### 2. `MulticastListener`
- Used on customer client applications and hall display displays.
- Joins the multicast group using multi-interface IPv4 auto-detection.
- Background daemon worker thread receives datagrams continuously.
- Thread-safe subscription dispatching using a cached executor pool.
- Fine-grained subscription API:
  - `subscribe(Consumer<AnnouncementMessage>)`: Receive all announcements.
  - `subscribe(AnnouncementType, Consumer<AnnouncementMessage>)`: Filter by type.
  - `subscribeToService(serviceId, Consumer<AnnouncementMessage>)`: Filter by service.
  - `subscribeToToken(tokenNumber, Consumer<AnnouncementMessage>)`: Filter by token number (customer notification).

### 3. Customer Client Integration (`CustomerClient`)
- In `CustomerClient.java`, high-level helper methods allow customer apps to listen with zero setup:
  ```java
  customerClient.subscribeToTokenAnnouncements("A014", announcement -> {
      System.out.println("Alert: " + announcement.getMessage());
  });
  ```
