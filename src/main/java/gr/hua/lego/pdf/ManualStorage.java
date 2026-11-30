package gr.hua.lego.pdf;

import gr.hua.lego.workload.ScenarioPlan;
import gr.hua.lego.workload.SlotPlan;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Storage & Slicing manager for instruction manuals.
 * Supports both pre-sliced caching and dynamic on-the-fly slicing from the master PDF.
 */
public class ManualStorage {

    private final Path dataDir;
    private final Path cacheDir;
    private final Map<String, byte[]> memoryCache = new ConcurrentHashMap<>();

    public ManualStorage(Path dataDir) {
        this.dataDir = dataDir;
        this.cacheDir = dataDir.resolve("preprocessed");
    }

    /**
     * Retrieves the sub-manual for a specific scenario and slot.
     */
    public byte[] getManual(String setId, int builderCount, int slot, int startPage, int endPage, String role) throws IOException {
        String cacheKey = String.format("%s_%dp_slot%d", setId, builderCount, slot);
        byte[] cached = memoryCache.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        // Check if pre-cached on disk
        String fileName = String.format("%dp_slot%d.pdf", builderCount, slot);
        Path cachedFile = cacheDir.resolve(setId).resolve(fileName);
        if (Files.exists(cachedFile)) {
            byte[] bytes = Files.readAllBytes(cachedFile);
            memoryCache.put(cacheKey, bytes);
            return bytes;
        }

        // On-the-fly slicing from master PDF in sets directory (e.g. data/sets/10334/10334.pdf) or fallback
        Path masterPdf = dataDir.resolve("sets").resolve(setId).resolve(setId + ".pdf");
        if (!Files.exists(masterPdf)) {
            masterPdf = dataDir.resolve(setId + ".pdf");
        }
        String titleInfo = String.format("Set %s | Builder Slot %d/%d (%s)", setId, slot, builderCount, role);

        byte[] slicedBytes = PdfManualSlicer.slicePages(masterPdf, startPage, endPage, titleInfo);

        // Cache in memory for subsequent requests
        memoryCache.put(cacheKey, slicedBytes);

        // Persist to disk cache
        try {
            Files.createDirectories(cachedFile.getParent());
            Files.write(cachedFile, slicedBytes);
        } catch (IOException ignored) {}

        return slicedBytes;
    }

    public byte[] getPreprocessedManual(String setId, int builderCount, int slot, int startPage, int endPage, String role) throws IOException {
        return getManual(setId, builderCount, slot, startPage, endPage, role);
    }

    public void warmupRoomManuals(String setId, int builderCount, ScenarioPlan scenarioPlan) {
        if (scenarioPlan == null || scenarioPlan.slots() == null) return;

        for (SlotPlan slot : scenarioPlan.slots()) {
            try {
                getManual(setId, builderCount, slot.slot(), slot.startPage(), slot.endPage(), slot.role());
            } catch (IOException e) {
                System.err.printf("[ManualStorage] Failed to warm up manual for Set %s Slot %d: %s%n",
                        setId, slot.slot(), e.getMessage());
            }
        }
    }

    public boolean isPreprocessed(String setId, int builderCount, int slot) {
        String cacheKey = String.format("%s_%dp_slot%d", setId, builderCount, slot);
        if (memoryCache.containsKey(cacheKey)) return true;
        String fileName = String.format("%dp_slot%d.pdf", builderCount, slot);
        return Files.exists(cacheDir.resolve(setId).resolve(fileName));
    }
}
