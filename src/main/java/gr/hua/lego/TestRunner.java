package gr.hua.lego;

import gr.hua.lego.client.LegoSyncClient;
import gr.hua.lego.protocol.LegoResponse;
import gr.hua.lego.server.LegoSyncServer;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

public class TestRunner {

    private static final int TEST_TCP_PORT = 9876;
    private static final int TEST_UDP_PORT = 9877;
    private static LegoSyncServer server;
    private static Thread serverThread;

    public static void main(String[] args) {
        System.out.println(">>> Running LEGOSYNC Integration Test Suite <<<");
        try {
            startServer();
            runIntegrationTests();
            System.out.println("\n[PASSED] All End-To-End Integration Tests Succeeded!");
            System.out.println("  ✓ Master LIST_SETS");
            System.out.println("  ✓ Master CREATE_ROOM (Set 10334, 3 Builders)");
            System.out.println("  ✓ Builder 1 (Alice) assigned Slot 1 & pre-sliced PDF received");
            System.out.println("  ✓ Builder 2 (Bob) assigned Slot 2 & pre-sliced PDF received");
            System.out.println("  ✓ Builder 3 (Charlie) assigned Slot 3 & pre-sliced PDF received");
            System.out.println("  ✓ Builder 4 rejected with 409 ROOM_FULL");
            System.out.println("  ✓ Step dependency enforced (Bob blocked until Alice completes step 95)");
            System.out.println("  ✓ Step dependency unblocked when Alice finishes step 95");
            System.out.println("  ✓ Room status tracking verified");
        } catch (Throwable t) {
            System.err.println("\n[FAILED] Test execution failed: " + t.getMessage());
            t.printStackTrace();
            System.exit(1);
        } finally {
            stopServer();
            System.exit(0);
        }
    }

    public static void startServer() throws Exception {
        server = new LegoSyncServer(TEST_TCP_PORT, TEST_UDP_PORT, 0, Path.of("data"));
        serverThread = new Thread(() -> {
            try {
                server.start();
            } catch (Throwable t) {
                System.err.println("[TestServer] Server error: " + t.getMessage());
                t.printStackTrace();
            }
        });
        serverThread.setDaemon(true);
        serverThread.start();
        Thread.sleep(500); // Give server a moment to bind ports
    }

    public static void stopServer() {
        if (server != null) {
            server.stop();
        }
    }

    public static void runIntegrationTests() throws Exception {
        // 1. Master connects and lists available Lego sets
        LegoSyncClient master = new LegoSyncClient("127.0.0.1", TEST_TCP_PORT);
        master.connect();

        String setsList = master.listSets();
        assertTrue(setsList != null && setsList.contains("10334"), "Sets list must contain LEGO set 10334");

        // 2. Master creates a 3-player room for set 10334
        LegoResponse createResp = master.createRoom("10334", 3);
        assertTrue(createResp.isSuccess(), "Room creation must succeed: " + createResp.getRawLine());
        assertEquals(201, createResp.getStatusCode(), "Status must be 201");
        String roomCode = createResp.getAttribute("ROOM");
        assertTrue(roomCode != null, "Room code must not be null");

        // 3. Builder 1 (Alice) joins
        LegoSyncClient builder1 = new LegoSyncClient("127.0.0.1", TEST_TCP_PORT);
        builder1.connect();
        File b1Pdf = new File("target/test-downloads/alice_manual.pdf");
        LegoResponse b1Join = builder1.joinRoom(roomCode, "Alice", b1Pdf);

        assertTrue(b1Join.isSuccess(), "Builder 1 join must succeed");
        assertEquals(1, b1Join.getIntAttribute("SLOT", -1), "Builder 1 must get slot 1");
        assertTrue(b1Join.getBinaryPayload() != null && b1Join.getBinaryPayload().length > 0, "Builder 1 must receive PDF bytes");
        assertTrue(b1Pdf.exists(), "Alice manual PDF file must be written to disk");

        // 4. Builder 2 (Bob) joins
        LegoSyncClient builder2 = new LegoSyncClient("127.0.0.1", TEST_TCP_PORT);
        builder2.connect();
        File b2Pdf = new File("target/test-downloads/bob_manual.pdf");
        LegoResponse b2Join = builder2.joinRoom(roomCode, "Bob", b2Pdf);

        assertTrue(b2Join.isSuccess(), "Builder 2 join must succeed");
        assertEquals(2, b2Join.getIntAttribute("SLOT", -1), "Builder 2 must get slot 2");
        assertTrue(b2Join.getBinaryPayload() != null && b2Join.getBinaryPayload().length > 0, "Builder 2 must receive PDF bytes");

        // 5. Builder 3 (Charlie) joins
        LegoSyncClient builder3 = new LegoSyncClient("127.0.0.1", TEST_TCP_PORT);
        builder3.connect();
        File b3Pdf = new File("target/test-downloads/charlie_manual.pdf");
        LegoResponse b3Join = builder3.joinRoom(roomCode, "Charlie", b3Pdf);

        assertTrue(b3Join.isSuccess(), "Builder 3 join must succeed");
        assertEquals(3, b3Join.getIntAttribute("SLOT", -1), "Builder 3 must get slot 3");
        assertTrue(b3Join.getBinaryPayload() != null, "Builder 3 must receive PDF");

        // 6. 4th Builder attempts to join a 3-player room -> Must fail with 409 ROOM_FULL
        LegoSyncClient builder4 = new LegoSyncClient("127.0.0.1", TEST_TCP_PORT);
        builder4.connect();
        LegoResponse b4Join = builder4.joinRoom(roomCode, "David", null);
        assertEquals(409, b4Join.getStatusCode(), "4th player must be rejected with 409 ROOM_FULL");

        // 7. Test step dependency checkpoint:
        // In the 3-player plan for 10334, Builder 2 step 96+ depends on Builder 1 completing step 95!
        LegoResponse earlyStep = builder2.reportStepDone(roomCode, 2, 100);
        assertEquals(400, earlyStep.getStatusCode(), "Step 100 before prerequisite must fail with 400");
        assertTrue(earlyStep.getRawLine().contains("BLOCKED"), "Builder 2 must be blocked until Builder 1 finishes step 95");

        // Builder 1 finishes step 95
        LegoResponse b1Step = builder1.reportStepDone(roomCode, 1, 95);
        assertTrue(b1Step.isSuccess(), "Builder 1 step 95 should be acknowledged: " + b1Step.getRawLine());

        // Now Builder 2 can proceed with step 100
        LegoResponse unblockedStep = builder2.reportStepDone(roomCode, 2, 100);
        assertTrue(unblockedStep.isSuccess(), "Builder 2 step 100 must now succeed: " + unblockedStep.getRawLine());

        // 8. Master queries room status
        LegoResponse statusResp = master.getRoomStatus(roomCode);
        assertTrue(statusResp.isSuccess(), "Room status query must succeed");
        assertTrue(statusResp.getRawLine().contains("BUILDERS=3"), "Status must report 3 builders");
        assertTrue(statusResp.getRawLine().contains("JOINED=3"), "Status must report 3 joined");

        // Clean disconnect
        builder1.disconnect();
        builder2.disconnect();
        builder3.disconnect();
        builder4.disconnect();
        master.disconnect();
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("Assertion failed: " + message);
        }
    }

    private static void assertEquals(int expected, int actual, String message) {
        if (expected != actual) {
            throw new AssertionError(String.format("Assertion failed: %s (expected %d but was %d)", message, expected, actual));
        }
    }
}
