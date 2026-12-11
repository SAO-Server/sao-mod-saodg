package cn.saodg.integration.sao;

import net.minecraft.server.MinecraftServer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * SAO's own skill weapons (profession staves and the SaoWeapon line): their right-click is the native
 * cast entry point, so the instance interaction gate must let {@code Item#use} run. Only the weapon family is admitted;
 * action items, spawn eggs, scrolls and cheat tools keep the existing instance lockdown.
 */
public final class SaoAbilityItems {
    private static final Map<MinecraftServer, Map<UUID, Integer>> NOTICE_AT = new WeakHashMap<>();

    public static boolean ability(ItemStack stack) {
        return stack != null && !stack.isEmpty() && SaoCoreApiBridge.isAbilityWeapon(stack);
    }

    /** Tell a stalled player why the cast did not start; chat, throttled, never on every click. */
    public static void blocked(ServerPlayer player) {
        var notices = NOTICE_AT.computeIfAbsent(player.server, ignored -> new java.util.HashMap<>());
        int now = player.server.getTickCount();
        if (now - notices.getOrDefault(player.getUUID(), Integer.MIN_VALUE / 2) < 40) { return; }
        notices.put(player.getUUID(), now);
        player.sendSystemMessage(Component.translatable("saodg.skill.cast_blocked"));
    }

    public static void stopped(MinecraftServer server) { NOTICE_AT.remove(server); }

    private SaoAbilityItems() {}
}
