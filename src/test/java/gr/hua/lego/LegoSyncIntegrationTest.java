package gr.hua.lego;

import gr.hua.lego.client.LegoSyncClient;
import gr.hua.lego.protocol.LegoResponse;
import gr.hua.lego.server.LegoSyncServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

public class LegoSyncIntegrationTest {

    private static final int TEST_TCP_PORT = 9876;
    private static final int TEST_UDP_PORT = 9877;
    private static LegoSyncServer server;
    private static Thread serverThread;

    @BeforeAll
    static void startServer() throws Exception {
        server = new LegoSyncServer(TEST_TCP_PORT, TEST_UDP_PORT, Path.of("data"));
        serverThread = new Thread(() -> {
            try {
                server.start();
            } catch (IOException ignored) {}
        });
        serverThread.setDaemon(true);
        serverThread.start();
        Thread.sleep(500); // Give server a moment to bind ports
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void testEndToEndGameWorkflow() throws Exception {
        // 1. Master connects and lists available Lego sets
        LegoSyncClient master = new LegoSyncClient("127.0.0.1", TEST_TCP_PORT);
        master.connect();

        String setsList = master.listSets();
        assertNotNull(setsList);
        assertTrue(setsList.contains("10334"), "Sets list must contain LEGO set 10334");

        // 2. Master creates a 3-player room for set 10334
        LegoResponse createResp = master.createRoom("10334", 3);
        assertTrue(createResp.isSuccess(), "Room creation must succeed: " + createResp.getRawLine());
        assertEquals(201, createResp.getStatusCode());
        String roomCode = createResp.getAttribute("ROOM");
        assertNotNull(roomCode);

        // 3. Builder 1 (Alice) joins
        LegoSyncClient builder1 = new LegoSyncClient("127.0.0.1", TEST_TCP_PORT);
        builder1.connect();
        File b1Pdf = new File("target/test-downloads/alice_manual.pdf");
        LegoResponse b1Join = builder1.joinRoom(roomCode, "Alice", b1Pdf);

        assertTrue(b1Join.isSuccess());
        assertEquals(1, b1Join.getIntAttribute("SLOT", -1));
        assertNotNull(b1Join.getBinaryPayload());
        assertTrue(b1Join.getBinaryPayload().length > 0);
        assertTrue(b1Pdf.exists());

        // 4. Builder 2 (Bob) joins
        LegoSyncClient builder2 = new LegoSyncClient("127.0.0.1", TEST_TCP_PORT);
        builder2.connect();
        File b2Pdf = new File("target/test-downloads/bob_manual.pdf");
        LegoResponse b2Join = builder2.joinRoom(roomCode, "Bob", b2Pdf);

        assertTrue(b2Join.isSuccess());
        assertEquals(2, b2Join.getIntAttribute("SLOT", -1));
        assertNotNull(b2Join.getBinaryPayload());
        assertTrue(b2Join.getBinaryPayload().length > 0);

        // 5. Builder 3 (Charlie) joins
        LegoSyncClient builder3 = new LegoSyncClient("127.0.0.1", TEST_TCP_PORT);
        builder3.connect();
        File b3Pdf = new File("target/test-downloads/charlie_manual.pdf");
        LegoResponse b3Join = builder3.joinRoom(roomCode, "Charlie", b3Pdf);

        assertTrue(b3Join.isSuccess());
        assertEquals(3, b3Join.getIntAttribute("SLOT", -1));
        assertNotNull(b3Join.getBinaryPayload());

        // 6. 4th Builder attempts to join a 3-player room -> Must fail with 409 ROOM_FULL
        LegoSyncClient builder4 = new LegoSyncClient("127.0.0.1", TEST_TCP_PORT);
        builder4.connect();
        LegoResponse b4Join = builder4.joinRoom(roomCode, "David", null);
        assertEquals(409, b4Join.getStatusCode(), "4th player must be rejected when room is full");

        // 7. Test step dependency checkpoint:
        // In the 3-player plan for 10334, Builder 2 step 96+ depends on Builder 1 completing step 95!
        LegoResponse earlyStep = builder2.reportStepDone(roomCode, 2, 100);
        assertEquals(400, earlyStep.getStatusCode());
        assertTrue(earlyStep.getRawLine().contains("BLOCKED"), "Builder 2 must be blocked until Builder 1 finishes step 95");

        // Builder 1 finishes step 95
        LegoResponse b1Step = builder1.reportStepDone(roomCode, 1, 95);
        assertTrue(b1Step.isSuccess(), "Builder 1 step 95 should be acknowledged: " + b1Step.getRawLine());

        // Now Builder 2 can proceed with step 100
        LegoResponse unblockedStep = builder2.reportStepDone(roomCode, 2, 100);
        assertTrue(unblockedStep.isSuccess(), "Builder 2 step 100 must now succeed: " + unblockedStep.getRawLine());

        // 8. Master queries room status
        LegoResponse statusResp = master.getRoomStatus(roomCode);
        assertTrue(statusResp.isSuccess());
        assertTrue(statusResp.getRawLine().contains("BUILDERS=3"));
        assertTrue(statusResp.getRawLine().contains("JOINED=3"));

        // Clean disconnect
        builder1.disconnect();
        builder2.disconnect();
        builder3.disconnect();
        builder4.disconnect();
        master.disconnect();
    }
}
