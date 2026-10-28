package cn.saodg.packtest;

import cn.saodg.api.RewardTransactionPort;
import cn.saodg.application.InstanceService;
import cn.saodg.domain.reward.RewardOperation;
import cn.saodg.domain.reward.RewardPayload;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.integration.kubejs.BridgeRegistry;
import cn.saodg.platform.forge.NativeRewardTransactionPort;
import com.google.gson.GsonBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Exercises the real Rhino wallet owner and real player-file reads. Never enables reward admission. */
final class WalletOwnerProbe {
    private int ticks;
    private boolean done;
    WalletOwnerProbe() { MinecraftForge.EVENT_BUS.addListener(this::tick); }
    private void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || done || !Boolean.getBoolean("saodg.packWalletAcceptance")) { return; }
        if (++ticks < 40) { return; }
        done = true; run(event.getServer());
    }
    private void run(MinecraftServer server) {
        var root = Path.of("").toAbsolutePath().normalize();
        require(root.getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private fixture directory mismatch");
        var log = LoggerFactory.getLogger("SAODG-Pack-Wallet-Acceptance");
        Map<String, Object> report = new LinkedHashMap<>(); NativeOwnerProbe.Actor actor = null;
        try {
            require(server.getPlayerList().getPlayerCount() == 0 && InstanceService.require(server).runs().isEmpty(), "Private probe requires no real players or active runs");
            report.put("stage", "wallet_registration"); var port = BridgeRegistry.wallet(server);
            require(port != null && port.id().equals("sao:pack_wallet_v1"), "Real wallet owner must be registered in the current epoch");
            report.put("port", port.id()); report.put("bridge_health", BridgeRegistry.health(server));
            actor = NativeOwnerProbe.prepareActor(server); var player = actor.player(); report.put("actor", player.getUUID().toString());
            server.getPlayerList().placeNewPlayer(actor.connection(), player);
            var persisted = player.getPersistentData().getCompound("PlayerPersisted");
            persisted.putInt("sao_kol_balance", 123); persisted.putString("saodg_probe_marker", "owner-preserved");
            player.getPersistentData().put("PlayerPersisted", persisted);
            var walletRoot = (CompoundTag) player.getClass().getMethod("kjs$getPersistentData").invoke(player);
            var walletData = walletRoot.getCompound("PlayerPersisted"); walletData.putInt("sao_kol_balance", 500);
            walletData.putString("saodg_wallet_probe_marker", "owner-preserved"); walletRoot.put("PlayerPersisted", walletData);
            player.getInventory().clearContent(); var original = new ItemStack(Items.IRON_INGOT, 7);
            original.getOrCreateTag().putString("saodg_probe_marker", "full-nbt"); player.getInventory().setItem(0, original.copy());
            PlayerSaveBarrier.nativeFiles(server).save(player);
            report.put("stage", "wallet_prepare_apply_confirm");
            var baseline = PlayerSaveBarrier.nativeFiles(server).read(player.getUUID());
            report.put("baseline_memory_uuid", player.getUUID().toString());
            report.put("baseline_disk_uuid", baseline != null && baseline.hasUUID("UUID") ? baseline.getUUID("UUID").toString() : "missing");
            report.put("baseline_memory_inventory", player.getInventory().save(new net.minecraft.nbt.ListTag()).toString());
            report.put("baseline_disk_inventory", baseline == null ? "missing" : baseline.getList("Inventory", 10).toString());
            report.put("baseline_memory_wallet_data", walletRoot.toString());
            report.put("baseline_disk_wallet_data", baseline == null ? "missing" : baseline.getCompound("KubeJSPersistentData").toString());
            for (var field : port.getClass().getDeclaredFields()) {
                if (!RewardTransactionPort.class.isAssignableFrom(field.getType())) { continue; }
                field.setAccessible(true); var delegate = field.get(port);
                var currentExtra = delegate.getClass().getDeclaredMethod("extraCurrent", net.minecraft.server.level.ServerPlayer.class);
                var diskExtra = delegate.getClass().getDeclaredMethod("extraDisk", CompoundTag.class);
                currentExtra.setAccessible(true); diskExtra.setAccessible(true);
                report.put("baseline_memory_wallet", String.valueOf(currentExtra.invoke(delegate, player)));
                report.put("baseline_disk_wallet", String.valueOf(diskExtra.invoke(delegate, baseline)));
            }
            var operation = operation(player.getUUID(), -25, List.of(new RewardPayload.Item("minecraft:diamond", 2, "")));
            require(port.canReplayAbsentReceipt(player, operation), "Real baseline file must match before a fresh operation");
            var plan = port.prepare(player, operation);
            require(balance(walletRoot) == 500 && port.receipt(player, operation) == RewardTransactionPort.Receipt.NONE, "Preparing must not mutate owner assets");
            plan.apply();
            require(balance(walletRoot) == 475 && port.receipt(player, operation) == RewardTransactionPort.Receipt.MATCH, "Owner applies currency and receipt together");
            require(ItemStack.matches(original, player.getInventory().getItem(0)) && player.getInventory().countItem(Items.DIAMOND) == 2, "Existing full-NBT stack is preserved and exactly two diamonds are issued");
            require(NativeRewardTransactionPort.dungeonData(player).getCompound("progress").getLong("dungeon_xp") == 30, "Progress is part of the same commit");
            require(port.saveAndConfirm(player, operation) == RewardTransactionPort.Confirmation.CONFIRMED, "Owner save must be independently confirmed from the actual player file");
            var disk = PlayerSaveBarrier.nativeFiles(server).read(player.getUUID());
            require(balance(disk.getCompound("KubeJSPersistentData")) == 475 && disk.getCompound("ForgeData").getCompound("PlayerPersisted").getString("saodg_probe_marker").equals("owner-preserved"), "Read-back wallet and unrelated persisted data must match");
            require(balance(disk.getCompound("ForgeData")) == 123 && balance(player.getPersistentData()) == 123 && !walletData.contains("saodg"), "The unrelated Forge balance stays unchanged; no dungeon receipt is written into the wallet namespace");
            rejected(plan::apply, "saodg.reward.conflict");
            require(balance(walletRoot) == 475 && player.getInventory().countItem(Items.DIAMOND) == 2, "Duplicate apply cannot debit or issue again");
            rejected(() -> port.prepare(player, operation(player.getUUID(), -476, List.of())), "saodg.reward.insufficient_funds");
            rejected(() -> port.prepare(player, operation(player.getUUID(), 2_000_000_000L, List.of())), "saodg.reward.wallet_limit");
            var snapshot = player.getInventory().items.stream().map(ItemStack::copy).toList();
            for (int slot = 0; slot < 36; slot++) { player.getInventory().setItem(slot, new ItemStack(Items.COBBLESTONE, 64)); }
            rejected(() -> port.prepare(player, operation(player.getUUID(), -1, List.of(new RewardPayload.Item("minecraft:diamond", 1, "")))), "saodg.reward.inventory_full");
            require(balance(walletRoot) == 475, "Full inventory cannot debit the wallet");
            for (int slot = 0; slot < 36; slot++) { player.getInventory().setItem(slot, snapshot.get(slot).copy()); }
            require(port.saveAndConfirm(player, operation) == RewardTransactionPort.Confirmation.CONFIRMED, "Repeated confirmation cannot issue again");
            report.put("operation", operation.id().toString()); report.put("balance_before", 500); report.put("balance_after", 475);
            report.put("diamonds", 2); report.put("dungeon_xp", 30); report.put("duplicate_rejected", true);
            report.put("insufficient_limit_and_full_inventory_rejected", true); report.put("disk_confirmation", "CONFIRMED");
            report.put("passed", true); log.info("SAODG_NATIVE_WALLET_PROBE_PASS {}", report);
        } catch (Throwable error) { report.put("passed", false); report.put("error", error.toString()); log.error("SAODG_NATIVE_WALLET_PROBE_FAILED", error); }
        finally {
            if (actor != null) {
                try { if (server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { server.getPlayerList().remove(actor.player()); } }
                catch (Throwable error) { report.put("cleanup_error", error.toString()); report.put("passed", false); log.error("Private wallet actor removal failed", error); }
                finally { actor.channel().finishAndReleaseAll(); }
            }
            try {
                var file = root.resolve("native-wallet-probe-" + UUID.randomUUID() + ".json");
                Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(report), java.nio.file.StandardOpenOption.CREATE_NEW);
                log.info("SAODG_NATIVE_WALLET_PROBE_RESULT {}", file.getFileName());
            } catch (Exception error) { log.error("Private wallet report could not be saved", error); }
        }
    }
    private static RewardOperation operation(UUID player, long delta, List<RewardPayload.Item> items) {
        var payload = new RewardPayload("private-wallet-probe-v1", "probe", items, 30, delta);
        return new RewardOperation(UUID.randomUUID(), UUID.randomUUID(), player, RewardOperation.Kind.BASE, Map.of("probe", payload), RewardOperation.State.INTENT, "probe", 1, "sao:pack_wallet_v1");
    }
    private static long balance(CompoundTag root) { return root.getCompound("PlayerPersisted").getInt("sao_kol_balance"); }
    @FunctionalInterface private interface Checked { void run() throws Exception; }
    private static void rejected(Checked call, String expected) throws Exception {
        try { call.run(); } catch (IllegalStateException error) { require(expected.equals(error.getMessage()), "Wrong rejection: " + error); return; }
        throw new IllegalStateException("Expected rejection: " + expected);
    }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
