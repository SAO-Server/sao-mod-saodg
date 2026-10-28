package cn.saodg.api;

import net.minecraft.server.level.ServerPlayer;

/** Read-only owner query, on the server thread. CLEAR is an additional constraint, never an asset authorization. */
@FunctionalInterface
public interface ExternalAssetFence {
    /** Exactly CLEAR, BUSY or UNKNOWN. Pending durable intents remain BUSY even when a participant was saved. */
    String status(ServerPlayer player) throws Exception;
}
