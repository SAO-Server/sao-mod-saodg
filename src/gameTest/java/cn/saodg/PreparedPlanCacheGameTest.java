package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.platform.forge.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.*;
import java.nio.file.Files;
import java.util.List;

@GameTestHolder("saodg_blueprints")
@PrefixGameTestTemplate(false)
public final class PreparedPlanCacheGameTest {
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void threePersistentPlansOwnNoWorldAndShiftOnlyWhenAssigned(GameTestHelper helper) throws Exception {
        var runtime = InstanceService.require(helper.getLevel().getServer()); var snapshot = runtime.content();
        var definition = snapshot.dungeons().get("saodg:ruins_01");
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        var directory = Files.createTempDirectory("saodg-blueprint-test"); var cache = new PreparedPlanCache(directory);
        var pos = new BlockPos(125, 66, 125); var before = level.getBlockState(pos);
        for (int i = 0; i < 4; i++) {
            var layout = new LayoutGenerator().generate(12 + i, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
            cache.add(level, definition.id(), "trial", new PreparedPlanCache.Plan(layout, List.of(
                    new StructurePlacer.Write(pos, Blocks.STONE.defaultBlockState()),
                    new StructurePlacer.Write(pos, Blocks.COAL_BLOCK.defaultBlockState()),
                    new StructurePlacer.Write(pos.above(), Blocks.AIR.defaultBlockState()))));
        }
        helper.assertTrue(cache.count(snapshot.hash(), definition.id(), "trial") == 3, "Persistent queue is capped at three");
        var restarted = new PreparedPlanCache(directory);
        helper.assertTrue(restarted.restoredDifficulty(snapshot.hash(), definition.id()).equals("trial") && restarted.count(snapshot.hash(), definition.id(), "trial") == 3, "New service reads three plans from disk");
        var peek = restarted.peek(level, snapshot, definition.id(), "trial");
        helper.assertTrue(peek.layout().seed() == 12 && peek.writes().size() == 2
                && peek.writes().get(0).state().is(Blocks.COAL_BLOCK) && peek.writes().get(1).state().isAir(), "Layout, final seals and inspection air survive reload");
        helper.assertTrue(peek.groupedUnique(), "New on-disk cache is a validated section-grouped executable plan");
        try (var prepared = peek.placer(level, java.util.UUID.randomUUID(), 2)) {
            helper.assertTrue(prepared.inspectionCount() == 2 && prepared.remaining() == 1, "Compacted cache path retains air inspections and final writes");
        }
        helper.assertTrue(peek.atSlot(2).get(0).position().equals(pos.offset(2048, 0, 0)), "Assignment translates to the leased slot");
        helper.assertTrue(level.getBlockState(pos).equals(before) && restarted.count(snapshot.hash(), definition.id(), "trial") == 3,
                "Peeking for the one physical standby does not consume its blueprint or change the world");
        helper.assertTrue(restarted.take(level, snapshot, definition.id(), "trial").layout().equals(peek.layout())
                && restarted.count(snapshot.hash(), definition.id(), "trial") == 2, "Actual start consumes exactly one persisted plan");
        helper.assertTrue(new PreparedPlanCache(directory).count(snapshot.hash(), definition.id(), "trial") == 2, "Consumption survives restart");
        helper.assertTrue(restarted.count("different-content-hash", definition.id(), "trial") == 0, "Changed content invalidates cached geometry");
        for (int i = 0; i < 3; i++) { Files.deleteIfExists(directory.resolve("plan_" + i + ".nbt")); }
        Files.delete(directory); helper.succeed();
    }
}
