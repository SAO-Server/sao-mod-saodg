package cn.saodg.api;

import cn.saodg.domain.reward.RewardOperation;
import net.minecraft.server.level.ServerPlayer;

/** Single asset owner. A pack-wallet implementation must atomically include money and receipts. */
public interface RewardTransactionPort {
    enum Receipt { NONE, MATCH, CONFLICT }
    enum Confirmation { CONFIRMED, UNCONFIRMED, CONFLICT }
    @FunctionalInterface interface Plan { void apply() throws Exception; }
    String id();
    default boolean supportsBoundMaterials() { return false; }
    Receipt receipt(ServerPlayer player, RewardOperation operation);
    /** Only true when disk has no receipt and its asset snapshot matches the freshly loaded player. */
    default boolean canReplayAbsentReceipt(ServerPlayer player, RewardOperation operation) throws Exception { return false; }
    /** Stage without applying assets. The operation already holds its player lease; that same lease is not a foreign conflict. */
    Plan prepare(ServerPlayer player, RewardOperation operation) throws Exception;
    Confirmation saveAndConfirm(ServerPlayer player, RewardOperation operation) throws Exception;
}
