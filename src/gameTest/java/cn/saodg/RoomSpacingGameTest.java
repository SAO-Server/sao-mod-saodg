package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.layout.*;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.CleanupJob;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("saodg_spacing")
@PrefixGameTestTemplate(false)
public final class RoomSpacingGameTest {
    /** Called by the full combat driver after real production placement, before any gate is opened. */
    static void verifyGenerated(GameTestHelper helper, InstanceService runtime, InstanceService.RuntimeRun run) {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        helper.assertTrue(run.record.regions.stream().allMatch(region -> region.stride() == 49), "New instances reserve 49-block cells");
        for (int index = 0; index < run.layout.links().size(); index++) {
            var link = run.layout.links().get(index); if (link.portal()) { continue; }
            BlockPos shared = null;
            for (int endpoint : new int[] {link.a(), link.b()}) {
                var room = run.layout.rooms().get(endpoint);
                var wall = RoomGeometry.port(Layout.port(room, endpoint == link.a() ? link.portA() : link.portB()));
                var base = StructurePlacer.origin(run.record.slot, room);
                var face = base.offset((wall.min().x() + wall.max().x()) / 2, wall.min().y(), (wall.min().z() + wall.max().z()) / 2);
                var middle = face.offset(wall.facing().dx, 0, wall.facing().dz);
                helper.assertTrue(level.getBlockState(face).isAir(), "Both original room faces must be open, without a second gate");
                helper.assertTrue(shared == null || shared.equals(middle), "Opposing ports must share exactly one central connector plane");
                shared = middle;
                helper.assertTrue(level.getBlockState(middle.below()).is(Blocks.STONE_BRICKS), "Central connector needs a solid floor");
                boolean locked = runtime.encounters().isLinkLocked(run, link);
                helper.assertTrue(locked ? level.getBlockState(middle).is(Blocks.COAL_BLOCK) : level.getBlockState(middle).isAir(),
                        "Only the central gap may contain the actual main-route coal gate");
            }
        }
        int internal = 0;
        for (var room : run.layout.rooms()) {
            var base = StructurePlacer.origin(run.record.slot, room);
            for (var cell : room.shape().cells()) {
                for (var facing : List.of(Facing.EAST, Facing.SOUTH)) {
                    if (!room.shape().cells().contains(cell.add(facing.dx, facing.dz))) { continue; }
                    var middle = facing.dx != 0 ? base.offset(cell.x() * 49 + 48, 2, cell.z() * 49 + 23)
                            : base.offset(cell.x() * 49 + 23, 2, cell.z() * 49 + 48);
                    helper.assertTrue(level.getBlockState(middle).isAir() && level.getBlockState(middle.below()).is(Blocks.STONE_BRICKS),
                            "Internal multi-cell seams must remain walkable and have no key door");
                    internal++;
                }
            }
        }
        helper.assertTrue(internal > 0, "The actual fixture must include a multi-cell room");
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void oldAndNewCleanupUseTheirSavedExtent(GameTestHelper helper) throws Exception {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        var cell = new Cell(5, 5);
        var oldRegion = new RunRecord.Region(0, cell, 8);
        var newRegion = new RunRecord.Region(0, cell, 8, false, 49);
        var oldBase = new BlockPos(16 * 1024 + 5 * 48, 64, 5 * 48);
        var newBase = new BlockPos(17 * 1024 + 5 * 49, 64, 5 * 49);
        var oldEdge = oldBase.offset(47, 1, 23); var oldOutside = oldEdge.east();
        var newEdge = newBase.offset(48, 1, 23); var newOutside = newEdge.east();
        for (var at : List.of(oldEdge, oldOutside, newEdge, newOutside)) {
            helper.assertTrue(level.getBlockState(at).isAir(), "Cleanup fixture requires a fresh isolated location");
            level.setBlock(at, Blocks.STONE_BRICKS.defaultBlockState(), 2);
        }
        var oldJob = new CleanupJob(level, UUID.randomUUID(), 16, List.of(oldRegion), entity -> false);
        var newJob = new CleanupJob(level, UUID.randomUUID(), 17, List.of(newRegion), entity -> false);
        boolean[] done = {false, false};
        helper.onEachTick(() -> {
            if (!done[0]) { done[0] = oldJob.tick(2048); }
            if (!done[1]) { done[1] = newJob.tick(2048); }
            if (!done[0] || !done[1]) { return; }
            oldJob.close(); newJob.close();
            helper.assertTrue(level.getBlockState(oldEdge).isAir() && level.getBlockState(newEdge).isAir(), "New gap blocks and legacy edge blocks must both clean");
            helper.assertTrue(level.getBlockState(oldOutside).is(Blocks.STONE_BRICKS) && level.getBlockState(newOutside).is(Blocks.STONE_BRICKS), "Cleanup must preserve blocks outside the saved extent");
            helper.assertTrue(oldJob.ticketCount() == 0 && newJob.ticketCount() == 0, "Both cleanup versions must release their tickets");
            level.setBlock(oldOutside, Blocks.AIR.defaultBlockState(), 2); level.setBlock(newOutside, Blocks.AIR.defaultBlockState(), 2);
            helper.succeed();
        });
    }

    @GameTest(template = "empty")
    public static void manifestsRetainStrideAndRejectCorruption(GameTestHelper helper) throws Exception {
        var snapshot = Saodg.CONTENT.snapshot(); var definition = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(0, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(UUID.randomUUID()), layout, snapshot, definition, "trial");
        var tag = record.save();
        helper.assertTrue(RunRecord.load(tag).regions.stream().allMatch(region -> region.stride() == 49), "New manifests must round-trip their physical stride");
        var legacy = tag.copy(); legacy.getList("regions", net.minecraft.nbt.Tag.TAG_COMPOUND).forEach(value -> ((CompoundTag) value).remove("stride"));
        helper.assertTrue(RunRecord.load(legacy).regions.stream().allMatch(region -> region.stride() == 48), "Missing stride means the legacy 48-block extent");
        for (int invalid : new int[] {0, 47, 50}) {
            var corrupt = tag.copy(); corrupt.getList("regions", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).putInt("stride", invalid);
            boolean rejected = false;
            try { RunRecord.load(corrupt); } catch (java.io.IOException expected) { rejected = true; }
            helper.assertTrue(rejected, "Unknown stride cannot select a guessed cleanup region");
        }
        var missing = tag.copy(); missing.getList("regions", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).remove("stride");
        var mixed = tag.copy(); mixed.getList("regions", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).putInt("stride", 48);
        var wrongType = tag.copy(); wrongType.getList("regions", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0).putString("stride", "49");
        for (var corrupt : List.of(missing, mixed, wrongType)) {
            boolean rejected = false;
            try { RunRecord.load(corrupt); } catch (java.io.IOException expected) { rejected = true; }
            helper.assertTrue(rejected, "Partly missing, mixed or mistyped stride cannot silently select another cleanup extent");
        }
        helper.succeed();
    }
}
