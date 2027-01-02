package cn.saodg.integration.sao;

import cn.saodg.api.PointsExperiencePort;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

/** Exact sao-points 0.75.2 API; conversion, level caps and reward receipts remain native. */
public final class SaoPointsExperiencePort implements PointsExperiencePort {
    private static final String PREFIX = "local.sao.points.";
    private static final Map<String, String> HASHES = Map.of(
            "PointsOrb", "9f7db222f7e3e9d663847a7f2c0018991c4d1df84d23a41ddfbf27241683c0a6",
            "PointsData", "0e9702e4316fceb552fd517a8d97dd2a421a4fae1fb05582d9275b7b2acb7f6f",
            "PointsCore", "3164d1d41b6fbeaea9ffcdd303277ecbb57a4e82052f17405dd57c63942174df",
            "PointsConfig", "89db70f2dc7ca1bd81e866be6f1a7c2298578b00a89ad725a020e8bdba015ca3");
    // OATH Combat uses the same UUID receipt ring, with thirds carried in the native profile.
    static boolean supportsClass(String name, String hash) {
        return hash != null && (hash.equals(HASHES.get(name))
                || "PointsData".equals(name) && hash.equals("17e898e24bffa0d0f5bed1c8f027993151329d882aa80fef50dbe2a373801e7a"));
    }

    private final boolean available = verify();
    private static boolean verify() {
        try {
            for (var entry : HASHES.entrySet()) {
                try (var input = SaoPointsExperiencePort.class.getClassLoader().getResourceAsStream((PREFIX + entry.getKey()).replace('.', '/') + ".class")) {
                    if (input == null) { return false; }
                    byte[] bytes = input.readNBytes(2 * 1024 * 1024 + 1);
                    if (bytes.length > 2 * 1024 * 1024 || !supportsClass(entry.getKey(), HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)))) { return false; }
                }
            }
            return true;
        } catch (Exception error) {
            cn.saodg.bootstrap.Saodg.LOGGER.debug("SAODG points experience owner binary verification failed", error);
            return false;
        }
    }
    public boolean available() { return available; }
    public Source source(Entity entity) {
        if (!available || !entity.getClass().getName().equals(PREFIX + "PointsOrb")
                || !"sao:points_experience".equals(String.valueOf(net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(entity.getType())))
                || entity.isPassenger() || entity.isVehicle()) { return null; }
        var tag = entity.saveWithoutId(new CompoundTag());
        if (!tag.hasUUID("Owner") || !tag.contains("Points", Tag.TAG_INT) || tag.getInt("Points") < 1
                || !safeAttachments(tag)) { return null; }
        return new Source(tag.getUUID("Owner"), tag.getInt("Points"));
    }
    /** Only the inert attachment shapes seen on OATH native points orbs may pass. */
    static boolean safeAttachments(CompoundTag tag) {
        if (tag.contains("ForgeData") && !tag.contains("ForgeData", Tag.TAG_COMPOUND)
                || tag.contains("ForgeCaps") && !tag.contains("ForgeCaps", Tag.TAG_COMPOUND)) return false;
        var data = tag.getCompound("ForgeData");
        if (!data.isEmpty() && (data.size() != 1 || !data.contains("despawn_timer", Tag.TAG_INT)
                || data.getInt("despawn_timer") < 0)) return false;
        var caps = tag.getCompound("ForgeCaps");
        for (String key : caps.getAllKeys()) {
            if (!caps.contains(key, Tag.TAG_COMPOUND)) return false;
            var value = caps.getCompound(key);
            if (key.equals("neobackports:test_attachment") && value.isEmpty()) continue;
            if (key.equals("structure_gel:gel_entity") && value.size() == 1
                    && value.getString("portal").equals("structure_gel:empty")) continue;
            return false;
        }
        return true;
    }

    private static CompoundTag checked(CompoundTag forgeData) {
        if (!forgeData.contains("sao_points", Tag.TAG_COMPOUND)) { throw new IllegalStateException("saodg.points.profile_pending"); }
        return forgeData.getCompound("sao_points").copy();
    }
    public CompoundTag profile(ServerPlayer player) { return checked(player.getPersistentData()); }
    public CompoundTag profileFromSave(CompoundTag save) { return checked(save.getCompound("ForgeData")); }
    public boolean eligible(ServerPlayer player) {
        return available && Boolean.TRUE.equals(SaoAreaHooks.invokeNative(PREFIX + "PointsCore", "usable", new Class<?>[]{Player.class}, player));
    }
    public boolean full(ServerPlayer player) {
        return available && Boolean.TRUE.equals(SaoAreaHooks.invokeNative(PREFIX + "PointsData", "full", new Class<?>[]{Player.class}, player));
    }
    public boolean award(ServerPlayer player, int amount, UUID source) {
        if (!available) { return false; }
        return Boolean.TRUE.equals(SaoAreaHooks.invokeNative(PREFIX + "PointsData", "awardReward",
                new Class<?>[]{ServerPlayer.class, int.class, UUID.class}, player, amount, source));
    }
}
