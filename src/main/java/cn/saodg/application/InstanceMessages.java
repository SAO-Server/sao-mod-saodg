package cn.saodg.application;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Player-facing dungeon prompts. Chat is the only channel: an action-bar line would cover the HUD, so every
 * interaction, warning and countdown is delivered as one chat line with its own throttle window.
 */
public final class InstanceMessages {
    private static final Map<MinecraftServer, Map<String, Long>> LAST = Collections.synchronizedMap(new WeakHashMap<>());

    public static void chat(ServerPlayer player, String key, Object... args) { chat(player, 0, key, args); }

    /**
     * @param minGapTicks repeated identical lines for this player are dropped inside this window; 0 disables it.
     */
    public static void chat(ServerPlayer player, int minGapTicks, String key, Object... args) {
        if (player == null || player.hasDisconnected()) { return; }
        Component message = Component.translatable(key, args);
        if (minGapTicks > 0) {
            var seen = LAST.computeIfAbsent(player.server, ignored -> new ConcurrentHashMap<>());
            long now = player.server.getTickCount();
            String token = player.getUUID() + "|" + message.getString();
            if (now - seen.getOrDefault(token, Long.MIN_VALUE / 2) < minGapTicks) { return; }
            if (seen.size() >= 4096) { seen.clear(); }
            seen.put(token, now);
        }
        player.sendSystemMessage(message.copy().withStyle(ChatFormatting.GRAY));
    }

    public static void stopped(MinecraftServer server) { LAST.remove(server); }

    private InstanceMessages() {}
}