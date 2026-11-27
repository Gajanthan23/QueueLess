# QueueLess – UDP Discovery Demonstration & Evaluation Guide

**Module:** UDP Broadcast Automatic Server Discovery  
**Author:** Member 3 – Umesha  
**Operating System:** Windows (PowerShell)  
**Target Package:** `com.queueless.network.discovery`  

---

## 1. Overview

This guide provides step-by-step instructions and **exact Windows PowerShell commands** to independently demonstrate and verify all aspects of the UDP discovery module during project evaluation or viva sessions.

---

## 2. Compilation Prerequisites

Before running demonstrations, compile the QueueLess project from the project root directory:

```powershell
# Open Windows PowerShell in project root (QueueLess/)
mvn clean test-compile -DskipTests
```

Or compile directly with `javac`:
```powershell
javac -d target/classes -cp target/classes (Get-ChildItem -Path src/main/java -Recurse -Filter *.java | ForEach-Object { $_.FullName })
```

---

## 3. Demonstration Scenarios

### Scenario 1: Successful UDP Broadcast Server Discovery & Unicast Response
*Demonstrates: Zero-configuration discovery, UDP broadcast probe, UDP unicast reply, IP and TCP port extraction.*

1. **Terminal 1 (Start Discovery Server):**
   ```powershell
   java -cp "target/classes;target/test-classes" com.queueless.network.discovery.DiscoveryServerDemo --tcp-port 9090
   ```
   *Expected Output:*
   ```text
   ==================================================================
           QueueLess – UDP Broadcast Discovery Server Demo           
   ==================================================================
   Discovery UDP Port : 8888
   Advertised TCP Port: 9090
   Server Identifier  : QueueLessCentralServer
   ------------------------------------------------------------------
   [READY] Discovery server is actively listening on UDP port 8888.
   [READY] When clients send broadcast queries, this server will respond with TCP port 9090.
   ```

2. **Terminal 2 (Run Discovery Client):**
   ```powershell
   java -cp "target/classes;target/test-classes" com.queueless.network.discovery.DiscoveryClientDemo
   ```
   *Expected Output:*
   ```text
   [PROBE] Broadcasting discovery probe across network interfaces...

   ==================== [DISCOVERY SUCCESS] =========================
   Server Instance Name : QueueLessCentralServer
   Discovered Server IP : 127.0.0.1
   Actual TCP Port      : 9090
   Round-Trip Latency   : 4 ms (Total elapsed: 6 ms)
   Full Endpoint String : 127.0.0.1:9090
   Fallback Flag        : false
   ==================================================================

   [INTEGRATION HAND-OFF CODE]
     CustomerClient customer = new CustomerClient("127.0.0.1", 9090);
     customer.connect();
   ```

---

### Scenario 2: Timeout Handling When Server is Unavailable
*Demonstrates: Client probes network, retries within 3-second deadline, detects server is offline, and strictly adheres to safety rule by NOT automatically connecting to localhost.*

1. Ensure **NO** Discovery Server is running.
2. **Terminal 1 (Run Discovery Client):**
   ```powershell
   java -cp "target/classes;target/test-classes" com.queueless.network.discovery.DiscoveryClientDemo
   ```
   *Expected Output:*
   ```text
   [PROBE] Broadcasting discovery probe across network interfaces...

   [TIMEOUT] Discovery probe timed out after 3008 ms.
   [POLICY] Automatic connection to localhost is disabled per protocol safety rules.
   [OPTIONAL FALLBACK] If caller chooses to use fallback:
     Using fallback endpoint: 127.0.0.1:9090 (isFallback=true)
     CustomerClient customer = new CustomerClient("127.0.0.1", 9090);
   ```

---

### Scenario 3: Configurable & Dynamic TCP Port Discovery
*Demonstrates: Server dynamically advertises a non-default TCP port (e.g. 9876), and client receives the exact port.*

1. **Terminal 1 (Start Server on custom TCP port 9876):**
   ```powershell
   java -cp "target/classes;target/test-classes" com.queueless.network.discovery.DiscoveryServerDemo --tcp-port 9876 --name "CustomPortServer"
   ```

2. **Terminal 2 (Run Client):**
   ```powershell
   java -cp "target/classes;target/test-classes" com.queueless.network.discovery.DiscoveryClientDemo
   ```
   *Observation:* Client prints `Actual TCP Port : 9876` and `Server Instance Name : CustomPortServer`.

---

### Scenario 4: Invalid and Oversized Packet Rejection
*Demonstrates: Server ignores random corrupt packets and oversized datagrams (> 512 bytes) without crashing.*

1. **Terminal 1 (Start Server):**
   ```powershell
   java -cp "target/classes;target/test-classes" com.queueless.network.discovery.DiscoveryServerDemo
   ```

2. **Terminal 2 (Send Invalid Payload using PowerShell UDP):**
   ```powershell
   $udpClient = New-Object System.Net.Sockets.UdpClient
   $bytes = [System.Text.Encoding]::UTF8.GetBytes("INVALID_CORRUPT_UDP_DATA")
   $udpClient.Send($bytes, $bytes.Length, "127.0.0.1", 8888)
   $udpClient.Close()
   Write-Host "Sent corrupt packet. Server should remain alive without error."
   ```

3. **Terminal 2 (Send Oversized 600-byte Payload):**
   ```powershell
   $udpClient = New-Object System.Net.Sockets.UdpClient
   $oversized = [byte[]](1..600 | ForEach-Object { 65 }) # 600 'A' characters
   $udpClient.Send($oversized, $oversized.Length, "127.0.0.1", 8888)
   $udpClient.Close()
   Write-Host "Sent 600-byte oversized packet. Server should reject without crashing."
   ```

4. **Terminal 2 (Verify Normal Discovery Still Works):**
   ```powershell
   java -cp "target/classes;target/test-classes" com.queueless.network.discovery.DiscoveryClientDemo
   ```
   *Observation:* Normal client discovers server immediately in ~4 ms.

---

### Scenario 5: Server Restart Demonstration
*Demonstrates: Server lifecycle management, clean shutdown, port release, and restart.*

1. In Terminal 1, press `[ENTER]` to stop `DiscoveryServer`.
2. Start it again on the same port:
   ```powershell
   java -cp "target/classes;target/test-classes" com.queueless.network.discovery.DiscoveryServerDemo --tcp-port 9090
   ```
   *Observation:* Starts cleanly without `BindException` due to `SO_REUSEADDR`.
3. In Terminal 2, run client: discovers server immediately.

---

### Scenario 6: Two Laptops on the Same Local Network (LAN Demonstration)
*Demonstrates: Real physical cross-machine discovery across a Wi-Fi network or mobile hotspot.*

1. **Setup:** Connect Laptop A (Server) and Laptop B (Client) to the same Wi-Fi router or phone hotspot.
2. **Laptop A (Server IP e.g. 192.168.1.105):**
   - Allow UDP port 8888 through Windows Firewall:
     ```powershell
     # Run in Administrator PowerShell on Laptop A:
     New-NetFirewallRule -DisplayName "QueueLess UDP Discovery" -Direction Inbound -Protocol UDP -LocalPort 8888 -Action Allow
     ```
   - Start DiscoveryServer:
     ```powershell
     java -cp "target/classes;target/test-classes" com.queueless.network.discovery.DiscoveryServerDemo --tcp-port 9090
     ```
3. **Laptop B (Client):**
   - Run DiscoveryClient:
     ```powershell
     java -cp "target/classes;target/test-classes" com.queueless.network.discovery.DiscoveryClientDemo
     ```
   - *Result:* Laptop B automatically prints:
     ```text
     Discovered Server IP : 192.168.1.105
     Actual TCP Port      : 9090
     ```

---

### Scenario 7: Wireshark UDP Packet Analysis
*Demonstrates: Inspecting discovery frames at the network packet level.*

1. Open **Wireshark** on your machine.
2. Select your active network adapter (e.g., `Wi-Fi` or `Npcap Loopback Adapter` for localhost testing).
3. In the display filter bar, enter:
   ```text
   udp.port == 8888
   ```
4. Click **Apply** (or press Enter).
5. Run `DiscoveryClientDemo`.
6. Inspect the captured packets:
   - **Packet 1 (Broadcast Request):**
     - Source: Client IP / Ephemeral Port (e.g., `192.168.1.45:54321`)
     - Destination: `255.255.255.255:8888`
     - Protocol: `UDP`
     - Data: `{"protocol":"QUEUETCP_DISCOVERY","version":"1.0","type":"DISCOVERY_REQUEST"}`
   - **Packet 2 (Unicast Response):**
     - Source: Server IP:8888 (e.g., `192.168.1.105:8888`)
     - Destination: Client IP:Ephemeral Port (e.g., `192.168.1.45:54321`)
     - Protocol: `UDP`
     - Data: `{"protocol":"QUEUETCP_DISCOVERY","version":"1.0","type":"DISCOVERY_RESPONSE","serverName":"QueueLessCentralServer","tcpPort":9090}`
