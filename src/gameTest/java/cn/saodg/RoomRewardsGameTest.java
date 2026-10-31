package cn.saodg;

import cn.saodg.application.EncounterService;
import cn.saodg.application.InstanceService;
import cn.saodg.domain.encounter.EncounterProgress;
import cn.saodg.domain.encounter.RoomEnemyRoster;
import cn.saodg.domain.layout.*;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.*;
import cn.saodg.platform.forge.block.RewardChestBlock;
import cn.saodg.platform.forge.entity.DungeonKey;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.lang.reflect.Method;
import java.util.*;

@GameTestHolder("saodg_room_rewards")
@PrefixGameTestTemplate(false)
public final class RoomRewardsGameTest {
    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void keysGlowRandomPlacementAndChestUseRealWorldState(GameTestHelper helper) throws Exception {
        var service = InstanceService.require(helper.getLevel().getServer()); var world = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        var content = service.content(); var dungeon = content.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(88413, content.hash(), dungeon.sequences().get("trial"), content.pool(dungeon));
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(UUID.randomUUID()), layout, content, dungeon, "trial"); record.phase = RunPhase.EXPLORING;
        var run = new InstanceService.RuntimeRun(record, layout, content);
        int door = run.bloodRoute.keySources().keySet().iterator().next(), source = run.bloodRoute.keySources().get(door);
        var room = layout.rooms().get(source); var definition = content.rooms().get(room.definitionId());
        var anchor = StructurePlacer.world(0, room, definition, definition.arrival());
        var outpost = layout.rooms().stream().filter(r -> r.kind() == Layout.Kind.OUTPOST).findFirst().orElseThrow();
        var positions = new HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        var chunks = new HashMap<Long, Boolean>();
        var bloodAnchor = StructurePlacer.world(0, outpost, content.rooms().get(outpost.definitionId()), content.rooms().get(outpost.definitionId()).arrival());
        positions.put(bloodAnchor, world.getBlockState(bloodAnchor));
        for (var link : layout.links()) { for (int end : new int[] {link.a(), link.b()}) {
            var placed = layout.rooms().get(end); var port = RoomGeometry.doorway(Layout.port(placed, end == link.a() ? link.portA() : link.portB()), link.portal());
            var base = StructurePlacer.origin(0, placed);
            for (int shift = 0; shift <= (link.portal() ? 1 : 0); shift++) {
                var origin = base.offset(-port.facing().dx * shift, 0, -port.facing().dz * shift);
                for (var pos : BlockPos.betweenClosed(origin.offset(port.min().x(), port.min().y(), port.min().z()), origin.offset(port.max().x(), port.max().y(), port.max().z()))) {
                    positions.putIfAbsent(pos.immutable(), world.getBlockState(pos));
                }
            }
        } }
        for (int dx = -7; dx <= 7; dx++) { for (int dz = -7; dz <= 7; dz++) {
            for (int dy = -1; dy <= 3; dy++) { var pos = anchor.offset(dx, dy, dz); positions.putIfAbsent(pos, world.getBlockState(pos)); }
        } }
        positions.keySet().forEach(pos -> {
            long chunk = net.minecraft.world.level.ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
            chunks.putIfAbsent(chunk, world.getForcedChunks().contains(chunk)); world.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, true); world.getChunk(pos);
        });
        var bodies = new ArrayList<net.minecraft.world.entity.Entity>();
        Runnable cleanup = () -> {
            bodies.stream().filter(Objects::nonNull).forEach(net.minecraft.world.entity.Entity::discard);
            record.pendingKeys.values().forEach(id -> { var found = world.getEntity(id); if (found != null) { found.discard(); } });
            positions.forEach((pos, state) -> world.setBlock(pos, state, 3));
            chunks.forEach((packed, old) -> { var chunk = new net.minecraft.world.level.ChunkPos(packed); world.setChunkForced(chunk.x, chunk.z, old); });
        };
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(chunks.keySet().stream().allMatch(world::areEntitiesLoaded), "Wait for actual entity chunks"))
                .thenExecute(() -> {
                    try {
                        positions.keySet().forEach(pos -> world.setBlock(pos, pos.getY() == anchor.getY() - 1 ? Blocks.STONE_BRICKS.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3));
                        var random = RoomEnemyRoster.random(12, source, 0); var prepared = new ArrayList<Mob>();
                        for (String id : RoomEnemyRoster.VANILLA) {
                            var enemy = RoomEnemyTypes.create(id, world); var pos = RoomSpawnPlacement.choose(world, enemy, anchor, random,
                                    p -> p.getX() >= anchor.getX() - 6 && p.getX() <= anchor.getX() + 6 && p.getZ() >= anchor.getZ() - 6 && p.getZ() <= anchor.getZ() + 6, prepared);
                            helper.assertTrue(pos.getY() == anchor.getY() && world.noCollision(enemy) && RoomEnemyTypes.matchesVanilla(enemy), "Every randomized vanilla type must fit safe floor space"); prepared.add(enemy);
                        }
                        var blocked = anchor.offset(6, 0, 6); world.setBlock(blocked, Blocks.STONE.defaultBlockState(), 3);
                        boolean refused = false;
                        try { RoomSpawnPlacement.choose(world, prepared.get(0), blocked, random, blocked::equals, List.of()); }
                        catch (java.io.IOException expected) { refused = true; }
                        helper.assertTrue(refused, "A blocked anchor must fail instead of spawning inside a wall");
                        var unlucky = new java.util.Random(0) { @Override public int nextInt(int bound) { return bound - 1; } };
                        var narrow = anchor.offset(-5, 0, -5); var probe = RoomEnemyTypes.create("minecraft:zombie", world);
                        helper.assertTrue(RoomSpawnPlacement.choose(world, probe, anchor, unlucky, narrow::equals, List.of()).equals(narrow),
                                "A valid narrow floor must survive 96 unlucky random samples");
                        helper.assertTrue(RoomSpawnPlacement.choose(world, probe, List.of(blocked, narrow), unlucky, narrow::equals, List.of()).equals(narrow),
                                "A blocked preferred anchor must fall back to another authored anchor");
                        Method complete = method("completeRoom", InstanceService.RuntimeRun.class, int.class), keys = method("tickKeys", InstanceService.RuntimeRun.class);
                        complete.invoke(service.encounters(), run, source);
                        var key = (DungeonKey) world.getEntity(record.pendingKeys.get(source)); bodies.add(key);
                        helper.assertTrue(key != null && !run.bloodRoute.canOpen(door, record.availableKeyRooms(), record.openedRouteDoors), "Clearing stars reveals a key but cannot open its door yet");
                        complete.invoke(service.encounters(), run, source);
                        helper.assertTrue(record.pendingKeys.size() == 1, "Repeated clear cannot spawn duplicate keys");
                        var saved = record.save(); var restored = RunRecord.load(saved);
                        helper.assertTrue(restored.pendingKeys.equals(record.pendingKeys) && !restored.availableKeyRooms().contains(source), "Checkpoint must retain the uncollected key and closed-door credit");
                        var corrupt = saved.copy(); corrupt.getList("pending_keys", Tag.TAG_COMPOUND).add(corrupt.getList("pending_keys", Tag.TAG_COMPOUND).getCompound(0).copy());
                        boolean rejected = false; try { RunRecord.load(corrupt); } catch (java.io.IOException expected) { rejected = true; }
                        helper.assertTrue(rejected, "Duplicate pending key identity is rejected");
                        key.tickCount = 99; keys.invoke(service.encounters(), run);
                        helper.assertTrue(record.pendingKeys.containsKey(source), "No timeout pickup before 100 ticks without a valid nearby member");
                        key.tickCount = 100; keys.invoke(service.encounters(), run);
                        helper.assertTrue(key.isRemoved() && record.pendingKeys.isEmpty() && run.bloodRoute.canOpen(door, record.availableKeyRooms(), record.openedRouteDoors), "Timeout pickup grants team key exactly once and removes the model");
                        long revision = record.revision; keys.invoke(service.encounters(), run); helper.assertTrue(record.revision == revision, "Duplicate timeout cannot repeat credit");
                        complete.invoke(service.encounters(), run, outpost.index());
                        var bloodKey = (DungeonKey) world.getEntity(record.pendingKeys.get(outpost.index())); bodies.add(bloodKey);
                        helper.assertTrue(bloodKey != null, "Blood key entity must enter a loaded chunk");
                        helper.assertTrue(record.keys == 0 && record.phase == RunPhase.EXPLORING, "Blood portal stays unavailable before key pickup");
                        bloodKey.tickCount = 100; keys.invoke(service.encounters(), run);
                        helper.assertTrue(record.keys == 1 && record.phase == RunPhase.BOSS_READY, "Blood key pickup unlocks boss readiness");
                        verifyNearbyAuthority(helper, service, layout, source, complete, keys);
                        // The same runtime inspection path applies to custom and native managed bodies.
                        var enemy = SaodgRegistries.ENEMY.get().create(world); enemy.moveTo(anchor.getX() + .5, anchor.getY(), anchor.getZ() + .5, 0, 0); enemy.setNoAi(true);
                        var progress = new EncounterProgress(UUID.randomUUID(), 1); progress.beginWave(Set.of(enemy.getUUID()));
                        record.managed.put(enemy.getUUID(), new RunRecord.ManagedEntity(enemy.getUUID(), progress.id(), source, "saodg:ruins_enemy", false, true));
                        var metadata = new net.minecraft.nbt.CompoundTag(); metadata.putLong("glow_at", world.getGameTime() + 200); enemy.getPersistentData().put("saodg", metadata);
                        world.addFreshEntity(enemy); bodies.add(enemy);
                        var ctor = EncounterService.RoomRuntime.class.getDeclaredConstructors()[0]; ctor.setAccessible(true);
                        var state = ctor.newInstance(progress, null, (long) world.getServer().getTickCount());
                        var inspect = method("inspectRequired", InstanceService.RuntimeRun.class, int.class, EncounterProgress.class, EncounterService.RoomRuntime.class, boolean.class);
                        helper.runAfterDelay(199, () -> {
                            try { inspect.invoke(service.encounters(), run, source, progress, state, true); helper.assertTrue(!enemy.isCurrentlyGlowing(), "Star does not glow before ten seconds"); }
                            catch (Exception error) { cleanup.run(); throw new GameTestAssertException(error.toString()); }
                        });
                        helper.runAfterDelay(201, () -> {
                            try {
                                inspect.invoke(service.encounters(), run, source, progress, state, true); helper.assertTrue(enemy.isCurrentlyGlowing(), "Star glows after ten seconds on actual server ticks");
                                var chest = anchor.offset(-3, 0, -3);
                                for (var tier : cn.saodg.platform.forge.block.RewardChestTier.values()) {
                                    world.setBlock(chest, SaodgRegistries.REWARD_CHEST.get().defaultBlockState().setValue(RewardChestBlock.TIER, tier), 3);
                                    ((RewardChestBlock) SaodgRegistries.REWARD_CHEST.get()).open(world, chest);
                                    helper.assertTrue(world.getBlockState(chest).getValue(RewardChestBlock.OPEN) && world.getBlockState(chest).getValue(RewardChestBlock.TIER) == tier
                                            && world.getBlockEntity(chest) == null, "Every tier opens with its own model state and no shared inventory");
                                }
                                helper.runAfterDelay(42, () -> {
                                    try { helper.assertTrue(!world.getBlockState(chest).getValue(RewardChestBlock.OPEN), "Reward lid closes on its scheduled tick"); helper.succeed(); }
                                    finally { cleanup.run(); }
                                });
                            } catch (Exception error) { cleanup.run(); throw new GameTestAssertException(error.toString()); }
                        });
                    } catch (Exception error) { cleanup.run(); throw new GameTestAssertException("Room rewards runtime: " + (error.getCause() == null ? error : error.getCause())); }
                });
    }
    private static Method method(String name, Class<?>... parameters) throws Exception {
        var method = EncounterService.class.getDeclaredMethod(name, parameters); method.setAccessible(true); return method;
    }

    @SuppressWarnings("unchecked")
    private static void verifyNearbyAuthority(GameTestHelper helper, InstanceService service, Layout layout, int source, Method complete, Method keys) throws Exception {
        var server = helper.getLevel().getServer(); var world = server.getLevel(InstanceServiceDimension.KEY); var content = service.content();
        var owner = actor(helper, UUID.randomUUID(), "key_owner"); var stranger = actor(helper, UUID.randomUUID(), "key_stranger");
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(owner.player().getUUID()), layout, content, content.dungeons().get("saodg:ruins_01"), "trial");
        record.phase = RunPhase.EXPLORING; var run = new InstanceService.RuntimeRun(record, layout, content);
        var runsField = InstanceService.class.getDeclaredField("runs"); runsField.setAccessible(true); var runs = (Map<UUID, InstanceService.RuntimeRun>) runsField.get(service);
        var playersField = InstanceService.class.getDeclaredField("playerRuns"); playersField.setAccessible(true); var players = (Map<UUID, UUID>) playersField.get(service);
        DungeonKey key = null;
        try {
            complete.invoke(service.encounters(), run, source); key = (DungeonKey) world.getEntity(record.pendingKeys.get(source));
            helper.assertTrue(key != null, "Proximity test key exists");
            var travel = InstanceService.class.getDeclaredMethod("controlledTeleport", net.minecraft.server.level.ServerPlayer.class,
                    net.minecraft.server.level.ServerLevel.class, double.class, double.class, double.class, float.class, float.class);
            travel.setAccessible(true);
            travel.invoke(service, owner.player(), world, key.getX() + 5, key.getY(), key.getZ(), 0F, 0F);
            travel.invoke(service, stranger.player(), world, key.getX(), key.getY(), key.getZ(), 0F, 0F);
            runs.put(record.id, run); players.put(owner.player().getUUID(), record.id); service.encounters().authorizedSkillLocation(run, owner.player());
            keys.invoke(service.encounters(), run);
            helper.assertTrue(!key.isRemoved() && record.pendingKeys.size() == 1, "Another actual connected player cannot collect this party's key");
            owner.player().setPos(key.getX(), key.getY(), key.getZ()); owner.player().setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            keys.invoke(service.encounters(), run); helper.assertTrue(!key.isRemoved(), "Spectating members cannot collect keys");
            owner.player().setGameMode(net.minecraft.world.level.GameType.SURVIVAL); players.put(owner.player().getUUID(), UUID.randomUUID());
            keys.invoke(service.encounters(), run); helper.assertTrue(!key.isRemoved(), "A member UUID currently belonging to another instance cannot collect this key");
            players.put(owner.player().getUUID(), record.id); keys.invoke(service.encounters(), run);
            helper.assertTrue(key.isRemoved() && record.pendingKeys.isEmpty() && record.revision == 1, "A nearby live member collects immediately, once, before the timeout: removed=" + key.isRemoved()
                    + ", revision=" + record.revision + ", canAct=" + service.canAct(owner.player().getUUID()) + ", legal=" + service.encounters().legalPosition(run, owner.player())
                    + ", owner=" + service.ownerOf(owner.player()) + ", sight=" + owner.player().hasLineOfSight(key) + ", distance=" + owner.player().distanceToSqr(key));
            keys.invoke(service.encounters(), run); helper.assertTrue(record.revision == 1, "Repeated proximity cannot grant another key");
        } finally {
            if (key != null && !key.isRemoved()) { key.discard(); }
            players.remove(owner.player().getUUID()); runs.remove(record.id); service.encounters().closed(record.id, record.members); service.checkpoint();
            for (var actor : List.of(owner, stranger)) { server.getPlayerList().remove(actor.player()); actor.channel().finishAndReleaseAll(); }
        }
    }

    private record Actor(net.minecraft.server.level.ServerPlayer player, io.netty.channel.embedded.EmbeddedChannel channel) {}
    private static Actor actor(GameTestHelper helper, UUID id, String name) throws Exception {
        var server = helper.getLevel().getServer(); var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var channel = new io.netty.channel.embedded.EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
        connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(net.minecraft.network.ConnectionProtocol.PLAY);
        net.minecraftforge.network.NetworkHooks.registerServerLoginChannel(connection,
                new net.minecraft.network.protocol.handshake.ClientIntentionPacket("key-test", 0, net.minecraft.network.ConnectionProtocol.LOGIN));
        var player = new net.minecraft.server.level.ServerPlayer(server, helper.getLevel(), new com.mojang.authlib.GameProfile(id, name));
        server.getPlayerList().placeNewPlayer(connection, player); return new Actor(player, channel);
    }
}
