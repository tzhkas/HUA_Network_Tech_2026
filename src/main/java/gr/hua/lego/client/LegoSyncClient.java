package gr.hua.lego.client;

import gr.hua.lego.protocol.LegoResponse;
import gr.hua.lego.protocol.ProtocolConstants;
import gr.hua.lego.protocol.ProtocolStream;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;

public class LegoSyncClient {

    private final String serverHost;
    private final int serverPort;
    private Socket socket;
    private DataInputStream in;
    private DataOutputStream out;

    public LegoSyncClient(String serverHost, int serverPort) {
        this.serverHost = serverHost;
        this.serverPort = serverPort;
    }

    public void connect() throws IOException {
        this.socket = new Socket(serverHost, serverPort);
        this.in = new DataInputStream(socket.getInputStream());
        this.out = new DataOutputStream(socket.getOutputStream());
    }

    public void disconnect() {
        try {
            if (out != null) {
                ProtocolStream.writeLine(out, ProtocolConstants.CMD_QUIT);
            }
        } catch (IOException ignored) {}
        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (IOException ignored) {}
    }

    public String listSets() throws IOException {
        ProtocolStream.writeLine(out, ProtocolConstants.CMD_LIST_SETS);
        String header = ProtocolStream.readLine(in);
        StringBuilder sb = new StringBuilder(header).append("\n");
        if (header.startsWith("200 SETS")) {
            LegoResponse resp = LegoResponse.parse(header);
            int count = resp.getIntAttribute("COUNT", 0);
            for (int i = 0; i < count; i++) {
                sb.append("  ").append(ProtocolStream.readLine(in)).append("\n");
            }
        }
        return sb.toString();
    }

    public LegoResponse createRoom(String setId, int numBuilders) throws IOException {
        String cmd = String.format("%s %s %d", ProtocolConstants.CMD_CREATE_ROOM, setId, numBuilders);
        ProtocolStream.writeLine(out, cmd);
        String respLine = ProtocolStream.readLine(in);
        return LegoResponse.parse(respLine);
    }

    public LegoResponse joinRoom(String roomCode, String playerName, File savePdfTo) throws IOException {
        String cmd = String.format("%s %s %s", ProtocolConstants.CMD_JOIN, roomCode, playerName);
        ProtocolStream.writeLine(out, cmd);
        String respLine = ProtocolStream.readLine(in);
        LegoResponse resp = LegoResponse.parse(respLine);

        if (resp != null && resp.getStatusCode() == 200 && resp.getStatusText().startsWith("ASSIGNED")) {
            int byteLength = resp.getIntAttribute("BYTES", 0);
            if (byteLength > 0) {
                byte[] pdfBytes = ProtocolStream.readPayload(in, byteLength);
                resp.setBinaryPayload(pdfBytes);
                if (savePdfTo != null) {
                    savePdfTo.getParentFile().mkdirs();
                    try (FileOutputStream fos = new FileOutputStream(savePdfTo)) {
                        fos.write(pdfBytes);
                    }
                }
            }
        }
        return resp;
    }

    public LegoResponse reportStepDone(String roomCode, int slot, int stepNum) throws IOException {
        String cmd = String.format("%s %s %d %d", ProtocolConstants.CMD_STEP_DONE, roomCode, slot, stepNum);
        ProtocolStream.writeLine(out, cmd);
        String respLine = ProtocolStream.readLine(in);
        return LegoResponse.parse(respLine);
    }

    public LegoResponse getRoomStatus(String roomCode) throws IOException {
        String cmd = String.format("%s %s", ProtocolConstants.CMD_ROOM_STATUS, roomCode);
        ProtocolStream.writeLine(out, cmd);
        String respLine = ProtocolStream.readLine(in);
        return LegoResponse.parse(respLine);
    }

    public static DiscoveredServer discoverOnLan(int timeoutMs) {
        System.out.println("[UDP Discovery] Broadcasting DISCOVER_LEGOSYNC to 255.255.255.255:9001...");
        try (DatagramSocket udp = new DatagramSocket()) {
            udp.setBroadcast(true);
            udp.setSoTimeout(timeoutMs);

            byte[] sendData = ProtocolConstants.UDP_DISCOVER_MAGIC.getBytes(StandardCharsets.UTF_8);
            DatagramPacket sendPacket = new DatagramPacket(
                    sendData, sendData.length,
                    InetAddress.getByName("255.255.255.255"),
                    ProtocolConstants.DEFAULT_UDP_PORT
            );
            udp.send(sendPacket);

            byte[] recvBuffer = new byte[1024];
            DatagramPacket recvPacket = new DatagramPacket(recvBuffer, recvBuffer.length);
            udp.receive(recvPacket);

            String reply = new String(recvPacket.getData(), recvPacket.getOffset(), recvPacket.getLength(), StandardCharsets.UTF_8).trim();
            System.out.println("[UDP Discovery] Found server: " + reply);

            int tcpPort = ProtocolConstants.DEFAULT_TCP_PORT;
            if (reply.contains("TCP_PORT=")) {
                String[] parts = reply.split("TCP_PORT=");
                String portStr = parts[1].split("\\s+")[0];
                tcpPort = Integer.parseInt(portStr);
            }
            return new DiscoveredServer(recvPacket.getAddress().getHostAddress(), tcpPort, reply);
        } catch (SocketTimeoutException e) {
            System.out.println("[UDP Discovery] No broadcast response received within " + timeoutMs + "ms.");
            return null;
        } catch (IOException e) {
            System.err.println("[UDP Discovery] Broadcast failed: " + e.getMessage());
            return null;
        }
    }

    public record DiscoveredServer(String host, int port, String rawOffer) {}

    public static void main(String[] args) {
        System.out.println("==================================================");
        System.out.println("       LEGOSYNC CLIENT CLI (DIT 315 HUA)          ");
        System.out.println("==================================================");

        Scanner scanner = new Scanner(System.in);
        String host = "127.0.0.1";
        int port = ProtocolConstants.DEFAULT_TCP_PORT;

        System.out.print("Scan for server on local network via UDP broadcast? (y/n) [default: y]: ");
        String scanChoice = scanner.nextLine().trim();
        if (scanChoice.isEmpty() || scanChoice.equalsIgnoreCase("y")) {
            DiscoveredServer discovered = discoverOnLan(3000);
            if (discovered != null) {
                host = discovered.host();
                port = discovered.port();
                System.out.printf("Connecting to discovered server at %s:%d...%n", host, port);
            } else {
                System.out.print("Enter server IP [default: 127.0.0.1]: ");
                String manualIp = scanner.nextLine().trim();
                if (!manualIp.isEmpty()) host = manualIp;
            }
        } else {
            System.out.print("Enter server IP [default: 127.0.0.1]: ");
            String manualIp = scanner.nextLine().trim();
            if (!manualIp.isEmpty()) host = manualIp;
        }

        LegoSyncClient client = new LegoSyncClient(host, port);
        try {
            client.connect();
            System.out.println("Connected to LEGOSYNC Server at " + host + ":" + port);

            String currentRoom = null;
            int mySlot = -1;

            boolean running = true;
            while (running) {
                System.out.println("\n---------------- MENU ----------------");
                System.out.println("1. List Available Lego Sets");
                System.out.println("2. [MASTER] Create Room & Choose Player Count (1-5)");
                System.out.println("3. [BUILDER] Join Room & Receive Pre-sliced Sub-PDF");
                System.out.println("4. Report Step Completed (STEP_DONE)");
                System.out.println("5. Check Room Status");
                System.out.println("6. Quit");
                System.out.print("Select option (1-6): ");

                String opt = scanner.nextLine().trim();
                switch (opt) {
                    case "1" -> {
                        System.out.println("\n--- Available Sets ---");
                        System.out.println(client.listSets());
                    }
                    case "2" -> {
                        System.out.print("Enter Lego Set ID [default: 10334]: ");
                        String setId = scanner.nextLine().trim();
                        if (setId.isEmpty()) setId = "10334";

                        System.out.print("Enter Number of Builders for this build (1 to 5): ");
                        int builders = Integer.parseInt(scanner.nextLine().trim());

                        LegoResponse resp = client.createRoom(setId, builders);
                        System.out.println("Server Response: " + resp.getRawLine());
                        if (resp.isSuccess()) {
                            currentRoom = resp.getAttribute("ROOM");
                            System.out.printf(">>> Room Created successfully! Room Code: %s <<<%n", currentRoom);
                            System.out.println("Players can now join using this Room Code.");
                        }
                    }
                    case "3" -> {
                        System.out.print("Enter Room Code" + (currentRoom != null ? " [" + currentRoom + "]" : "") + ": ");
                        String rCode = scanner.nextLine().trim();
                        if (rCode.isEmpty() && currentRoom != null) rCode = currentRoom;

                        System.out.print("Enter your Builder Name: ");
                        String pName = scanner.nextLine().trim();
                        if (pName.isEmpty()) pName = "Builder_" + System.currentTimeMillis() % 1000;

                        File downloadFile = new File("downloads/" + rCode + "_" + pName + "_manual.pdf");
                        LegoResponse resp = client.joinRoom(rCode, pName, downloadFile);
                        System.out.println("Server Response: " + resp.getRawLine());

                        if (resp.isSuccess()) {
                            currentRoom = rCode;
                            mySlot = resp.getIntAttribute("SLOT", 1);
                            System.out.printf("%n>>> ASSIGNED TO SLOT %d! <<<%n", mySlot);
                            System.out.printf("  Role: %s%n", resp.getAttribute("ROLE"));
                            System.out.printf("  Steps Assigned: %s%n", resp.getAttribute("STEPS"));
                            System.out.printf("  Pages: %s%n", resp.getAttribute("PAGES"));
                            System.out.printf("  Pre-sliced PDF manual saved to: %s (%d bytes)%n",
                                    downloadFile.getAbsolutePath(),
                                    resp.getBinaryPayload() != null ? resp.getBinaryPayload().length : 0);
                        }
                    }
                    case "4" -> {
                        System.out.print("Enter Room Code" + (currentRoom != null ? " [" + currentRoom + "]" : "") + ": ");
                        String rCode = scanner.nextLine().trim();
                        if (rCode.isEmpty() && currentRoom != null) rCode = currentRoom;

                        System.out.print("Enter your Slot Number" + (mySlot != -1 ? " [" + mySlot + "]" : "") + ": ");
                        String slotStr = scanner.nextLine().trim();
                        int slot = slotStr.isEmpty() && mySlot != -1 ? mySlot : Integer.parseInt(slotStr);

                        System.out.print("Enter Completed Step Number: ");
                        int step = Integer.parseInt(scanner.nextLine().trim());

                        LegoResponse resp = client.reportStepDone(rCode, slot, step);
                        System.out.println("Server Response: " + resp.getRawLine());
                    }
                    case "5" -> {
                        System.out.print("Enter Room Code" + (currentRoom != null ? " [" + currentRoom + "]" : "") + ": ");
                        String rCode = scanner.nextLine().trim();
                        if (rCode.isEmpty() && currentRoom != null) rCode = currentRoom;

                        LegoResponse resp = client.getRoomStatus(rCode);
                        System.out.println("Room Status: " + resp.getRawLine());
                    }
                    case "6" -> {
                        running = false;
                        client.disconnect();
                        System.out.println("Disconnected. Bye!");
                    }
                    default -> System.out.println("Invalid option.");
                }
            }
        } catch (Exception e) {
            System.err.println("Client error: " + e.getMessage());
            e.printStackTrace();
        }
    }
}
