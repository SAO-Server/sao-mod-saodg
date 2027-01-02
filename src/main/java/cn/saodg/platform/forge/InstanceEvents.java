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
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.player.ArrowLooseEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public final class InstanceEvents {
    private static boolean defeatGuard;

    // Register after the SAO revive/downed handlers. A canceled death must never count twice.
    @SubscribeEvent
    public static synchronized void installDefeatGuard(net.minecraftforge.event.server.ServerStartingEvent event) {
        if (defeatGuard) return;
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, false,
                LivingDeathEvent.class, InstanceEvents::protectFinalDeath);
        defeatGuard = true;
    }

    public static boolean defeatGuardReady() { return defeatGuard; }

    private static void protectFinalDeath(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player) || !dungeon(player.level())) return;
        var service = InstanceService.find(player.server);
        if (service == null || !service.protectDefeat(player)) return;
        event.setCanceled(true);
        player.setHealth(1.0f);
        player.clearFire();
        player.fallDistance = 0;
    }

    private static boolean dungeon(Level level) { return InstanceServiceDimension.isDungeon(level.dimension()); }

    /** Food and drinks keep their unmodified vanilla use; no extra nutrition or full-hunger bypass is granted. */
    private static boolean edible(net.minecraft.world.item.ItemStack stack) {
        return stack.isEdible() || stack.getUseAnimation() == net.minecraft.world.item.UseAnim.DRINK;
    }

    @SubscribeEvent
    public static void mobGriefing(net.minecraftforge.event.entity.EntityMobGriefingEvent event) {
        if (dungeon(event.getEntity().level())) { event.setResult(net.minecraftforge.eventbus.api.Event.Result.DENY); }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void dungeonSpawning(TickEvent.LevelTickEvent event) {
        if (event.phase == TickEvent.Phase.START && event.level instanceof net.minecraft.server.level.ServerLevel level && dungeon(level)) {
            // Forced instance chunks still run vanilla spawn searches even with a void biome.
            // Difficulty updates reset these flags, so enforce them before each dungeon level tick.
            // Explicit encounter/companion insertion does not use the natural spawning flags.
            level.getChunkSource().setSpawnSettings(false, false);
        }
    }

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
            cn.saodg.integration.sao.SaoEpicHooks.loggedOut(player);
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
        if (event.getSource().getEntity() instanceof cn.saodg.platform.forge.entity.DungeonBrute && !(target instanceof ServerPlayer)) {
            event.setCanceled(true); return;
        }
        if (target instanceof ServerPlayer member && target.level() instanceof net.minecraft.server.level.ServerLevel world) {
            var service = InstanceService.find(world.getServer()); var run = service == null ? null : service.runForPlayer(member.getUUID());
            if (run != null && (run.record.phase == cn.saodg.domain.run.RunPhase.SETTLING || dungeon(member.level()) && (run.record.phase == cn.saodg.domain.run.RunPhase.GENERATING || run.record.phase == cn.saodg.domain.run.RunPhase.READY))) { event.setCanceled(true); return; }
        }
        if (target instanceof ServerPlayer player && AssetGuard.frozen(player)) { event.setCanceled(true); return; }
        Entity source = event.getSource().getEntity();
        if (event.getSource().getDirectEntity() instanceof Projectile projectile && projectile.level() instanceof net.minecraft.server.level.ServerLevel projectileLevel) {
            var service = InstanceService.find(projectileLevel.getServer());
            if (dungeon(projectileLevel) || dungeon(target.level()) || service != null && service.projectiles().scoped(projectile)) {
                if (service == null || !service.encounters().canDamage(projectile, target)) { event.setCanceled(true); return; }
                source = projectile;
            }
        }
        if (source == null) { source = event.getSource().getDirectEntity(); }
        source = cn.saodg.application.ProjectileEffectScope.source(source);
        if (source == null) { return; }
        InstanceService runtime = source.level() instanceof net.minecraft.server.level.ServerLevel sourceLevel ? InstanceService.find(sourceLevel.getServer()) : null;
        var actor = runtime == null ? null : runtime.contributingPlayer(source);
        if (actor != null && !runtime.effectAllowed(source) && !Boolean.TRUE.equals(cn.saodg.application.SkillAreaPolicy.permission(source, target))) { event.setCanceled(true); return; }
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
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void managedDrops(net.minecraftforge.event.entity.living.LivingDropsEvent event) {
        if (!(event.getEntity().level() instanceof net.minecraft.server.level.ServerLevel level)) { return; }
        var runtime = InstanceService.find(level.getServer()); if (runtime == null) { return; }
        var run = runtime.run(runtime.ownerOf(event.getEntity()));
        if (run != null && runtime.isRegisteredEnemy(run, event.getEntity())) { event.getDrops().clear(); event.setCanceled(true); }
    }
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void managedExperience(net.minecraftforge.event.entity.living.LivingExperienceDropEvent event) {
        if (!(event.getEntity().level() instanceof net.minecraft.server.level.ServerLevel level)) { return; }
        var runtime = InstanceService.find(level.getServer()); if (runtime == null) { return; }
        var run = runtime.run(runtime.ownerOf(event.getEntity()));
        if (run != null && runtime.isRegisteredEnemy(run, event.getEntity())) { event.setDroppedExperience(0); event.setCanceled(true); }
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void managedConversion(net.minecraftforge.event.entity.living.LivingConversionEvent.Pre event) {
        if (!(event.getEntity().level() instanceof net.minecraft.server.level.ServerLevel level)) { return; }
        var runtime = InstanceService.find(level.getServer()); if (runtime == null) { return; }
        var run = runtime.run(runtime.ownerOf(event.getEntity()));
        if (run == null || !runtime.isRegisteredEnemy(run, event.getEntity())) { return; }
        // Wave progress owns exact UUIDs; replacing a body is neither a kill nor a new wave.
        // Bound native retries instead of re-emitting the conversion event every tick.
        event.setCanceled(true); event.setConversionTimer(200);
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
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void projectileJoin(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof Projectile projectile) || !(event.getLevel() instanceof net.minecraft.server.level.ServerLevel level) || !dungeon(level)) { return; }
        var service = InstanceService.find(level.getServer()); if (service == null) { return; }
        try { service.projectiles().joined(projectile, event.loadedFromDisk()); }
        catch (Exception error) {
            // Preserve any item already removed by the native weapon; unknown projectiles receive no effect permission.
            Saodg.LOGGER.error("SAODG projectile birth remained unconfirmed: {}", projectile.getUUID(), error);
            var run = service.run(service.ownerOf(projectile.getOwner()));
            if (run != null) { try { service.abort(run.record.id, "projectile_birth_unconfirmed"); } catch (Exception secondary) { Saodg.LOGGER.error("SAODG projectile scene return pending", secondary); } }
        }
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void escrowedProjectileJoin(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof net.minecraft.world.entity.projectile.AbstractArrow arrow) || !(event.getLevel() instanceof net.minecraft.server.level.ServerLevel level)) { return; }
        var service = InstanceService.find(level.getServer()); if (service == null || service.itemReturns() == null) { return; }
        try { if (service.itemReturns().suppressDuplicate(arrow)) { event.setCanceled(true); } }
        catch (RuntimeException error) { Saodg.LOGGER.warn("SAODG previous projectile copy preserved: {}", arrow.getUUID(), error); }
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void projectileImpact(ProjectileImpactEvent event) {
        if (!(event.getProjectile().level() instanceof net.minecraft.server.level.ServerLevel level)) { return; }
        var service = InstanceService.find(level.getServer()); var projectile = event.getProjectile();
        if (service == null) { if (dungeon(level)) { event.setCanceled(true); } return; }
        if (!service.projectiles().scoped(projectile)) { return; }
        var hit = event.getRayTraceResult(); boolean allowed = service.projectiles().canImpact(projectile, hit);
        if (hit instanceof net.minecraft.world.phys.EntityHitResult entityHit) { allowed &= service.projectiles().canHit(projectile, entityHit.getEntity()); }
        if (!allowed) {
            // Forge STOP_AT_CURRENT_NO_DAMAGE discards arrows; cancellation preserves recoverable projectiles.
            event.setCanceled(true);
            try { service.projectiles().rejectImpact(projectile); }
            catch (Exception error) { Saodg.LOGGER.error("SAODG projectile impact recovery pending: {}", projectile.getUUID(), error); }
        }
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void arrowLoose(ArrowLooseEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !dungeon(player.level())) { return; }
        var service = InstanceService.find(player.server);
        if (service == null || !service.projectiles().mayFire(player, 1)) { event.setCharge(-1); player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("saodg.projectile.unavailable")); }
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
            boolean handled = false;
            if (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND && event.getEntity() instanceof ServerPlayer player) {
                var service = InstanceService.find(player.server);
                if (service != null) {
                    try { handled = service.encounters().interact(player, event.getPos()); }
                    catch (Exception error) {
                        Saodg.LOGGER.error("SAODG interaction failed for {}", player.getUUID(), error);
                        var run = service.run(service.ownerOf(player));
                        if (run != null) {
                            try { service.abort(run.record.id, "interaction_error"); } catch (Exception secondary) { Saodg.LOGGER.error("SAODG interaction abort pending", secondary); }
                        }
                    }
                }
            }
            event.setCanceled(true);
            if (!handled && edible(event.getItemStack())) {
                // Scenery stays protected, while unconsumed food/drink clicks fall through to vanilla item use.
                event.setCancellationResult(net.minecraft.world.InteractionResult.PASS);
            }
        }
    }
    @SubscribeEvent
    public static void interactItem(PlayerInteractEvent.RightClickItem event) {
        if (AssetGuard.frozen(event.getEntity())) { event.setCanceled(true); return; }
        // SAO's own skill weapons cast from Item#use; the instance gate must let that native entry run.
        if (cn.saodg.integration.sao.SaoAbilityItems.ability(event.getItemStack())) {
            // Outside a playable run the click still reaches SAO, so say why nothing happens.
            if (dungeon(event.getLevel()) && event.getEntity() instanceof ServerPlayer player) {
                var service = InstanceService.find(player.server);
                var run = service == null ? null : service.runForPlayer(player.getUUID());
                if (run == null || !service.healthy() || !run.record.phase.isCombatTimed() || !service.canAct(player.getUUID())
                        || !service.encounters().legalPosition(run, player)) { cn.saodg.integration.sao.SaoAbilityItems.blocked(player); }
            }
            return;
        }
        if (!dungeon(event.getLevel())) { return; }
        var stack = event.getItemStack();
        if (edible(stack)) { return; }
        if (!RangedUsePolicy.ranged(stack) || !RangedUsePolicy.ammunition(event.getEntity(), stack)) { event.setCanceled(true); return; }
        if (event.getEntity() instanceof ServerPlayer player) {
            var service = InstanceService.find(player.server);
            if (service == null || !service.projectiles().mayFire(player, 3)) { event.setCanceled(true); }
        }
    }
    @SubscribeEvent
    public static void interactEntity(PlayerInteractEvent.EntityInteract event) {
        if (event.getTarget() instanceof cn.saodg.platform.forge.entity.DungeonMarker || event.getTarget().getTags().contains("saodg_secret_guide") || event.getTarget().getTags().contains("saodg_room_prop")) {
            if (event.getEntity() instanceof ServerPlayer player && event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND && !AssetGuard.frozen(player)) {
                var service = InstanceService.find(player.server);
                try { if (service != null) {
                    var secrets = service.encounters().secrets();
                    if (event.getTarget().getTags().contains("saodg_secret_clue")) { secrets.clue(player, event.getTarget()); }
                    else if (event.getTarget().getTags().contains("saodg_room_prop")) { secrets.prop(player, event.getTarget()); }
                    else { secrets.guide(player, event.getTarget()); }
                } }
                catch (java.io.IOException error) {
                    cn.saodg.bootstrap.Saodg.LOGGER.warn("SAODG secret interaction failed for player {}", player.getUUID(), error);
                    player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("saodg.secret.changed"));
                }
            }
            event.setCanceled(true); event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS); return;
        }
        if (event.getTarget() instanceof cn.saodg.platform.forge.entity.DungeonMathNpc npc) {
            boolean accepted = !AssetGuard.frozen(event.getEntity()) && npc.talk(event.getEntity(), event.getHand()).consumesAction();
            event.setCancellationResult(accepted ? net.minecraft.world.InteractionResult.SUCCESS : net.minecraft.world.InteractionResult.FAIL);
            event.setCanceled(true); return;
        }
        if (event.getTarget() instanceof cn.saodg.platform.forge.entity.DungeonRewardChest chest) {
            boolean accepted = !AssetGuard.frozen(event.getEntity()) && chest.interact(event.getEntity(), event.getHand()).consumesAction();
            event.setCancellationResult(accepted ? net.minecraft.world.InteractionResult.SUCCESS : net.minecraft.world.InteractionResult.FAIL);
            event.setCanceled(true); return;
        }
        if (dungeon(event.getLevel()) || AssetGuard.frozen(event.getEntity())) { event.setCanceled(true); }
    }
    @SubscribeEvent
    public static void interactEntityPart(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.getTarget() instanceof cn.saodg.platform.forge.entity.DungeonMarker || event.getTarget().getTags().contains("saodg_secret_guide") || event.getTarget().getTags().contains("saodg_room_prop")) {
            if (event.getEntity() instanceof ServerPlayer player && event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND && !AssetGuard.frozen(player)) {
                var service = InstanceService.find(player.server);
                try { if (service != null) {
                    var secrets = service.encounters().secrets();
                    if (event.getTarget().getTags().contains("saodg_secret_clue")) { secrets.clue(player, event.getTarget()); }
                    else if (event.getTarget().getTags().contains("saodg_room_prop")) { secrets.prop(player, event.getTarget()); }
                    else { secrets.guide(player, event.getTarget()); }
                } }
                catch (java.io.IOException error) {
                    cn.saodg.bootstrap.Saodg.LOGGER.warn("SAODG secret interaction failed for player {}", player.getUUID(), error);
                    player.sendSystemMessage(net.minecraft.network.chat.Component.translatable("saodg.secret.changed"));
                }
            }
            event.setCanceled(true); event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS); return;
        }
        if (event.getTarget() instanceof cn.saodg.platform.forge.entity.DungeonMathNpc npc) {
            boolean accepted = !AssetGuard.frozen(event.getEntity()) && npc.talk(event.getEntity(), event.getHand()).consumesAction();
            event.setCancellationResult(accepted ? net.minecraft.world.InteractionResult.SUCCESS : net.minecraft.world.InteractionResult.FAIL);
            event.setCanceled(true); return;
        }
        if (event.getTarget() instanceof cn.saodg.platform.forge.entity.DungeonRewardChest chest) {
            boolean accepted = !AssetGuard.frozen(event.getEntity()) && chest.interact(event.getEntity(), event.getHand()).consumesAction();
            event.setCancellationResult(accepted ? net.minecraft.world.InteractionResult.SUCCESS : net.minecraft.world.InteractionResult.FAIL);
            event.setCanceled(true); return;
        }
        if (dungeon(event.getLevel()) || AssetGuard.frozen(event.getEntity())) { event.setCanceled(true); }
    }
    @SubscribeEvent
    public static void mount(EntityMountEvent event) {
        if (event.isMounting() && (dungeon(event.getEntityMounting().level()) || SaodgApi.isManaged(event.getEntityMounting())
                || SaodgApi.isManaged(event.getEntityBeingMounted()))) { event.setCanceled(true); }
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void pickupItem(EntityItemPickupEvent event) {
        if (dungeon(event.getEntity().level()) || AssetGuard.frozen(event.getEntity())) { event.setCanceled(true); }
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
        if ((dungeon(level) || InstanceServiceDimension.isDungeon(event.getDimension()) || SaodgApi.isManaged(event.getEntity()))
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
