# QueueLess – Smart Virtual Queue Management System

[![QueueLess CI](https://github.com/Gajanthan23/QueueLess/actions/workflows/ci.yml/badge.svg)](https://github.com/Gajanthan23/QueueLess/actions/workflows/ci.yml)

## Project Overview

Traditional physical queues in service centers, banks, clinics, and public offices often lead to crowded waiting areas, long waiting times, uncertainty about service progress, and poor customer experience. Customers must physically stand in line or remain in a waiting room without accurate visibility into their queue position or estimated wait time.

**QueueLess** addresses this problem by providing a **Smart Virtual Queue Management System** built with Java Network Programming and Java NIO. Customers can join service queues remotely, obtain virtual tokens, monitor their live queue positions and estimated waiting times, and receive real-time announcements when their tokens are called by service staff.

---

## Main Modules

1. **Customer Application (`CustomerClient`)**
   - Allows customers to discover the queue server, request virtual tokens for specific services, view their current queue position and estimated waiting time, and listen for real-time token call announcements.
2. **Staff Application (`StaffClient`)**
   - Enables service counter staff to connect to the central server, view active queues, call the next customer token, update service status, and trigger real-time queue announcements.
3. **Central Server Application (`QueueLessServer`)**
   - Coordinates all queue state, token generation, waiting time estimation, client sessions, discovery responses, and multicast announcements across connected customer and staff clients.

---

## Networking Technologies

QueueLess leverages core Java networking capabilities to support different communication patterns:

- **TCP (Transmission Control Protocol):** Provides reliable, ordered, connection-oriented communication between clients (Customer and Staff applications) and the central server for critical operations such as token requests, status queries, and counter actions.
- **Java NIO (Non-blocking I/O):** Uses `Selector`, `ServerSocketChannel`, and `SocketChannel` to efficiently manage multiple concurrent TCP client connections without dedicating a blocking thread to every connected client.
- **UDP Broadcast:** Enables automatic server discovery on the local network so Customer and Staff clients can locate the active `QueueLessServer` IP address and port without manual configuration.
- **UDP Multicast:** Broadcasts real-time queue updates and token call announcements simultaneously to all subscribed customer displays and client applications with minimal network overhead.
- **Multithreading:** Supports concurrent request processing, background discovery listeners, announcement broadcasters, and responsive client-server operations.

---

## Planned Features

- **Virtual Token Generation:** Unique, sequential token assignment per service category.
- **Queue Position Tracking:** Real-time tracking of each customer's position in line.
- **Estimated Waiting Time:** Dynamic calculation of expected wait time based on queue length and service rate.
- **Staff Token Management:** Controls for calling the next token, recalling tokens, and completing service.
- **Real-Time Announcements:** Instant notification to waiting clients via UDP Multicast when a token is called.
- **Multiple Concurrent Clients:** Scalable handling of simultaneous Customer and Staff connections via Java NIO.
- **Automatic Server Discovery:** Zero-configuration local server lookup using UDP Broadcast.

---

## Technology Stack

- **Language:** Java 21
- **Build Tool:** Apache Maven
- **Core Networking:** Java NIO (`java.nio.channels`), TCP Sockets (`java.net`), UDP Broadcast & UDP Multicast (`DatagramSocket`, `MulticastSocket`, `DatagramChannel`)
- **Concurrency:** Java Multithreading (`java.util.concurrent`)
- **User Interface:** Java Swing (planned for future GUI implementation)
- **Version Control:** Git & GitHub
- **IDE:** IntelliJ IDEA / Antigravity

---

## Project Structure

```text
QueueLess/
│
├── src/
│   ├── main/
│   │   ├── java/
│   │   │   └── com/
│   │   │       └── queueless/
│   │   │           ├── server/     # Central server entry point and server-side orchestration
│   │   │           ├── client/     # Customer and Staff client entry points and client handlers
│   │   │           ├── network/    # TCP NIO channels, UDP broadcast discovery, and UDP multicast components
│   │   │           ├── queue/      # Queue management algorithms, token generation, and wait-time logic
│   │   │           ├── model/      # Domain models (Token, Customer, ServiceCounter, QueueStatus)
│   │   │           ├── ui/         # Future Java Swing graphical user interfaces for clients and displays
│   │   │           └── common/     # Shared protocol constants, message formats, and utility classes
│   │   │
│   │   └── resources/              # Configuration files and static application resources
│   │
│   └── test/
│       └── java/
│           └── com/
│               └── queueless/
│                   ├── server/     # Server component unit and integration tests
│                   ├── queue/      # Queue logic and token management tests
│                   └── network/    # Network protocol and channel handling tests
│
├── docs/
│   ├── architecture/               # System architecture and protocol specifications
│   ├── diagrams/                   # Network topology, sequence, and class diagrams
│   └── testing/                    # Test plans and verification documentation
│
├── README.md
├── pom.xml
├── .gitignore
└── .gitattributes
```

---

## Development Status

**Current Status:** `Initial Setup Stage`

The repository structure, Maven build configuration (Java 21), and foundational entry-point classes have been initialized. Networking protocols, Java NIO selectors, queue management logic, and graphical user interfaces will be implemented incrementally in upcoming development phases.
