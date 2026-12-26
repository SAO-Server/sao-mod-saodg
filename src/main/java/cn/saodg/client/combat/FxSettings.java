package cn.saodg.client.combat;

import cn.saodg.client.ClientOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;

/**
 * Comfort choices the SAO client mods share through the local player's own data, combined with the vanilla switches.
 * They thin out decoration only: a warning keeps its shape, colour, timing and edge whatever is set here.
 */
public final class FxSettings {
    private static CompoundTag shared() { var player = Minecraft.getInstance().player; return player == null ? new CompoundTag() : player.getPersistentData(); }
    /** Light: no offscreen buffers, about a third of the pieces and a fixed limit per frame. Good: about two thirds, the halo at a lower resolution. Maximum: everything. */
    public static final int LIGHT = 0, GOOD = 1, MAXIMUM = 2;
    private static final float[] SHARE = {.34F, .66F, 1};
    /** Which of the three levels is on now; it may change at any moment. */
    public static int quality() {
        var tag = shared(); return level(tag.contains("sao_fx_quality") ? tag.getInt("sao_fx_quality") : null, Minecraft.getInstance().options.particles().get());
    }
    /**
     * A level chosen in the pack's own settings decides alone, because the pack itself sets the vanilla slider to decreased on
     * first start. Without such a choice the slider is the switch. Minimal particles always mean the light version.
     */
    static int level(Integer chosen, ParticleStatus particles) {
        if (particles == ParticleStatus.MINIMAL) { return LIGHT; }
        return chosen != null ? Mth.clamp(chosen, LIGHT, MAXIMUM) : particles == ParticleStatus.DECREASED ? GOOD : MAXIMUM;
    }
    /** Strength of bright bursts, 0 to 1. The vanilla accessibility switch for lightning covers them too. */
    public static float flash() { return shared().getBoolean("sao_fx_no_flash") ? 0 : Minecraft.getInstance().options.hideLightningFlash().get() ? .25F : 1; }
    /**
     * Strength of camera movement, 0 to 1. Follows both vanilla sliders, distortion effects and damage tilt: either one at 0 stops it.
     * The same at every quality: it costs nothing to draw, and it is how a blow is felt.
     */
    public static float shake() {
        if (shared().getBoolean("sao_fx_no_shake")) { return 0; } var options = Minecraft.getInstance().options;
        return (float) (options.screenEffectScale().get() * options.damageTiltStrength().get() * ClientOptions.CAMERA_SHAKE.get());
    }
    /** Share of decorative pieces to draw, 0 to 1. */
    public static float density() { return SHARE[quality()]; }
    /** How many of these decorative pieces to draw. Never none, so nothing a player knows is missing. */
    public static int pieces(int full) { return full <= 0 ? 0 : Math.max(1, Math.round(full * density())); }
    /** Pieces only the highest level adds: small and thin ones that hide neither an enemy nor a warning. */
    static int extra(int full) { return quality() == MAXIMUM ? full : 0; }
    private FxSettings() {}
}
