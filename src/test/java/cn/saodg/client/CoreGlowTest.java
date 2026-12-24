package cn.saodg.client;

import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CoreGlowTest {
    private static final List<String> CALLS = new ArrayList<>();
    /** The public entry of the other mod: same names, same parameters. */
    public static final class Shared {
        public static boolean active() { return true; } public static void bind() { CALLS.add("bind"); } public static void unbind() { CALLS.add("unbind"); } public static int depth() { return 7; }
        public static void light(PoseStack pose, int color, float power, float radius, float lift) { CALLS.add("light " + Integer.toHexString(color) + " " + power + " " + radius + " " + lift); }
        public static void warp(PoseStack pose, float lift, float radius, float power) { CALLS.add("warp " + lift + " " + radius + " " + power); }
    }
    /** Before it could hand out its depth. */
    public static final class Older {
        public static boolean active() { return true; } public static void bind() {} public static void unbind() {}
        public static void light(PoseStack pose, int color, float power, float radius, float lift) {} public static void warp(PoseStack pose, float lift, float radius, float power) {}
    }
    public static final class Broken {
        public static boolean active() { throw new IllegalStateException("fixture"); } public static void bind() {} public static void unbind() {}
        public static void light(PoseStack pose, int color, float power, float radius, float lift) {} public static void warp(PoseStack pose, float lift, float radius, float power) {}
    }
    public static final class Other { public static boolean active() { return true; } }

    @Test void whateverIsMissingLeavesOurOwnPass() {
        assertFalse(new CoreGlow("cn.saodg.client.NoSuchClass").active()); assertFalse(new CoreGlow(Other.class.getName()).active(), "half of it is not enough"); assertFalse(new CoreGlow(Broken.class.getName()).active(), "an error must not reach the frame");
        assertFalse(CoreGlow.installed().active(), "tests run without the sword skill mod");
    }
    @Test void everythingReachesTheSharedPass() {
        CALLS.clear(); var core = new CoreGlow(Shared.class.getName()); assertTrue(core.active()); core.bind(); assertEquals(7, core.depth()); core.light(new PoseStack(), 0x3366CC, 1.5F, 4); core.warp(new PoseStack(), 2, 9); core.unbind();
        assertEquals(List.of("bind", "light 3366cc 1.5 4.0 0.0", "warp 0.0 2.0 9.0", "unbind"), CALLS); assertEquals(0x3366CC, GlowPass.color(new Vector3f(.2F, .4F, .8F))); assertEquals(0xFFFF00, GlowPass.color(new Vector3f(2, 1, -1)));
    }
    @Test void olderVersionsWorkWithoutSoftEdges() { var core = new CoreGlow(Older.class.getName()); assertTrue(core.active()); assertEquals(0, core.depth()); }
}
