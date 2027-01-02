package cn.saodg.integration.sao;

import cn.saodg.application.SkillAreaPolicy;
import cn.saodg.integration.sao.mixin.SaoFireShotAccess;
import cn.saodg.integration.sao.mixin.SaoTotemAccess;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.Vec3;

/** The actual native record, rather than a coordinate match, selects each queued area's authority. */
public final class SaoProfessionAreaHooks {
    private static final ThreadLocal<Object> FIRE = new ThreadLocal<>();
    private static final java.util.Map<MinecraftServer, Integer> PRUNED = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    public static void beginFire(MinecraftServer server, java.util.Collection<?> shots) {
        FIRE.remove();
        if (!java.util.Objects.equals(PRUNED.get(server), server.getTickCount())) {
            // Prune before native code moves due records to a temporary list. Nested calls must retain the outer due batch.
            SaoSkillHooks.prune(server, "fire", shots); PRUNED.put(server, server.getTickCount());
        }
    }
    public static void endFire() { FIRE.remove(); }
    public static boolean fireAllowed(ServerPlayer source, Vec3 point) { return SaoSkillHooks.queuedPointAllowed(source, FIRE.get(), point); }
    public static boolean fireAllowed(ServerPlayer source) { return SaoSkillHooks.queuedOwnerAllowed(source, FIRE.get()); }
    public static Vec3 firePoint(Object record) {
        FIRE.set(record);
        if (record instanceof SaoFireShotAccess access) { return access.saodg$target(); }
        return point(record, "target");
    }
    public static void fire(ServerPlayer source, Vec3 point, double radius, float damage, int seconds, int freeze) {
        Object record = FIRE.get(); FIRE.remove();
        try {
            SkillAreaPolicy.nativeCall(source, () -> {
                SaoSkillHooks.selectQueued(source, record, point, false); SkillAreaPolicy.query(source, point, radius);
                SaoAreaHooks.invokeNative("cn.blockforge.generated.mod1cab0b39.Professions", "area", new Class<?>[] {ServerPlayer.class, Vec3.class, double.class, float.class, int.class, int.class}, source, point, radius, damage, seconds, freeze);
            });
        } finally { if (record == null) { FIRE.remove(); } else { FIRE.set(record); } }
    }
    public static void tick(ServerPlayer source, int role) {
        SkillAreaPolicy.nativeCall(source, () -> SaoAreaHooks.invokeNative("cn.blockforge.generated.mod1cab0b39.ProfessionExpansion", "tick", new Class<?>[] {ServerPlayer.class, int.class}, source, role));
    }
    public static Vec3 totemPoint(ServerPlayer source, Object record) {
        Vec3 point = record instanceof SaoTotemAccess access ? access.saodg$position() : point(record, "position");
        SaoSkillHooks.selectQueued(source, record, point, true); SkillAreaPolicy.query(source, point, 5);
        return point;
    }
    private static Vec3 point(Object record, String name) {
        try { var field = record.getClass().getDeclaredField(name); field.setAccessible(true); return (Vec3) field.get(record); }
        catch (ReflectiveOperationException | ClassCastException error) { throw new IllegalStateException("saodg.skill.native_area_unavailable", error); }
    }
    public static void stopped(MinecraftServer server) { FIRE.remove(); PRUNED.remove(server); }
    private SaoProfessionAreaHooks() {}
}
