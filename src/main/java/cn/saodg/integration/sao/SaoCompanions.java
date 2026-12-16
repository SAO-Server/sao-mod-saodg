package cn.saodg.integration.sao;

import cn.saodg.api.CompanionPort;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.registries.ForgeRegistries;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.*;

/** Read-only ownership proof plus the native PetLedger.store operation; no owner/tag/roster rewriting. */
public final class SaoCompanions implements CompanionPort {
    private final MinecraftServer server;
    private Class<?> petClass;
    private Method getLedger, roster, record, find, owns, store;
    private String ownerKey;
    private Method beforeRecall;
    private boolean detected;
    public SaoCompanions(MinecraftServer server) {
        this.server = server;
        try {
            ClassLoader loader = getClass().getClassLoader();
            petClass = Class.forName("cn.blockforge.generated.mod1cab0b39.SaoPet", false, loader); detected = true;
            Class.forName("cn.blockforge.generated.mod1cab0b39.PetSystem", false, loader);
            Class.forName("cn.blockforge.generated.mod1cab0b39.PetSkills", false, loader);
            Class<?> ledger = Class.forName("cn.blockforge.generated.mod1cab0b39.PetLedger", false, loader);
            getLedger = ledger.getMethod("get", MinecraftServer.class); roster = ledger.getMethod("pets", UUID.class);
            record = ledger.getMethod("record", petClass); find = ledger.getMethod("find", UUID.class, UUID.class);
            owns = ledger.getMethod("ownsDeployment", petClass, CompoundTag.class); store = ledger.getMethod("store", petClass, boolean.class);
            try {
                Class<?> training = Class.forName("cn.blockforge.generated.mod1cab0b39.DungeonTraining", false, loader);
                beforeRecall = training.getMethod("beforeRecall", ServerPlayer.class);
            } catch (ClassNotFoundException legacy) {
                // Stock r234 has no training ledger.
            }
            ownerKey = (String) petClass.getField("OWNER").get(null);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) { /* Unsupported is explicitly unavailable, never an empty roster. */ }
    }
    @Override public String id() { return "sao:pet_roster_v1"; }
    @Override public boolean detected() { return detected; }
    @Override public boolean available() {
        return store != null && ownerKey != null && getLedger != null && find != null && owns != null && record != null && roster != null
                && SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.PetSystem").startsWith("BINARY_MATCH")
                && SaoHookStatus.binary("cn.blockforge.generated.mod1cab0b39.PetSkills").startsWith("BINARY_MATCH");
    }
    @Override public Map<String, String> diagnostics() {
        return Map.of("port", id(), "state", available() ? "DETECTED_UNVERIFIED" : detected ? "UNSUPPORTED" : "UNAVAILABLE", "pet-menu-guard", SaoPetAssetHooks.health(server));
    }
    @Override public boolean sameAsset(Binding first, Binding second) {
        return id().equals(first.port()) && id().equals(second.port()) && first.owner().equals(second.owner())
                && first.token().hasUUID("record") && second.token().hasUUID("record") && first.token().getUUID("record").equals(second.token().getUUID("record"));
    }
    private void ready() { if (!server.isSameThread() || !available()) { throw new IllegalStateException("saodg.companion.adapter_unavailable"); } }
    private Object ledger() throws Exception { ready(); return getLedger.invoke(null, server); }
    private Entity loaded(UUID id) {
        for (var level : server.getAllLevels()) { Entity entity = level.getEntity(id); if (entity != null) { return entity; } } return null;
    }
    @Override public List<Binding> entryBindings(ServerPlayer player) throws Exception {
        if (!detected) { return List.of(); }
        Object ledger = ledger(); List<Binding> bindings = new ArrayList<>();
        for (Tag value : (net.minecraft.nbt.ListTag) roster.invoke(ledger, player.getUUID())) {
            if (!(value instanceof CompoundTag row) || !row.contains("Deployed", Tag.TAG_BYTE)) { throw new IOException("unknown native pet record shape"); }
            if (!row.getBoolean("Deployed")) { continue; }
            if (!row.hasUUID("Entity")) { throw new IOException("saodg.companion.deployment_unavailable"); }
            Entity entity = loaded(row.getUUID("Entity"));
            Optional<Binding> binding = entity == null ? Optional.empty() : inspect(entity);
            if (binding.isEmpty() || !binding.get().owner().equals(player.getUUID())) { throw new IOException("saodg.companion.deployment_unavailable"); }
            bindings.add(binding.get()); if (bindings.size() > 32) { throw new IOException("saodg.companion.capacity"); }
        }
        // Both early and normal admission call this before removing any pet from the world.
        if (beforeRecall != null) { beforeRecall.invoke(null, player); }
        return List.copyOf(bindings);
    }
    @Override public Optional<Binding> inspect(Entity entity) throws Exception {
        if (!(entity.level() instanceof net.minecraft.server.level.ServerLevel level) || level.getServer() != server) { return Optional.empty(); }
        if (!detected || petClass == null || !petClass.isInstance(entity)) { return Optional.empty(); }
        Object ledger = ledger(); Object value = record.invoke(ledger, entity);
        if (!(value instanceof CompoundTag row) || !(boolean) owns.invoke(ledger, entity, row)) { return Optional.empty(); }
        var data = entity.getPersistentData();
        if (!data.hasUUID(ownerKey) || !row.hasUUID("Id") || !row.hasUUID("Deployment") || !row.hasUUID("Entity") || !row.getUUID("Entity").equals(entity.getUUID())) { return Optional.empty(); }
        var type = ForgeRegistries.ENTITY_TYPES.getKey(entity.getType()); if (type == null) { return Optional.empty(); }
        CompoundTag token = new CompoundTag(); token.putInt("schema", 1); token.putUUID("record", row.getUUID("Id")); token.putUUID("deployment", row.getUUID("Deployment"));
        return Optional.of(new Binding(data.getUUID(ownerKey), entity.getUUID(), type.toString(), id(), token));
    }
    @Override public boolean matches(Binding binding, Entity entity) throws Exception {
        if (!id().equals(binding.port()) || entity == null || !binding.entity().equals(entity.getUUID())) { return false; }
        return inspect(entity).filter(binding::equals).isPresent();
    }
    private CompoundTag row(Binding binding, Object ledger) throws Exception {
        CompoundTag token = binding.token();
        if (!id().equals(binding.port()) || token.getInt("schema") != 1 || !token.hasUUID("record") || !token.hasUUID("deployment")) { throw new IOException("unsupported companion owner token"); }
        Object value = find.invoke(ledger, binding.owner(), token.getUUID("record"));
        if (!(value instanceof CompoundTag row) || !row.hasUUID("Id") || !row.getUUID("Id").equals(token.getUUID("record")) || !row.contains("Deployed", Tag.TAG_BYTE)) {
            throw new IOException("native pet record disappeared; refusing reconstruction");
        }
        return row;
    }
    @Override public Recall recall(Binding binding) throws Exception {
        if (!available() || !id().equals(binding.port())) { return Recall.UNAVAILABLE; }
        Object ledger = ledger(); CompoundTag row = row(binding, ledger); Entity entity = loaded(binding.entity());
        if (row.getBoolean("Deployed")) {
            if (!row.hasUUID("Deployment") || !row.hasUUID("Entity")) { return Recall.CONFLICT; }
            if (!row.getUUID("Deployment").equals(binding.token().getUUID("deployment")) || !row.getUUID("Entity").equals(binding.entity())) {
                // A later native deployment supersedes this lease. Never remove the old object as "stale" ourselves.
                if (entity != null && !entity.isRemoved()) { return Recall.CONFLICT; }
                confirmSave((SavedData) ledger); return Recall.CONFIRMED;
            }
            if (entity == null) { return Recall.WAITING; }
            if (entity.isPassenger() || entity.isVehicle() || !matches(binding, entity)) { return Recall.CONFLICT; }
            store.invoke(ledger, entity, !entity.isAlive());
            if (!entity.isRemoved() || row.getBoolean("Deployed")) { return Recall.CONFLICT; }
        } else if (entity != null && !entity.isRemoved()) { return Recall.CONFLICT; }
        confirmSave((SavedData) ledger); return Recall.CONFIRMED;
    }
    private void confirmSave(SavedData ledger) throws IOException {
        CompoundTag expected = ledger.save(new CompoundTag()); ledger.setDirty(); server.overworld().getDataStorage().save();
        var path = server.getWorldPath(LevelResource.ROOT).resolve("data/sao_pet_roster.dat");
        if (!Files.isRegularFile(path) || Files.size(path) > 32L * 1024 * 1024) { throw new IOException("saodg.companion.save_unconfirmed"); }
        CompoundTag disk = AtomicNbtStore.decode(Files.readAllBytes(path));
        if (!disk.contains("data", Tag.TAG_COMPOUND) || !expected.equals(disk.getCompound("data"))) { throw new IOException("saodg.companion.save_unconfirmed"); }
    }
    @Override public Optional<BlockPos> recoveryPosition(Binding binding) throws Exception {
        CompoundTag row = row(binding, ledger());
        if (!row.getBoolean("Deployed") || !row.hasUUID("Deployment") || !row.getUUID("Deployment").equals(binding.token().getUUID("deployment"))
                || !row.hasUUID("Entity") || !row.getUUID("Entity").equals(binding.entity())) { return Optional.empty(); }
        if (!InstanceServiceDimension.isDungeonId(net.minecraft.resources.ResourceLocation.tryParse(row.getString("LastDim")))
                && !InstanceServiceDimension.isDungeonId(net.minecraft.resources.ResourceLocation.tryParse(row.getString("Dimension")))) { return Optional.empty(); }
        for (String key : List.of("LastX", "LastY", "LastZ")) { if (!row.contains(key, Tag.TAG_ANY_NUMERIC) || !Double.isFinite(row.getDouble(key))) { return Optional.empty(); } }
        return Optional.of(BlockPos.containing(row.getDouble("LastX"), row.getDouble("LastY"), row.getDouble("LastZ")));
    }
}
