package cn.saodg.client.combat;

import net.minecraft.client.ParticleStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FxSettingsTest {
    @Test void aLevelChosenInThePackDecidesAlone() {
        for (var slider : new ParticleStatus[] {ParticleStatus.ALL, ParticleStatus.DECREASED}) {
            for (int level = 0; level <= 2; level++) { assertEquals(level, FxSettings.level(level, slider), "The pack sets the slider to decreased for everybody, which must not take anything away"); }
        }
        assertEquals(2, FxSettings.level(9, ParticleStatus.ALL)); assertEquals(0, FxSettings.level(-1, ParticleStatus.ALL));
    }
    @Test void minimalParticlesAlwaysMeanTheLightVersion() {
        for (Integer level : new Integer[] {null, 0, 1, 2}) { assertEquals(FxSettings.LIGHT, FxSettings.level(level, ParticleStatus.MINIMAL)); }
    }
    @Test void withoutAChoiceTheVanillaSliderIsTheSwitch() {
        assertEquals(FxSettings.MAXIMUM, FxSettings.level(null, ParticleStatus.ALL)); assertEquals(FxSettings.GOOD, FxSettings.level(null, ParticleStatus.DECREASED));
    }
}
