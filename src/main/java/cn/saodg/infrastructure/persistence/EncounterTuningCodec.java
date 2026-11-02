package cn.saodg.infrastructure.persistence;

import cn.saodg.domain.encounter.EncounterTuning;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

public final class EncounterTuningCodec {
    public static CompoundTag save(EncounterTuning tuning) {
        var tag = new CompoundTag(); tag.putInt("version", 3);
        tag.putString("type", tuning.enemyType()); tag.putInt("count", tuning.enemyCount());
        tag.putDouble("health", tuning.healthMultiplier()); tag.putDouble("attack", tuning.attackMultiplier());
        tag.putBoolean("support", tuning.supportMobs());
        var placement = new CompoundTag();
        placement.putDouble("spacing", tuning.placement().bodySpacing());
        placement.putDouble("avoid_players", tuning.placement().avoidPlayersRadius());
        placement.putBoolean("high_ground", tuning.placement().rangedHighGround());
        tag.put("placement", placement);
        tag.putString("profile", cn.saodg.infrastructure.content.EncounterProfiles.encode(tuning.profile())); return tag;
    }
    public static EncounterTuning load(CompoundTag tag) {
        if ((tag.getInt("version") < 1 || tag.getInt("version") > 3) || !tag.contains("type", Tag.TAG_STRING) || !tag.contains("count", Tag.TAG_INT)
                || !tag.contains("health", Tag.TAG_DOUBLE) || !tag.contains("attack", Tag.TAG_DOUBLE)
                || !tag.contains("support", Tag.TAG_BYTE) || tag.getByte("support") < 0 || tag.getByte("support") > 1) { throw new IllegalArgumentException("invalid encounter tuning snapshot"); }
        if (tag.getInt("version") >= 2 && (!tag.contains("profile", Tag.TAG_STRING) || tag.getString("profile").length() > 262144)) {
            throw new IllegalArgumentException("invalid encounter profile snapshot");
        }
        var placement = cn.saodg.domain.encounter.SpawnPlacementPolicy.LEGACY;
        if (tag.getInt("version") == 3) {
            var value = tag.getCompound("placement");
            if (!tag.contains("placement", Tag.TAG_COMPOUND) || !value.contains("spacing", Tag.TAG_DOUBLE)
                    || !value.contains("avoid_players", Tag.TAG_DOUBLE) || !value.contains("high_ground", Tag.TAG_BYTE)
                    || value.getByte("high_ground") < 0 || value.getByte("high_ground") > 1) {
                throw new IllegalArgumentException("invalid spawn placement snapshot");
            }
            placement = new cn.saodg.domain.encounter.SpawnPlacementPolicy(value.getDouble("spacing"), value.getDouble("avoid_players"), value.getBoolean("high_ground"));
        }
        return new EncounterTuning(tag.getString("type"), tag.getInt("count"), tag.getDouble("health"), tag.getDouble("attack"), tag.getBoolean("support"), tag.getInt("version") == 1 ? cn.saodg.domain.encounter.EncounterProfile.LEGACY
                : cn.saodg.infrastructure.content.EncounterProfiles.parse(tag.getString("profile")), placement);
    }
    private EncounterTuningCodec() {}
}
