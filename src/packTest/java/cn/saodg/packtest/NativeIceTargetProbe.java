package cn.saodg.packtest;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import cn.saodg.integration.sao.SaoSkillHooks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Actual transformed r234 per-target calls; does not claim a bow release or projectile flight. */
final class NativeIceTargetProbe {
    private static final String OWNER = "cn.blockforge.generated.mod1cab0b39.IceBowArts";

    static Map<String, Object> verify(InstanceService runtime, NativeTrialProbe first, NativeTrialProbe second) throws Exception {
        var nativeClass = Class.forName(OWNER);
        var frost = nativeClass.getMethod("addFrost", ServerPlayer.class, LivingEntity.class);
        var freeze = nativeClass.getMethod("freeze", ServerPlayer.class, LivingEntity.class, int.class);
        var damage = nativeClass.getDeclaredMethod("damage", ServerPlayer.class, LivingEntity.class, float.class); damage.setAccessible(true);
        return Map.of("scope", "actual_native_ice_target_methods_not_bow_release_or_projectile_flight",
                "directions", List.of(direction(runtime, first, second, frost, freeze, damage), direction(runtime, second, first, frost, freeze, damage)));
    }

    private static Map<String, Object> direction(InstanceService runtime, NativeTrialProbe own, NativeTrialProbe other,
                                                Method frost, Method freeze, Method damage) throws Exception {
        var player = own.actors.get(0).player(); var home = player.position(); var ownTarget = target(own); var foreignTarget = target(other);
        var deaths = own.run.record.confirmedEnemyDeaths.size(); var links = own.run.record.nativeExperienceLinks.size();
        var report = new LinkedHashMap<String, Object>();
        try {
            player.setPos(ownTarget.position().add(0, 0, 2));
            require(SaodgApi.canHarm(player, ownTarget), "Native ice positive target must have normal own-instance permission");
            long now = player.serverLevel().getGameTime();
            require(!ownTarget.getPersistentData().contains("IceFrostUntil") && !ownTarget.getPersistentData().contains("IceFrozenUntil"), "Positive target must start without native ice state");
            frost.invoke(null, player, ownTarget); freeze.invoke(null, player, ownTarget, 40);
            var data = ownTarget.getPersistentData(); var slow = ownTarget.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
            require(data.getInt("IceFrostStacks") == 1 && data.getLong("IceFrostUntil") == now + 100
                    && data.hasUUID("IceFrostOwner") && data.getUUID("IceFrostOwner").equals(player.getUUID())
                    && data.getLong("IceFrozenUntil") == now + 40 && slow != null && slow.getAmplifier() == 6 && slow.getDuration() == 40,
                    "Actual native frost/freeze values changed or legitimate target was denied");
            for (String family : List.of("ice_frost", "ice_freeze")) {
                var binding = data.getCompound("saodg_skill_effects").getCompound(family);
                require(SaoSkillHooks.boundEffect(ownTarget, family) && binding.getUUID("run").equals(own.run.record.id)
                        && binding.getUUID("caster").equals(player.getUUID()), "Native ice write did not bind the actual caster and instance");
            }
            float health = ownTarget.getHealth(); ownTarget.invulnerableTime = 0; damage.invoke(null, player, ownTarget, 1F);
            require(ownTarget.isAlive() && ownTarget.getHealth() < health, "Actual native ice damage must remain effective and nonlethal");
            report.put("own_native_damage_frost_and_freeze", true);
            report.put("bound_caster_and_run", true);
            report.put("actual_health_loss", health - ownTarget.getHealth());

            player.setPos(foreignTarget.position().add(0, 0, 2));
            require(!SaodgApi.canHarm(player, foreignTarget), "Foreign native target unexpectedly authorized");
            unchanged(player, foreignTarget, frost, freeze, damage);
            report.put("colocated_foreign_native_calls_rejected", true);
            player.setPos(home);
            var forged = EntityType.ZOMBIE.create(player.serverLevel()); require(forged != null, "Forged negative control unavailable");
            forged.moveTo(player.getX(), player.getY(), player.getZ(), 0, 0);
            var marker = new CompoundTag(); marker.putUUID("run_id", own.run.record.id); marker.putString("role", "required_enemy");
            forged.getPersistentData().put("saodg", marker);
            require(!SaodgApi.canHarm(player, forged), "Forged unregistered target unexpectedly authorized");
            unchanged(player, forged, frost, freeze, damage);
            report.put("forged_unregistered_native_calls_rejected", true);
            require(own.run.record.confirmedEnemyDeaths.size() == deaths && own.run.record.nativeExperienceLinks.size() == links,
                    "Nonlethal target checks created death or XP facts");
            report.put("no_nonlethal_death_or_xp_facts", true);
            report.put("run", own.run.record.id.toString()); return report;
        } finally { player.setPos(home); }
    }

    private static LivingEntity target(NativeTrialProbe team) {
        var level = team.actors.get(0).player().serverLevel();
        return team.run.record.managed.values().stream().filter(value -> value.required())
                .map(value -> level.getEntity(value.id())).filter(value -> value instanceof LivingEntity living && living.isAlive())
                .map(value -> (LivingEntity) value).findFirst().orElseThrow();
    }

    private static void unchanged(ServerPlayer player, LivingEntity target, Method frost, Method freeze, Method damage) throws Exception {
        var before = target.saveWithoutId(new CompoundTag());
        frost.invoke(null, player, target); freeze.invoke(null, player, target, 40); damage.invoke(null, player, target, 1F);
        require(target.saveWithoutId(new CompoundTag()).equals(before), "Denied native ice callback changed the foreign or unregistered target");
    }

    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
    private NativeIceTargetProbe() {}
}
