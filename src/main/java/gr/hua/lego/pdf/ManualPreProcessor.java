package gr.hua.lego.pdf;

import gr.hua.lego.workload.ScenarioPlan;
import gr.hua.lego.workload.SlotPlan;
import gr.hua.lego.workload.WorkloadPlan;
import gr.hua.lego.workload.WorkloadRepository;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Pre-processes and pre-slices instruction manuals for all possible player count scenarios
 * (1 to 5 players) BEFORE the game starts.
 *
 * This guarantees zero runtime CPU overhead, zero PDF parsing lag, and instant streaming
 * during the live classroom demo when multiple clients connect concurrently.
 */
public class ManualPreProcessor {

    private final Path dataDir;
    private final Path preprocessedDir;
    private final WorkloadRepository repository;

    public ManualPreProcessor(Path dataDir) {
        this.dataDir = dataDir;
        this.preprocessedDir = dataDir.resolve("preprocessed");
        this.repository = new WorkloadRepository(dataDir);
    }

    /**
     * Executes the offline pre-processing pipeline for all available LEGO sets and scenarios.
     */
    public void preProcessAll() throws IOException {
        System.out.println("==================================================");
        System.out.println("  LEGOSYNC Offline Manual Pre-Processing Pipeline ");
        System.out.println("==================================================");
        Files.createDirectories(preprocessedDir);

        for (var setMeta : repository.getAvailableSets()) {
            String setId = setMeta.setId();
            System.out.println("\n[SET] Processing Set: " + setMeta.name() + " (" + setId + ")");
            WorkloadPlan plan = repository.getPlan(setId);
            if (plan == null) {
                System.err.println("  [WARN] No workload plan found for set " + setId);
                continue;
            }

            Path setOutputDir = preprocessedDir.resolve(setId);
            Files.createDirectories(setOutputDir);

            Path masterPdf = repository.getMasterPdfPath(setId);
            boolean hasMasterPdf = Files.exists(masterPdf);
            System.out.println("  Master manual source: " + (hasMasterPdf ? masterPdf.toAbsolutePath() : "(synthesized fallback)"));

            Map<String, ScenarioPlan> scenarios = plan.scenarios();
            if (scenarios == null) continue;

            try (org.apache.pdfbox.pdmodel.PDDocument sourceDoc = hasMasterPdf
                    ? org.apache.pdfbox.Loader.loadPDF(masterPdf.toFile())
                    : null) {
                for (int players = 1; players <= 5; players++) {
                    ScenarioPlan scenario = scenarios.get(String.valueOf(players));
                    if (scenario == null) continue;

                    System.out.printf("  --> Generating pre-sliced manuals for scenario: %d Players ('%s')%n",
                            players, scenario.description());

                    for (SlotPlan slot : scenario.slots()) {
                        String fileName = String.format("%dp_slot%d.pdf", players, slot.slot());
                        Path outputFile = setOutputDir.resolve(fileName);

                        String titleInfo = String.format("Set %s: %s | Player %d/%d (%s) | Steps %d-%d",
                                setId, setMeta.name(), slot.slot(), players, slot.role(), slot.startStep(), slot.endStep());

                        byte[] slicedBytes = sourceDoc != null
                                ? PdfManualSlicer.slicePages(sourceDoc, slot.startPage(), slot.endPage())
                                : PdfManualSlicer.generateMockManual(slot.startPage(), slot.endPage(), titleInfo);

                        Files.write(outputFile, slicedBytes);
                        System.out.printf("      [SAVED] %s (Pages %d-%d, %d bytes)%n",
                                fileName, slot.startPage(), slot.endPage(), slicedBytes.length);
                    }
                }
            }
        }
        System.out.println("\n[SUCCESS] Pre-processing complete. All sub-manuals pre-saved in: " + preprocessedDir.toAbsolutePath());
    }

    public static void main(String[] args) {
        Path dataPath = args.length > 0 ? Path.of(args[0]) : Path.of("data");
        ManualPreProcessor preProcessor = new ManualPreProcessor(dataPath);
        try {
            preProcessor.preProcessAll();
        } catch (IOException e) {
            System.err.println("Pre-processing failed: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }
}
