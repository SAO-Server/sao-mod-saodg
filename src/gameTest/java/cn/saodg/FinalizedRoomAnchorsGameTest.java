package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.Cell;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.Point;
import cn.saodg.infrastructure.content.DungeonContent;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Arrival and wave anchors must survive every graph-specific unused-door cap. */
@GameTestHolder("saodg_finalized")
@PrefixGameTestTemplate(false)
public final class FinalizedRoomAnchorsGameTest {
    private record Case(DungeonContent.Room room, int rotation) {}

    @GameTest(template = "empty", timeoutTicks = 2000)
    public static void allRotationsKeepAnchorsClearEvenWhenEveryExitIsCapped(GameTestHelper helper) {
        var snapshot = InstanceService.require(helper.getLevel().getServer()).content();
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        var rooms = snapshot.rooms().values().stream().filter(room -> room.id().startsWith("saodg:subterranean/") && room.ports().size() > 1)
                .sorted(Comparator.comparing(DungeonContent.Room::id)).toList();
        var cases = rooms.stream()
                .flatMap(room -> room.rotations().stream().map(rotation -> new Case(room, rotation))).toList();
        int expectedCases = rooms.stream().mapToInt(room -> room.rotations().size()).sum();
        helper.assertTrue(rooms.size() >= 70 && cases.size() == expectedCases, "Check all multi-port active subterranean rooms in every declared rotation");
        int[] index = {0};
        helper.onEachTick(() -> {
            if (index[0] == cases.size()) { helper.succeed(); return; }
            var selected = cases.get(index[0]++); var room = selected.room(); int rotation = selected.rotation();
            var placed = new Layout.PlacedRoom(0, room.id(), room.kind(), new Cell(0, 0), rotation, room.shape().rotate(rotation),
                    room.ports().stream().map(port -> port.rotate(room.shape(), rotation, room.shape().cellSize())).toList());
            var writes = StructurePlacer.prepare(level, 0, new Layout(0, snapshot.hash(), List.of(placed), List.of()), snapshot);
            var base = StructurePlacer.origin(0, placed).offset(0, room.baseY() - 64, 0);
            var space = new SelectedRoomsGameTest.Space(room, placed.shape(), writes, base);
            var anchors = new ArrayList<Point>(room.spawns()); anchors.add(room.arrival());
            for (var anchor : anchors) {
                var at = StructurePlacer.world(0, placed, room, anchor).subtract(base);
                helper.assertTrue(space.stand(at.getX() * 2 + 1, at.getY() * 2, at.getZ() * 2 + 1),
                        room.id() + " rotation=" + rotation * 90 + " capped anchor must stay safe: " + anchor);
            }
        });
    }
}
