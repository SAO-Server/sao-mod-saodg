package cn.saodg.integration.sao;

import cn.saodg.application.InstanceService;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.living.LivingDeathEvent;

/** Only the exact native XP call is deferred. Its original eligibility and amount calculation already ran. */
public final class SaoExperienceHooks {
    public static boolean scoped(LivingDeathEvent event) {
        var enemy = event.getEntity();
        boolean supported = enemy instanceof DungeonEnemy || cn.saodg.integration.NativeEncounterEntities.matches(enemy) || enemy.getClass() == net.minecraft.world.entity.monster.Zombie.class
                && enemy.getType() == net.minecraft.world.entity.EntityType.ZOMBIE;
        if (!supported || !(enemy.level() instanceof net.minecraft.server.level.ServerLevel world)) { return false; }
        var service = InstanceService.find(world.getServer());
        return enemy.level().dimension().equals(InstanceServiceDimension.KEY) || service != null && service.runs().stream().anyMatch(run -> service.isRegisteredEnemy(run, enemy));
    }
    public static void nativeAward(ServerPlayer source, int amount, LivingDeathEvent event) {
        if (!scoped(event)) { SaoAreaHooks.invokeNative("cn.blockforge.generated.mod1cab0b39.PlayerData", "xp", new Class<?>[] {ServerPlayer.class, int.class}, source, amount); return; }
        if (!source.server.isSameThread() || !(event.getEntity().level() instanceof net.minecraft.server.level.ServerLevel world) || world.getServer() != source.server) { return; }
        var service = InstanceService.find(source.server); var run = service == null ? null : service.run(service.ownerOf(event.getEntity()));
        if (run == null || !run.record.phase.isCombatTimed() || !service.isRegisteredEnemy(run, event.getEntity()) || service.nativeExperience() == null) { return; }
        var registration = run.record.managed.get(event.getEntity().getUUID());
        service.nativeExperience().capture(run, registration, source, amount, event);
    }
    private SaoExperienceHooks() {}
}
