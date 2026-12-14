package gr.hua.lego.server;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import gr.hua.lego.pdf.ManualStorage;
import gr.hua.lego.workload.LegoSetMetadata;
import gr.hua.lego.workload.ScenarioPlan;
import gr.hua.lego.workload.SlotPlan;
import gr.hua.lego.workload.WorkloadPlan;
import gr.hua.lego.workload.WorkloadRepository;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class DashboardServer {

    private final int httpPort;
    private final RoomManager roomManager;
    private final WorkloadRepository workloadRepository;
    private final ManualStorage manualStorage;
    private final ProtocolEventLog eventLog;
    private HttpServer server;
    private ExecutorService executor;

    public DashboardServer(int httpPort, RoomManager roomManager, WorkloadRepository workloadRepository) {
        this(httpPort, roomManager, workloadRepository, new ManualStorage(workloadRepository.getDataDir()), null);
    }

    public DashboardServer(int httpPort, RoomManager roomManager, WorkloadRepository workloadRepository, ManualStorage manualStorage) {
        this(httpPort, roomManager, workloadRepository, manualStorage, null);
    }

    public DashboardServer(int httpPort, RoomManager roomManager, WorkloadRepository workloadRepository, ManualStorage manualStorage, ProtocolEventLog eventLog) {
        this.httpPort = httpPort;
        this.roomManager = roomManager;
        this.workloadRepository = workloadRepository;
        this.manualStorage = manualStorage;
        this.eventLog = eventLog;
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(httpPort), 0);

        server.createContext("/api/status", exchange -> {
            addCorsHeaders(exchange);
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            Map<String, Object> status = new LinkedHashMap<>();
            status.put("status", "ONLINE");
            status.put("tcpPort", 9000);
            status.put("udpPort", 9001);
            status.put("roomsSummary", roomManager.getActiveRoomsSummary());
            sendJsonResponse(exchange, 200, new Gson().toJson(status));
        });

        server.createContext("/api/sets", exchange -> {
            addCorsHeaders(exchange);
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            List<LegoSetMetadata> sets = workloadRepository.getAvailableSets();
            List<Map<String, Object>> out = new ArrayList<>();
            for (LegoSetMetadata s : sets) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("setId", s.setId());
                item.put("name", s.name());
                item.put("totalBags", s.totalBags());
                item.put("totalSteps", s.totalSteps());
                item.put("totalPages", s.totalPages());
                out.add(item);
            }
            sendJsonResponse(exchange, 200, new Gson().toJson(out));
        });

        server.createContext("/api/rooms", exchange -> {
            addCorsHeaders(exchange);
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            sendJsonResponse(exchange, 200, buildRoomsJson(roomManager));
        });

        server.createContext("/api/manual", exchange -> {
            addCorsHeaders(exchange);
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            Map<String, String> q = parseQuery(exchange.getRequestURI().getRawQuery());
            String setId = q.get("setId");
            int builders;
            int slot;
            try {
                builders = Integer.parseInt(q.get("builders"));
                slot = Integer.parseInt(q.get("slot"));
            } catch (NumberFormatException e) {
                sendJsonResponse(exchange, 400, "{\"error\":\"BAD_PARAMS\"}");
                return;
            }
            if (setId == null || !setId.matches("\\d+")
                    || builders < 1 || builders > 5 || slot < 1 || slot > builders) {
                sendJsonResponse(exchange, 400, "{\"error\":\"BAD_PARAMS\"}");
                return;
            }

            byte[] bytes = null;
            WorkloadPlan plan = workloadRepository.getPlan(setId);
            if (plan != null) {
                ScenarioPlan scenario = plan.getScenario(builders);
                SlotPlan slotPlan = scenario != null ? scenario.getSlot(slot) : null;
                if (slotPlan != null) {
                    bytes = manualStorage.getManual(
                            setId, builders, slot, slotPlan.startPage(), slotPlan.endPage(), slotPlan.role()
                    );
                }
            }
            if (bytes == null) {
                Path pdf = Path.of("data", "preprocessed", setId, builders + "p_slot" + slot + ".pdf");
                if (Files.exists(pdf)) {
                    bytes = Files.readAllBytes(pdf);
                }
            }
            if (bytes == null) {
                sendJsonResponse(exchange, 404, "{\"error\":\"MANUAL_NOT_FOUND\"}");
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "application/pdf");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        server.createContext("/api/room-create", exchange -> {
            addCorsHeaders(exchange);
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJsonResponse(exchange, 405, "{\"error\":\"METHOD_NOT_ALLOWED\"}");
                return;
            }
            Map<String, String> q = parseQuery(exchange.getRequestURI().getRawQuery());
            try {
                String setId = q.get("setId");
                int builders = Integer.parseInt(q.get("builders"));
                BuildRoom room = roomManager.createRoom(setId, builders);
                manualStorage.warmupRoomManuals(setId, builders, room.getScenarioPlan());
                if (eventLog != null) {
                    eventLog.info("HTTP", exchange.getRemoteAddress().getAddress().getHostAddress(),
                            "POST /api/room-create -> ROOM=" + room.getRoomCode() + " SET=" + setId + " BUILDERS=" + builders);
                }

                Map<String, Object> json = new LinkedHashMap<>();
                json.put("roomCode", room.getRoomCode());
                json.put("setId", room.getSetId());
                json.put("totalBuilders", room.getTotalBuilders());
                sendJsonResponse(exchange, 200, new Gson().toJson(json));
            } catch (IllegalArgumentException e) {
                Map<String, Object> json = new LinkedHashMap<>();
                json.put("error", e.getMessage() == null ? "BAD_PARAMS" : e.getMessage());
                sendJsonResponse(exchange, 400, new Gson().toJson(json));
            }
        });

        server.createContext("/api/room-join", exchange -> {
            addCorsHeaders(exchange);
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJsonResponse(exchange, 405, "{\"error\":\"METHOD_NOT_ALLOWED\"}");
                return;
            }
            Map<String, String> q = parseQuery(exchange.getRequestURI().getRawQuery());
            String code = q.get("room");
            String name = q.get("name") == null ? "" : URLDecoder.decode(q.get("name"), StandardCharsets.UTF_8).trim();
            if (code == null || !code.matches("\\d{4}") || name.isEmpty() || name.length() > 30) {
                sendJsonResponse(exchange, 400, "{\"error\":\"BAD_PARAMS\"}");
                return;
            }
            BuildRoom room = roomManager.getRoom(code);
            if (room == null) {
                sendJsonResponse(exchange, 404, "{\"error\":\"ROOM_NOT_FOUND\"}");
                return;
            }
            BuilderSession session = room.join(name);
            if (session == null) {
                sendJsonResponse(exchange, 409, "{\"error\":\"ROOM_FULL\"}");
                return;
            }
            SlotPlan plan = session.getSlotPlan();
            if (eventLog != null) {
                eventLog.info("HTTP", exchange.getRemoteAddress().getAddress().getHostAddress(),
                        "POST /api/room-join -> '" + session.getPlayerName() + "' Slot " + plan.slot() + " Room " + room.getRoomCode());
            }
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("roomCode", room.getRoomCode());
            json.put("setId", room.getSetId());
            json.put("totalBuilders", room.getTotalBuilders());
            json.put("slot", plan.slot());
            json.put("playerName", session.getPlayerName());
            json.put("role", plan.role());
            json.put("startStep", plan.startStep());
            json.put("endStep", plan.endStep());
            json.put("startPage", plan.startPage());
            json.put("endPage", plan.endPage());
            sendJsonResponse(exchange, 200, new Gson().toJson(json));
        });

        server.createContext("/api/room-remove-builder", exchange -> {
            addCorsHeaders(exchange);
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJsonResponse(exchange, 405, "{\"error\":\"METHOD_NOT_ALLOWED\"}");
                return;
            }
            Map<String, String> q = parseQuery(exchange.getRequestURI().getRawQuery());
            String code = q.get("room");
            int slot;
            try {
                slot = Integer.parseInt(q.get("slot"));
            } catch (NumberFormatException e) {
                sendJsonResponse(exchange, 400, "{\"error\":\"BAD_PARAMS\"}");
                return;
            }
            if (code == null || !code.matches("\\d{4}")) {
                sendJsonResponse(exchange, 400, "{\"error\":\"BAD_PARAMS\"}");
                return;
            }
            BuildRoom room = roomManager.getRoom(code);
            if (room == null) {
                sendJsonResponse(exchange, 404, "{\"error\":\"ROOM_NOT_FOUND\"}");
                return;
            }
            boolean removed = room.removeBuilder(slot);
            if (!removed) {
                sendJsonResponse(exchange, 404, "{\"error\":\"SLOT_NOT_FOUND\"}");
                return;
            }
            if (eventLog != null) {
                eventLog.warn("HTTP", exchange.getRemoteAddress().getAddress().getHostAddress(),
                        "POST /api/room-remove-builder -> Removed Slot " + slot + " from Room " + code);
            }
            sendJsonResponse(exchange, 200, "{\"removed\":true}");
        });

        server.createContext("/api/step-done", exchange -> {
            addCorsHeaders(exchange);
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJsonResponse(exchange, 405, "{\"error\":\"METHOD_NOT_ALLOWED\"}");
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
                sendJsonResponse(exchange, 400, "{\"error\":\"BAD_PARAMS\"}");
                return;
            }
            BuildRoom room = roomManager.getRoom(code);
            if (room == null) {
                sendJsonResponse(exchange, 404, "{\"error\":\"ROOM_NOT_FOUND\"}");
                return;
            }
            String result = room.recordStepDone(slot, step);
            Map<String, Object> json = new LinkedHashMap<>();
            if ("OK".equals(result)) {
                if (eventLog != null) {
                    eventLog.info("HTTP", exchange.getRemoteAddress().getAddress().getHostAddress(),
                            "POST /api/step-done -> Room " + code + " Slot " + slot + " Step " + step);
                }
                json.put("ok", true);
                json.put("slot", slot);
                json.put("step", step);
                sendJsonResponse(exchange, 200, new Gson().toJson(json));
            } else {
                if (eventLog != null) {
                    eventLog.warn("HTTP", exchange.getRemoteAddress().getAddress().getHostAddress(),
                            "POST /api/step-done -> " + result + " (Room " + code + " Slot " + slot + " Step " + step + ")");
                }
                json.put("error", result);
                sendJsonResponse(exchange, 400, new Gson().toJson(json));
            }
        });

        executor = Executors.newFixedThreadPool(8);
        server.setExecutor(executor);
        server.start();
        System.out.println("[Web Dashboard] HTTP Monitor API listening on http://localhost:" + httpPort);
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    /**
     * Builds the JSON for GET /api/rooms: every active room with its builders and progress.
     */
    static String buildRoomsJson(RoomManager roomManager) {
        List<Map<String, Object>> roomList = new ArrayList<>();
        int totalConnected = 0;

        List<BuildRoom> rooms = new ArrayList<>(roomManager.getAllRooms().values());
        rooms.sort(Comparator.comparing(BuildRoom::getRoomCode));

        for (BuildRoom room : rooms) {
            List<Map<String, Object>> builders = new ArrayList<>();
            for (int slot = 1; slot <= room.getTotalBuilders(); slot++) {
                BuilderSession session = room.getSlot(slot);
                if (session == null) continue;

                SlotPlan plan = session.getSlotPlan();
                int totalSteps = plan.endStep() - plan.startStep() + 1;
                int doneSteps = session.getCurrentStep() - (plan.startStep() - 1);
                int percent = totalSteps > 0
                        ? Math.max(0, Math.min(100, Math.round(100f * doneSteps / totalSteps)))
                        : 0;

                Map<String, Object> builder = new LinkedHashMap<>();
                builder.put("slot", slot);
                builder.put("playerName", session.getPlayerName());
                builder.put("role", plan.role());
                builder.put("startStep", plan.startStep());
                builder.put("endStep", plan.endStep());
                builder.put("currentStep", session.getCurrentStep());
                builder.put("progressPercent", percent);
                builders.add(builder);
            }

            totalConnected += builders.size();

            Map<String, Object> roomJson = new LinkedHashMap<>();
            roomJson.put("roomCode", room.getRoomCode());
            roomJson.put("setId", room.getSetId());
            roomJson.put("totalBuilders", room.getTotalBuilders());
            roomJson.put("connected", builders.size());
            roomJson.put("builders", builders);
            roomList.add(roomJson);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalRooms", roomList.size());
        result.put("totalConnected", totalConnected);
        result.put("rooms", roomList);
        return new Gson().toJson(result);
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

    private void addCorsHeaders(HttpExchange exchange) {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
    }

    private void sendJsonResponse(HttpExchange exchange, int code, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
