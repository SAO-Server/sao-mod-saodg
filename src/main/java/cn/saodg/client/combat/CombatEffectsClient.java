package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Receives combat cues and runs them. Presentation only: it never damages or targets anything, and what {@link LungeDash} and {@link ChargeRun} move goes back to where the server has it. */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
public final class CombatEffectsClient {
    private static final int MAX_CUES = 96, SHAKE_TICKS = 14, SHELL_TICKS = 9;
    private static final double SHAKE_RANGE = 20;
    private static final RandomSource RANDOM = RandomSource.create();
    static final Map<Integer, CombatCue> CUES = new LinkedHashMap<>();
    /** Shield growth per boss entity, previous and current tick, 0 absent to 1 complete. */
    static final Map<Integer, float[]> SHELLS = new HashMap<>();
    /** How each enemy's latest windup ended, for its body to follow. */
    public enum Ending { LANDED, BROKEN, CALLED_OFF }
    private static final Map<Integer, Ending> ENDINGS = new HashMap<>();
    /** When a guard last threw back the weapon of each enemy. */
    private static final Map<Integer, Integer> THROWN_BACK = new HashMap<>();
    private static ClientLevel level;
    static int clock;
    /** Whether an enraged boss is in sight, which burns without any cue. */
    static boolean burning;
    private static int shakeStart;
    private static float shake;
    private static Recoil recoil = Recoil.NONE;
    /** The player's hurt time one tick ago; it only ever goes up when something hit. */
    private static int hurt;

    /** This client's own ticks. The world's time is corrected by the server now and then and would make a short effect jump. */
    public static int clock() { return clock; }
    /** Null until an attack of this enemy has ended. */
    public static Ending ending(int entity) { return ENDINGS.get(entity); }
    /** Whether a guard has stopped this enemy within the last two ticks. */
    public static boolean thrownBack(int entity) { var at = THROWN_BACK.get(entity); return at != null && clock - at <= 2; }
    /** Progress of this enemy's current windup, or -1 when none is shown. */
    public static float windup(int entity) {
        return windup(entity, 0);
    }
    public static float windup(int entity, float partial) {
        for (var cue : CUES.values()) { if (cue.mode == CombatCue.Mode.WINDUP && cue.effect.entity() == entity) { return cue.progress(clock, partial); } }
        return -1;
    }
    /** Signed anticipation of a nearby Sentinel cleave. Only a live warning covering this position counts. */
    public static float cleaveGuard(DungeonEnemy enemy) {
        float strongest = 0;
        for (var cue : CUES.values()) {
            float load = cleaveGuard(cue, enemy.getId(), enemy.position(), enemy.yBodyRot, clock);
            if (Math.abs(load) > Math.abs(strongest)) { strongest = load; }
        }
        return strongest;
    }

    static float cleaveGuard(CombatCue cue, int entity, Vec3 position, float bodyYaw, int tick) {
        var effect = cue.effect;
        if (cue.mode != CombatCue.Mode.WINDUP || !cue.boss() || effect.zone().shape() != AttackZone.Shape.CONE
                || effect.entity() == entity || Math.abs(position.y - effect.origin().y) > 1.5) {
            return 0;
        }
        var at = local(effect, position);
        if (effect.zone().distance(at[0], at[1]) > 0) { return 0; }
        float load = .28F + .72F * cue.progress(tick, 0);
        var from = effect.origin().subtract(position);
        double yaw = Math.toRadians(bodyYaw);
        return from.x * Math.cos(yaw) + from.z * Math.sin(yaw) < 0 ? load : -load;
    }
    /** Whether this enemy's windup is due within the given ticks, by the clock its warning is drawn with. */
    public static boolean landing(int entity, float ticks) {
        for (var cue : CUES.values()) { if (cue.mode == CombatCue.Mode.WINDUP && cue.effect.entity() == entity) { return cue.length() - cue.age(clock, 0) <= ticks; } }
        return false;
    }
    /** Whether this boss is still seen running, which goes on for a moment after the server has it standing. */
    public static boolean charging(int entity) { return ChargeRun.running(entity); }
    /** Ticks until this boss lets go for its charge, negative while it runs, NaN when it has none. */
    public static float running(int entity, float partial) {
        for (var cue : CUES.values()) { if (cue.effect.entity() == entity && (cue.mode == CombatCue.Mode.WINDUP || cue.mode == CombatCue.Mode.DASH)) { float due = cue.running(clock, partial); if (!Float.isNaN(due)) { return due; } } }
        return Float.NaN;
    }
    public static void receive(CombatEffect effect) {
        var client = Minecraft.getInstance(); if (client.level == null || client.player == null) { return; }
        observe(client.level);
        switch (effect.kind()) {
            case WINDUP -> ENDINGS.remove(effect.entity()); case IMPACT -> ENDINGS.put(effect.entity(), Ending.LANDED);
            case BREAK -> ENDINGS.put(effect.entity(), Ending.BROKEN); case FADE -> ENDINGS.put(effect.entity(), Ending.CALLED_OFF);
            case BLOCK -> THROWN_BACK.put(effect.entity(), clock); default -> {}
        }
        var cue = CUES.get(effect.id()); boolean fresh = cue == null || cue.effect.kind() != effect.kind();
        if (cue != null) { cue.lasting = FxSettings.quality() == FxSettings.MAXIMUM ? 1.5F : 1; cue.apply(effect, clock); }
        else if (effect.kind() != CombatEffect.Kind.FADE) {
            // Decoration makes room first; a warning is only dropped when nothing else is left.
            if (CUES.size() >= MAX_CUES) { CUES.remove(CUES.values().stream().filter(old -> old.mode != CombatCue.Mode.WINDUP).findFirst().map(old -> old.effect.id()).orElse(CUES.keySet().iterator().next())); }
            cue = new CombatCue(effect, GroundPatches.sample(client.level, client.player, effect), clock); CUES.put(effect.id(), cue);
        }
        if (cue == null || !fresh) { return; }
        // A phase change cancels whatever the boss was winding up, without a separate message for it.
        if (effect.kind() == CombatEffect.Kind.PHASE || effect.kind() == CombatEffect.Kind.DEFEAT) {
            for (var other : CUES.values()) { if (other != cue && other.effect.entity() == effect.entity() && other.mode != CombatCue.Mode.ARRIVAL) { other.stop(clock); } }
        }
        burst(client.level, cue); shakeFor(client, effect);
        if (effect.kind() == CombatEffect.Kind.BLOCK && own(client, effect)) {
            cue.mine = true; cue.guard = held(client); var jolt = Recoil.guarded(effect, arm(client.player), FxSettings.shake(), clock); feel(jolt);
        }
    }
    /** Whether the player's own guard stopped this blow: the message names a place, and nobody else stands closer to it. */
    private static boolean own(Minecraft client, CombatEffect effect) {
        var feet = effect.origin().subtract(0, CombatEffect.GUARD_HEIGHT, 0); double mine = client.player.position().distanceTo(feet);
        return mine < 1.6 && client.level.players().stream().allMatch(other -> other == client.player || other.position().distanceTo(feet) >= mine);
    }
    /** Which side of the view the raised shield is on, -1 left. */
    private static int arm(net.minecraft.world.entity.player.Player player) {
        boolean right = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT, main = player.isUsingItem() && player.getUsedItemHand() == net.minecraft.world.InteractionHand.MAIN_HAND; return right == main ? 1 : -1;
    }
    /** From inside, the shield is where the hand is drawn and not in front of the chest. Null when the player sees themself from outside. */
    private static Vec3 held(Minecraft client) { return view(1.15, -.10, -arm(client.player) * .26); }
    /** A place in the player's own view, in blocks ahead, up and to the left. Null when the player sees themself from outside. */
    static Vec3 view(double ahead, double high, double side) {
        var seen = seen(ahead, high, side); return seen == null ? null : seen.add(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
    }
    /** The same measured from the eye. What hits this player goes there: the blow throws them back, and it has to stay in front of them. */
    static Vec3 seen(double ahead, double high, double side) {
        var client = Minecraft.getInstance(); if (!client.options.getCameraType().isFirstPerson() || client.getCameraEntity() != client.player) { return null; }
        var eyes = client.gameRenderer.getMainCamera(); var look = eyes.getLookVector(); var up = eyes.getUpVector(); var left = eyes.getLeftVector();
        return new Vec3(look.x * ahead + left.x * side + up.x * high, look.y * ahead + left.y * side + up.y * high, look.z * ahead + left.z * side + up.z * high);
    }
    private static void observe(ClientLevel current) {
        if (level != current) { level = current; CUES.clear(); SHELLS.clear(); ENDINGS.clear(); THROWN_BACK.clear(); SwingSounds.clear(); BlastChip.clear(); LungeDash.clear(); ChargeRun.clear(); HurtEdge.clear(); shake = 0; recoil = Recoil.NONE; hurt = 0; }
    }

    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) { return; }
        var client = Minecraft.getInstance(); observe(client.level);
        if (client.level == null || client.isPaused()) { return; }
        clock++; HurtEdge.tick(clock); struck(client, false); wounded(client.level); BlastChip.tidy();
        ImpactStance.tick(client.player);
        for (var iterator = CUES.values().iterator(); iterator.hasNext();) {
            var cue = iterator.next(); cue.expire(clock);
            if (cue.finished(clock)) { iterator.remove(); continue; }
            if (cue.cleave != null && cue.age(clock, 0) <= 2) {
                cleave(level, cue, (int) cue.age(clock, 0));
            }
            if (cue.mode == CombatCue.Mode.WINDUP || cue.mode == CombatCue.Mode.DASH || cue.mode == CombatCue.Mode.IMPACT && cue.age(clock, 0) < 4) { HealthBands.makeWay(cue.effect.entity(), 4); }
            if (cue.mode == CombatCue.Mode.WINDUP) {
                Entity source = client.level.getEntity(cue.effect.entity());
                if (source != null && source.isAlive()) { cue.seenEntity = true; }
                else if (cue.seenEntity) { cue.stop(clock); }
                scrape(client.level, cue); cue.dust.removeIf(puff -> puff.over(clock));
            } else if (cue.mode == CombatCue.Mode.DASH) { scrape(client.level, cue); dashDust(client.level, cue); }
        }
        LungeDash.tick(client.level, clock); ChargeRun.tick(client.level, clock);
        SwingSounds.tick(client.level, clock);
        List<Integer> shielded = new ArrayList<>(); burning = false;
        for (Entity entity : client.level.entitiesForRendering()) {
            if (!(entity instanceof DungeonEnemy boss) || !boss.isAlive()) { continue; }
            if (boss.sentinelPhase() == 1) { shielded.add(boss.getId()); SHELLS.computeIfAbsent(boss.getId(), id -> new float[2]); }
            else if (boss.sentinelPhase() == 3) { burning = true; }
        }
        SHELLS.entrySet().removeIf(entry -> {
            float[] size = entry.getValue(); size[0] = size[1];
            size[1] = Math.max(0, Math.min(1, size[1] + (shielded.contains(entry.getKey()) ? 1F : -1.6F) / SHELL_TICKS));
            return size[0] <= 0 && size[1] <= 0;
        });
    }

    @SubscribeEvent public static void camera(ViewportEvent.ComputeCameraAngles event) {
        float turned = ChargeRun.turned(clock + (float) event.getPartialTick()); if (turned != 0) { event.setYaw(event.getYaw() + turned); }
        float thrown = recoil.motion(clock - recoil.start() + (float) event.getPartialTick());
        if (thrown != 0) { event.setPitch(event.getPitch() + recoil.pitch() * thrown); event.setYaw(event.getYaw() + recoil.yaw() * thrown); event.setRoll(event.getRoll() + recoil.roll() * thrown); }
        float age = clock - shakeStart + (float) event.getPartialTick(); if (shake <= 0 || age >= SHAKE_TICKS) { return; }
        float left = 1 - age / SHAKE_TICKS, strength = shake * left * left;
        event.setYaw(event.getYaw() + net.minecraft.util.Mth.sin(age * 2.1F) * .45F * strength);
        event.setPitch(event.getPitch() + net.minecraft.util.Mth.sin(age * 2.7F + 1) * .75F * strength);
        event.setRoll(event.getRoll() + net.minecraft.util.Mth.sin(age * 1.9F + 2) * .85F * strength);
    }
    /** The server's word often comes between two ticks. What it says is shown in the very next picture, together with the burst of the blow, and not a tick later. */
    @SubscribeEvent public static void frame(TickEvent.RenderTickEvent event) { var client = Minecraft.getInstance(); if (event.phase == TickEvent.Phase.START && client.level != null && client.level == level && !client.isPaused()) { struck(client, true); } }
    /**
     * Damage has no message of its own here: a hit is a blow that lands on the player's place while their hurt time jumps up.
     * @param early between two ticks. A charge waits for the tick, its body only arrives with that.
     */
    private static void struck(Minecraft client, boolean early) {
        var player = client.player; int now = player == null ? 0 : player.hurtTime; if (player == null || now <= hurt) { hurt = now; return; }
        CombatCue blow = null;
        for (var cue : CUES.values()) {
            boolean landing = cue.mode == CombatCue.Mode.IMPACT && cue.age(clock, 0) <= 4 || cue.mode == CombatCue.Mode.DASH; double[] at = local(cue.effect, player.position());
            if (landing && cue.effect.zone().distance(at[0], at[1]) < .7 && (blow == null || Recoil.weight(cue.effect) > Recoil.weight(blow.effect))) { blow = cue; }
        }
        if (early && (blow == null || blow.mode == CombatCue.Mode.DASH)) { return; }
        hurt = now; if (blow == null) { return; } double[] at = local(blow.effect, player.position()); came(client, blow, player);
        // A charge stands still at whoever it hits for two ticks, and so does the picture; then it throws them aside.
        if (blow.mode == CombatCue.Mode.DASH) { ChargeRun.struck(blow, player, clock); feel(Recoil.rammed(blow.effect, ChargeRun.side(at[0], blow.seed), player.getYRot(), FxSettings.shake(), clock + ChargeRun.HOLD)); return; }
        if (blow.effect.zone().shape() == AttackZone.Shape.LANE && facing(blow.effect)) { blow.felt = seen(.62, -.24, .17 * striking(blow.effect)); }
        // From inside nothing marks the attacker. Only whoever watches themself from outside sees where on their body it landed.
        if (!client.options.getCameraType().isFirstPerson()) {
            wound(blow, player, at);
            if (blow.effect.zone().shape() == AttackZone.Shape.CONE) { ImpactStance.struck(player, blow.effect); }
        }
        if (blow.effect.zone().shape() == AttackZone.Shape.CONE && facing(blow.effect)) {
            CounterStroke.struck(player, blow.effect);
        }
        feel(Recoil.of(blow.effect, at[0], at[1], player.getYRot(), FxSettings.shake(), clock));
    }
    /** Whether this player looks at whoever runs at them. Struck from behind or the side they see no fist, and no claws either: the edge of the picture says where it came from. */
    private static boolean facing(CombatEffect effect) { var way = effect.point(0, 1).subtract(effect.origin()); var look = Minecraft.getInstance().gameRenderer.getMainCamera().getLookVector(); return way.x * look.x + way.z * look.z < -.4 * Math.hypot(look.x, look.z); }
    /** On which side of the view the right hand of whoever struck this player is, the one every lunge ends with: 1 on the left, as long as they face each other. */
    static int striking(CombatEffect effect) { var hand = effect.point(1, 0).subtract(effect.origin()); var left = Minecraft.getInstance().gameRenderer.getMainCamera().getLeftVector(); return hand.x * left.x + hand.z * left.z < -.15 ? -1 : 1; }
    /** Shows on the edge of the picture where a blow came from: a slam from its middle, everything else from whoever dealt it. */
    private static void came(Minecraft client, CombatCue blow, net.minecraft.world.entity.player.Player player) {
        var from = blow.effect.origin().subtract(player.position()); var source = client.level.getEntity(blow.effect.entity()); if (from.horizontalDistanceSqr() < .36 && source != null) { from = source.position().subtract(player.position()); }
        if (blow.mode == CombatCue.Mode.DASH) { from = blow.effect.point(0, -1).subtract(blow.effect.origin()); } HurtEdge.add(from.x, from.z, clock);
    }
    /** The same for everybody else in sight, as far as it shows on them. */
    private static void wounded(ClientLevel level) {
        for (var cue : CUES.values()) {
            if (cue.mode != CombatCue.Mode.IMPACT || cue.age(clock, 0) > 4) { continue; }
            for (var player : level.players()) {
                if (player == Minecraft.getInstance().player || player.hurtTime <= 0 || player.hurtTime < player.hurtDuration - 1 || cue.wounds.stream().anyMatch(wound -> wound.id() == player.getId())) { continue; }
                double[] at = local(cue.effect, player.position()); if (cue.effect.zone().distance(at[0], at[1]) < .7) { wound(cue, player, at); }
            }
        }
    }
    private static void wound(CombatCue cue, net.minecraft.world.entity.player.Player player, double[] at) {
        var way = Recoil.way(cue.effect, at[0], at[1]); var chest = player.position().add(0, player.getBbHeight() * .62, 0).subtract(way.scale(player.getBbWidth() * .5));
        // Out of the floor it goes up, everything else is swung down.
        var gone = way.add(0, cue.effect.zone().shape() == AttackZone.Shape.CIRCLE ? .9 : -.45, 0).normalize(); cue.wounds.add(new HitStar.Wound(player.getId(), chest, gone, clock));
    }
    /** The stronger of two throws of the view wins. */
    private static void feel(Recoil next) { if (next.size() >= recoil.size() * Math.abs(recoil.motion(clock - recoil.start()))) { recoil = next; } }
    /** A charge went past this player, {@code side} blocks beside its lane. */
    static void brushed(CombatEffect effect, double side) { feel(Recoil.brushed(effect, side, Minecraft.getInstance().player.getYRot(), FxSettings.shake(), clock)); }
    /** A place in an attack's own frame: to the right of its facing, and ahead. */
    static double[] local(CombatEffect effect, Vec3 at) {
        double x = at.x - effect.origin().x, z = at.z - effect.origin().z; return new double[] {z * effect.facingX() - x * effect.facingZ(), x * effect.facingX() + z * effect.facingZ()};
    }
    /** What bystanders feel through the floor: a boss clearly, anyone else faintly. Scales with distance and {@link FxSettings#shake}. */
    private static void shakeFor(Minecraft client, CombatEffect effect) {
        boolean boss = effect.style() != CombatEffect.Style.HEAVY && effect.style() != CombatEffect.Style.INTERRUPTIBLE && effect.style() != CombatEffect.Style.STARRED;
        float base = switch (effect.kind()) {
            case IMPACT -> boss ? effect.zone().shape() == AttackZone.Shape.CIRCLE ? 1 : .5F : .24F;
            // Steel on steel is felt next to it, not across the room.
            case BLOCK -> client.player.position().distanceTo(effect.origin()) < 3 ? boss ? .42F : .22F : 0;
            case PHASE -> .8F; case DEFEAT -> boss ? 1 : .3F; default -> 0;
        };
        double distance = client.player.position().distanceTo(effect.origin());
        float strength = (float) (base * Math.max(0, 1 - distance / SHAKE_RANGE) * FxSettings.shake());
        if (strength > 0 && (strength >= shake || clock - shakeStart > SHAKE_TICKS / 2)) { shake = strength; shakeStart = clock; }
    }

    /** Matter that has to be simulated: stone and dust. Light is drawn from the cue's age, see {@link BlastLight}. */
    private static void burst(ClientLevel level, CombatCue cue) {
        // Cleave debris starts on the first tick that the blade reaches each lip.
        if (cue.cleave != null) { return; }
        if (cue.swept()) { skim(level, cue); }
        else if (cue.effect.kind() == CombatEffect.Kind.IMPACT && cue.mode != CombatCue.Mode.DASH) { if (!cue.interruptible()) { rubble(level, cue); wall(level, cue); } }
        else if (cue.effect.kind() == CombatEffect.Kind.SPAWN || cue.effect.kind() == CombatEffect.Kind.PHASE) { ringOfDust(level, cue); }
    }
    /** Clouds the light version keeps in the air at once. */
    private static final int LIGHT_CLOUDS = 60;
    private static int count(int full) { return FxSettings.pieces(full); }
    /** A low ribbon of grit follows the tangent of the slash. Most of it spills off the exit side. */
    private static void skim(ClientLevel level, CombatCue cue) {
        var zone = cue.effect.zone();
        for (int i = 0, grains = count(18); i < grains; i++) {
            double share = (i + RANDOM.nextDouble()) / grains;
            double angle = zone.width() * (.50 - 1.35 * share);
            double r = zone.extent() * (.47 + .39 * RANDOM.nextDouble());
            double x = Math.sin(angle), z = Math.cos(angle);
            var tangent = new Vec3(-z, 0, x);
            double speed = .15 + .14 * RANDOM.nextDouble();
            debris(level, cue, r * x, r * z, tangent.scale(speed), .09 + .13 * RANDOM.nextDouble(), .04F + .045F * RANDOM.nextFloat());
            if ((i & 1) == 0) {
                dust(level, cue, r * x, r * z, tangent.scale(speed * .86), .014 + .038 * RANDOM.nextDouble(),
                        .34F + .26F * RANDOM.nextFloat(), .48F, 13 + RANDOM.nextInt(8), .48F);
            }
        }
    }
    /** The hard lip lifts on one side of the cut. Dust rolls away from it, below the knee. */
    private static void cleave(ClientLevel level, CombatCue cue, int tick) {
        var edge = cue.cleave.edge();
        for (int i = 1; i < edge.size() - 1; i++) {
            var p = edge.get(i);
            if (Math.ceil(p.tick()) != tick) { continue; }
            var at = p.contact(cue);
            if (at == null || tooFar(at)) { continue; }
            var ahead = edge.get(i + 1);
            var tangent = new Vec3(ahead.side() - p.side(), 0, ahead.along() - p.along()).normalize();
            var away = new Vec3(tangent.z, 0, -tangent.x).scale(i % 3 == 0 ? -1 : 1);
            if (i == 4 || i == 8 || i == 6 && FxSettings.quality() > FxSettings.LIGHT) {
                var out = cue.effect.point(away.x, away.z).subtract(cue.effect.origin());
                float size = i == 4 ? .52F : i == 8 ? .84F : .65F;
                var landing = at.add(out.scale(size * .83)).subtract(cue.effect.origin());
                double height = cue.ground.surface(landing.x, landing.z);
                var block = BlockPos.containing(at.x, at.y - .05, at.z);
                var state = level.getBlockState(block);
                if (!BlastChip.full() && state.getRenderShape() != RenderShape.INVISIBLE
                        && Math.abs(height - landing.y) < .05) {
                    Minecraft.getInstance().particleEngine.add(new RaisedSlab(level, cue, at, out, state, block, size));
                }
            }
            var push = away.scale(.20).add(tangent.scale(.14));
            if (i > 2 && (i % 2 == 0 || FxSettings.quality() == FxSettings.MAXIMUM)) {
                dust(level, cue, at, push, .03, .51F + .31F * RANDOM.nextFloat(), .72F, 16 + RANDOM.nextInt(10), .48F);
            }
            for (int n = 0, pieces = count(4); n < pieces; n++) {
                var velocity = push.scale(.37 + RANDOM.nextDouble() * .61);
                float size = n == 0 ? .17F + .12F * RANDOM.nextFloat() : .05F + .04F * RANDOM.nextFloat();
                debris(level, cue, at, velocity, .19 + RANDOM.nextDouble() * .25, size);
            }
        }
    }

    /** Pieces of the struck floor: fine chips everywhere, jagged rocks thrown to head height, and slabs that stand up around a crater. */
    private static void rubble(ClientLevel level, CombatCue cue) {
        var zone = cue.effect.zone(); boolean boss = cue.boss(), circle = zone.shape() == AttackZone.Shape.CIRCLE;
        for (int i = 0; i < count(boss ? 60 : 22); i++) {
            var at = inside(zone); var outward = new Vec3(at[0], 0, at[1]).normalize();
            debris(level, cue, at[0], at[1], outward.scale(.05 + RANDOM.nextDouble() * .12), .18 + RANDOM.nextDouble() * (boss ? .34 : .2), .045F + RANDOM.nextFloat() * .06F);
        }
        for (int i = 0; i < count(circle ? boss ? 34 : 9 : boss ? 14 : 3); i++) {
            var at = inside(zone); double reach = .35 + .5 * RANDOM.nextDouble(); var outward = new Vec3(at[0], 0, at[1]).normalize();
            // Under the weight of a rock .4 climbs four fifths of a block, .53 almost one and a half, and both are down again within eleven ticks.
            double up = circle && boss ? .40 + RANDOM.nextDouble() * .13 : .26 + RANDOM.nextDouble() * .14;
            debris(level, cue, at[0] * reach, at[1] * reach, outward.scale(.05 + RANDOM.nextDouble() * .13), up, (boss ? .16F : .10F) + RANDOM.nextFloat() * RANDOM.nextFloat() * (boss ? .42F : .16F));
        }
        for (int i = 0, slabs = circle ? count(boss ? 28 : 12) : 0; i < slabs; i++) {
            double angle = (i + RANDOM.nextDouble() * .7) * Math.PI * 2 / slabs, reach = zone.extent() * (.60 + .32 * RANDOM.nextDouble()), side = Math.sin(angle) * reach, along = Math.cos(angle) * reach; var at = struck(cue, side, along); var block = BlockPos.containing(at.x, at.y - .05, at.z);
            if (level.getBlockState(block).getRenderShape() == RenderShape.INVISIBLE || tooFar(at) || BlastChip.full() || Math.abs(at.y - cue.effect.origin().y) > .6) { continue; }
            var out = cue.effect.point(Math.sin(angle), Math.cos(angle)).subtract(cue.effect.origin()); Minecraft.getInstance().particleEngine.add(new RaisedSlab(level, cue, at, out, level.getBlockState(block), block, (boss ? .36F : .26F) + RANDOM.nextFloat() * RANDOM.nextFloat() * (boss ? .46F : .22F)));
        }
    }
    /** Dust thrown up by a blow. It rolls outwards along the floor ahead of the light, so the blow has size from any angle. */
    private static void wall(ClientLevel level, CombatCue cue) {
        var zone = cue.effect.zone(); boolean boss = cue.boss(), circle = zone.shape() == AttackZone.Shape.CIRCLE; int count = count(boss ? circle ? 64 : 26 : circle ? 26 : 18);
        for (int i = 0; i < count; i++) {
            double share = (i + RANDOM.nextDouble()) / count, reach = zone.extent() * (.40 + .46 * RANDOM.nextDouble()), side, along;
            if (zone.shape() == AttackZone.Shape.LANE) { side = (i % 2 * 2 - 1) * zone.width() * .6; along = share * zone.extent(); }
            else { double angle = circle ? share * Math.PI * 2 : (share * 2 - 1) * zone.width(); side = Math.sin(angle) * reach; along = Math.cos(angle) * reach; }
            double strength = .4 + RANDOM.nextDouble() * .6, away = strength * (boss && circle ? .52 : boss ? .34 : circle ? .28 : .16), up = (boss ? .09 : .05) * RANDOM.nextDouble() + .02, length = Math.max(.01, Math.hypot(side, along));
            var push = zone.shape() == AttackZone.Shape.LANE ? new Vec3(Math.signum(side) * away, 0, away * .4) : new Vec3(side / length * away, 0, along / length * away);
            dust(level, cue, side, along, push, up, (boss ? .85F : .55F) + RANDOM.nextFloat() * (boss ? .75F : .45F), boss ? .92F : .74F, (boss ? 26 : 22) + RANDOM.nextInt(boss ? 22 : 14), .55F);
        }
        // The column in the middle climbs while the rest rolls away.
        for (int i = 0; i < (circle ? count(boss ? 18 : 6) : 0); i++) {
            double angle = RANDOM.nextDouble() * Math.PI * 2, out = RANDOM.nextDouble() * zone.extent() * .22; dust(level, cue, Math.sin(angle) * out, Math.cos(angle) * out, new Vec3(Math.sin(angle) * .06, 0, Math.cos(angle) * .06), (boss ? .16 : .09) + RANDOM.nextDouble() * (boss ? .38 : .18), (boss ? .6F : .35F) + RANDOM.nextFloat() * .5F, .85F, 18 + RANDOM.nextInt(16), 1);
        }
    }
    private static void ringOfDust(ClientLevel level, CombatCue cue) {
        boolean boss = cue.effect.kind() == CombatEffect.Kind.PHASE || cue.effect.style() == CombatEffect.Style.BOSS; int count = count(boss ? 26 : 8); double from = boss ? 1 : cue.effect.zone().extent() * .5;
        for (int i = 0; i < count; i++) { double angle = (i + RANDOM.nextDouble()) * Math.PI * 2 / count, away = (boss ? .34 : .11) * (.5 + RANDOM.nextDouble() * .5); dust(level, cue, Math.sin(angle) * from, Math.cos(angle) * from, new Vec3(Math.sin(angle) * away, 0, Math.cos(angle) * away), .02 + RANDOM.nextDouble() * .05, (boss ? .6F : .3F) + RANDOM.nextFloat() * .35F, .7F, 18 + RANDOM.nextInt(14), .2F); }
    }
    /** Where a cast's light gathers: just above the head. */
    static Vec3 orb(Entity source, float partial) { return source.getPosition(partial).add(0, source.getBbHeight() + .45, 0); }

    private static void dashDust(ClientLevel level, CombatCue cue) {
        double front = CombatEffectsRenderer.progress(cue, clock, 1) * cue.effect.zone().extent(); if (front >= cue.effect.zone().extent() - .05) { return; }
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < count(3); i++) { debris(level, cue, side * cue.effect.zone().width() * (.4 + RANDOM.nextDouble() * .4), front, new Vec3(side * .12, 0, -.04), .16 + RANDOM.nextDouble() * .16, i == 0 ? .12F + RANDOM.nextFloat() * .12F : .05F + RANDOM.nextFloat() * .05F); }
            for (int i = 0; i < count(3); i++) { dust(level, cue, side * (.35 + RANDOM.nextDouble() * .5), front, new Vec3(side * (.10 + RANDOM.nextDouble() * .16), 0, -.05), .02 + RANDOM.nextDouble() * .08, .42F + RANDOM.nextFloat() * .42F, .85F, 16 + RANDOM.nextInt(16), .35F); }
        }
    }
    /** A charge that comes to rest digs both feet in: what lies on the floor goes on without it. @param age ticks since it began to brake */
    static void skid(ClientLevel level, CombatCue cue, double side, double along, int age) {
        double left = Math.max(0, 1 - age / 5.0); if (left <= 0) { return; }
        for (int i = 0, count = count((int) Math.ceil(12 * left)); i < count; i++) { double out = RANDOM.nextDouble() * 2 - 1; dust(level, cue, side + out * .55, along + .35, new Vec3(out * .20, 0, .10 + RANDOM.nextDouble() * .26 * left), .02 + RANDOM.nextDouble() * .09, .40F + RANDOM.nextFloat() * .55F, .88F, 16 + RANDOM.nextInt(14), .15F); }
        for (int i = 0, count = count((int) Math.ceil(7 * left)); i < count; i++) { double out = RANDOM.nextDouble() * 2 - 1; debris(level, cue, side + out * .45, along + .4, new Vec3(out * .12, 0, .10 + RANDOM.nextDouble() * .18), .14 + RANDOM.nextDouble() * .18, .05F + RANDOM.nextFloat() * .13F); }
    }
    /** A heavy step back out of a lunge: dust from under both feet, most of it forward, where the weight comes from. */
    static void tread(ClientLevel level, CombatCue cue, double along, double weight) {
        for (int i = 0, count = count((int) Math.ceil(9 * weight)); i < count; i++) { double out = RANDOM.nextDouble() * 2 - 1; dust(level, cue, out * .40, along + .1, new Vec3(out * .15, 0, .03 + RANDOM.nextDouble() * .16), .02 + RANDOM.nextDouble() * .05, .30F + RANDOM.nextFloat() * .32F, .82F, 13 + RANDOM.nextInt(10), 0); }
        for (int i = 0, count = count((int) Math.ceil(4 * weight)); i < count; i++) { double out = RANDOM.nextDouble() * 2 - 1; debris(level, cue, out * .35, along, new Vec3(out * .10, 0, .05 + RANDOM.nextDouble() * .10), .10 + RANDOM.nextDouble() * .12, .04F + RANDOM.nextFloat() * .06F); }
    }
    /** It went past: the floor beside whoever stepped aside is swept along with it. */
    static void gust(ClientLevel level, CombatCue cue, double side, double along) {
        double sign = side < 0 ? -1 : 1, flank = sign * Math.min(Math.abs(side) - .45, cue.effect.zone().width() * .9);
        for (int i = 0, count = count(14); i < count; i++) { dust(level, cue, flank + (RANDOM.nextDouble() - .5) * .5, along - 1.6 + RANDOM.nextDouble() * 2.6, new Vec3(sign * (.02 + RANDOM.nextDouble() * .07), 0, .22 + RANDOM.nextDouble() * .24), .03 + RANDOM.nextDouble() * .11, .30F + RANDOM.nextFloat() * .40F, .80F, 12 + RANDOM.nextInt(10), .1F); }
        for (int i = 0, count = count(6); i < count; i++) { debris(level, cue, flank, along - 1 + RANDOM.nextDouble() * 1.6, new Vec3(sign * .03, 0, .16 + RANDOM.nextDouble() * .16), .16 + RANDOM.nextDouble() * .16, .05F + RANDOM.nextFloat() * .08F); }
    }
    /** It has run this player over and leaves past their shoulder: grit and low dust torn along with its feet, and what its last step throws up behind them. */
    static void rush(ClientLevel level, CombatCue cue, double side, double along, int age) {
        for (int i = 0, count = count(9); i < count; i++) { dust(level, cue, side + (RANDOM.nextDouble() - .5) * .9, along - .4 + RANDOM.nextDouble() * 1.1, new Vec3((RANDOM.nextDouble() - .5) * .10, 0, .16 + RANDOM.nextDouble() * .20), .02 + RANDOM.nextDouble() * .07, .30F + RANDOM.nextFloat() * .38F, .86F, 13 + RANDOM.nextInt(10), .1F); }
        for (int i = 0, count = count(age == 0 ? 7 : 4); i < count; i++) { debris(level, cue, side + (RANDOM.nextDouble() - .5) * .6, along + RANDOM.nextDouble() * .5, new Vec3((RANDOM.nextDouble() - .5) * .10, 0, .10 + RANDOM.nextDouble() * .16), .13 + RANDOM.nextDouble() * .15, .04F + RANDOM.nextFloat() * .09F); }
    }
    /** One foot of a boss about to charge drags back over the floor, see {@link cn.saodg.client.AttackPoses}, and throws up what lies there. When it lets go, more of it. */
    private static void scrape(ClientLevel level, CombatCue cue) {
        float due = cue.running(clock, 1); if (Float.isNaN(due) || due < 0 || due > STROKES * STROKE) { return; }
        double at = cue.mode == CombatCue.Mode.DASH ? CombatEffectsRenderer.progress(cue, clock, 1) * cue.effect.zone().extent() : 0, share = 1 - due % STROKE / STROKE; boolean off = due < 1; if (!off && (share < .5 || share > .95)) { return; }
        for (int i = 0, count = count(off ? 12 : 3); i < count; i++) { dust(level, cue, .24 + (RANDOM.nextDouble() - .5) * (off ? .9 : .25), at - .25, new Vec3((RANDOM.nextDouble() - .5) * .14, 0, -(off ? .22 : .13) - RANDOM.nextDouble() * .16), .02 + RANDOM.nextDouble() * (off ? .12 : .07), .26F + RANDOM.nextFloat() * (off ? .5F : .26F), .85F, 13 + RANDOM.nextInt(12), 0); }
        for (int i = 0, count = count(off ? 9 : 2); i < count; i++) { debris(level, cue, .24 + (RANDOM.nextDouble() - .5) * (off ? .8 : .2), at - .2, new Vec3((RANDOM.nextDouble() - .5) * .10, 0, -.12 - RANDOM.nextDouble() * .16), .12 + RANDOM.nextDouble() * .16, .05F + RANDOM.nextFloat() * (off ? .14F : .06F)); }
    }
    /** How often the foot is dragged back before a charge, and how many ticks each time takes. */
    public static final int STROKES = 3, STROKE = 6;
    private static double[] inside(AttackZone zone) {
        double reach = Math.sqrt(RANDOM.nextDouble()) * zone.extent();
        return switch (zone.shape()) {
            case LANE -> new double[] {(RANDOM.nextDouble() * 2 - 1) * zone.width(), RANDOM.nextDouble() * zone.extent()};
            case CONE -> { double angle = (RANDOM.nextDouble() * 2 - 1) * zone.width(); yield new double[] {Math.sin(angle) * reach, Math.cos(angle) * reach}; }
            case CIRCLE -> { double angle = RANDOM.nextDouble() * Math.PI * 2; yield new double[] {Math.sin(angle) * reach, Math.cos(angle) * reach}; }
        };
    }
    /** A piece of the actual floor. {@code push} is in the zone's frame; a {@code lump} of zero size is a flat chip. */
    private static void debris(ClientLevel level, CombatCue cue, double side, double along, Vec3 push, double up, float lump) {
        debris(level, cue, struck(cue, side, along), push, up, lump);
    }
    private static void debris(ClientLevel level, CombatCue cue, Vec3 at, Vec3 push, double up, float lump) {
        var block = BlockPos.containing(at.x, at.y - .05, at.z); var state = level.getBlockState(block);
        if (state.getRenderShape() == RenderShape.INVISIBLE || tooFar(at) || BlastChip.full()) { return; }
        var velocity = cue.effect.point(push.x, push.z).subtract(cue.effect.origin()).add(0, up, 0);
        Minecraft.getInstance().particleEngine.add(new BlastChunk(level, cue, at.add(0, .05, 0), velocity, state, block, lump));
    }
    /** @param warm how strongly the blow itself lights this cloud at first */
    private static void dust(ClientLevel level, CombatCue cue, double side, double along, Vec3 push, double up, float size, float alpha, int ticks, float warm) {
        dust(level, cue, struck(cue, side, along), push, up, size, alpha, ticks, warm);
    }
    private static void dust(ClientLevel level, CombatCue cue, Vec3 at, Vec3 push, double up, float size, float alpha, int ticks, float warm) {
        var block = BlockPos.containing(at.x, at.y - .05, at.z); if (tooFar(at)) { return; }
        int stone = level.getBlockState(block).getMapColor(level, block).col; var velocity = cue.effect.point(push.x, push.z).subtract(cue.effect.origin()).add(0, up, 0); var from = at.add(0, size * .28, 0);
        if (FxSettings.quality() == FxSettings.LIGHT && CUES.values().stream().mapToInt(other -> other.dust.size()).sum() >= LIGHT_CLOUDS) { return; }
        cue.dust.add(new BlastDust(from, velocity, at.y, size, alpha, clock + RANDOM.nextFloat() * 1.4F, ticks, RANDOM.nextInt(256), BlastDust.tint(stone, .86F + RANDOM.nextFloat() * .14F), warm));
    }
    /** What a stone knocks out of the floor where it comes down. */
    static void settle(ClientLevel level, CombatCue cue, Vec3 at, float size) {
        if (tooFar(at) || FxSettings.quality() == FxSettings.LIGHT && CUES.values().stream().mapToInt(other -> other.dust.size()).sum() >= LIGHT_CLOUDS) { return; }
        var block = BlockPos.containing(at.x, at.y - .2, at.z); int stone = level.getBlockState(block).getMapColor(level, block).col, count = size > .4F ? count(4) : 1 + FxSettings.extra(1);
        for (int i = 0; i < count; i++) {
            double angle = (i + RANDOM.nextDouble()) * Math.PI * 2 / count, away = .03 + .05 * RANDOM.nextDouble() + size * .06; float wide = .16F + size * .75F;
            cue.dust.add(new BlastDust(at.add(Math.sin(angle) * size * .3, wide * .3, Math.cos(angle) * size * .3), new Vec3(Math.sin(angle) * away, .012, Math.cos(angle) * away), at.y, wide, .55F, clock, 11 + RANDOM.nextInt(6), RANDOM.nextInt(256), BlastDust.tint(stone, .90F + RANDOM.nextFloat() * .10F), 0));
        }
    }
    private static Vec3 struck(CombatCue cue, double side, double along) {
        var flat = cue.effect.point(side, along); return flat.add(0, cue.ground.height(flat.x - cue.effect.origin().x, flat.z - cue.effect.origin().z), 0);
    }
    /** These are added directly to keep their custom look, so vanilla's particle range is applied here. */
    private static boolean tooFar(Vec3 at) { return Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceToSqr(at) > 1024; }
    static Vec3 chest(ClientLevel level, CombatEffect effect) {
        Entity source = level.getEntity(effect.entity());
        return source == null ? effect.origin().add(0, 1.1, 0) : source.position().add(0, source.getBbHeight() * .6, 0);
    }
    private CombatEffectsClient() {}
}
