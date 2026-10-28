package cn.saodg.application;

import cn.saodg.domain.encounter.BossDefinition;
import cn.saodg.domain.encounter.SentinelCharge;
import cn.saodg.domain.encounter.SentinelStages;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.integration.sao.SaoStatusHooks;
import cn.saodg.platform.forge.ReturnLocation;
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
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Finite boss attacks. Stage ownership/death confirmation remain in EncounterService; no AI state is resumed from NBT. */
public final class SentinelCombatService {
    public static final class State {
        private DungeonEnemy body;
        private long readyAt;
        private long attackNumber;
        private long lastTick = Long.MIN_VALUE;
        private Attack attack;
        private SentinelCharge charge;
        private Vec3 expected;
        private final Set<UUID> struck = new HashSet<>();
        private boolean recovering;
        public State(long tick, BossDefinition definition) { readyAt = tick + definition.firstInterval(); }
        public void reset(long tick, int opening) {
            attack = null; charge = null; struck.clear(); expected = null; attackNumber = 0; recovering = false; readyAt = tick + opening; lastTick = tick;
        }
        public int presentation(long tick, SentinelStages.Phase phase) {
            if (phase == SentinelStages.Phase.SEALS || phase == SentinelStages.Phase.DEFEATED) { return -1; }
            return charge != null ? 3 : attack != null ? attack.kind() : recovering && tick < readyAt ? 4 : -1;
        }
        public String diagnostic(long tick) { return charge != null ? "CHARGING" : attack != null ? "WINDUP" : tick < readyAt ? "RECOVERY" : "READY"; }
        public long readyAt() { return readyAt; }
    }
    private record Attack(long ordinal, int kind, Vec3 from, Vec3 center, Vec3 toward, long impact, double distance, UUID target) {}
    private final MinecraftServer server;
    private final InstanceService instances;
    private final EncounterService encounters;
    public SentinelCombatService(MinecraftServer server, InstanceService instances, EncounterService encounters) {
        this.server = server; this.instances = instances; this.encounters = encounters;
    }
    public void tick(InstanceService.RuntimeRun run, int room, DungeonEnemy boss, BossDefinition definition, SentinelStages.Phase phase, State state) {
        long now = server.getTickCount();
        if (phase == SentinelStages.Phase.SEALS || phase == SentinelStages.Phase.DEFEATED) { state.reset(now, definition.secondInterval()); return; }
        if (state.body != boss) {
            // A replacement body never inherits a previous body's telegraph, damage attempts or movement.
            if (state.body != null) { state.reset(now, interval(definition, phase)); }
            state.body = boss;
        }
        long previous = state.lastTick; state.lastTick = now;
        if (!valid(run, room, boss, definition, phase) || SaoStatusHooks.holdsNpcActions(boss)) { finish(run, room, boss, definition, phase, state, now, false); return; }
        if (previous == now) { return; }
        if (state.attack != null && previous != Long.MIN_VALUE && now != previous + 1) { finish(run, room, boss, definition, phase, state, now, true); return; }
        stopHorizontal(boss);
        var viewers = targets(run, room, boss);
        if (viewers.isEmpty()) { finish(run, room, boss, definition, phase, state, now, false); return; }
        if (state.attack != null) {
            Attack attack = state.attack;
            Vec3 expected = state.charge == null ? attack.from() : state.expected;
            if (expected == null || boss.position().distanceToSqr(expected) > .0625) { finish(run, room, boss, definition, phase, state, now, true); return; }
            face(boss, attack.toward());
            if (state.charge != null) { moveCharge(run, room, boss, definition, phase, state, now); return; }
            if (now > attack.impact()) { finish(run, room, boss, definition, phase, state, now, true); return; }
            if (now < attack.impact()) { if (now % 5 == 0) { warning(run, room, boss, attack, definition, false); } return; }
            for (var viewer : viewers) { viewer.playNotifySound(SoundEvents.IRON_GOLEM_DAMAGE, SoundSource.HOSTILE, .9F, attack.kind() == 1 ? .6F : 1); }
            if (attack.kind() == 2) {
                state.charge = new SentinelCharge(now, definition.cadence().chargeTicks(), attack.distance()); state.expected = boss.position();
                moveCharge(run, room, boss, definition, phase, state, now);
            } else {
                for (ServerPlayer target : targets(run, room, boss)) {
                    if (!valid(run, room, boss, definition, phase) || boss.position().distanceToSqr(attack.from()) > .0625) { break; }
                    Vec3 difference = target.position().subtract(attack.center());
                    if (Math.abs(difference.y) <= 2.5 && definition.cadence().contains(attack.kind(), difference.x, difference.z, attack.toward().x, attack.toward().z, definition)
                            && segment(run, room, attack.from(), attack.center()) && segment(run, room, attack.center(), target.position())
                            && line(boss, attack.from().add(0, boss.getEyeHeight(), 0), attack.center().add(0, .5, 0))
                            && line(boss, attack.center().add(0, .5, 0), target.getEyePosition())) {
                        target.hurt(boss.level().damageSources().mobAttack(boss), (float) boss.getAttributeValue(Attributes.ATTACK_DAMAGE));
                    }
                }
                finish(run, room, boss, definition, phase, state, now, true);
            }
            return;
        }
        if (now < state.readyAt) { return; }
        var visible = viewers.stream().filter(boss::hasLineOfSight).sorted(Comparator.comparing(ServerPlayer::getUUID)).toList();
        if (visible.isEmpty()) { return; }
        var target = visible.get((int) (state.attackNumber % visible.size()));
        Vec3 toward = target.position().subtract(boss.position()).multiply(1, 0, 1).normalize();
        if (toward.lengthSqr() < .5) { toward = new Vec3(0, 0, 1); }
        int kind = definition.cadence().kind(phase, state.attackNumber);
        double distance = kind == 2 ? chargeDistance(run, room, boss, boss.position(), toward, definition.chargeDistance()) : 0;
        if (kind == 2 && distance < .25) { state.attackNumber++; finish(run, room, boss, definition, phase, state, now, false); return; }
        Vec3 center = kind == 1 && definition.cadence().targetedSlam() ? target.position() : boss.position();
        if (!segment(run, room, boss.position(), center) || !line(boss, boss.getEyePosition(), center.add(0, .5, 0))) {
            state.attackNumber++; finish(run, room, boss, definition, phase, state, now, false); return;
        }
        Attack attack = new Attack(state.attackNumber, kind, boss.position(), center, toward, now + definition.windupTicks(), distance, target.getUUID());
        state.attack = attack; state.recovering = false; state.struck.clear(); face(boss, toward);
        if (!warning(run, room, boss, attack, definition, true)) { finish(run, room, boss, definition, phase, state, now, false); return; }
        state.attackNumber++;
    }
    private void moveCharge(InstanceService.RuntimeRun run, int room, DungeonEnemy boss, BossDefinition definition, SentinelStages.Phase phase, State state, long now) {
        var step = state.charge.advance(now);
        if (step.outcome() == SentinelCharge.Outcome.CANCELLED) { finish(run, room, boss, definition, phase, state, now, true); return; }
        if (step.outcome() == SentinelCharge.Outcome.NONE) { return; }
        Attack attack = state.attack;
        Vec3 from = attack.from().add(attack.toward().scale(step.from())), destination = attack.from().add(attack.toward().scale(step.to()));
        if (!safeMovement(run, room, boss, boss.position(), destination)) { finish(run, room, boss, definition, phase, state, now, true); return; }
        boss.moveTo(destination.x, destination.y, destination.z, boss.getYRot(), 0); state.expected = destination;
        for (ServerPlayer target : targets(run, room, boss)) {
            if (!valid(run, room, boss, definition, phase) || boss.position().distanceToSqr(destination) > .0625) { break; }
            Vec3 difference = target.position().subtract(from);
            if (!state.struck.contains(target.getUUID()) && Math.abs(difference.y) <= 2.5
                    && cn.saodg.domain.encounter.SentinelCadence.chargeContains(difference.x, difference.z, attack.toward().x, attack.toward().z, step.to() - step.from(), definition.chargeWidth())
                    && segment(run, room, from, target.position()) && line(boss, from.add(0, boss.getEyeHeight(), 0), target.getEyePosition())) {
                state.struck.add(target.getUUID()); // One attempt per dash, including native cancellation/invulnerability.
                target.hurt(boss.level().damageSources().mobAttack(boss), (float) boss.getAttributeValue(Attributes.ATTACK_DAMAGE));
            }
        }
        if (step.outcome() == SentinelCharge.Outcome.FINISHED) { finish(run, room, boss, definition, phase, state, now, true); }
    }
    private void finish(InstanceService.RuntimeRun run, int room, DungeonEnemy boss, BossDefinition definition, SentinelStages.Phase phase, State state, long now, boolean notify) {
        int recovery = state.attack == null ? interval(definition, phase) : definition.cadence().recovery(phase, state.attack.ordinal(), definition);
        state.attack = null; state.charge = null; state.expected = null; state.struck.clear(); state.recovering = true; state.readyAt = now + recovery;
        if (notify) { for (var player : targets(run, room, boss)) { player.displayClientMessage(Component.translatable("saodg.boss.recovery", recovery / 20.0), true); } }
    }
    private boolean valid(InstanceService.RuntimeRun run, int room, DungeonEnemy boss, BossDefinition definition, SentinelStages.Phase phase) {
        var registration = run.record.managed.get(boss.getUUID());
        boolean active = phase == SentinelStages.Phase.FIRST || phase == SentinelStages.Phase.SECOND || phase == SentinelStages.Phase.FINAL;
        return active && instances.healthy() && run.record.phase == RunPhase.BOSS_ACTIVE && boss.isAlive() && !boss.isRemoved()
                && boss.level() instanceof ServerLevel world && world.getEntity(boss.getUUID()) == boss && registration != null && registration.boss() && registration.room() == room
                && instances.isRegisteredEnemy(run, boss) && encounters.legalPosition(run, boss) && instances.effectAllowed(boss)
                && (phase != SentinelStages.Phase.FIRST || boss.getHealth() > boss.getMaxHealth() * definition.firstThreshold() + .01F)
                && (phase != SentinelStages.Phase.SECOND || boss.getHealth() > boss.getMaxHealth() * definition.finalThreshold() + .01F);
    }
    private List<ServerPlayer> targets(InstanceService.RuntimeRun run, int room, DungeonEnemy boss) {
        var result = new ArrayList<ServerPlayer>();
        for (UUID id : run.record.members) {
            var player = server.getPlayerList().getPlayer(id);
            if (player == null || player.hasDisconnected() || !instances.canAct(id) || player.level() != boss.level() || !run.record.id.equals(instances.ownerOf(player))) { continue; }
            var placed = encounters.roomAt(run, player.blockPosition());
            if (placed != null && placed.index() == room && encounters.legalPosition(run, player) && encounters.canDamage(boss, player)) { result.add(player); }
        }
        return result;
    }
    private boolean warning(InstanceService.RuntimeRun run, int room, DungeonEnemy boss, Attack attack, BossDefinition definition, boolean started) {
        boolean delivered = false; var points = outline(attack, definition);
        for (var viewer : targets(run, room, boss)) {
            for (var point : points) { delivered |= ((ServerLevel) boss.level()).sendParticles(viewer, ParticleTypes.END_ROD, true, point.x, point.y + .15, point.z, 1, 0, 0, 0, 0); }
            if (started) {
                var locked = server.getPlayerList().getPlayer(attack.target());
                viewer.displayClientMessage(Component.translatable(attack.kind() == 2 ? "saodg.boss.charge_target" : "saodg.boss.telegraph." + attack.kind(), locked == null ? Component.translatable("saodg.boss.target_unknown") : locked.getDisplayName()), true);
                viewer.playNotifySound(SoundEvents.IRON_GOLEM_ATTACK, SoundSource.HOSTILE, .8F, attack.kind() == 2 ? .65F : 1.1F);
            }
        }
        return delivered;
    }
    private static List<Vec3> outline(Attack attack, BossDefinition definition) {
        var points = new ArrayList<Vec3>(); Vec3 side = new Vec3(-attack.toward().z, 0, attack.toward().x);
        if (attack.kind() == 2) {
            for (int i = 0; i <= 8; i++) {
                Vec3 center = attack.from().add(attack.toward().scale(attack.distance() * i / 8));
                points.add(center.add(side.scale(definition.chargeWidth()))); points.add(center.add(side.scale(-definition.chargeWidth())));
            }
            points.add(attack.from()); points.add(attack.from().add(attack.toward().scale(attack.distance())));
        } else if (attack.kind() == 1) {
            for (int i = 0; i < 24; i++) { double angle = i * Math.PI / 12; points.add(attack.center().add(Math.cos(angle) * definition.slamRadius(), 0, Math.sin(angle) * definition.slamRadius())); }
        } else {
            double halfAngle = Math.acos(.35);
            for (int i = 0; i <= 12; i++) {
                double angle = -halfAngle + halfAngle * i / 6; Vec3 facing = attack.toward().scale(Math.cos(angle)).add(side.scale(Math.sin(angle)));
                points.add(attack.from().add(facing.scale(definition.cleaveRadius())));
                if (i == 0 || i == 12) { for (int k = 1; k <= 4; k++) { points.add(attack.from().add(facing.scale(definition.cleaveRadius() * k / 5))); } }
            }
        }
        return points;
    }
    private double chargeDistance(InstanceService.RuntimeRun run, int room, DungeonEnemy boss, Vec3 from, Vec3 toward, double maximum) {
        double distance = 0;
        for (double step = .25; step <= maximum + 1.0E-6; step += .25) {
            if (!safePoint(run, room, boss, from.add(toward.scale(Math.min(step, maximum))))) { break; }
            distance = Math.min(step, maximum);
        }
        return distance;
    }
    private boolean safeMovement(InstanceService.RuntimeRun run, int room, DungeonEnemy boss, Vec3 from, Vec3 to) {
        if (from.distanceToSqr(to) > 1 + 1.0E-6) { return false; }
        int samples = Math.max(1, (int) Math.ceil(from.distanceTo(to) * 4)); if (samples > 8) { return false; }
        for (int i = 0; i <= samples; i++) { if (!safePoint(run, room, boss, from.lerp(to, i / (double) samples))) { return false; } }
        return true;
    }
    private boolean safePoint(InstanceService.RuntimeRun run, int room, DungeonEnemy boss, Vec3 point) {
        var world = (ServerLevel) boss.level(); var body = boss.getBoundingBox().move(point.subtract(boss.position()));
        for (double x : new double[] {body.minX, body.maxX}) { for (double z : new double[] {body.minZ, body.maxZ}) {
            var cell = encounters.roomAt(run, BlockPos.containing(x, point.y, z));
            if (cell == null || cell.index() != room || !world.hasChunkAt(BlockPos.containing(x, point.y, z))
                    || !instances.inside(run, BlockPos.containing(x, body.minY, z)) || !instances.inside(run, BlockPos.containing(x, body.maxY - 1.0E-6, z))) { return false; }
        } }
        return instances.inside(run, BlockPos.containing(point)) && world.hasChunkAt(BlockPos.containing(point)) && ReturnLocation.safe(world, point.x, point.y, point.z) && world.noCollision(boss, body);
    }
    private boolean segment(InstanceService.RuntimeRun run, int room, Vec3 from, Vec3 to) {
        int samples = Math.max(1, (int) Math.ceil(from.distanceTo(to) * 2)); if (samples > 192) { return false; }
        for (int i = 0; i <= samples; i++) {
            var cell = encounters.roomAt(run, BlockPos.containing(from.lerp(to, i / (double) samples)));
            if (cell == null || cell.index() != room) { return false; }
        }
        return true;
    }
    private static boolean line(DungeonEnemy boss, Vec3 from, Vec3 to) { return boss.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, boss)).getType() == HitResult.Type.MISS; }
    private static void face(DungeonEnemy boss, Vec3 toward) { float yaw = (float) (Math.toDegrees(Math.atan2(toward.z, toward.x)) - 90); boss.setYRot(yaw); boss.setYBodyRot(yaw); boss.setYHeadRot(yaw); }
    private static void stopHorizontal(DungeonEnemy boss) { boss.getNavigation().stop(); var velocity = boss.getDeltaMovement(); boss.setDeltaMovement(0, velocity.y, 0); }
    private static int interval(BossDefinition definition, SentinelStages.Phase phase) { return phase == SentinelStages.Phase.FIRST ? definition.firstInterval() : phase == SentinelStages.Phase.FINAL ? definition.finalInterval() : definition.secondInterval(); }
}
