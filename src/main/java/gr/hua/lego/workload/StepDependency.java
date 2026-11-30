package gr.hua.lego.workload;

public record StepDependency(
        int dependsOnSlot,
        int dependsOnStep,
        int unlocksAtStep,
        String instructionMessage
) {}
