package cn.saodg.application;

import cn.saodg.platform.forge.SaodgConfig;
import net.minecraftforge.fml.ModList;

import java.util.ArrayList;
import java.util.List;

/** Detection is diagnostic only: adapters must verify capabilities before admission. */
public final class CompatibilityService {
    public static List<String> detectedMods() {
        return ModList.get().getMods().stream()
                .map(mod -> mod.getModId() + "@" + mod.getVersion())
                .sorted().toList();
    }

    public static List<String> admissionBlockers() {
        return admissionBlockers(SaodgConfig.PRESET.get());
    }

    public static List<String> admissionBlockers(SaodgConfig.Preset preset) {
        List<String> blockers = new ArrayList<>();
        blockers.add("saodg.status.blocker.engine");
        if (preset == SaodgConfig.Preset.SAO_SERVER) {
            blockers.add("saodg.status.blocker.sao_profile");
            blockers.add("saodg.status.blocker.sao_downed");
            blockers.add("saodg.status.blocker.sao_party");
            blockers.add("saodg.status.blocker.pack_wallet");
            blockers.add("saodg.status.blocker.death_assets");
        }
        return List.copyOf(blockers);
    }

    private CompatibilityService() {}
}
