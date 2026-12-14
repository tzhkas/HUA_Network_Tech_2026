package gr.hua.lego.server;

import gr.hua.lego.workload.ScenarioPlan;
import gr.hua.lego.workload.WorkloadPlan;
import gr.hua.lego.workload.WorkloadRepository;

import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

public class RoomManager {

    private final WorkloadRepository workloadRepository;
    private final Map<String, BuildRoom> rooms = new ConcurrentHashMap<>();
    private final Random random = new Random();

    public RoomManager(WorkloadRepository workloadRepository) {
        this.workloadRepository = workloadRepository;
    }

    public synchronized BuildRoom createRoom(String setId, int builderCount) {
        if (builderCount < 1 || builderCount > 5) {
            throw new IllegalArgumentException("INVALID_PLAYER_COUNT: must be between 1 and 5");
        }

        WorkloadPlan plan = workloadRepository.getPlan(setId);
        if (plan == null) {
            throw new IllegalArgumentException("SET_NOT_FOUND: " + setId);
        }

        ScenarioPlan scenario = plan.getScenario(builderCount);
        if (scenario == null) {
            throw new IllegalArgumentException("SCENARIO_NOT_FOUND for " + builderCount + " builders");
        }

        String roomCode = generateUniqueRoomCode();
        BuildRoom room = new BuildRoom(roomCode, setId, builderCount, scenario);
        rooms.put(roomCode, room);
        return room;
    }

    public BuildRoom getRoom(String roomCode) {
        if (roomCode == null) return null;
        return rooms.get(roomCode.trim().toUpperCase());
    }

    public synchronized BuildRoom removeRoom(String roomCode) {
        if (roomCode == null) return null;
        return rooms.remove(roomCode.trim().toUpperCase());
    }

    public Map<String, BuildRoom> getAllRooms() {
        return rooms;
    }

    public String listRoomsSummary() {
        if (rooms.isEmpty()) {
            return "NO_ACTIVE_ROOMS";
        }
        StringBuilder sb = new StringBuilder();
        int idx = 0;
        for (BuildRoom r : rooms.values()) {
            if (idx++ > 0) sb.append(";");
            sb.append(r.getRoomCode())
              .append(":")
              .append(r.getSetId())
              .append(":")
              .append(r.getConnectedCount())
              .append("/")
              .append(r.getTotalBuilders());
        }
        return sb.toString();
    }

    public String getActiveRoomsSummary() {
        return listRoomsSummary();
    }

    private String generateUniqueRoomCode() {
        // 4-digit numeric code, 1000-9999 (easy to type on a phone or another laptop)
        for (int attempts = 0; attempts < 1000; attempts++) {
            String code = String.valueOf(1000 + random.nextInt(9000));
            if (!rooms.containsKey(code)) {
                return code;
            }
        }
        throw new IllegalStateException("NO_FREE_ROOM_CODE");
    }
}
