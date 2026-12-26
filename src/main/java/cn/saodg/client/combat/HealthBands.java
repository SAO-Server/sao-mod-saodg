package cn.saodg.client.combat;

import com.mojang.logging.LogUtils;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;

/**
 * The health band other mods hang around an enemy's waist: the core mod draws one, the interface pack draws its own in its place. While
 * an attack is running it lies across the very arms that have to be read, so both are asked to step back; name and numbers stay.
 * Nothing depends on them: a mod that is missing, or too old to have the method, is simply left out.
 */
final class HealthBands {
    private static final List<MethodHandle> BANDS = new ArrayList<>();
    static {
        for (String name : List.of("com.sao.saomenu.client.SAOTargetBar3D", "cn.saomod.saoui.forge.hud.HealthRibbon")) {
            try { BANDS.add(MethodHandles.publicLookup().findStatic(Class.forName(name, true, HealthBands.class.getClassLoader()), "makeWay", MethodType.methodType(void.class, int.class, int.class))); } catch (ReflectiveOperationException | LinkageError absent) { /* Not installed, or without this method. */ }
        }
    }
    /** The band of this entity steps back for the given ticks. Saying it again only extends that. */
    static void makeWay(int entity, int ticks) {
        for (int i = BANDS.size() - 1; i >= 0; i--) {
            try { BANDS.get(i).invokeExact(entity, ticks); } catch (Throwable broken) { BANDS.remove(i); LogUtils.getLogger().warn("A health band cannot step back and is drawn as always", broken); }
        }
    }
    private HealthBands() {}
}
