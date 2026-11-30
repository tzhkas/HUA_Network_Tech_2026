# LEGOSYNC/1.0 Application Protocol Specification
**Course:** Internet Technologies (DIT 315) - Harokopio University of Athens  
**Protocol Version:** `LEGOSYNC/1.0`  
**Underlying Transports:** Raw TCP (Port 9000), Raw UDP (Port 9001)  

---

## 1. Network Transport Model

### 1.1. UDP Discovery (Port 9001)
Used for zero-configuration LAN discovery so client devices do not need manual IP entry.
- **Client Request (Broadcast to 255.255.255.255:9001):**
  ```
  DISCOVER_LEGOSYNC
  ```
- **Server Response (Unicast UDP to Client Port):**
  ```
  OFFER_LEGOSYNC TCP_PORT=9000 ACTIVE_ROOMS=<summary>
  ```

### 1.2. TCP Session & Data Transfer (Port 9000)
Used for reliable room coordination, state synchronization, and binary PDF manual delivery.
- **Framing Rule:** Control messages are UTF-8 ASCII lines terminated by `\n` (CRLF or LF accepted).
- **Binary Boundary Rule:** When an instruction slice is transferred, the response header line specifies `BYTES=<length>\n`, followed immediately by `<length>` raw binary PDF bytes. Stream readers MUST use unbuffered byte-by-byte line reading to prevent buffering beyond `\n`.

---

## 2. Client Commands

| Command | Syntax | Description |
| :--- | :--- | :--- |
| `LIST_SETS` | `LIST_SETS` | Requests available Lego sets registry. |
| `CREATE_ROOM` | `CREATE_ROOM <set_id> <num_builders>` | Creates a build room for $1 \le N \le 5$ players using pre-computed AI workload division. |
| `JOIN` | `JOIN <room_code> <player_name>` | Joins an active room, claims next available builder slot, and initiates sub-PDF download. |
| `STEP_DONE` | `STEP_DONE <room_code> <slot> <step_num>` | Reports progress and verifies/unlocks step dependencies. |
| `ROOM_STATUS`| `ROOM_STATUS <room_code>` | Queries current room membership and per-builder progress. |
| `QUIT` | `QUIT` | Gracefully closes the TCP session. |

---

## 3. Server Responses & Status Codes

| Status Code | Header Syntax | Description |
| :--- | :--- | :--- |
| `200 SETS` | `200 SETS COUNT=<n>\n<setId>\|<name>\|...` | Returns list of available sets. |
| `201 CREATED`| `201 CREATED ROOM=<code\> SET=<id\> BUILDERS=<n\>` | Confirms room creation. |
| `200 ASSIGNED` | `200 ASSIGNED SLOT=<n\> ROLE="<role>" STEPS=<s>-<e> PAGES=<s>-<e> BYTES=<len>\n<binary_bytes>` | Slot assignment and raw binary PDF streaming. |
| `200 ACK_STEP` | `200 ACK_STEP SLOT=<n\> STEP=<num\>` | Confirms step completion. |
| `200 STATUS` | `200 STATUS ROOM=<code> SET=<id> BUILDERS=<n> JOINED=<count> PROGRESS=<summary>` | Room state report. |
| `200 BYE` | `200 BYE` | Acknowledges clean disconnect. |
| `400 BAD_REQUEST` | `400 BAD_REQUEST <reason>` | Malformed command syntax. |
| `400 BLOCKED` | `400 BLOCKED: Waiting for Slot <n> to complete Step <s>. (<details>)` | Step dependency not yet satisfied. |
| `400 INVALID_PLAYER_COUNT` | `400 INVALID_PLAYER_COUNT Must be between 1 and 5` | Player count out of bounds. |
| `404 SET_NOT_FOUND` | `404 SET_NOT_FOUND Set <id> does not exist` | Invalid Lego set ID. |
| `404 ROOM_NOT_FOUND`| `404 ROOM_NOT_FOUND Room <code> does not exist` | Invalid room code. |
| `409 ROOM_FULL` | `409 ROOM_FULL Room <code> is already at maximum capacity` | All slots occupied. |

---

## 4. Workload Division & Dependency Graph

Workload scenarios for builder counts $1 \le N \le 5$ are stored in `data/<set_id>_plans.json`.
- Each scenario balances step counts and bag allocations across the $N$ slots.
- Explicit `depends_on` checkpoints ensure that merge points (e.g. assembling the internal chassis before attaching the outer frame) block sequential steps until the prerequisite builder reports `STEP_DONE`.

---

## 5. Pre-Launch AI Processing Architecture

A key architectural design principle of LEGOSYNC is that **AI analysis of the manual is performed before the application is launched**, rather than dynamically at game start:
1. **Ahead-of-Time AI Division:** 
   An LLM is used before deployment to analyze the physical structure of the Lego set (bags, sub-assemblies, part counts, and mechanical merge points). It generates comprehensive division schemes for all 5 possible team sizes (1, 2, 3, 4, and 5 players) with explicit cross-builder dependency graphs, saved as `data/<set_id>_plans.json`.
2. **Zero Runtime AI Latency:** 
   The AI does not run dynamically at game start. Calling an AI API or running a heavy model during the live classroom demo would introduce network unpredictability, high latency, token costs, and non-deterministic behavior.
3. **Instantaneous Game Launch:** 
   When the master laptop creates a room and chooses the number of players ($N \in [1, 5]$), the server directly pulls the pre-existing AI-processed scenario from disk/memory and immediately delivers the custom instruction manuals to the connected devices.
