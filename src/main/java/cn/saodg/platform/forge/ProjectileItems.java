package cn.saodg.platform.forge;

import cn.saodg.domain.reward.RewardPayload;
import cn.saodg.infrastructure.persistence.ItemReturnRecord;
import cn.saodg.infrastructure.persistence.RewardCodec;
import cn.saodg.platform.forge.mixin.ArrowPickupAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.*;

/** Use the native virtual pickup stack, preserving the item it would really yield, including Forge capabilities. */
public final class ProjectileItems {
    public static boolean supported(AbstractArrow arrow) { return arrow.getClass() == Arrow.class || arrow.getClass() == SpectralArrow.class || arrow.getClass() == ThrownTrident.class; }
    public static CompoundTag payload(AbstractArrow arrow) {
        if (!supported(arrow)) { throw new IllegalStateException("saodg.item_return.payload_unavailable"); }
        var item = ((ArrowPickupAccess) arrow).saodg$pickupItem().copy(); var saved = item.save(new CompoundTag());
        ItemReturnRecord.validatePayload(saved, hash(saved)); return saved;
    }
    public static String hash(CompoundTag item) { return RewardPayload.sha256(RewardCodec.canonical(item)); }
    public static boolean readyForPickup(AbstractArrow arrow, ServerPlayer player) {
        var access = (ArrowPickupAccess) arrow;
        if (!(access.saodg$inGround() || arrow.isNoPhysics()) || access.saodg$shakeTime() > 0) { return false; }
        var parent = arrow.getOwner(); return !(arrow instanceof ThrownTrident) || parent == null || parent.getUUID().equals(player.getUUID());
    }
    private ProjectileItems() {}
}
