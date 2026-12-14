package gr.hua.lego.server;

import gr.hua.lego.workload.ScenarioPlan;
import gr.hua.lego.workload.SlotPlan;
import gr.hua.lego.workload.StepDependency;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class BuildRoom {

    private final String roomCode;
    private final String setId;
    private final int totalBuilders;
    private final ScenarioPlan scenarioPlan;
    private final Map<Integer, BuilderSession> activeSlots = new ConcurrentHashMap<>();
    private final Map<Integer, Integer> slotProgress = new ConcurrentHashMap<>();

    public BuildRoom(String roomCode, String setId, int totalBuilders, ScenarioPlan scenarioPlan) {
        this.roomCode = roomCode;
        this.setId = setId;
        this.totalBuilders = totalBuilders;
        this.scenarioPlan = scenarioPlan;
    }

    public String getRoomCode() {
        return roomCode;
    }

    public String getSetId() {
        return setId;
    }

    public int getTotalBuilders() {
        return totalBuilders;
    }

    public ScenarioPlan getScenarioPlan() {
        return scenarioPlan;
    }

    public synchronized BuilderSession join(String playerName) {
        if (activeSlots.size() >= totalBuilders) {
            return null; // Room is full
        }

        // Find the lowest unoccupied slot number (1 to totalBuilders)
        for (int slotNum = 1; slotNum <= totalBuilders; slotNum++) {
            if (!activeSlots.containsKey(slotNum)) {
                SlotPlan plan = scenarioPlan.getSlot(slotNum);
                if (plan == null) {
                    continue;
                }
                BuilderSession session = new BuilderSession(slotNum, playerName, plan);
                activeSlots.put(slotNum, session);
                slotProgress.put(slotNum, plan.startStep() - 1);
                return session;
            }
        }
        return null;
    }

    public synchronized boolean isFull() {
        return activeSlots.size() >= totalBuilders;
    }

    public synchronized boolean removeBuilder(int slot) {
        BuilderSession removed = activeSlots.remove(slot);
        slotProgress.remove(slot);
        return removed != null;
    }

    public synchronized int getConnectedCount() {
        return activeSlots.size();
    }

    public synchronized String recordStepDone(int slot, int stepNum) {
        BuilderSession session = activeSlots.get(slot);
        if (session == null) {
            return "ERR_SLOT_NOT_FOUND";
        }

        SlotPlan plan = session.getSlotPlan();
        if (stepNum < plan.startStep() || stepNum > plan.endStep()) {
            return "ERR_STEP_OUT_OF_RANGE";
        }

        // Check if this step depends on another slot's progress
        if (plan.dependencies() != null) {
            for (StepDependency dep : plan.dependencies()) {
                if (stepNum >= dep.unlocksAtStep()) {
                    int otherProgress = slotProgress.getOrDefault(dep.dependsOnSlot(), 0);
                    if (otherProgress < dep.dependsOnStep()) {
                        return String.format("BLOCKED: Waiting for Slot %d to complete Step %d. (%s)",
                                dep.dependsOnSlot(), dep.dependsOnStep(), dep.instructionMessage());
                    }
                }
            }
        }

        session.setCurrentStep(stepNum);
        slotProgress.put(slot, stepNum);
        return "OK";
    }

    public Map<Integer, Integer> getSlotProgress() {
        return slotProgress;
    }

    public BuilderSession getSlot(int slot) {
        return activeSlots.get(slot);
    }

    public synchronized String getSummary() {
        return String.format("ROOM=%s SET=%s PLAYERS=%d/%d",
                roomCode, setId, activeSlots.size(), totalBuilders);
    }
}
