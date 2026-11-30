package gr.hua.lego;

public class TestRunner {
    public static void main(String[] args) {
        System.out.println(">>> Running LEGOSYNC Integration Test Suite <<<");
        try {
            LegoSyncIntegrationTest.startServer();
            LegoSyncIntegrationTest test = new LegoSyncIntegrationTest();
            test.testEndToEndGameWorkflow();
            System.out.println("\n[PASSED] All End-To-End Integration Tests Succeeded!");
            System.out.println("  ✓ Master LIST_SETS");
            System.out.println("  ✓ Master CREATE_ROOM (Set 10334, 3 Builders)");
            System.out.println("  ✓ Builder 1 (Alice) assigned Slot 1 & pre-sliced PDF received");
            System.out.println("  ✓ Builder 2 (Bob) assigned Slot 2 & pre-sliced PDF received");
            System.out.println("  ✓ Builder 3 (Charlie) assigned Slot 3 & pre-sliced PDF received");
            System.out.println("  ✓ Builder 4 rejected with 409 ROOM_FULL");
            System.out.println("  ✓ Step dependency enforced (Bob blocked until Alice completes step 90)");
            System.out.println("  ✓ Step dependency unblocked when Alice finishes step 90");
            System.out.println("  ✓ Room status tracking verified");
        } catch (Throwable t) {
            System.err.println("\n[FAILED] Test execution failed:");
            t.printStackTrace();
            System.exit(1);
        } finally {
            LegoSyncIntegrationTest.stopServer();
            System.exit(0);
        }
    }
}
