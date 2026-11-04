package cn.saodg;

import cn.saodg.domain.encounter.*;
import cn.saodg.infrastructure.content.EncounterProfiles;
import cn.saodg.infrastructure.persistence.*;
import cn.saodg.domain.reward.*;
import cn.saodg.platform.forge.*;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.world.item.*;
import net.minecraftforge.gametest.*;
import java.util.*;

@GameTestHolder("saodg_config")
@PrefixGameTestTemplate(false)
public final class DifficultyProfileGameTest {
    @GameTest(template = "empty", batch = "spawn_policy")
    public static void spatialPolicyPersistsMigratesAndControlsActualCollisionSafePositions(GameTestHelper helper) throws Exception {
        var policy = new SpawnPlacementPolicy(.75, 8, false);
        var tuning = new EncounterTuning("AUTO", 0, 1, 1, true, EncounterProfile.LEGACY, policy);
        var encoded = EncounterTuningCodec.save(tuning);
        helper.assertTrue(EncounterTuningCodec.load(encoded).equals(tuning), "Spatial policy persists exactly");
        for (int version : new int[]{1, 2}) {
            var old = encoded.copy(); old.putInt("version", version); old.remove("placement");
            helper.assertTrue(EncounterTuningCodec.load(old).placement().equals(SpawnPlacementPolicy.LEGACY), "Old runs retain their exact historical placement policy");
        }
        for (String field : List.of("spacing", "avoid_players", "high_ground")) {
            var corrupt = encoded.copy(); corrupt.getCompound("placement").remove(field);
            boolean rejected = false;
            try { EncounterTuningCodec.load(corrupt); } catch (IllegalArgumentException expected) { rejected = true; }
            helper.assertTrue(rejected, "Version 3 never silently repairs missing " + field);
        }
        var invalid = encoded.copy(); invalid.getCompound("placement").putDouble("spacing", Double.NaN);
        boolean rejected = false;
        try { EncounterTuningCodec.load(invalid); } catch (IllegalArgumentException expected) { rejected = true; }
        helper.assertTrue(rejected, "Corrupt spatial bounds fail closed");
        var level = helper.getLevel(); var center = helper.absolutePos(new BlockPos(3, 2, 3));
        var far = center.offset(8, 0, 0); var high = center.offset(4, 3, 0);
        var saved = new HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        for (var point : BlockPos.betweenClosed(center.offset(-2, -1, -2), center.offset(10, 6, 2))) {
            saved.put(point.immutable(), level.getBlockState(point));
        }
        try {
            saved.keySet().forEach(point -> level.setBlock(point, point.getY() == center.getY() - 1
                    ? net.minecraft.world.level.block.Blocks.STONE.defaultBlockState() : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2));
            var mob = SaodgRegistries.ENEMY.get().create(level);
            var lowSpot = new RoomSpawnPlacement.Spot(center, 0, 0);
            var farSpot = new RoomSpawnPlacement.Spot(far, 0, 0);
            var players = List.of(net.minecraft.world.phys.Vec3.atBottomCenterOf(center));
            var chosen = RoomSpawnPlacement.chooseDistributed(level, mob, List.of(lowSpot, farSpot), false, new Random(1), pos -> true,
                    List.of(), new ArrayList<>(), SpawnPlacementPolicy.DEFAULT, players);
            helper.assertTrue(chosen.equals(far), "Wave bodies prefer positions away from living players");
            chosen = RoomSpawnPlacement.chooseDistributed(level, mob, List.of(lowSpot, farSpot), false, new Random(1), pos -> true,
                    List.of(), new ArrayList<>(), new SpawnPlacementPolicy(.15, 16, true), players);
            helper.assertTrue(chosen.equals(far), "If every point is near players, the farthest safe point remains available");
            var prepared = SaodgRegistries.ENEMY.get().create(level);
            prepared.moveTo(center.getX() + 1.5, center.getY(), center.getZ() + .5, 0, 0);
            RoomSpawnPlacement.chooseDistributed(level, mob, List.of(lowSpot), false, new Random(1), pos -> true,
                    List.of(prepared), new ArrayList<>(), SpawnPlacementPolicy.LEGACY, List.of());
            rejected = false;
            try { RoomSpawnPlacement.chooseDistributed(level, mob, List.of(lowSpot), false, new Random(1), pos -> true,
                    List.of(prepared), new ArrayList<>(), policy, List.of()); } catch (java.io.IOException expected) { rejected = true; }
            helper.assertTrue(rejected, "Configured spacing rejects a point whose actual bodies fit but extra spacing does not");
            level.setBlock(high.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 2);
            var highSpot = new RoomSpawnPlacement.Spot(high, 1, 0);
            for (boolean preferHigh : List.of(false, true)) {
                chosen = RoomSpawnPlacement.chooseDistributed(level, mob, List.of(lowSpot, highSpot), true, new Random(1), pos -> true,
                        List.of(), new ArrayList<>(List.of(highSpot)), new SpawnPlacementPolicy(.15, 0, preferHigh), List.of());
                helper.assertTrue(chosen.equals(preferHigh ? high : center), "High-ground toggle changes actual selection without bypassing collision");
            }
            helper.succeed();
        } finally { saved.forEach((point, state) -> level.setBlock(point, state, 2)); }
    }

    @GameTest(template = "empty")
    public static void jsonSnapshotRoundTripsAndVersionOneKeepsLegacyStats(GameTestHelper helper) throws Exception {
        var profile = EncounterProfiles.load("extreme");
        var tuning = new EncounterTuning("AUTO", 0, 2, 2, true, profile, new SpawnPlacementPolicy(.75, 8, false));
        helper.assertTrue(EncounterTuningCodec.load(EncounterTuningCodec.save(tuning)).equals(tuning), "JSON policy survives run persistence");
        var legacy = EncounterTuningCodec.save(tuning); legacy.putInt("version", 1); legacy.remove("profile");
        helper.assertTrue(EncounterTuningCodec.load(legacy).profile().equals(EncounterProfile.LEGACY), "Old runs retain native/authored stats");
        var archer = SaodgRegistries.ARCHER.get().create(helper.getLevel());
        archer.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE).setBaseValue(12);
        var metadata = new CompoundTag(); metadata.putBoolean("tuned_arrows", true); archer.getPersistentData().put("saodg", metadata);
        var arrowFactory = cn.saodg.platform.forge.entity.DungeonArcher.class.getDeclaredMethod("getArrow", ItemStack.class, float.class);
        arrowFactory.setAccessible(true);
        var arrow = (net.minecraft.world.entity.projectile.AbstractArrow) arrowFactory.invoke(archer, new ItemStack(Items.ARROW), 1F);
        helper.assertTrue(Math.abs(arrow.getBaseDamage() - 4) < .001, "Configured attack reaches the actual arrow");
        var giant = SaodgRegistries.END_GOLEM.get().create(helper.getLevel());
        helper.assertTrue(giant.getBbHeight() >= 6 && giant.getBbWidth() >= 2.4F, "Giant has real collision dimensions");
        var instances = cn.saodg.application.InstanceService.require(helper.getLevel().getServer());
        var content = instances.content(); var dungeon = content.dungeons().get("saodg:ruins_01");
        var layout = new cn.saodg.domain.layout.LayoutGenerator().generate(81, content.hash(), dungeon.sequences().get("extreme"), content.pool(dungeon));
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(UUID.randomUUID()), layout, content, dungeon, "extreme");
        record.encounterTuning = tuning;
        record.nativeEntities = true;
        for (String type : java.util.stream.Stream.concat(NativeEncounterIds.ORDINARY.stream(), NativeEncounterIds.MINIBOSSES.stream()).toList()) {
            var registration = new RunRecord.ManagedEntity(UUID.randomUUID(), UUID.randomUUID(), 0, type, false, true,
                    NativeEncounterIds.MINIBOSSES.contains(type), "a".repeat(64));
            record.managed.put(registration.id(), registration);
        }
        helper.assertTrue(RunRecord.load(record.save()).encounterTuning.equals(tuning), "Entire run readback retains combat and spatial policies");
        helper.assertTrue(RunRecord.load(record.save()).managed.equals(record.managed), "Expanded ordinary/miniboss identities and birth fingerprints survive persistence");
        var unapproved = record.save(); unapproved.putBoolean("native_entities", false);
        boolean rejected = false;
        try { RunRecord.load(unapproved); } catch (java.io.IOException error) { rejected = true; }
        helper.assertTrue(rejected, "A restored native roster still requires its frozen native policy");
        var run = new cn.saodg.application.InstanceService.RuntimeRun(record, layout, content);
        var apply = cn.saodg.application.EncounterService.class.getDeclaredMethod("applyProfile", cn.saodg.application.InstanceService.RuntimeRun.class,
                net.minecraft.world.entity.Mob.class, String.class, int.class); apply.setAccessible(true);
        apply.invoke(instances.encounters(), run, giant, "ordinary", 5);
        helper.assertTrue(Math.abs(giant.getMaxHealth() - 690) < .01, "Extreme giant uses type HP, TOML multiplier and room growth");
        helper.assertTrue(Math.abs(giant.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) - 48.4) < .01,
                "Extreme giant attack uses the frozen policy");
        helper.succeed();
    }
    @GameTest(template = "empty", batch = "giant_space")
    public static void giantNeedsFullHeightAndSmallFallbackFitsLowCeiling(GameTestHelper helper) throws Exception {
        var level = helper.getLevel(); var center = helper.absolutePos(new BlockPos(3, 2, 3));
        var saved = new HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        for (var point : BlockPos.betweenClosed(center.offset(-2, -1, -2), center.offset(2, 6, 2))) {
            saved.put(point.immutable(), level.getBlockState(point));
        }
        try {
            saved.keySet().forEach(point -> level.setBlock(point, point.getY() == center.getY() - 1
                    ? net.minecraft.world.level.block.Blocks.STONE.defaultBlockState() : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2));
            var giant = SaodgRegistries.END_GOLEM.get().create(level);
            var survey = List.of(new RoomSpawnPlacement.Spot(center, 0, 0));
            RoomSpawnPlacement.chooseDistributed(level, giant, survey, false, new Random(1), pos -> true, List.of(), new ArrayList<>());
            helper.assertTrue(level.noCollision(giant), "Six-block giant fits a genuinely open platform");
            level.setBlock(center.above(3), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 2);
            boolean rejected = false;
            try { RoomSpawnPlacement.chooseDistributed(level, giant, survey, false, new Random(1), pos -> true, List.of(), new ArrayList<>()); }
            catch (java.io.IOException expected) { rejected = true; }
            helper.assertTrue(rejected, "Low ceiling rejects the giant instead of clipping it");
            var fallback = SaodgRegistries.ENEMY.get().create(level);
            RoomSpawnPlacement.chooseDistributed(level, fallback, survey, false, new Random(1), pos -> true, List.of(), new ArrayList<>());
            helper.assertTrue(level.noCollision(fallback), "The audited small body still fits");
            helper.succeed();
        } finally { saved.forEach((point, state) -> level.setBlock(point, state, 2)); }
    }
    @GameTest(template = "empty", batch = "level_mementos")
    public static void levelMementosShareReceiptAndFullInventoryRollsBack(GameTestHelper helper) throws Exception {
        var peer = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2, 2, 2)));
        var player = peer.player();
        try {
            player.getInventory().clearContent();
            var port = new NativeRewardTransactionPort(PlayerSaveBarrier.nativeFiles(player.server));
            var operation = new RewardOperation(UUID.randomUUID(), UUID.randomUUID(), player.getUUID(), RewardOperation.Kind.BASE,
                    Map.of("base", new RewardPayload("memento-test", "base", List.of(), 450, 0)), RewardOperation.State.INTENT, "base", 1);
            for (int i = 0; i < 36; i++) { player.getInventory().items.set(i, new ItemStack(Items.COBBLESTONE, 64)); }
            boolean rejected = false;
            try { port.prepare(player, operation); } catch (IllegalStateException expected) { rejected = true; }
            helper.assertTrue(rejected && NativeRewardTransactionPort.dungeonData(player).getCompound("progress").getLong("dungeon_xp") == 0,
                    "Full inventory cannot consume XP or souvenirs");
            player.getInventory().clearContent();
            var plan = port.prepare(player, operation); plan.apply();
            boolean duplicate = false;
            try { plan.apply(); } catch (IllegalStateException expected) { duplicate = true; }
            helper.assertTrue(duplicate, "Replayed plan cannot duplicate the reward");
            helper.assertTrue(player.getInventory().items.stream().filter(s -> s.is(SaodgRegistries.LEVEL_MEMENTO.get())).count() == 2, "Crossing levels 2 and 3 grants one souvenir per level");
            helper.assertTrue(port.receipt(player, operation) == cn.saodg.api.RewardTransactionPort.Receipt.MATCH, "Same transaction receipt covers souvenirs and XP");
            player.getInventory().items.forEach(s -> { if (s.is(SaodgRegistries.LEVEL_MEMENTO.get())) { helper.assertTrue(s.getTag().getUUID("saodg_owner").equals(player.getUUID()), "Souvenir records recipient"); } });
            helper.succeed();
        } finally { player.server.getPlayerList().remove(player); peer.channel().close(); }
    }
}
