package cn.saodg.client.combat;

import cn.saodg.platform.forge.network.CombatEffect;
import org.joml.Vector3f;

/**
 * Colours of one cue. Warnings follow the answer they ask for, as the duel HUD in the SAO pack does: orange is a heavy
 * blow, red must be dodged, cyan can be interrupted. Gold is left to blocking and rewards, so no warning uses it.
 */
record CombatPalette(Vector3f tint, Vector3f hot, Vector3f blast) {
    static final CombatPalette INTERRUPTIBLE = of(0x2FC4FF, 0x62DBFF, 0x7FE4FF), ENRAGE = of(0xFF4A1C, 0xFFB04A, 0xFFB04A);
    private static final CombatPalette HEAVY = of(0xFF7420, 0xFF8E34, 0xFF8428), BOSS = of(0xFF2438, 0xFF4A3C, 0xFF5A26);
    /** A stopped attack loses its colour: pale means it can no longer hurt. */
    static final CombatPalette BROKEN = of(0xC9D2DC, 0xFFFFFF, 0xFFFFFF), STARRED = of(0xFFC94A, 0xFFF0B8, 0xFFF0B8), VICTORY = of(0xFFD36A, 0xFFFFFF, 0xFFFFFF);
    static final CombatPalette SEAL = of(0xA873FF, 0xE4D2FF, 0xE4D2FF);
    private static final CombatPalette NORMAL = of(0x9A5CFF, 0x9A5CFF, 0x9A5CFF), RESUME = of(0xFFE2A0, 0xFFFFFF, 0xFFFFFF);

    static CombatPalette of(CombatCue cue) {
        if (cue.mode == CombatCue.Mode.BREAK) { return BROKEN; }
        return switch (cue.effect.style()) {
            case HEAVY -> HEAVY; case INTERRUPTIBLE -> INTERRUPTIBLE; case NORMAL -> NORMAL; case STARRED -> STARRED;
            case SEAL -> SEAL; case RESUME -> RESUME; case ENRAGE -> ENRAGE;
            case BOSS -> cue.effect.kind() == CombatEffect.Kind.DEFEAT ? VICTORY : BOSS;
        };
    }
    private static CombatPalette of(int tint, int hot, int blast) { return new CombatPalette(rgb(tint), rgb(hot), rgb(blast)); }
    private static Vector3f rgb(int color) { return new Vector3f((color >> 16 & 255) / 255F, (color >> 8 & 255) / 255F, (color & 255) / 255F); }
}
