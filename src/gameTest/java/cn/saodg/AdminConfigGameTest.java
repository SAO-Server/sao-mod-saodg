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
            service.apply(first, revision, Map.of("presentation.uiSyncIntervalTicks", "12", "rewards.mathBonusXp", "37"));
            helper.assertTrue(SaodgConfig.UI_SYNC_INTERVAL_TICKS.get() == 12 && SaodgConfig.MATH_BONUS_XP.get() == 37, "Both validated entries apply together");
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
            helper.assertTrue(AdminConfigCatalog.entries().size() == 36, "Every supported server setting is in the explicit allowlist");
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
            var persisted = record.save(); helper.assertTrue(RunRecord.load(persisted).rewardTuning.equals(tuning), "Run record freezes every XP parameter");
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
            buffer.clear(); buffer.writeVarLong(4); buffer.writeBoolean(true); buffer.writeUtf("a".repeat(64)); buffer.writeVarInt(49);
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
