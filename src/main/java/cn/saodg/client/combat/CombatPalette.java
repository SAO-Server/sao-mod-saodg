package cn.saodg.client.combat;

import cn.saodg.platform.forge.network.CombatEffect;
import org.joml.Vector3f;

/**
 * Colours of one cue. An attack keeps the colour of its answer from the warning to the blow, see
 * {@link CombatEffect#answer()}: gold can be blocked, red cannot, cyan can be interrupted. Orange, a blow that costs more
 * guard, is not used because no attack here does. What only announces something is violet or white.
 */
record CombatPalette(Vector3f tint, Vector3f hot, Vector3f blast) {
    static final CombatPalette BLOCK = of(0xFFBA2C, 0xFFD467, 0xFFB44A), DODGE = of(0xFF2438, 0xFF4A3C, 0xFF4030), INTERRUPT = of(0x2FC4FF, 0x62DBFF, 0x7FE4FF);
    /** A stopped attack loses its colour: pale means it can no longer hurt. */
    static final CombatPalette BROKEN = of(0x8FA9B8, 0xBEDDEA, 0xBEDDEA);
    /** Struck steel: a guard that held is white with a breath of gold, never the full gold of a warning. */
    static final CombatPalette GUARD = of(0xFFDFA6, 0xFFFFFF, 0xFFF3DA);
    static final CombatPalette STARRED = of(0xFFC94A, 0xFFF0B8, 0xFFF0B8), VICTORY = of(0xFFD36A, 0xFFFFFF, 0xFFFFFF);
    static final CombatPalette SEAL = of(0xA873FF, 0xE4D2FF, 0xE4D2FF), ENRAGE = of(0xFF4A1C, 0xFFB04A, 0xFFB04A);
    private static final CombatPalette NORMAL = of(0x9A5CFF, 0x9A5CFF, 0x9A5CFF), RESUME = of(0xEDE8FF, 0xFFFFFF, 0xFFFFFF), HERALD = of(0xB79BFF, 0xF1EAFF, 0xF1EAFF);
    /** Rings on the floor that ask for nothing. */
    private static final CombatPalette CALM = of(0xD9CCFF, 0xFFFFFF, 0xFFFFFF);

    static CombatPalette of(CombatCue cue) {
        if (cue.mode == CombatCue.Mode.BREAK) { return BROKEN; } if (cue.mode == CombatCue.Mode.BLOCK) { return GUARD; }
        boolean spawn = cue.effect.kind() == CombatEffect.Kind.SPAWN, defeat = cue.effect.kind() == CombatEffect.Kind.DEFEAT;
        return switch (cue.effect.style()) {
            case NORMAL -> NORMAL; case SEAL -> SEAL; case RESUME -> RESUME; case ENRAGE -> ENRAGE;
            case STARRED -> spawn ? HERALD : STARRED;
            case BOSS -> spawn ? HERALD : defeat ? VICTORY : answer(cue); case HEAVY, INTERRUPTIBLE -> answer(cue);
        };
    }
    /** What is left in the cracks of a blow, from its first glow to its last: always the colour of the attack itself, so nobody takes it for another one. */
    static CombatPalette embers(CombatCue cue) { return cue.effect.answer() == CombatEffect.Answer.INTERRUPT ? COOL_CYAN : cue.effect.answer() == CombatEffect.Answer.DODGE ? COOL_RED : COOL_GOLD; }
    private static final CombatPalette COOL_GOLD = of(0x5E3D12, 0xFFC865, 0xFFC865), COOL_RED = of(0x4E0E10, 0xFF6E4C, 0xFF6E4C), COOL_CYAN = of(0x0B2C78, 0x8FE4FF, 0x8FE4FF);
    /** The same for what lies on the floor: only an attack may colour it like one. */
    static CombatPalette floor(CombatCue cue) { return cue.calm() || cue.victory() ? CALM : of(cue); }
    private static CombatPalette answer(CombatCue cue) { return switch (cue.effect.answer()) { case BLOCK -> BLOCK; case DODGE -> DODGE; case INTERRUPT -> INTERRUPT; }; }
    private static CombatPalette of(int tint, int hot, int blast) { return new CombatPalette(rgb(tint), rgb(hot), rgb(blast)); }
    private static Vector3f rgb(int color) { return new Vector3f((color >> 16 & 255) / 255F, (color >> 8 & 255) / 255F, (color & 255) / 255F); }
}
