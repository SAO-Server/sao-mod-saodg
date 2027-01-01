package cn.saodg.client;

import java.lang.reflect.Method;

/**
 * Whether Oculus/Iris or OptiFine is drawing the world. Their pipelines discard output from shaders they do not know, so
 * effects must then use vanilla shaders. Looked up by name: none of these mods is a dependency.
 */
public final class ShaderPacks {
    private static final Method IRIS = method("net.irisshaders.iris.api.v0.IrisApi", "isShaderPackInUse"), OPTIFINE = method("net.optifine.Config", "isShaders");
    private static Object iris;
    /** Preview only: draws the shader pack variant without one installed. */
    static boolean forced;

    private static Method method(String type, String name) {
        try { return Class.forName(type, false, ShaderPacks.class.getClassLoader()).getMethod(name); }
        catch (ReflectiveOperationException | LinkageError absent) { return null; }
    }
    public static boolean active() {
        if (forced) { return true; }
        try {
            if (OPTIFINE != null && Boolean.TRUE.equals(OPTIFINE.invoke(null))) { return true; }
            if (IRIS == null) { return false; }
            if (iris == null) { iris = IRIS.getDeclaringClass().getMethod("getInstance").invoke(null); }
            return Boolean.TRUE.equals(IRIS.invoke(iris));
        } catch (ReflectiveOperationException | RuntimeException unknown) {
            // Installed but unreadable: the vanilla variant works either way, the custom shader might not.
            return true;
        }
    }
    private ShaderPacks() {}
}
