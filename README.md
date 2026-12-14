# LEGOSYNC - Collaborative Group Lego Building Application
**Course:** Internet Technologies (DIT 315) - Harokopio University of Athens (HUA)  
**Direction:** A (Custom Protocol directly over raw TCP/UDP sockets)  
**Team:** 2 Students (Nikos, Demetris)

---

## Architecture Overview
- **Protocol:** `LEGOSYNC/1.0` (see [docs/protocol/specification.md](docs/protocol/specification.md))
- **Transport:**
  - **UDP Port 9001:** Zero-configuration LAN discovery (`DISCOVER_LEGOSYNC` -> `OFFER_LEGOSYNC`).
  - **TCP Port 9000:** Session management, real-time step dependency unlocking, and binary PDF manual streaming.
- **HTTP Port 8080:** JSON API for the React dashboard (`/api/status`, `/api/sets`, `/api/rooms`, `/api/room-create`, `/api/room-join`, `/api/manual`).
- **Pre-computed workload plans:** the division of a manual between 1 to 5 builders (steps, pages, dependencies) is computed **offline, before launch**, and stored in `data/<set_id>_plans.json`. The server does not use AI at runtime.
- **Pre-sliced manuals:** the sub-PDFs for every scenario live in `data/preprocessed/<set_id>/` (`<N>p_slot<K>.pdf`).
- **Rooms:** the Master creates a room and gets a **4-digit code** (e.g. `4821`). Builders join with that code and receive their sub-PDF.
- **Bonus Feature:** Custom Wireshark Lua Dissector (`wireshark/legosync.lua`).

---

## Requirements
Java 21, Maven, Node.js (for the React dashboard).

## Quick Start

### 1. Pre-process manuals (once, only if `data/preprocessed/` is missing)
```bash
mvn compile
mvn exec:java -Dexec.mainClass=gr.hua.lego.Main -Dexec.args="preprocess"
```

### 2. Start the server (TCP 9000, UDP 9001, HTTP 8080)
```bash
mvn -q compile exec:java -Dexec.mainClass=gr.hua.lego.Main -Dexec.args="server"
```
In IntelliJ: run `gr.hua.lego.Main` with Program arguments `server`.

### 3. Start the React dashboard
```bash
cd frontend
npm install
npm run dev -- --host
```
Open the printed address (e.g. `http://localhost:5173`). To join from another device on the same network, open `http://<server-ip>:5173` there. The page talks to the server on the same host, port 8080.

- **Server page:** *Create Room* shows the 4-digit room code; *Active Rooms* shows every builder and their progress.
- **Client page:** enter the room code and a name; the builder gets the next free slot and their sub-PDF.

### 4. Command-line client (optional)
```bash
mvn -q compile exec:java -Dexec.mainClass=gr.hua.lego.Main -Dexec.args="client"
```
Menu: list sets, create room, join, report `STEP_DONE`, room status, quit.

### 5. Tests
```bash
mvn test
```

### 6. Wireshark Dissector
Copy `wireshark/legosync.lua` to your Wireshark plugins directory and filter with `legosync`.
See [wireshark/README.md](wireshark/README.md) for details.
