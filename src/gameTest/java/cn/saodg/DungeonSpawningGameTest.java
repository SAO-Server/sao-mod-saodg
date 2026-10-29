package cn.saodg;

import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("saodg_spawn")
@PrefixGameTestTemplate(false)
public final class DungeonSpawningGameTest {
    @GameTest(template = "empty", timeoutTicks = 80)
    public static void realLevelTicksSuppressOnlyDungeonSpawningAfterVanillaDifficultyReset(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var ordinary = server.overworld().getChunkSource();
        var dungeon = server.getLevel(InstanceServiceDimension.KEY).getChunkSource();
        boolean oldEnemies = flag(ordinary, "spawnEnemies"), oldFriendlies = flag(ordinary, "spawnFriendlies");
        boolean oldRule = server.overworld().getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING);
        ordinary.setSpawnSettings(true, true); dungeon.setSpawnSettings(true, true);
        int[] phase = {0}; long[] next = {server.getTickCount() + 2L}; boolean[] done = {false};
        boolean[] resetOrdinary = new boolean[2];
        helper.onEachTick(() -> {
            if (done[0] || server.getTickCount() < next[0]) { return; }
            try {
                helper.assertTrue(!flag(dungeon, "spawnEnemies") && !flag(dungeon, "spawnFriendlies"), "Actual dungeon level tick must suppress both natural spawn categories");
                helper.assertTrue(server.overworld().getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING) == oldRule,
                        "Shared doMobSpawning must never be changed to control one instance dimension");
                if (phase[0]++ == 0) {
                    helper.assertTrue(flag(ordinary, "spawnEnemies") && flag(ordinary, "spawnFriendlies"), "Ordinary world flags must remain untouched");
                    server.setDifficulty(server.getWorldData().getDifficulty(), true);
                    resetOrdinary[0] = flag(ordinary, "spawnEnemies"); resetOrdinary[1] = flag(ordinary, "spawnFriendlies");
                    helper.assertTrue(flag(dungeon, "spawnEnemies") == resetOrdinary[0] && flag(dungeon, "spawnFriendlies") == resetOrdinary[1],
                            "Vanilla forced difficulty update must actually reset per-level spawn settings before the next tick");
                    next[0] = server.getTickCount() + 2L;
                } else {
                    helper.assertTrue(flag(ordinary, "spawnEnemies") == resetOrdinary[0] && flag(ordinary, "spawnFriendlies") == resetOrdinary[1],
                            "Subsequent dungeon suppression must preserve the ordinary world's vanilla reset settings");
                    done[0] = true; ordinary.setSpawnSettings(oldEnemies, oldFriendlies); helper.succeed();
                }
            } catch (Throwable error) {
                done[0] = true; ordinary.setSpawnSettings(oldEnemies, oldFriendlies); helper.fail("Spawn policy probe: " + error);
            }
        });
    }
    private static boolean flag(ServerChunkCache source, String name) throws Exception {
        var field = ServerChunkCache.class.getDeclaredField(name); field.setAccessible(true); return field.getBoolean(source);
    }
}
