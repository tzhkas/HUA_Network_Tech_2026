package gr.hua.lego.server;

import gr.hua.lego.workload.WorkloadRepository;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class RoomManagerTest {

    @Test
    void roomCodeIsFourDigits() {
        RoomManager roomManager = new RoomManager(new WorkloadRepository(Path.of("data")));
        for (int i = 0; i < 20; i++) {
            BuildRoom room = roomManager.createRoom("10334", 2);
            assertTrue(room.getRoomCode().matches("[1-9]\\d{3}"), "bad code: " + room.getRoomCode());
        }
    }
}
