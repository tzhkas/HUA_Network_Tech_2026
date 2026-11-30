package gr.hua.lego.server;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import gr.hua.lego.workload.LegoSetMetadata;
import gr.hua.lego.workload.WorkloadRepository;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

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

        server.setExecutor(null); // default executor
        server.start();
        System.out.println("[Web Dashboard] HTTP Monitor API listening on http://localhost:" + httpPort);
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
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
