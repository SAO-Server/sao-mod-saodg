package cn.saodg.application;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EncounterRoleTagTest {
    @Test void minibossRetainsMinibossRoleAcrossMetadataConstruction() {
        UUID runId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID encounterId = UUID.fromString("22222222-2222-2222-2222-222222222222");

        CompoundTag minibossTag = EncounterService.enemyMetadataTag(
                runId, encounterId, 3, 1, true, 500L, false, true, true);
        assertEquals("miniboss", minibossTag.getString("role"));
        assertTrue(minibossTag.getBoolean("starred"));
        assertEquals(1, minibossTag.getInt("schema"));
        assertEquals(runId, minibossTag.getUUID("run_id"));
        assertEquals(encounterId, minibossTag.getUUID("encounter_id"));
        assertEquals(3, minibossTag.getInt("room_id"));
        assertEquals(1, minibossTag.getInt("spawn_wave"));
        assertTrue(minibossTag.getBoolean("tuned_arrows"));
        assertEquals(500L, minibossTag.getLong("glow_at"));
        assertEquals("managed_completion", minibossTag.getString("reward_policy"));

        CompoundTag unstarredMinibossTag = EncounterService.enemyMetadataTag(
                runId, encounterId, 3, 1, false, 600L, false, true, false);
        assertEquals("miniboss", unstarredMinibossTag.getString("role"));
        assertFalse(unstarredMinibossTag.getBoolean("starred"));
    }

    @Test void bossRequiredAndOrdinaryEnemyRolesRemainDistinct() {
        UUID runId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID encounterId = UUID.fromString("44444444-4444-4444-4444-444444444444");

        CompoundTag bossTag = EncounterService.enemyMetadataTag(
                runId, encounterId, 7, 0, true, 900L, true, false, true);
        assertEquals("boss", bossTag.getString("role"));
        assertTrue(bossTag.getBoolean("starred"));

        CompoundTag requiredTag = EncounterService.enemyMetadataTag(
                runId, encounterId, 2, 0, true, 700L, false, false, true);
        assertEquals("required_enemy", requiredTag.getString("role"));
        assertTrue(requiredTag.getBoolean("starred"));

        CompoundTag ordinaryTag = EncounterService.enemyMetadataTag(
                runId, encounterId, 2, 0, false, 700L, false, false, false);
        assertEquals("ordinary_enemy", ordinaryTag.getString("role"));
        assertFalse(ordinaryTag.getBoolean("starred"));

        assertEquals("boss", EncounterService.managedEntityRole(true, true, true));
        assertEquals("miniboss", EncounterService.managedEntityRole(false, true, true));
        assertEquals("required_enemy", EncounterService.managedEntityRole(false, false, true));
        assertEquals("ordinary_enemy", EncounterService.managedEntityRole(false, false, false));
    }
}
