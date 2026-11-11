package cn.saodg.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Which SAO palette SAODG's windows and HUD use. With the SAO interface pack edition installed, SAODG follows that
 * pack's window theme by reading its client preferences file read-only (theme=light|dark|auto; Auto follows the world
 * clock and caves with the pack's thresholds). The local theme override works without the pack; its default stays Dark. No class of the pack is referenced.
 */
public final class SaodgTheme {
    /** The pack edition's mod id: sao_interface_packui in the release jars, sao in older builds. */
    private static final String[] PACK_MODS = {"sao_interface_packui", "sao"};
    private static final String PREFS = "sao-interface-packui.properties";
    /** The pack's Auto cave thresholds (sky light at the eyes); the clock thresholds are in SaoPalette.clockDark. */
    static final int CAVE_IN = 0, CAVE_OUT = 3;
    private static long checkedAt = Long.MIN_VALUE, modified = Long.MIN_VALUE;
    private static boolean present;
    private static String mode = "dark";
    private static boolean autoDark = true;
    private static boolean stillMotion;

    /** The pack's 窗口动效 set to off (motionStyle=off) or 动效幅度 0: SAODG plays its animations as short fades. */
    public static boolean reducedMotion() { refresh(); return present && stillMotion; }

    private SaodgTheme() {}

    public static SaoPalette palette() { return SaoPalette.of(dark()); }

    public static boolean dark() {
        refresh();
        String local = cn.saodg.client.ClientOptions.THEME.get();
        if (local.equals("light")) { return false; }
        if (local.equals("dark")) { return true; }
        if (local.equals("auto")) { return auto(); }
        if (!present) { return true; }
        return switch (mode) { case "light" -> false; case "dark" -> true; default -> auto(); };
    }

    /** At most one look per second; the first look always runs (now - MIN_VALUE would overflow negative). */
    static boolean due(long checkedAt, long now) { return checkedAt == Long.MIN_VALUE || now - checkedAt >= 1000; }

    private static void refresh() {
        long now = System.currentTimeMillis(); if (!due(checkedAt, now)) { return; } checkedAt = now;
        try {
            present = false;
            for (String id : PACK_MODS) {
                var file = ModList.get().getModFileById(id);
                if (file != null && Files.exists(file.getFile().findResource("cn", "saomod", "saoui", "forge", "packui", "PackPrefs.class"))) { present = true; break; }
            }
            if (!present) { return; }
            Path prefs = FMLPaths.CONFIGDIR.get().resolve(PREFS);
            long stamp = Files.exists(prefs) ? Files.getLastModifiedTime(prefs).toMillis() : -1;
            if (stamp == modified) { return; } modified = stamp;
            var properties = new Properties();
            if (stamp >= 0) { try (var in = Files.newInputStream(prefs)) { properties.load(in); } }
            String value = properties.getProperty("theme", "auto").trim();
            mode = value.equals("light") || value.equals("dark") ? value : "auto";
            String motion = properties.getProperty("motionStyle", "").trim(), amount = properties.getProperty("motionAmount", "100").trim();
            stillMotion = motion.equals("off") || amount.equals("0");
        } catch (Exception | LinkageError ignored) { present = false; }
    }

    private static boolean auto() {
        var minecraft = Minecraft.getInstance(); var level = minecraft.level; var player = minecraft.player;
        if (level == null || player == null) { return autoDark; }
        if (!level.dimensionType().hasSkyLight()) { autoDark = true; return true; }
        boolean night = clockDark(autoDark, level.getDayTime());
        int sky = level.getBrightness(LightLayer.SKY, BlockPos.containing(player.getEyePosition()));
        boolean cave = autoDark ? sky < CAVE_OUT : sky <= CAVE_IN;
        autoDark = night || cave; return autoDark;
    }

    /** Hysteresis on the day clock, so the theme never flickers at the threshold. */
    public static boolean clockDark(boolean dark, long time) { return SaoPalette.clockDark(dark, time); }
}
