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
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.*;

/** Actual template placement and Forge collision/line-of-sight, in a private fixture area. */
@GameTestHolder("saodg_traversal")
@PrefixGameTestTemplate(false)
public final class RoomTraversalGameTest {
    private record Case(DungeonContent.Room definition, int rotation) {}
    @GameTest(template = "empty", batch = "room_traversal", timeoutTicks = 120000)
    public static void everyRegisteredTemplateRotationConnectsArrivalExitsSpawnsAndControls(GameTestHelper helper) {
        traverse(helper, room -> true);
    }
    static void traverse(GameTestHelper helper, java.util.function.Predicate<DungeonContent.Room> included) {
        var runtime = InstanceService.require(helper.getLevel().getServer());
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        String from = System.getProperty("saodg.traversalFrom", "");
        helper.assertTrue(from.isEmpty() || runtime.content().rooms().containsKey(from) && included.test(runtime.content().rooms().get(from)),
                "Resume room must exist within this traversal scope");
        var definitions = runtime.content().rooms().values().stream().filter(included).filter(room -> from.isEmpty() || room.id().compareTo(from) >= 0)
                .sorted(Comparator.comparing(DungeonContent.Room::id)).toList();
        int rotationFilter = Integer.getInteger("saodg.traversalRotation", -1);
        helper.assertTrue(rotationFilter >= -1 && rotationFilter <= 3, "Rotation shard must be all or one of four quarter turns");
        var cases = new ArrayList<Case>();
        definitions.forEach(room -> room.rotations().stream().filter(rotation -> rotationFilter < 0 || rotation == rotationFilter)
                .forEach(rotation -> cases.add(new Case(room, rotation))));
        helper.assertTrue(!cases.isEmpty() && cases.size() == definitions.stream().mapToInt(room -> (int) room.rotations().stream()
                        .filter(rotation -> rotationFilter < 0 || rotation == rotationFilter).count()).sum(),
                "The traversal fixture must include every declared rotation in its stated scope");
        Saodg.LOGGER.info("SAODG traversal scope: from={}, rotation={}, rooms={}, cases={}", from, rotationFilter, definitions.size(), cases.size());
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
                            definition.ports().stream().map(port -> port.rotate(definition.shape(), selected.rotation(), definition.shape().cellSize())).toList());
                    identity[0] = UUID.randomUUID();
                    // This fixture validates authored exits, not graph-specific closed walls.
                    // Keep all original port targets below, but omit caps from the isolated
                    // template placement. DoorwayWallFillGameTest checks unused-port seals.
                    var templateRoom = new Layout.PlacedRoom(placed[0].index(), placed[0].definitionId(), placed[0].kind(),
                            placed[0].origin(), placed[0].rotation(), placed[0].shape(), List.of());
                    var layout = new Layout(0, runtime.content().hash(), List.of(templateRoom), List.of());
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
                    inspectWaveSpawns(helper, level, slot, placed[0], definition);
                    var regions = placed[0].occupied().stream().map(cell -> new RunRecord.Region(0, cell, definition.height(), false, definition.shape().stride(), definition.baseY())).toList();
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
        var base = StructurePlacer.origin(slot, room).offset(0, definition.baseY() - 64, 0);
        int width = room.shape().width() * room.shape().stride() - 1, depth = room.shape().depth() * room.shape().stride() - 1;
        var actual = new ArrayList<StructurePlacer.Write>();
        for (var p : BlockPos.betweenClosed(base, base.offset(width - 1, definition.height() - 1, depth - 1))) {
            var state = level.getBlockState(p);
            if (!state.isAir()) { actual.add(new StructurePlacer.Write(p.immutable(), state)); }
        }
        var space = new SelectedRoomsGameTest.Space(definition, room.shape(), actual, base);
        var arrival = StructurePlacer.world(slot, room, definition, definition.arrival()).subtract(base);
        var targets = new ArrayList<BlockPos>();
        for (Point spawn : definition.spawns()) { targets.add(StructurePlacer.world(slot, room, definition, spawn).subtract(base)); }
        if (definition.mathNpc() != null) { targets.add(StructurePlacer.world(slot, room, definition, definition.mathNpc()).subtract(base)); }
        for (var authored : room.ports()) {
            var port = cn.saodg.domain.layout.RoomGeometry.port(authored);
            var origin = StructurePlacer.origin(slot, room);
            targets.add(origin.offset((port.min().x() + port.max().x()) / 2 - port.facing().dx,
                    port.min().y(), (port.min().z() + port.max().z()) / 2 - port.facing().dz).subtract(base));
        }
        var controls = new ArrayList<Point>(); controls.addAll(definition.secrets()); controls.addAll(definition.controls()); controls.addAll(definition.bossSeals());
        definition.secretScenes().forEach(scene -> controls.add(scene.clue()));
        if (definition.puzzleScene() != null) { controls.add(definition.puzzleScene().clue()); controls.add(definition.puzzleScene().reset()); }
        var markers = controls.stream().map(p -> StructurePlacer.world(slot, room, definition, p).subtract(base)).toList();
        var errors = space.walk(arrival, targets, markers);
        helper.assertTrue(errors.isEmpty(), "Actual placed blocks must support swept half-step walking and visible control approaches: " + errors);
    }

    private static void inspectWaveSpawns(GameTestHelper helper, net.minecraft.server.level.ServerLevel level, int slot,
                                          Layout.PlacedRoom room, DungeonContent.Room definition) throws Exception {
        if (definition.encounter().isEmpty()) { return; }
        var encounter = InstanceService.require(level.getServer()).content().encounters().get(definition.encounter());
        int count = encounter.waves().stream().mapToInt(cn.saodg.domain.encounter.EncounterDefinition.Wave::count).max().orElseThrow();
        var roster = new ArrayList<>(cn.saodg.domain.encounter.RoomEnemyRoster.VANILLA);
        roster.addAll(cn.saodg.domain.encounter.RoomEnemyRoster.CONSTRUCTS);
        var origin = StructurePlacer.origin(slot, room);
        for (String type : roster) {
            var prepared = new ArrayList<net.minecraft.world.entity.Mob>(); var random = new Random(0x5A0D6L + room.rotation());
            for (int i = 0; i < count; i++) {
                var enemy = cn.saodg.platform.forge.RoomEnemyTypes.create(type, level);
                var anchors = new ArrayList<BlockPos>();
                for (int step = 0; step < definition.spawns().size(); step++) {
                    anchors.add(StructurePlacer.world(slot, room, definition, definition.spawns().get((i + step) % definition.spawns().size())));
                }
                var at = cn.saodg.platform.forge.RoomSpawnPlacement.choose(level, enemy, anchors, random,
                        p -> room.shape().cells().contains(new Cell(Math.floorDiv(p.getX() - origin.getX(), room.shape().stride()), Math.floorDiv(p.getZ() - origin.getZ(), room.shape().stride()))), prepared);
                helper.assertTrue(at.getY() >= definition.baseY() && at.getY() < definition.baseY() + definition.height(),
                        "Spawn search must stay inside the authored vertical extent");
                prepared.add(enemy);
            }
        }
    }
}
