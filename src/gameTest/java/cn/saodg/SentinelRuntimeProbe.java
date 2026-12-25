package cn.saodg;

import cn.saodg.application.EncounterService;
import cn.saodg.domain.encounter.SentinelCharge;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Observes the production scheduler; does not invoke its attacks or inject player damage. */
final class SentinelRuntimeProbe {
    private final long started;
    private Vec3 origin;
    private Vec3 target;
    private Vec3 previous;
    private int steps;
    private int hits;
    private boolean done;
    private boolean firstVerified;
    private final java.util.List<net.minecraft.core.BlockPos> wall = new java.util.ArrayList<>();

    SentinelRuntimeProbe(GameTestHelper helper, DungeonEnemy boss, ServerPlayer player) {
        started = player.server.getTickCount(); origin = boss.position(); previous = origin;
        target = origin.add(0, 0, 4);
        helper.assertTrue(ReturnLocation.safe((net.minecraft.server.level.ServerLevel) boss.level(), target.x, target.y, target.z),
                "The real boss room must provide the chosen test lane");
        player.teleportTo(target.x, target.y, target.z); player.setHealth(player.getMaxHealth()); player.invulnerableTime = 0;
    }

    boolean done() { return done; }

    void tick(GameTestHelper helper, DungeonEnemy boss, EncounterService.BossRuntime state, ServerPlayer player) {
        if (done) { return; }
        helper.assertTrue(player.server.getTickCount() - started < 700, "The production second-phase scheduler must actually charge twice");
        double moved = boss.position().distanceTo(previous);
        helper.assertTrue(moved <= 6 / 12D * SentinelCharge.RUN + .00001, "The configured six-block/twelve-tick charge cannot teleport or catch up");
        if (moved > .00001) {
            steps++; double expected = 6 * (SentinelCharge.covered(steps / 12D) - SentinelCharge.covered((steps - 1) / 12D));
            helper.assertTrue(Math.abs(moved - expected) < .00001 && Math.abs(boss.getX() - origin.x) < .00001,
                    "Every observed charge step must follow its fixed direction and gather speed as announced: step " + steps + " covered " + moved + " instead of " + expected);
        }
        if (player.getHealth() < player.getMaxHealth()) {
            helper.assertTrue(player.getLastDamageSource() != null && player.getLastDamageSource().getEntity() == boss,
                    "The health decrease must come from the actual registered sentinel");
            if (steps > 0) { hits++; }
            player.setHealth(player.getMaxHealth());
        }
        // Fix the test target in the lane and remove native hurt cooldown so it cannot conceal duplicate attempts.
        player.teleportTo(target.x, target.y, target.z); player.setDeltaMovement(Vec3.ZERO); player.invulnerableTime = 0;
        previous = boss.position();
        if (firstVerified && moved > .00001 && wall.isEmpty()) {
            var center = net.minecraft.core.BlockPos.containing(origin.add(0, 0, 2));
            for (int dx = -2; dx <= 2; dx++) { for (int dy = 0; dy < 3; dy++) {
                var pos = center.offset(dx, dy, 0);
                helper.assertTrue(boss.level().getBlockState(pos).isAir(), "The dynamic obstacle must occupy only known empty test space");
                wall.add(pos);
            } }
            wall.forEach(pos -> boss.level().setBlock(pos, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 2 | 16));
        }
        if (firstVerified && !wall.isEmpty() && state.combat.diagnostic(player.server.getTickCount()).equals("RECOVERY")) {
            helper.assertTrue(steps > 0 && steps < 12 && hits == 0 && boss.getBoundingBox().maxZ <= origin.z + 2.00001,
                    "An obstacle inserted after movement starts must stop the charge before the wall and prevent hits behind it");
            wall.forEach(pos -> {
                helper.assertTrue(boss.level().getBlockState(pos).is(net.minecraft.world.level.block.Blocks.STONE), "Only the test's unchanged wall may be removed");
                boss.level().setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2 | 16);
            });
            done = true; return;
        }
        if (boss.position().distanceTo(origin) >= 5.99999) {
            helper.assertTrue(steps == 12 && hits == 1, "A complete production charge needs twelve steps and exactly one actual hit");
            helper.assertTrue(state.combat.diagnostic(player.server.getTickCount()).equals("RECOVERY"), "Completed charge must enter its explicit recovery");
            helper.assertTrue(!firstVerified, "The second charge cannot cross the inserted wall");
            firstVerified = true; origin = boss.position(); target = origin.add(0, 0, 4); previous = origin; steps = 0; hits = 0;
            helper.assertTrue(ReturnLocation.safe((net.minecraft.server.level.ServerLevel) boss.level(), target.x, target.y, target.z), "The second test lane must also be safe");
            player.teleportTo(target.x, target.y, target.z);
        }
    }
}
