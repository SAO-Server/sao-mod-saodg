package cn.saodg.integration.sao.mixin;

import cn.saodg.integration.sao.SaoSkillHooks;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.event.entity.living.LivingEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = {"cn.blockforge.generated.mod1cab0b39.SaoEvents", "cn.blockforge.generated.mod1cab0b39.KubeJsCompat"}, remap = false)
public abstract class SaoElementalStatusMixin {
    @Redirect(method = "livingTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/CompoundTag;m_128454_(Ljava/lang/String;)J", remap = false), remap = false, require = 0)
    private static long saodg$slow(CompoundTag data, String key, LivingEvent.LivingTickEvent event) {
        String family = key.equals("ElementalSlowUntil") ? "elemental_slow" : key.equals("IceFrozenUntil") ? "ice_freeze" : key.equals("SaoFrozenUntil") ? "profession_freeze" : null;
        return family != null && !SaoSkillHooks.boundEffect(event.getEntity(), family) ? Long.MIN_VALUE : data.getLong(key);
    }
}
