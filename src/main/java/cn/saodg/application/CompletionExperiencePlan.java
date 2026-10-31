package cn.saodg.application;

import cn.saodg.domain.reward.CompletionExperience;
import cn.saodg.infrastructure.persistence.NativeExperienceRecord;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/** The durable certified result owns the obligation, even if the XP journal has not been written yet. */
public final class CompletionExperiencePlan {
    public static void stamp(CompoundTag result, String owner) {
        result.putInt("completion_xp_version", 1);
        result.putString("completion_xp_owner", owner);
        result.putInt("completion_xp_amount", CompletionExperience.amount(result.getString("difficulty"), result.getInt("score")));
    }

    public static List<NativeExperienceRecord> read(CompoundTag result) throws IOException {
        if (!result.contains("completion_xp_version")) { return List.of(); }
        if (!result.contains("completion_xp_version", Tag.TAG_INT) || result.getInt("completion_xp_version") != 1
                || !result.contains("completion_xp_owner", Tag.TAG_STRING) || !result.contains("completion_xp_amount", Tag.TAG_INT)
                || !result.contains("score", Tag.TAG_INT) || !result.contains("rewards_enabled", Tag.TAG_BYTE) || result.getByte("rewards_enabled") != 1
                || !result.getString("reward_status").equals("OFFERS_PREPARED")) {
            throw new IOException("invalid completion XP certificate");
        }
        var completion = ProgressionService.parse(result);
        final int amount;
        try { amount = CompletionExperience.amount(result.getString("difficulty"), result.getInt("score")); }
        catch (IllegalArgumentException error) { throw new IOException("invalid completion XP policy", error); }
        if (amount != result.getInt("completion_xp_amount")) { throw new IOException("completion XP amount mismatch"); }
        try {
            return completion.eligible().stream().sorted().map(player -> {
                UUID id = identity(completion.run(), player, "award");
                return new NativeExperienceRecord(id, identity(completion.run(), player, "commit"), completion.run(), id, completion.run(), player,
                        amount, CompletionExperience.TYPE, result.getString("completion_xp_owner"), "saodg.native_xp.completion");
            }).toList();
        } catch (IllegalArgumentException error) { throw new IOException("invalid completion XP owner", error); }
    }

    private static UUID identity(UUID run, UUID player, String part) {
        return UUID.nameUUIDFromBytes(("saodg:completion_xp:v1|" + run + "|" + player + "|" + part).getBytes(StandardCharsets.UTF_8));
    }

    private CompletionExperiencePlan() {}
}
