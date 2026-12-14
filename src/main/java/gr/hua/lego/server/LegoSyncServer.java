package gr.hua.lego.server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import gr.hua.lego.pdf.ManualStorage;
import gr.hua.lego.protocol.ProtocolConstants;
import gr.hua.lego.workload.WorkloadRepository;

public class LegoSyncServer {

    private final int tcpPort;
    private final int udpPort;
    private final int httpPort;
    private final int adminPort;
    private final Path dataDir;
    private final WorkloadRepository workloadRepository;
    private final ManualStorage manualStorage;
    private final RoomManager roomManager;
    private final ProtocolEventLog eventLog;
    private final ExecutorService clientThreadPool;
    private volatile boolean running = true;
    private ServerSocket serverSocket;
    private UdpDiscoveryServer udpDiscoveryServer;
    private DashboardServer dashboardServer;
    private AdminDashboardServer adminDashboardServer;
    private Thread udpThread;

    public LegoSyncServer(int tcpPort, int udpPort, Path dataDir) {
        this(tcpPort, udpPort, 8080, AdminDashboardServer.DEFAULT_ADMIN_PORT, dataDir);
    }

    public LegoSyncServer(int tcpPort, int udpPort, int httpPort, Path dataDir) {
        this(tcpPort, udpPort, httpPort, httpPort > 0 ? AdminDashboardServer.DEFAULT_ADMIN_PORT : 0, dataDir);
    }

    public LegoSyncServer(int tcpPort, int udpPort, int httpPort, int adminPort, Path dataDir) {
        this.tcpPort = tcpPort;
        this.udpPort = udpPort;
        this.httpPort = httpPort;
        this.adminPort = adminPort;
        this.dataDir = dataDir;
        this.workloadRepository = new WorkloadRepository(dataDir);
        this.manualStorage = new ManualStorage(dataDir);
        this.roomManager = new RoomManager(workloadRepository);
        this.eventLog = new ProtocolEventLog();
        this.clientThreadPool = Executors.newCachedThreadPool();
    }

    public void start() throws IOException {
        System.out.println("==================================================");
        System.out.println("         LEGOSYNC SERVER (DIT 315 HUA)            ");
        System.out.println("==================================================");

        // Start UDP Discovery Service
        udpDiscoveryServer = new UdpDiscoveryServer(udpPort, tcpPort, roomManager, eventLog);
        udpThread = new Thread(udpDiscoveryServer, "UDP-Discovery-Worker");
        udpThread.setDaemon(true);
        udpThread.start();

        // Start Web Dashboard HTTP Bridge if configured
        if (httpPort > 0) {
            try {
                dashboardServer = new DashboardServer(httpPort, roomManager, workloadRepository, manualStorage, eventLog);
                dashboardServer.start();
            } catch (Exception e) {
                System.out.println("[Web Dashboard] Notice: HTTP Monitor could not bind port " + httpPort + " (" + e.getMessage() + ")");
            }
        }

        // Start Private Dev Admin Supervision Console (127.0.0.1 only)
        if (adminPort > 0) {
            try {
                adminDashboardServer = new AdminDashboardServer(
                        adminPort, tcpPort, udpPort, httpPort, roomManager, workloadRepository, manualStorage, eventLog);
                adminDashboardServer.start();
            } catch (Exception e) {
                System.out.println("[Dev Admin Console] Notice: Could not bind 127.0.0.1:" + adminPort + " (" + e.getMessage() + ")");
            }
        }

        // Start Core TCP Protocol Server
        serverSocket = new ServerSocket(tcpPort);
        System.out.println("[TCP Server] Listening on port " + tcpPort + " (ready for 10-20 concurrent builders)");
        eventLog.info("SYSTEM", "0.0.0.0:" + tcpPort, "LEGOSYNC Server ready (TCP " + tcpPort + ", UDP " + udpPort + ")");

        // Runtime shutdown hook
        Runtime.getRuntime().addShutdownHook(new Thread(this::stop, "Server-Shutdown-Hook"));

        while (running) {
            try {
                Socket clientSocket = serverSocket.accept();
                clientThreadPool.submit(new ClientHandler(clientSocket, roomManager, workloadRepository, manualStorage, eventLog));
            } catch (IOException e) {
                if (running) {
                    System.err.println("[TCP Server] Accept error: " + e.getMessage());
                }
            }
        }
    }

    public void stop() {
        if (!running) {
            return;
        }
        running = false;
        System.out.println("[Server] Shutting down LEGOSYNC Server...");

        if (adminDashboardServer != null) {
            adminDashboardServer.stop();
        }

        if (dashboardServer != null) {
            dashboardServer.stop();
        }

        if (udpDiscoveryServer != null) {
            udpDiscoveryServer.stop();
        }

        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
            }
        } catch (IOException ignored) {
        }

        clientThreadPool.shutdownNow();
        System.out.println("[Server] Shutdown complete.");
    }

    public RoomManager getRoomManager() {
        return roomManager;
    }

    public static void main(String[] args) {
        int tcpPort = ProtocolConstants.DEFAULT_TCP_PORT;
        int udpPort = ProtocolConstants.DEFAULT_UDP_PORT;
        int httpPort = 8080;
        Path dataDir = Path.of("data");

        if (args.length > 0) {
            try {
                tcpPort = Integer.parseInt(args[0]);
            } catch (NumberFormatException ignored) {
            }
        }
        if (args.length > 1) {
            try {
                udpPort = Integer.parseInt(args[1]);
            } catch (NumberFormatException ignored) {
            }
        }
        if (args.length > 2) {
            try {
                httpPort = Integer.parseInt(args[2]);
            } catch (NumberFormatException ignored) {
            }
        }

        LegoSyncServer server = new LegoSyncServer(tcpPort, udpPort, httpPort, dataDir);
        try {
            server.start();
        } catch (IOException e) {
            System.err.println("Fatal server failure: " + e.getMessage());
            e.printStackTrace();
        }
    }
}
