package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.*;
import cn.saodg.platform.forge.DoorwayWallFill;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@GameTestHolder("saodg_wall_fill")
@PrefixGameTestTemplate(false)
public final class DoorwayWallFillGameTest {
    @GameTest(template = "empty")
    public static void asymmetricWallsKeepTheirSidesAndVerticalFallback(GameTestHelper helper) {
        var fill = new DoorwayWallFill(new Port("north", new Point(21, 2, 0), new Point(26, 6, 0), Facing.NORTH), BlockPos.ZERO);
        for (int y = 1; y <= 7; y++) {
            if (y == 4) { continue; }
            fill.capture(new BlockPos(20, y, 0), Blocks.OAK_PLANKS.defaultBlockState());
            fill.capture(new BlockPos(27, y, 0), Blocks.DEEPSLATE_BRICKS.defaultBlockState());
        }
        var writes = fill.writes();
        helper.assertTrue(writes.size() == 30, "Thin wall stays thin even where a wall course is missing");
        for (var write : writes) {
            helper.assertTrue(write.state().is(write.position().getX() <= 23 ? Blocks.OAK_PLANKS : Blocks.DEEPSLATE_BRICKS),
                    "Each half must blend with its own side, including vertical material fallback");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void thickLayeredWallsBlendInEveryRotationAndStopAtInnerFace(GameTestHelper helper) {
        var shape = new RoomShape(1, 1, Set.of(new Cell(0, 0)));
        var source = new Port("north", new Point(21, 2, 0), new Point(26, 6, 0), Facing.NORTH);
        for (int rotation = 0; rotation < 4; rotation++) {
            var origin = new BlockPos(1234, 64, 98);
            var fill = new DoorwayWallFill(source.rotate(shape, rotation, 48), origin);
            for (int depth = 0; depth < 3; depth++) {
                for (int y = 2; y <= 6; y++) {
                    for (int x : new int[]{20, 27}) {
                        fill.capture(at(shape, rotation, origin, x, y, depth), material(y));
                    }
                }
            }
            var retained = at(shape, rotation, origin, 23, 3, 1);
            fill.capture(retained, Blocks.GOLD_BLOCK.defaultBlockState());
            // A furnishing beyond an air gap must not be mistaken for wall thickness.
            fill.capture(at(shape, rotation, origin, 20, 3, 5), Blocks.OAK_PLANKS.defaultBlockState());
            fill.capture(at(shape, rotation, origin, 27, 3, 5), Blocks.OAK_PLANKS.defaultBlockState());
            var writes = fill.writes();
            helper.assertTrue(writes.size() == 89, "Three layers of 6x5, retaining one original block");
            Map<BlockPos, BlockState> states = new HashMap<>();
            writes.forEach(write -> states.put(write.position(), write.state()));
            helper.assertTrue(!states.containsKey(retained), "Existing full blocks must survive");
            for (int depth = 0; depth < 3; depth++) {
                for (int y = 2; y <= 6; y++) {
                    for (int x = 21; x <= 26; x++) {
                        var pos = at(shape, rotation, origin, x, y, depth);
                        if (!pos.equals(retained)) { helper.assertTrue(material(y).equals(states.get(pos)), "Each wall course extends across the opening: " + pos); }
                    }
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void unsafeSamplesFallBackToSolidSealWithoutExtendingIntoRoom(GameTestHelper helper) {
        var port = new Port("north", new Point(21, 2, 0), new Point(26, 6, 0), Facing.NORTH);
        var fill = new DoorwayWallFill(port, BlockPos.ZERO);
        for (int y = 2; y <= 6; y++) {
            fill.capture(new BlockPos(20, y, 0), Blocks.CHEST.defaultBlockState());
            fill.capture(new BlockPos(27, y, 0), Blocks.SAND.defaultBlockState());
            fill.capture(new BlockPos(20, y, 1), Blocks.WATER.defaultBlockState());
        }
        var writes = fill.writes();
        helper.assertTrue(writes.size() == 30 && writes.stream().allMatch(write -> write.state().is(Blocks.STONE_BRICKS)),
                "Containers, gravity blocks and liquids cannot become fill materials; fallback is one safe layer");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 800)
    public static void realRoomPlansSealUnusedPortsInAllRotations(GameTestHelper helper) {
        var snapshot = InstanceService.require(helper.getLevel().getServer()).content();
        var definitions = snapshot.rooms().values().stream().filter(room -> !room.portalOnly() && room.portalScene() == null).toList();
        int[] cursor = {0}, checked = {0};
        helper.onEachTick(() -> {
            if (cursor[0] >= definitions.size() * 4) {
                helper.assertTrue(checked[0] > 0, "Actual production room plans must be checked");
                helper.succeed();
                return;
            }
            var definition = definitions.get(cursor[0] / 4);
            int rotation = cursor[0]++ % 4;
            final int turns = rotation;
            var placed = new Layout.PlacedRoom(0, definition.id(), definition.kind(), new Cell(0, 0), rotation,
                    definition.shape().rotate(rotation), definition.ports().stream().map(port -> port.rotate(definition.shape(), turns, definition.shape().cellSize())).toList());
            Map<BlockPos, BlockState> states = new HashMap<>();
            StructurePlacer.prepare(helper.getLevel(), 0, new Layout(0, "wall-test", List.of(placed), List.of()), snapshot)
                    .forEach(write -> states.put(write.position(), write.state()));
            var origin = StructurePlacer.origin(0, placed);
            for (var port : placed.ports()) {
                var physical = RoomGeometry.port(port);
                for (var pos : BlockPos.betweenClosed(origin.offset(physical.min().x(), physical.min().y(), physical.min().z()),
                        origin.offset(physical.max().x(), physical.max().y(), physical.max().z()))) {
                    var state = states.get(pos);
                    helper.assertTrue(state != null && state.getFluidState().isEmpty() && net.minecraft.world.level.block.Block.isShapeFullBlock(
                            state.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, pos)), definition.id() + ": unused opening sealed at " + pos);
                    checked[0]++;
                }
            }
        });
    }

    private static BlockState material(int y) {
        return (y == 2 ? Blocks.DEEPSLATE_BRICKS : y == 6 ? Blocks.OAK_PLANKS : Blocks.MOSSY_STONE_BRICKS).defaultBlockState();
    }

    private static BlockPos at(RoomShape shape, int rotation, BlockPos origin, int x, int y, int z) {
        var rotated = shape.rotatePoint(new Point(x, y, z), rotation, 48);
        return origin.offset(rotated.x(), rotated.y(), rotated.z());
    }
}
