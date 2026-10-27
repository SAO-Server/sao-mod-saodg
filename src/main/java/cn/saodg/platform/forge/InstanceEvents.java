package cn.saodg.platform.forge;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public final class InstanceEvents {
    private static boolean dungeon(Level level) { return level.dimension().equals(InstanceServiceDimension.KEY); }

    @SubscribeEvent
    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var service = InstanceService.find(player.server);
            if (service != null) {
                try { service.loggedIn(player); }
                catch (Exception error) {
                    Saodg.LOGGER.error("SAODG login return pending for {}", player.getUUID(), error);
                    player.connection.disconnect(net.minecraft.network.chat.Component.translatable("saodg.error.return_pending"));
                }
            } else if (dungeon(player.level())) {
                player.connection.disconnect(net.minecraft.network.chat.Component.translatable("saodg.error.return_pending"));
            }
        }
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var service = InstanceService.find(player.server); if (service != null) { service.loggedOut(player); }
        }
    }

    @SubscribeEvent
    public static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var service = InstanceService.find(player.server);
            if (service != null) {
                service.respawned(player);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void attack(LivingAttackEvent event) {
        Entity target = event.getEntity();
        if (target instanceof ServerPlayer player && AssetGuard.frozen(player)) { event.setCanceled(true); return; }
        Entity source = event.getSource().getEntity();
        if (source == null) { source = event.getSource().getDirectEntity(); }
        for (int depth = 0; depth < 8 && source instanceof Projectile projectile && projectile.getOwner() != null; depth++) { source = projectile.getOwner(); }
        if (source == null) { return; }
        InstanceService runtime = source.level() instanceof net.minecraft.server.level.ServerLevel sourceLevel ? InstanceService.find(sourceLevel.getServer()) : null;
        var actor = runtime == null ? null : runtime.contributingPlayer(source);
        if (actor != null && !runtime.canAct(actor)) { event.setCanceled(true); return; }
        var victimRun = SaodgApi.runId(target); var attackerRun = SaodgApi.runId(source);
        if ((victimRun != null || attackerRun != null) && (victimRun == null || !victimRun.equals(attackerRun))) { event.setCanceled(true); }
        else if (victimRun != null && actor != null && runtime.contributingPlayer(target) != null) { event.setCanceled(true); }
        else if (dungeon(target.level()) && victimRun == null) { event.setCanceled(true); }
        else if (victimRun != null && target.level() instanceof net.minecraft.server.level.ServerLevel level) {
            var service = InstanceService.find(level.getServer());
            if (service == null || !service.encounters().canDamage(source, target)) { event.setCanceled(true); }
        }
    }

    @SubscribeEvent
    public static void changeTarget(LivingChangeTargetEvent event) {
        if (event.getNewTarget() == null || !(event.getEntity().level() instanceof net.minecraft.server.level.ServerLevel level)) { return; }
        var source = SaodgApi.runId(event.getEntity()); var target = SaodgApi.runId(event.getNewTarget());
        if (source == null && target == null && !dungeon(level)) { return; }
        var service = InstanceService.find(level.getServer());
        if (source == null || !source.equals(target) || service == null || !service.encounters().canDamage(event.getEntity(), event.getNewTarget())
                || service.contributingPlayer(event.getEntity()) != null && service.contributingPlayer(event.getNewTarget()) != null) { event.setCanceled(true); }
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void companionJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof net.minecraft.server.level.ServerLevel level) || !dungeon(level)) { return; }
        var service = InstanceService.find(level.getServer()); if (service == null) { return; }
        try { service.companions().joined(event.getEntity()); }
        catch (Exception error) {
            // The native owner may already have committed this deployment before addFreshEntity.
            // Preserve the actual asset; no lease means no combat authority and cleanup must retain it.
            Saodg.LOGGER.error("SAODG companion retained without a confirmed lease: {}", event.getEntity().getUUID(), error);
            for (var run : service.runs()) {
                if (!service.inside(run, event.getEntity().blockPosition())) { continue; }
                try {
                    service.abort(run.record.id, "companion_join_unconfirmed");
                    if (service.slots().get(run.record.slot).state() != cn.saodg.domain.instance.SlotAllocator.State.QUARANTINED) {
                        service.quarantine(run, "companion_join_unconfirmed");
                    }
                } catch (Exception secondary) { Saodg.LOGGER.error("SAODG companion scene recovery pending", secondary); }
            }
        }
    }
    @SubscribeEvent
    public static void breakBlock(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof Level level && dungeon(level)) { event.setCanceled(true); }
    }
    @SubscribeEvent
    public static void placeBlock(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof Level level && dungeon(level)) { event.setCanceled(true); }
    }
    @SubscribeEvent
    public static void fluid(BlockEvent.FluidPlaceBlockEvent event) {
        if (event.getLevel() instanceof Level level && dungeon(level)) { event.setCanceled(true); }
    }
    @SubscribeEvent
    public static void interact(PlayerInteractEvent.RightClickBlock event) {
        if (AssetGuard.frozen(event.getEntity())) { event.setCanceled(true); return; }
        if (dungeon(event.getLevel())) {
            event.setCanceled(true);
            if (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND && event.getEntity() instanceof ServerPlayer player) {
                var service = InstanceService.find(player.server);
                if (service != null) {
                    try { service.encounters().interact(player, event.getPos()); }
                    catch (Exception error) {
                        Saodg.LOGGER.error("SAODG interaction failed for {}", player.getUUID(), error);
                        var run = service.run(service.ownerOf(player));
                        if (run != null) {
                            try { service.abort(run.record.id, "interaction_error"); } catch (Exception secondary) { Saodg.LOGGER.error("SAODG interaction abort pending", secondary); }
                        }
                    }
                }
            }
        }
    }
    @SubscribeEvent
    public static void interactItem(PlayerInteractEvent.RightClickItem event) {
        if (dungeon(event.getLevel()) || AssetGuard.frozen(event.getEntity())) { event.setCanceled(true); }
    }
    @SubscribeEvent
    public static void interactEntity(PlayerInteractEvent.EntityInteract event) {
        if (dungeon(event.getLevel()) || AssetGuard.frozen(event.getEntity())) { event.setCanceled(true); }
    }
    @SubscribeEvent
    public static void interactEntityPart(PlayerInteractEvent.EntityInteractSpecific event) {
        if (dungeon(event.getLevel()) || AssetGuard.frozen(event.getEntity())) { event.setCanceled(true); }
    }
    @SubscribeEvent
    public static void mount(EntityMountEvent event) {
        if (event.isMounting() && (dungeon(event.getEntityMounting().level()) || SaodgApi.isManaged(event.getEntityMounting())
                || SaodgApi.isManaged(event.getEntityBeingMounted()))) { event.setCanceled(true); }
    }
    @SubscribeEvent
    public static void explosion(ExplosionEvent.Detonate event) {
        if (dungeon(event.getLevel())) { event.getAffectedBlocks().clear(); }
    }
    @SubscribeEvent
    public static void teleport(EntityTeleportEvent event) {
        if (dungeon(event.getEntity().level())) { event.setCanceled(true); }
    }
    @SubscribeEvent
    public static void travel(EntityTravelToDimensionEvent event) {
        if (!(event.getEntity().level() instanceof net.minecraft.server.level.ServerLevel level)) { return; }
        var service = InstanceService.find(level.getServer());
        if ((dungeon(level) || event.getDimension().equals(InstanceServiceDimension.KEY) || SaodgApi.isManaged(event.getEntity()))
                && (service == null || !service.isControlledTeleport(event.getEntity()))) { event.setCanceled(true); }
    }
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void death(LivingDeathEvent event) {
        if (event.getEntity().level() instanceof net.minecraft.server.level.ServerLevel level) {
            var service = InstanceService.find(level.getServer()); if (service != null) { service.encounters().candidateDeath(event); }
        }
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void damage(LivingDamageEvent event) {
        if (event.getEntity().level() instanceof net.minecraft.server.level.ServerLevel level) {
            var service = InstanceService.find(level.getServer()); if (service != null) { service.encounters().damage(event); }
        }
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void protectUnconfirmedAssets(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && AssetGuard.frozen(player)) { event.setCanceled(true); player.setHealth(Math.max(1, player.getHealth())); }
    }
    private InstanceEvents() {}
}
