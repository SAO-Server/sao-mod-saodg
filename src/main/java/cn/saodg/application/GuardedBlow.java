package cn.saodg.application;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.CombatEffects;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** One tested hit of an enemy skill, told apart by what the player's guard did, and the answer everyone sees for a guard that held. */
final class GuardedBlow {
    enum Outcome { HURT, BLOCKED, NOTHING }
    /** A raised shield is held this far in front of the body, see {@link CombatEffect#GUARD_HEIGHT} for how high. */
    private static final double REACH = .55, RADIUS = .9;

    static Outcome strike(LivingEntity attacker, ServerPlayer target, float amount) {
        var source = attacker.level().damageSources().mobAttack(attacker);
        // Asked before the blow lands, because a heavy one may knock the shield down.
        boolean guarded = target.isDamageSourceBlocked(source); return outcome(guarded, target.hurt(source, amount));
    }
    /** A guard that lets part of a blow through did not stop it, and a blow that was refused without a guard was never answered. */
    static Outcome outcome(boolean guarded, boolean hurt) { return hurt ? Outcome.HURT : guarded ? Outcome.BLOCKED : Outcome.NOTHING; }

    static void show(List<ServerPlayer> audience, LivingEntity attacker, ServerPlayer target, CombatEffect.Style style) {
        boolean boss = style == CombatEffect.Style.BOSS; float pitch = (boss ? .86F : 1) * (.96F + target.getRandom().nextFloat() * .08F);
        CombatEffects.send(audience, cue(style, CombatEffects.nextId(), attacker.getId(), attacker.position(), target.position()));
        // Vanilla already plays its own shield knock to everyone, which is all that clients without the effects need.
        CombatEffects.sound(audience, target.getEyePosition(), "block", boss ? 1.5F : 1, pitch, null, 0, 0);
    }
    /** The place of the shield, facing the blow it stopped. */
    static CombatEffect cue(CombatEffect.Style style, int id, int attacker, Vec3 from, Vec3 stands) {
        var way = from.subtract(stands).multiply(1, 0, 1); way = way.lengthSqr() < 1.0E-4 ? new Vec3(0, 0, 1) : way.normalize();
        return new CombatEffect(CombatEffect.Kind.BLOCK, style, id, attacker, stands.add(way.scale(REACH)).add(0, CombatEffect.GUARD_HEIGHT, 0), (float) way.x, (float) way.z, AttackZone.circle(RADIUS), 0, 0);
    }
    private GuardedBlow() {}
}
