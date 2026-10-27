package cn.saodg.integration.sao;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.platform.forge.AssetGuard;
import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/** Only native call-site observations enter this bridge; no client packet can supply a birth nonce. */
public final class SaoSpiritHooks {
    public static boolean canSummon(ServerPlayer player, long duration) {
        if (!player.server.isSameThread() || AssetGuard.frozen(player)) { return false; }
        if (!player.level().dimension().equals(InstanceServiceDimension.KEY)) { return true; }
        var service = InstanceService.find(player.server);
        return service != null && service.healthy() && duration > 0 && duration <= 72000 && service.companions().canAcceptBirth(player.getUUID());
    }
    public static void born(Entity entity, ServerPlayer owner, long duration) {
        var service = InstanceService.find(owner.server); if (service == null || !owner.server.isSameThread()) { return; }
        try { service.companions().nativeBorn(entity, owner, duration); }
        catch (Exception error) {
            Saodg.LOGGER.error("SAODG spirit birth remained unconfirmed: {}", entity.getUUID(), error);
            var run = service.runForPlayer(owner.getUUID());
            if (run != null) { try { service.abort(run.record.id, "spirit_birth_unconfirmed"); } catch (Exception secondary) { Saodg.LOGGER.error("SAODG spirit scene return pending", secondary); } }
        }
    }
    public static boolean allowEnd(Entity entity) {
        if (!(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return true; }
        var service = InstanceService.find(level.getServer()); return service == null || service.companions().allowNativeEnd(entity);
    }
    public static void ended(Entity entity) {
        if (!(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return; }
        var service = InstanceService.find(level.getServer()); if (service == null) { return; }
        try { service.companions().nativeEnded(entity); }
        catch (Exception error) { Saodg.LOGGER.error("SAODG native spirit end could not be confirmed", error); }
    }
    private SaoSpiritHooks() {}
}
