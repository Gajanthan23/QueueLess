# QueueLess – Smart Virtual Queue Management System

[![QueueLess CI](https://github.com/Gajanthan23/QueueLess/actions/workflows/ci.yml/badge.svg)](https://github.com/Gajanthan23/QueueLess/actions/workflows/ci.yml)

## Project Overview

Traditional physical queues in service centers, banks, clinics, and university offices often lead to crowded waiting areas, long waiting times, uncertainty about service progress, and poor customer experience. Customers must physically stand in line or remain in a waiting room without accurate visibility into their queue position or estimated wait time.

**QueueLess** solves this problem by providing a **Smart Virtual Queue Management System** built with **Java 21 Network Programming, Java NIO, UDP Broadcast Discovery, UDP Multicast Announcements, and a modern Java Swing + FlatLaf Desktop Frontend**. Customers can discover the server on the LAN, join service queues remotely, obtain virtual tokens, monitor their live queue positions and estimated waiting times, and receive real-time multicast announcements when their tokens are called by service staff.

---

## Main Modules

1. **Central Server Application (`QueueLessServer` / `NioServer`)**
   - Coordinates all thread-safe queue state (`QueueManager` & `QueueRequestHandler`), token generation (`REGISTRATION -> A`, `CASHIER -> B`, `ADVISORY -> C`), waiting time estimation, non-blocking Java NIO client sessions (TCP port `9090`), UDP Broadcast discovery responses (UDP port `8888`), and UDP Multicast announcements (`230.0.0.1:8889`).
2. **Customer Desktop Application (`CustomerApplication` / `CustomerClient`)**
   - Blue-and-white FlatLaf Swing desktop portal featuring a 6-screen workflow:
     1. **Welcome & Server Connection Screen:** One-click UDP Broadcast auto-discovery or manual host/port connection.
     2. **Service Selection Screen:** Interactive dashboard cards for `REGISTRATION`, `CASHIER`, and `ADVISORY`.
     3. **Customer Details Screen:** Validated customer name entry.
     4. **Join Queue Screen:** Live service queue load preview and virtual token request submission.
     5. **Token Confirmation Screen:** Hero `TokenCard` displaying the issued token number, initial FIFO position, and estimated waiting time.
     6. **Live Queue Tracking Screen:** Real-time UDP Multicast token call announcement banner, live position and wait-time `StatusCard`s, and manual refresh.
3. **Staff Counter Desktop Application (`StaffApplication` / `StaffClient`)**
   - Blue-and-white FlatLaf Swing staff console featuring:
     1. **Staff Connection Screen:** Auto-discovery via `DiscoveryClient` or manual host/port connection.
     2. **Staff Counter Dashboard:**
        - **Counter Selection Section:** Service queue selector (`REGISTRATION`, `CASHIER`, `ADVISORY`) and Counter ID selector (`COUNTER-1`..`COUNTER-4` or custom ID).
        - **Waiting Queue Table:** Live FIFO `JTable` of waiting tokens and service summary cards.
        - **Token Operation Controls:** `Call Next Token`, `Mark Token as Served`, `Skip Called Token` (with optional skip reason), and an active counter `TokenCard`.

---

## Networking Technologies & Port Matrix

| Subsystem | Technology | Address / Port | Purpose |
| :--- | :--- | :--- | :--- |
| **Client-Server Messaging** | TCP Sockets & Java NIO (`Selector`, `ServerSocketChannel`, `SocketChannel`) | TCP Port `9090` | Reliable newline-delimited UTF-8 JSON request/response communication |
| **Automatic Server Discovery** | UDP Broadcast & Unicast (`DatagramSocket`) | UDP Port `8888` (`255.255.255.255`) | Zero-configuration local server IP and actual bound TCP port lookup |
| **Live Queue Announcements** | UDP Multicast (`MulticastSocket`) | Group `230.0.0.1`, UDP Port `8889` | Real-time one-to-many `TOKEN_CALLED` and `COUNTER_ASSIGNED` broadcasts |
| **Concurrency & GUI** | Multithreading, Per-Service Locks & `SwingWorker` | In-Memory JVM & Swing EDT | Thread-safe queue mutations and non-blocking desktop GUI responsiveness |

---

## Technology Stack

- **Language:** Java 21
- **Build Tool:** Apache Maven
- **Core Networking:** Java NIO (`java.nio.channels`), TCP Sockets (`java.net.Socket`), UDP Broadcast & UDP Multicast (`DatagramSocket`, `MulticastSocket`)
- **Desktop Frontend:** Java Swing + FlatLaf (`com.formdev:flatlaf:3.5.4`)
- **Testing:** JUnit Jupiter 5 (`5.10.2`) & Maven Surefire (`3.2.5`)
- **CI/CD:** GitHub Actions (`QueueLess CI` on Ubuntu with Temurin JDK 21)

---

## How to Build, Test, and Run

### 1. Run Full Build & Test Suite
```powershell
mvn clean verify
```

### 2. Start the Central Server
```powershell
mvn exec:java -Dexec.mainClass="com.queueless.server.QueueLessServer"
```

### 3. Run the Customer Desktop Application (Swing GUI)
```powershell
mvn exec:java -Dexec.mainClass="com.queueless.ui.CustomerApplication"
```

### 4. Run the Staff Counter Desktop Application (Swing GUI)
```powershell
mvn exec:java -Dexec.mainClass="com.queueless.ui.StaffApplication"
```

### 5. Run the Console Live Demo
```powershell
mvn exec:java -Dexec.mainClass="com.queueless.server.QueueLessDemo"
```

---

## Project Structure

```text
QueueLess/
├── src/
│   ├── main/
│   │   ├── java/com/queueless/
│   │   │   ├── server/                 # QueueLessServer, NioServer, ClientHandler, RequestHandler, QueueLessDemo
│   │   │   ├── client/                 # TcpClient, CustomerClient, StaffClient
│   │   │   ├── common/                 # MessageProtocol (UTF-8 JSON & newline FrameReader)
│   │   │   ├── queue/                  # QueueManager, QueueRequestHandler
│   │   │   ├── model/                  # Token, TokenStatus, QueueStatus, and operation result records
│   │   │   ├── network/
│   │   │   │   ├── discovery/          # DiscoveryConfig, DiscoveryResult, DiscoveryServer, DiscoveryClient
│   │   │   │   └── multicast/          # MulticastConfig, AnnouncementMessage, MulticastManager, MulticastListener
│   │   │   └── ui/                     # CustomerApplication, StaffApplication
│   │   │       ├── components/         # UiTheme, HeaderPanel, NavigationPanel, TokenCard, StatusCard, CustomButton, LoadingPanel, ConnectionStatusPanel
│   │   │       ├── customer/           # WelcomeConnectionPanel, ServiceSelectionPanel, CustomerDetailsPanel, JoinQueuePanel, TokenConfirmationPanel, LiveQueueTrackingPanel
│   │   │       └── staff/              # StaffConnectionPanel, StaffDashboardPanel, WaitingQueueTablePanel, CounterSelectionPanel, TokenOperationControlsPanel
│   │   └── resources/
│   │       ├── images/
│   │       └── icons/
│   └── test/
│       └── java/com/queueless/         # 33 JUnit 5 unit & integration test classes (212 tests)
├── docs/
│   ├── architecture/                   # Protocol, TCP client, UDP discovery, UDP multicast, and Swing UI guides
│   ├── coordination/                   # Team integration requirements
│   └── project-completion-audit.md     # Full project audit & completion report
├── README.md
└── pom.xml
```

---

## Development Status

**Current Status:** `Complete (All Networking, Queue Management, and Swing GUI Modules Integrated & Verified)`
