package cn.saodg.packtest;

import cn.saodg.application.InstanceService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Remaining ice stages, sequential native casts and unmodified real cooldowns. */
final class NativeIceMatrixProbe {
    final Map<String, Object> report = new LinkedHashMap<>();
    private final List<Map<String, Object>> cases = new ArrayList<>();
    private final NativeIceCastProbe[] probes = {
            new NativeIceCastProbe(1, false), new NativeIceCastProbe(2, false),
            new NativeIceCastProbe(3, false), new NativeIceCastProbe(3, true)
    };
    private int index;

    NativeIceMatrixProbe() {
        report.put("cases", cases);
        report.put("scope", "native_rain_cage_normal_and_full_resource_finisher_with_seeded_new_actors_and_temporary_target_health_not_remote_clients");
    }

    boolean tick(InstanceService runtime, NativeTrialProbe own, NativeTrialProbe other) throws Exception {
        if (index == probes.length) { return true; }
        var probe = probes[index];
        if (cases.size() == index) { cases.add(probe.report); }
        if (probe.tick(runtime, own, other)) {
            index++; report.put("completed_cases", index);
            var file = java.nio.file.Path.of("native-ice-matrix-case-" + own.actors.get(0).player().getUUID() + "-" + index + ".json");
            java.nio.file.Files.writeString(file, new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(probe.report), java.nio.file.StandardOpenOption.CREATE_NEW);
        }
        return index == probes.length;
    }

    void close() { if (index < probes.length) { probes[index].close(); } }
}
