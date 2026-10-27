package cn.saodg.integration.sao.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.UUID;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.IceBowArts$Trail", remap = false)
public interface SaoIceTrailAccess {
    @Accessor(value = "arrow", remap = false) UUID saodg$arrow();
    @Accessor(value = "owner", remap = false) UUID saodg$owner();
}
