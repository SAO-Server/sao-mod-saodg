package cn.saodg;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.platform.forge.SaodgRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Saodg.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EnemyBehaviorGameTest {
    @GameTest(template = "empty")
    public static void sentinelCannotFallBackToNativeMeleeOrResumeSavedAttackAnimation(GameTestHelper helper) {
        boolean previous = cn.saodg.platform.forge.SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.get();
        cn.saodg.platform.forge.SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.set(true);
        try {
            var boss = SaodgRegistries.SENTINEL.get().create(helper.getLevel()); var victim = EntityType.PIG.create(helper.getLevel());
            helper.assertTrue(boss != null && victim != null, "Test entities must be constructible");
            boss.setNoAi(false); float health = victim.getHealth();
            helper.assertTrue(!boss.doHurtTarget(victim) && victim.getHealth() == health, "Changing NoAI cannot enable untelegraphed zombie melee");
            boss.setDeltaMovement(0, 0, 0); boss.knockback(.5, 1, 0);
            boss.setPos(0, 2, 0); victim.setPos(.5, 2, 0); boss.push(victim);
            helper.assertTrue(!boss.isPushable() && boss.getDeltaMovement().lengthSqr() == 0, "Body contact and ordinary knockback must not permanently cancel every telegraph");
            boss.sentinelPresentation(3, 3); helper.assertTrue(boss.sentinelAttack() == 3, "Charge movement needs a distinct presentation");
            boss.sentinelPresentation(3, 4); helper.assertTrue(boss.sentinelAttack() == 4, "Recovery needs a distinct presentation");
            var saved = new CompoundTag(); boss.addAdditionalSaveData(saved);
            var loaded = SaodgRegistries.SENTINEL.get().create(helper.getLevel()); loaded.readAdditionalSaveData(saved);
            helper.assertTrue(loaded.sentinelAttack() == -1 && !loaded.doHurtTarget(victim), "Loading appearance cannot resume movement or grant native damage");
        } finally { cn.saodg.platform.forge.SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.set(previous); }
        helper.succeed();
    }
    @GameTest(template = "empty")
    public static void tacticalRoleSuppressesNativeMeleeAndDoesNotReloadAWindup(GameTestHelper helper) {
        boolean previous = cn.saodg.platform.forge.SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.get();
        cn.saodg.platform.forge.SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.set(true);
        try {
            var enemy = SaodgRegistries.ENEMY.get().create(helper.getLevel()); var victim = EntityType.PIG.create(helper.getLevel());
            helper.assertTrue(enemy != null && victim != null, "Test entities must be constructible");
            enemy.combatPresentation(1, 1); float before = victim.getHealth();
            helper.assertTrue(!enemy.doHurtTarget(victim) && victim.getHealth() == before, "Native zombie melee must not bypass a tactical telegraph");
            CompoundTag stored = new CompoundTag(); enemy.addAdditionalSaveData(stored);
            var loaded = SaodgRegistries.ENEMY.get().create(helper.getLevel()); loaded.readAdditionalSaveData(stored);
            helper.assertTrue(loaded.combatRole() == 1 && loaded.combatState() == 0 && !loaded.doHurtTarget(victim),
                    "Saved appearance cannot resume the windup or grant native damage authority");
        } finally { cn.saodg.platform.forge.SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.set(previous); }
        helper.succeed();
    }
    @GameTest(template = "empty")
    public static void damageSequenceRequiresAnObservedHealthDecrease(GameTestHelper helper) {
        var enemy = SaodgRegistries.ENEMY.get().create(helper.getLevel()); enemy.combatPresentation(2, 1);
        long before = enemy.damageSequence(); float health = enemy.getHealth(); enemy.setInvulnerable(true);
        enemy.hurt(helper.getLevel().damageSources().generic(), 1);
        helper.assertTrue(enemy.damageSequence() == before && enemy.getHealth() == health, "Rejected damage cannot interrupt a cast");
        enemy.setInvulnerable(false); enemy.invulnerableTime = 0;
        enemy.hurt(helper.getLevel().damageSources().generic(), 1);
        helper.assertTrue(enemy.getHealth() < health && enemy.damageSequence() > before, "Actual hurt health loss must be observable by the scheduler");
        helper.succeed();
    }
}
