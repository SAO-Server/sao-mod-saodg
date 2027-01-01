package cn.saodg.application;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class WindupSoundsTest {
    @Test void aWaveThatWindsUpTogetherIsHeardAsAFewVoices() {
        var sounds = new WindupSounds(); var run = UUID.randomUUID(); int heard = 0;
        for (int enemy = 0; enemy < 12; enemy++) { if (sounds.allow(run, 3, enemy % 3, 100)) { heard++; } }
        assertEquals(3, heard, "One per role");
        assertFalse(sounds.allow(run, 3, 0, 100 + WindupSounds.WINDOW - 1), "The room's budget is spent");
        assertTrue(sounds.allow(run, 3, 0, 100 + WindupSounds.WINDOW));
    }
    @Test void roomsAndRunsDoNotSilenceEachOther() {
        var sounds = new WindupSounds(); var run = UUID.randomUUID();
        assertTrue(sounds.allow(run, 1, 0, 50)); assertFalse(sounds.allow(run, 1, 0, 50 + WindupSounds.SAME_GAP - 1)); assertTrue(sounds.allow(run, 2, 0, 50)); assertTrue(sounds.allow(UUID.randomUUID(), 1, 0, 50));
        sounds.close(run); assertTrue(sounds.allow(run, 1, 0, 51));
    }
}
