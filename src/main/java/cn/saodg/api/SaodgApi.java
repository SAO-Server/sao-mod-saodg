package cn.saodg.api;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.Objects;
import java.util.UUID;

/** Read-only bridge for integration code. NBT alone never grants managed membership. */
public final class SaodgApi {
    private static final SaodgApiProvider DEFAULT_PROVIDER = new SaodgApiProvider() {
        @Override public boolean isManaged(Entity entity) { return false; }
        @Override public UUID runId(Entity entity) { return null; }
        @Override public boolean assetsFrozen(Player player) { return false; }
        @Override public boolean isBoundMaterial(ItemStack item) { return false; }
        @Override public boolean mayUseBoundMaterial(ServerPlayer player, ItemStack item) { return item != null; }
        @Override public boolean countsForLegacyKills(Entity victim) { return true; }
        @Override public boolean canCast(Entity source) { return false; }
        @Override public boolean canHarm(Entity source, Entity target) { return false; }
        @Override public boolean canSupport(Entity source, Entity target) { return false; }
    };

    private static volatile SaodgApiProvider provider = DEFAULT_PROVIDER;

    /** Registers the runtime provider backing this facade. Called by mod bootstrap before runtime queries occur. */
    public static void register(SaodgApiProvider implementation) {
        provider = Objects.requireNonNull(implementation, "provider");
    }

    /** Restores the default inert provider (intended for isolated unit tests). */
    public static void reset() {
        provider = DEFAULT_PROVIDER;
    }

    public static SaodgApiProvider provider() {
        return provider;
    }

    public static boolean isManaged(Entity entity) { return provider.isManaged(entity); }

    public static UUID runId(Entity entity) { return provider.runId(entity); }

    public static boolean sameInstance(Entity a, Entity b) {
        UUID first = runId(a);
        return first != null && first.equals(runId(b));
    }

    public static boolean assetsFrozen(Player player) { return provider.assetsFrozen(player); }

    public static boolean isBoundMaterial(ItemStack item) { return provider.isBoundMaterial(item); }

    /** An additional owner constraint, never a replacement for the consuming module's own authorization. */
    public static boolean mayUseBoundMaterial(ServerPlayer player, ItemStack item) {
        return provider.mayUseBoundMaterial(player, item);
    }

    /** Kill-objective policy belongs to the frozen run; a forged NBT marker cannot suppress ordinary-world progress. */
    public static boolean countsForLegacyKills(Entity victim) {
        return provider.countsForLegacyKills(victim);
    }

    public static boolean canCast(Entity source) { return provider.canCast(source); }

    /** Isolation filter only. The skill owner retains its own target, range, cost and social checks. */
    public static boolean canHarm(Entity source, Entity target) { return provider.canHarm(source, target); }

    /** Eligibility filter for an existing healing/rescue owner; it does not change social relationships or apply healing. */
    public static boolean canSupport(Entity source, Entity target) { return provider.canSupport(source, target); }

    private SaodgApi() {}
}
