package cn.saodg.platform.forge.network;

import cn.saodg.domain.encounter.AttackZone;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

/**
 * One presentation cue. It never carries damage, targets or permission: a client that drops or invents one changes only
 * what it draws. {@code id} ties a windup to its outcome, and repeated windups only correct the client's clock.
 */
public record CombatEffect(Kind kind, Style style, int id, int entity, Vec3 origin, float facingX, float facingZ,
                           AttackZone zone, int duration, int elapsed) {
    public enum Kind {
        /** Danger zone that fills over {@code duration} ticks. */ WINDUP,
        /** The windup landed; a lane with a duration is a dash travelling along it. */ IMPACT,
        /** The windup was interrupted by a hit. */ BREAK,
        /** The windup ended without an attack. */ FADE,
        SPAWN, PHASE, DEFEAT,
        /** A guard stopped the hit of {@code entity}: {@code origin} is the shield and the facing points at the attacker. */ BLOCK
    }
    public enum Style { HEAVY, INTERRUPTIBLE, BOSS, NORMAL, STARRED, SEAL, RESUME, ENRAGE }
    /** What a player can do about an attack. */
    public enum Answer { BLOCK, DODGE, INTERRUPT }
    public static final int MAX_TICKS = 400;
    /** Height of a raised shield over the feet of its owner. */
    public static final double GUARD_HEIGHT = 1.15;
    private static final Kind[] KINDS = Kind.values();

    public CombatEffect {
        double length = Math.hypot(facingX, facingZ);
        if (kind == null || style == null || zone == null || origin == null || !Double.isFinite(origin.x + origin.y + origin.z)
                || !Double.isFinite(length) || Math.abs(length - 1) > .01 || duration < 0 || duration > MAX_TICKS || elapsed < 0 || elapsed > duration) {
            throw new IllegalArgumentException("invalid combat effect");
        }
    }
    public void encode(FriendlyByteBuf buffer) {
        buffer.writeEnum(kind); buffer.writeEnum(style); buffer.writeVarInt(id); buffer.writeVarInt(entity);
        buffer.writeDouble(origin.x); buffer.writeDouble(origin.y); buffer.writeDouble(origin.z);
        buffer.writeFloat(facingX); buffer.writeFloat(facingZ);
        buffer.writeEnum(zone.shape()); buffer.writeFloat((float) zone.extent()); buffer.writeFloat((float) zone.width());
        buffer.writeVarInt(duration); buffer.writeVarInt(elapsed);
    }
    /** Null for a kind that only a newer server knows: the channel then drops the message instead of the connection. */
    public static CombatEffect decode(FriendlyByteBuf buffer) {
        int kind = buffer.readVarInt(); if (kind < 0 || kind >= KINDS.length) { return null; }
        return new CombatEffect(KINDS[kind], buffer.readEnum(Style.class), buffer.readVarInt(), buffer.readVarInt(),
                new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()), buffer.readFloat(), buffer.readFloat(),
                new AttackZone(buffer.readEnum(AttackZone.Shape.class), buffer.readFloat(), buffer.readFloat()), buffer.readVarInt(), buffer.readVarInt());
    }
    /**
     * How this attack can be answered. Warnings take colour and mark from here, in the language of the SAO duel HUD: gold can be
     * blocked, orange would cost more guard, red cannot be blocked, cyan can be interrupted. Every hit here is an ordinary
     * mob hit from the attacker's place, so whoever faces it blocks it at the usual price and nothing is orange. A charging
     * boss is the exception: when its hit is tested it already stands level with its victim or past it, so a guard raised
     * towards it points the wrong way.
     */
    public Answer answer() {
        if (style == Style.INTERRUPTIBLE) { return Answer.INTERRUPT; }
        return style == Style.BOSS && zone.shape() == AttackZone.Shape.LANE ? Answer.DODGE : Answer.BLOCK;
    }
    public CombatEffect as(Kind next, int ticks) { return new CombatEffect(next, style, id, entity, origin, facingX, facingZ, zone, ticks, 0); }
    public CombatEffect at(int ticks) { return new CombatEffect(kind, style, id, entity, origin, facingX, facingZ, zone, duration, Math.max(0, Math.min(duration, ticks))); }
    /** World position of a point given in the zone's frame. */
    public Vec3 point(double side, double along) { return origin.add(facingX * along - facingZ * side, 0, facingZ * along + facingX * side); }
}
