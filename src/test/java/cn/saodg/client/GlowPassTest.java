package cn.saodg.client;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GlowPassTest {
    /** Whatever is missing, the effects are drawn directly instead of not at all. */
    @Test void anythingMissingKeepsTheDirectLook() {
        assertTrue(GlowPass.usable(true, false, true, 2)); assertTrue(GlowPass.usable(true, false, true, 1));
        assertFalse(GlowPass.usable(false, false, true, 2), "its shader did not load"); assertFalse(GlowPass.usable(true, true, true, 2), "the driver refused a buffer");
        assertFalse(GlowPass.usable(true, false, false, 2), "a shader pack is on"); assertFalse(GlowPass.usable(true, false, true, 0), "lowest effect quality");
    }
    @Test void comfortSwitchesHalveTheHaloAndStopTheAir() {
        assertEquals(GlowPass.bloom(1) / 2, GlowPass.bloom(0), 1.0E-6F); assertTrue(GlowPass.bloom(.25F) < GlowPass.bloom(1));
        assertEquals(0, GlowPass.bend(1, 0)); assertEquals(0, GlowPass.bend(0, 1)); assertEquals(1, GlowPass.bend(1, 1)); assertTrue(GlowPass.bend(1, 3) <= 1);
    }
    @Test void sourcesCloseTogetherCountAsOne() {
        List<GlowPass.Lamp> lamps = new ArrayList<>(); GlowPass.add(lamps, lamp(0, 4, 1)); GlowPass.add(lamps, lamp(1, 6, 1)); assertEquals(1, lamps.size());
        var joined = lamps.get(0); assertEquals(.5F, joined.at.x, 1.0E-4F); assertEquals(6, joined.reach); assertTrue(joined.power > 1 && joined.power < 2, "many sparks in one place must not outshine the sun");
        GlowPass.add(lamps, lamp(20, 4, 1)); assertEquals(2, lamps.size());
    }
    private static GlowPass.Lamp lamp(float x, float reach, float power) { return new GlowPass.Lamp(new Vector3f(x, 0, 0), new Vector3f(1, .5F, .2F), reach, power); }
}
