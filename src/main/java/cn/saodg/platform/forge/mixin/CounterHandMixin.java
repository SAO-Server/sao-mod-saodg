package cn.saodg.platform.forge.mixin;

import cn.saodg.client.combat.CounterReach;
import cn.saodg.client.combat.ImpactStance;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerModel.class)
public abstract class CounterHandMixin {
    @Unique private CounterReach.Wrist saodg$counterWrist;
    @Unique private Runnable saodg$restoreImpact;

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("HEAD"), require = 0)
    private void saodg$resetCounter(LivingEntity entity, float walk, float step, float age, float yaw, float pitch, CallbackInfo info) {
        if (saodg$counterWrist != null) {
            saodg$counterWrist.restore();
            saodg$counterWrist = null;
        } else if (saodg$restoreImpact != null) {
            saodg$restoreImpact.run();
            saodg$restoreImpact = null;
        }
    }

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("RETURN"), require = 0)
    private void saodg$counterArm(LivingEntity entity, float walk, float step, float age, float yaw, float pitch, CallbackInfo info) {
        var model = (PlayerModel<?>)(Object)this;
        saodg$counterWrist = CounterReach.reach(model, entity, age, step);
        if (saodg$counterWrist == null) { saodg$restoreImpact = ImpactStance.apply(model, entity, age); }
    }

    @Inject(method = "translateToHand(Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;)V", at = @At("RETURN"), require = 0)
    private void saodg$counterGrip(HumanoidArm arm, PoseStack stack, CallbackInfo info) {
        if (saodg$counterWrist != null) { saodg$counterWrist.apply(arm, stack); }
    }
}
