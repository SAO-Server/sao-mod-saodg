package cn.saodg.integration.sao;

import net.minecraft.server.MinecraftServer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * SAO's own skill weapons (profession staves and the SaoWeapon/BreathWeapon lines): their right-click is the native
 * cast entry point, so the instance interaction gate must let {@code Item#use} run. Only the weapon family is admitted;
 * action items, spawn eggs, scrolls and cheat tools keep the existing instance lockdown.
 */
public final class SaoAbilityItems {
    private static final String WEAPON = "cn.blockforge.generated.mod1cab0b39.SaoWeapon";
    private static final String PROFESSION = "cn.blockforge.generated.mod1cab0b39.ProfessionWeapon";
    private static final String BREATH = "cn.blockforge.generated.mod1cab0b39.BreathWeapon";
    private static final Map<MinecraftServer, Map<UUID, Integer>> NOTICE_AT = Collections.synchronizedMap(new WeakHashMap<>());

    private static final ClassValue<Boolean> SUPPORTED = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
                String name = current.getName();
                if (name.equals(WEAPON) || name.equals(PROFESSION) || name.equals(BREATH)) { return true; }
            }
            return false;
        }
    };

    /** A native skill weapon, identified by its audited superclass rather than a mutable item id. */
    public static boolean ability(ItemStack stack) { return stack != null && !stack.isEmpty() && SUPPORTED.get(stack.getItem().getClass()); }

    /** Tell a stalled player why the cast did not start; chat, throttled, never on every click. */
    public static void blocked(ServerPlayer player) {
        var notices = NOTICE_AT.computeIfAbsent(player.server, ignored -> new ConcurrentHashMap<>());
        int now = player.server.getTickCount();
        if (now - notices.getOrDefault(player.getUUID(), Integer.MIN_VALUE / 2) < 40) { return; }
        notices.put(player.getUUID(), now);
        player.sendSystemMessage(Component.translatable("saodg.skill.cast_blocked"));
    }

    public static void stopped(MinecraftServer server) { NOTICE_AT.remove(server); }

    private SaoAbilityItems() {}
}