package cn.saodg.integration;

import cn.saodg.domain.encounter.NativeEncounterIds;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.registries.ForgeRegistries;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Optional pack adapters. Only audited registry IDs and exact runtime classes participate. */
public final class NativeEncounterEntities {
    private static final String SAO = "cn.blockforge.generated.mod1cab0b39.SaoMonster";
    private static final String CATA = "com.github.L_Ender.cataclysm.entity.InternalAnimationMonster.";
    private static final String MISSILE = "com.github.L_Ender.cataclysm.entity.projectile.Wither_Homing_Missile_Entity";
    private static final Map<String, String> HASHES = Map.of(
            cn.saodg.integration.sao.SaoEventsBinary.CLASS_NAME, cn.saodg.integration.sao.SaoEventsBinary.LEGACY_SHA256,
            SAO, "5b0356fc643c342560027431d94b32385ad18ba633bfd89a982beace18ee63cb",
            CATA + "Draugar.Draugr_Entity", "23089b548ed8fe17958aee7dd114b6cef8adb6f89ce93627e4258e521d017193",
            CATA + "Draugar.Royal_Draugr_Entity", "e115232bef60780bc38204ed165eed1e9de0d5f80f414f7cc5aa83ade47fc233",
            CATA + "The_Prowler_Entity", "c69f4d87d778a8a18168c0c1430277ce1edd0400c48628648e4b33d4431b79a1",
            MISSILE, "3623354335731ab30680d436de53edc083626920f48211ae23eaf3a6b42bdf1e");
    private static final Map<String, Boolean> VERIFIED = new ConcurrentHashMap<>();
    public static boolean packPresent() {
        return net.minecraftforge.fml.ModList.get().isLoaded("mod_1cab0b39") && net.minecraftforge.fml.ModList.get().isLoaded("cataclysm");
    }
    private static String expectedClass(String id) {
        if (id.startsWith("mod_1cab0b39:") && NativeEncounterIds.approved(id)) { return SAO; }
        return switch (id) {
            case "cataclysm:draugr" -> CATA + "Draugar.Draugr_Entity";
            case "cataclysm:royal_draugr" -> CATA + "Draugar.Royal_Draugr_Entity";
            case "cataclysm:the_prowler" -> CATA + "The_Prowler_Entity";
            default -> "";
        };
    }
    private static boolean verified(String name) {
        if (!HASHES.containsKey(name)) { return false; }
        return VERIFIED.computeIfAbsent(name, key -> {
            try (var input = NativeEncounterEntities.class.getClassLoader().getResourceAsStream(key.replace('.', '/') + ".class")) {
                if (input == null) { return false; }
                byte[] bytes = input.readNBytes(2 * 1024 * 1024 + 1);
                if (bytes.length > 2 * 1024 * 1024) { return false; }
                String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
                return cn.saodg.integration.sao.SaoEventsBinary.CLASS_NAME.equals(key)
                        ? cn.saodg.integration.sao.SaoEventsBinary.supported(digest) : HASHES.get(key).equals(digest);
            } catch (Exception unavailable) {
                cn.saodg.bootstrap.Saodg.LOGGER.debug("SAODG native encounter binary check failed for {}", key, unavailable);
                return false;
            }
        });
    }
    public static boolean available() {
        return packPresent() && verified("cn.blockforge.generated.mod1cab0b39.SaoEvents") && java.util.stream.Stream.concat(NativeEncounterIds.ORDINARY.stream(), NativeEncounterIds.MINIBOSSES.stream())
                .allMatch(NativeEncounterEntities::registered) && registered(NativeEncounterIds.FINAL_BOSS) && verified(MISSILE);
    }
    private static boolean registered(String id) {
        return ForgeRegistries.ENTITY_TYPES.containsKey(new ResourceLocation(id)) && verified(expectedClass(id));
    }
    public static boolean matches(Entity entity) {
        if (!(entity instanceof Mob)) { return false; }
        String id = String.valueOf(ForgeRegistries.ENTITY_TYPES.getKey(entity.getType()));
        String expected = expectedClass(id);
        return !expected.isEmpty() && entity.getClass().getName().equals(expected) && verified(expected);
    }
    public static Mob create(ServerLevel world, String id) {
        if (!registered(id)) { throw new IllegalStateException("saodg.native_mobs.unavailable"); }
        var type = ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation(id)); var entity = type.create(world);
        if (!matches(entity)) { if (entity != null) { entity.discard(); } throw new IllegalStateException("saodg.native_mobs.unavailable"); }
        return (Mob) entity;
    }
    public static boolean missile(Entity entity) { return entity != null && entity.getClass().getName().equals(MISSILE) && verified(MISSILE); }
    public static boolean disposableLegacyArrow(cn.saodg.infrastructure.persistence.RunRecord run, Entity entity) {
        if (!run.nativeEntities || entity.getClass() != net.minecraft.world.entity.projectile.Arrow.class
                || entity.getType() != net.minecraft.world.entity.EntityType.ARROW || entity.isVehicle() || entity.isPassenger()
                || !(entity.level() instanceof ServerLevel level) || level.getEntity(entity.getUUID()) != entity) { return false; }
        var owners = run.managed.values().stream().filter(e -> NativeEncounterIds.approved(e.entityType()))
                .map(cn.saodg.infrastructure.persistence.RunRecord.ManagedEntity::id).collect(java.util.stream.Collectors.toSet());
        return legacyArrowData(entity.saveWithoutId(new net.minecraft.nbt.CompoundTag()), owners);
    }
    /** Recovery only: no pickup value, player owner, opaque capabilities or inventory payload. */
    public static boolean legacyArrowData(net.minecraft.nbt.CompoundTag tag, java.util.Set<java.util.UUID> owners) {
        if (!tag.hasUUID("Owner") || !owners.contains(tag.getUUID("Owner")) || !tag.contains("pickup", net.minecraft.nbt.Tag.TAG_BYTE)
                || tag.getByte("pickup") != 0 || tag.contains("item") || tag.contains("Item") || tag.contains("Inventory")) { return false; }
        if (tag.contains("ForgeData")) {
            if (!tag.contains("ForgeData", net.minecraft.nbt.Tag.TAG_COMPOUND)) { return false; }
            var data = tag.getCompound("ForgeData");
            if (!data.isEmpty() && (!data.getAllKeys().equals(java.util.Set.of("attributeslib.arrow.done"))
                    || !data.contains("attributeslib.arrow.done", net.minecraft.nbt.Tag.TAG_BYTE) || data.getByte("attributeslib.arrow.done") != 1)) { return false; }
        }
        if (tag.contains("ForgeCaps")) {
            if (!tag.contains("ForgeCaps", net.minecraft.nbt.Tag.TAG_COMPOUND)) { return false; }
            var caps = tag.getCompound("ForgeCaps");
            if (!caps.isEmpty()) {
                if (!caps.getAllKeys().equals(java.util.Set.of("aether:phoenix_arrow")) || !caps.contains("aether:phoenix_arrow", net.minecraft.nbt.Tag.TAG_COMPOUND)) { return false; }
                var phoenix = caps.getCompound("aether:phoenix_arrow");
                if (!phoenix.getAllKeys().equals(java.util.Set.of("FireTime", "PhoenixArrow"))
                        || !phoenix.contains("FireTime", net.minecraft.nbt.Tag.TAG_INT) || phoenix.getInt("FireTime") != 0
                        || !phoenix.contains("PhoenixArrow", net.minecraft.nbt.Tag.TAG_BYTE) || phoenix.getByte("PhoenixArrow") != 0) { return false; }
            }
        }
        return !tag.contains("BalmData") || tag.contains("BalmData", net.minecraft.nbt.Tag.TAG_COMPOUND) && tag.getCompound("BalmData").isEmpty();
    }
    public static String equipmentHash(net.minecraft.world.entity.LivingEntity entity) {
        var items = new net.minecraft.nbt.ListTag();
        for (var stack : entity.getAllSlots()) { items.add(stack.save(new net.minecraft.nbt.CompoundTag())); }
        var tag = new net.minecraft.nbt.CompoundTag(); tag.put("equipment", items);
        return cn.saodg.domain.reward.RewardPayload.sha256(cn.saodg.infrastructure.persistence.RewardCodec.canonical(tag));
    }
    public static boolean matchesBirthEquipment(net.minecraft.world.entity.LivingEntity entity, String expected) {
        var items = new net.minecraft.nbt.ListTag();
        for (var stack : entity.getAllSlots()) { items.add(stack.save(new net.minecraft.nbt.CompoundTag())); }
        return matchesSavedEquipment(items, expected);
    }
    /** Only bare AIR slots may change Count across ItemStack.EMPTY serialization/reload. */
    public static boolean matchesSavedEquipment(net.minecraft.nbt.ListTag equipment, String expected) {
        if (expected == null || !expected.matches("[0-9a-f]{64}")) { return false; }
        var tag = new net.minecraft.nbt.CompoundTag(); tag.put("equipment", equipment.copy());
        if (expected.equals(cn.saodg.domain.reward.RewardPayload.sha256(cn.saodg.infrastructure.persistence.RewardCodec.canonical(tag)))) { return true; }
        var legacy = equipment.copy(); boolean changed = false;
        for (var value : legacy) {
            if (value instanceof net.minecraft.nbt.CompoundTag item && item.getAllKeys().equals(java.util.Set.of("Count", "id"))
                    && item.contains("Count", net.minecraft.nbt.Tag.TAG_BYTE) && item.getByte("Count") == 0
                    && item.getString("id").equals("minecraft:air")) {
                item.putByte("Count", (byte) 1); changed = true;
            }
        }
        if (!changed) { return false; }
        tag.put("equipment", legacy);
        return expected.equals(cn.saodg.domain.reward.RewardPayload.sha256(cn.saodg.infrastructure.persistence.RewardCodec.canonical(tag)));
    }
    private NativeEncounterEntities() {}
}
