package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.encounter.EncounterBalance;
import cn.saodg.domain.layout.*;
import cn.saodg.platform.forge.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import java.util.*;

@GameTestHolder("saodg_population")
@PrefixGameTestTemplate(false)
public final class RoomPopulationGameTest {
    @GameTest(template = "empty", timeoutTicks = 16000)
    public static void everyProductionCombatRoomFitsDistributedPopulationWithElevatedArchers(GameTestHelper helper) {
        var server = helper.getLevel().getServer(); var content = InstanceService.require(server).content();
        var level = server.getLevel(InstanceServiceDimension.KEY);
        var rooms = content.rooms().values().stream().filter(room -> !room.encounter().isEmpty())
                .sorted(Comparator.comparing(cn.saodg.infrastructure.content.DungeonContent.Room::id)).toList();
        helper.assertTrue(!rooms.isEmpty() && content.dungeons().containsKey("saodg:ruins_01"), "Production catalog must load before any population assertions");
        int[] cursor = {0}; boolean[] finished = {false};
        helper.onEachTick(() -> {
            if (finished[0]) { return; }
            if (cursor[0] == rooms.size()) { finished[0] = true; helper.succeed(); return; }
            var definition = rooms.get(cursor[0]); int slot = 40 + cursor[0]++;
            try {
                var placed = new Layout.PlacedRoom(0, definition.id(), definition.kind(), new Cell(1, 1), 0, definition.shape(), definition.ports());
                var layout = new Layout(1, content.hash(), List.of(placed), List.of());
                // Fresh isolated fixture coordinates. Explicit air is already supplied by the void dimension.
                for (var write : StructurePlacer.prepare(level, slot, layout, content)) {
                    if (!write.state().isAir()) { level.setBlock(write.position(), write.state(), 2 | 16); }
                }
                var survey = RoomSpawnPlacement.survey(level, slot, placed, definition);
                var possible = survey.stream().map(s -> new Cell(s.cellX(), s.cellZ())).collect(java.util.stream.Collectors.toSet());
                helper.assertTrue(possible.equals(definition.shape().cells()), "All occupied cells need safe candidate floors: " + definition.id() + " found=" + possible);
                var positions = new ArrayList<RoomSpawnPlacement.Spot>(); var prepared = new ArrayList<Mob>();
                var random = new Random(1234); int count = EncounterBalance.population(4, definition.shape().cells().size());
                java.util.function.Predicate<BlockPos> inside = pos -> {
                    var origin = StructurePlacer.origin(slot, placed);
                    int x = pos.getX() - origin.getX(), z = pos.getZ() - origin.getZ();
                    return x >= 0 && z >= 0 && definition.shape().cells().contains(new Cell(x / 49, z / 49))
                            && pos.getY() >= definition.baseY() && pos.getY() < definition.baseY() + definition.height();
                };
                for (int i = 0; i < count; i++) {
                    boolean archer = i % 4 == 1;
                    Mob body = archer ? SaodgRegistries.ARCHER.get().create(level) : i == 2 ? SaodgRegistries.BRUTE.get().create(level) : SaodgRegistries.ENEMY.get().create(level);
                    try { RoomSpawnPlacement.chooseDistributed(level, body, survey, archer, random, inside, prepared, positions); }
                    catch (java.io.IOException noLargeSpace) {
                        if (i != 2) { throw noLargeSpace; }
                        body = SaodgRegistries.ENEMY.get().create(level);
                        RoomSpawnPlacement.chooseDistributed(level, body, survey, false, random, inside, prepared, positions);
                    }
                    helper.assertTrue(level.noCollision(body), "Full body must fit " + definition.id());
                    if (archer && i == 1) {
                        int low = survey.stream().mapToInt(s -> s.position().getY()).min().orElseThrow();
                        boolean high = survey.stream().anyMatch(s -> s.position().getY() >= low + 3);
                        helper.assertTrue(!high || body.getY() >= low + 3, "First archer must use a safe high point " + definition.id());
                    }
                    prepared.add(body);
                }
                helper.assertTrue(positions.stream().map(s -> new Cell(s.cellX(), s.cellZ())).collect(java.util.stream.Collectors.toSet()).equals(possible),
                        "Population must cover every room cell " + definition.id());
                cn.saodg.bootstrap.Saodg.LOGGER.info("Population fixture passed {}: {} bodies, {} safe floors", definition.id(), count, survey.size());
            } catch (Throwable error) { finished[0] = true; helper.fail("Population in " + definition.id() + ": " + error); }
        });
    }
}
