package cn.saodg;

import cn.saodg.application.RewardService;
import cn.saodg.domain.reward.RewardOperation;
import cn.saodg.domain.reward.RewardProfile;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.platform.forge.NativeRewardTransactionPort;
import cn.saodg.platform.forge.SaodgRegistries;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** Actual native inventory, player-file receipts and journal reload; no production world or wallet. */
@GameTestHolder("saodg_reward_chest")
@PrefixGameTestTemplate(false)
public final class RewardChestClaimGameTest {
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void oneChestPerRunSurvivesRetriesAndJournalReload(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer();
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
        connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(ConnectionProtocol.PLAY);
        net.minecraftforge.network.NetworkHooks.registerServerLoginChannel(connection,
                new net.minecraft.network.protocol.handshake.ClientIntentionPacket("chest-test", 0, ConnectionProtocol.LOGIN));
        var player = new ServerPlayer(server, helper.getLevel(), new GameProfile(UUID.randomUUID(), "single_chest"));
        server.getPlayerList().placeNewPlayer(connection, player);
        try {
            var disk = new AtomicNbtStore(server.getWorldPath(LevelResource.ROOT).resolve("data/chest-claim/" + UUID.randomUUID() + ".nbt"));
            var state = new CompoundTag(); state.put("rewards", new ListTag()); state.put("outbox", new ListTag());
            var port = new NativeRewardTransactionPort(PlayerSaveBarrier.nativeFiles(server));
            var service = new RewardService(server, state, () -> disk.save(state.copy()), () -> true, port, new Random(17));
            var completion = new RewardService.Completion(UUID.randomUUID(), "saodg:ruins_01", "trial", "chest-test", 300, 1000,
                    Map.of(player.getUUID(), new RewardService.Evidence(1000, 1)));
            var profile = new RewardProfile("chest-test", List.of(new RewardProfile.Drop("saodg:trial_token", 1, 1, "")), List.of(
                    new RewardProfile.Chest("common", 0, 0, List.of(new RewardProfile.Drop("saodg:trial_token", 2, 2, ""))),
                    new RewardProfile.Chest("fine", 0, 0, List.of(new RewardProfile.Drop("saodg:trial_token", 5, 5, "")))));
            service.prepareCompletion(completion, profile, true);
            var chest = service.offers(player.getUUID()).stream().filter(o -> o.kind() == RewardOperation.Kind.CHEST).findFirst().orElseThrow();
            helper.assertTrue(service.claim(player, chest.id(), "fine", chest.revision()).status() == RewardService.Status.APPLIED, "First chest claim applies");
            for (int i = 0; i < 10; i++) {
                helper.assertTrue(service.claim(player, chest.id(), "fine", chest.revision()).status() == RewardService.Status.ALREADY_APPLIED, "Retries use the same receipt");
                helper.assertTrue(service.claim(player, chest.id(), "common", chest.revision()).status() == RewardService.Status.REJECTED, "A second tier cannot be opened");
                service.prepareCompletion(completion, profile, true);
            }
            helper.assertTrue(tokens(player) == 5 && service.offers(player.getUUID()).stream().filter(o -> o.kind() == RewardOperation.Kind.CHEST).count() == 1, "Completion replay never issues another chest or item increment");
            var restored = disk.load();
            var reloaded = new RewardService(server, restored, () -> disk.save(restored.copy()), () -> true, port, new Random(99));
            reloaded.prepareCompletion(completion, profile, true);
            helper.assertTrue(reloaded.claim(player, chest.id(), "fine", chest.revision()).status() == RewardService.Status.ALREADY_APPLIED, "Journal reload preserves the original confirmed receipt");
            helper.assertTrue(reloaded.claim(player, chest.id(), "common", chest.revision()).status() == RewardService.Status.REJECTED, "Reload does not unlock another tier");
            helper.assertTrue(tokens(player) == 5 && reloaded.offers(player.getUUID()).stream().filter(o -> o.kind() == RewardOperation.Kind.CHEST).count() == 1, "One run still owns exactly one chest after reload");
            helper.succeed();
        } finally { server.getPlayerList().remove(player); channel.finishAndReleaseAll(); }
    }

    private static int tokens(ServerPlayer player) {
        return player.getInventory().items.stream().filter(s -> s.is(SaodgRegistries.TRIAL_TOKEN.get())).mapToInt(ItemStack::getCount).sum();
    }
}
