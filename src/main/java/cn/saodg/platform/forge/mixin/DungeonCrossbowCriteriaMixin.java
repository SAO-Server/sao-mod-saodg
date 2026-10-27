package cn.saodg.platform.forge.mixin;

import cn.saodg.api.SaodgApi;
import net.minecraft.advancements.critereon.KilledByCrossbowTrigger;
import net.minecraft.world.entity.Entity;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.Collection;

@Mixin(KilledByCrossbowTrigger.class)
public abstract class DungeonCrossbowCriteriaMixin {
    @Inject(method = "trigger(Lnet/minecraft/server/level/ServerPlayer;Ljava/util/Collection;)V", at = @At("HEAD"), cancellable = true)
    private void saodg$victims(ServerPlayer source, Collection<? extends Entity> original, CallbackInfo callback) {
        var allowed = new ArrayList<Entity>(); for (Entity victim : original) { if (SaodgApi.countsForLegacyKills(victim)) { allowed.add(victim); } }
        if (allowed.size() == original.size()) { return; }
        callback.cancel();
        if (!allowed.isEmpty()) { ((KilledByCrossbowTrigger) (Object) this).trigger(source, allowed); }
    }
}
