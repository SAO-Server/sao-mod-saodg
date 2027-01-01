package cn.saodg.application;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.domain.encounter.BossDefinition;
import cn.saodg.domain.encounter.SentinelCharge;
import cn.saodg.domain.encounter.SentinelStages;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.integration.sao.SaoStatusHooks;
import cn.saodg.platform.forge.CombatEffects;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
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
        /** Shown to players and still awaiting an outcome; {@link #finish} fades whatever is left here. */
        private CombatEffect shown;
        private final Set<UUID> struck = new HashSet<>();
        private boolean recovering;
        /** Hints already given in this fight, one per player and attack, so chat explains the boss once and then stays quiet. */
        private final Set<String> explained = new HashSet<>();
        public State(long tick, BossDefinition definition) { readyAt = tick + definition.firstInterval(); }
        public void reset(long tick, int opening) {
            attack = null; charge = null; shown = null; struck.clear(); expected = null; attackNumber = 0; recovering = false; readyAt = tick + opening; lastTick = tick;
        }
        public int presentation(long tick, SentinelStages.Phase phase) {
            if (phase == SentinelStages.Phase.SEALS || phase == SentinelStages.Phase.DEFEATED) { return -1; }
            return charge != null ? 3 : attack != null ? attack.kind() : recovering && tick < readyAt ? 4 : -1;
        }
        public String diagnostic(long tick) { return charge != null ? "CHARGING" : attack != null ? "WINDUP" : tick < readyAt ? "RECOVERY" : "READY"; }
        public long readyAt() { return readyAt; }
    }
    private record Attack(long ordinal, int kind, Vec3 from, Vec3 center, Vec3 toward, long impact, double distance, long startedAt) {}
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
            if (state.body != null) { conclude(run, boss, state, CombatEffect.Kind.FADE, 0); state.reset(now, interval(definition, phase)); }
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
            if (now < attack.impact()) {
                var audience = audience(run, boss, attack.center()); CombatEffects.send(audience, state.shown.at((int) (now - attack.startedAt())));
                if (attack.kind() == 0 && attack.impact() - now == CombatEffects.SWING_LEAD) { CombatEffects.sound(audience, boss.getEyePosition(), "swing_heavy", 1.8F, .9F, null, 0, 0); }
                return;
            }
            conclude(run, boss, state, CombatEffect.Kind.IMPACT, attack.kind() == 2 ? definition.cadence().chargeTicks() : 0);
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
                        strike(run, boss, target);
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
        Attack attack = new Attack(state.attackNumber, kind, boss.position(), center, toward, now + definition.windupTicks(), distance, now);
        state.attack = attack; state.recovering = false; state.struck.clear(); face(boss, toward);
        state.shown = new CombatEffect(CombatEffect.Kind.WINDUP, CombatEffect.Style.BOSS, CombatEffects.nextId(), boss.getId(), center,
                (float) toward.x, (float) toward.z, AttackZone.of(definition, kind, distance), definition.windupTicks(), 0);
        if (!warning(run, room, boss, attack, state)) { finish(run, room, boss, definition, phase, state, now, false); return; }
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
                strike(run, boss, target);
            }
        }
        if (step.outcome() == SentinelCharge.Outcome.FINISHED) { state.shown = null; finish(run, room, boss, definition, phase, state, now, true); }
    }
    private void finish(InstanceService.RuntimeRun run, int room, DungeonEnemy boss, BossDefinition definition, SentinelStages.Phase phase, State state, long now, boolean notify) {
        int recovery = state.attack == null ? interval(definition, phase) : definition.cadence().recovery(phase, state.attack.ordinal(), definition);
        conclude(run, boss, state, CombatEffect.Kind.FADE, 0);
        state.attack = null; state.charge = null; state.expected = null; state.struck.clear(); state.recovering = true; state.readyAt = now + recovery;
        if (notify) { for (var player : targets(run, room, boss)) { explain(state, player, "saodg.boss.recovery", recovery / 20.0); } }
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
    private boolean warning(InstanceService.RuntimeRun run, int room, DungeonEnemy boss, Attack attack, State state) {
        var targets = targets(run, room, boss); if (targets.isEmpty()) { return false; }
        var audience = audience(run, boss, attack.center()); CombatEffects.send(audience, state.shown);
        float pitch = .95F + boss.getRandom().nextFloat() * .1F, slow = CombatEffects.warningPitch((int) (attack.impact() - attack.startedAt())) * pitch; var at = boss.getEyePosition();
        switch (attack.kind()) {
            case 0 -> CombatEffects.sound(audience, at, "warn_lunge", 1.8F, slow, SoundEvents.ENDER_DRAGON_FLAP, 1.8F, .72F * pitch);
            case 1 -> CombatEffects.sound(audience, at, "warn_slam", 1.8F, slow, SoundEvents.IRON_GOLEM_ATTACK, 1.8F, .7F * pitch);
            default -> CombatEffects.sound(audience, at, "boss_roar", 1.8F, pitch, SoundEvents.RAVAGER_ROAR, 1.6F, .9F * pitch);
        }
        for (var viewer : targets) { explain(state, viewer, "saodg.boss.telegraph." + attack.kind()); }
        return true;
    }
    private static void explain(State state, ServerPlayer player, String key, Object... args) { if (state.explained.add(key + "|" + player.getUUID())) { InstanceMessages.chat(player, key, args); } }
    /** Resolves the shown windup once. A dash stays open while it travels so an aborted one is also cleared. */
    private void conclude(InstanceService.RuntimeRun run, DungeonEnemy boss, State state, CombatEffect.Kind outcome, int ticks) {
        var shown = state.shown; if (shown == null) { return; }
        var audience = audience(run, boss, shown.origin()); CombatEffects.send(audience, shown.as(outcome, ticks));
        boolean dash = outcome == CombatEffect.Kind.IMPACT && ticks > 0; if (!dash) { state.shown = null; }
        if (outcome != CombatEffect.Kind.IMPACT) { return; }
        switch (shown.zone().shape()) {
            case CONE -> CombatEffects.sound(audience, shown.origin(), "blast_rock", .9F, 1.2F, SoundEvents.PLAYER_ATTACK_SWEEP, 1.8F, .55F);
            case CIRCLE -> CombatEffects.sound(audience, shown.origin(), "blast_rock", 1.8F, .85F, SoundEvents.GENERIC_EXPLODE, 1.4F, .7F);
            case LANE -> CombatEffects.sound(audience, shown.origin(), "lunge", 1.8F, .75F, SoundEvents.RAVAGER_ATTACK, 1.8F, .7F);
        }
    }
    private void strike(InstanceService.RuntimeRun run, DungeonEnemy boss, ServerPlayer target) {
        switch (GuardedBlow.strike(boss, target, (float) boss.getAttributeValue(Attributes.ATTACK_DAMAGE))) {
            case HURT -> CombatEffects.sound(audience(run, boss, target.position()), target.getEyePosition(), "hit_heavy", 1.4F, .9F, null, 0, 0);
            case BLOCKED -> GuardedBlow.show(audience(run, boss, target.position()), boss, target, CombatEffect.Style.BOSS);
            case NOTHING -> {}
        }
    }
    private List<ServerPlayer> audience(InstanceService.RuntimeRun run, DungeonEnemy boss, Vec3 at) {
        var registration = run.record.managed.get(boss.getUUID());
        return registration != null && boss.level() instanceof ServerLevel level ? encounters.inRoom(run, registration.room(), CombatEffects.audience(run, level, at)) : List.of();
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
        if (from.distanceToSqr(to) > SentinelCharge.RUN * SentinelCharge.RUN + 1.0E-6) { return false; }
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
