package cn.saodg.integration.sao;

import cn.saodg.api.CompanionPort;
import cn.saodg.domain.reward.RewardPayload;
import cn.saodg.infrastructure.persistence.CompanionLease;
import cn.saodg.infrastructure.persistence.RewardCodec;
import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.*;
import java.util.function.Supplier;

/** A finite, newly created native spirit is proved by an observed begin call and a durable nonce. */
public final class SaoSpiritCompanions implements CompanionPort {
    private record Birth(WeakReference<Entity> entity, Binding binding) {}
    private final MinecraftServer server;
    private final Supplier<List<CompanionLease>> journal;
    private final Map<UUID, Birth> births = new HashMap<>();
    private final Map<UUID, Birth> endings = new HashMap<>();
    private Class<?> mount;
    private Method expire;
    private String ownerKey, untilKey;
    private boolean detected;
    public SaoSpiritCompanions(MinecraftServer server, Supplier<List<CompanionLease>> journal) {
        this.server = server; this.journal = journal;
        try {
            var loader = getClass().getClassLoader();
            mount = Class.forName("cn.blockforge.generated.mod1cab0b39.SaoMount", false, loader); detected = true;
            Class.forName("cn.blockforge.generated.mod1cab0b39.SpiritPets", false, loader);
            expire = mount.getMethod("expireSpiritPet"); mount.getMethod("beginSpiritPet", ServerPlayer.class, long.class);
            ownerKey = (String) mount.getField("TAG_PET_OWNER").get(null); untilKey = (String) mount.getField("TAG_PET_UNTIL").get(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { /* Unsupported birth/end hooks do not grant authority. */ }
    }
    @Override public String id() { return "sao:spirit_birth_v1"; }
    @Override public boolean detected() { return detected; }
    @Override public boolean available() {
        return expire != null && ownerKey != null && untilKey != null
                && SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.SaoMount").startsWith("BINARY_MATCH")
                && SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.SpiritPets").startsWith("BINARY_MATCH");
    }
    @Override public Map<String, String> diagnostics() {
        return Map.of("port", id(), "state", available() ? "DETECTED_UNVERIFIED" : detected ? "UNSUPPORTED" : "UNAVAILABLE",
                "birth-end", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.SaoMount"), "summon-guard", SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.SpiritPets"));
    }
    private void ready() { if (!available() || !server.isSameThread()) { throw new IllegalStateException("saodg.companion.adapter_unavailable"); } }
    @Override public List<Binding> entryBindings(ServerPlayer player) {
        if (detected) { ready(); } return List.of(); // Existing mounts never become disposable entry assets.
    }
    private Entity loaded(UUID id) {
        for (var world : server.getAllLevels()) { var entity = world.getEntity(id); if (entity != null) { return entity; } } return null;
    }
    private static String caps(Entity entity) {
        var serialized = entity.saveWithoutId(new CompoundTag());
        if (serialized.contains("ForgeCaps") && !serialized.contains("ForgeCaps", Tag.TAG_COMPOUND)) { throw new IllegalStateException("saodg.companion.conflict"); }
        return RewardPayload.sha256(RewardCodec.canonical(serialized.getCompound("ForgeCaps")));
    }
    private static boolean emptyAssets(Entity entity) {
        if (entity.isVehicle() || entity.isPassenger()) { return false; }
        if (entity instanceof LivingEntity living) { for (var stack : living.getAllSlots()) { if (!stack.isEmpty()) { return false; } } }
        if (!entity.getSlot(400).get().isEmpty() || !entity.getSlot(401).get().isEmpty()) { return false; }
        boolean[] empty = {true};
        entity.getCapability(ForgeCapabilities.ITEM_HANDLER).ifPresent(handler -> {
            if (handler.getSlots() > 64) { empty[0] = false; return; }
            for (int slot = 0; slot < handler.getSlots(); slot++) { if (!handler.getStackInSlot(slot).isEmpty()) { empty[0] = false; break; } }
        });
        return empty[0];
    }
    private boolean valid(Binding binding) {
        var token = binding.token();
        return id().equals(binding.port()) && token.getInt("schema") == 1 && token.hasUUID("birth") && token.contains("until", Tag.TAG_LONG)
                && token.getLong("until") >= 0 && token.getString("caps").matches("[0-9a-f]{64}");
    }
    private boolean identity(Binding binding, Entity entity) {
        if (!valid(binding) || entity == null || !mount.isInstance(entity) || !binding.entity().equals(entity.getUUID())
                || !binding.entityType().equals(String.valueOf(ForgeRegistries.ENTITY_TYPES.getKey(entity.getType())))) { return false; }
        var data = entity.getPersistentData(); var token = binding.token(); var marker = data.getCompound("saodg");
        return data.hasUUID(ownerKey) && data.getUUID(ownerKey).equals(binding.owner()) && data.contains(untilKey, Tag.TAG_LONG)
                && data.getLong(untilKey) == token.getLong("until") && marker.hasUUID("birth_nonce") && marker.getUUID("birth_nonce").equals(token.getUUID("birth"));
    }
    private Optional<Binding> known(Entity entity) {
        Birth birth = births.get(entity.getUUID());
        if (birth != null && birth.entity().get() == entity && identity(birth.binding(), entity)) { return Optional.of(birth.binding()); }
        // Journal identity can reattach a loaded body after restart, never a detached copy of its NBT.
        if (!(entity.level() instanceof ServerLevel world) || world.getServer() != server
                || !InstanceServiceDimension.isDungeon(world.dimension()) || entity.isRemoved() || world.getEntity(entity.getUUID()) != entity) { return Optional.empty(); }
        return journal.get().stream().map(lease -> lease.binding).filter(binding -> identity(binding, entity)).findFirst();
    }
    @Override public Optional<Binding> born(Entity entity, ServerPlayer owner, long duration) {
        if (!detected || mount == null || !mount.isInstance(entity)) { return Optional.empty(); }
        ready();
        var world = owner.serverLevel();
        if (entity.level() != world || owner.server != server || !InstanceServiceDimension.isDungeon(world.dimension())
                || duration < 1 || duration > 72000 || entity.tickCount != 0 || world.getEntity(entity.getUUID()) != null || !emptyAssets(entity)) { return Optional.empty(); }
        var data = entity.getPersistentData(); long expected = Math.addExact(world.getGameTime(), duration);
        if (!data.hasUUID(ownerKey) || !owner.getUUID().equals(data.getUUID(ownerKey)) || !data.contains(untilKey, Tag.TAG_LONG) || data.getLong(untilKey) != expected
                || data.contains("saodg") && !data.contains("saodg", Tag.TAG_COMPOUND)) { return Optional.empty(); }
        var marker = data.getCompound("saodg").copy(); if (marker.contains("birth_nonce")) { return Optional.empty(); }
        births.entrySet().removeIf(value -> { Entity current = value.getValue().entity().get(); return current == null || current.isRemoved(); });
        if (births.size() >= 64) { throw new IllegalStateException("saodg.companion.capacity"); }
        UUID nonce = UUID.randomUUID(); marker.putUUID("birth_nonce", nonce); marker.putInt("birth_schema", 1); data.put("saodg", marker);
        CompoundTag token = new CompoundTag(); token.putInt("schema", 1); token.putUUID("birth", nonce); token.putLong("until", expected); token.putString("caps", caps(entity));
        var type = ForgeRegistries.ENTITY_TYPES.getKey(entity.getType()); if (type == null) { return Optional.empty(); }
        Binding binding = new Binding(owner.getUUID(), entity.getUUID(), type.toString(), id(), token);
        births.put(entity.getUUID(), new Birth(new WeakReference<>(entity), binding)); return Optional.of(binding);
    }
    @Override public Optional<Binding> inspect(Entity entity) {
        if (mount == null || !mount.isInstance(entity) || !(entity.level() instanceof ServerLevel world) || world.getServer() != server) { return Optional.empty(); }
        ready(); return known(entity);
    }
    @Override public boolean matches(Binding binding, Entity entity) { ready(); return identity(binding, entity); }
    @Override public boolean allowNativeEnd(Entity entity) {
        if (mount == null || !mount.isInstance(entity)) { return true; }
        var binding = available() ? known(entity) : Optional.<Binding>empty();
        if (binding.isEmpty()) {
            // Missing provenance does not turn a real dungeon body into disposable content.
            Birth observed = births.get(entity.getUUID());
            if (observed != null && observed.entity().get() == entity) { return false; }
            return !(entity.level() instanceof ServerLevel world) || world.getServer() != server
                    || !InstanceServiceDimension.isDungeon(world.dimension()) || world.getEntity(entity.getUUID()) != entity;
        }
        if (!emptyAssets(entity) || !binding.get().token().getString("caps").equals(caps(entity))) { return false; }
        endings.put(entity.getUUID(), new Birth(new WeakReference<>(entity), binding.get())); return true;
    }
    @Override public Optional<Binding> observedEnd(Entity entity) {
        Birth end = endings.get(entity.getUUID());
        if (end == null || end.entity().get() != entity || !entity.isRemoved()) { return Optional.empty(); }
        endings.remove(entity.getUUID(), end);
        births.remove(entity.getUUID()); return Optional.of(end.binding());
    }
    private boolean ended(Binding binding) { return journal.get().stream().anyMatch(lease -> lease.binding.equals(binding) && lease.nativeEndObserved); }
    @Override public Recall recall(Binding binding) throws Exception {
        if (!available() || !valid(binding)) { return Recall.UNAVAILABLE; } ready();
        Entity entity = loaded(binding.entity()); var birth = births.get(binding.entity());
        if (entity == null && birth != null) { entity = birth.entity().get(); }
        if (entity == null || entity.isRemoved()) { return ended(binding) ? Recall.CONFIRMED : Recall.WAITING; }
        if (!identity(binding, entity) || !emptyAssets(entity) || !binding.token().getString("caps").equals(caps(entity))) { return Recall.CONFLICT; }
        expire.invoke(entity);
        return entity.isRemoved() && ended(binding) ? Recall.CONFIRMED : Recall.WAITING;
    }
    @Override public Recall missingAfterScan(Binding binding) {
        ready();
        if (!valid(binding)) { return Recall.CONFLICT; }
        Entity entity = loaded(binding.entity()); if (entity != null && !entity.isRemoved()) { return Recall.WAITING; }
        // Retire only authority. This is not a kill, an owner-file write, or permission to erase a later object.
        return ended(binding) || server.overworld().getGameTime() >= binding.token().getLong("until") ? Recall.CONFIRMED : Recall.WAITING;
    }
    @Override public Optional<BlockPos> recoveryPosition(Binding binding) { return Optional.empty(); }
}
