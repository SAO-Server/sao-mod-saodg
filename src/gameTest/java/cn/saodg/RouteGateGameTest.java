package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import java.io.IOException;
import java.util.UUID;

@GameTestHolder(Saodg.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RouteGateGameTest {
    @GameTest(template = "empty")
    public static void routePolicyAndDoorUseSurviveReadbackAndPortsUseVisibleMasonry(GameTestHelper helper) throws Exception {
        var snapshot = InstanceService.require(helper.getLevel().getServer()).content(); var definition = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(88413, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
        var run = new RunRecord(UUID.randomUUID(), 0, java.util.List.of(UUID.randomUUID()), layout, snapshot, definition, "trial");
        var route = cn.saodg.domain.layout.BloodRoute.of(layout); int door = route.keySources().keySet().iterator().next();
        run.completed.add(route.keySources().get(door)); run.openedRouteDoors.add(door);
        var encoded = run.save(); var restored = RunRecord.load(encoded);
        helper.assertTrue(restored.routePolicy == 1 && restored.openedRouteDoors.equals(run.openedRouteDoors)
                        && route.keys(restored.completed, restored.openedRouteDoors) == 0, "A checkpoint readback cannot restore a spent route key");
        var legacy = encoded.copy(); legacy.remove("route_policy"); legacy.remove("opened_route_doors");
        helper.assertTrue(RunRecord.load(legacy).routePolicy == 0, "Old records retain their explicit legacy policy on recovery");
        var future = encoded.copy(); future.putInt("route_policy", 999); rejected(helper, future);
        var duplicate = encoded.copy(); duplicate.putIntArray("opened_route_doors", new int[] {door, door}); rejected(helper, duplicate);
        run.vanillaEnemies = true;
        var zombie = new RunRecord.ManagedEntity(UUID.randomUUID(), UUID.randomUUID(), 1, "minecraft:zombie", false);
        run.managed.put(zombie.id(), zombie); var vanilla = run.save();
        helper.assertTrue(RunRecord.load(vanilla).vanillaEnemies, "Vanilla replacement is frozen in the actual run record");
        vanilla.remove("vanilla_enemies"); rejected(helper, vanilla);
        var writes = StructurePlacer.prepare(helper.getLevel().getServer().getLevel(cn.saodg.platform.forge.InstanceServiceDimension.KEY), 0, layout, snapshot);
        var finalStates = new java.util.HashMap<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>();
        writes.forEach(write -> finalStates.put(write.position(), write.state()));
        for (var room : layout.rooms()) { for (var port : room.ports()) {
            // Portal arrivals are graph endpoints, not physical doorway/cap volumes.
            if (port.id().equals("portal_arrival") && snapshot.rooms().get(room.definitionId()).portalOnly()) { continue; }
            if (port.id().equals("boss_portal") && snapshot.rooms().get(room.definitionId()).portalScene() != null) { continue; }
            var physical = cn.saodg.domain.layout.RoomGeometry.port(port);
            var origin = StructurePlacer.origin(0, room);
            for (var at : net.minecraft.core.BlockPos.betweenClosed(origin.offset(physical.min().x(), physical.min().y(), physical.min().z()),
                    origin.offset(physical.max().x(), physical.max().y(), physical.max().z()))) {
                var state = finalStates.get(at);
                boolean unused = layout.links().stream().noneMatch(link -> link.a() == room.index() && link.portA().equals(port.id())
                        || link.b() == room.index() && link.portB().equals(port.id()));
                helper.assertTrue(state != null && !state.is(Blocks.BARRIER) && (unused
                        ? state.getFluidState().isEmpty() && net.minecraft.world.level.block.Block.isShapeFullBlock(state.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, at))
                        : (state.isAir() || state.is(Blocks.POLISHED_BLACKSTONE_BRICKS)
                                || state.is(Blocks.STONE_BRICKS) || state.is(Blocks.COAL_BLOCK) || state.is(Blocks.CRYING_OBSIDIAN))),
                        "Every physical port cap/gate must use visible masonry or open air: " + room.definitionId() + "/" + port.id() + " at " + at + " = " + state);
            }
        } }
        helper.succeed();
    }
    private static void rejected(GameTestHelper helper, net.minecraft.nbt.CompoundTag value) {
        boolean rejected = false; try { RunRecord.load(value); } catch (IOException expected) { rejected = true; }
        helper.assertTrue(rejected, "Unknown or duplicate route state must be rejected without rewriting source data");
    }
}
