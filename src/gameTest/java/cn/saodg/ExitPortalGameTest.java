package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.*;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.*;

/** Real placed arenas, collision geometry and PlayerList saves in an isolated development world. */
@GameTestHolder("saodg_exit")
@PrefixGameTestTemplate(false)
public final class ExitPortalGameTest {
    @GameTest(template = "empty", batch = "exit_portal", timeoutTicks = 18000)
    public static void allThreeArenasSpawnSafeGateAndReturnMembersIndividually(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var service = InstanceService.require(server); var content = service.content();
        var level = server.getLevel(InstanceServiceDimension.KEY); var dungeon = content.dungeons().get("saodg:ruins_01");
        var arenas = content.rooms().values().stream().filter(room -> room.kind() == Layout.Kind.BOSS).sorted(Comparator.comparing(cn.saodg.infrastructure.content.DungeonContent.Room::id)).toList();
        var cases = arenas.stream()
                .flatMap(arena -> arena.rotations().stream().map(rot -> new java.util.AbstractMap.SimpleImmutableEntry<>(arena, rot)))
                .toList();
        helper.assertTrue(arenas.size() == 4 && !cases.isEmpty(), "Load all four current production arenas");
        int[] index = {0}; StructurePlacer[] placer = {null}; CleanupJob[] cleanup = {null}; InstanceService.RuntimeRun[] fixture = {null};
        List<StructurePlacer.Write>[] authored = new List[] {null};
        helper.onEachTick(() -> {
            try {
                if (index[0] == cases.size()) { helper.succeed(); return; }
                if (placer[0] == null) {
                    var selected = cases.get(index[0]);
                    var boss = selected.getKey(); int rotation = selected.getValue();
                    var blood = content.rooms().values().stream().filter(room -> room.kind() == Layout.Kind.OUTPOST)
                            .sorted(Comparator.comparing(cn.saodg.infrastructure.content.DungeonContent.Room::id)).findFirst().orElseThrow();
                    var entry = new Layout.PlacedRoom(0, blood.id(), Layout.Kind.OUTPOST, new Cell(0, 0), 0, blood.shape(), blood.template().ports());
                    var placed = new Layout.PlacedRoom(1, boss.id(), Layout.Kind.BOSS, Layout.BOSS_ARENA_ORIGIN, rotation, boss.shape().rotate(rotation),
                            boss.template().ports().stream().map(port -> port.rotate(boss.shape(), rotation, boss.shape().cellSize())).toList());
                    var layout = new Layout(17, content.hash(), List.of(entry, placed), List.of(new Layout.Link(0, "boss_portal", 1, "portal_arrival", true, true)));
                    var record = new RunRecord(UUID.randomUUID(), 3, List.of(UUID.randomUUID()), layout, content, dungeon, "trial");
                    record.rewardProfile = dungeon.developmentMaterialRewardProfile();
                    record.phase = RunPhase.BOSS_ACTIVE; fixture[0] = new InstanceService.RuntimeRun(record, layout, content);
                    authored[0] = StructurePlacer.prepare(level, record.slot, layout, content);
                    placer[0] = new StructurePlacer(level, record.id, authored[0]); return;
                }
                var run = fixture[0];
                if (cleanup[0] == null) {
                    if (!placer[0].tick(8192)) { return; }
                    helper.assertTrue(run.exitPortal == null && authored[0].stream().noneMatch(write -> write.state().is(SaodgRegistries.EXIT_PORTAL.get())), "No exit gate exists during combat");
                    boolean refused = false;
                    try { ExitPortalScene.place(service, run, level); } catch (java.io.IOException expected) { refused = true; }
                    helper.assertTrue(refused, "Do not spawn a gate before boss completion");
                    run.record.completed.addAll(List.of(0, 1)); run.record.phase = RunPhase.SETTLING;
                    var definition = run.snapshot.rooms().get(run.layout.rooms().get(1).definitionId());
                    var arrival = StructurePlacer.world(run.record.slot, run.layout.rooms().get(1), definition, definition.arrival());
                    var hub = RewardChestScene.center(run, run.layout.rooms().get(1));
                    var obstructions = new LinkedHashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
                    for (int distance : new int[] {12, 16, 20, 10}) {
                        for (var direction : List.of(net.minecraft.core.Direction.NORTH, net.minecraft.core.Direction.SOUTH, net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.WEST)) {
                            var at = hub.relative(direction, distance).above(4);
                            var owner = service.encounters().roomAt(run, at);
                            if (owner != null && owner.index() == run.layout.rooms().get(1).index()) {
                                obstructions.put(at, level.getBlockState(at)); level.setBlock(at, Blocks.DIAMOND_BLOCK.defaultBlockState(), 2);
                            }
                        }
                    }
                    refused = false;
                    try { ExitPortalScene.place(service, run, level); } catch (java.io.IOException expected) { refused = true; }
                    helper.assertTrue(refused && run.exitPortal == null, "Refuse all obstructed sites instead of carving the arena");
                    obstructions.keySet().forEach(at -> helper.assertTrue(level.getBlockState(at).is(Blocks.DIAMOND_BLOCK), "Foreign blocks survive failed placement"));
                    obstructions.forEach((at, state) -> level.setBlock(at, state, 2));
                    // Force the first arena to exercise a quarter-turned gate and rotated block states.
                    if (index[0] == 0) {
                        obstructions.keySet().stream().filter(at -> at.getX() == hub.getX() && at.getZ() < hub.getZ()).forEach(at -> level.setBlock(at, Blocks.DIAMOND_BLOCK.defaultBlockState(), 2));
                    }
                    service.settlement().begin(run, server);
                    var rewardCenter = cn.saodg.platform.forge.RewardChestScene.center(run, run.layout.rooms().get(1));
                    helper.assertTrue(run.rewardChests.size() == 5
                                    && Math.abs(run.rewardChests.values().stream().mapToDouble(value -> value.position().x).average().orElseThrow() - rewardCenter.getX() - .5) < .001
                                    && Math.abs(run.rewardChests.values().stream().mapToDouble(value -> value.position().z).average().orElseThrow() - rewardCenter.getZ() - .5) < .001,
                            "All unlocked reward boxes remain centered on the actual arena, independently of arrival and the primary box offset: " + run.rewardChests.values());
                    for (var id : run.rewardChests.keySet()) {
                        var box = (cn.saodg.platform.forge.entity.DungeonRewardChest) level.getEntity(id);
                        var towardCenter = net.minecraft.world.phys.Vec3.atBottomCenterOf(rewardCenter).subtract(box.position());
                        helper.assertTrue(box.tier() == cn.saodg.platform.forge.block.RewardChestTier.AZURE
                                        ? towardCenter.lengthSqr() < .001
                                        : Math.abs(towardCenter.x) == 4 && Math.abs(towardCenter.z) == 4
                                        && box.getLookAngle().dot(towardCenter.normalize()) > .9999,
                                "Every arena rotation preserves inward-facing corner boxes and the azure center box");
                    }
                    helper.assertTrue(run.exitPortal != null && run.exitPortal.aperture().size() == 34, "Actual arena must have room for the entire victory gate: " + definition.id() + " rotation " + index[0] % 4);
                    var exit = run.exitPortal.center();
                    int distance = Math.abs(exit.getX() - hub.getX()) + Math.abs(exit.getZ() - hub.getZ());
                    helper.assertTrue(distance >= 10 && distance <= 20 && (exit.getX() == hub.getX() || exit.getZ() == hub.getZ()),
                            "Exit remains near the central reward area, on a cardinal approach rather than near the arrival wall");
                    if (index[0] == 0) {
                        helper.assertTrue(exit.getZ() > hub.getZ() || exit.getX() != hub.getX(), "An obstruction selects a safe alternative");
                        obstructions.forEach((at, state) -> { if (at.getX() == hub.getX() && at.getZ() < hub.getZ()) { level.setBlock(at, state, 2); } });
                    } else {
                        helper.assertTrue((long) (exit.getX() - hub.getX()) * (arrival.getX() - hub.getX())
                                        + (long) (exit.getZ() - hub.getZ()) * (arrival.getZ() - hub.getZ()) < 0,
                                "Unobstructed exit lies across the reward area from the entrance in every arena rotation");
                    }
                    helper.assertTrue(level.getEntity(run.rewardChestEntity) instanceof cn.saodg.platform.forge.entity.DungeonRewardChest && level.getBlockState(run.rewardChest).isAir(), "The primary reward entity keeps its registered position without placing a block");
                    for (var at : run.exitPortal.aperture()) {
                        helper.assertTrue(level.getBlockState(at).is(SaodgRegistries.EXIT_PORTAL.get()) && level.getBlockState(at).getCollisionShape(level, at).isEmpty(), "All 34 aperture cells are active and non-colliding");
                    }
                    for (var write : authored[0]) {
                        if (!write.state().isAir()) {
                            var actual = level.getBlockState(write.position());
                            boolean same = actual.equals(write.state())
                                    || actual.getBlock() == write.state().getBlock()
                                    && (actual.getBlock() instanceof net.minecraft.world.level.block.CrossCollisionBlock
                                        || actual.getBlock() instanceof net.minecraft.world.level.block.WallBlock);
                            helper.assertTrue(same,
                                    "Gate must preserve every authored solid block: " + write.position() + " expected=" + write.state() + " actual=" + actual);
                        }
                    }
                    var gate = run.exitPortal; long until = run.rewardUntil;
                    service.settlement().begin(run, server);
                    helper.assertTrue(run.exitPortal == gate && run.rewardUntil == until, "Repeated begin neither duplicates the gate nor extends settlement");
                    helper.assertTrue(ExitPortalScene.place(service, run, level) == gate, "Repeated placement reuses this run's gate");
                    verifyWalk(helper, service, run);
                    if (index[0] == 0) { verifyReturnAuthority(helper, service, run); }
                    cleanup[0] = new CleanupJob(level, run.record, entity -> service.settlement().ownsChest(run, entity)); return;
                }
                if (!cleanup[0].tick(16384)) { return; }
                for (var at : run.exitPortal.aperture()) { helper.assertTrue(level.getBlockState(at).isAir(), "Normal instance cleanup removes the entire gate"); }
                helper.assertTrue(run.rewardChests.keySet().stream().allMatch(id -> level.getEntity(id) == null), "Normal instance cleanup removes every registered reward entity");
                cleanup[0].close(); placer[0].close();
                helper.assertTrue(cleanup[0].ticketCount() == 0 && placer[0].ticketCount() == 0, "Release all generation and cleanup chunk tickets");
                index[0]++; placer[0] = null; cleanup[0] = null;
            } catch (Exception | AssertionError error) {
                if (placer[0] != null) { placer[0].close(); } if (cleanup[0] != null) { cleanup[0].close(); }
                throw new IllegalStateException("Victory gate arena " + index[0] + ": " + error, error);
            }
        });
    }

    private static void verifyWalk(GameTestHelper helper, InstanceService service, InstanceService.RuntimeRun run) {
        var level = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        var room = run.layout.rooms().get(1); var definition = run.snapshot.rooms().get(room.definitionId());
        var arrival = RewardChestScene.center(run, room); var center = run.exitPortal.center();
        int dx = Integer.signum(center.getX() - arrival.getX()), dz = Integer.signum(center.getZ() - arrival.getZ());
        int distance = Math.abs(center.getX() - arrival.getX()) + Math.abs(center.getZ() - arrival.getZ());
        for (double step = 0; step <= distance; step += .25) {
            double rise = step < distance - 3.8 ? 0 : step < distance - 2.8 ? .5 : 1;
            double x = arrival.getX() + .5 + dx * step, z = arrival.getZ() + .5 + dz * step, y = arrival.getY() + rise;
            helper.assertTrue(level.noCollision(new net.minecraft.world.phys.AABB(x-.3, y, z-.3, x+.3, y+1.8, z+.3)), "Real 0.6x1.8 player AABB clears the approach and half steps at " + step);
        }
    }

    @SuppressWarnings("unchecked")
    private static void verifyReturnAuthority(GameTestHelper helper, InstanceService service, InstanceService.RuntimeRun placedRun) throws Exception {
        var server = helper.getLevel().getServer(); var level = server.getLevel(InstanceServiceDimension.KEY);
        var actors = new ArrayList<Actor>(); var restored = new LinkedHashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        var runs = (Map<UUID, InstanceService.RuntimeRun>) field(service, "runs");
        var playerRuns = (Map<UUID, UUID>) field(service, "playerRuns");
        var returns = (Map<UUID, CompoundTag>) field(service, "returns");
        InstanceService.RuntimeRun run = null;
        try {
            for (String name : List.of("exit_first", "exit_second", "exit_foreign")) { actors.add(actor(helper, name)); }
            var first = actors.get(0).player(); var second = actors.get(1).player(); var foreign = actors.get(2).player();
            var record = new RunRecord(UUID.randomUUID(), 3, List.of(first.getUUID(), second.getUUID()), placedRun.layout, placedRun.snapshot,
                    placedRun.snapshot.dungeons().get("saodg:ruins_01"), "trial"); record.phase = RunPhase.SETTLING;
            run = new InstanceService.RuntimeRun(record, placedRun.layout, placedRun.snapshot); run.exitPortal = placedRun.exitPortal; run.rewardChest = placedRun.rewardChest; run.rewardUntil = server.getTickCount() + 2400;
            runs.put(record.id, run);
            var home = helper.absolutePos(new BlockPos(4, 2, 4));
            for (var at : List.of(home.below(), home, home.above())) { restored.put(at, server.overworld().getBlockState(at)); }
            server.overworld().setBlock(home.below(), Blocks.STONE.defaultBlockState(), 2); server.overworld().setBlock(home, Blocks.AIR.defaultBlockState(), 2); server.overworld().setBlock(home.above(), Blocks.AIR.defaultBlockState(), 2);
            var destination = new ReturnLocation(server.overworld().dimension(), home.getX()+.5, home.getY(), home.getZ()+.5, 31, 13, GameType.CREATIVE);
            for (var member : List.of(first, second)) {
                playerRuns.put(member.getUUID(), record.id);
                var marker = new CompoundTag(); marker.putUUID("id", member.getUUID()); marker.putUUID("run", record.id); marker.put("location", destination.save()); returns.put(member.getUUID(), marker);
                member.setGameMode(GameType.SURVIVAL);
            }
            var at = run.exitPortal.aperture().stream().min(Comparator.<BlockPos>comparingInt(pos -> pos.getY()).thenComparingInt(pos -> pos.getX())).orElseThrow();
            boolean alongX = level.getBlockState(at).getValue(cn.saodg.platform.forge.block.ExitPortalBlock.AXIS) == net.minecraft.core.Direction.Axis.X;
            teleport(service, first, level, at); teleport(service, second, level, run.exitPortal.center().offset(alongX ? 0 : -5, 0, alongX ? -5 : 0)); teleport(service, foreign, level, at);
            helper.assertTrue(!service.settlement().enterExitPortal(foreign, at), "Nonmembers cannot use another instance's portal");
            record.phase = RunPhase.BOSS_ACTIVE;
            helper.assertTrue(!service.settlement().enterExitPortal(first, at), "Even a real gate cannot return a member during combat"); record.phase = RunPhase.SETTLING;
            var marker = returns.remove(first.getUUID());
            helper.assertTrue(!service.settlement().enterExitPortal(first, at), "A gate cannot return without this run's durable return marker"); returns.put(first.getUUID(), marker);
            var original = level.getBlockState(at); level.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
            helper.assertTrue(!service.settlement().enterExitPortal(first, at), "The physical trigger block is required"); level.setBlock(at, original, 2);
            var forged = at.offset(alongX ? 0 : -2, 0, alongX ? -2 : 0); var before = level.getBlockState(forged); level.setBlock(forged, SaodgRegistries.EXIT_PORTAL.get().defaultBlockState(), 2);
            teleport(service, first, level, forged);
            helper.assertTrue(!service.settlement().enterExitPortal(first, forged), "A copied gate block outside the registered aperture has no authority"); level.setBlock(forged, before, 2);
            helper.assertTrue(!service.settlement().enterExitPortal(first, at), "Remote calls cannot use a gate without touching it");
            teleport(service, first, level, at); first.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 2));
            var inventory = first.getInventory().save(new ListTag());
            helper.assertTrue(service.settlement().enterExitPortal(first, at), "First member walks out successfully");
            helper.assertTrue(first.level() == server.overworld() && first.position().distanceToSqr(destination.x(), destination.y(), destination.z()) < .01
                    && first.gameMode.getGameModeForPlayer() == GameType.CREATIVE && inventory.equals(first.getInventory().save(new ListTag()))
                    && service.runForPlayer(first.getUUID()) == null && !returns.containsKey(first.getUUID()), "Return restores original position and mode, retains inventory and confirms player save");
            helper.assertTrue(run.record.phase == RunPhase.SETTLING && service.runForPlayer(second.getUUID()) == run && !run.record.eliminated.contains(second.getUUID()), "Teammate keeps the settlement window");
            service.settlement().tick(run, server);
            helper.assertTrue(first.level() == server.overworld() && second.level() == level, "Settlement never pulls a returned member back into the dungeon");
            helper.assertTrue(!service.settlement().enterExitPortal(first, at), "Repeated collision cannot return or reward again");
            teleport(service, second, level, at); helper.assertTrue(service.settlement().enterExitPortal(second, at) && record.phase == RunPhase.RETURNING, "Last member leaves through the same gate and permits normal cleanup");
        } finally {
            if (run != null) { runs.remove(run.record.id); }
            for (var actor : actors) {
                var member = actor.player(); playerRuns.remove(member.getUUID()); returns.remove(member.getUUID());
                server.getPlayerList().remove(member); actor.channel().finishAndReleaseAll();
            }
            restored.forEach((pos, state) -> server.overworld().setBlock(pos, state, 2)); service.checkpoint();
        }
    }
    static Object field(InstanceService service, String name) throws Exception {
        var field = InstanceService.class.getDeclaredField(name); field.setAccessible(true); return field.get(service);
    }
    static void teleport(InstanceService service, ServerPlayer player, net.minecraft.server.level.ServerLevel level, BlockPos at) throws Exception {
        var method = InstanceService.class.getDeclaredMethod("controlledTeleport", ServerPlayer.class, net.minecraft.server.level.ServerLevel.class, double.class, double.class, double.class, float.class, float.class);
        method.setAccessible(true); method.invoke(service, player, level, at.getX()+.5, (double) at.getY(), at.getZ()+.5, 0F, 0F);
    }
    record Actor(ServerPlayer player, io.netty.channel.embedded.EmbeddedChannel channel) {}
    static Actor actor(GameTestHelper helper, String name) throws Exception {
        var server = helper.getLevel().getServer(); var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var channel = new io.netty.channel.embedded.EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
        connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(net.minecraft.network.ConnectionProtocol.PLAY);
        net.minecraftforge.network.NetworkHooks.registerServerLoginChannel(connection, new net.minecraft.network.protocol.handshake.ClientIntentionPacket("exit-test", 0, net.minecraft.network.ConnectionProtocol.LOGIN));
        var player = new ServerPlayer(server, helper.getLevel(), new com.mojang.authlib.GameProfile(UUID.randomUUID(), name));
        server.getPlayerList().placeNewPlayer(connection, player); return new Actor(player, channel);
    }
}
