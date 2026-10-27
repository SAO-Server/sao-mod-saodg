package cn.saodg.integration.sao.mixin;

import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.ProfessionExpansion$Totem", remap = false)
public interface SaoTotemAccess {
    @Accessor(value = "position", remap = false) Vec3 saodg$position();
}
