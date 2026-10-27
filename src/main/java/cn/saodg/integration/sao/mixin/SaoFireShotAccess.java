package cn.saodg.integration.sao.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.UUID;

@Pseudo
@Mixin(targets = "cn.blockforge.generated.mod1cab0b39.Professions$FireShot", remap = false)
public interface SaoFireShotAccess {
    @Accessor(value = "player", remap = false) UUID saodg$player();
}
