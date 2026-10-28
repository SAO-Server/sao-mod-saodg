package cn.saodg.integration.tacz.mixin;

import cn.saodg.integration.tacz.TaczHooks;
import cn.saodg.platform.forge.ProjectileHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.IEventBus;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tacz.guns.entity.EntityKineticBullet", remap = false)
public abstract class TaczBulletMixin {
    @Inject(method = "m_8119_", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$tick(CallbackInfo callback) { if (ProjectileHooks.hold((Projectile) (Object) this)) { callback.cancel(); } }
    @Inject(method = "onHitEntity", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$impact(@Coerce Object result, Vec3 from, Vec3 to, CallbackInfo callback) {
        var bullet = (Projectile) (Object) this;
        if (!(result instanceof EntityHitResult hit) || !TaczHooks.impact(bullet, hit) || !TaczHooks.hit(bullet, hit.getEntity())) { callback.cancel(); }
    }
    @Inject(method = "onHitBlock", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$block(BlockHitResult hit, Vec3 from, Vec3 to, CallbackInfo callback) { if (!TaczHooks.impact((Projectile) (Object) this, hit)) { callback.cancel(); } }
    @Inject(method = "tacAttackEntity", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void saodg$actualTarget(@Coerce Object target, float damage, @Coerce Object damageTypes, CallbackInfo callback) { if (!TaczHooks.multipart((Projectile) (Object) this, target)) { callback.cancel(); } }
    @Redirect(method = "onHitEntity", at = @At(value = "INVOKE", target = "Lnet/minecraftforge/eventbus/api/IEventBus;post(Lnet/minecraftforge/eventbus/api/Event;)Z", remap = false), remap = false, require = 0)
    private boolean saodg$afterEvent(IEventBus bus, Event event) { return bus.post(event) || !TaczHooks.targetAfterEvent((Projectile) (Object) this, event); }
    @Redirect(method = {"onHitEntity", "tacAttackEntity"}, at = @At(value = "FIELD", target = "Lnet/minecraft/world/entity/Entity;f_19802_:I", opcode = Opcodes.PUTFIELD, remap = false), remap = false, require = 0)
    private void saodg$invulnerability(Entity target, int ticks) { if (TaczHooks.hit((Projectile) (Object) this, target)) { target.invulnerableTime = ticks; } }
    @Redirect(method = "tacAttackEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z", remap = false), remap = false, require = 0)
    private boolean saodg$hurt(Entity target, DamageSource source, float damage) { return TaczHooks.hit((Projectile) (Object) this, target) && target.hurt(source, damage); }
    @Redirect(method = "onHitEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;m_20254_(I)V", remap = false), remap = false, require = 0)
    private void saodg$fire(Entity target, int seconds) { if (TaczHooks.hit((Projectile) (Object) this, target)) { target.setSecondsOnFire(seconds); } }
    @Redirect(method = "onHitBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;m_7731_(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z", remap = false), remap = false, require = 0)
    private boolean saodg$blockFire(Level world, BlockPos position, BlockState state, int flags) { return !TaczHooks.scoped((Projectile) (Object) this) && world.setBlock(position, state, flags); }
}
