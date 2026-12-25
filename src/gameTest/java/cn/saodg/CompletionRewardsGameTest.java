package cn.saodg;

import cn.saodg.api.NativeExperiencePort;
import cn.saodg.application.CompletionExperiencePlan;
import cn.saodg.application.NativeExperienceService;
import cn.saodg.application.ProgressionService;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.NativeExperienceRecord;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.platform.forge.NativeItemReturnPort;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** The injected owner tests the journal/payment boundary; it is not the installed SAO implementation. */
@GameTestHolder("saodg_completion_rewards")
@PrefixGameTestTemplate(false)
public final class CompletionRewardsGameTest {
    private static final class Owner implements NativeExperiencePort {
        private final PlayerSaveBarrier saves;
        private int applications;
        private boolean failConfirmation = true;
        private Owner(PlayerSaveBarrier saves) { this.saves = saves; }
        public boolean available() { return true; }
        public String id() { return "saodg:completion_fixture"; }
        public String readiness(ServerPlayer player) { return ""; }
        public Receipt receipt(ServerPlayer player, NativeExperienceRecord entry) {
            var tag = player.getPersistentData().getCompound("completion_fixture");
            if (!tag.contains(entry.id.toString())) { return Receipt.NONE; }
            return tag.getString(entry.id.toString()).equals(entry.fingerprint) ? Receipt.MATCH : Receipt.CONFLICT;
        }
        public Plan prepare(ServerPlayer player, NativeExperienceRecord entry) {
            var before = new CompoundTag(); before.putInt("xp", player.getPersistentData().getInt("completion_fixture_xp"));
            return new Plan(before, NativeItemReturnPort.inventoryHash(player), before.getInt("xp") + entry.amount);
        }
        public boolean saveBaseline(ServerPlayer player, NativeExperienceRecord entry, Plan plan) throws Exception {
            saves.save(player); return saves.read(player.getUUID()) != null;
        }
        public void apply(ServerPlayer player, NativeExperienceRecord entry) {
            applications++;
            player.getPersistentData().putInt("completion_fixture_xp", entry.expectedXp);
            var receipts = player.getPersistentData().getCompound("completion_fixture"); receipts.putString(entry.id.toString(), entry.fingerprint);
            player.getPersistentData().put("completion_fixture", receipts);
        }
        public Confirmation saveAndConfirm(ServerPlayer player, NativeExperienceRecord entry) throws Exception {
            saves.save(player);
            if (failConfirmation) { failConfirmation = false; return Confirmation.UNCONFIRMED; }
            var disk = saves.read(player.getUUID()).getCompound("ForgeData");
            return disk.getInt("completion_fixture_xp") == entry.expectedXp
                    && disk.getCompound("completion_fixture").getString(entry.id.toString()).equals(entry.fingerprint)
                    ? Confirmation.CONFIRMED : Confirmation.CONFLICT;
        }
        public boolean freshBefore(ServerPlayer player, NativeExperienceRecord entry) { return false; }
        public void prune(ServerPlayer player, NativeExperienceRecord entry) {}
    }

    @GameTest(template = "empty")
    public static void certifiedBonusRecoversAfterPlayerSaveWithoutRepeatingPayment(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer();
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var channel = new io.netty.channel.embedded.EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
        connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(net.minecraft.network.ConnectionProtocol.PLAY);
        net.minecraftforge.network.NetworkHooks.registerServerLoginChannel(connection,
                new net.minecraft.network.protocol.handshake.ClientIntentionPacket("completion-test", 0, net.minecraft.network.ConnectionProtocol.LOGIN));
        var player = new ServerPlayer(server, helper.getLevel(), new GameProfile(UUID.randomUUID(), "completion_xp"));
        server.getPlayerList().placeNewPlayer(connection, player);
        try {
            var result = result(player.getUUID());
            helper.assertTrue(CompletionExperiencePlan.read(result).isEmpty(), "Never backfill XP for historical clears");
            ProgressionService.certify(result); CompletionExperiencePlan.stamp(result, "saodg:completion_fixture");
            var resultFile = new AtomicNbtStore(server.getWorldPath(LevelResource.ROOT).resolve("data/completion_fixture_" + UUID.randomUUID() + ".nbt"));
            resultFile.save(result);
            var requests = CompletionExperiencePlan.read(resultFile.load());
            helper.assertTrue(requests.size() == 1 && requests.get(0).player.equals(player.getUUID()) && requests.get(0).amount == 360,
                    "Standard full clear freezes a personal bonus; AFK and short attendance are excluded");
            var owner = new Owner(PlayerSaveBarrier.nativeFiles(server)); var confirmed = new AtomicBoolean(false);
            var directory = server.getWorldPath(LevelResource.ROOT).resolve("data/completion_xp_fixture_" + UUID.randomUUID());
            var service = new NativeExperienceService(server, owner, () -> true, entry -> false,
                    entry -> confirmed.get() && requests.get(0).fingerprint.equals(entry.fingerprint), (run, recipient) -> true, directory);
            boolean refused = false;
            try { service.enqueueCompletion(requests.get(0)); } catch (IOException expected) { refused = true; }
            helper.assertTrue(refused && service.pending(player.getUUID()) == 0, "No bonus before the result checkpoint is certified");
            confirmed.set(true); service.enqueueCompletion(requests.get(0));
            service.enqueueCompletion(CompletionExperiencePlan.read(resultFile.load()).get(0));
            var id = requests.get(0).id;
            helper.assertTrue(service.pending(player.getUUID()) == 1, "Repeated completion cannot create a second request");
            var impostor = new ServerPlayer(server, helper.getLevel(), new GameProfile(player.getUUID(), "impostor"));
            helper.assertTrue(!service.claim(impostor, id).confirmed(), "Only the real online recipient may claim");
            helper.assertTrue(!service.claim(player, id).confirmed() && owner.applications == 1
                    && player.getPersistentData().getInt("completion_fixture_xp") == 360, "A saved but unacknowledged application remains one payment");
            var recovered = new NativeExperienceService(server, owner, () -> true, entry -> false, entry -> true, (run, recipient) -> true, directory);
            recovered.enqueueCompletion(CompletionExperiencePlan.read(resultFile.load()).get(0));
            helper.assertTrue(recovered.claim(player, id).confirmed() && owner.applications == 1 && recovered.pending(player.getUUID()) == 0,
                    "Journal reload acknowledges the saved receipt without paying again");
            for (int i = 0; i < 10; i++) { helper.assertTrue(recovered.claim(player, id).confirmed(), "Confirmed replay is harmless"); }
            helper.assertTrue(owner.applications == 1 && recovered.canRelease(result.getUUID("id")), "One payment survives repeated claims and map release");
            var corrupt = result.copy(); corrupt.putInt("completion_xp_amount", 721); refused = false;
            try { CompletionExperiencePlan.read(corrupt); } catch (IOException expected) { refused = true; }
            helper.assertTrue(refused, "Corrupted amounts never expand the frozen bonus");
            helper.succeed();
        } finally { server.getPlayerList().remove(player); channel.finishAndReleaseAll(); }
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void itemAndDungeonXpReceiptsStillRecoverAtomically(GameTestHelper helper) throws Exception {
        RewardGameTest.nativeTransactionsAndActualDiskFaultRecovery(helper);
    }

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void centerPlacementPreservesObstructionsAndInstanceBoundaries(GameTestHelper helper) throws Exception {
        var level = helper.getLevel().getServer().getLevel(cn.saodg.platform.forge.InstanceServiceDimension.KEY);
        int cellSize = cn.saodg.bootstrap.Saodg.CONTENT.snapshot().rooms().values().iterator().next().shape().cellSize();
        int stride = cellSize + 1;
        int x = (2 * 1024 + cn.saodg.domain.layout.Layout.BOSS_ARENA_ORIGIN.x() * stride + cellSize / 2) >> 4;
        int z = (cn.saodg.domain.layout.Layout.BOSS_ARENA_ORIGIN.z() * stride + cellSize / 2) >> 4;
        for (int dx = -1; dx <= 1; dx++) { for (int dz = -1; dz <= 1; dz++) { level.setChunkForced(x + dx, z + dz, true); } }
        helper.runAfterDelay(20, () -> {
            try { verifyCenterPlacement(helper); }
            catch (Exception error) { throw new IllegalStateException(error); }
            finally { for (int dx = -1; dx <= 1; dx++) { for (int dz = -1; dz <= 1; dz++) { level.setChunkForced(x + dx, z + dz, false); } } }
        });
    }
    private static void verifyCenterPlacement(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var instances = cn.saodg.application.InstanceService.require(server);
        var level = server.getLevel(cn.saodg.platform.forge.InstanceServiceDimension.KEY); var snapshot = instances.content();
        var definition = snapshot.rooms().values().stream().filter(r -> r.kind() == cn.saodg.domain.layout.Layout.Kind.BOSS)
                .sorted(java.util.Comparator.comparing(cn.saodg.infrastructure.content.DungeonContent.Room::id)).findFirst().orElseThrow();
        var blood = snapshot.rooms().values().stream().filter(r -> r.kind() == cn.saodg.domain.layout.Layout.Kind.OUTPOST)
                .sorted(java.util.Comparator.comparing(cn.saodg.infrastructure.content.DungeonContent.Room::id)).findFirst().orElseThrow();
        var originals = new java.util.LinkedHashMap<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>();
        var chestEntities = new java.util.ArrayList<net.minecraft.world.entity.Entity>();
        try {
            for (int rotation = 0; rotation < 4; rotation++) {
                var shape = definition.shape().rotate(rotation);
                var placed = new cn.saodg.domain.layout.Layout.PlacedRoom(1, definition.id(), cn.saodg.domain.layout.Layout.Kind.BOSS,
                        cn.saodg.domain.layout.Layout.BOSS_ARENA_ORIGIN, rotation, shape, definition.template().ports());
                var entry = new cn.saodg.domain.layout.Layout.PlacedRoom(0, blood.id(), cn.saodg.domain.layout.Layout.Kind.OUTPOST,
                        new cn.saodg.domain.layout.Cell(0, 0), 0, blood.shape(), blood.template().ports());
                var layout = new cn.saodg.domain.layout.Layout(17, snapshot.hash(), java.util.List.of(entry, placed),
                        java.util.List.of(new cn.saodg.domain.layout.Layout.Link(0, "boss_portal", 1, "portal_arrival", true, true)));
                var record = new cn.saodg.infrastructure.persistence.RunRecord(UUID.randomUUID(), 2, java.util.List.of(UUID.randomUUID()),
                        layout, snapshot, snapshot.dungeons().get("saodg:ruins_01"), "trial");
                record.phase = cn.saodg.domain.run.RunPhase.SETTLING;
                var run = new cn.saodg.application.InstanceService.RuntimeRun(record, layout, snapshot);
                var center = cn.saodg.platform.forge.RewardChestScene.center(run, placed);
                boolean refused = false;
                try { cn.saodg.platform.forge.RewardChestScene.place(instances, run, helper.getLevel(), cn.saodg.platform.forge.block.RewardChestTier.COMMON); }
                catch (IOException expected) { refused = true; }
                helper.assertTrue(refused, "Never furnish the overworld at matching instance coordinates");
                for (int dx = -6; dx <= 6; dx++) { for (int dz = -6; dz <= 6; dz++) { for (int dy = -3; dy <= 6; dy++) {
                    var at = center.offset(dx, dy, dz); originals.putIfAbsent(at, level.getBlockState(at));
                    level.setBlock(at, (dy == -1 ? net.minecraft.world.level.block.Blocks.STONE : net.minecraft.world.level.block.Blocks.AIR).defaultBlockState(), 2);
                } } }
                var tier = cn.saodg.platform.forge.block.RewardChestTier.AZURE;
                var chest = cn.saodg.platform.forge.RewardChestScene.place(instances, run, level, tier);
                chestEntities.add(level.getEntity(run.rewardChestEntity));
                helper.assertTrue(chest.equals(center) && level.getEntity(run.rewardChestEntity) instanceof cn.saodg.platform.forge.entity.DungeonRewardChest box && box.tier() == tier && level.getBlockState(chest).isAir(),
                        "Clear room selects its exact physical center after rotation " + rotation);
                run.rewardChest = chest;
                helper.assertTrue(cn.saodg.platform.forge.RewardChestScene.place(instances, run, level, tier).equals(chest), "Replay reuses the registered chest");
                run.rewardChest = null; level.getEntity(run.rewardChestEntity).discard(); run.rewardChestEntity = null;
                for (int dy = -2; dy <= 6; dy++) { level.setBlock(center.above(dy), net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK.defaultBlockState(), 2); }
                var fallback = cn.saodg.platform.forge.RewardChestScene.place(instances, run, level, tier);
                chestEntities.add(level.getEntity(run.rewardChestEntity));
                helper.assertTrue(fallback.getX() != center.getX() || fallback.getZ() != center.getZ(), "An obstructed column uses a nearby safe site");
                for (int dy = -2; dy <= 6; dy++) { helper.assertTrue(level.getBlockState(center.above(dy)).is(net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK), "Never carve the center obstruction"); }
                level.getEntity(run.rewardChestEntity).discard(); run.rewardChestEntity = null; run.rewardChest = null;
                for (int dx = -6; dx <= 6; dx++) { for (int dz = -6; dz <= 6; dz++) { for (int dy = -2; dy <= 6; dy++) {
                    level.setBlock(center.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK.defaultBlockState(), 2);
                } } }
                refused = false;
                try { cn.saodg.platform.forge.RewardChestScene.place(instances, run, level, tier); } catch (IOException expected) { refused = true; }
                helper.assertTrue(refused, "No safe center area must fail without placing into another instance");
            }
            helper.succeed();
        } finally { chestEntities.stream().filter(java.util.Objects::nonNull).forEach(net.minecraft.world.entity.Entity::discard); originals.forEach((at, state) -> level.setBlock(at, state, 2)); }
    }

    private static CompoundTag result(UUID player) {
        var result = new CompoundTag(); result.putUUID("id", UUID.randomUUID()); result.putString("dungeon", "saodg:ruins_01");
        result.putString("difficulty", "standard"); result.putString("result_type", "prototype_completed");
        result.putString("reward_status", "OFFERS_PREPARED");
        result.putBoolean("rewards_enabled", true); result.putInt("participation_version", 2); result.putLong("elapsed", 1000); result.putInt("score", 300);
        var members = new ListTag();
        for (int i = 0; i < 3; i++) {
            var member = new CompoundTag(); member.putUUID("id", i == 0 ? player : UUID.randomUUID());
            member.putLong("present", i == 2 ? 399 : 1000); member.putInt("actions", i == 1 ? 0 : 1); members.add(member);
        }
        result.put("members", members); return result;
    }
}
