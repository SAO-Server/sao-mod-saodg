package cn.saodg.packtest;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.encounter.EnemyBehavior;
import cn.saodg.platform.forge.ReturnLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Let one actual generated vanilla body deliver its own telegraphed attack. */
final class NativeTacticalProbe {
    final Map<String, Object> report = new LinkedHashMap<>();
    private Zombie enemy;
    private ServerPlayer victim;
    private Object controller;
    private float initialHealth;
    private boolean done, warning, damageObserved;
    private int since, warningTick, damageTick;
    private Vec3 home;

    boolean controls(UUID id) { return !done && enemy != null && enemy.getUUID().equals(id); }

    boolean tick(InstanceService runtime, NativeTrialProbe team) throws Exception {
        if (done) { return true; }
        int now = team.actors.get(0).player().server.getTickCount();
        if (enemy == null) {
            var registrations = team.run.record.managed.values().stream().filter(e -> !e.boss() && e.required()).toList();
            for (var registration : registrations) {
                var entity = team.actors.get(0).player().serverLevel().getEntity(registration.id());
                if (entity != null && entity.getClass() == Zombie.class && entity.isAlive()
                        && runtime.encounters().enemyCombat().suppressesNativeMelee(entity)) { enemy = (Zombie) entity; break; }
            }
            require(enemy != null, "No generated vanilla tactical enemy in the first room");
            victim = team.actors.get(0).player(); home = victim.position();
            var field = runtime.encounters().enemyCombat().getClass().getDeclaredField("controllers"); field.setAccessible(true);
            controller = ((Map<?, ?>) field.get(runtime.encounters().enemyCombat())).get(enemy.getUUID());
            var behavior = (EnemyBehavior) read("behavior"); report.put("role", behavior.role().name());
            Vec3 stand = null;
            for (var offset : new int[][]{{2,0},{-2,0},{0,2},{0,-2}}) {
                var at = enemy.position().add(offset[0], 0, offset[1]);
                if (!ReturnLocation.safe(victim.serverLevel(), at.x, at.y, at.z)) { continue; }
                victim.setPos(at); runtime.encounters().authorizedSkillLocation(team.run, victim);
                if (enemy.hasLineOfSight(victim) && runtime.encounters().canDamage(enemy, victim)) { stand = at; break; }
            }
            require(stand != null, "No safe close-range actual tactical target position");
            initialHealth = victim.getHealth(); require(initialHealth > 10, "Actual test actor must have a safe native health budget");
            victim.getAbilities().invulnerable = false; victim.setInvulnerable(false);
            float hp = victim.getHealth(); boolean melee = enemy.doHurtTarget(victim);
            require(!melee && victim.getHealth() == hp, "Native zombie melee bypassed the telegraph");
            report.put("native_melee_blocked", true); report.put("entity", enemy.getUUID());
            report.put("miniboss", team.run.record.managed.get(enemy.getUUID()).miniboss());
            since = now; enemy.setNoAi(false); MinecraftForge.EVENT_BUS.register(this); return false;
        }
        require(now - since < 400, "Actual tactical attack timed out; warning=" + warning + ", health=" + victim.getHealth());
        victim.getAbilities().invulnerable = false;
        Object attack = read("attack");
        if (attack != null && !warning) { warning = true; warningTick = now; report.put("actual_windup_observed", true); }
        if (victim.getHealth() < initialHealth) {
            require(warning && damageObserved && damageTick > warningTick && victim.isAlive(), "Health loss must follow the observed windup and actual managed damage source");
            report.put("health_before", initialHealth); report.put("health_after", victim.getHealth());
            report.put("windup_tick", warningTick); report.put("damage_tick", damageTick);
            report.put("actual_source_health_loss", true);
            close(); victim.setPos(home); runtime.encounters().authorizedSkillLocation(team.run, victim);
            victim.setHealth(initialHealth); return true;
        }
        return false;
    }

    @SubscribeEvent public void damage(LivingDamageEvent event) {
        if (!done && event.getEntity() == victim && event.getSource().getEntity() == enemy && event.getAmount() > 0) {
            damageObserved = true; damageTick = victim.server.getTickCount();
        }
    }
    void close() {
        if (done) { return; } done = true; MinecraftForge.EVENT_BUS.unregister(this);
        if (enemy != null) { enemy.setNoAi(true); enemy.setTarget(null); }
        if (victim != null) { victim.getAbilities().invulnerable = true; }
    }
    private Object read(String name) throws Exception {
        var field = controller.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(controller);
    }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
