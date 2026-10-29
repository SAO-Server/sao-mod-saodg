package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.layout.Cell;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.Point;
import cn.saodg.infrastructure.content.DungeonContent;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.CleanupJob;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.*;

/** Actual template placement and Forge collision/line-of-sight, in a private fixture area. */
@GameTestHolder("saodg_traversal")
@PrefixGameTestTemplate(false)
public final class RoomTraversalGameTest {
    private record Case(DungeonContent.Room definition, int rotation) {}
    @GameTest(template = "empty", batch = "room_traversal", timeoutTicks = 40000)
    public static void everyRegisteredTemplateRotationConnectsArrivalExitsSpawnsAndControls(GameTestHelper helper) {
        var runtime = InstanceService.require(helper.getLevel().getServer());
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        var cases = new ArrayList<Case>();
        runtime.content().rooms().values().stream().sorted(Comparator.comparing(DungeonContent.Room::id))
                .forEach(room -> room.rotations().forEach(rotation -> cases.add(new Case(room, rotation))));
        helper.assertTrue(cases.size() == 112, "The current 28-room catalog must provide all four template rotations");
        final int slot = 32; // Dedicated test dimension area; never a production instance or authoring slot.
        int[] index = {0}; StructurePlacer[] placer = {null}; CleanupJob[] cleanup = {null}; Layout.PlacedRoom[] placed = {null};
        UUID[] identity = {null};
        helper.onEachTick(() -> {
            try {
                if (index[0] == cases.size()) { helper.succeed(); return; }
                var selected = cases.get(index[0]); var definition = selected.definition();
                if (placer[0] == null) {
                    var shape = definition.shape().rotate(selected.rotation());
                    placed[0] = new Layout.PlacedRoom(0, definition.id(), definition.kind(), new Cell(0, 0), selected.rotation(), shape,
                            definition.ports().stream().map(port -> port.rotate(definition.shape(), selected.rotation(), 48)).toList());
                    identity[0] = UUID.randomUUID();
                    var layout = new Layout(0, runtime.content().hash(), List.of(placed[0]), List.of());
                    placer[0] = new StructurePlacer(level, identity[0], StructurePlacer.prepare(level, slot, layout, runtime.content())); return;
                }
                if (cleanup[0] == null) {
                    if (!placer[0].tick(8192)) { return; }
                    // Boss seals are deployed on intermission, not baked into the template.
                    for (Point seal : definition.bossSeals()) {
                        var at = StructurePlacer.world(slot, placed[0], definition, seal);
                        helper.assertTrue(level.getBlockState(at).isAir(), "The declared runtime seal position must be unobstructed before deployment");
                        level.setBlock(at, net.minecraft.world.level.block.Blocks.AMETHYST_BLOCK.defaultBlockState(), 2);
                    }
                    inspect(helper, level, slot, placed[0], definition);
                    var regions = placed[0].occupied().stream().map(cell -> new RunRecord.Region(0, cell, definition.height(), false, cn.saodg.domain.layout.RoomGeometry.CELL_STRIDE)).toList();
                    cleanup[0] = new CleanupJob(level, identity[0], slot, regions, entity -> false); return;
                }
                if (!cleanup[0].tick(8192)) { return; }
                placer[0].close(); cleanup[0].close();
                helper.assertTrue(placer[0].ticketCount() == 0 && cleanup[0].ticketCount() == 0, "Every geometry fixture releases both ticket owners");
                Saodg.LOGGER.info("SAODG traversal verified: room={}, rotation={}", definition.id(), selected.rotation() * 90);
                index[0]++; placer[0] = null; cleanup[0] = null;
            } catch (Exception error) {
                if (placer[0] != null) { placer[0].close(); } if (cleanup[0] != null) { cleanup[0].close(); }
                throw new GameTestAssertException("Actual template traversal " + cases.get(index[0]).definition().id() + " rotation=" + cases.get(index[0]).rotation() * 90 + ": " + error);
            }
        });
    }
    private static void inspect(GameTestHelper helper, net.minecraft.server.level.ServerLevel level, int slot, Layout.PlacedRoom room, DungeonContent.Room definition) {
        var arrival = StructurePlacer.world(slot, room, definition, definition.arrival());
        helper.assertTrue(standable(level, arrival), "Arrival must support an upright 0.6 by 1.8 block player body: " + arrival);
        var reached = new HashSet<BlockPos>(); var queue = new ArrayDeque<BlockPos>(); reached.add(arrival); queue.add(arrival);
        while (!queue.isEmpty()) {
            var current = queue.removeFirst();
            for (var facing : cn.saodg.domain.layout.Facing.values()) {
                var next = current.offset(facing.dx, 0, facing.dz);
                var base = StructurePlacer.origin(slot, room);
                var cell = new Cell(Math.floorDiv(next.getX() - base.getX(), cn.saodg.domain.layout.RoomGeometry.CELL_STRIDE), Math.floorDiv(next.getZ() - base.getZ(), cn.saodg.domain.layout.RoomGeometry.CELL_STRIDE));
                if (!room.shape().cells().contains(cell) || reached.contains(next) || !standable(level, next)) { continue; }
                reached.add(next); queue.add(next);
            }
        }
        for (Point spawn : definition.spawns()) {
            var at = StructurePlacer.world(slot, room, definition, spawn);
            helper.assertTrue(reached.contains(at), "Every registered spawn must be reachable on the room floor: " + spawn);
        }
        var base = StructurePlacer.origin(slot, room);
        for (var templatePort : room.ports()) {
            var port = cn.saodg.domain.layout.RoomGeometry.port(templatePort);
            var inner = base.offset((port.min().x() + port.max().x()) / 2 - port.facing().dx,
                    port.min().y(), (port.min().z() + port.max().z()) / 2 - port.facing().dz);
            helper.assertTrue(reached.contains(inner), "Arrival must reach the interior threshold of every declared exit: " + port.id());
        }
        var controls = new ArrayList<Point>(); controls.addAll(definition.secrets()); controls.addAll(definition.controls()); controls.addAll(definition.bossSeals());
        definition.secretScenes().forEach(scene -> controls.add(scene.clue()));
        if (definition.puzzleScene() != null) { controls.add(definition.puzzleScene().clue()); controls.add(definition.puzzleScene().reset()); }
        for (var control : controls) {
            var marker = StructurePlacer.world(slot, room, definition, control); boolean accessible = false;
            for (var floor : reached) {
                if (floor.distSqr(marker) > 36) { continue; }
                var eye = new Vec3(floor.getX() + .5, floor.getY() + 1.62, floor.getZ() + .5);
                var hit = level.clip(new ClipContext(eye, Vec3.atCenterOf(marker), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null));
                if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(marker)) { accessible = true; break; }
            }
            helper.assertTrue(accessible, "Every secret/clue/control needs a reachable stand position with unobstructed interaction: " + control);
        }
    }
    private static boolean standable(net.minecraft.server.level.ServerLevel level, BlockPos feet) {
        if (!level.getFluidState(feet).isEmpty() || !level.getFluidState(feet.above()).isEmpty()) { return false; }
        var floor = level.getBlockState(feet.below()).getCollisionShape(level, feet.below());
        return !floor.isEmpty() && floor.max(net.minecraft.core.Direction.Axis.Y) >= 1
                && level.noCollision(new AABB(feet.getX() + .2, feet.getY(), feet.getZ() + .2, feet.getX() + .8, feet.getY() + 1.8, feet.getZ() + .8));
    }
}
