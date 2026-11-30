package gr.hua.lego.server;

import gr.hua.lego.workload.SlotPlan;

public class BuilderSession {

    private final int slot;
    private final String playerName;
    private final SlotPlan slotPlan;
    private int currentStep;
    private final long joinedTimestamp;

    public BuilderSession(int slot, String playerName, SlotPlan slotPlan) {
        this.slot = slot;
        this.playerName = playerName;
        this.slotPlan = slotPlan;
        this.currentStep = slotPlan.startStep() - 1;
        this.joinedTimestamp = System.currentTimeMillis();
    }

    public int getSlot() {
        return slot;
    }

    public String getPlayerName() {
        return playerName;
    }

    public SlotPlan getSlotPlan() {
        return slotPlan;
    }

    public synchronized int getCurrentStep() {
        return currentStep;
    }

    public synchronized void setCurrentStep(int currentStep) {
        this.currentStep = currentStep;
    }

    public long getJoinedTimestamp() {
        return joinedTimestamp;
    }
}
