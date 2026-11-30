package gr.hua.lego.server;

import gr.hua.lego.protocol.ProtocolConstants;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.nio.charset.StandardCharsets;

public class UdpDiscoveryServer implements Runnable {

    private final int port;
    private final int tcpPort;
    private final RoomManager roomManager;
    private volatile boolean running = true;
    private DatagramSocket socket;

    public UdpDiscoveryServer(int port, int tcpPort, RoomManager roomManager) {
        this.port = port;
        this.tcpPort = tcpPort;
        this.roomManager = roomManager;
    }

    @Override
    public void run() {
        try {
            socket = new DatagramSocket(port);
            byte[] buffer = new byte[1024];
            System.out.println("[UDP Discovery] Listening for broadcasts on UDP port " + port);

            while (running) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                socket.receive(packet);

                String message = new String(packet.getData(), packet.getOffset(), packet.getLength(), StandardCharsets.UTF_8).trim();
                if (ProtocolConstants.UDP_DISCOVER_MAGIC.equals(message)) {
                    String summary = roomManager.getActiveRoomsSummary();
                    String response = String.format("%s TCP_PORT=%d ACTIVE_ROOMS=%s\n",
                            ProtocolConstants.UDP_OFFER_PREFIX, tcpPort, summary);
                    byte[] responseBytes = response.getBytes(StandardCharsets.UTF_8);

                    DatagramPacket reply = new DatagramPacket(
                            responseBytes,
                            responseBytes.length,
                            packet.getAddress(),
                            packet.getPort()
                    );
                    socket.send(reply);
                    System.out.printf("[UDP Discovery] Responded to %s:%d with offer: %s",
                            packet.getAddress().getHostAddress(), packet.getPort(), response.trim());
                }
            }
        } catch (IOException e) {
            if (running) {
                System.err.println("[UDP Discovery] Error: " + e.getMessage());
            }
        } finally {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        }
    }

    public void stop() {
        running = false;
        if (socket != null && !socket.isClosed()) {
            socket.close();
        }
    }
}
