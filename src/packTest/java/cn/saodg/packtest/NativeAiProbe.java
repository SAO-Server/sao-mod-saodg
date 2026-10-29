package cn.saodg.packtest;

import cn.saodg.application.InstanceService;
import cn.saodg.integration.NativeEncounterEntities;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.SaodgConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Release two production-generated bodies and observe their own AI causing real damage. */
final class NativeAiProbe {
    private final boolean boss;
    final Map<String, Object> report = new LinkedHashMap<>();
    private final List<Map<String, Object>> attacks = new ArrayList<>();
    private final List<Mob> enemies = new ArrayList<>();
    private Mob enemy;
    private ServerPlayer victim;
    private Vec3 home;
    private float initialHealth, savedHealth;
    private double savedMaxHealth;
    private boolean savedInvulnerable, savedAbilityInvulnerable, damageObserved, done;
    private int since, damageTick;

    NativeAiProbe() { this(false); }
    NativeAiProbe(boolean boss) { this.boss = boss; }

    boolean controls(UUID id) { return !done && enemy != null && enemy.getUUID().equals(id); }

    boolean tick(InstanceService runtime, NativeTrialProbe team) {
        if (done) { return true; }
        require(team.run.record.nativeEntities && !SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.get(), "Native AI requires native bodies and custom skills disabled");
        int now = team.actors.get(0).player().server.getTickCount();
        if (enemies.isEmpty()) {
            var types = boss ? List.of(cn.saodg.domain.encounter.NativeEncounterIds.FINAL_BOSS) : List.of("mod_1cab0b39:", "cataclysm:draugr");
            for (String type : types) {
                var selected = team.run.record.managed.values().stream().filter(entry -> entry.boss() == boss
                        && !entry.miniboss() && (type.endsWith(":") ? entry.entityType().startsWith(type) : entry.entityType().equals(type)))
                        .map(entry -> team.actors.get(0).player().serverLevel().getEntity(entry.id()))
                        .filter(entity -> entity instanceof Mob && entity.isAlive() && NativeEncounterEntities.matches(entity))
                        .map(entity -> (Mob) entity).findFirst().orElseThrow(() -> new IllegalStateException("No generated native AI candidate: " + type));
                enemies.add(selected);
            }
            report.put("attacks", attacks);
            report.put("role", boss ? "final_boss" : "ordinary");
            MinecraftForge.EVENT_BUS.register(this);
        }
        if (enemy == null) {
            enemy = enemies.get(attacks.size()); victim = team.actors.get(0).player(); home = victim.position();
            savedHealth = victim.getHealth(); savedMaxHealth = victim.getAttribute(Attributes.MAX_HEALTH).getBaseValue();
            savedInvulnerable = victim.isInvulnerable(); savedAbilityInvulnerable = victim.getAbilities().invulnerable;
            victim.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200); victim.setHealth(victim.getMaxHealth());
            Vec3 stand = null;
            for (var offset : new double[][]{{1.5,0},{-1.5,0},{0,1.5},{0,-1.5}}) {
                var at = enemy.position().add(offset[0], 0, offset[1]);
                if (!ReturnLocation.safe(victim.serverLevel(), at.x, at.y, at.z)) { continue; }
                victim.setPos(at); runtime.encounters().authorizedSkillLocation(team.run, victim);
                if (enemy.hasLineOfSight(victim) && runtime.encounters().canDamage(enemy, victim)) { stand = at; break; }
            }
            require(stand != null, "No safe native AI target position");
            initialHealth = victim.getHealth(); damageObserved = false; since = now;
            victim.invulnerableTime = 0; victim.setInvulnerable(false); victim.getAbilities().invulnerable = false;
            enemy.setNoAi(false);
            // No setTarget, navigation request, doHurtTarget or synthetic hurt: original AI must act.
            return false;
        }
        victim.getAbilities().invulnerable = false;
        require(enemy.isAlive() && victim.isAlive(), "Native AI smoke test unexpectedly killed a participant");
        require(now - since < 400, "Native AI attack timed out: " + ForgeRegistries.ENTITY_TYPES.getKey(enemy.getType())
                + "; target=" + (enemy.getTarget() == victim) + "; no_ai=" + enemy.isNoAi() + "; health=" + victim.getHealth());
        if (victim.getHealth() < initialHealth) {
            require(damageObserved && damageTick > since, "Health loss must come from the selected actual native body");
            var attack = new LinkedHashMap<String, Object>();
            attack.put("entity", enemy.getUUID()); attack.put("entity_type", ForgeRegistries.ENTITY_TYPES.getKey(enemy.getType()).toString());
            attack.put("health_before", initialHealth); attack.put("health_after", victim.getHealth());
            attack.put("elapsed_ticks", damageTick - since); attack.put("actual_source_health_loss", true);
            attacks.add(attack); restore(runtime, team);
            if (attacks.size() == enemies.size()) { done = true; MinecraftForge.EVENT_BUS.unregister(this); report.put("passed", true); return true; }
        }
        return false;
    }

    @SubscribeEvent public void damage(LivingDamageEvent event) {
        if (!done && enemy != null && event.getEntity() == victim && event.getSource().getEntity() == enemy && event.getAmount() > 0) {
            damageObserved = true; damageTick = victim.server.getTickCount();
        }
    }

    private void restore(InstanceService runtime, NativeTrialProbe team) {
        if (enemy != null) { enemy.setNoAi(true); enemy.setTarget(null); enemy.getNavigation().stop(); }
        if (victim != null) {
            victim.getAbilities().invulnerable = savedAbilityInvulnerable; victim.setInvulnerable(savedInvulnerable);
            victim.getAttribute(Attributes.MAX_HEALTH).setBaseValue(savedMaxHealth); victim.setHealth(Math.min(savedHealth, victim.getMaxHealth()));
            victim.setPos(home); runtime.encounters().authorizedSkillLocation(team.run, victim);
        }
        enemy = null; victim = null;
    }

    void close(InstanceService runtime, NativeTrialProbe team) {
        if (done) { return; }
        restore(runtime, team); done = true; MinecraftForge.EVENT_BUS.unregister(this);
    }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
