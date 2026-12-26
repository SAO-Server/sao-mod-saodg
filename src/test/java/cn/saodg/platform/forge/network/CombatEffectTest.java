package cn.saodg.platform.forge.network;

import cn.saodg.domain.encounter.AttackZone;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CombatEffectTest {
    private static CombatEffect windup() {
        return new CombatEffect(CombatEffect.Kind.WINDUP, CombatEffect.Style.HEAVY, 7, 42, new Vec3(1000.5, 64, -2000.25), .6F, .8F,
                new AttackZone(AttackZone.Shape.LANE, 5, .75), 30, 12);
    }
    @Test void survivesTheWireAndStaysSmall() {
        var buffer = new FriendlyByteBuf(Unpooled.buffer()); windup().encode(buffer);
        assertTrue(buffer.readableBytes() <= 56, "One cue should cost less than two particle packets, was " + buffer.readableBytes());
        assertEquals(windup(), CombatEffect.decode(buffer)); assertEquals(0, buffer.readableBytes());
    }
    @Test void aKindFromANewerServerIsDroppedAndNothingBreaks() {
        var buffer = new FriendlyByteBuf(Unpooled.buffer()); buffer.writeVarInt(CombatEffect.Kind.values().length); buffer.writeVarInt(0); assertNull(CombatEffect.decode(buffer));
        // The previous version reads only these, in this order. Anything after them has to travel on a channel of its own.
        assertEquals(java.util.List.of("WINDUP", "IMPACT", "BREAK", "FADE", "SPAWN", "PHASE", "DEFEAT", "BLOCK"), java.util.Arrays.stream(CombatEffect.Kind.values()).map(Enum::name).toList());
    }
    @Test void outcomeKeepsIdentityAndPlacement() {
        var impact = windup().as(CombatEffect.Kind.IMPACT, 0);
        assertEquals(7, impact.id()); assertEquals(windup().origin(), impact.origin()); assertEquals(windup().zone(), impact.zone());
        assertEquals(30, windup().at(500).elapsed()); assertEquals(0, windup().at(-3).elapsed());
    }
    @Test void zoneFrameMatchesTheFacing() {
        var ahead = windup().point(0, 5).subtract(windup().origin());
        assertEquals(3, ahead.x, 1.0E-5); assertEquals(4, ahead.z, 1.0E-5);
        var side = windup().point(1, 0).subtract(windup().origin());
        assertEquals(0, side.x * .6 + side.z * .8, 1.0E-6, "Side must be perpendicular to the facing");
        assertEquals(1, side.z * .6 - side.x * .8, 1.0E-6, "Side must use the same sign as the renderer");
    }
    @Test void malformedCuesAreRejected() {
        var at = Vec3.ZERO; var zone = AttackZone.circle(2);
        assertThrows(IllegalArgumentException.class, () -> new CombatEffect(CombatEffect.Kind.WINDUP, CombatEffect.Style.HEAVY, 1, 1, at, 0, 0, zone, 20, 0));
        assertThrows(IllegalArgumentException.class, () -> new CombatEffect(CombatEffect.Kind.WINDUP, CombatEffect.Style.HEAVY, 1, 1, new Vec3(Double.NaN, 0, 0), 0, 1, zone, 20, 0));
        assertThrows(IllegalArgumentException.class, () -> new CombatEffect(CombatEffect.Kind.WINDUP, CombatEffect.Style.HEAVY, 1, 1, at, 0, 1, zone, 20, 21));
        assertThrows(IllegalArgumentException.class, () -> new CombatEffect(CombatEffect.Kind.WINDUP, CombatEffect.Style.HEAVY, 1, 1, at, 0, 1, zone, 401, 0));
    }
}
