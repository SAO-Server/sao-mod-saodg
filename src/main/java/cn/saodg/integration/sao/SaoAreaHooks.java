package cn.saodg.integration.sao;

import cn.saodg.application.SkillAreaPolicy;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.InvocationTargetException;

/** Only native cast/store sites create field anchors; reading an old native coordinate cannot create authority. */
public final class SaoAreaHooks {
    private static final String ROSE = "cn.blockforge.generated.mod1cab0b39.BlueRoseArts";
    private static final String[] FAMILIES = {"rose_vine", "rose_domain", "rose_ult"};
    private static final java.util.Map<String, java.lang.reflect.Method> METHODS = new java.util.concurrent.ConcurrentHashMap<>();
    private static CompoundTag data(ServerPlayer source) { return source.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg"); }
    private static void save(ServerPlayer source, String family, SkillAreaPolicy.Anchor anchor) {
        var root = source.getPersistentData();
        if (root.contains(Player.PERSISTED_NBT_TAG) && !root.contains(Player.PERSISTED_NBT_TAG, Tag.TAG_COMPOUND)) { return; }
        var persisted = root.getCompound(Player.PERSISTED_NBT_TAG);
        if (persisted.contains("saodg") && !persisted.contains("saodg", Tag.TAG_COMPOUND)) { return; }
        var own = persisted.getCompound("saodg");
        if (own.contains("area_origins") && !own.contains("area_origins", Tag.TAG_COMPOUND)) { return; }
        var areas = own.getCompound("area_origins"); var marker = new CompoundTag(); marker.putInt("schema", 1);
        // A denied tombstone prevents an old location from surviving a failed new placement.
        marker.putBoolean("valid", anchor != null);
        if (anchor != null) {
            marker.putUUID("run", anchor.run()); marker.putString("dimension", anchor.dimension()); marker.putInt("room", anchor.room());
            marker.putDouble("x", anchor.position().x); marker.putDouble("y", anchor.position().y); marker.putDouble("z", anchor.position().z);
        }
        areas.put(family, marker); own.put("area_origins", areas); persisted.put("saodg", own); root.put(Player.PERSISTED_NBT_TAG, persisted);
    }
    private static SkillAreaPolicy.Anchor raw(ServerPlayer source, String family) {
        var own = data(source); if (!own.contains("area_origins", Tag.TAG_COMPOUND)) { return null; }
        var areas = own.getCompound("area_origins"); if (!areas.contains(family, Tag.TAG_COMPOUND)) { return null; }
        var marker = areas.getCompound(family);
        if (marker.getInt("schema") != 1 || !marker.contains("valid", Tag.TAG_BYTE) || !marker.getBoolean("valid") || !marker.hasUUID("run")
                || !marker.contains("dimension", Tag.TAG_STRING) || !marker.contains("room", Tag.TAG_INT) || !marker.contains("x", Tag.TAG_DOUBLE)
                || !marker.contains("y", Tag.TAG_DOUBLE) || !marker.contains("z", Tag.TAG_DOUBLE)) { return null; }
        try {
            return new SkillAreaPolicy.Anchor(marker.getUUID("run"), marker.getString("dimension"), new Vec3(marker.getDouble("x"), marker.getDouble("y"), marker.getDouble("z")), marker.getInt("room"));
        } catch (IllegalArgumentException error) { return null; }
    }
    private static SkillAreaPolicy.Anchor load(ServerPlayer source, String family) {
        var anchor = raw(source, family); return anchor != null && SkillAreaPolicy.usable(source, anchor) ? anchor : null;
    }
    private static void call(String name, Class<?>[] types, Object... args) {
        invokeNative(ROSE, name, types, args);
    }
    public static Object invokeNative(String owner, String name, Class<?>[] types, Object... args) {
        try {
            String key = owner + "#" + name + java.util.Arrays.toString(types); var method = METHODS.get(key);
            if (method == null) {
                method = Class.forName(owner, false, SaoAreaHooks.class.getClassLoader()).getDeclaredMethod(name, types); method.setAccessible(true); METHODS.put(key, method);
            }
            return method.invoke(null, args);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtime) { throw runtime; }
            if (error.getCause() instanceof Error fatal) { throw fatal; }
            throw new IllegalStateException("saodg.skill.native_area_failed", error.getCause());
        } catch (ReflectiveOperationException error) { throw new IllegalStateException("saodg.skill.native_area_unavailable", error); }
    }
    public static void captured(ServerPlayer source, String family, Vec3 point) {
        if (SaoSkillHooks.active(source, family)) { save(source, family, SkillAreaPolicy.capture(source, point)); }
    }
    public static void atSaved(ServerPlayer source, String family, Vec3 nativePoint, Runnable nativeCall) {
        SkillAreaPolicy.nativeCall(source, () -> {
            var anchor = SaoSkillHooks.active(source, family) ? load(source, family) : null;
            if (anchor != null && anchor.position().distanceToSqr(nativePoint) > .000001) { anchor = null; }
            SkillAreaPolicy.select(source, anchor); nativeCall.run();
        });
    }
    public static void tickBlueRose(ServerPlayer source) { SkillAreaPolicy.nativeCall(source, () -> call("tick", new Class<?>[] {ServerPlayer.class}, source)); }
    public static void releaseBlueRose(ServerPlayer source, int slot, int age) { SkillAreaPolicy.nativeCall(source, () -> call("release", new Class<?>[] {ServerPlayer.class, int.class, int.class}, source, slot, age)); }
    public static void storeBlueRose(ServerPlayer source, CompoundTag nativeData, Vec3 point) {
        call("store", new Class<?>[] {CompoundTag.class, Vec3.class}, nativeData, point);
        var anchor = SkillAreaPolicy.capture(source, point); SkillAreaPolicy.select(source, anchor);
        // r234 intentionally shares roseX/Y/Z between the three field kinds. Preserve that link within this run.
        var run = cn.saodg.api.SaodgApi.runId(source);
        for (String family : FAMILIES) {
            var previous = raw(source, family);
            if (previous != null && previous.run().equals(run) && SaoSkillHooks.active(source, family)) { save(source, family, anchor); }
        }
        save(source, "rose_store", anchor);
    }
    public static void startedBlueRose(ServerPlayer source, String family) { save(source, family, load(source, "rose_store")); }
    public static void centerBlueRose(ServerPlayer source, int slot, Vec3 nativePoint) {
        if (slot <= 0) { return; }
        String family = slot == 1 ? "rose_vine" : slot == 2 ? "rose_domain" : "rose_ult";
        var anchor = SaoSkillHooks.active(source, family) ? load(source, family) : null;
        if (anchor != null && anchor.position().distanceToSqr(nativePoint) > .000001) { anchor = null; }
        SkillAreaPolicy.select(source, anchor);
    }
    public static void ultimateTarget(ServerPlayer source) { SkillAreaPolicy.select(source, SaoSkillHooks.active(source, "rose_ult") ? load(source, "rose_ult") : null); }
    private SaoAreaHooks() {}
}
