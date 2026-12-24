package cn.saodg.client.combat;

import cn.saodg.client.ClientOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;

/**
 * Comfort choices the SAO client mods share through the local player's own data, combined with the vanilla switches.
 * They thin out decoration only: a warning keeps its shape, timing and edge whatever is set here.
 */
public final class FxSettings {
    private static CompoundTag shared() { var player = Minecraft.getInstance().player; return player == null ? new CompoundTag() : player.getPersistentData(); }
    /** 0 essential cues only, 1 reduced, 2 everything. */
    public static int quality() { var tag = shared(); return tag.contains("sao_fx_quality") ? Mth.clamp(tag.getInt("sao_fx_quality"), 0, 2) : 2; }
    /** Strength of bright bursts, 0 to 1. The vanilla accessibility switch for lightning covers them too. */
    public static float flash() { return shared().getBoolean("sao_fx_no_flash") ? 0 : Minecraft.getInstance().options.hideLightningFlash().get() ? .25F : 1; }
    /** Strength of camera movement, 0 to 1. Follows both vanilla sliders, distortion effects and damage tilt: either one at 0 stops it. */
    public static float shake() {
        if (shared().getBoolean("sao_fx_no_shake") || quality() == 0) { return 0; } var options = Minecraft.getInstance().options;
        return (float) (options.screenEffectScale().get() * options.damageTiltStrength().get() * ClientOptions.CAMERA_SHAKE.get());
    }
    /** Share of decorative pieces to draw, 0 to 1. */
    public static float density() {
        var status = Minecraft.getInstance().options.particles().get();
        return status == ParticleStatus.MINIMAL ? 0 : new float[] {0, .6F, 1}[quality()] * (status == ParticleStatus.DECREASED ? .5F : 1);
    }
    private FxSettings() {}
}
