package cn.saodg.integration.tacz;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Native API instances are short lived; their operation's origin must survive across replacement APIs. */
public final class TaczOrigins {
    private record Origin(WeakReference<LivingEntity> actor, WeakReference<ItemStack> weapon,
                          WeakReference<MinecraftServer> server, String dimension, java.util.UUID run) {}
    private record Operation(long timestamp, Origin origin) {}
    private static final Origin BLOCKED = new Origin(new WeakReference<>(null), new WeakReference<>(null), new WeakReference<>(null), "", null);
    private static final WeakIdentityMap<Map<String, Operation>> HOLDERS = new WeakIdentityMap<>();
    private static final WeakIdentityMap<Origin> APIS = new WeakIdentityMap<>();
    private static final WeakIdentityMap<Origin> ACCESSORS = new WeakIdentityMap<>();
    private static final Map<MinecraftServer, Boolean> CLOSED = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static final ThreadLocal<java.util.Deque<Origin>> TASKS = ThreadLocal.withInitial(java.util.ArrayDeque::new);
    public static boolean sessionOpen(MinecraftServer server) { return !CLOSED.containsKey(server); }

    /** Records use value equality and mutable NBT hashes; weak identity keys are required here. */
    private static final class Key extends WeakReference<Object> {
        private final int hash;
        Key(Object value, ReferenceQueue<Object> queue) { super(value, queue); hash = System.identityHashCode(value); }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object other) { return this == other || other instanceof Key key && get() != null && get() == key.get(); }
    }
    private static final class WeakIdentityMap<V> {
        private final Map<Key, V> values = new HashMap<>();
        private final ReferenceQueue<Object> queue = new ReferenceQueue<>();
        private void drain() { Key key; while ((key = (Key) queue.poll()) != null) { values.remove(key); } }
        synchronized V get(Object key) { drain(); return values.get(new Key(key, null)); }
        synchronized void put(Object key, V value) {
            drain(); if (values.size() >= 65536 && !values.containsKey(new Key(key, null))) { throw new IllegalStateException("saodg.tacz.origin_capacity"); }
            values.put(new Key(key, queue), value);
        }
        synchronized void removeIf(Predicate<V> predicate) { drain(); values.entrySet().removeIf(entry -> predicate.test(entry.getValue())); }
    }
    private static Origin capture(LivingEntity actor, ItemStack weapon) {
        if (actor == null || weapon == null) { return BLOCKED; }
        var parent = TASKS.get().peek(); if (parent != null) { return allowed(parent, actor, weapon) ? parent : BLOCKED; }
        if (!(actor.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return BLOCKED; }
        if (actor instanceof ServerPlayer player && player.server.getPlayerList().getPlayer(player.getUUID()) != player) { return BLOCKED; }
        if (!TaczHooks.mutable(actor) || TaczHooks.scoped(actor) && !SaodgApi.canCast(actor)) { return BLOCKED; }
        return new Origin(new WeakReference<>(actor), new WeakReference<>(weapon), new WeakReference<>(level.getServer()), level.dimension().location().toString(), SaodgApi.runId(actor));
    }
    private static boolean snapshotMatches(Origin origin, LivingEntity actor, ItemStack weapon) {
        if (actor == null || weapon == null || origin == null || origin == BLOCKED || origin.actor().get() != actor || origin.weapon().get() != weapon
                || !(actor.level() instanceof ServerLevel level) || level.getServer() != origin.server().get() || !level.getServer().isSameThread()
                || !origin.dimension().equals(level.dimension().location().toString()) || !Objects.equals(origin.run(), SaodgApi.runId(actor))
                || actor.getMainHandItem() != weapon && actor.getOffhandItem() != weapon) { return false; }
        if (actor instanceof ServerPlayer player && player.server.getPlayerList().getPlayer(player.getUUID()) != player) { return false; }
        return true;
    }
    public static boolean taskOwns(LivingEntity actor) {
        var parent = TASKS.get().peek(); return parent == null || snapshotMatches(parent, actor, parent.weapon().get());
    }
    private static boolean allowed(Origin origin, LivingEntity actor, ItemStack weapon) {
        if (!snapshotMatches(origin, actor, weapon) || !TaczHooks.mutable(actor)) { return false; }
        if (origin.run() == null) { return !TaczHooks.scoped(actor); }
        var service = InstanceService.find(origin.server().get()); var run = service == null ? null : service.run(origin.run());
        return run != null && service.healthy() && service.encounters().legalPosition(run, actor);
    }
    /** Called at the exact native setDataHolder invocation, before any Lua/default operation executes. */
    public static void attach(Object api, Object holder, String family, boolean start) {
        try {
            var actor = (LivingEntity) api.getClass().getMethod("getShooter").invoke(api);
            var weapon = (ItemStack) api.getClass().getMethod("getItemStack").invoke(api);
            Origin origin;
            if (!holder.getClass().getName().equals("com.tacz.guns.entity.shooter.ShooterDataHolder") || !TaczMixinPlugin.matches(holder.getClass().getName())) { origin = BLOCKED; }
            else if (family.equals("reload") || family.equals("bolt")) {
                long timestamp = holder.getClass().getField(family.equals("reload") ? "reloadTimestamp" : "boltTimestamp").getLong(holder);
                var operations = HOLDERS.get(holder); if (operations == null) { operations = new HashMap<>(); HOLDERS.put(holder, operations); }
                var previous = operations.get(family);
                if (previous != null && previous.timestamp() == timestamp) { origin = previous.origin(); }
                else if (start) { origin = capture(actor, weapon); operations.put(family, new Operation(timestamp, origin)); }
                else { origin = TaczHooks.scoped(actor) || previous != null ? BLOCKED : capture(actor, weapon); }
            } else { origin = capture(actor, weapon); }
            Origin previous = APIS.get(api); APIS.put(api, previous == null ? origin : previous);
            // Forward the original setter. No third-party class appears in the core's method signatures.
            api.getClass().getMethod("setDataHolder", holder.getClass()).invoke(api, holder);
        } catch (ReflectiveOperationException | ClassCastException error) { APIS.put(api, BLOCKED); throw new IllegalStateException("saodg.tacz.origin_unavailable", error); }
    }
    public static boolean mutableApi(Object api, LivingEntity actor, ItemStack weapon) {
        var origin = APIS.get(api);
        return origin == null ? !TaczHooks.scoped(actor) && TaczHooks.mutable(actor) : allowed(origin, actor, weapon);
    }
    public static BooleanSupplier task(Object api, BooleanSupplier nativeAction, LivingEntity actor, ItemStack weapon, boolean shooting) {
        var existing = APIS.get(api); var origin = existing == null ? capture(actor, weapon) : existing;
        return () -> {
            if (!allowed(origin, actor, weapon) || shooting && !TaczHooks.mayShoot(actor, weapon)) { return false; }
            var tasks = TASKS.get(); tasks.push(origin);
            try { return nativeAction.getAsBoolean(); } finally { tasks.pop(); if (tasks.isEmpty()) { TASKS.remove(); } }
        };
    }
    public static void bindAccessor(Object api, Object accessor, LivingEntity actor, ItemStack weapon) {
        if (accessor == null) { return; }
        var origin = APIS.get(api); if (origin == null) { origin = TaczHooks.scoped(actor) ? BLOCKED : capture(actor, weapon); }
        if (ACCESSORS.get(accessor) == null) { ACCESSORS.put(accessor, origin); }
    }
    public static void childAccessor(Object parent, Object child) {
        if (child == null) { return; } var origin = ACCESSORS.get(parent);
        if (origin != null && ACCESSORS.get(child) == null) { ACCESSORS.put(child, origin); }
    }
    public static boolean mutableAccessor(Object accessor) {
        var origin = ACCESSORS.get(accessor); if (origin == null) { return true; }
        var actor = origin.actor().get(); var weapon = origin.weapon().get();
        return actor != null && weapon != null && allowed(origin, actor, weapon);
    }
    public static boolean selfDamage(Object accessor, LivingEntity target) {
        var origin = ACCESSORS.get(accessor);
        if (origin == null) { return !TaczHooks.scoped(target) && TaczHooks.mutable(target); }
        return origin.actor().get() == target && mutableAccessor(accessor) && SaodgApi.canCast(target);
    }
    public static void stopped(MinecraftServer server) {
        CLOSED.put(server, true);
        // Retained native Lua userdata must retain its denied origin; weak keys release it when the native holder does.
        HOLDERS.removeIf(operations -> operations.values().stream().anyMatch(operation -> operation.origin().server().get() == server || operation.origin().server().get() == null));
    }
    private TaczOrigins() {}
}
