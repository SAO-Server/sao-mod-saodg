package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The native attack remains; its unowned cosmetic entity is omitted in temporary instances. */
@Pseudo
@Mixin(targets = "com.github.L_Ender.cataclysm.entity.effect.ScreenShake_Entity", remap = false)
public abstract class DungeonScreenShakeMixin {
    @Inject(method = "ScreenShake", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void saodg$omitInstanceShake(Level level, Vec3 position, float radius, float magnitude, int delay, int duration, CallbackInfo callback) {
        if (level.dimension().equals(InstanceServiceDimension.KEY)) { callback.cancel(); }
    }
}
