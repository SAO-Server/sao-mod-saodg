package cn.saodg.integration.sao;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;

import java.util.Objects;
import java.util.UUID;

/** Only run-bound native status data can pause dungeon NPC actions. */
public final class SaoStatusHooks {
    private static boolean scoped(LivingEntity entity) { return InstanceServiceDimension.isDungeon(entity.level().dimension()) || SaodgApi.isManaged(entity); }
    /** Only bound native freezes suspend the new NPC action scheduler; raw duration NBT grants no authority. */
    public static boolean holdsNpcActions(LivingEntity target) {
        if (!scoped(target)) { return false; }
        var data = target.getPersistentData(); long now = target.level().getGameTime();
        return data.contains("SaoFrozenUntil", Tag.TAG_LONG) && data.getLong("SaoFrozenUntil") > now && boundEffect(target, "profession_freeze")
                || data.contains("IceFrozenUntil", Tag.TAG_LONG) && data.getLong("IceFrozenUntil") > now && boundEffect(target, "ice_freeze")
                || data.contains("BlueRoseFrozenUntil", Tag.TAG_LONG) && data.getLong("BlueRoseFrozenUntil") > now && boundEffect(target, "rose_freeze");
    }
    public static boolean boundEffect(LivingEntity target, String family) {
        var data = target.getPersistentData();
        if (!data.contains("saodg_skill_effects")) { return !scoped(target); }
        if (!data.contains("saodg_skill_effects", Tag.TAG_COMPOUND)) { return false; }
        var effects = data.getCompound("saodg_skill_effects");
        if (!effects.contains(family)) { return !scoped(target); }
        if (!effects.contains(family, Tag.TAG_COMPOUND)) { return false; }
        var marker = effects.getCompound(family);
        if (marker.getInt("schema") != 1 || !marker.hasUUID("caster") || marker.contains("run") && !marker.hasUUID("run")
                || !marker.getString("dimension").equals(target.level().dimension().location().toString())) { return false; }
        UUID runId = marker.hasUUID("run") ? marker.getUUID("run") : null;
        if (!Objects.equals(runId, SaodgApi.runId(target))) { return false; }
        if (runId == null) { return !scoped(target); }
        if (!(target.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) { return false; }
        var service = InstanceService.find(level.getServer()); var run = service == null ? null : service.run(runId);
        return run != null && service.healthy() && run.record.phase.isCombatTimed() && service.encounters().legalPosition(run, target);
    }
    private SaoStatusHooks() {}
}
