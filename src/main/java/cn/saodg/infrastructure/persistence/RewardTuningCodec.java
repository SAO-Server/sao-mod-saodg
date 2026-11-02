package cn.saodg.infrastructure.persistence;

import cn.saodg.domain.reward.RewardTuning;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

public final class RewardTuningCodec {
    private RewardTuningCodec() {}
    public static CompoundTag save(RewardTuning tuning) {
        var tag = new CompoundTag(); tag.putInt("version", 1);
        tag.putInt("trial", tuning.trialMaximum()); tag.putInt("standard", tuning.standardMaximum());
        tag.putInt("extreme", tuning.extremeMaximum()); tag.putInt("elite", tuning.eliteMaximum()); tag.putInt("circuit", tuning.circuitBonus()); tag.putInt("math", tuning.mathBonus());
        return tag;
    }
    public static RewardTuning load(CompoundTag tag) {
        for (String key : new String[] {"version", "trial", "standard", "elite", "circuit", "math"}) {
            if (!tag.contains(key, Tag.TAG_INT)) { throw new IllegalArgumentException("invalid reward tuning tag"); }
        }
        if (tag.contains("extreme") && !tag.contains("extreme", Tag.TAG_INT)) { throw new IllegalArgumentException("invalid extreme reward tuning"); }
        if (tag.getInt("version") != 1) { throw new IllegalArgumentException("unknown reward tuning version"); }
        return new RewardTuning(tag.getInt("trial"), tag.getInt("standard"), tag.getInt("elite"), tag.getInt("circuit"), tag.getInt("math"), tag.contains("extreme", Tag.TAG_INT) ? tag.getInt("extreme") : 640);
    }
}
