package cn.saodg;

import cn.saodg.application.*;
import cn.saodg.domain.exploration.SecretProgress;
import cn.saodg.domain.layout.*;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.*;
import java.util.*;

@GameTestHolder("saodg_secrets")
@PrefixGameTestTemplate(false)
public final class SecretJournalGameTest {
    @GameTest(template = "empty", batch = "secret_boundaries")
    public static void unlistedActorsCannotRecallClues(GameTestHelper helper) throws Exception {
        SecretSceneGameTest.aPlayerShapedObjectCannotReadOrCollectASecret(helper);
    }
    @GameTest(template = "empty", batch = "secret_markers")
    public static void productionMarkersRemainDistinctAfterRotation(GameTestHelper helper) {
        SecretSceneGameTest.currentRoomsKeepDistinctSecretAndPuzzleMarkersAndStandardObservationTargets(helper);
    }
    @GameTest(template = "empty", batch = "secret_inscription", timeoutTicks = 200)
    public static void inscriptionDiscovery(GameTestHelper helper) throws Exception { verify(helper, SecretProgress.Kind.INSCRIPTION, cn.saodg.domain.exploration.RoomEvent.WHISPER); }

    @GameTest(template = "empty", batch = "secret_cache", timeoutTicks = 200)
    public static void optionalHintDiscovery(GameTestHelper helper) throws Exception { verify(helper, SecretProgress.Kind.CACHE, cn.saodg.domain.exploration.RoomEvent.FLEET); }

    @SuppressWarnings("unchecked")
    @GameTest(template = "empty", batch = "secret_guard", timeoutTicks = 200)
    public static void guardingEvent(GameTestHelper helper) throws Exception { verify(helper, SecretProgress.Kind.CACHE, cn.saodg.domain.exploration.RoomEvent.GUARD); }

    @GameTest(template = "empty", batch = "adventure_hunter", timeoutTicks = 200)
    public static void hunterAdventure(GameTestHelper helper) throws Exception { verifyAdventure(helper, cn.saodg.domain.exploration.RoomEvent.HUNTER); }
    @GameTest(template = "empty", batch = "adventure_relic", timeoutTicks = 200)
    public static void relicAdventure(GameTestHelper helper) throws Exception { verifyAdventure(helper, cn.saodg.domain.exploration.RoomEvent.RELIC); }
    @GameTest(template = "empty", batch = "adventure_legacy", timeoutTicks = 200)
    public static void legacyAdventure(GameTestHelper helper) throws Exception { verifyAdventure(helper, cn.saodg.domain.exploration.RoomEvent.LEGACY); }
    @GameTest(template = "empty", batch = "adventure_garrison", timeoutTicks = 200)
    public static void garrisonAdventure(GameTestHelper helper) throws Exception { verifyAdventure(helper, cn.saodg.domain.exploration.RoomEvent.GARRISON); }

    private static void verifyAdventure(GameTestHelper helper, cn.saodg.domain.exploration.RoomEvent event) throws Exception {
        var runtime = InstanceService.require(helper.getLevel().getServer()); var snapshot = runtime.content();
        var dungeon = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(1, snapshot.hash(), dungeon.sequences().get("trial"), snapshot.pool(dungeon));
        var room = layout.rooms().stream().filter(r -> snapshot.rooms().get(r.definitionId()).secretScenes().size() == 1).findFirst().orElseThrow();
        var definition = snapshot.rooms().get(room.definitionId());
        var anchor = StructurePlacer.world(3, room, definition, definition.arrival());
        var world = helper.getLevel().getServer().getLevel(InstanceServiceDimension.KEY);
        Map<Long, Boolean> forced = new HashMap<>();
        for (int x = (anchor.getX() >> 4) - 6; x <= (anchor.getX() >> 4) + 6; x++) {
            for (int z = (anchor.getZ() >> 4) - 6; z <= (anchor.getZ() >> 4) + 6; z++) {
                long key = net.minecraft.world.level.ChunkPos.asLong(x, z); forced.put(key, world.getForcedChunks().contains(key));
                world.setChunkForced(x, z, true); world.getChunk(x, z);
            }
        }
        helper.runAfterDelay(20, () -> {
            try { verifyInternal(helper, SecretProgress.Kind.CACHE, event, false); }
            catch (Exception error) { throw new GameTestAssertException("Adventure fixture failed: " + error); }
            finally { forced.forEach((key, value) -> { var chunk = new net.minecraft.world.level.ChunkPos(key); world.setChunkForced(chunk.x, chunk.z, value); }); }
        });
    }

    private static void verify(GameTestHelper helper, SecretProgress.Kind kind, cn.saodg.domain.exploration.RoomEvent eventKind) throws Exception {
        try { verifyInternal(helper, kind, eventKind); }
        catch (Exception error) { cn.saodg.bootstrap.Saodg.LOGGER.error("Secret/event fixture failure", error); throw error; }
    }
    @GameTest(template = "empty", batch = "optional_event", timeoutTicks = 200)
    public static void optionalEventDoesNotBlockClear(GameTestHelper helper) throws Exception {
        verifyInternal(helper, SecretProgress.Kind.CACHE, cn.saodg.domain.exploration.RoomEvent.GUARD, false);
    }
    private static void verifyInternal(GameTestHelper helper, SecretProgress.Kind kind, cn.saodg.domain.exploration.RoomEvent eventKind) throws Exception {
        verifyInternal(helper, kind, eventKind, true);
    }
    private static void verifyInternal(GameTestHelper helper, SecretProgress.Kind kind, cn.saodg.domain.exploration.RoomEvent eventKind, boolean required) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var snapshot = runtime.content();
        var generated = new LayoutGenerator().generate(1, snapshot.hash(), snapshot.dungeons().get("saodg:ruins_01").sequences().get("trial"), snapshot.pool(snapshot.dungeons().get("saodg:ruins_01")));
        var content = snapshot;
        var placed = generated.rooms().stream().filter(room -> content.rooms().get(room.definitionId()).secretScenes().size() == 1).findFirst().orElseThrow();
        int roomIndex = placed.index();
        var definition = snapshot.rooms().get(placed.definitionId());
        if (kind == SecretProgress.Kind.CACHE) {
            var r = definition; var clue = r.secretScenes().get(0);
            definition = new cn.saodg.infrastructure.content.DungeonContent.Room(r.id(), r.kind(), r.shape(), r.height(), r.ports(), r.rotations(),
                    r.parts(), r.spawns(), r.arrival(), r.secrets(), r.controls(), r.bossSeals(), r.puzzle(), r.encounter(), r.boss(), r.json(),
                    r.enemies(), r.health(), r.attack(), r.puzzleScene(), List.of(new cn.saodg.infrastructure.content.DungeonContent.SecretScene(
                            clue.index(), kind, clue.clue(), clue.text())), r.doorY());
            var rooms = new HashMap<>(snapshot.rooms()); rooms.put(definition.id(), definition);
            snapshot = new cn.saodg.infrastructure.content.DungeonContent.Snapshot(snapshot.hash(), rooms, snapshot.dungeons(), snapshot.rewards(), snapshot.encounters(), snapshot.bosses());
        }
        long seed = eventKind.adventure() ? 1 : java.util.stream.LongStream.range(0, 10000).filter(value -> cn.saodg.domain.exploration.RoomEvent.draw(value, roomIndex,
                kind == SecretProgress.Kind.INSCRIPTION, Map.of()) == eventKind).findFirst().orElseThrow();
        var layout = new Layout(seed, snapshot.hash(), generated.rooms(), generated.links());
        var reader = ProcessRecoveryGameTest.login(server, UUID.randomUUID());
        var finder = ProcessRecoveryGameTest.login(server, UUID.randomUUID());
        var record = new RunRecord(UUID.randomUUID(), 3, List.of(reader.player().getUUID(), finder.player().getUUID()), layout,
                snapshot, snapshot.dungeons().get("saodg:ruins_01"), "trial");
        var eventRules = new EnumMap<cn.saodg.domain.exploration.RoomEvent, cn.saodg.domain.exploration.EventSettings.Rule>(cn.saodg.domain.exploration.RoomEvent.class);
        for (var e : cn.saodg.domain.exploration.RoomEvent.values()) { if (e != cn.saodg.domain.exploration.RoomEvent.NONE) { eventRules.put(e, new cn.saodg.domain.exploration.EventSettings.Rule(e == eventKind, required, 25)); } }
        record.eventSettings = new cn.saodg.domain.exploration.EventSettings(100, 1, 30, eventRules); record.interactiveEvents = true;
        record.phase = RunPhase.EXPLORING; record.discovered.add(roomIndex);
        if (eventKind == cn.saodg.domain.exploration.RoomEvent.LEGACY) { finder.player().setHealth(4); }
        var run = new InstanceService.RuntimeRun(record, layout, snapshot);
        var runsField = InstanceService.class.getDeclaredField("runs"); runsField.setAccessible(true);
        var runs = (Map<UUID, InstanceService.RuntimeRun>) runsField.get(runtime);
        var playersField = InstanceService.class.getDeclaredField("playerRuns"); playersField.setAccessible(true);
        var players = (Map<UUID, UUID>) playersField.get(runtime);
        var world = server.getLevel(InstanceServiceDimension.KEY);
        var clue = StructurePlacer.world(3, placed, definition, definition.secretScenes().get(0).clue());
        var cache = StructurePlacer.world(3, placed, definition, definition.secrets().get(0));
        var saved = new HashMap<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>();
        var travel = InstanceService.class.getDeclaredMethod("controlledTeleport", net.minecraft.server.level.ServerPlayer.class,
                net.minecraft.server.level.ServerLevel.class, double.class, double.class, double.class, float.class, float.class);
        travel.setAccessible(true);
        try {
            runs.put(record.id, run);
            for (var actor : List.of(reader, finder)) {
                players.put(actor.player().getUUID(), record.id);
                actor.player().setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            }
            runtime.encounters().entered(run);
            var lastRoomField = EncounterService.class.getDeclaredField("lastRoom"); lastRoomField.setAccessible(true);
            var lastRooms = (Map<Object, Integer>) lastRoomField.get(runtime.encounters());
            var memberKey = Class.forName("cn.saodg.application.EncounterService$MemberKey").getDeclaredConstructors()[0]; memberKey.setAccessible(true);
            for (var actor : List.of(reader, finder)) { lastRooms.put(memberKey.newInstance(record.id, actor.player().getUUID()), roomIndex); }
            for (var pos : List.of(clue, cache)) {
                for (var point : net.minecraft.core.BlockPos.betweenClosed(pos.offset(-2, -1, -2), pos.offset(2, 2, 2))) {
                    var at = point.immutable(); saved.putIfAbsent(at, world.getBlockState(at)); world.setBlock(at, Blocks.AIR.defaultBlockState(), 2);
                }
            }
            world.setBlock(clue, Blocks.GILDED_BLACKSTONE.defaultBlockState(), 2);
            world.setBlock(cache, Blocks.LODESTONE.defaultBlockState(), 2);
            var secrets = runtime.encounters().secrets();
            var events = runtime.encounters().roomEvents();
            travel.invoke(runtime, finder.player(), world, cache.getX() + .5, (double) cache.getY(), cache.getZ() + 2.5, 0F, 0F);
            var clearMethod = EncounterService.class.getDeclaredMethod("completeRoom", InstanceService.RuntimeRun.class, int.class); clearMethod.setAccessible(true);
            clearMethod.invoke(runtime.encounters(), run, roomIndex);
            helper.assertTrue(record.completed.contains(roomIndex) == !required && record.roomEvents.get(roomIndex) == eventKind, "Required event blocks the actual room completion hook");
            helper.assertTrue(RunRecord.load(record.save()).eventSettings.equals(record.eventSettings), "Pending event and its immutable settings survive readback");
            var interaction = runtime.encounters().roomInteraction();
            var view = interaction.view(finder.player());
            helper.assertTrue(view.getBoolean("event_pending") && view.getString("event").equals(eventKind.name().toLowerCase(Locale.ROOT))
                    && view.getBoolean("event_required") == required, "Actual room view shows optional and required pending events");
            String eventAction = "event:" + roomIndex + ":0";
            record.phase = RunPhase.BOSS_ACTIVE;
            helper.assertTrue(events.rejection(finder.player()).equals("saodg.event.unavailable") && !interaction.view(finder.player()).getBoolean("event_pending"), "Boss transition ends exploration event access");
            record.phase = RunPhase.EXPLORING;
            boolean rejectedContext = false;
            try { interaction.action(finder.player(), UUID.randomUUID(), record.revision, eventAction); } catch (IllegalStateException expected) { rejectedContext = true; }
            helper.assertTrue(rejectedContext && !record.completedEvents.contains(roomIndex), "Another run cannot activate this event");
            if (eventKind.adventure()) {
                var arrival = StructurePlacer.world(3, placed, definition, definition.arrival());
                travel.invoke(runtime, finder.player(), world, arrival.getX() + .5, (double) arrival.getY(), arrival.getZ() + .5, 0F, 0F);
                events.interact(finder.player());
                if (eventKind == cn.saodg.domain.exploration.RoomEvent.LEGACY) {
                    helper.assertTrue(record.completedEvents.contains(roomIndex) && finder.player().hasEffect(net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE), "Legacy supplies a real tracked boon after a setback");
                } else if (eventKind == cn.saodg.domain.exploration.RoomEvent.RELIC) {
                    helper.assertTrue(!record.completedEvents.contains(roomIndex), "Accepting a relic never grants an immediate reward");
                    var safe = layout.rooms().stream().filter(r -> r.kind() == Layout.Kind.SAFE).findFirst().orElseThrow();
                    record.discovered.add(safe.index());
                    var at = StructurePlacer.world(3, safe, snapshot.rooms().get(safe.definitionId()), snapshot.rooms().get(safe.definitionId()).arrival());
                    travel.invoke(runtime, finder.player(), world, at.getX() + .5, (double) at.getY(), at.getZ() + .5, 0F, 0F);
                    runtime.encounters().authorizedSkillLocation(run, finder.player());
                    helper.assertTrue(events.rejection(finder.player()).isEmpty() && interaction.view(finder.player()).getBoolean("event_available"), "A safe room exposes the return action");
                    events.interact(finder.player());
                    helper.assertTrue(record.eventExperience() == 0 && !events.rejection(finder.player()).isEmpty(), "Returning a relic is final and cannot award XP");
                } else {
                    var anchor = StructurePlacer.world(3, placed, definition, definition.spawns().isEmpty() ? definition.arrival() : definition.spawns().get(0));
                    for (var point : net.minecraft.core.BlockPos.betweenClosed(anchor.offset(-5, -1, -5), anchor.offset(5, 2, 5))) {
                        var at = point.immutable(); saved.putIfAbsent(at, world.getBlockState(at));
                        world.setBlock(at, at.getY() == anchor.getY() - 1 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), 2);
                    }
                    helper.assertTrue(!record.completedEvents.contains(roomIndex), "Warning never completes a combat event");
                    for (int i = 0; i < 201; i++) { events.tick(run); }
                    helper.assertTrue(!record.managed.isEmpty(), "Event spawns registered enemies after the warning");
                    for (var id : record.managed.keySet()) {
                        var enemy = world.getEntity(id);
                        helper.assertTrue(enemy != null && runtime.isRegisteredEnemy(run, enemy), "Event enemies use real instance registration");
                        enemy.discard();
                    }
                    events.tick(run);
                    helper.assertTrue(!record.completedEvents.contains(roomIndex), "Discarding enemies is not confirmed death");
                    // Inject the death journal here; death cancellation itself has separate combat fixtures.
                    record.confirmedEnemyDeaths.addAll(record.managed.keySet()); events.tick(run);
                    if (eventKind == cn.saodg.domain.exploration.RoomEvent.GARRISON) {
                        helper.assertTrue(!record.completedEvents.contains(roomIndex), "First round offers a real cash-out decision");
                        finder.player().setShiftKeyDown(true); events.interact(finder.player()); finder.player().setShiftKeyDown(false);
                    }
                    helper.assertTrue(record.completedEvents.contains(roomIndex), "Verified round completion awards the event once");
                }
                var restoredEvent = RunRecord.load(record.save());
                helper.assertTrue(restoredEvent.eventExperience() == record.eventExperience(), "Adventure reward survives journal readback");
                int earned = record.eventExperience();
                try { events.interact(finder.player()); } catch (IllegalStateException expected) { }
                helper.assertTrue(earned == record.eventExperience(), "Repeated interaction cannot duplicate adventure XP");
                helper.succeed(); return;
            }
            if (eventKind == cn.saodg.domain.exploration.RoomEvent.WHISPER) {
                interaction.action(finder.player(), record.id, record.revision, eventAction);
                helper.assertTrue(!record.completedEvents.contains(roomIndex) && record.secrets.isEmpty() && record.secretReaders.isEmpty(), "Whisper menu only explains the real discovery requirement");
            } else {
                var arrival = StructurePlacer.world(3, placed, definition, definition.arrival());
                var far = List.of(arrival.offset(8, 0, 0), arrival.offset(-8, 0, 0), arrival.offset(0, 0, 8), arrival.offset(0, 0, -8)).stream()
                        .filter(at -> placed.equals(runtime.encounters().roomAt(run, at))).findFirst().orElseThrow();
                travel.invoke(runtime, finder.player(), world, far.getX() + .5, (double) far.getY(), far.getZ() + .5, 0F, 0F);
                view = interaction.view(finder.player());
                helper.assertTrue(!view.getBoolean("event_available") && view.getString("event_blocker").equals("saodg.event.approach"), "Distant menu shows the same six-block restriction as the command");
                boolean rejectedDistance = false;
                try { interaction.action(finder.player(), record.id, record.revision, eventAction); } catch (IllegalStateException expected) { rejectedDistance = expected.getMessage().equals("saodg.event.approach"); }
                helper.assertTrue(rejectedDistance && !record.completedEvents.contains(roomIndex), "Forged distant button requests cannot finish an event");
                travel.invoke(runtime, finder.player(), world, cache.getX() + .5, (double) cache.getY(), cache.getZ() + 2.5, 0F, 0F);
            }
            if (kind == SecretProgress.Kind.INSCRIPTION) {
                helper.assertTrue(record.secretReaders.isEmpty(), "A whispered hint does not unlock the inscription or credit a decoder");
                helper.assertTrue(secrets.interact(run, placed, definition, finder.player(), cache) && record.secrets.isEmpty(), "Inscription cannot be claimed before reading");
            }
            travel.invoke(runtime, reader.player(), world, clue.getX() + .5, (double) clue.getY(), clue.getZ() + 2.5, 0F, 0F);
            helper.assertTrue(secrets.interact(run, placed, definition, reader.player(), clue), "Physical clue accepts a live member");
            helper.assertTrue(record.actions.isEmpty() && record.secretReaders.get(roomIndex + ":0").equals(reader.player().getUUID()), "Reading journals the first decoder without awarding participation");
            secrets.recall(reader.player());
            var restored = RunRecord.load(record.save());
            helper.assertTrue(restored.secretReaders.equals(record.secretReaders), "Reader survives run readback");
            secrets = new SecretService(server, runtime, runtime.encounters()); // Rebuilding the service must retain decoded clues.
            helper.assertTrue(secrets.interact(run, placed, definition, reader.player(), clue), "Repeated read is harmless");
            helper.assertTrue(secrets.interact(run, placed, definition, finder.player(), cache), "Another member may find the decoded cache");
            helper.assertTrue(record.secrets.size() == 1 && record.actions.getOrDefault(reader.player().getUUID(), 0) == (kind == SecretProgress.Kind.INSCRIPTION ? 1 : 0)
                    && record.actions.get(finder.player().getUUID()) == (kind == SecretProgress.Kind.INSCRIPTION ? 2 : 1), "Inscription credits decoder/finder once; optional hint credits only finder");
            secrets.interact(run, placed, definition, finder.player(), cache);
            helper.assertTrue(record.secrets.size() == 1 && record.actions.get(finder.player().getUUID()) == (kind == SecretProgress.Kind.INSCRIPTION ? 2 : 1), "Duplicate clicks never add score or actions");
            var effectType = eventKind == cn.saodg.domain.exploration.RoomEvent.GUARD ? net.minecraft.world.effect.MobEffects.DAMAGE_RESISTANCE : net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED;
            var retained = new net.minecraft.world.effect.MobEffectInstance(effectType, 1200, 1);
            reader.player().addEffect(retained);
            if (kind == SecretProgress.Kind.CACHE) {
                var arrival = StructurePlacer.world(3, placed, definition, definition.arrival());
                travel.invoke(runtime, finder.player(), world, arrival.getX() + .5, (double) arrival.getY(), arrival.getZ() + .5, 0F, 0F);
                helper.assertTrue(interaction.view(finder.player()).getBoolean("event_available"), "Menu becomes available at the real arrival point");
                interaction.action(finder.player(), record.id, record.revision, eventAction);
            }
            helper.assertTrue(record.completed.contains(roomIndex) && record.completedEvents.contains(roomIndex) && record.eventExperience() == 25, "Completing event opens room once and earns frozen bonus");
            helper.assertTrue(!interaction.view(finder.player()).getBoolean("event_pending"), "Completed events no longer offer a claim button");
            int actionsBeforeRepeat = record.actions.getOrDefault(finder.player().getUUID(), 0);
            boolean rejectedRepeat = false;
            try { interaction.action(finder.player(), record.id, record.revision, eventAction); } catch (IllegalStateException expected) { rejectedRepeat = true; }
            helper.assertTrue(rejectedRepeat && record.eventExperience() == 25 && record.actions.getOrDefault(finder.player().getUUID(), 0) == actionsBeforeRepeat, "Duplicate menu actions never grant experience or participation twice");
            helper.assertTrue(record.roomEvents.get(roomIndex) == eventKind, "Eligible clear seals the deterministic event");
            helper.assertTrue(RunRecord.load(record.save()).roomEvents.equals(record.roomEvents), "Event identity survives save/readback");
            events.cleared(run, roomIndex);
            if (kind == SecretProgress.Kind.CACHE) {
                helper.assertTrue(finder.player().hasEffect(effectType), "Fleet event applies an actual boon");
                events.closed(record.id);
                helper.assertTrue(!finder.player().hasEffect(effectType)
                        && reader.player().getEffect(effectType).getAmplifier() == 1,
                        "Closing removes only event boons and retains preexisting effects");
            }
            reader.player().removeEffect(effectType);
            var rewardState = new CompoundTag(); rewardState.put("rewards", new ListTag()); rewardState.put("outbox", new ListTag());
            var rewardService = new RewardService(server, rewardState, () -> {}, () -> true, (cn.saodg.api.RewardTransactionPort) null);
            var profile = new cn.saodg.domain.reward.RewardProfile("event-test", List.of(), List.of(new cn.saodg.domain.reward.RewardProfile.Chest("common", 0, 0, List.of())));
            var completion = new RewardService.Completion(record.id, record.dungeonId, "trial", record.contentHash, 300, 1000,
                    Map.of(finder.player().getUUID(), new RewardService.Evidence(1000, 1)), 0, 0, cn.saodg.domain.reward.RewardTuning.DEFAULT, record.eventExperience());
            rewardService.prepareCompletionForPort(completion, profile, "saodg:native", true);
            rewardService.prepareCompletionForPort(completion, profile, "saodg:native", true);
            var base = rewardService.offers(finder.player().getUUID()).stream().filter(o -> o.kind() == cn.saodg.domain.reward.RewardOperation.Kind.BASE).toList();
            helper.assertTrue(base.size() == 1 && base.get(0).choices().get("base").dungeonXp() == 145, "Event XP enters the single durable base offer without replay duplicates");
            var old = record.save(); old.remove("secret_readers");
            helper.assertTrue(RunRecord.load(old).secretReaders.isEmpty(), "Legacy records start without invented clues");
            var invalid = record.save(); invalid.getList("secret_readers", Tag.TAG_COMPOUND).getCompound(0).putUUID("reader", UUID.randomUUID());
            boolean rejected = false; try { RunRecord.load(invalid); } catch (java.io.IOException expected) { rejected = true; }
            helper.assertTrue(rejected, "An outsider cannot be restored as decoder");
            invalid = record.save();
            var eventList = invalid.getList("room_events", Tag.TAG_COMPOUND);
            eventList.add(eventList.getCompound(0).copy());
            rejected = false; try { RunRecord.load(invalid); } catch (java.io.IOException expected) { rejected = true; }
            helper.assertTrue(rejected, "Duplicate lottery results cannot be restored");
        } finally {
            saved.forEach((at, state) -> world.setBlock(at, state, 2));
            for (var id : record.managed.keySet()) { var entity = world.getEntity(id); if (entity != null) { entity.discard(); } }
            runs.remove(record.id); runtime.encounters().closed(record.id, record.members);
            for (var actor : List.of(reader, finder)) {
                players.remove(actor.player().getUUID()); server.getPlayerList().remove(actor.player()); actor.channel().close();
            }
            runtime.checkpoint();
        }
        helper.succeed();
    }
}
