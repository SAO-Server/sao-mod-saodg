package cn.saodg.client;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PartyMemberViewTest {
    private CompoundTag online() {
        var tag = new CompoundTag(); tag.putBoolean("online", true); tag.putBoolean("downed_known", true);
        tag.putFloat("health", 4.5F); tag.putFloat("max_health", 20); return tag;
    }

    @Test void lowHealthAndRescueHaveDistinctPresentation() {
        var tag = online(); var low = PartyMemberView.read(tag);
        assertEquals(.225F, low.fraction(), .0001F); assertEquals("5/20", low.healthText()); assertEquals(0xEF8080, low.color());
        tag.putBoolean("downed", true);
        var downed = PartyMemberView.read(tag); assertEquals("downed", downed.status()); assertEquals(0xE5B477, downed.color());
        tag.putBoolean("downed_known", false); assertEquals("unknown", PartyMemberView.read(tag).status());
        tag.putBoolean("online", false); assertFalse(PartyMemberView.read(tag).healthKnown());
        tag.putBoolean("eliminated", true); assertEquals("out", PartyMemberView.read(tag).status());
    }

    @Test void missingMalformedAndNonFiniteVitalsNeverDisplayHealthy() {
        var tag = online(); tag.remove("health"); assertFalse(PartyMemberView.read(tag).healthKnown());
        tag.putString("health", "20"); assertFalse(PartyMemberView.read(tag).healthKnown());
        for (float invalid : new float[] {Float.NaN, Float.POSITIVE_INFINITY, -1}) {
            tag.putFloat("health", invalid); assertFalse(PartyMemberView.read(tag).healthKnown());
        }
        tag.putFloat("health", 10);
        for (float invalid : new float[] {0, -1, Float.NaN, Float.POSITIVE_INFINITY}) {
            tag.putFloat("max_health", invalid); var state = PartyMemberView.read(tag);
            assertFalse(state.healthKnown()); assertEquals(0, state.fraction()); assertEquals("", state.healthText());
        }
    }

    @Test void overhealBarIsBounded() {
        var tag = online(); tag.putFloat("health", 25);
        var state = PartyMemberView.read(tag); assertEquals(1, state.fraction()); assertEquals("20/20", state.healthText());
    }
}
