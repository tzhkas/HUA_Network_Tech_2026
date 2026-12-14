package gr.hua.lego.workload;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.io.Reader;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Repository for Lego set metadata and per-builder AI workload scenarios.
 * Supports:
 * 1. Dedicated set directories: data/sets/<setId>/
 *    - set.json (metadata)
 *    - 1.json, 2.json, 3.json, 4.json, 5.json (individual scenarios)
 *    - <setId>.pdf (master instruction manual)
 * 2. Monolithic plan fallback: data/<setId>_plans.json
 */
public class WorkloadRepository {

    private final Path dataDir;
    private final Gson gson = new Gson();
    private final Map<String, WorkloadPlan> planCache = new ConcurrentHashMap<>();
    private final List<LegoSetMetadata> sets = new ArrayList<>();

    public WorkloadRepository(Path dataDir) {
        this.dataDir = dataDir;
        refreshSets();
    }

    public synchronized void loadAvailableSets() {
        refreshSets();
    }

    private void refreshSets() {
        sets.clear();

        // 1. Scan dedicated set directories: data/sets/<setId>/set.json
        Path setsDir = dataDir.resolve("sets");
        if (Files.isDirectory(setsDir)) {
            File[] setFolders = setsDir.toFile().listFiles(File::isDirectory);
            if (setFolders != null) {
                for (File folder : setFolders) {
                    File setJson = new File(folder, "set.json");
                    if (!setJson.exists()) {
                        setJson = new File(folder, "metadata.json");
                    }
                    if (setJson.exists()) {
                        try (Reader reader = new FileReader(setJson)) {
                            LegoSetMetadata meta = gson.fromJson(reader, LegoSetMetadata.class);
                            if (meta != null && sets.stream().noneMatch(s -> s.setId().equalsIgnoreCase(meta.setId()))) {
                                sets.add(meta);
                            }
                        } catch (IOException e) {
                            System.err.println("Failed to read " + setJson + ": " + e.getMessage());
                        }
                    }
                }
            }
        }

        // 2. Backwards-compatibility: data/sets.json
        File setsFile = dataDir.resolve("sets.json").toFile();
        if (setsFile.exists()) {
            try (Reader reader = new FileReader(setsFile)) {
                Type listType = new TypeToken<List<LegoSetMetadata>>() {}.getType();
                List<LegoSetMetadata> loaded = gson.fromJson(reader, listType);
                if (loaded != null) {
                    for (LegoSetMetadata meta : loaded) {
                        if (sets.stream().noneMatch(s -> s.setId().equalsIgnoreCase(meta.setId()))) {
                            sets.add(meta);
                        }
                    }
                }
            } catch (IOException e) {
                System.err.println("Failed to load sets.json: " + e.getMessage());
            }
        }
    }

    public List<LegoSetMetadata> getAvailableSets() {
        return Collections.unmodifiableList(sets);
    }

    public LegoSetMetadata getSet(String setId) {
        return sets.stream()
                .filter(s -> s.setId().equalsIgnoreCase(setId))
                .findFirst()
                .orElse(null);
    }

    public WorkloadPlan getPlan(String setId) {
        return planCache.computeIfAbsent(setId, id -> {
            LegoSetMetadata meta = getSet(id);

            // 1. Try loading separate 1..5 json files from data/sets/<setId>/
            Path setFolder = dataDir.resolve("sets").resolve(id);
            if (Files.isDirectory(setFolder)) {
                Map<String, ScenarioPlan> scenarios = new HashMap<>();
                for (int n = 1; n <= 5; n++) {
                    File scenarioFile = findScenarioFile(setFolder.toFile(), n);
                    if (scenarioFile != null && scenarioFile.exists()) {
                        try (Reader reader = new FileReader(scenarioFile)) {
                            ScenarioPlan scenario = gson.fromJson(reader, ScenarioPlan.class);
                            if (scenario != null) {
                                scenarios.put(String.valueOf(n), scenario);
                            }
                        } catch (IOException e) {
                            System.err.printf("Failed to load scenario %d for set %s: %s%n", n, id, e.getMessage());
                        }
                    }
                }

                if (!scenarios.isEmpty()) {
                    String name = meta != null ? meta.name() : id;
                    int bags = meta != null ? meta.totalBags() : 0;
                    int steps = meta != null ? meta.totalSteps() : 0;
                    int pages = meta != null ? meta.totalPages() : 0;
                    return new WorkloadPlan(id, name, bags, steps, pages, scenarios);
                }
            }

            // 2. Fallback to monolithic plan file: data/<setId>_plans.json
            String fileName = (meta != null && meta.plansFile() != null) ? meta.plansFile() : (id + "_plans.json");
            File planFile = dataDir.resolve(fileName).toFile();
            if (!planFile.exists()) {
                return null;
            }
            try (Reader reader = new FileReader(planFile)) {
                return gson.fromJson(reader, WorkloadPlan.class);
            } catch (IOException e) {
                System.err.println("Failed to load plan for set " + id + ": " + e.getMessage());
                return null;
            }
        });
    }

    private File findScenarioFile(File folder, int builderCount) {
        String[] candidates = {
                builderCount + ".json",
                builderCount + "_builders.json",
                builderCount + "_players.json",
                "plan_" + builderCount + ".json",
                "scenario_" + builderCount + ".json"
        };
        for (String c : candidates) {
            File f = new File(folder, c);
            if (f.exists()) return f;
        }
        return null;
    }

    public Path getMasterPdfPath(String setId) {
        LegoSetMetadata meta = getSet(setId);
        String pdfName = (meta != null && meta.pdfFile() != null) ? meta.pdfFile() : (setId + ".pdf");

        // 1. data/sets/<setId>/<pdfName>
        Path inSetFolder = dataDir.resolve("sets").resolve(setId).resolve(pdfName);
        if (Files.exists(inSetFolder)) return inSetFolder;

        // 2. data/sets/<setId>/manual.pdf
        Path genericInSetFolder = dataDir.resolve("sets").resolve(setId).resolve("manual.pdf");
        if (Files.exists(genericInSetFolder)) return genericInSetFolder;

        // 3. data/<pdfName>
        Path inDataDir = dataDir.resolve(pdfName);
        if (Files.exists(inDataDir)) return inDataDir;

        return inSetFolder; // default path where user can drop it
    }

    public Path getDataDir() {
        return dataDir;
    }
}
