package cn.saodg.application;

import cn.saodg.api.SaodgApi;
import cn.saodg.api.SaodgApiProvider;
import cn.saodg.platform.forge.AssetGuard;
import cn.saodg.platform.forge.BoundMaterialPolicy;
import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/** Application-layer implementation of {@link SaodgApiProvider}, keeping {@code cn.saodg.api} decoupled from internal services. */
public final class InstanceApiBridge implements SaodgApiProvider {
    public static final InstanceApiBridge INSTANCE = new InstanceApiBridge();

    public static void install() {
        SaodgApi.register(INSTANCE);
    }

    private InstanceApiBridge() {}

    @Override
    public boolean isManaged(Entity entity) {
        if (entity == null) { return false; }
        if (runId(entity) != null) { return true; }
        var service = entity.level() instanceof ServerLevel level ? InstanceService.find(level.getServer()) : null;
        return service != null && (service.isInsertingEnemy(entity) || service.companions().tracked(entity) || service.projectiles().tracked(entity));
    }

    @Override
    public UUID runId(Entity entity) {
        if (entity == null || !(entity.level() instanceof ServerLevel level)) { return null; }
        var service = InstanceService.find(level.getServer());
        return service == null ? null : service.ownerOf(entity);
    }

    private boolean sameInstance(Entity a, Entity b) {
        UUID first = runId(a);
        return first != null && first.equals(runId(b));
    }

    @Override
    public boolean assetsFrozen(Player player) {
        return AssetGuard.frozen(player);
    }

    @Override
    public boolean isBoundMaterial(ItemStack item) {
        return BoundMaterialPolicy.isMaterial(item);
    }

    @Override
    public boolean mayUseBoundMaterial(ServerPlayer player, ItemStack item) {
        return item != null && BoundMaterialPolicy.mayTake(player, item);
    }

    @Override
    public boolean countsForLegacyKills(Entity victim) {
        if (victim == null || !(victim.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return true; }
        var service = InstanceService.find(level.getServer()); var run = service == null ? null : service.run(service.ownerOf(victim));
        return run == null || !service.isRegisteredEnemy(run, victim) || run.record.legacyKillObjectives;
    }

    private boolean scoped(Entity entity) {
        return entity != null && (InstanceServiceDimension.isDungeon(entity.level().dimension()) || isManaged(entity));
    }

    @Override
    public boolean canCast(Entity source) {
        if (source == null || !(source.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return false; }
        if (!SkillAreaPolicy.permitsNewAction(source)) { return false; }
        var effectSource = ProjectileEffectScope.source(source);
        if (effectSource != source && !sameInstance(effectSource, source)) { return false; }
        if (source instanceof Player player && assetsFrozen(player)) { return false; }
        if (!scoped(source)) { return true; }
        var service = InstanceService.find(level.getServer()); var run = service == null ? null : service.run(runId(source));
        UUID actor = service == null ? null : service.contributingPlayer(source);
        return run != null && actor != null && service.healthy() && run.record.phase.isCombatTimed() && service.canAct(actor)
                && service.inWorld(run, source) && service.encounters().legalPosition(run, source);
    }

    @Override
    public boolean canHarm(Entity source, Entity target) {
        source = ProjectileEffectScope.source(source);
        if (source == null || target == null || !(source.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return false; }
        Boolean area = SkillAreaPolicy.permission(source, target);
        if (area != null) { var service = InstanceService.find(level.getServer()); return area && service != null && service.contributingPlayer(target) == null; }
        if (source instanceof Player player && assetsFrozen(player)) { return false; }
        if (!scoped(source) && !scoped(target)) { return true; }
        UUID from = runId(source), to = runId(target);
        if (from == null || !from.equals(to) || source.level() != target.level() || !source.isAlive() || !target.isAlive()) { return false; }
        var service = InstanceService.find(level.getServer()); var run = service == null ? null : service.run(from);
        if (run == null || !service.healthy() || !run.record.phase.isCombatTimed()) { return false; }
        UUID actor = service.contributingPlayer(source), recipient = service.contributingPlayer(target);
        if (actor != null && (!service.effectAllowed(source) || recipient != null)) { return false; }
        return service.encounters().canDamage(source, target);
    }

    @Override
    public boolean canSupport(Entity source, Entity target) {
        if (source == null || target == null) { return false; }
        var effectSource = ProjectileEffectScope.source(source);
        if (effectSource != source && !sameInstance(effectSource, source)) { return false; }
        if (!(source.level() instanceof ServerLevel level) || target.level() != source.level() || !level.getServer().isSameThread()) { return false; }
        Boolean area = SkillAreaPolicy.permission(source, target);
        if (area != null) { var service = InstanceService.find(level.getServer()); return area && service != null && service.contributingPlayer(source) != null && service.contributingPlayer(target) != null; }
        if (source instanceof Player player && assetsFrozen(player)) { return false; }
        UUID from = runId(source), to = runId(target);
        if (from == null && to == null) { return !InstanceServiceDimension.isDungeon(level.dimension()); }
        if (from == null || !from.equals(to)) { return false; }
        var service = InstanceService.find(level.getServer());
        var run = service == null ? null : service.run(from);
        UUID actor = service == null ? null : service.contributingPlayer(source), recipient = service == null ? null : service.contributingPlayer(target);
        return run != null && service.healthy() && run.record.phase.isCombatTimed() && source.isAlive() && target.isAlive()
                && actor != null && recipient != null && service.canAct(actor)
                && service.encounters().canDamage(source, target);
    }
}
