package gr.hua.lego.workload;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.io.Reader;
import java.lang.reflect.Type;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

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
        File setsFile = dataDir.resolve("sets.json").toFile();
        if (setsFile.exists()) {
            try (Reader reader = new FileReader(setsFile)) {
                Type listType = new TypeToken<List<LegoSetMetadata>>() {}.getType();
                List<LegoSetMetadata> loaded = gson.fromJson(reader, listType);
                if (loaded != null) {
                    sets.addAll(loaded);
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

    public Path getDataDir() {
        return dataDir;
    }
}
