package cn.saodg.integration.sao;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SaoCoreApiBridgeTest {
    @Test
    void standaloneHelpersDoNotLinkCoreClasses() {
        assertFalse(SaoCoreApiBridge.isLoaded());
        assertDoesNotThrow(SaoCoreApiBridge::init);
        assertEquals(0, SaoCoreApiBridge.profileLevel(null));
        assertEquals(0, SaoCoreApiBridge.profileProfession(null));
        assertEquals("", SaoCoreApiBridge.profileProfessionName(1));
        assertFalse(SaoCoreApiBridge.isDowned(null));
        assertFalse(SaoCoreApiBridge.grantXp(null, 100));
        assertNull(SaoCoreApiBridge.resolveOwner(null));
        assertEquals(0, SaoCoreApiBridge.downedTicks(null));
        assertEquals(0, SaoCoreApiBridge.xp(null));
        assertEquals(0, SaoCoreApiBridge.maxXp());
        assertEquals(0, SaoCoreApiBridge.unlockedFloor(null));
        assertTrue(SaoCoreApiBridge.partyId(null).isEmpty());
        assertTrue(SaoCoreApiBridge.partyMembers(null).isEmpty());
        assertFalse(SaoCoreApiBridge.pointsEligible(null));
        assertFalse(SaoCoreApiBridge.pointsFull(null));
        assertEquals(0, SaoCoreApiBridge.awardPoints(null, 100, null));
        assertFalse(SaoCoreApiBridge.isCoreBow(null));
        assertFalse(SaoCoreApiBridge.isAbilityWeapon(null));
        assertFalse(SaoCoreApiBridge.isCoreMonster(null));
        assertFalse(SaoCoreApiBridge.isPet(null));
        assertFalse(SaoCoreApiBridge.storePet(null));
        assertNull(SaoCoreApiBridge.petOwner(null));
        assertFalse(new SaoExperiencePort(null).available());
    }

    @Test
    void guardsRequireActorsAndOnlySuppressRewardsForScopedVictims() {
        assertFalse(SaoCoreApiBridge.allowDamage(null, null));
        assertFalse(SaoCoreApiBridge.allowHealing(null, null));
        assertFalse(SaoCoreApiBridge.allowPetDeploy(null));
        assertFalse(SaoExperienceHooks.scopedEntity(null));
        assertFalse(SaoManagedDropHooks.isManagedEnemy(null));
    }
}
