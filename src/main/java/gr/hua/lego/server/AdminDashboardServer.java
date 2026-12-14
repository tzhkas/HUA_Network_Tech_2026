package gr.hua.lego.server;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import gr.hua.lego.pdf.ManualStorage;
import gr.hua.lego.workload.LegoSetMetadata;
import gr.hua.lego.workload.SlotPlan;
import gr.hua.lego.workload.WorkloadRepository;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Private Developer / Admin Supervision Console for Demetris & Nikos.
 *
 * Strictly binds to loopback (127.0.0.1:<adminPort>, default 9090) so it is
 * unreachable from players on Wi-Fi or Tailscale and completely separate from
 * the player frontend (:5173) and public API (:8080).
 */
public class AdminDashboardServer {

    public static final int DEFAULT_ADMIN_PORT = 9090;

    private final int adminPort;
    private final int tcpPort;
    private final int udpPort;
    private final int httpPort;
    private final RoomManager roomManager;
    private final WorkloadRepository workloadRepository;
    private final ManualStorage manualStorage;
    private final ProtocolEventLog eventLog;
    private final Gson gson = new Gson();
    private HttpServer server;
    private ExecutorService executor;

    public AdminDashboardServer(
            int adminPort,
            int tcpPort,
            int udpPort,
            int httpPort,
            RoomManager roomManager,
            WorkloadRepository workloadRepository,
            ManualStorage manualStorage,
            ProtocolEventLog eventLog
    ) {
        this.adminPort = adminPort;
        this.tcpPort = tcpPort;
        this.udpPort = udpPort;
        this.httpPort = httpPort;
        this.roomManager = roomManager;
        this.workloadRepository = workloadRepository;
        this.manualStorage = manualStorage;
        this.eventLog = eventLog;
    }

    public void start() throws IOException {
        // Bind strictly to 127.0.0.1 so remote players on LAN/Tailscale cannot reach it
        InetSocketAddress loopback = new InetSocketAddress(InetAddress.getLoopbackAddress(), adminPort);
        server = HttpServer.create(loopback, 0);

        server.createContext("/", exchange -> {
            if (!"/".equals(exchange.getRequestURI().getPath())) {
                sendText(exchange, 404, "text/plain", "Not Found");
                return;
            }
            sendText(exchange, 200, "text/html; charset=UTF-8", ADMIN_HTML);
        });

        server.createContext("/admin/api/overview", exchange -> {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"error\":\"METHOD_NOT_ALLOWED\"}");
                return;
            }
            sendJson(exchange, 200, buildOverviewJson());
        });

        server.createContext("/admin/api/room-create", exchange -> {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"error\":\"METHOD_NOT_ALLOWED\"}");
                return;
            }
            Map<String, String> q = parseQuery(exchange.getRequestURI().getRawQuery());
            try {
                String setId = q.get("setId");
                int builders = Integer.parseInt(q.get("builders"));
                BuildRoom room = roomManager.createRoom(setId, builders);
                manualStorage.warmupRoomManuals(setId, builders, room.getScenarioPlan());
                eventLog.info("ADMIN", "127.0.0.1",
                        "Created Room " + room.getRoomCode() + " (Set " + setId + ", " + builders + " builders)");
                sendJson(exchange, 200, gson.toJson(Map.of(
                        "roomCode", room.getRoomCode(),
                        "setId", room.getSetId(),
                        "totalBuilders", room.getTotalBuilders()
                )));
            } catch (Exception e) {
                sendJson(exchange, 400, gson.toJson(Map.of("error", String.valueOf(e.getMessage()))));
            }
        });

        server.createContext("/admin/api/room-delete", exchange -> {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"error\":\"METHOD_NOT_ALLOWED\"}");
                return;
            }
            Map<String, String> q = parseQuery(exchange.getRequestURI().getRawQuery());
            String code = q.get("room");
            BuildRoom removed = roomManager.removeRoom(code);
            if (removed == null) {
                sendJson(exchange, 404, "{\"error\":\"ROOM_NOT_FOUND\"}");
                return;
            }
            eventLog.warn("ADMIN", "127.0.0.1", "Closed Room " + removed.getRoomCode());
            sendJson(exchange, 200, "{\"deleted\":true}");
        });

        server.createContext("/admin/api/add-builder", exchange -> {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"error\":\"METHOD_NOT_ALLOWED\"}");
                return;
            }
            Map<String, String> q = parseQuery(exchange.getRequestURI().getRawQuery());
            String code = q.get("room");
            String name = q.get("name") == null ? "" : URLDecoder.decode(q.get("name"), StandardCharsets.UTF_8).trim();
            BuildRoom room = roomManager.getRoom(code);
            if (room == null) {
                sendJson(exchange, 404, "{\"error\":\"ROOM_NOT_FOUND\"}");
                return;
            }
            if (name.isEmpty()) {
                sendJson(exchange, 400, "{\"error\":\"NAME_REQUIRED\"}");
                return;
            }
            BuilderSession session = room.join(name);
            if (session == null) {
                sendJson(exchange, 409, "{\"error\":\"ROOM_FULL\"}");
                return;
            }
            eventLog.info("ADMIN", "127.0.0.1",
                    "Added builder '" + name + "' to Room " + room.getRoomCode() + " Slot " + session.getSlot());
            sendJson(exchange, 200, gson.toJson(Map.of("slot", session.getSlot(), "playerName", name)));
        });

        server.createContext("/admin/api/remove-builder", exchange -> {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"error\":\"METHOD_NOT_ALLOWED\"}");
                return;
            }
            Map<String, String> q = parseQuery(exchange.getRequestURI().getRawQuery());
            String code = q.get("room");
            int slot;
            try {
                slot = Integer.parseInt(q.get("slot"));
            } catch (NumberFormatException e) {
                sendJson(exchange, 400, "{\"error\":\"BAD_PARAMS\"}");
                return;
            }
            BuildRoom room = roomManager.getRoom(code);
            if (room == null) {
                sendJson(exchange, 404, "{\"error\":\"ROOM_NOT_FOUND\"}");
                return;
            }
            if (!room.removeBuilder(slot)) {
                sendJson(exchange, 404, "{\"error\":\"SLOT_NOT_FOUND\"}");
                return;
            }
            eventLog.warn("ADMIN", "127.0.0.1", "Kicked Slot " + slot + " from Room " + room.getRoomCode());
            sendJson(exchange, 200, "{\"removed\":true}");
        });

        server.createContext("/admin/api/step-done", exchange -> {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"error\":\"METHOD_NOT_ALLOWED\"}");
                return;
            }
            Map<String, String> q = parseQuery(exchange.getRequestURI().getRawQuery());
            String code = q.get("room");
            int slot;
            int step;
            try {
                slot = Integer.parseInt(q.get("slot"));
                step = Integer.parseInt(q.get("step"));
            } catch (NumberFormatException e) {
                sendJson(exchange, 400, "{\"error\":\"BAD_PARAMS\"}");
                return;
            }
            BuildRoom room = roomManager.getRoom(code);
            if (room == null) {
                sendJson(exchange, 404, "{\"error\":\"ROOM_NOT_FOUND\"}");
                return;
            }
            String result = room.recordStepDone(slot, step);
            if ("OK".equals(result)) {
                eventLog.info("ADMIN", "127.0.0.1",
                        "Set Room " + room.getRoomCode() + " Slot " + slot + " -> Step " + step);
                sendJson(exchange, 200, "{\"ok\":true}");
            } else {
                eventLog.warn("ADMIN", "127.0.0.1",
                        "Step override blocked: " + result + " (Room " + room.getRoomCode() + " Slot " + slot + ")");
                sendJson(exchange, 400, gson.toJson(Map.of("error", result)));
            }
        });

        server.createContext("/admin/api/clear-logs", exchange -> {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"error\":\"METHOD_NOT_ALLOWED\"}");
                return;
            }
            eventLog.clear();
            eventLog.info("ADMIN", "127.0.0.1", "Log buffer cleared");
            sendJson(exchange, 200, "{\"cleared\":true}");
        });

        executor = Executors.newFixedThreadPool(4);
        server.setExecutor(executor);
        server.start();
        eventLog.info("SYSTEM", "127.0.0.1",
                "Dev Admin Supervision Console started on http://127.0.0.1:" + adminPort + " (loopback-only)");
        System.out.println("[Dev Admin Console] Private supervision UI listening on http://127.0.0.1:" + adminPort + " (localhost only)");
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    private String buildOverviewJson() {
        List<Map<String, Object>> roomList = new ArrayList<>();
        int totalConnected = 0;

        List<BuildRoom> rooms = new ArrayList<>(roomManager.getAllRooms().values());
        rooms.sort(Comparator.comparing(BuildRoom::getRoomCode));

        for (BuildRoom room : rooms) {
            List<Map<String, Object>> slots = new ArrayList<>();
            int connected = 0;
            for (int slotNum = 1; slotNum <= room.getTotalBuilders(); slotNum++) {
                BuilderSession session = room.getSlot(slotNum);
                SlotPlan plan = room.getScenarioPlan().getSlot(slotNum);
                Map<String, Object> slotObj = new LinkedHashMap<>();
                slotObj.put("slot", slotNum);
                slotObj.put("occupied", session != null);
                if (plan != null) {
                    slotObj.put("role", plan.role());
                    slotObj.put("startStep", plan.startStep());
                    slotObj.put("endStep", plan.endStep());
                    slotObj.put("startPage", plan.startPage());
                    slotObj.put("endPage", plan.endPage());
                }
                if (session != null) {
                    connected++;
                    int totalSteps = plan != null ? (plan.endStep() - plan.startStep() + 1) : 1;
                    int doneSteps = plan != null ? (session.getCurrentStep() - (plan.startStep() - 1)) : 0;
                    int percent = totalSteps > 0
                            ? Math.max(0, Math.min(100, Math.round(100f * doneSteps / totalSteps)))
                            : 0;
                    slotObj.put("playerName", session.getPlayerName());
                    slotObj.put("currentStep", session.getCurrentStep());
                    slotObj.put("progressPercent", percent);
                }
                slots.add(slotObj);
            }
            totalConnected += connected;

            Map<String, Object> roomObj = new LinkedHashMap<>();
            roomObj.put("roomCode", room.getRoomCode());
            roomObj.put("setId", room.getSetId());
            roomObj.put("totalBuilders", room.getTotalBuilders());
            roomObj.put("connected", connected);
            roomObj.put("slots", slots);
            roomList.add(roomObj);
        }

        List<Map<String, Object>> setList = new ArrayList<>();
        for (LegoSetMetadata s : workloadRepository.getAvailableSets()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("setId", s.setId());
            m.put("name", s.name());
            m.put("totalBags", s.totalBags());
            m.put("totalSteps", s.totalSteps());
            m.put("totalPages", s.totalPages());
            setList.add(m);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("uptimeSeconds", (System.currentTimeMillis() - eventLog.getStartedAtMillis()) / 1000L);
        payload.put("ports", Map.of("tcp", tcpPort, "udp", udpPort, "http", httpPort, "admin", adminPort));
        payload.put("totalRooms", roomList.size());
        payload.put("totalConnected", totalConnected);
        payload.put("totalEvents", eventLog.getTotalRecorded());
        payload.put("sets", setList);
        payload.put("rooms", roomList);
        payload.put("events", eventLog.getRecent(150));
        return gson.toJson(payload);
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> result = new LinkedHashMap<>();
        if (rawQuery == null) return result;
        for (String pair : rawQuery.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) result.put(pair.substring(0, eq), pair.substring(eq + 1));
        }
        return result;
    }

    private void sendJson(HttpExchange exchange, int code, String json) throws IOException {
        sendText(exchange, code, "application/json; charset=UTF-8", json);
    }

    private void sendText(HttpExchange exchange, int code, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static final String ADMIN_HTML = """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>LEGOSYNC Dev Admin Supervision Console</title>
              <style>
                * { box-sizing: border-box; }
                body {
                  margin: 0;
                  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                  background: #0d1117;
                  color: #e6edf3;
                }
                header {
                  display: flex;
                  justify-content: space-between;
                  align-items: center;
                  padding: 16px 28px;
                  background: #161b22;
                  border-bottom: 1px solid #30363d;
                  flex-wrap: wrap;
                  gap: 12px;
                }
                .title { display: flex; align-items: center; gap: 12px; }
                .logo {
                  width: 34px; height: 34px; border-radius: 8px;
                  background: #d62828; color: #fff; font-weight: 800;
                  display: grid; place-items: center; font-size: 18px;
                }
                .title h1 { margin: 0; font-size: 16px; }
                .title small { color: #8b949e; font-size: 11px; }
                .pill {
                  padding: 6px 11px; border-radius: 999px; font-size: 11px; font-weight: 700;
                  background: #1f2937; color: #93c5fd; border: 1px solid #374151;
                }
                .pill.private { background: #2c1414; color: #fca5a5; border-color: #7f1d1d; }
                main { max-width: 1400px; margin: 0 auto; padding: 24px 28px 48px; }
                .stats {
                  display: grid; grid-template-columns: repeat(5, minmax(0, 1fr));
                  gap: 14px; margin-bottom: 22px;
                }
                .stat {
                  background: #161b22; border: 1px solid #30363d; border-radius: 10px; padding: 16px;
                }
                .stat span { display: block; color: #8b949e; font-size: 11px; }
                .stat strong { display: block; font-size: 24px; margin-top: 8px; }
                .grid { display: grid; grid-template-columns: 1.25fr 1fr; gap: 20px; align-items: start; }
                .panel {
                  background: #161b22; border: 1px solid #30363d; border-radius: 10px; padding: 18px;
                }
                .panel-head {
                  display: flex; justify-content: space-between; align-items: center;
                  gap: 10px; margin-bottom: 14px; flex-wrap: wrap;
                }
                .panel-head h2 { margin: 0; font-size: 15px; }
                .row { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }
                input, select, button {
                  font: inherit; font-size: 12px; border-radius: 6px;
                }
                input, select {
                  background: #0d1117; color: #e6edf3; border: 1px solid #30363d; padding: 7px 10px;
                }
                button {
                  cursor: pointer; border: 1px solid #30363d; background: #21262d; color: #e6edf3;
                  padding: 7px 12px; font-weight: 600;
                }
                button:hover { background: #30363d; }
                button.primary { background: #d62828; border-color: #d62828; color: #fff; }
                button.primary:hover { background: #b91f1f; }
                button.danger { background: #2c1414; border-color: #7f1d1d; color: #fca5a5; }
                button.danger:hover { background: #451a1a; }
                button.active { background: #1f6feb; border-color: #1f6feb; color: #fff; }
                .room-card {
                  background: #0d1117; border: 1px solid #30363d; border-radius: 8px;
                  padding: 14px; margin-top: 12px;
                }
                .room-top {
                  display: flex; justify-content: space-between; align-items: center;
                  margin-bottom: 10px; gap: 8px; flex-wrap: wrap;
                }
                .room-code { font-size: 18px; font-weight: 800; letter-spacing: 3px; color: #f87171; }
                .slot-row {
                  display: grid; grid-template-columns: 1.5fr 1fr auto; gap: 10px;
                  align-items: center; padding: 8px 10px; margin-top: 6px;
                  background: #161b22; border: 1px solid #262c36; border-radius: 6px;
                }
                .slot-row.empty { opacity: 0.6; border-style: dashed; }
                .slot-meta strong { font-size: 12px; display: block; }
                .slot-meta small { font-size: 11px; color: #8b949e; display: block; margin-top: 2px; }
                .bar { height: 7px; background: #21262d; border-radius: 99px; overflow: hidden; margin-top: 4px; }
                .bar > div { height: 100%; background: #22c55e; transition: width .2s ease; }
                .logs {
                  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
                  font-size: 11.5px; max-height: 620px; overflow-y: auto;
                  background: #0d1117; border: 1px solid #30363d; border-radius: 8px; padding: 8px;
                }
                .log-line {
                  display: grid; grid-template-columns: 82px 54px 128px 1fr; gap: 8px;
                  padding: 5px 6px; border-bottom: 1px solid #1c2128; align-items: baseline;
                }
                .log-time { color: #8b949e; }
                .tag {
                  font-size: 10px; font-weight: 700; padding: 1px 6px; border-radius: 4px; text-align: center;
                }
                .tag-TCP { background: #1e3a8a; color: #bfdbfe; }
                .tag-UDP { background: #4c1d95; color: #ddd6fe; }
                .tag-HTTP { background: #064e3b; color: #a7f3d0; }
                .tag-ADMIN { background: #78350f; color: #fde68a; }
                .tag-SYSTEM { background: #374151; color: #d1d5db; }
                .lvl-WARN { color: #fbbf24; }
                .lvl-ERROR { color: #f87171; }
                .log-src { color: #93c5fd; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
                .notice { color: #fbbf24; font-size: 12px; margin-top: 8px; }
                .muted { color: #8b949e; font-size: 12px; }
                @media (max-width: 1020px) {
                  .grid { grid-template-columns: 1fr; }
                  .stats { grid-template-columns: repeat(2, 1fr); }
                }
              </style>
            </head>
            <body>
              <header>
                <div class="title">
                  <div class="logo">L</div>
                  <div>
                    <h1>LEGOSYNC · Dev Admin Supervision</h1>
                    <small>Private operator console for Demetris &amp; Nikos</small>
                  </div>
                </div>
                <div class="row">
                  <span class="pill private">LOCALHOST ONLY · 127.0.0.1</span>
                  <span class="pill" id="ports-pill">TCP 9000 · UDP 9001 · HTTP 8080</span>
                </div>
              </header>

              <main>
                <section class="stats">
                  <div class="stat"><span>Active Rooms</span><strong id="st-rooms">0</strong></div>
                  <div class="stat"><span>Connected Builders</span><strong id="st-builders">0</strong></div>
                  <div class="stat"><span>Available Sets</span><strong id="st-sets">0</strong></div>
                  <div class="stat"><span>Protocol Events</span><strong id="st-events">0</strong></div>
                  <div class="stat"><span>Server Uptime</span><strong id="st-uptime">0s</strong></div>
                </section>

                <div class="grid">
                  <section class="panel">
                    <div class="panel-head">
                      <h2>All Active Rooms &amp; Builders</h2>
                      <div class="row">
                        <select id="create-set"><option value="10334">10334</option></select>
                        <select id="create-builders">
                          <option value="1">1 builder</option>
                          <option value="2" selected>2 builders</option>
                          <option value="3">3 builders</option>
                          <option value="4">4 builders</option>
                          <option value="5">5 builders</option>
                        </select>
                        <button class="primary" onclick="createRoom()">+ Create Room</button>
                      </div>
                    </div>
                    <div id="admin-notice" class="notice"></div>
                    <div id="rooms-container"><p class="muted">No active rooms yet.</p></div>
                  </section>

                  <section class="panel">
                    <div class="panel-head">
                      <h2>Live Protocol Wire Log</h2>
                      <div class="row">
                        <button id="btn-pause" onclick="togglePause()">Pause</button>
                        <button class="danger" onclick="clearLogs()">Clear</button>
                      </div>
                    </div>
                    <div class="row" style="margin-bottom: 10px;" id="filter-bar">
                      <button class="active" onclick="setFilter('ALL', this)">ALL</button>
                      <button onclick="setFilter('TCP', this)">TCP</button>
                      <button onclick="setFilter('UDP', this)">UDP</button>
                      <button onclick="setFilter('HTTP', this)">HTTP</button>
                      <button onclick="setFilter('ADMIN', this)">ADMIN</button>
                      <button onclick="setFilter('WARN', this)">WARN/ERR</button>
                    </div>
                    <div class="logs" id="logs-container"></div>
                  </section>
                </div>
              </main>

              <script>
                let paused = false;
                let logFilter = 'ALL';
                let setsLoaded = false;

                function esc(s) {
                  return String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
                }

                function setNotice(msg) {
                  document.getElementById('admin-notice').textContent = msg || '';
                }

                function setFilter(f, btn) {
                  logFilter = f;
                  document.querySelectorAll('#filter-bar button').forEach(b => b.classList.remove('active'));
                  btn.classList.add('active');
                  refresh();
                }

                function togglePause() {
                  paused = !paused;
                  document.getElementById('btn-pause').textContent = paused ? 'Resume' : 'Pause';
                }

                async function apiPost(url) {
                  setNotice('');
                  const res = await fetch(url, { method: 'POST' });
                  const data = await res.json();
                  if (!res.ok) setNotice('Error: ' + (data.error || res.status));
                  await refresh();
                }

                async function createRoom() {
                  const setId = document.getElementById('create-set').value;
                  const builders = document.getElementById('create-builders').value;
                  await apiPost(`/admin/api/room-create?setId=${encodeURIComponent(setId)}&builders=${builders}`);
                }

                async function deleteRoom(code) {
                  await apiPost(`/admin/api/room-delete?room=${encodeURIComponent(code)}`);
                }

                async function addBuilder(code) {
                  const input = document.getElementById(`add-${code}`);
                  const name = input ? input.value.trim() : '';
                  if (!name) return;
                  input.value = '';
                  await apiPost(`/admin/api/add-builder?room=${encodeURIComponent(code)}&name=${encodeURIComponent(name)}`);
                }

                async function kickBuilder(code, slot) {
                  await apiPost(`/admin/api/remove-builder?room=${encodeURIComponent(code)}&slot=${slot}`);
                }

                async function forceStep(code, slot) {
                  const input = document.getElementById(`step-${code}-${slot}`);
                  const step = input ? input.value : '';
                  if (!step) return;
                  await apiPost(`/admin/api/step-done?room=${encodeURIComponent(code)}&slot=${slot}&step=${encodeURIComponent(step)}`);
                }

                async function clearLogs() {
                  await apiPost('/admin/api/clear-logs');
                }

                function fmtUptime(s) {
                  const h = Math.floor(s / 3600);
                  const m = Math.floor((s % 3600) / 60);
                  const sec = s % 60;
                  return h > 0 ? `${h}h ${m}m ${sec}s` : m > 0 ? `${m}m ${sec}s` : `${sec}s`;
                }

                async function refresh() {
                  try {
                    const res = await fetch('/admin/api/overview');
                    if (!res.ok) return;
                    const data = await res.json();

                    document.getElementById('st-rooms').textContent = data.totalRooms;
                    document.getElementById('st-builders').textContent = data.totalConnected;
                    document.getElementById('st-sets').textContent = data.sets.length;
                    document.getElementById('st-events').textContent = data.totalEvents;
                    document.getElementById('st-uptime').textContent = fmtUptime(data.uptimeSeconds);
                    document.getElementById('ports-pill').textContent =
                      `TCP ${data.ports.tcp} · UDP ${data.ports.udp} · HTTP ${data.ports.http} · ADMIN ${data.ports.admin}`;

                    if (!setsLoaded && data.sets.length > 0) {
                      setsLoaded = true;
                      const sel = document.getElementById('create-set');
                      sel.innerHTML = data.sets.map(s => `<option value="${esc(s.setId)}">${esc(s.setId)} · ${esc(s.name)}</option>`).join('');
                    }

                    // Render Rooms (skip DOM rewrite if user is typing in an input inside rooms-container)
                    const activeEl = document.activeElement;
                    const typingInRooms = activeEl && activeEl.tagName === 'INPUT' && document.getElementById('rooms-container').contains(activeEl);
                    if (!typingInRooms) {
                      const roomsEl = document.getElementById('rooms-container');
                      if (data.rooms.length === 0) {
                        roomsEl.innerHTML = '<p class="muted">No active rooms yet. Create one above or from a client.</p>';
                      } else {
                        roomsEl.innerHTML = data.rooms.map(r => `
                          <div class="room-card">
                            <div class="room-top">
                              <div class="row">
                                <span class="room-code">${esc(r.roomCode)}</span>
                                <span class="pill">Set ${esc(r.setId)} · ${r.connected}/${r.totalBuilders} builders</span>
                              </div>
                              <button class="danger" onclick="deleteRoom('${esc(r.roomCode)}')">Close Room</button>
                            </div>
                            ${r.slots.map(sl => sl.occupied ? `
                              <div class="slot-row">
                                <div class="slot-meta">
                                  <strong>Slot ${sl.slot}: ${esc(sl.playerName)}</strong>
                                  <small>${esc(sl.role)} · Step ${Math.max(0, sl.currentStep)} / ${sl.endStep} (${sl.progressPercent}%)</small>
                                </div>
                                <div>
                                  <div class="bar"><div style="width:${sl.progressPercent}%"></div></div>
                                </div>
                                <div class="row">
                                  <input id="step-${esc(r.roomCode)}-${sl.slot}" type="number" min="${sl.startStep}" max="${sl.endStep}" value="${sl.endStep}" style="width:68px" title="Step number" />
                                  <button onclick="forceStep('${esc(r.roomCode)}', ${sl.slot})">Set Step</button>
                                  <button class="danger" onclick="kickBuilder('${esc(r.roomCode)}', ${sl.slot})">Kick</button>
                                </div>
                              </div>
                            ` : `
                              <div class="slot-row empty">
                                <div class="slot-meta">
                                  <strong>Slot ${sl.slot}: Open</strong>
                                  <small>${esc(sl.role || '')} (Steps ${sl.startStep}-${sl.endStep})</small>
                                </div>
                                <div class="bar"><div style="width:0%"></div></div>
                                <span class="muted">Waiting</span>
                              </div>
                            `).join('')}
                            ${r.connected < r.totalBuilders ? `
                              <div class="row" style="margin-top:10px;">
                                <input id="add-${esc(r.roomCode)}" placeholder="Add builder name..." style="flex:1" />
                                <button onclick="addBuilder('${esc(r.roomCode)}')">+ Add Builder</button>
                              </div>
                            ` : ''}
                          </div>
                        `).join('');
                      }
                    }

                    // Render Logs
                    const logsEl = document.getElementById('logs-container');
                    const filtered = data.events.filter(ev => {
                      if (logFilter === 'ALL') return true;
                      if (logFilter === 'WARN') return ev.level === 'WARN' || ev.level === 'ERROR';
                      return ev.transport === logFilter;
                    });
                    if (filtered.length === 0) {
                      logsEl.innerHTML = '<p class="muted" style="padding:10px;">No events matching filter.</p>';
                    } else {
                      logsEl.innerHTML = filtered.map(ev => `
                        <div class="log-line">
                          <span class="log-time">${esc(ev.time)}</span>
                          <span class="tag tag-${esc(ev.transport)}">${esc(ev.transport)}</span>
                          <span class="log-src" title="${esc(ev.source)}">${esc(ev.source)}</span>
                          <span class="lvl-${esc(ev.level)}">${esc(ev.message)}</span>
                        </div>
                      `).join('');
                    }
                  } catch (e) {
                    setNotice('Lost connection to server...');
                  }
                }

                refresh();
                setInterval(() => { if (!paused) refresh(); }, 1500);
              </script>
            </body>
            </html>
            """;
}
