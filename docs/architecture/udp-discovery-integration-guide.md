# QueueLess – UDP Server Discovery Integration Guide

**Author:** Member 3 – Umesha (UDP Broadcast – Automatic Server Discovery)  
**Package:** `com.queueless.network.discovery`  
**Status:** Complete & Integrated with `QueueLessServer`, `NioServer`, `CustomerClient`, and `StaffClient`

---

## 1. Overview for the Development Team

This integration guide documents the final, production API for integrating the **UDP Broadcast Server Discovery Module** (`DiscoveryConfig`, `DiscoveryResult`, `DiscoveryServer`, `DiscoveryClient`) with:
1. **Tharusha's Java NIO Central Server (`QueueLessServer` & `NioServer`)**
2. **Gajanthan's TCP Clients (`CustomerClient` & `StaffClient`)**
3. **Dehami's UDP Multicast Announcements (`MulticastConfig` / `MulticastManager`)**

The discovery module allows customer and staff clients to automatically discover the running `QueueLessServer`'s IP address and actual bound TCP port without hardcoding IP addresses or requiring manual user entry.

---

## 2. Final Server Integration (`QueueLessServer` & `NioServer`)

### 2.1 Actual Bound TCP Port Advertisement & Duplicate Responder Prevention
In `com.queueless.server.QueueLessServer`:
1. `NioServer.bind()` is executed **first** so the non-blocking `ServerSocketChannel` binds its TCP socket.
2. `int actualBoundTcpPort = nioServer.bind();` (and `nioServer.getBoundPort()`) retrieves the **actual TCP port bound by `NioServer`** rather than assuming `9090`.
3. `QueueLessServer` checks `if (discoveryServer == null || !discoveryServer.isRunning())` to prevent duplicate discovery responders, and starts `new DiscoveryServer(configuredDiscoveryPort, actualBoundTcpPort, serverName)`.
4. Calling `QueueLessServer.stop()` (or triggering the JVM shutdown hook) cleanly stops `DiscoveryServer`, `MulticastManager`, and `NioServer`.

```java
// Starting the full integrated QueueLessServer on custom or default ports:
try (QueueLessServer server = new QueueLessServer(9090, 8888, "QueueLessCentralServer")) {
    server.start(); // Binds NioServer, starts DiscoveryServer with actual bound TCP port, starts MulticastManager
}
```

### 2.2 Key Server Guarantees
* **Non-Blocking NIO Loop:** `DiscoveryServer` runs on its own background daemon thread (`DiscoveryServer-Listener-<port>`). It **never** registers channels with or blocks the `Selector.select()` loop.
* **Actual Port Advertisement:** `DiscoveryServer` always advertises `nioServer.getBoundPort()`.
* **Safe Shutdown:** `QueueLessServer.stop()` and the JVM shutdown hook invoke `discoveryServer.stop()`, closing the UDP socket and joining the daemon listener thread cleanly.

---

## 3. Final Client Integration (`CustomerClient` & `StaffClient`)

Both `CustomerClient` and `StaffClient` provide built-in, zero-hardcoding discovery-to-connection factory methods that invoke `DiscoveryClient`, extract `result.getHost()` and `result.getTcpPort()`, pass them into the existing `CustomerClient(host, port)` / `StaffClient(host, port)` constructors, and establish the TCP connection.

### 3.1 Pure Automatic UDP Discovery (No Hardcoded IP)

```java
// 1. Customer Client auto-discovery and connection
try (CustomerClient customer = CustomerClient.discoverAndConnect()) {
    var response = customer.requireSuccess(customer.joinQueue("Alice Smith", "REGISTRATION"));
    System.out.println("Assigned token: " + response.getPayloadString("tokenNumber"));
}

// 2. Staff Client auto-discovery and connection
try (StaffClient staff = StaffClient.discoverAndConnect()) {
    var called = staff.requireSuccess(staff.callNextToken("REGISTRATION", "COUNTER-1"));
    System.out.println("Called token: " + called.getPayloadString("calledToken"));
}
```
If no server responds within the discovery deadline (`3000` ms across `3` attempts by default), `discoverAndConnect()` throws `TcpClient.TcpClientException` rather than silently connecting to `127.0.0.1`.

### 3.2 Automatic UDP Discovery with Manual Host/Port Fallback

When an application or GUI wants to try automatic LAN discovery first and fall back to a user-supplied host and port if UDP broadcast is blocked by a firewall/subnet:

```java
// Attempts live UDP discovery first; falls back to manual host/port only if discovery times out
try (CustomerClient customer = CustomerClient.discoverAndConnectWithFallback(manualHost, manualPort)) {
    var status = customer.requireSuccess(customer.requestQueueStatus("REGISTRATION"));
}

try (StaffClient staff = StaffClient.discoverAndConnectWithFallback(manualHost, manualPort)) {
    var waiting = staff.requireSuccess(staff.requestWaitingQueue("REGISTRATION"));
}
```

### 3.3 Custom `DiscoveryClient` or Multi-Server Selection (`fromDiscoveryResult`)

For custom discovery ports/timeouts or selecting from multiple discovered servers on a LAN (`discoverAllServers`):

```java
DiscoveryClient discoveryClient = new DiscoveryClient(8888, "255.255.255.255", 2000, 2);
List<DiscoveryResult> servers = discoveryClient.discoverAllServers(1500);

if (!servers.isEmpty()) {
    DiscoveryResult chosen = servers.get(0);
    try (CustomerClient customer = CustomerClient.fromDiscoveryResult(chosen)) {
        customer.connect();
        // Use connected customer client
    }
}
```

---

## 4. Port & Protocol Separation Matrix

| Module | Protocol | Port / Address | Purpose | Owner |
| :--- | :--- | :--- | :--- | :--- |
| **Server Discovery** | UDP Broadcast & Unicast | Port `8888` / `255.255.255.255` | Zero-configuration server lookup | Umesha (Member 3) |
| **TCP Central Server** | TCP (Java NIO) | Port `9090` (Default) | Request-response messaging | Tharusha (Member 2) |
| **TCP Client Communication** | TCP Socket | Connects to discovered TCP port | Customer/Staff operations | Gajanthan (Member 1) |
| **Live Announcements** | UDP Multicast | Port `8889` / Group `230.0.0.1` | One-to-many token call alerts | Dehami (Member 4) |
| **Queue Management** | In-memory Concurrency | Internal JVM Engine | Token & queue data structures | Madhushan (Member 5) |

---

## 5. Error Handling & Edge Cases

1. **Firewall / Subnet Blocks Broadcast:**
   - If broadcast packets are dropped by network switches, `discoverServer()` returns `Optional.empty()` after its cumulative 3.0-second deadline, and `CustomerClient.discoverAndConnect()` throws a descriptive `TcpClientException`.
   - Callers can use `discoverAndConnectWithFallback(manualHost, manualPort)` to fall back to user-configured coordinates.
2. **Multiple Network Interfaces (Wi-Fi + Ethernet / VirtualBox):**
   - `DiscoveryClient` automatically scans all active non-loopback network interfaces and transmits probes to their respective subnet broadcast addresses in addition to `255.255.255.255`.
3. **Multi-NIC Server Deployment:**
   - If the server has multiple network interfaces, an explicit advertised IP can be configured on `DiscoveryServer`:
     ```java
     new DiscoveryServer(8888, actualTcpPort, "QueueLessCentralServer", "192.168.1.100");
     ```
