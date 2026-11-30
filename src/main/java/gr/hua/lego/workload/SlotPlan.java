package gr.hua.lego.workload;

import java.util.List;

public record SlotPlan(
        int slot,
        String role,
        List<Integer> assignedBags,
        int startStep,
        int endStep,
        int startPage,
        int endPage,
        List<StepDependency> dependencies
) {
    public boolean hasDependencies() {
        return dependencies != null && !dependencies.isEmpty();
    }
}
