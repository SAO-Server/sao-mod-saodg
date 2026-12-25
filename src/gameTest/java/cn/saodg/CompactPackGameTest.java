package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.PreparedPlanCache;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.util.List;
import java.util.UUID;

/** Opt-in fixture installed by tools/verification/compact_fixture.py. */
@GameTestHolder("saodg_compact")
@PrefixGameTestTemplate(false)
public final class CompactPackGameTest {
    @GameTest(template = "empty", batch = "compact_geometry", timeoutTicks = 12000)
    public static void compactGeometry(GameTestHelper helper) {
        SelectedRoomsGameTest.verifyRooms(helper, room -> room.shape().cellSize() == 32);
    }

    @GameTest(template = "empty", batch = "compact_map")
    public static void compactMap(GameTestHelper helper) throws Exception {
        MapProjectionGameTest.checkProjection(helper, "saodg:compact_fixture", 33);
    }

    @GameTest(template = "empty", batch = "compact_walk", timeoutTicks = 12000)
    public static void compactWalk(GameTestHelper helper) {
        RoomTraversalGameTest.traverse(helper, room -> room.shape().cellSize() == 32);
    }

    @GameTest(template = "empty")
    public static void compactPackRoundTrip(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var snapshot = InstanceService.require(level.getServer()).content();
        var dungeon = snapshot.dungeons().get("saodg:compact_fixture");
        helper.assertTrue(dungeon != null && snapshot.dungeons().containsKey("saodg:ruins_01"), "both dungeon sizes loaded");
        var layout = new LayoutGenerator().generate(42, snapshot.hash(), dungeon.sequences().get("trial"), snapshot.pool(dungeon));
        var record = new RunRecord(UUID.randomUUID(), 1, List.of(UUID.randomUUID()), layout, snapshot, dungeon, "trial");
        var restored = RunRecord.load(record.save());
        helper.assertTrue(restored.regions.stream().allMatch(r -> r.stride() == 33), "compact journal");
        var writes = StructurePlacer.prepare(level, 0, layout, snapshot);
        var dir = Files.createTempDirectory("saodg-compact");
        try {
            new PreparedPlanCache(dir).add(level, dungeon.id(), "trial", new PreparedPlanCache.Plan(layout, writes));
            var cached = new PreparedPlanCache(dir).take(level, snapshot, dungeon.id(), "trial");
            helper.assertTrue(cached != null && cached.layout().equals(layout), "cached compact geometry and ports");
        } finally {
            Files.deleteIfExists(dir.resolve("plan_0.nbt"));
            Files.delete(dir);
        }
        helper.succeed();
    }
}
