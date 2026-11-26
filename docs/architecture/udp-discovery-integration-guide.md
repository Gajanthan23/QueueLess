# QueueLess – UDP Server Discovery Integration Guide

**Author:** Member 3 – Umesha (UDP Broadcast – Automatic Server Discovery)  
**Package:** `com.queueless.network.discovery`  
**Target Branch:** `feature/udp-discovery`  

---

## 1. Overview for the Development Team

This integration guide provides exact, copy-pasteable Java snippets and architectural guidelines for integrating the **UDP Broadcast Server Discovery Module** with:
1. **Tharusha's Java NIO Central Server (`QueueLessServer`)**
2. **Gajanthan's TCP Clients (`CustomerClient` & `StaffClient`)**
3. **Dehami's UDP Multicast Announcements**

The discovery module allows customer and staff clients to automatically discover the running `QueueLessServer`'s IP address and actual TCP port without hardcoding addresses or requiring manual user entry.

---

## 2. Integration with Tharusha (Central Server – `QueueLessServer`)

### 2.1 Server Startup Integration
In `com.queueless.server.QueueLessServer`, once the Java NIO `ServerSocketChannel` binds to its TCP port (e.g., port 9090 or a dynamic port), instantiate and start `DiscoveryServer`.

```java
package com.queueless.server;

import com.queueless.network.discovery.DiscoveryConfig;
import com.queueless.network.discovery.DiscoveryServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.channels.ServerSocketChannel;

public class QueueLessServer {

    private ServerSocketChannel serverChannel;
    private DiscoveryServer discoveryServer;

    public void start(int tcpPort) throws IOException {
        // 1. Bind Java NIO TCP ServerSocketChannel
        serverChannel = ServerSocketChannel.open();
        serverChannel.configureBlocking(false);
        serverChannel.bind(new InetSocketAddress(tcpPort));

        // Retrieve actual bound TCP port (essential if port was 0 / dynamic)
        int actualTcpPort = serverChannel.socket().getLocalPort();
        System.out.println("[TCP SERVER] Listening for client connections on TCP port: " + actualTcpPort);

        // 2. Launch DiscoveryServer on dedicated background daemon thread
        // Does NOT block or interact with your Java NIO Selector thread!
        discoveryServer = new DiscoveryServer(actualTcpPort, "QueueLessCentralServer");
        discoveryServer.start();
        System.out.println("[DISCOVERY] UDP responder active on port " + discoveryServer.getBoundPort());

        // 3. Register serverChannel with NIO Selector and enter event loop...
    }

    public void stop() {
        // Stop discovery responder cleanly
        if (discoveryServer != null && discoveryServer.isRunning()) {
            discoveryServer.stop();
            System.out.println("[DISCOVERY] UDP responder stopped.");
        }

        // Close TCP channel
        if (serverChannel != null && serverChannel.isOpen()) {
            try {
                serverChannel.close();
            } catch (IOException ignored) {}
        }
    }
}
```

### 2.2 Key Server Guarantees
* **Non-Blocking NIO Loop:** `DiscoveryServer` runs on its own background daemon thread (`DiscoveryServer-Listener`). It **never** registers channels with or blocks your `Selector.select()` loop.
* **Actual Port Advertisement:** Pass the actual bound port `serverChannel.socket().getLocalPort()` so clients always receive the live port even if configured dynamically.
* **Safe Shutdown:** Calling `discoveryServer.stop()` cleanly terminates the background listener thread and closes the datagram socket without throwing unhandled exceptions.

---

## 3. Integration with Gajanthan (TCP Clients – `CustomerClient` & `StaffClient`)

### 3.1 Customer Client Discovery Flow
Instead of hardcoding `"127.0.0.1:9090"`, clients invoke `DiscoveryClient` to locate the server dynamically:

```java
package com.queueless.client;

import com.queueless.network.discovery.DiscoveryClient;
import com.queueless.network.discovery.DiscoveryResult;
import java.util.Optional;

public class CustomerApp {

    public static void main(String[] args) {
        System.out.println("[DISCOVERY] Searching for QueueLess server on local network...");

        DiscoveryClient discoveryClient = new DiscoveryClient();
        Optional<DiscoveryResult> resultOpt = discoveryClient.discoverServer();

        if (resultOpt.isPresent()) {
            DiscoveryResult result = resultOpt.get();
            System.out.println("[DISCOVERY] Found server at " + result.toEndpointString()
                    + " (Latency: " + result.getResponseTimeMs() + " ms)");

            // Directly passes discovered host and TCP port to Gajanthan's CustomerClient!
            try (CustomerClient client = new CustomerClient(result.getHost(), result.getTcpPort())) {
                client.connect();
                System.out.println("[CONNECTED] Successfully established TCP session.");

                // Proceed with joinQueue(), etc.
                var response = client.joinQueue("Alice Smith", "REGISTRATION");
                System.out.println("Token issued: " + response.getPayload().get("tokenNumber"));
            } catch (Exception e) {
                System.err.println("TCP Connection failed: " + e.getMessage());
            }

        } else {
            // Discovery timed out after 3.0s deadline
            System.err.println("[ERROR] No QueueLess server found on local network.");
            System.err.println("Please check network connection or configure server address manually.");
        }
    }
}
```

### 3.2 Staff Client with Optional Fallback
If counter staff require an explicit fallback when working on isolated subnets:

```java
// Uses live discovery if available, or seamlessly falls back to 192.168.1.10:9090
DiscoveryClient discovery = new DiscoveryClient();
DiscoveryResult result = discovery.discoverWithFallback("192.168.1.10", 9090);

StaffClient staff = new StaffClient(result.getHost(), result.getTcpPort());
staff.connect();
```

---

## 4. Port & Protocol Separation Matrix

| Module | Protocol | Port / Address | Purpose | Owner |
| :--- | :--- | :--- | :--- | :--- |
| **Server Discovery** | UDP Broadcast & Unicast | Port `8888` / `255.255.255.255` | Zero-configuration server lookup | Umesha (Member 3) |
| **TCP Central Server** | TCP (Java NIO) | Port `9090` (Default) | Request-response messaging | Tharusha (Member 2) |
| **TCP Client Communication** | TCP Socket | Connects to server TCP port | Customer/Staff operations | Gajanthan (Member 1) |
| **Live Announcements** | UDP Multicast | Port `8889` / Group `230.0.0.1` | One-to-many token call alerts | Dehami (Member 4) |
| **Queue Management** | In-memory Concurrency | Internal JVM Engine | Token & queue data structures | Madhushan (Member 5) |

**Notice:** Port `8888` (Discovery), Port `9090` (TCP), and Port `8889` (Multicast) are completely distinct and will never contend for socket bindings.

---

## 5. Error Handling & Edge Cases

1. **Firewall / Subnet Blocks Broadcast:**
   - If broadcast packets are dropped by network switches, `discoverServer()` returns `Optional.empty()` after its cumulative 3.0-second deadline.
   - It **does not** automatically or silently default to localhost. The application developer can decide whether to prompt the user or use `discoverWithFallback(...)`.
2. **Multiple Network Interfaces (Wi-Fi + Ethernet / VirtualBox):**
   - `DiscoveryClient` automatically scans all active network interfaces and transmits probes to their respective subnet broadcast addresses in addition to `255.255.255.255`.
3. **Multi-NIC Server Deployment:**
   - If the server has multiple network interfaces, Tharusha can provide an explicit advertised IP:
     ```java
     new DiscoveryServer(8888, tcpPort, "QueueLessServer", "192.168.1.100");
     ```
