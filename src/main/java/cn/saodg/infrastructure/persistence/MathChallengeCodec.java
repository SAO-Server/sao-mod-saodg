package cn.saodg.infrastructure.persistence;

import cn.saodg.domain.puzzle.MathChallenge;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

public final class MathChallengeCodec {
    private MathChallengeCodec() {}
    public static CompoundTag save(MathChallenge challenge) {
        var state = challenge.state(); var tag = new CompoundTag();
        tag.putInt("version", MathChallenge.VERSION); tag.putLong("seed", state.seed()); tag.putInt("question", state.question());
        tag.putLong("revision", state.revision()); tag.putBoolean("bonus_started", state.bonusStarted());
        tag.putBoolean("skipped", state.skipped()); tag.putInt("bonus_mask", state.bonusMask());
        return tag;
    }
    public static MathChallenge load(CompoundTag tag) {
        if (!tag.contains("version", Tag.TAG_INT) || tag.getInt("version") != MathChallenge.VERSION
                || !tag.contains("seed", Tag.TAG_LONG) || !tag.contains("question", Tag.TAG_INT)
                || !tag.contains("revision", Tag.TAG_LONG) || !tag.contains("bonus_started", Tag.TAG_BYTE)
                || !tag.contains("skipped", Tag.TAG_BYTE) || !tag.contains("bonus_mask", Tag.TAG_INT)
                || tag.getByte("bonus_started") < 0 || tag.getByte("bonus_started") > 1
                || tag.getByte("skipped") < 0 || tag.getByte("skipped") > 1) { throw new IllegalArgumentException("invalid math session tag"); }
        return new MathChallenge(new MathChallenge.State(tag.getLong("seed"), tag.getInt("question"), tag.getLong("revision"),
                tag.getBoolean("bonus_started"), tag.getBoolean("skipped"), tag.getInt("bonus_mask")));
    }
}
