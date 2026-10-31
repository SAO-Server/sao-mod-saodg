package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.DungeonChatPolicy;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.OutgoingChatMessage;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.function.Predicate;

/** Filter recipients without rebuilding signed chat or bypassing vanilla text filtering. */
@Mixin(PlayerList.class)
public abstract class DungeonChatMixin {
    @Redirect(method = "broadcastChatMessage(Lnet/minecraft/network/chat/PlayerChatMessage;Ljava/util/function/Predicate;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/network/chat/ChatType$Bound;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;sendChatMessage(Lnet/minecraft/network/chat/OutgoingChatMessage;ZLnet/minecraft/network/chat/ChatType$Bound;)V"))
    private void saodg$instanceChat(ServerPlayer recipient, OutgoingChatMessage outgoing, boolean filtered, ChatType.Bound type,
                                    PlayerChatMessage message, Predicate<ServerPlayer> filter, ServerPlayer sender, ChatType.Bound bound) {
        if (DungeonChatPolicy.canDeliver(sender, recipient)) { recipient.sendChatMessage(outgoing, filtered, type); }
    }
}
