# Online Auction System

A **distributed computing** project built with **Java RMI** (Remote Method Invocation) and **socket-based streaming**, simulating a real-time auction backend similar to eBay.

---

## 🏗️ Architecture

```
┌────────────────────────────────────────────────────────┐
│                     AuctionServer                      │
│  ┌─────────────────────┐   ┌────────────────────────┐  │
│  │   RMI Service       │   │   TCP Stream Server    │  │
│  │  (port 1099)        │   │   (port 5000)          │  │
│  │                     │   │                        │  │
│  │ AuctionServiceImpl  │   │ StreamServer           │  │
│  │ - placeBid()        │   │ - Push notifications   │  │
│  │ - addAuctionItem()  │   │ - keeps client streams │  │
│  │ - getHighestBid()   │   │                        │  │
│  │ - register/login()  │   └────────────────────────┘  │
│  └─────────────────────┘           ▲ Socket push       │
│            ▲ RMI Request/Response  │                   │
└────────────┼───────────────────────┼───────────────────┘
             │                       │
┌────────────┴───────────────────────┴────────────────┐
│                   Auction Clients                   │
│                                                     │
│  [ CLI Client ]               [ GUI Client ]        │
│  - Interactive menus          - Dark/Light Theme    │
│  - Text-based stream          - Live-updating table │
│  - Admin capabilities         - Real-time Feed tab  │
└─────────────────────────────────────────────────────┘
```

## 🧠 Distributed Systems Concepts Used

This project implements fundamental and advanced concepts in distributed computing:

1. **Remote Method Invocation (RMI) / RPC**:
   Clients interact with the central server by calling Java methods located on a remote machine (`placeBid`, `addAuctionItem`) exactly as if they were local function calls.
2. **Event-Driven Publish-Subscribe (Push vs. Poll)**:
    Using TCP Sockets, the `StreamServer` acts as an event broadcaster. Instead of clients constantly polling the server to check if they've been outbid, the server automatically pushes real-time text streams to all connected sockets simultaneously.
3. **Concurrency Control & Synchronization**: 
    With multiple distributed clients potentially placing bids on the exact same item down to the millisecond, the system uses fine-grained thread locking (`synchronized(item)` block). This serializes concurrent requests specifically per-item, preventing data tearing and race conditions (lost updates) while allowing simultaneous bids on *different* items.
4. **Data Marshalling & Serialization**:
    Converting complex Java POJO objects (`AuctionItem`, `Bid`) into transmission-ready byte streams passed seamlessly across the network over RMI and sockets.
5. **Fault Tolerance & State Persistence**:
    The server intercepts system shutdown signals via `Runtime Shutdown Hooks` and serializes the complete application state (Items, Bidders, Bid Histories, Timers) to disk (`auction_data.ser`). On bootup, it deserializes and resurrects this state.
6. **Asynchronous Background Daemons**:
    The `AuctionTimer` operates as a separate background daemon thread within the distributed server namespace, actively modifying distributed state (expiring items) asynchronously from the primary request-response user loop.
7. **Distributed Authentication & RBAC**:
    Simulated Role-Based Access Control enforcing network actions. Users register with SHA-256 hashed passwords. Specifically, adding items over the network requires verified `admin` privileges.
8. **Transparent Remote Data Access**:
    The `getBidHistory(itemId)` RMI call allows clients to query the complete transactional history of any distributed auction object. The server returns a snapshot copy of the synchronized bid list, ensuring thread-safe access without exposing internal state.
9. **Fault-Tolerant Reconnection with Exponential Backoff**:
    When the TCP stream connection drops (server restart, network partition), clients automatically retry using exponential backoff (2s -> 4s -> 8s -> 16s, capped at 30s). This is a standard distributed systems strategy to avoid thundering-herd reconnection storms while ensuring eventual recovery.
10. **Autonomous Proxy Agents (Server-Side Delegation)**:
    Users can register a maximum bid limit via `setProxyBid()`. The server then acts as an autonomous agent on their behalf -- automatically placing counter-bids whenever the user is outbid, with a minimum increment of 2% or Rs.1. This demonstrates delegation of complex state-machine logic to the distributed server, executing reliably even when the client is offline.
11. **Heartbeat & Liveness Detection**:
    The `StreamServer` broadcasts a `[PING]` message every 3 seconds. Each client runs a `HeartbeatWatchdog` daemon that monitors the time since the last received message. If no heartbeat arrives within 10 seconds, the watchdog raises a liveness alert -- mimicking the failure detection mechanisms used in production distributed systems like Zookeeper and Cassandra.
12. **Physical Clock Synchronization**:
    The GUI fetches the server's authoritative timestamp via `getServerTime()` on every refresh cycle. It computes a `clockOffset` (server time - local time) and applies it to all countdown timers. This corrects client clock drift and ensures all countdown displays are synchronized to the single authoritative server clock, similar to how NTP works.

## 🚀 The Pipeline (How to Run)

Follow this exact pipeline to run and test the complete system:

### 1. Compile the Project
Builds all Java code securely supporting cross-platform `UTF-8` and places bytecode in the `/out` directory.
```bash
.\compile.bat
```

### 2. Start the Server
Spins up the centralized server namespace (RMI Registry, StreamServer, AuctionTimer, and State Persistence Manager).
```bash
.\start_server.bat
```
*(Note: A default admin account is automatically seeded as Username: `admin`, Password: `admin123`)*

### 3. Launch Clients (Multi-Window Simulation)
You can spawn as many clients as you want in concurrent windows to simulate a network of users!

**To launch the Graphic User Interface (GUI):**
```bash
.\start_gui.bat
```

**To launch the Terminal Command-Line Interface (CLI):**
```bash
.\start_client.bat
```

## 🎮 Features & Workflows

- **User Authentication**: Register globally or login as a returning bidder.
- **Admin Workflow**: Login as `admin` to natively access the "Add Item" interface and push new items to the global network. 
- **Live Updating Views**: The GUI table refreshes the remaining auction timer countdowns and active highest bids automatically.
- **Live Stream Feed**: Watch the "Live Feed" tab in GUI (or CLI output) to receive live broadcast notifications when new items are added, users register, or outbids occur.
- **Bid History**: View the complete chronological bid history for any item (active or closed) via the "Bid History" tab in GUI or menu option 4 in CLI.
- **Auto-Reconnection**: If the stream server connection drops, clients automatically reconnect using exponential backoff -- no manual intervention needed.
- **Auction End Notification**: When an item's timer expires, all connected clients receive a broadcast declaring the winner (or marking it unsold).
- **Item Filtering**: Filter the items table by status (All / Active Only / Closed Only) to quickly find items you can still bid on. Columns are also sortable.
- **End Auction Early (Admin)**: Admin can select any active item and immediately close the auction, triggering the winner announcement broadcast to all clients.
- **Winner Notification on Login**: When a user logs in, they are notified of any auctions they won while offline with a congratulations dialog.
- **Delete Item (Admin)**: Admin can permanently delete any auction item (active or closed) from the system. Deletion is broadcast to all connected clients.

## 📁 System Structure

```
Online Auction System/
├── src/
│   ├── common/
│   │   ├── AuctionService.java       (Remote Interface)
│   │   ├── AuctionItem.java          (Serializable POJO)
│   │   └── Bid.java                  (Serializable POJO)
│   ├── server/
│   │   ├── AuctionServer.java        (Bootstrapper / Entry point)
│   │   ├── AuctionServiceImpl.java   (Core logic & locking)
│   │   ├── StreamServer.java         (TCP Broadcast node)
│   │   ├── PersistenceManager.java   (Disk state management)
│   │   └── AuctionTimer.java         (Daemon thread background sweeper)
│   └── client/
│       ├── AuctionClient.java        (CLI Frontend)
│       └── AuctionGUI.java           (Swing GUI Frontend)
├── compile.bat
├── start_server.bat
├── start_client.bat
├── start_gui.bat
└── README.md
```
