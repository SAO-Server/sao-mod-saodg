package cn.saodg.domain.layout;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Small repeatable real-content benchmark. Reports timings; never asserts machine-dependent speed. */
class LayoutGenerationBenchmarkTest {
    @Test void actualContentBenchmarkAndSeedFingerprints() throws Exception {
        var data = Path.of("src/main/resources/data/saodg");
        var dungeon = JsonParser.parseString(Files.readString(data.resolve("dungeons/ruins_01.json"))).getAsJsonObject();
        var loader = ArenaLayoutTest.class.getDeclaredMethod("pool", JsonObject.class); loader.setAccessible(true);
        @SuppressWarnings("unchecked") var pool = (List<LayoutGenerator.Template>) loader.invoke(null, dungeon);
        var report = new JsonObject(); var gson = new Gson();
        Object baseline = null; java.lang.reflect.Method baselineGenerate = null;
        try {
            var type = Class.forName("cn.saodg.domain.layout.BaselineLayoutGenerator"); baseline = type.getConstructor().newInstance();
            baselineGenerate = type.getMethod("generate", long.class, String.class, List.class, List.class);
        } catch (ClassNotFoundException absent) { /* Optional local before/after comparison. */ }
        for (var entry : dungeon.getAsJsonObject("difficulties").entrySet()) {
            var sequence = new ArrayList<Layout.Kind>();
            entry.getValue().getAsJsonObject().getAsJsonArray("sequence").forEach(v -> sequence.add(Layout.Kind.valueOf(v.getAsString().toUpperCase(Locale.ROOT))));
            var durations = new ArrayList<Double>(); var oldDurations = new ArrayList<Double>(); var fingerprints = new JsonArray();
            for (int seed = 0; seed < 16; seed++) {
                long start = System.nanoTime(); var layout = new LayoutGenerator().generate(seed, "benchmark", sequence, pool);
                durations.add((System.nanoTime() - start) / 1_000_000.0); layout.validate(6);
                if (baseline != null) {
                    long oldStart = System.nanoTime(); var old = baselineGenerate.invoke(baseline, (long) seed, "benchmark", sequence, pool);
                    oldDurations.add((System.nanoTime() - oldStart) / 1_000_000.0);
                    assertEquals(old, layout, "Geometry caching preserves the original layout for every measured seed");
                }
                fingerprints.add(cn.saodg.domain.reward.RewardPayload.sha256(gson.toJson(layout)));
                if (seed == 3) { var reversed = new ArrayList<>(pool); Collections.reverse(reversed); assertEquals(layout, new LayoutGenerator().generate(seed, "benchmark", sequence, reversed)); }
            }
            Collections.sort(durations); var tier = new JsonObject(); tier.addProperty("mean_ms", durations.stream().mapToDouble(Double::doubleValue).average().orElseThrow());
            tier.addProperty("p95_ms", durations.get(15)); tier.add("fingerprints", fingerprints);
            if (!oldDurations.isEmpty()) { Collections.sort(oldDurations); tier.addProperty("baseline_mean_ms", oldDurations.stream().mapToDouble(Double::doubleValue).average().orElseThrow()); tier.addProperty("baseline_p95_ms", oldDurations.get(15)); }
            report.add(entry.getKey(), tier);
        }
        var target = Path.of("build/reports/layout_generation_benchmark.json"); Files.createDirectories(target.getParent());
        Files.writeString(target, new GsonBuilder().setPrettyPrinting().create().toJson(report));
    }
}
