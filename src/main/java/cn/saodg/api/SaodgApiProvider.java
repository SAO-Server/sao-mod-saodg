package cn.saodg.api;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/** Runtime service provider backing {@link SaodgApi}; registered by bootstrap without leaking concrete services into the API layer. */
public interface SaodgApiProvider {
    boolean isManaged(Entity entity);
    UUID runId(Entity entity);
    boolean assetsFrozen(Player player);
    boolean isBoundMaterial(ItemStack item);
    boolean mayUseBoundMaterial(ServerPlayer player, ItemStack item);
    boolean countsForLegacyKills(Entity victim);
    boolean canCast(Entity source);
    boolean canHarm(Entity source, Entity target);
    boolean canSupport(Entity source, Entity target);
}
