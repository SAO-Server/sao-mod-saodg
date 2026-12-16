package cn.saodg.integration.sao;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CompanionPointsTest {
    @Test void supportsOnlyTheReviewedPointsOwner() {
        String hash = "17e898e24bffa0d0f5bed1c8f027993151329d882aa80fef50dbe2a373801e7a";
        assertTrue(SaoPointsExperiencePort.supportsClass("PointsData", hash));
        assertFalse(SaoPointsExperiencePort.supportsClass("PointsOrb", hash));
        assertFalse(SaoPointsExperiencePort.supportsClass("PointsData", "other"));
    }

    @Test void permitsEmptyOathAttachmentsButPreservesForeignData() {
        var tag = new CompoundTag();
        assertTrue(SaoPointsExperiencePort.safeAttachments(tag));
        var caps = new CompoundTag();
        var gel = new CompoundTag();
        gel.putString("portal", "structure_gel:empty");
        caps.put("structure_gel:gel_entity", gel);
        caps.put("neobackports:test_attachment", new CompoundTag());
        tag.put("ForgeCaps", caps);
        var data = new CompoundTag();
        data.putInt("despawn_timer", 0);
        tag.put("ForgeData", data);
        assertTrue(SaoPointsExperiencePort.safeAttachments(tag));
        gel.putString("portal", "foreign:gate");
        assertFalse(SaoPointsExperiencePort.safeAttachments(tag));
        gel.putString("portal", "structure_gel:empty");
        data.putInt("storage", 1);
        assertFalse(SaoPointsExperiencePort.safeAttachments(tag));
        data.remove("storage");
        caps.put("foreign:inventory", new CompoundTag());
        assertFalse(SaoPointsExperiencePort.safeAttachments(tag));
        tag.putString("ForgeCaps", "invalid");
        assertFalse(SaoPointsExperiencePort.safeAttachments(tag));
    }
}
