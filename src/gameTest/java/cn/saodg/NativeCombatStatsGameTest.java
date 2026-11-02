package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.progression.DungeonLevel;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.*;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.level.GameType;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import java.util.*;

@GameTestHolder("saodg_population")
@PrefixGameTestTemplate(false)
public final class NativeCombatStatsGameTest {
    @GameTest(template = "empty")
    public static void preparationPreservesNativeAttributesModifiersAndSupportStats(GameTestHelper helper) {
        var world = helper.getLevel();
        var bodies = java.util.List.of(
                net.minecraft.world.entity.EntityType.ZOMBIE.create(world),
                net.minecraft.world.entity.EntityType.SPIDER.create(world),
                net.minecraft.world.entity.EntityType.VINDICATOR.create(world),
                net.minecraft.world.entity.EntityType.RAVAGER.create(world),
                net.minecraft.world.entity.EntityType.SKELETON.create(world),
                SaodgRegistries.ARCHER.get().create(world), SaodgRegistries.BRUTE.get().create(world));
        for (var enemy : bodies) {
            var health = enemy.getAttribute(Attributes.MAX_HEALTH);
            health.setBaseValue(137);
            health.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(
                    UUID.randomUUID(), "external native growth", .25, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.MULTIPLY_TOTAL));
            var before = enemy.getAttributes().save(); double expected = enemy.getMaxHealth();
            RoomEnemyTypes.prepareCombatStats(enemy, 9999, 999);
            helper.assertTrue(enemy.getAttributes().save().equals(before) && Math.abs(enemy.getMaxHealth() - expected) < .001,
                    "Native attributes and external modifiers must survive unchanged: " + enemy.getType());
            helper.assertTrue(enemy.getHealth() == enemy.getMaxHealth(), "New native body starts at its own full health");
        }
        var construct = SaodgRegistries.ENEMY.get().create(world);
        RoomEnemyTypes.prepareCombatStats(construct, 73, 9);
        helper.assertTrue(construct.getMaxHealth() == 73 && construct.getAttributeValue(Attributes.ATTACK_DAMAGE) == 9,
                "Own constructs retain authored stats without a clamp or party/role multiplier");
        var archer = SaodgRegistries.ARCHER.get().create(world); var skeleton = net.minecraft.world.entity.EntityType.SKELETON.create(world);
        var brute = SaodgRegistries.BRUTE.get().create(world); var ravager = net.minecraft.world.entity.EntityType.RAVAGER.create(world);
        for (var attribute : java.util.List.of(Attributes.MAX_HEALTH, Attributes.ARMOR, Attributes.ARMOR_TOUGHNESS)) {
            helper.assertTrue(archer.getAttributeValue(attribute) == skeleton.getAttributeValue(attribute)
                            && brute.getAttributeValue(attribute) == ravager.getAttributeValue(attribute),
                    "Support mobs must inherit native health and armor");
        }
        helper.assertTrue(brute.getAttributeValue(Attributes.ATTACK_DAMAGE) == ravager.getAttributeValue(Attributes.ATTACK_DAMAGE),
                "Brute retains native ravager attack");
        helper.assertTrue(archer.getAttribute(Attributes.ATTACK_DAMAGE) != null && archer.getAttributeValue(Attributes.ATTACK_DAMAGE) == 3,
                "Independent SAODG archer exposes its declared base attack for frozen profile tuning and arrows");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void dungeonLevelsDoNotModifyPlayerOrNativeProjectileDamage(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server); var content = runtime.content();
        var world = server.getLevel(InstanceServiceDimension.KEY); var definition = content.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(54321, content.hash(), definition.sequences().get("trial"), content.pool(definition));
        var entrance = layout.rooms().get(0); var room = content.rooms().get(entrance.definitionId());
        var at = StructurePlacer.world(3, entrance, room, room.arrival());
        world.setChunkForced(at.getX() >> 4, at.getZ() >> 4, true); world.getChunk(at);
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(world.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(at.getX() >> 4, at.getZ() >> 4)), "Waiting for test chunk"))
                .thenExecute(() -> {
                    try { verify(helper, runtime, layout, at); }
                    catch (Exception error) { cn.saodg.bootstrap.Saodg.LOGGER.error("Native combat stats fixture", error); helper.fail("Native combat stats: " + error); }
                    finally { world.setChunkForced(at.getX() >> 4, at.getZ() >> 4, false); }
                }).thenSucceed();
    }

    @SuppressWarnings("unchecked")
    private static void verify(GameTestHelper helper, InstanceService runtime, Layout layout, net.minecraft.core.BlockPos at) throws Exception {
        var server = helper.getLevel().getServer(); var world = server.getLevel(InstanceServiceDimension.KEY);
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        var channel = new io.netty.channel.embedded.EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
        connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(net.minecraft.network.ConnectionProtocol.PLAY);
        net.minecraftforge.network.NetworkHooks.registerServerLoginChannel(connection,
                new net.minecraft.network.protocol.handshake.ClientIntentionPacket("scaling-test", 0, net.minecraft.network.ConnectionProtocol.LOGIN));
        var player = new ServerPlayer(server, helper.getLevel(), new com.mojang.authlib.GameProfile(UUID.randomUUID(), "saodg_scaling"));
        server.getPlayerList().placeNewPlayer(connection, player); player.setGameMode(GameType.SURVIVAL);
        var travel = InstanceService.class.getDeclaredMethod("controlledTeleport", ServerPlayer.class,
                net.minecraft.server.level.ServerLevel.class, double.class, double.class, double.class, float.class, float.class);
        travel.setAccessible(true); travel.invoke(runtime, player, world, at.getX() + .5, (double) at.getY(), at.getZ() + .5, 0F, 0F);
        var persisted = new CompoundTag(); var own = new CompoundTag(); var progress = new CompoundTag();
        progress.putLong("dungeon_xp", DungeonLevel.threshold(DungeonLevel.MAX_LEVEL)); own.put("progress", progress); persisted.put("saodg", own);
        player.getPersistentData().put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG, persisted);
        var record = new RunRecord(UUID.randomUUID(), 3, List.of(player.getUUID()), layout, runtime.content(), runtime.content().dungeons().get("saodg:ruins_01"), "trial");
        record.phase = RunPhase.EXPLORING; var run = new InstanceService.RuntimeRun(record, layout, runtime.content());
        var runsField = InstanceService.class.getDeclaredField("runs"); runsField.setAccessible(true);
        var runs = (Map<UUID, InstanceService.RuntimeRun>) runsField.get(runtime);
        var playersField = InstanceService.class.getDeclaredField("playerRuns"); playersField.setAccessible(true);
        var players = (Map<UUID, UUID>) playersField.get(runtime);
        var enemy = SaodgRegistries.ARCHER.get().create(world); enemy.moveTo(player.getX() + 1, player.getY(), player.getZ(), 0, 0);
        enemy.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(4); enemy.setNoAi(true);
        Arrow arrow = null;
        try {
            runs.put(record.id, run); players.put(player.getUUID(), record.id); runtime.encounters().entered(run);
            runtime.registerEnemy(run, new RunRecord.ManagedEntity(enemy.getUUID(), UUID.randomUUID(), 0, "saodg:ruins_archer", false));
            helper.assertTrue(runtime.addRegisteredEnemy(run, enemy), "Own archer must enter the managed registry");
            var attributesBefore = player.getAttributes().save(); var dataBefore = player.getPersistentData().copy();
            var outgoing = new LivingHurtEvent(enemy, world.damageSources().playerAttack(player), 10);
            MinecraftForge.EVENT_BUS.post(outgoing);
            helper.assertTrue(Math.abs(outgoing.getAmount() - 10) < .001, "Capped dungeon level must not multiply outgoing damage: actual=" + outgoing.getAmount()
                    + ", owner=" + runtime.ownerOf(player) + ", canAct=" + runtime.canAct(player.getUUID()) + ", legal=" + runtime.encounters().legalPosition(run, player));
            var incoming = new LivingHurtEvent(player, world.damageSources().mobAttack(enemy), 10000);
            MinecraftForge.EVENT_BUS.post(incoming);
            helper.assertTrue(Math.abs(incoming.getAmount() - 10000) < .001, "Native incoming damage must not be capped or divided");
            arrow = new Arrow(world, enemy); arrow.moveTo(enemy.getX(), enemy.getY() + 1, enemy.getZ());
            helper.assertTrue(world.addFreshEntity(arrow) && runtime.projectiles().runId(arrow) != null, "Archer arrow needs a real provenance lease");
            var shot = new LivingHurtEvent(player, world.damageSources().arrow(arrow, enemy), 10000);
            MinecraftForge.EVENT_BUS.post(shot);
            helper.assertTrue(Math.abs(shot.getAmount() - incoming.getAmount()) < .001, "Native bow damage must not be capped or divided");
            // A second level value must produce the same result, independent of the XP owner's curve.
            progress.putLong("dungeon_xp", 0);
            var lowLevel = new LivingHurtEvent(enemy, world.damageSources().playerAttack(player), 10);
            MinecraftForge.EVENT_BUS.post(lowLevel);
            helper.assertTrue(lowLevel.getAmount() == 10, "Low and capped dungeon levels must preserve the same damage");
            player.getPersistentData().put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG,
                    dataBefore.getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG).copy());
            var canceled = new LivingHurtEvent(enemy, world.damageSources().playerAttack(player), 10); canceled.setCanceled(true);
            MinecraftForge.EVENT_BUS.post(canceled); helper.assertTrue(canceled.getAmount() == 10, "Canceled hits remain untouched");
            helper.assertTrue(player.getAttributes().save().equals(attributesBefore) && player.getPersistentData().equals(dataBefore), "Combat must not write permanent stats or XP");
            record.phase = RunPhase.SETTLING;
            var outside = new LivingHurtEvent(enemy, world.damageSources().playerAttack(player), 10); MinecraftForge.EVENT_BUS.post(outside);
            helper.assertTrue(outside.getAmount() == 10, "No multiplier after combat ends");
        } finally {
            if (arrow != null) { arrow.discard(); } enemy.discard(); runtime.encounters().closed(record.id, record.members);
            var entities = InstanceService.class.getDeclaredField("entityRuns"); entities.setAccessible(true); ((Map<?, ?>) entities.get(runtime)).remove(enemy.getUUID());
            players.remove(player.getUUID()); runs.remove(record.id); server.getPlayerList().remove(player); channel.close(); runtime.checkpoint();
        }
    }
}
