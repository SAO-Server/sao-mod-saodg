package cn.saodg.integration.sao;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import cn.saodg.application.SkillAreaPolicy;
import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

/** End-of-status callbacks use the proven target's position and original caster, not the caster's later room. */
public final class SaoStatusHooks {
    private static boolean scoped(LivingEntity entity) { return entity.level().dimension().equals(InstanceServiceDimension.KEY) || SaodgApi.isManaged(entity); }
    /** Only bound native freezes suspend the new NPC action scheduler; raw duration NBT grants no authority. */
    public static boolean holdsNpcActions(LivingEntity target) {
        if (!scoped(target)) { return false; }
        var data = target.getPersistentData(); long now = target.level().getGameTime();
        return data.contains("SaoFrozenUntil", Tag.TAG_LONG) && data.getLong("SaoFrozenUntil") > now && SaoSkillHooks.boundEffect(target, "profession_freeze")
                || data.contains("IceFrozenUntil", Tag.TAG_LONG) && data.getLong("IceFrozenUntil") > now && SaoSkillHooks.boundEffect(target, "ice_freeze")
                || data.contains("BlueRoseFrozenUntil", Tag.TAG_LONG) && data.getLong("BlueRoseFrozenUntil") > now && SaoSkillHooks.boundEffect(target, "rose_freeze");
    }
    public static void frozenBurst(ServerPlayer source, LivingEntity target, float damage, int fire, int freeze) {
        if (!SaoSkillHooks.boundEffect(target, "profession_freeze")) { return; }
        Runnable nativeHit = () -> SaoAreaHooks.invokeNative("cn.blockforge.generated.mod1cab0b39.Professions", "hit", new Class<?>[] {ServerPlayer.class, LivingEntity.class, float.class, int.class, int.class}, source, target, damage, fire, freeze);
        if (!scoped(source) && !scoped(target)) { nativeHit.run(); return; }
        var effects = target.getPersistentData().getCompound("saodg_skill_effects");
        if (!effects.contains("profession_freeze", Tag.TAG_COMPOUND)) { return; }
        var marker = effects.getCompound("profession_freeze");
        if (!marker.hasUUID("caster") || !marker.getUUID("caster").equals(source.getUUID()) || !marker.hasUUID("run") || !marker.getUUID("run").equals(SaodgApi.runId(source))) { return; }
        var service = InstanceService.find(source.server); var run = service == null ? null : service.run(SaodgApi.runId(target));
        if (run == null || !service.encounters().legalPosition(run, target)) { return; }
        var room = service.encounters().roomAt(run, target.blockPosition()); if (room == null) { return; }
        var anchor = new SkillAreaPolicy.Anchor(run.record.id, target.level().dimension().location().toString(), target.position(), room.index());
        if (!SkillAreaPolicy.usableReleased(source, anchor)) { return; }
        SkillAreaPolicy.nativeCall(source, () -> { SkillAreaPolicy.selectReleased(source, anchor, false); nativeHit.run(); });
    }
    private SaoStatusHooks() {}
}
