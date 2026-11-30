package gr.hua.lego.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gr.hua.lego.workload.WorkloadRepository;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class DashboardServerTest {

    private RoomManager newRoomManager() {
        return new RoomManager(new WorkloadRepository(Path.of("data")));
    }

    @Test
    void roomsJsonIsEmptyWhenNoRooms() {
        JsonObject json = JsonParser.parseString(
                DashboardServer.buildRoomsJson(newRoomManager())).getAsJsonObject();

        assertEquals(0, json.get("totalRooms").getAsInt());
        assertEquals(0, json.get("totalConnected").getAsInt());
        assertEquals(0, json.getAsJsonArray("rooms").size());
    }

    @Test
    void roomsJsonShowsBuildersAndProgress() {
        RoomManager roomManager = newRoomManager();
        BuildRoom room = roomManager.createRoom("10334", 2);
        room.join("Nikos \"The Builder\"");
        assertEquals("OK", room.recordStepDone(1, 13)); // 13 of 130 steps = 10%

        JsonObject json = JsonParser.parseString(
                DashboardServer.buildRoomsJson(roomManager)).getAsJsonObject();

        assertEquals(1, json.get("totalRooms").getAsInt());
        assertEquals(1, json.get("totalConnected").getAsInt());

        JsonObject roomJson = json.getAsJsonArray("rooms").get(0).getAsJsonObject();
        assertEquals(room.getRoomCode(), roomJson.get("roomCode").getAsString());
        assertEquals("10334", roomJson.get("setId").getAsString());
        assertEquals(2, roomJson.get("totalBuilders").getAsInt());
        assertEquals(1, roomJson.get("connected").getAsInt());

        JsonArray builders = roomJson.getAsJsonArray("builders");
        assertEquals(1, builders.size());

        JsonObject builder = builders.get(0).getAsJsonObject();
        assertEquals(1, builder.get("slot").getAsInt());
        assertEquals("Nikos \"The Builder\"", builder.get("playerName").getAsString());
        assertEquals(13, builder.get("currentStep").getAsInt());
        assertEquals(10, builder.get("progressPercent").getAsInt());
    }
}
