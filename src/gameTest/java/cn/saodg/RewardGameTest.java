package cn.saodg;

import cn.saodg.application.RewardService;
import cn.saodg.domain.reward.*;
import cn.saodg.infrastructure.persistence.*;
import cn.saodg.platform.forge.AssetGuard;
import cn.saodg.platform.forge.NativeRewardTransactionPort;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.util.*;

@GameTestHolder("saodg")
@PrefixGameTestTemplate(false)
public final class RewardGameTest {
    private static final class Journal implements RewardService.Barrier {
        CompoundTag state = empty();
        final AtomicNbtStore disk;
        boolean failNext;
        UUID failConfirmation;
        int writes;
        Journal(MinecraftServer server) {
            disk = new AtomicNbtStore(server.getWorldPath(LevelResource.ROOT).resolve("data/saodg_reward_tests/" + UUID.randomUUID() + ".nbt"));
        }
        @Override public void save() throws Exception {
            writes++;
            if (failNext) { failNext = false; throw new IOException("injected world barrier failure"); }
            if (failConfirmation != null && state.getList("rewards", Tag.TAG_COMPOUND).stream().map(t -> (CompoundTag) t)
                    .anyMatch(t -> t.getUUID("id").equals(failConfirmation) && t.getString("state").equals("CONFIRMED"))) {
                failConfirmation = null; throw new IOException("injected acknowledgement failure after player save");
            }
            disk.save(state.copy());
        }
    }
    private static final class PlayerBarrier implements PlayerSaveBarrier {
        final PlayerSaveBarrier actual;
        boolean skipSave;
        PlayerBarrier(MinecraftServer server) { actual = PlayerSaveBarrier.nativeFiles(server); }
        @Override public void save(ServerPlayer player) throws Exception { if (!skipSave) { actual.save(player); } }
        @Override public CompoundTag read(UUID player) throws Exception { return actual.read(player); }
    }
    private static CompoundTag empty() { CompoundTag tag = new CompoundTag(); tag.put("rewards", new ListTag()); tag.put("outbox", new ListTag()); return tag; }
    private static RewardProfile profile(String version) {
        return new RewardProfile(version, List.of(new RewardProfile.Drop("saodg:trial_token", 2, 2, "")), List.of(
                new RewardProfile.Chest("common", 0, 0, List.of(new RewardProfile.Drop("saodg:trial_token", 3, 4, ""))),
                new RewardProfile.Chest("fine", 180, 0, List.of(new RewardProfile.Drop("saodg:trial_token", 5, 6, ""))),
                new RewardProfile.Chest("treasured", 230, 0, List.of(new RewardProfile.Drop("saodg:trial_token", 7, 8, ""))),
                new RewardProfile.Chest("crimson", 270, 0, List.of(new RewardProfile.Drop("saodg:trial_token", 9, 10, ""))),
                new RewardProfile.Chest("azure", 290, 0, List.of(new RewardProfile.Drop("saodg:trial_token", 11, 12, "")))));
    }
    private static RewardOperation prepare(RewardService service, ServerPlayer player, RewardProfile profile) throws Exception {
        UUID run = UUID.randomUUID();
        service.prepareCompletion(new RewardService.Completion(run, "saodg:ruins_01", "trial", "test-content", 300, 1000,
                Map.of(player.getUUID(), new RewardService.Evidence(1000, 1))), profile, true);
        return service.offers(player.getUUID()).stream().filter(o -> o.runId().equals(run) && o.kind() == RewardOperation.Kind.BASE).findFirst().orElseThrow();
    }
    private static long xp(ServerPlayer player) { return NativeRewardTransactionPort.dungeonData(player).getCompound("progress").getLong("dungeon_xp"); }
    private static int tokens(ServerPlayer player) {
        return player.getInventory().items.stream().filter(s -> s.is(cn.saodg.platform.forge.SaodgRegistries.TRIAL_TOKEN.get())).mapToInt(ItemStack::getCount).sum();
    }

    @GameTest(template = "empty", batch = "rewards", timeoutTicks = 400)
    public static void nativeTransactionsAndActualDiskFaultRecovery(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer();
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var channel = new io.netty.channel.embedded.EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
        connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(net.minecraft.network.ConnectionProtocol.PLAY);
        net.minecraftforge.network.NetworkHooks.registerServerLoginChannel(connection,
                new net.minecraft.network.protocol.handshake.ClientIntentionPacket("rewards-test", 0, net.minecraft.network.ConnectionProtocol.LOGIN));
        var player = new ServerPlayer(server, helper.getLevel(), new com.mojang.authlib.GameProfile(UUID.randomUUID(), "saodg_rewards"));
        server.getPlayerList().placeNewPlayer(connection, player); player.setGameMode(GameType.CREATIVE);
        var persisted = player.getPersistentData().getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
        persisted.putLong("sao_kol_balance", 98765); player.getPersistentData().put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG, persisted);
        PlayerBarrier playerBarrier = new PlayerBarrier(server);
        NativeRewardTransactionPort port = new NativeRewardTransactionPort(playerBarrier) {
            @Override public Plan prepare(ServerPlayer source, RewardOperation operation) throws Exception {
                helper.assertTrue(operation.id().equals(AssetGuard.owner(server, source.getUUID())), "The player lease must already exclude market callbacks during preflight");
                return super.prepare(source, operation);
            }
        };
        Journal journal = new Journal(server); RewardService service = new RewardService(server, journal.state, journal, () -> true, port, new Random(19));
        try {
            var first = prepare(service, player, profile("test-v1"));
            helper.assertTrue(service.hudOffers(player.getUUID(), first.runId()).get(0).equals(first),
                    "Newly staged base reward leads its current run's HUD offers");
            helper.assertTrue(service.claim(player, first.id(), "base", 0).status() == RewardService.Status.APPLIED, "First claim must apply and confirm through the real player file");
            helper.assertTrue(service.hudOffers(player.getUUID(), first.runId()).stream().noneMatch(offer -> offer.id().equals(first.id())),
                    "Confirmed base reward leaves the HUD while remaining in the ledger");
            helper.assertTrue(tokens(player) == 2 && xp(player) == 120, "Items and dungeon XP must be committed together");
            for (int replay = 0; replay < 10; replay++) {
                helper.assertTrue(service.claim(player, first.id(), "base", 0).status() == RewardService.Status.ALREADY_APPLIED, "Repeated request must use receipt");
            }
            helper.assertTrue(tokens(player) == 2 && xp(player) == 120, "Ten replays must not add another asset increment");

            var chest = service.offers(player.getUUID()).stream().filter(o -> o.runId().equals(first.runId()) && o.kind() == RewardOperation.Kind.CHEST).findFirst().orElseThrow();
            var fixed = chest.choices();
            helper.assertTrue(fixed.keySet().equals(Set.of("common", "fine", "treasured", "crimson", "azure")), "A 300-point run offers all five tiers in one personal operation");
            helper.assertTrue(service.claim(player, chest.id(), "fine", 0).status() == RewardService.Status.APPLIED, "Free chest choice must apply once");
            int afterChest = tokens(player);
            helper.assertTrue(service.claim(player, chest.id(), "common", 0).status() == RewardService.Status.REJECTED, "Another chest choice must be rejected");
            for (String tier : List.of("treasured", "crimson", "azure")) {
                helper.assertTrue(service.claim(player, chest.id(), tier, 0).status() == RewardService.Status.REJECTED, "All higher tiers must remain locked after claiming green");
            }
            helper.assertTrue(tokens(player) == afterChest && service.operation(chest.id()).choices().equals(fixed), "Reopening or alternate choice must not reroll");

            player.getInventory().clearContent();
            for (int i = 0; i < 36; i++) { player.getInventory().items.set(i, new ItemStack(Items.STONE, 64)); }
            player.getInventory().items.set(0, new ItemStack(cn.saodg.platform.forge.SaodgRegistries.TRIAL_TOKEN.get(), 63));
            var full = prepare(service, player, profile("test-v1")); long beforeXp = xp(player);
            helper.assertTrue(service.claim(player, full.id(), "base", 0).status() == RewardService.Status.REJECTED, "Partial capacity must reject the entire reward");
            helper.assertTrue(tokens(player) == 63 && xp(player) == beforeXp && service.operation(full.id()).state() == RewardOperation.State.OFFERED,
                    "Full inventory must not partially merge, add XP or lock choice");
            helper.assertTrue(AssetGuard.owner(server, player.getUUID()) == null, "Rejected uncommitted preflight must release its temporary lease");
            player.getInventory().clearContent();

            var failedIntent = prepare(service, player, profile("test-v1")); journal.failNext = true;
            helper.assertTrue(service.claim(player, failedIntent.id(), "base", 0).status() == RewardService.Status.RETRY, "Failed intent save must stop before assets");
            helper.assertTrue(tokens(player) == 0 && xp(player) == beforeXp, "World save failure must not modify player assets");
            helper.assertTrue(service.claim(player, failedIntent.id(), "base", 0).status() == RewardService.Status.APPLIED, "Retry must first persist the previously unconfirmed intent");

            var swallowedSave = prepare(service, player, profile("test-v1")); int beforeTokens = tokens(player); beforeXp = xp(player);
            playerBarrier.actual.save(player); playerBarrier.skipSave = true;
            helper.assertTrue(service.claim(player, swallowedSave.id(), "base", 0).status() == RewardService.Status.UNCONFIRMED, "A swallowed player save failure must not report success");
            helper.assertTrue(tokens(player) == beforeTokens + 2 && xp(player) == beforeXp + 120 && AssetGuard.frozen(player), "Unconfirmed asset application must remain locked");
            String frozenInventory = RewardCodec.canonical(player.getInventory().save(new ListTag()));
            helper.assertTrue(!player.drop(true), "Pre-drop mixin must reject before removing the selected stack");
            player.inventoryMenu.clicked(36, 0, ClickType.THROW, player);
            player.connection.handleSetCreativeModeSlot(new net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket(36, new ItemStack(Items.DIAMOND, 64)));
            helper.assertTrue(frozenInventory.equals(RewardCodec.canonical(player.getInventory().save(new ListTag()))), "Container drop and creative packet must not move unconfirmed assets");
            helper.assertTrue(service.claim(player, swallowedSave.id(), "base", 0).status() == RewardService.Status.UNCONFIRMED && tokens(player) == beforeTokens + 2,
                    "Repeated uncertain save must only retry confirmation");
            playerBarrier.skipSave = false;
            helper.assertTrue(service.claim(player, swallowedSave.id(), "base", 0).status() == RewardService.Status.ALREADY_APPLIED && !AssetGuard.frozen(player),
                    "Verified retry must confirm existing assets and unlock, without another increment");

            var afterPlayer = prepare(service, player, profile("test-v1")); beforeTokens = tokens(player); beforeXp = xp(player); journal.failConfirmation = afterPlayer.id();
            helper.assertTrue(service.claim(player, afterPlayer.id(), "base", 0).status() == RewardService.Status.UNCONFIRMED, "World acknowledgement failure must retain player receipt");
            helper.assertTrue(service.hudOffers(player.getUUID(), afterPlayer.runId()).get(0).id().equals(afterPlayer.id()),
                    "Failed acknowledgement keeps the reward visible in its original order until retry");
            helper.assertTrue(tokens(player) == beforeTokens + 2 && xp(player) == beforeXp + 120, "Player-file commit must have happened once");
            journal.state = journal.disk.load();
            service = new RewardService(server, journal.state, journal, () -> true, port, new Random(99));
            helper.assertTrue(service.claim(player, afterPlayer.id(), "base", 0).status() == RewardService.Status.ALREADY_APPLIED,
                    "Reloaded old world intent must reconcile from the actual player-file receipt");
            helper.assertTrue(tokens(player) == beforeTokens + 2 && xp(player) == beforeXp + 120 && !AssetGuard.frozen(player), "Recovery must not pay twice");
            helper.assertTrue(service.operation(chest.id()).choices().equals(fixed), "Persisted offers must survive a new coordinator/random source unchanged");

            var intentOnly = prepare(service, player, profile("test-v1")); journal.failNext = true;
            service.claim(player, intentOnly.id(), "base", 0); // No receipt/asset application.
            var staged = service.operation(intentOnly.id());
            // Persist the fixed INTENT, then replace the coordinator before any asset call.
            service.writeLedger(); journal.save(); journal.state = journal.disk.load();
            service = new RewardService(server, journal.state, journal, () -> true, port, new Random(1));
            beforeTokens = tokens(player);
            helper.assertTrue(service.claim(player, staged.id(), staged.selected(), staged.revision()).status() == RewardService.Status.APPLIED && tokens(player) == beforeTokens + 2,
                    "Restart after intent but before player application must apply exactly once");

            var unappliedDisk = prepare(service, player, profile("test-v1"));
            playerBarrier.actual.save(player); CompoundTag baseline = playerBarrier.actual.read(player.getUUID());
            int baselineTokens = tokens(player); long baselineXp = xp(player); playerBarrier.skipSave = true;
            helper.assertTrue(service.claim(player, unappliedDisk.id(), "base", 0).status() == RewardService.Status.UNCONFIRMED, "Player write must remain unconfirmed in this fault case");
            service.writeLedger(); journal.save(); // World may checkpoint APPLIED while the player file still has its pre-transaction snapshot.
            player.load(baseline); playerBarrier.skipSave = false;
            journal.state = journal.disk.load(); service = new RewardService(server, journal.state, journal, () -> true, port, new Random(1));
            helper.assertTrue(service.claim(player, unappliedDisk.id(), "base", 0).status() == RewardService.Status.APPLIED
                            && tokens(player) == baselineTokens + 2 && xp(player) == baselineXp + 120,
                    "A freshly loaded player file without receipt must recover a persisted unconfirmed world operation exactly once");

            UUID idle = UUID.randomUUID(), mixedRun = UUID.randomUUID();
            service.prepareCompletion(new RewardService.Completion(mixedRun, "saodg:ruins_01", "trial", "test-content", 300, 1000,
                    Map.of(player.getUUID(), new RewardService.Evidence(1000, 1), idle, new RewardService.Evidence(1000, 0))), profile("test-v2"), true);
            helper.assertTrue(service.offers(idle).isEmpty(), "No-action AFK member must not receive a reward offer");
            Set<UUID> delivered = new HashSet<>(); int[] appliedFacts = {0};
            int[] consumerFailure = {1};
            service.registerFactSink(fact -> {
                if (delivered.add(fact.id())) { appliedFacts[0]++; }
                if (consumerFailure[0]-- > 0) { throw new IOException("injected consumer failure after receiver commit"); }
                return true;
            });
            journal.failNext = true; service.deliverPendingFacts();
            for (int i = 0; i < 20; i++) { service.deliverPendingFacts(); }
            helper.assertTrue(service.facts().stream().anyMatch(fact -> !fact.acknowledged()) && appliedFacts[0] == delivered.size(),
                    "Same-tick retries must respect outbox backoff and preserve each receiver identity");
            var retryService = service;
            helper.startSequence().thenIdle(220).thenExecute(() -> {
                for (int i = 0; i < 20; i++) { retryService.deliverPendingFacts(); }
                helper.assertTrue(retryService.facts().stream().allMatch(ConfirmedFact::acknowledged) && appliedFacts[0] == retryService.facts().size(),
                        "After the real retry deadline, failed acknowledgements must redeliver without a second receiver commit");
                helper.succeed();
            });

            var taggedProfile = new RewardProfile("tagged-v1", List.of(new RewardProfile.Drop("minecraft:stone", 65, 65, "{test:7}")),
                    List.of(new RewardProfile.Chest("common", 0, 0, List.of(new RewardProfile.Drop("minecraft:stone", 1, 1, "{test:8}")))));
            var tagged = prepare(service, player, taggedProfile);
            helper.assertTrue(service.claim(player, tagged.id(), "base", 0).status() == RewardService.Status.APPLIED, "Tagged multi-stack reward must apply");
            int taggedCount = player.getInventory().items.stream().filter(s -> s.is(Items.STONE) && s.hasTag() && s.getTag().getInt("test") == 7).mapToInt(ItemStack::getCount).sum();
            helper.assertTrue(taggedCount == 65, "Item payload must preserve exact NBT and split by stack capacity");

            CompoundTag corrupted = RewardCodec.operation(service.operation(first.id()));
            corrupted.getList("choices", Tag.TAG_COMPOUND).getCompound(0).putLong("dungeon_xp", 999);
            boolean rejected = false;
            try { RewardCodec.operation(corrupted); } catch (IOException expected) { rejected = true; }
            helper.assertTrue(rejected, "Stored operation payload substitution must fail its hash check");
            helper.assertTrue(player.getPersistentData().getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG).getLong("sao_kol_balance") == 98765,
                    "Native reward path must leave the existing wallet untouched");
            var receipt = NativeRewardTransactionPort.dungeonData(player).getCompound("reward_receipts").getCompound(first.id().toString());
            receipt.putString("hash", "f".repeat(64)); // Fault injection into this isolated fixture's memory, not a real player file.
            int conflictTokens = tokens(player); long conflictXp = xp(player);
            helper.assertTrue(service.claim(player, first.id(), "base", 0).status() == RewardService.Status.CONFLICT && AssetGuard.frozen(player),
                    "A conflicting player receipt must freeze the operation rather than reissue rewards");
            helper.assertTrue(tokens(player) == conflictTokens && xp(player) == conflictXp, "Receipt conflict must not change assets");
        } finally { server.getPlayerList().remove(player); channel.finishAndReleaseAll(); }
    }
}
