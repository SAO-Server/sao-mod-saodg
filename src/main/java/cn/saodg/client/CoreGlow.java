package cn.saodg.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * The glow pass of the sword skill mod, when that is installed. A sword skill used in a dungeon and the blow that answers it
 * then share one buffer, one halo and one set of lights, and the picture is composed once instead of twice. There is no
 * dependency on that mod: its public entry is looked up by name, and whatever is missing leaves {@link GlowPass} on its own.
 */
final class CoreGlow {
    static final String NAME = "cn.blockforge.generated.mod1cab0b39.client.SharedGlow";
    private static final CoreGlow INSTALLED = new CoreGlow(NAME);
    private final MethodHandle active, bind, unbind, depth, light, warp;
    private boolean broken;

    CoreGlow(String name) {
        MethodHandle active = null, bind = null, unbind = null, depth = null, light = null, warp = null;
        try {
            var type = Class.forName(name, true, CoreGlow.class.getClassLoader()); var lookup = MethodHandles.publicLookup(); var nothing = MethodType.methodType(void.class);
            bind = lookup.findStatic(type, "bind", nothing); unbind = lookup.findStatic(type, "unbind", nothing);
            light = lookup.findStatic(type, "light", MethodType.methodType(void.class, PoseStack.class, int.class, float.class, float.class, float.class));
            warp = lookup.findStatic(type, "warp", MethodType.methodType(void.class, PoseStack.class, float.class, float.class, float.class));
            // The oldest versions have no copy of the depth; clouds then end where they meet the floor.
            try { depth = lookup.findStatic(type, "depth", MethodType.methodType(int.class)); } catch (NoSuchMethodException older) { depth = null; }
            active = lookup.findStatic(type, "active", MethodType.methodType(boolean.class));
        } catch (ReflectiveOperationException | LinkageError absent) { active = null; }
        this.active = active; this.bind = bind; this.unbind = unbind; this.depth = depth; this.light = light; this.warp = warp;
    }
    static CoreGlow installed() { return INSTALLED; }

    /** Whether what is drawn right now can go into the pass. */
    boolean active() {
        if (active == null || broken) { return false; }
        try { return (boolean) active.invokeExact(); } catch (Throwable error) { fail(error); return false; }
    }
    void bind() { try { bind.invokeExact(); } catch (Throwable error) { fail(error); } }
    void unbind() { try { unbind.invokeExact(); } catch (Throwable error) { fail(error); } }
    /** A copy of the world's depth, to be asked for after {@link #bind()}; 0 when there is none. */
    int depth() { if (depth == null || broken) { return 0; } try { return (int) depth.invokeExact(); } catch (Throwable error) { fail(error); return 0; } }
    /** Light on everything within {@code radius} blocks of the origin of {@code pose}. */
    void light(PoseStack pose, int color, float power, float radius) { try { light.invokeExact(pose, color, power, radius, 0F); } catch (Throwable error) { fail(error); } }
    void warp(PoseStack pose, float radius, float power) { try { warp.invokeExact(pose, 0F, radius, power); } catch (Throwable error) { fail(error); } }

    private void fail(Throwable error) {
        if (!broken) { LogUtils.getLogger().warn("The shared glow pass is not usable, effects use their own", error); } broken = true;
    }
}
