package gr.hua.lego.workload;

public record LegoSetMetadata(
        String setId,
        String name,
        int totalBags,
        int totalSteps,
        int totalPages,
        String pdfFile,
        String plansFile
) {}
