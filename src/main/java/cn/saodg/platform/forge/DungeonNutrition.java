package cn.saodg.platform.forge;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.run.RunPhase;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;

/** Food remains a normal item transaction; healing belongs to vanilla and the installed food mods. */
public final class DungeonNutrition {
    public static boolean consumable(ItemStack stack) {
        return stack.isEdible() || stack.getUseAnimation() == UseAnim.DRINK;
    }

    public static boolean active(Player player) {
        if (!player.level().dimension().equals(InstanceServiceDimension.KEY) || !player.isAlive() || player.isSpectator()
                || AssetGuard.frozen(player)) { return false; }
        // Client prediction may start the animation; the server still checks actual instance membership.
        if (!(player instanceof ServerPlayer member)) { return player.level().isClientSide; }
        var service = InstanceService.find(member.server);
        var run = service == null ? null : service.runForPlayer(member.getUUID());
        return run != null && (run.record.phase.isCombatTimed() || run.record.phase == RunPhase.SETTLING)
                && service.canAct(member.getUUID());
    }

    public static void replenish(ServerPlayer player) {
        if (!active(player)) { return; }
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(20);
        player.getFoodData().setExhaustion(0);
    }

    private DungeonNutrition() {}
}
