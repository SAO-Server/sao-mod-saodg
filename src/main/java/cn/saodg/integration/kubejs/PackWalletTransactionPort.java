package cn.saodg.integration.kubejs;

import cn.saodg.domain.reward.RewardPayload;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.platform.forge.NativeRewardTransactionPort;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** Generic file/receipt coordinator; only the wallet owner knows its own balance fields. */
public final class PackWalletTransactionPort extends NativeRewardTransactionPort {
    public interface WalletAccess {
        String id();
        long balance(ServerPlayer player);
        long maximum();
        long diskBalance(CompoundTag file);
        void apply(ServerPlayer player, List<ItemStack> main, CompoundTag dungeon, long before, long after) throws Exception;
    }
    @FunctionalInterface public interface Writer {
        void apply(ServerPlayer player, List<ItemStack> main, CompoundTag dungeon, long before, long after) throws Exception;
    }
    private final WalletAccess wallet;
    public PackWalletTransactionPort(PlayerSaveBarrier saves, WalletAccess wallet) { super(saves); this.wallet = wallet; }
    @Override public String id() { return wallet.id(); }
    private CompoundTag state(long balance) {
        if (balance < 0 || wallet.maximum() < 0 || balance > wallet.maximum()) { throw new IllegalStateException("saodg.reward.wallet_limit"); }
        CompoundTag tag = new CompoundTag(); tag.putString("owner", wallet.id()); tag.putLong("balance", balance); return tag;
    }
    @Override protected CompoundTag extraCurrent(ServerPlayer player) { return state(wallet.balance(player)); }
    @Override protected CompoundTag extraAfter(ServerPlayer player, RewardPayload payload, CompoundTag before) {
        long after = Math.addExact(before.getLong("balance"), payload.kolDelta());
        if (after < 0) { throw new IllegalStateException("saodg.reward.insufficient_funds"); } return state(after);
    }
    @Override protected CompoundTag extraDisk(CompoundTag file) { return state(wallet.diskBalance(file)); }
    @Override protected void commitAssets(ServerPlayer player, List<ItemStack> main, CompoundTag dungeon, CompoundTag before, CompoundTag after) throws Exception {
        wallet.apply(player, main, dungeon, before.getLong("balance"), after.getLong("balance"));
        // Rhino's player.getPersistentData() resolves to KubeJSPersistentData, not ForgeData.
        // The wallet retains its own balance location; native dungeon receipts must use Forge's namespace.
        putDungeonData(player, dungeon.copy());
    }
}
