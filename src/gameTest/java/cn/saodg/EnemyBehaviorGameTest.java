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
    public static void tacticalRoleSuppressesNativeMeleeAndDoesNotReloadAWindup(GameTestHelper helper) {
        var enemy = SaodgRegistries.ENEMY.get().create(helper.getLevel()); var victim = EntityType.PIG.create(helper.getLevel());
        helper.assertTrue(enemy != null && victim != null, "Test entities must be constructible");
        enemy.combatPresentation(1, 1); float before = victim.getHealth();
        helper.assertTrue(!enemy.doHurtTarget(victim) && victim.getHealth() == before, "Native zombie melee must not bypass a tactical telegraph");
        CompoundTag stored = new CompoundTag(); enemy.addAdditionalSaveData(stored);
        var loaded = SaodgRegistries.ENEMY.get().create(helper.getLevel()); loaded.readAdditionalSaveData(stored);
        helper.assertTrue(loaded.combatRole() == 1 && loaded.combatState() == 0 && !loaded.doHurtTarget(victim),
                "Saved appearance cannot resume the windup or grant native damage authority");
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
