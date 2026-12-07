package gr.hua.lego.server;

import com.google.gson.Gson;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import gr.hua.lego.workload.LegoSetMetadata;
import gr.hua.lego.workload.SlotPlan;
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

public class DashboardServer {

    private final int httpPort;
    private final RoomManager roomManager;
    private final WorkloadRepository workloadRepository;
    private HttpServer server;

    public DashboardServer(int httpPort, RoomManager roomManager, WorkloadRepository workloadRepository) {
        this.httpPort = httpPort;
        this.roomManager = roomManager;
        this.workloadRepository = workloadRepository;
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(httpPort), 0);

        // CORS & JSON helper handler
        server.createContext("/api/status", exchange -> {
            addCorsHeaders(exchange);
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            String json = String.format("{\"status\":\"ONLINE\",\"tcpPort\":9000,\"udpPort\":9001,\"roomsSummary\":\"%s\"}",
                    roomManager.getActiveRoomsSummary());
            sendJsonResponse(exchange, 200, json);
        });

        server.createContext("/api/sets", exchange -> {
            addCorsHeaders(exchange);
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }
            List<LegoSetMetadata> sets = workloadRepository.getAvailableSets();
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < sets.size(); i++) {
                var s = sets.get(i);
                if (i > 0) sb.append(",");
                sb.append(String.format("{\"setId\":\"%s\",\"name\":\"%s\",\"totalBags\":%d,\"totalSteps\":%d,\"totalPages\":%d}",
                        s.setId(), s.name(), s.totalBags(), s.totalSteps(), s.totalPages()));
            }
            sb.append("]");
            sendJsonResponse(exchange, 200, sb.toString());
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
            Path pdf = Path.of("data", "preprocessed", setId, builders + "p_slot" + slot + ".pdf");
            if (!Files.exists(pdf)) {
                sendJsonResponse(exchange, 404, "{\"error\":\"MANUAL_NOT_FOUND\"}");
                return;
            }
            byte[] bytes = Files.readAllBytes(pdf);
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
                int builders = Integer.parseInt(q.get("builders"));
                BuildRoom room = roomManager.createRoom(q.get("setId"), builders);
                Map<String, Object> json = new LinkedHashMap<>();
                json.put("roomCode", room.getRoomCode());
                json.put("setId", room.getSetId());
                json.put("totalBuilders", room.getTotalBuilders());
                sendJsonResponse(exchange, 200, new Gson().toJson(json));
            } catch (IllegalArgumentException e) {
                // also covers NumberFormatException (a subclass of IllegalArgumentException)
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
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("roomCode", room.getRoomCode());
            json.put("setId", room.getSetId());
            json.put("totalBuilders", room.getTotalBuilders());
            json.put("slot", plan.slot());
            json.put("role", plan.role());
            json.put("startStep", plan.startStep());
            json.put("endStep", plan.endStep());
            sendJsonResponse(exchange, 200, new Gson().toJson(json));
        });

        server.setExecutor(null); // default executor
        server.start();
        System.out.println("[Web Dashboard] HTTP Monitor API listening on http://localhost:" + httpPort);
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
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
