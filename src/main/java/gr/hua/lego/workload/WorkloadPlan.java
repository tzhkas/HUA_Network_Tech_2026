package gr.hua.lego.workload;

import java.util.Map;

public record WorkloadPlan(
        String setId,
        String name,
        int totalBags,
        int totalSteps,
        int totalPages,
        Map<String, ScenarioPlan> scenarios
) {
    public ScenarioPlan getScenario(int builderCount) {
        if (scenarios == null) return null;
        return scenarios.get(String.valueOf(builderCount));
    }
}
