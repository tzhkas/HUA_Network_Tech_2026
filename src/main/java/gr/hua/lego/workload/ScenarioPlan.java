package gr.hua.lego.workload;

import java.util.List;

public record ScenarioPlan(
        int builderCount,
        String description,
        List<SlotPlan> slots
) {
    public SlotPlan getSlot(int slotNumber) {
        if (slots == null) return null;
        return slots.stream()
                .filter(s -> s.slot() == slotNumber)
                .findFirst()
                .orElse(null);
    }
}
