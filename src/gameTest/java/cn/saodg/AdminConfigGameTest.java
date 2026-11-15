package cn.saodg;

import cn.saodg.application.*;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.reward.*;
import cn.saodg.infrastructure.persistence.*;
import cn.saodg.platform.forge.*;
import cn.saodg.platform.forge.network.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.*;
import java.nio.file.Files;
import java.util.*;

@GameTestHolder("saodg_config")
@PrefixGameTestTemplate(false)
public final class AdminConfigGameTest {
    @GameTest(template = "empty", batch = "death_risk_confirmation", timeoutTicks = 200)
    public static void eachMemberMustAcknowledgeLossAndRosterRevisionInvalidatesConsent(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var instances = InstanceService.require(server);
        var actor = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2, 2, 2)));
        var guest = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(4, 2, 2)));
        boolean floors = SaodgConfig.REQUIRE_SAO_FLOORS.get();
        var keep = actor.player().level().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY);
        boolean previous = keep.get();
        try {
            SaodgConfig.REQUIRE_SAO_FLOORS.set(false); keep.set(false, server);
            instances.createLobby(actor.player(), "trial"); instances.invite(actor.player(), guest.player());
            instances.joinLobby(guest.player(), actor.player().getUUID());
            var lobby = instances.lobbyFor(actor.player().getUUID());
            rejected(helper, () -> instances.confirm(actor.player(), lobby.revision()));
            instances.confirm(actor.player(), lobby.revision(), true);
            helper.assertTrue(instances.deathRiskConfirmed(actor.player(), instances.lobbyFor(actor.player().getUUID())), "Readiness records this player's explicit loss acknowledgement");
            helper.assertTrue(!instances.deathRiskConfirmed(guest.player(), lobby), "Leader consent never acknowledges risk for a different member");
            rejected(helper, () -> instances.confirm(guest.player(), lobby.revision()));
            instances.confirm(guest.player(), lobby.revision(), true);
            var changed = instances.configure(actor.player(), "extreme");
            helper.assertTrue(!instances.deathRiskConfirmed(actor.player(), changed), "Difficulty change invalidates previous consent");
            SaodgConfig.REQUIRE_SAO_FLOORS.set(true);
            helper.assertTrue(instances.progression().rejection(actor.player(), instances.content().dungeons().get("saodg:ruins_01"), "standard").equals("saodg.progression.floor_unavailable"), "Missing FTB progress cannot silently unlock entry, even in development mode");
            var tuning = new cn.saodg.domain.encounter.EncounterTuning("minecraft:husk", 7, 2, 3, false);
            helper.assertTrue(EncounterTuningCodec.load(EncounterTuningCodec.save(tuning)).equals(tuning), "Frozen encounter configuration survives journal round-trip");
            var extreme = new RewardTuning(120, 240, 420, 60, 30, 900);
            helper.assertTrue(RewardTuningCodec.load(RewardTuningCodec.save(extreme)).maximum("extreme") == 900, "Extreme reward amount survives readback");
            helper.succeed();
        } finally {
            if (instances.lobbyFor(actor.player().getUUID()) != null) { instances.leave(actor.player()); }
            if (instances.lobbyFor(guest.player().getUUID()) != null) { instances.leave(guest.player()); }
            SaodgConfig.REQUIRE_SAO_FLOORS.set(floors); keep.set(previous, server);
            server.getPlayerList().remove(actor.player()); actor.channel().finishAndReleaseAll();
            server.getPlayerList().remove(guest.player()); guest.channel().finishAndReleaseAll();
        }
    }
    @GameTest(template = "empty", batch = "admin_config", timeoutTicks = 1000)
    public static void administratorsShareVersionedAtomicPersistedSettingsAndNonOperatorsCannotWrite(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var instances = InstanceService.require(server); var service = instances.adminConfig();
        var a = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2, 2, 2)));
        var b = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(4, 2, 2)));
        var outsider = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(6, 2, 2)));
        var before = new LinkedHashMap<AdminConfigCatalog.Entry, Object>(); AdminConfigCatalog.entries().forEach(e -> before.put(e, e.value().get()));
        // GameTestServer's default operator level is not the dedicated server's configured level.
        for (var actor : List.of(a, b)) {
            server.getPlayerList().getOps().add(new net.minecraft.server.players.ServerOpListEntry(actor.player().getGameProfile(), 2, false));
        }
        try {
            var first = a.player().createCommandSourceStack(); var second = b.player().createCommandSourceStack();
            helper.assertTrue(a.player().hasPermissions(2) && b.player().hasPermissions(2), "Use genuine level-two operators in this isolated server");
            String revision = service.revision(first);
            rejected(helper, () -> service.apply(outsider.player().createCommandSourceStack(), revision, Map.of("presentation.uiSyncIntervalTicks", "12")));
            var forged = new ServerPlayer(server, helper.getLevel(), a.player().getGameProfile());
            rejected(helper, () -> service.snapshot(forged.createCommandSourceStack(), ""));
            service.apply(first, revision, Map.of("presentation.uiSyncIntervalTicks", "12", "rewards.mathBonusXp", "37", "spawning.bodySpacing", "0.75", "spawning.avoidPlayersRadius", "8", "spawning.rangedHighGround", "false"));
            helper.assertTrue(SaodgConfig.UI_SYNC_INTERVAL_TICKS.get() == 12 && SaodgConfig.MATH_BONUS_XP.get() == 37, "Validated entries apply together");
            helper.assertTrue(SaodgConfig.SPAWN_BODY_SPACING.get() == .75 && SaodgConfig.SPAWN_AVOID_PLAYERS_RADIUS.get() == 8
                    && !SaodgConfig.SPAWN_RANGED_HIGH_GROUND.get(), "Spawn preferences reach authoritative server config");
            rejected(helper, () -> service.apply(second, revision, Map.of("rewards.mathBonusXp", "99")));
            helper.assertTrue(SaodgConfig.MATH_BONUS_XP.get() == 37, "Second operator cannot overwrite a stale snapshot");
            String current = service.revision(first);
            rejected(helper, () -> service.apply(first, current, Map.of("presentation.uiSyncIntervalTicks", "14", "dungeon.blockChangesPerTick", "9000")));
            rejected(helper, () -> service.apply(first, current, Map.of("../../other-config", "true")));
            rejected(helper, () -> service.apply(first, current, Map.of("safeReturn.hubX", "NaN")));
            rejected(helper, () -> service.apply(first, current, Map.of("safeReturn.hubDimension", InstanceServiceDimension.KEY.location().toString())));
            helper.assertTrue(SaodgConfig.UI_SYNC_INTERVAL_TICKS.get() == 12 && current.equals(service.revision(first)), "Invalid batch never partially updates config or revision");
            var file = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("serverconfig/saodg-server.toml");
            helper.assertTrue(Files.isRegularFile(file) && java.util.regex.Pattern.compile("(?m)^\\s*mathBonusXp\\s*=\\s*37\\s*$").matcher(Files.readString(file)).find(), "Save reaches the actual world's server config TOML");
            SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(true);
            instances.createLobby(a.player(), "trial");
            String busyRevision = service.revision(first);
            rejected(helper, () -> service.apply(first, busyRevision, Map.of("presentation.uiSyncIntervalTicks", "14", "dungeon.maxPlayers", "3")));
            helper.assertTrue(SaodgConfig.UI_SYNC_INTERVAL_TICKS.get() == 12, "Busy idle-only entry rejects the entire mixed transaction");
            service.apply(first, busyRevision, Map.of("presentation.uiSyncIntervalTicks", "14", "rewards.mathBonusXp", "45"));
            helper.assertTrue(service.snapshot(second, "").getBoolean("busy") && SaodgConfig.MATH_BONUS_XP.get() == 45, "Live and new-run policies remain adjustable while a lobby exists");
            instances.leave(a.player());
            helper.assertTrue(server.getCommands().performPrefixedCommand(first, "saodg admin config set safeReturn.hubDimension minecraft:overworld") == 1,
                    "Console-compatible setting parser accepts a complete dimension resource ID");
            server.getPlayerList().deop(b.player().getGameProfile());
            rejected(helper, () -> service.apply(second, service.revision(first), Map.of("presentation.uiSyncIntervalTicks", "18")));
            helper.assertTrue(SaodgConfig.UI_SYNC_INTERVAL_TICKS.get() == 14, "Revoking OP invalidates a previously opened editor and cached command source");
            var supported = new HashSet<String>();
            for (var field : SaodgConfig.class.getDeclaredFields()) {
                if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())
                        || !net.minecraftforge.common.ForgeConfigSpec.ConfigValue.class.isAssignableFrom(field.getType())) { continue; }
                field.setAccessible(true);
                var value = (net.minecraftforge.common.ForgeConfigSpec.ConfigValue<?>) field.get(null);
                supported.add(String.join(".", value.getPath()));
            }
            // This opt-in local-world performance switch is deliberately not
            // exposed by the shared administrator editor.
            supported.remove(String.join(".", SaodgConfig.SINGLEPLAYER_BACKGROUND_PREGENERATION.getPath()));
            SaodgConfig.DIFFICULTY.values().forEach(settings -> List.of(settings.requiredFloor(), settings.enemyType(), settings.enemyCount(),
                    settings.healthMultiplier(), settings.attackMultiplier(), settings.supportMobs())
                    .forEach(value -> supported.add(String.join(".", value.getPath()))));
            SaodgConfig.EVENTS.values().forEach(rule -> List.of(rule.enabled(), rule.required(), rule.experience())
                    .forEach(value -> supported.add(String.join(".", value.getPath()))));
            helper.assertTrue(AdminConfigCatalog.entries().stream().map(AdminConfigCatalog.Entry::key).collect(java.util.stream.Collectors.toSet()).equals(supported)
                    && AdminConfigCatalog.entry("dungeon.backgroundPregeneration") != null
                    && AdminConfigCatalog.entry("dungeon.backgroundBlockChangesPerTick") != null, "Every supported server setting is in the explicit allowlist");
            helper.succeed();
        } finally {
            if (instances.lobbyFor(a.player().getUUID()) != null) { instances.leave(a.player()); }
            before.forEach(AdminConfigCatalog.Entry::set); SaodgConfig.SPEC.save();
            server.getPlayerList().deop(a.player().getGameProfile()); server.getPlayerList().deop(b.player().getGameProfile());
            for (var actor : List.of(a, b, outsider)) { server.getPlayerList().remove(actor.player()); actor.channel().close(); }
        }
    }

    @GameTest(template = "empty", batch = "admin_reward_policy", timeoutTicks = 1000)
    public static void frozenRewardPolicySurvivesReadbackAndRejectsRerolledCompletion(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var instances = InstanceService.require(server);
        var actor = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2, 2, 2)));
        var player = actor.player();
        try {
            var tuning = new RewardTuning(600, 1200, 2400, 17, 9);
            var snapshot = instances.content(); var dungeon = snapshot.dungeons().get("saodg:ruins_01");
            var layout = new LayoutGenerator().generate(8, snapshot.hash(), dungeon.sequences().get("trial"), snapshot.pool(dungeon));
            var record = new RunRecord(UUID.randomUUID(), 0, List.of(player.getUUID()), layout, snapshot, dungeon, "trial"); record.rewardTuning = tuning;
            record.encounterTuning = new cn.saodg.domain.encounter.EncounterTuning("minecraft:spider", 6, 2, 3, false);
            var persisted = record.save(); helper.assertTrue(RunRecord.load(persisted).rewardTuning.equals(tuning), "Run record freezes every XP parameter");
            helper.assertTrue(RunRecord.load(persisted).encounterTuning.equals(record.encounterTuning), "Run journal freezes the entire encounter policy");
            persisted.remove("encounter_tuning");
            helper.assertTrue(RunRecord.load(persisted).encounterTuning.equals(cn.saodg.domain.encounter.EncounterTuning.DEFAULT), "Historical runs keep their original unscaled encounter behavior");
            persisted.remove("reward_tuning"); helper.assertTrue(RunRecord.load(persisted).rewardTuning.equals(RewardTuning.DEFAULT), "Old run journals keep the historical XP policy");
            var malformed = RewardTuningCodec.save(tuning); malformed.putInt("version", 2);
            rejected(helper, () -> RewardTuningCodec.load(malformed));
            var state = new CompoundTag(); state.put("rewards", new ListTag()); state.put("outbox", new ListTag());
            var disk = new AtomicNbtStore(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("data/admin_reward_" + UUID.randomUUID() + ".nbt"));
            var owner = new NativeRewardTransactionPort(PlayerSaveBarrier.nativeFiles(server));
            var rewards = new RewardService(server, state, () -> disk.save(state), () -> true, owner);
            var evidence = Map.of(player.getUUID(), new RewardService.Evidence(1000, 1));
            var completion = new RewardService.Completion(record.id, dungeon.id(), "trial", snapshot.hash(), 300, 1000, evidence, 1, 2, tuning);
            var profile = new RewardProfile("admin-config-test", List.of(), List.of(new RewardProfile.Chest("common", 0, 0, List.of())));
            rewards.prepareCompletionForPort(completion, profile, owner.id(), true);
            var offer = rewards.offers(player.getUUID()).stream().filter(o -> o.kind() == RewardOperation.Kind.BASE).findFirst().orElseThrow();
            long before = NativeRewardTransactionPort.dungeonData(player).getCompound("progress").getLong("dungeon_xp");
            helper.assertTrue(offer.choices().get("base").dungeonXp() == 635, "Custom base/circuit/math parameters produce exactly frozen XP");
            helper.assertTrue(rewards.claim(player, offer.id(), "base", 0).status() == RewardService.Status.APPLIED, "Actual player-save transaction applies once");
            var saved = disk.load(); var restored = new RewardService(server, saved, () -> disk.save(saved), () -> true, owner);
            restored.prepareCompletionForPort(completion, profile, owner.id(), true);
            helper.assertTrue(restored.claim(player, offer.id(), "base", 0).status() == RewardService.Status.ALREADY_APPLIED
                    && NativeRewardTransactionPort.dungeonData(player).getCompound("progress").getLong("dungeon_xp") == before + 635, "Journal replay cannot pay configured XP twice");
            rejected(helper, () -> {
                try { restored.prepareCompletionForPort(new RewardService.Completion(record.id, dungeon.id(), "trial", snapshot.hash(), 300, 1000, evidence, 1, 2, RewardTuning.DEFAULT), profile, owner.id(), true); }
                catch (RuntimeException error) { throw error; } catch (Exception error) { throw new RuntimeException(error); }
            });
            helper.succeed();
        } finally { server.getPlayerList().remove(player); actor.channel().close(); }
    }

    @GameTest(template = "empty", batch = "admin_config_wire")
    public static void configPacketsRoundTripAndRejectDuplicateOrOversizedChanges(GameTestHelper helper) {
        var buffer = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            var request = new AdminConfigRequest(3, true, "a".repeat(64), Map.of("rewards.mathBonusXp", "45"));
            request.encode(buffer); helper.assertTrue(request.equals(AdminConfigRequest.decode(buffer)), "Bounded intent survives wire encoding");
            buffer.clear(); buffer.writeVarLong(4); buffer.writeBoolean(true); buffer.writeUtf("a".repeat(64)); buffer.writeVarInt(2);
            buffer.writeUtf("rewards.mathBonusXp"); buffer.writeUtf("45"); buffer.writeUtf("rewards.mathBonusXp"); buffer.writeUtf("46");
            rejected(helper, () -> AdminConfigRequest.decode(buffer));
            buffer.clear(); buffer.writeVarLong(4); buffer.writeBoolean(true); buffer.writeUtf("a".repeat(64)); buffer.writeVarInt(AdminConfigRequest.MAX_EDITS + 1);
            rejected(helper, () -> AdminConfigRequest.decode(buffer));
            var root = new CompoundTag(); root.putString("status", "saodg.config.saved");
            var view = new AdminConfigView(3, false, root); root.putString("status", "changed");
            helper.assertTrue(view.data().getString("status").equals("saodg.config.saved"), "Server projection is defensively copied");
            buffer.clear(); view.encode(buffer); helper.assertTrue(AdminConfigView.decode(buffer).data().equals(view.data()), "Admin view preserves its exact payload");
            helper.succeed();
        } finally { buffer.release(); }
    }
    private static void rejected(GameTestHelper helper, Runnable action) {
        boolean rejected = false; try { action.run(); } catch (RuntimeException expected) { rejected = true; }
        helper.assertTrue(rejected, "Invalid, unauthorized or stale request must be rejected");
    }
}
