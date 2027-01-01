package cn.saodg.platform.forge.mixin;

import cn.saodg.client.combat.SwordContact;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ParticleEngine.class)
public abstract class SwordSweepMixin {
    @Inject(method = "createParticle", at = @At("RETURN"), require = 0)
    private void saodg$sweep(ParticleOptions type, double x, double y, double z, double vx, double vy, double vz,
                             CallbackInfoReturnable<Particle> result) {
        if (type.getType() == ParticleTypes.SWEEP_ATTACK && vx == 0 && vy == 0 && vz == 0 && result.getReturnValue() != null) {
            SwordContact.remember(result.getReturnValue(), x, y, z);
        }
    }
}
