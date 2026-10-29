package cn.saodg.api;

import cn.saodg.application.InstanceService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.util.UUID;

/** Read-only bridge for integration code. NBT alone never grants managed membership. */
public final class SaodgApi {
    public static boolean isManaged(Entity entity) {
        if (entity == null) { return false; }
        if (runId(entity) != null) { return true; }
        var service = entity.level() instanceof ServerLevel level ? InstanceService.find(level.getServer()) : null;
        return service != null && (service.isInsertingEnemy(entity) || service.companions().tracked(entity) || service.projectiles().tracked(entity));
    }

    public static UUID runId(Entity entity) {
        if (!(entity.level() instanceof ServerLevel level)) { return null; }
        var service = InstanceService.find(level.getServer());
        return service == null ? null : service.ownerOf(entity);
    }

    public static boolean sameInstance(Entity a, Entity b) {
        UUID first = runId(a);
        return first != null && first.equals(runId(b));
    }
    public static boolean assetsFrozen(net.minecraft.world.entity.player.Player player) { return cn.saodg.platform.forge.AssetGuard.frozen(player); }
    public static boolean isBoundMaterial(net.minecraft.world.item.ItemStack item) { return cn.saodg.platform.forge.BoundMaterialPolicy.isMaterial(item); }
    /** An additional owner constraint, never a replacement for the consuming module's own authorization. */
    public static boolean mayUseBoundMaterial(net.minecraft.server.level.ServerPlayer player, net.minecraft.world.item.ItemStack item) {
        return item != null && cn.saodg.platform.forge.BoundMaterialPolicy.mayTake(player, item);
    }
    /** Kill-objective policy belongs to the frozen run; a forged NBT marker cannot suppress ordinary-world progress. */
    public static boolean countsForLegacyKills(Entity victim) {
        if (victim == null || !(victim.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return true; }
        var service = InstanceService.find(level.getServer()); var run = service == null ? null : service.run(service.ownerOf(victim));
        return run == null || !service.isRegisteredEnemy(run, victim) || run.record.legacyKillObjectives;
    }
    private static boolean scoped(Entity entity) {
        return entity != null && (entity.level().dimension().equals(cn.saodg.platform.forge.InstanceServiceDimension.KEY) || isManaged(entity));
    }
    public static boolean canCast(Entity source) {
        if (source == null || !(source.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return false; }
        if (!cn.saodg.application.SkillAreaPolicy.permitsNewAction(source)) { return false; }
        var effectSource = cn.saodg.application.ProjectileEffectScope.source(source);
        if (effectSource != source && !sameInstance(effectSource, source)) { return false; }
        if (source instanceof net.minecraft.world.entity.player.Player player && assetsFrozen(player)) { return false; }
        if (!scoped(source)) { return true; }
        var service = InstanceService.find(level.getServer()); var run = service == null ? null : service.run(runId(source));
        UUID actor = service == null ? null : service.contributingPlayer(source);
        return run != null && actor != null && service.healthy() && run.record.phase.isCombatTimed() && service.canAct(actor)
                && level.dimension().equals(cn.saodg.platform.forge.InstanceServiceDimension.KEY) && service.encounters().legalPosition(run, source);
    }
    /** Isolation filter only. The skill owner retains its own target, range, cost and social checks. */
    public static boolean canHarm(Entity source, Entity target) {
        source = cn.saodg.application.ProjectileEffectScope.source(source);
        if (source == null || target == null || !(source.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return false; }
        Boolean area = cn.saodg.application.SkillAreaPolicy.permission(source, target);
        if (area != null) { var service = InstanceService.find(level.getServer()); return area && service != null && service.contributingPlayer(target) == null; }
        if (source instanceof net.minecraft.world.entity.player.Player player && assetsFrozen(player)) { return false; }
        if (!scoped(source) && !scoped(target)) { return true; }
        UUID from = runId(source), to = runId(target);
        if (from == null || !from.equals(to) || source.level() != target.level() || !source.isAlive() || !target.isAlive()) { return false; }
        var service = InstanceService.find(level.getServer()); var run = service == null ? null : service.run(from);
        if (run == null || !service.healthy() || !run.record.phase.isCombatTimed()) { return false; }
        UUID actor = service.contributingPlayer(source), recipient = service.contributingPlayer(target);
        if (actor != null && (!service.effectAllowed(source) || recipient != null)) { return false; }
        return service.encounters().canDamage(source, target);
    }
    /** Eligibility filter for an existing healing/rescue owner; it does not change social relationships or apply healing. */
    public static boolean canSupport(Entity source, Entity target) {
        if (source == null || target == null) { return false; }
        var effectSource = cn.saodg.application.ProjectileEffectScope.source(source);
        if (effectSource != source && !sameInstance(effectSource, source)) { return false; }
        if (!(source.level() instanceof ServerLevel level) || target.level() != source.level() || !level.getServer().isSameThread()) { return false; }
        Boolean area = cn.saodg.application.SkillAreaPolicy.permission(source, target);
        if (area != null) { var service = InstanceService.find(level.getServer()); return area && service != null && service.contributingPlayer(source) != null && service.contributingPlayer(target) != null; }
        if (source instanceof net.minecraft.world.entity.player.Player player && assetsFrozen(player)) { return false; }
        UUID from = runId(source), to = runId(target);
        if (from == null && to == null) { return !level.dimension().equals(cn.saodg.platform.forge.InstanceServiceDimension.KEY); }
        if (from == null || !from.equals(to)) { return false; }
        var service = InstanceService.find(level.getServer());
        var run = service == null ? null : service.run(from);
        UUID actor = service == null ? null : service.contributingPlayer(source), recipient = service == null ? null : service.contributingPlayer(target);
        return run != null && service.healthy() && run.record.phase.isCombatTimed() && source.isAlive() && target.isAlive()
                && actor != null && recipient != null && service.canAct(actor)
                && service.encounters().canDamage(source, target);
    }
    private SaodgApi() {}
}
