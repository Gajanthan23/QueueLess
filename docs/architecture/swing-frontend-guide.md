# QueueLess – Java Swing & FlatLaf Desktop Frontend Guide

**Package:** `com.queueless.ui`  
**Entry Points:** `com.queueless.ui.CustomerApplication` and `com.queueless.ui.StaffApplication`  
**Theme:** FlatLaf Light (`com.formdev:flatlaf:3.5.4`) with Blue & White Dashboard Palette (`UiTheme`)

---

## 1. Architecture & Threading Model

The QueueLess desktop frontend strictly adheres to clean layering and Swing concurrency best practices:
- **Zero Business Logic in UI:** All token generation, FIFO queue ordering, position calculation, and counter assignment logic runs on the central server inside `QueueManager`.
- **Zero Raw Socket Code in UI:**
  - `CustomerApplication` communicates exclusively through `CustomerClient`, `DiscoveryClient`, and `MulticastListener`.
  - `StaffApplication` communicates exclusively through `StaffClient` and `DiscoveryClient`.
- **Non-Blocking Event Dispatch Thread (EDT):**
  - Every network operation (`discoverServer()`, `connect()`, `joinQueue()`, `requestTokenInfo()`, `requestQueuePosition()`, `requestEstimatedWaitingTime()`, `requestQueueStatus()`, `requestWaitingQueue()`, `callNextToken()`, `markTokenServed()`, `skipToken()`) executes asynchronously on a background `SwingWorker` thread.
  - All Swing component updates run strictly on the EDT (`SwingWorker.done()` or `SwingUtilities.invokeLater(...)`).

---

## 2. Package & Component Structure

```text
src/main/java/com/queueless/ui/
├── CustomerApplication.java               # Customer desktop entry point & 6-screen workflow controller
├── StaffApplication.java                  # Staff counter desktop entry point & dashboard controller
├── components/
│   ├── UiTheme.java                       # FlatLaf setup, Blue & White palette, fonts, borders, vector icons
│   ├── HeaderPanel.java                   # Top brand header with embedded ConnectionStatusPanel
│   ├── NavigationPanel.java               # Step breadcrumb bar & Disconnect button
│   ├── TokenCard.java                     # Hero card for displaying token number, service, status badge & detail
│   ├── StatusCard.java                    # Metric dashboard card (title, large value, subtitle)
│   ├── CustomButton.java                  # Modern rounded button (PRIMARY, SECONDARY, SUCCESS, WARNING, DANGER)
│   ├── LoadingPanel.java                  # Non-blocking indeterminate progress bar & status message
│   └── ConnectionStatusPanel.java         # Live connection state pill (Connected, Discovering, Disconnected, Error)
├── customer/
│   ├── WelcomeConnectionPanel.java        # 1. Auto-Discover (UDP Broadcast) or Manual Host/Port connection
│   ├── ServiceSelectionPanel.java         # 2. Select REGISTRATION, CASHIER, or ADVISORY service cards
│   ├── CustomerDetailsPanel.java          # 3. Enter & validate customer full name
│   ├── JoinQueuePanel.java                # 4. Review selection, live queue load preview & Get Virtual Token
│   ├── TokenConfirmationPanel.java        # 5. Issued TokenCard, initial position & estimated wait confirmation
│   └── LiveQueueTrackingPanel.java        # 6. Live token tracking, manual Refresh & UDP Multicast announcement banner
└── staff/
    ├── StaffConnectionPanel.java          # 1. Auto-Discover or Manual Host/Port staff console connection
    ├── StaffDashboardPanel.java           # 2. Main staff counter dashboard layout
    ├── WaitingQueueTablePanel.java        # 3. FIFO waiting queue JTable & summary StatusCards
    ├── CounterSelectionPanel.java         # 4. Service queue & Counter ID selectors + Refresh button
    └── TokenOperationControlsPanel.java   # 5. Call Next Token, Mark Served, Skip Token (with reason) & active TokenCard
```

---

## 3. How to Run the Applications

### Step 1: Compile the Project
```powershell
mvn clean test-compile
```

### Step 2: Start the Central Server (`QueueLessServer`)
Starts the Java NIO TCP server (port `9090`), UDP Broadcast Discovery responder (port `8888`), and UDP Multicast announcer (`230.0.0.1:8889`):
```powershell
mvn exec:java -Dexec.mainClass="com.queueless.server.QueueLessServer"
```

### Step 3: Launch the Customer Desktop Application (`CustomerApplication`)
In a new terminal window:
```powershell
mvn exec:java -Dexec.mainClass="com.queueless.ui.CustomerApplication"
```

### Step 4: Launch the Staff Counter Desktop Application (`StaffApplication`)
In another terminal window:
```powershell
mvn exec:java -Dexec.mainClass="com.queueless.ui.StaffApplication"
```
