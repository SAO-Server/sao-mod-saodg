package cn.saodg;

import cn.saodg.infrastructure.config.ReloadSafeFileConfig;
import cn.saodg.platform.forge.SaodgConfig;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.fml.config.ConfigTracker;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

@GameTestHolder("saodg_config")
@PrefixGameTestTemplate(false)
public final class ConfigReloadGameTest {
    @GameTest(template = "empty", batch = "config_file_reload", timeoutTicks = 40000)
    public static void externalEditRapidWritesAndRestorationSurviveRealFileWatcher(GameTestHelper helper) throws Exception {
        var config = ConfigTracker.INSTANCE.configSets().get(ModConfig.Type.SERVER).stream()
                .filter(value -> value.getSpec() == SaodgConfig.SPEC).findFirst().orElseThrow();
        var file = (CommentedFileConfig) config.getConfigData();
        var path = file.getNioPath();
        double previousSpacing = SaodgConfig.SPAWN_BODY_SPACING.get();
        boolean previousFloors = SaodgConfig.REQUIRE_SAO_FLOORS.get();
        double editedSpacing = previousSpacing == .85 ? .65 : .85;
        helper.assertTrue(guarded(), "Initial loading event must install the synchronization adapter");
        String before = Files.readString(path);
        var pattern = java.util.regex.Pattern.compile("(?m)^(\\s*bodySpacing\\s*=\\s*)[^\\r\\n]+$");
        var match = pattern.matcher(before);
        helper.assertTrue(match.find(), "Edit the actual existing server TOML, not an invented file");
        String edited = match.replaceFirst(result -> java.util.regex.Matcher.quoteReplacement(result.group(1) + editedSpacing));
        int[] stage = {0}; Object[] revision = {childConfig()}; boolean[] finished = {false};
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        long[] touchAfter = {Long.MAX_VALUE};
        Runnable restore = () -> {
            SaodgConfig.SPAWN_BODY_SPACING.set(previousSpacing);
            SaodgConfig.REQUIRE_SAO_FLOORS.set(previousFloors);
            SaodgConfig.SPEC.save();
        };
        helper.assertTrue(edited.getBytes(java.nio.charset.StandardCharsets.UTF_8).length == Files.size(path), "Use one in-place write without truncation");
        // NightConfig 3.6.4 ignores coalesced MODIFY events (count > 1).
        // A single same-size write tests the real watcher without a truncate/write event pair.
        Files.write(path, edited.getBytes(java.nio.charset.StandardCharsets.UTF_8), java.nio.file.StandardOpenOption.WRITE);
        helper.onEachTick(() -> {
            if (finished[0]) { return; }
            try {
                if (System.nanoTime() > deadline) { throw new IllegalStateException("actual config watcher timed out at stage " + stage[0]
                        + "; wrapperChanged=" + (childConfig() != revision[0]) + "; spacing=" + SaodgConfig.SPAWN_BODY_SPACING.get()
                        + "; rawSpacing=" + file.get("spawning.bodySpacing")); }
                if (childConfig() == revision[0]) {
                    if (stage[0] > 0 && System.nanoTime() >= touchAfter[0]) {
                        // Drain the autosave burst first, then request a single real filesystem event.
                        Files.write(path, Files.readAllBytes(path), java.nio.file.StandardOpenOption.WRITE);
                        touchAfter[0] = Long.MAX_VALUE;
                    }
                    return;
                }
                helper.assertTrue(guarded(), "Reloading must reinstall the adapter after Forge accepts the file config");
                if (stage[0] == 0) {
                    if (Math.abs(SaodgConfig.SPAWN_BODY_SPACING.get() - editedSpacing) > .00001) { return; }
                    revision[0] = childConfig();
                    for (int i = 0; i < 128; i++) { SaodgConfig.REQUIRE_SAO_FLOORS.set((i & 1) == 0); }
                    SaodgConfig.REQUIRE_SAO_FLOORS.set(previousFloors); SaodgConfig.SPEC.save();
                    stage[0] = 1; touchAfter[0] = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500);
                } else if (stage[0] == 1) {
                    helper.assertTrue(Math.abs(SaodgConfig.SPAWN_BODY_SPACING.get() - editedSpacing) < .00001
                            && SaodgConfig.REQUIRE_SAO_FLOORS.get() == previousFloors, "Concurrent reload must retain the external edit and final runtime write");
                    try (var readback = CommentedFileConfig.of(path)) {
                        readback.load();
                        helper.assertTrue(Math.abs((Double) readback.get("spawning.bodySpacing") - editedSpacing) < .00001
                                && ((Boolean) readback.get("difficulty.requireSaoFloors")) == previousFloors,
                                "The actual saved file must be complete and independently parseable");
                    }
                    revision[0] = childConfig(); restore.run(); stage[0] = 2; touchAfter[0] = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(500);
                } else {
                    helper.assertTrue(Math.abs(SaodgConfig.SPAWN_BODY_SPACING.get() - previousSpacing) < .00001
                            && SaodgConfig.REQUIRE_SAO_FLOORS.get() == previousFloors, "Restore must itself finish a real reload before the next batch");
                    finished[0] = true; helper.succeed();
                }
            } catch (Throwable error) {
                finished[0] = true;
                try { restore.run(); } catch (Throwable cleanup) { error.addSuppressed(cleanup); }
                helper.fail("Config watcher: " + error);
            }
        });
    }

    private static boolean guarded() throws Exception {
        return childConfig() instanceof ReloadSafeFileConfig;
    }

    private static Object childConfig() throws Exception {
        var field = net.minecraftforge.common.ForgeConfigSpec.class.getDeclaredField("childConfig");
        field.setAccessible(true);
        return field.get(SaodgConfig.SPEC);
    }
}
