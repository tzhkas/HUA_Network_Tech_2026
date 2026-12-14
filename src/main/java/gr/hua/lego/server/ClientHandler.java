package gr.hua.lego.server;

import gr.hua.lego.pdf.ManualStorage;
import gr.hua.lego.protocol.LegoCommand;
import gr.hua.lego.protocol.ProtocolConstants;
import gr.hua.lego.protocol.ProtocolStream;
import gr.hua.lego.workload.LegoSetMetadata;
import gr.hua.lego.workload.SlotPlan;
import gr.hua.lego.workload.WorkloadRepository;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;
import java.util.List;

public class ClientHandler implements Runnable {

    private final Socket socket;
    private final RoomManager roomManager;
    private final WorkloadRepository workloadRepository;
    private final ManualStorage manualStorage;
    private final ProtocolEventLog eventLog;

    public ClientHandler(Socket socket, RoomManager roomManager, WorkloadRepository workloadRepository, ManualStorage manualStorage) {
        this(socket, roomManager, workloadRepository, manualStorage, null);
    }

    public ClientHandler(Socket socket, RoomManager roomManager, WorkloadRepository workloadRepository, ManualStorage manualStorage, ProtocolEventLog eventLog) {
        this.socket = socket;
        this.roomManager = roomManager;
        this.workloadRepository = workloadRepository;
        this.manualStorage = manualStorage;
        this.eventLog = eventLog;
    }

    @Override
    public void run() {
        String clientAddress = socket.getRemoteSocketAddress().toString();
        System.out.println("[TCP Server] Client connected: " + clientAddress);
        logInfo(clientAddress, "CONNECT");

        try (DataInputStream in = new DataInputStream(socket.getInputStream());
             DataOutputStream out = new DataOutputStream(socket.getOutputStream())) {

            while (!socket.isClosed()) {
                String line;
                try {
                    line = ProtocolStream.readLine(in);
                } catch (EOFException e) {
                    break;
                }

                if (line == null || line.isBlank()) {
                    continue;
                }

                LegoCommand cmd = LegoCommand.parse(line);
                if (cmd == null) {
                    continue;
                }

                System.out.printf("[TCP Server] Received from %s: %s%n", clientAddress, cmd.rawLine());
                logInfo(clientAddress, "CMD " + cmd.rawLine());
                handleCommand(cmd, clientAddress, in, out);
            }
        } catch (IOException e) {
            System.out.println("[TCP Server] Connection closed for " + clientAddress + " (" + e.getMessage() + ")");
            logWarn(clientAddress, "CLOSED (" + e.getMessage() + ")");
        } finally {
            try {
                if (!socket.isClosed()) socket.close();
            } catch (IOException ignored) {}
            System.out.println("[TCP Server] Client disconnected: " + clientAddress);
            logInfo(clientAddress, "DISCONNECT");
        }
    }

    private void logInfo(String source, String msg) {
        if (eventLog != null) eventLog.info("TCP", source, msg);
    }

    private void logWarn(String source, String msg) {
        if (eventLog != null) eventLog.warn("TCP", source, msg);
    }

    private void handleCommand(LegoCommand cmd, String clientAddress, DataInputStream in, DataOutputStream out) throws IOException {
        switch (cmd.name()) {
            case ProtocolConstants.CMD_LIST_SETS -> handleListSets(out);
            case ProtocolConstants.CMD_CREATE_ROOM -> handleCreateRoom(cmd, clientAddress, out);
            case ProtocolConstants.CMD_JOIN -> handleJoin(cmd, clientAddress, out);
            case ProtocolConstants.CMD_STEP_DONE -> handleStepDone(cmd, clientAddress, out);
            case ProtocolConstants.CMD_ROOM_STATUS -> handleRoomStatus(cmd, out);
            case ProtocolConstants.CMD_QUIT -> {
                ProtocolStream.writeLine(out, "200 BYE");
                socket.close();
            }
            default -> {
                ProtocolStream.writeLine(out, "400 UNKNOWN_COMMAND " + cmd.name());
                logWarn(clientAddress, "400 UNKNOWN_COMMAND " + cmd.name());
            }
        }
    }

    private void handleListSets(DataOutputStream out) throws IOException {
        List<LegoSetMetadata> sets = workloadRepository.getAvailableSets();
        ProtocolStream.writeLine(out, "200 SETS COUNT=" + sets.size());
        for (LegoSetMetadata s : sets) {
            String line = String.format("%s|%s|%d|%d|%d",
                    s.setId(), s.name(), s.totalBags(), s.totalSteps(), s.totalPages());
            ProtocolStream.writeLine(out, line);
        }
    }

    private void handleCreateRoom(LegoCommand cmd, String clientAddress, DataOutputStream out) throws IOException {
        if (cmd.arguments().length < 2) {
            ProtocolStream.writeLine(out, "400 BAD_REQUEST Usage: CREATE_ROOM <set_id> <num_builders>");
            return;
        }

        String setId = cmd.arguments()[0];
        int numBuilders;
        try {
            numBuilders = Integer.parseInt(cmd.arguments()[1]);
        } catch (NumberFormatException e) {
            ProtocolStream.writeLine(out, "400 INVALID_PLAYER_COUNT Number expected");
            logWarn(clientAddress, "400 INVALID_PLAYER_COUNT");
            return;
        }

        if (numBuilders < 1 || numBuilders > 5) {
            ProtocolStream.writeLine(out, "400 INVALID_PLAYER_COUNT Must be between 1 and 5");
            logWarn(clientAddress, "400 INVALID_PLAYER_COUNT (" + numBuilders + ")");
            return;
        }

        if (workloadRepository.getSet(setId) == null) {
            ProtocolStream.writeLine(out, "404 SET_NOT_FOUND Set " + setId + " does not exist");
            logWarn(clientAddress, "404 SET_NOT_FOUND (" + setId + ")");
            return;
        }

        try {
            BuildRoom room = roomManager.createRoom(setId, numBuilders);
            // Pre-warm the sub-manuals in cache
            manualStorage.warmupRoomManuals(setId, numBuilders, room.getScenarioPlan());

            ProtocolStream.writeLine(out, String.format("201 CREATED ROOM=%s SET=%s BUILDERS=%d",
                    room.getRoomCode(), setId, numBuilders));
            System.out.printf("[RoomManager] Room created: %s for %d builders on Set %s (manuals prepared)%n",
                    room.getRoomCode(), numBuilders, setId);
            logInfo(clientAddress, "201 CREATED ROOM=" + room.getRoomCode() + " SET=" + setId + " BUILDERS=" + numBuilders);
        } catch (Exception e) {
            ProtocolStream.writeLine(out, "400 BAD_REQUEST " + e.getMessage());
            logWarn(clientAddress, "400 BAD_REQUEST " + e.getMessage());
        }
    }

    private void handleJoin(LegoCommand cmd, String clientAddress, DataOutputStream out) throws IOException {
        if (cmd.arguments().length < 2) {
            ProtocolStream.writeLine(out, "400 BAD_REQUEST Usage: JOIN <room_code> <player_name>");
            return;
        }

        String roomCode = cmd.arguments()[0];
        String playerName = cmd.arguments()[1];

        BuildRoom room = roomManager.getRoom(roomCode);
        if (room == null) {
            ProtocolStream.writeLine(out, "404 ROOM_NOT_FOUND Room " + roomCode + " does not exist");
            logWarn(clientAddress, "404 ROOM_NOT_FOUND (" + roomCode + ")");
            return;
        }

        BuilderSession session = room.join(playerName);
        if (session == null) {
            ProtocolStream.writeLine(out, "409 ROOM_FULL Room " + roomCode + " is already at maximum capacity");
            logWarn(clientAddress, "409 ROOM_FULL (" + roomCode + ")");
            return;
        }

        SlotPlan plan = session.getSlotPlan();

        // Retrieve sub-manual bytes
        byte[] pdfBytes = manualStorage.getManual(
                room.getSetId(),
                room.getTotalBuilders(),
                plan.slot(),
                plan.startPage(),
                plan.endPage(),
                plan.role()
        );

        // Header followed immediately by raw binary PDF payload
        String header = String.format("200 ASSIGNED SLOT=%d ROLE=\"%s\" STEPS=%d-%d PAGES=%d-%d BYTES=%d",
                plan.slot(), plan.role(), plan.startStep(), plan.endStep(), plan.startPage(), plan.endPage(), pdfBytes.length);

        ProtocolStream.writeLine(out, header);
        ProtocolStream.writePayload(out, pdfBytes);

        System.out.printf("[TCP Server] Player '%s' assigned Slot %d (%s) in Room %s. Streamed %d bytes PDF.%n",
                playerName, plan.slot(), plan.role(), roomCode, pdfBytes.length);
        logInfo(clientAddress, String.format("200 ASSIGNED '%s' Slot %d Room %s (%d bytes PDF)",
                playerName, plan.slot(), roomCode, pdfBytes.length));
    }

    private void handleStepDone(LegoCommand cmd, String clientAddress, DataOutputStream out) throws IOException {
        if (cmd.arguments().length < 3) {
            ProtocolStream.writeLine(out, "400 BAD_REQUEST Usage: STEP_DONE <room_code> <slot> <step_num>");
            return;
        }

        String roomCode = cmd.arguments()[0];
        int slot;
        int stepNum;
        try {
            slot = Integer.parseInt(cmd.arguments()[1]);
            stepNum = Integer.parseInt(cmd.arguments()[2]);
        } catch (NumberFormatException e) {
            ProtocolStream.writeLine(out, "400 BAD_REQUEST Integer expected for slot and step");
            return;
        }

        BuildRoom room = roomManager.getRoom(roomCode);
        if (room == null) {
            ProtocolStream.writeLine(out, "404 ROOM_NOT_FOUND Room " + roomCode);
            logWarn(clientAddress, "404 ROOM_NOT_FOUND (" + roomCode + ")");
            return;
        }

        String result = room.recordStepDone(slot, stepNum);
        if ("OK".equals(result)) {
            ProtocolStream.writeLine(out, String.format("200 ACK_STEP SLOT=%d STEP=%d", slot, stepNum));
            System.out.printf("[Room %s] Slot %d completed Step %d.%n", roomCode, slot, stepNum);
            logInfo(clientAddress, String.format("200 ACK_STEP Room %s Slot %d Step %d", roomCode, slot, stepNum));
        } else {
            ProtocolStream.writeLine(out, "400 " + result);
            logWarn(clientAddress, String.format("400 %s (Room %s Slot %d Step %d)", result, roomCode, slot, stepNum));
        }
    }

    private void handleRoomStatus(LegoCommand cmd, DataOutputStream out) throws IOException {
        if (cmd.arguments().length < 1) {
            ProtocolStream.writeLine(out, "400 BAD_REQUEST Usage: ROOM_STATUS <room_code>");
            return;
        }

        String roomCode = cmd.arguments()[0];
        BuildRoom room = roomManager.getRoom(roomCode);
        if (room == null) {
            ProtocolStream.writeLine(out, "404 ROOM_NOT_FOUND Room " + roomCode);
            return;
        }

        StringBuilder progressSummary = new StringBuilder();
        room.getSlotProgress().forEach((slot, step) ->
                progressSummary.append(String.format("S%d:%d;", slot, step)));

        String line = String.format("200 STATUS ROOM=%s SET=%s BUILDERS=%d JOINED=%d PROGRESS=%s",
                room.getRoomCode(), room.getSetId(), room.getTotalBuilders(),
                room.getConnectedCount(), progressSummary.toString());
        ProtocolStream.writeLine(out, line);
    }
}
