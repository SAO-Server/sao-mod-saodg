package cn.saodg.application;

import cn.saodg.domain.encounter.EnemyAttackCycle;
import cn.saodg.domain.encounter.EnemyBehavior;
import cn.saodg.integration.sao.SaoStatusHooks;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Bounded server-owned attacks for explicit wave behaviors, independent of native zombie melee. */
public final class EnemyCombatService {
    private record Attack(Vec3 source, Vec3 center, Vec3 facing, long damageSequence, float health) {}
    private static final class Controller {
        final UUID run;
        final int room;
        final EnemyBehavior behavior;
        final EnemyAttackCycle cycle;
        Zombie entity;
        Attack attack;
        boolean ownsPause;
        long damageSequence;
        float observedHealth;
        Controller(UUID run, int room, Zombie entity, EnemyBehavior behavior, long now) {
            this.run = run; this.room = room; this.entity = entity; this.behavior = behavior;
            cycle = new EnemyAttackCycle(behavior, now + 20); observedHealth = entity.getHealth();
        }
    }
    private final MinecraftServer server;
    private final InstanceService instances;
    private final EncounterService encounters;
    private final Map<UUID, Controller> controllers = new LinkedHashMap<>();
    public EnemyCombatService(MinecraftServer server, InstanceService instances, EncounterService encounters) {
        this.server = server; this.instances = instances; this.encounters = encounters;
    }
    public void register(InstanceService.RuntimeRun run, int room, Zombie entity, EnemyBehavior behavior) throws IOException {
        if (controllers.size() >= 512 || controllers.containsKey(entity.getUUID()) || !instances.isRegisteredEnemy(run, entity)) {
            throw new IOException("invalid tactical enemy registration/capacity");
        }
        var registration = run.record.managed.get(entity.getUUID());
        var kind = run.layout.rooms().get(room).kind();
        String role = registration.miniboss() ? "miniboss" : kind == cn.saodg.domain.layout.Layout.Kind.ELITE ? "elite"
                : kind == cn.saodg.domain.layout.Layout.Kind.OUTPOST ? "outpost" : "ordinary";
        var stats = run.record.encounterTuning.profile().stats(role, room,
                String.valueOf(net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(entity.getType())));
        entity.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(stats == null ? behavior.movementSpeed() : stats.speed());
        presentation(entity, behavior, 0);
        entity.setCustomName(Component.translatable("entity.saodg.ruins_enemy." + behavior.role().name().toLowerCase(java.util.Locale.ROOT)));
        entity.setCustomNameVisible(true);
        controllers.put(entity.getUUID(), new Controller(run.record.id, room, entity, behavior, server.getTickCount()));
    }
    /** Only the indexed controller body loses vanilla melee; copied tags never opt a mob in. */
    public boolean suppressesNativeMelee(Entity entity) {
        if (entity == null || !server.isSameThread()) { return false; }
        var controller = controllers.get(entity.getUUID());
        var run = controller == null ? null : instances.run(controller.run);
        return run != null && controller.entity == entity && instances.isRegisteredEnemy(run, entity);
    }
    /** Called after the actual health setter, including heal-after-damage within one tick. */
    public void observeHealth(Entity entity) {
        if (!suppressesNativeMelee(entity)) { return; }
        var controller = controllers.get(entity.getUUID()); float health = controller.entity.getHealth();
        if (health < controller.observedHealth) { controller.damageSequence++; }
        controller.observedHealth = health;
    }
    private static void presentation(Zombie entity, EnemyBehavior behavior, int state) {
        if (entity instanceof DungeonEnemy custom) { custom.combatPresentation(behavior.role().ordinal(), state); }
    }
    public void close(UUID run) {
        controllers.entrySet().removeIf(entry -> {
            if (!entry.getValue().run.equals(run)) { return false; }
            pause(entry.getValue()); entry.getValue().entity.setTarget(null); return true;
        });
    }
    public void stop() { for (UUID run : controllers.values().stream().map(c -> c.run).distinct().toList()) { close(run); } }

    public void tick(InstanceService.RuntimeRun run) {
        long now = server.getTickCount();
        var ordered = controllers.values().stream().filter(c -> c.run.equals(run.record.id))
                .sorted(Comparator.comparingLong((Controller c) -> c.cycle.readyAt()).thenComparing(c -> c.entity.getUUID())).toList();
        for (Controller controller : ordered) { tick(run, controller, now); }
    }
    private void tick(InstanceService.RuntimeRun run, Controller c, long now) {
        var world = c.entity.level(); var actual = world instanceof ServerLevel level ? level.getEntity(c.entity.getUUID()) : null;
        if (run.record.confirmedEnemyDeaths.contains(c.entity.getUUID()) || actual != null && !actual.isAlive()) {
            pause(c); controllers.remove(c.entity.getUUID()); return;
        }
        if (!(actual instanceof Zombie enemy) || !instances.isRegisteredEnemy(run, enemy)) { cancel(c, now, 2); return; }
        if (enemy != c.entity) {
            // The run journal owns this UUID/type. Loading a new body never resumes an old telegraph or hit.
            c.entity = enemy; c.observedHealth = enemy.getHealth(); c.attack = null; c.cycle.cancel(now); resume(c);
            presentation(enemy, c.behavior, 2);
        }
        if (!valid(run, c) || enemy.isNoAi() && !c.ownsPause || SaoStatusHooks.holdsNpcActions(enemy)) {
            cancel(c, now, 3); return;
        }
        if (c.attack != null) {
            Attack attack = c.attack;
            if (enemy.position().distanceToSqr(attack.source()) > .5625) { cancel(c, now, 3); return; }
            pause(c); face(enemy, attack.facing());
            if (now % 4 == 0) { warning(run, c, attack, false); }
            var outcome = c.cycle.advance(now, c.damageSequence != attack.damageSequence() || enemy.getHealth() < attack.health());
            if (outcome != EnemyAttackCycle.Outcome.NONE) {
                c.attack = null; presentation(enemy, c.behavior, outcome == EnemyAttackCycle.Outcome.INTERRUPTED ? 3 : 2);
                if (outcome == EnemyAttackCycle.Outcome.IMPACT) { impact(run, c, attack); }
            }
            return;
        }
        if (!c.cycle.ready(now)) { pause(c); return; }
        resume(c); presentation(enemy, c.behavior, 0);
        if (controllers.values().stream().filter(other -> other.cycle.windingUp()).count() >= 12
                || controllers.values().stream().filter(other -> other.run.equals(c.run) && other.cycle.windingUp()).count() >= 6) { return; }
        var targets = targets(run, c).stream().filter(player -> player.distanceToSqr(enemy) <= c.behavior.engageRange() * c.behavior.engageRange())
                .filter(enemy::hasLineOfSight).sorted(Comparator.comparingDouble((ServerPlayer player) -> player.distanceToSqr(enemy)).thenComparing(ServerPlayer::getUUID)).toList();
        if (targets.isEmpty()) { return; }
        var target = targets.get(0); Vec3 facing = target.position().subtract(enemy.position()).multiply(1, 0, 1).normalize();
        if (facing.lengthSqr() < .5) { facing = new Vec3(0, 0, 1); }
        Vec3 center = c.behavior.role() == EnemyBehavior.Role.CHANNELER ? target.position() : enemy.position();
        if (!segment(run, c.room, enemy.position(), center) || !line(enemy, enemy.getEyePosition(), center.add(0, .5, 0))) { return; }
        Attack attack = new Attack(enemy.position(), center, facing, c.damageSequence, enemy.getHealth());
        if (!c.cycle.begin(now)) { return; }
        c.attack = attack; pause(c); face(enemy, facing); presentation(enemy, c.behavior, 1);
        if (!warning(run, c, attack, true)) { cancel(c, now, 2); }
    }
    private boolean valid(InstanceService.RuntimeRun run, Controller c) {
        var enemy = c.entity; var registration = run.record.managed.get(enemy.getUUID());
        return instances.healthy() && run.record.phase.isCombatTimed() && enemy.isAlive() && !enemy.isRemoved()
                && run.record.id.equals(instances.ownerOf(enemy)) && registration != null && registration.room() == c.room
                && instances.isRegisteredEnemy(run, enemy) && encounters.legalPosition(run, enemy) && instances.effectAllowed(enemy);
    }
    private List<ServerPlayer> targets(InstanceService.RuntimeRun run, Controller c) {
        List<ServerPlayer> result = new ArrayList<>();
        for (UUID id : run.record.members) {
            var player = server.getPlayerList().getPlayer(id);
            if (player == null || player.hasDisconnected() || !instances.canAct(id) || player.level() != c.entity.level() || !run.record.id.equals(instances.ownerOf(player))) { continue; }
            var room = encounters.roomAt(run, player.blockPosition());
            if (room != null && room.index() == c.room && encounters.legalPosition(run, player) && encounters.canDamage(c.entity, player)) { result.add(player); }
        }
        return result;
    }
    private void impact(InstanceService.RuntimeRun run, Controller c, Attack attack) {
        double amount = c.entity.getAttributeValue(Attributes.ATTACK_DAMAGE) * c.behavior.damageScale();
        for (ServerPlayer target : targets(run, c)) {
            if (!valid(run, c) || c.entity.position().distanceToSqr(attack.source()) > .5625) { return; }
            Vec3 difference = target.position().subtract(attack.center());
            if (Math.abs(difference.y) > 2.5 || !c.behavior.contains(difference.x, difference.z, attack.facing().x, attack.facing().z)
                    || !segment(run, c.room, attack.source(), attack.center()) || !segment(run, c.room, attack.center(), target.position())
                    || !line(c.entity, attack.source().add(0, c.entity.getEyeHeight(), 0), attack.center().add(0, .5, 0))
                    || !line(c.entity, attack.center().add(0, .5, 0), target.getEyePosition()) || !encounters.canDamage(c.entity, target)) { continue; }
            target.hurt(c.entity.level().damageSources().mobAttack(c.entity), (float) amount);
        }
    }
    private boolean segment(InstanceService.RuntimeRun run, int room, Vec3 start, Vec3 end) {
        int samples = Math.max(1, (int) Math.ceil(start.distanceTo(end) * 2)); if (samples > 96) { return false; }
        for (int i = 0; i <= samples; i++) {
            var placed = encounters.roomAt(run, BlockPos.containing(start.lerp(end, i / (double) samples)));
            if (placed == null || placed.index() != room) { return false; }
        }
        return true;
    }
    private boolean line(Zombie enemy, Vec3 from, Vec3 to) {
        return enemy.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, enemy)).getType() == HitResult.Type.MISS;
    }
    private boolean warning(InstanceService.RuntimeRun run, Controller c, Attack attack, boolean started) {
        var points = outline(c.behavior, attack); boolean delivered = false;
        for (ServerPlayer viewer : targets(run, c)) {
            for (Vec3 point : points) {
                delivered |= ((ServerLevel) c.entity.level()).sendParticles(viewer, ParticleTypes.END_ROD, true, point.x, point.y + .15, point.z, 1, 0, 0, 0, 0);
            }
            if (started) {
                viewer.displayClientMessage(Component.translatable("saodg.enemy.warning." + c.behavior.role().name().toLowerCase(java.util.Locale.ROOT)), true);
                viewer.playNotifySound(SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.HOSTILE, .45F, c.behavior.role() == EnemyBehavior.Role.CHANNELER ? .6F : 1.1F);
            }
        }
        return delivered;
    }
    private static List<Vec3> outline(EnemyBehavior behavior, Attack attack) {
        List<Vec3> points = new ArrayList<>(); Vec3 facing = attack.facing(), side = new Vec3(-facing.z, 0, facing.x);
        if (behavior.role() == EnemyBehavior.Role.CHANNELER) {
            for (int i = 0; i < 20; i++) { double angle = i * Math.PI / 10; points.add(attack.center().add(Math.cos(angle) * behavior.extent(), 0, Math.sin(angle) * behavior.extent())); }
        } else if (behavior.role() == EnemyBehavior.Role.DUELIST) {
            for (int i = 0; i <= 8; i++) {
                Vec3 center = attack.center().add(facing.scale(behavior.extent() * i / 8));
                points.add(center.add(side.scale(behavior.halfWidth()))); points.add(center.add(side.scale(-behavior.halfWidth())));
            }
        } else {
            for (int i = 0; i <= 12; i++) {
                double angle = Math.toRadians(-behavior.halfAngleDegrees() + 2 * behavior.halfAngleDegrees() * i / 12);
                Vec3 edge = facing.scale(Math.cos(angle)).add(side.scale(Math.sin(angle)));
                points.add(attack.center().add(edge.scale(behavior.extent())));
                if (i == 0 || i == 12) { for (int step = 1; step <= 4; step++) { points.add(attack.center().add(edge.scale(behavior.extent() * step / 5))); } }
            }
        }
        return points;
    }
    private static void face(Zombie enemy, Vec3 facing) {
        float yaw = (float) (Math.toDegrees(Math.atan2(facing.z, facing.x)) - 90); enemy.setYRot(yaw); enemy.setYBodyRot(yaw); enemy.setYHeadRot(yaw);
    }
    private static void pause(Controller c) {
        if (!c.entity.isNoAi()) { c.entity.setNoAi(true); c.ownsPause = true; }
        c.entity.getNavigation().stop(); var velocity = c.entity.getDeltaMovement(); c.entity.setDeltaMovement(0, velocity.y, 0);
    }
    private static void resume(Controller c) { if (c.ownsPause) { c.entity.setNoAi(false); c.ownsPause = false; } }
    private static void cancel(Controller c, long now, int state) {
        c.attack = null; c.cycle.cancel(now); pause(c); presentation(c.entity, c.behavior, state);
    }
}
