package cn.saodg.integration.sao.mixin;

import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.UUID;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.IceBowArts$Cast", remap = false)
public interface SaoIceCastAccess {
    @Accessor(value = "player", remap = false) UUID saodg$player();
    @Accessor(value = "origin", remap = false) Vec3 saodg$origin();
}
