# QueueLess – UDP Multicast Real-Time Announcements Specification

**Package:** `com.queueless.network.multicast`  
**Classes:** `MulticastConfig`, `AnnouncementMessage`, `MulticastManager`, `MulticastListener`

---

## 1. Team-Agreed Network Parameters

To eliminate the previous documentation discrepancy between `230.0.0.1:8889` and `239.1.1.1:9292`, the team has standardized on **`230.0.0.1` and UDP Port `8889`** across all configuration classes, server startup code, and documentation:

| Subsystem | Transport Protocol | Address / Port | Constant Reference |
| :--- | :--- | :--- | :--- |
| **Central Queue Server** | TCP (Java NIO) | Port `9090` | `NioServer.DEFAULT_TCP_PORT` / `TcpClient.DEFAULT_PORT` |
| **Server Discovery** | UDP Broadcast & Unicast | `255.255.255.255:8888` | `DiscoveryConfig.DEFAULT_DISCOVERY_PORT` |
| **Live Announcements** | UDP Multicast | Group `230.0.0.1`, Port `8889` | `MulticastConfig.DEFAULT_MULTICAST_GROUP` / `DEFAULT_MULTICAST_PORT` |

- **TTL (Time-To-Live):** `1` (`MulticastConfig.DEFAULT_TTL`) — restricts multicast announcements to the local area network (LAN) subnet.
- **Max Datagram Size:** `1024` bytes (`MulticastConfig.MAX_DATAGRAM_SIZE`).
- **Character Encoding:** `UTF-8` (`MulticastConfig.CHARSET`).

---

## 2. Announcement JSON Format

All multicast announcements are transmitted as single-line UTF-8 JSON objects:

```json
{
  "type": "TOKEN_CALLED",
  "tokenNumber": "A025",
  "serviceId": "REGISTRATION",
  "counterId": "COUNTER_2"
}
```

### Supported Announcement Types (`AnnouncementMessage.AnnouncementType`)
1. `TOKEN_CALLED` — Broadcast whenever a staff counter calls the next waiting token (`CALL_NEXT_TOKEN` succeeds).
2. `COUNTER_ASSIGNED` — Broadcast when a token is assigned or redirected to a specific service counter.

> **Important Rule:** Multicast announcements are **only** transmitted when the server's `CALL_NEXT_TOKEN` operation succeeds (`response.isSuccess()`). Failed operations (such as calling from an empty queue or a busy counter) never emit multicast traffic.

---

## 3. Server & Frontend Integration

### 3.1 Server Integration (`QueueLessServer` & `RequestHandler`)
1. **Startup & Shutdown (`QueueLessServer`):**
   ```java
   MulticastManager multicastManager = MulticastManager.getInstance();
   multicastManager.start();
   // On shutdown:
   multicastManager.stop();
   ```
2. **Triggering Announcements (`RequestHandler`):**
   ```java
   if (request.getType() == RequestType.CALL_NEXT_TOKEN && response.isSuccess()) {
       MulticastManager publisher = sharedMulticastManager;
       if (publisher != null && publisher.isRunning()) {
           publisher.announce(
               response.getPayloadString("calledToken"),
               response.getPayloadString("serviceId"),
               response.getPayloadString("counterId")
           );
       }
   }
   ```
   `MulticastManager.announce(...)` is non-blocking and catches any underlying `IOException` internally so a network interface error can never interrupt the Java NIO `Selector` thread.

### 3.2 Customer Frontend Integration (`MulticastListener`)
Customer UI screens subscribe to real-time announcements on a background daemon thread using `MulticastListener`:

```java
MulticastListener listener = new MulticastListener(announcement -> {
    // Marshal UI updates onto the Swing Event Dispatch Thread (EDT)
    SwingUtilities.invokeLater(() -> {
        announcementBanner.setText("Now Calling Token " + announcement.getTokenNumber()
                + " at Counter " + announcement.getCounterId()
                + " (" + announcement.getServiceId() + ")");
    });
});
listener.start();

// When closing the Customer UI window:
listener.close();
```

---

## 4. LAN, Wi-Fi, and Firewall Limitations

When deploying or demonstrating UDP Multicast across multiple physical machines on a LAN:

1. **Windows Defender Firewall:**
   - Inbound and outbound UDP traffic on port `8889` must be permitted on participating machines:
     ```powershell
     New-NetFirewallRule -DisplayName "QueueLess UDP Multicast" -Direction Inbound -Protocol UDP -LocalPort 8889 -Action Allow
     ```
2. **Wi-Fi Access Point Client Isolation & Multicast Filtering:**
   - Public or campus Wi-Fi networks often enable **AP Client Isolation** or block IP multicast traffic (`224.0.0.0/4`) to preserve airtime. For multi-laptop demonstrations, use a dedicated local router, Ethernet switch, or mobile hotspot without client isolation.
3. **Multi-NIC Hosts (VirtualBox / Hyper-V / VPN Adapters):**
   - `MulticastConfig.resolveDefaultNetworkInterface()` automatically selects an active, multicast-capable IPv4 network interface and binds both publisher and listener sockets via `StandardSocketOptions.IP_MULTICAST_IF`. For multi-homed servers where a specific adapter is required, pass the desired `NetworkInterface` directly to `new MulticastManager(group, port, networkInterface)` and `new MulticastListener(group, port, networkInterface)`.
