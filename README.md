# LEGOSYNC - Collaborative Group Lego Building Application
**Course:** Internet Technologies (DIT 315) - Harokopio University of Athens (HUA)  
**Direction:** A (Custom Protocol directly over raw TCP/UDP sockets)  
**Team:** 2 Students (Nikos, Demetris)

---

## Architecture Overview
- **Protocol:** `LEGOSYNC/1.0`
- **Transport:**
  - **UDP Port 9001:** Zero-configuration LAN discovery (`DISCOVER_LEGOSYNC` $\rightarrow$ `OFFER_LEGOSYNC`).
  - **TCP Port 9000:** Session management, real-time step dependency unlocking, and binary PDF manual streaming.
- **Offline AI Manual Pre-Processing:** Instruction manuals for all builder scenarios (1 to 5 players) are pre-sliced and pre-cached into `data/preprocessed/` **before the game launches**, ensuring instantaneous transfers and 0% CPU latency during live multi-user demos.
- **Bonus Feature:** Custom Wireshark Lua Dissector (`wireshark/legosync.lua`).

---

## Quick Start Guide

### 1. Offline Pre-Processing (Executed once before game launch)
Pre-slices all PDF instruction manuals for 1, 2, 3, 4, and 5 players:
```bash
# Compile project
mvn compile

# Run pre-processor
mvn exec:java -Dexec.mainClass="gr.hua.lego.pdf.ManualPreProcessor"
```
*(All sub-manuals are saved into `data/preprocessed/<set_id>/`)*

### 2. Launch Server (Master Laptop / MacBook)
```bash
mvn exec:java -Dexec.mainClass="gr.hua.lego.server.LegoSyncServer"
```
Listens on TCP port 9000 and UDP port 9001.

### 3. Launch Client (Builders / Master CLI)
```bash
mvn exec:java -Dexec.mainClass="gr.hua.lego.client.LegoSyncClient"
```
1. Discovers the server automatically via UDP broadcast.
2. Master creates room and selects number of builders ($1 \le N \le 5$).
3. Builders join with Room Code, instantly receive their pre-sliced sub-PDF, and report `STEP_DONE` progress.

### 4. Running Integration Tests
```bash
mvn test-compile
java -cp "target/classes:target/test-classes:..." gr.hua.lego.TestRunner
```

### 5. Wireshark Dissector
Copy `wireshark/legosync.lua` to your Wireshark plugins directory to decode packets with label `LEGOSYNC`.
See [wireshark/README.md](file:///wireshark/README.md) for details.
