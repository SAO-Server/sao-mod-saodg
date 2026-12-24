package cn.saodg;

import cn.saodg.application.EnemyCombatService;
import cn.saodg.application.InstanceService;
import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.domain.encounter.EnemyBehavior;
import cn.saodg.domain.layout.Cell;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.CombatEffects;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.SaodgNetwork;
import cn.saodg.platform.forge.SaodgRegistries;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Peers here have no effects channel, so every assertion also covers the vanilla-particle fallback. */
@GameTestHolder("saodg_combat_effects")
@PrefixGameTestTemplate(false)
public final class CombatEffectsGameTest {
    private static final int SLOT = 2;
    private static Layout.PlacedRoom room(InstanceService service) {
        var hall = service.content().rooms().get("saodg:fixed/rune_blood_hall");
        return new Layout.PlacedRoom(0, hall.id(), Layout.Kind.OUTPOST, new Cell(0, 0), 0, hall.shape(), hall.template().ports());
    }
    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void windupShowsOneCueAndOneOutcomeOnlyToTheRun(GameTestHelper helper) {
        var server = helper.getLevel().getServer(); var level = server.getLevel(InstanceServiceDimension.KEY);
        var center = cn.saodg.platform.forge.StructurePlacer.origin(SLOT, room(InstanceService.require(server))).offset(24, 20, 24); var chunk = new net.minecraft.world.level.ChunkPos(center);
        boolean forced = level.getForcedChunks().contains(chunk.toLong()); level.setChunkForced(chunk.x, chunk.z, true); level.getChunk(chunk.x, chunk.z);
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(level.areEntitiesLoaded(chunk.toLong()), "Waiting for entity index"))
                .thenExecute(() -> {
                    try { verify(helper, center); }
                    catch (java.lang.reflect.InvocationTargetException error) { throw new net.minecraft.gametest.framework.GameTestAssertException("Tactical tick failed: " + error.getCause()); }
                    catch (net.minecraft.gametest.framework.GameTestAssertException error) { throw error; }
                    catch (Exception error) { throw new net.minecraft.gametest.framework.GameTestAssertException("Combat effects: " + error); }
                    finally { level.setChunkForced(chunk.x, chunk.z, forced); }
                }).thenSucceed();
    }

    private static void verify(GameTestHelper helper, BlockPos center) throws Exception {
        var server = helper.getLevel().getServer(); var service = InstanceService.require(server); var content = service.content();
        var level = server.getLevel(InstanceServiceDimension.KEY);
        var runs = CombatEffectsGameTest.<InstanceService.RuntimeRun>map(service, "runs"); var memberships = CombatEffectsGameTest.<UUID>map(service, "playerRuns");
        var actors = new ArrayList<CombatGameTest.PortalPeer>(); var originals = new HashMap<BlockPos, BlockState>(); UUID id = UUID.randomUUID();
        var enemy = SaodgRegistries.ENEMY.get().create(level); var tactics = service.encounters().enemyCombat();
        try {
            for (int i = 0; i < 2; i++) { actors.add(CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2 + i, 2, 2)))); }
            var layout = new Layout(0, content.hash(), List.of(room(service)), List.of());
            var member = actors.get(0).player(); var outsider = actors.get(1).player();
            var record = new RunRecord(id, SLOT, List.of(member.getUUID()), layout, content, content.dungeons().get("saodg:ruins_01"), "trial");
            record.phase = RunPhase.EXPLORING; var run = new InstanceService.RuntimeRun(record, layout, content);
            runs.put(id, run); memberships.put(member.getUUID(), id); service.encounters().entered(run);
            for (var at : BlockPos.betweenClosed(center.offset(-5, -1, -5), center.offset(5, 3, 5))) {
                originals.put(at.immutable(), level.getBlockState(at));
                level.setBlock(at, at.getY() < center.getY() ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), 2);
            }
            ExitPortalGameTest.teleport(service, member, level, center.offset(0, 0, 2)); ExitPortalGameTest.teleport(service, outsider, level, center.offset(1, 0, 2));
            member.setGameMode(GameType.SURVIVAL); member.setHealth(member.getMaxHealth());
            // This test runs inside one server tick, so vanilla's join protection would never count down by itself.
            var grace = ServerPlayer.class.getDeclaredField("spawnInvulnerableTime"); grace.setAccessible(true); grace.setInt(member, 0); member.hasChangedDimension();
            enemy.moveTo(center.getX() + .5, center.getY(), center.getZ() + .5, 0, 0); enemy.setNoAi(false);
            service.registerEnemy(run, new RunRecord.ManagedEntity(enemy.getUUID(), UUID.randomUUID(), 0, "saodg:ruins_enemy", false, true));
            helper.assertTrue(service.addRegisteredEnemy(run, enemy), "Enemy must join as a registered run entity");

            helper.assertTrue(service.encounters().canDamage(enemy, member), "The registered enemy must be allowed to hit the member");

            var behavior = new EnemyBehavior(EnemyBehavior.Role.VANGUARD, 20, 30, 8, 3, .5, 50, 1, .2, true);
            tactics.register(run, 0, enemy, behavior); actors.forEach(CombatEffectsGameTest::drain);
            var tick = EnemyCombatService.class.getDeclaredMethod("tick", InstanceService.RuntimeRun.class, controller(tactics, enemy.getUUID()).getClass(), long.class); tick.setAccessible(true);
            long now = server.getTickCount() + 20; var controller = controller(tactics, enemy.getUUID());
            helper.assertTrue(!SaodgNetwork.showsCombatEffects(member), "Test peers must exercise the fallback");

            tick.invoke(tactics, run, controller, now); var opening = drain(actors.get(0));
            int outline = AttackZone.of(behavior).outline(.75).size();
            helper.assertTrue(sounds(opening, SoundEvents.ENDER_DRAGON_FLAP) == 1, "Windup starts with one positioned sound of its role");
            helper.assertTrue(chats(opening) == 1, "The first windup of a role explains the answer once");
            helper.assertTrue(particles(opening) == outline, "Fallback draws the hit area once, was " + particles(opening) + " of " + outline);
            for (int i = 1; i < 20; i++) { tick.invoke(tactics, run, controller, now + i); }
            var waiting = drain(actors.get(0));
            helper.assertTrue(particles(waiting) == outline * 4 && waiting.stream().noneMatch(ClientboundSoundPacket.class::isInstance), "Fallback refreshes every fourth tick and stays silent, was " + particles(waiting));
            tick.invoke(tactics, run, controller, now + 20); var impact = drain(actors.get(0));
            helper.assertTrue(sounds(impact, SoundEvents.PLAYER_ATTACK_SWEEP) == 1 && particles(impact) > 0 && particles(impact) < 8, "Impact is one short burst with one sound");
            helper.assertTrue(member.getHealth() < member.getMaxHealth(), "Presentation must accompany the real hit");
            for (int i = 21; i < 50; i++) { tick.invoke(tactics, run, controller, now + i); }
            helper.assertTrue(effects(drain(actors.get(0))) == 0, "Nothing lingers through recovery");

            tick.invoke(tactics, run, controller, now + 50); tick.invoke(tactics, run, controller, now + 51); var again = drain(actors.get(0));
            helper.assertTrue(sounds(again, SoundEvents.ENDER_DRAGON_FLAP) == 1 && chats(again) == 0, "Later windups are heard and seen, not written to chat");
            member.setHealth(member.getMaxHealth()); enemy.invulnerableTime = 0; enemy.setHealth(enemy.getHealth() - 1);
            tick.invoke(tactics, run, controller, now + 52); var broken = drain(actors.get(0));
            helper.assertTrue(sounds(broken, SoundEvents.SHIELD_BREAK) == 1 && sounds(broken, SoundEvents.PLAYER_ATTACK_SWEEP) == 0 && particles(broken) == 1, "Interrupt breaks once and never also lands");
            helper.assertTrue(member.getHealth() == member.getMaxHealth(), "An interrupted attack deals no damage");

            // The same attack again, this time into a raised shield.
            member.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD)); member.setYRot(180); member.setYHeadRot(180); member.startUsingItem(InteractionHand.OFF_HAND);
            var held = net.minecraft.world.entity.LivingEntity.class.getDeclaredField("useItemRemaining"); held.setAccessible(true); held.setInt(member, held.getInt(member) - 10); member.invulnerableTime = 0;
            helper.assertTrue(member.isBlocking() && !SaodgNetwork.shows(member, CombatEffect.Kind.BLOCK), "The shield must be up and the peer without the block channel");
            long guarded = now + 53; drain(actors.get(0)); while (guarded < now + 200 && sounds(drain(actors.get(0)), SoundEvents.ENDER_DRAGON_FLAP) == 0) { tick.invoke(tactics, run, controller, guarded++); }
            for (int i = 0; i < 19; i++) { tick.invoke(tactics, run, controller, guarded++); } helper.assertTrue(crits(drain(actors.get(0))).isEmpty(), "Nothing is blocked before the blow lands");
            tick.invoke(tactics, run, controller, guarded++); var stopped = drain(actors.get(0)); var shield = crits(stopped);
            helper.assertTrue(member.getHealth() == member.getMaxHealth() && sounds(stopped, SoundEvents.PLAYER_ATTACK_SWEEP) == 1, "The shield takes the whole blow, health was " + member.getHealth());
            helper.assertTrue(shield.size() == 1 && Math.abs(shield.get(0).getY() - member.getY() - CombatEffect.GUARD_HEIGHT) < .01 && shield.get(0).getZ() < member.getZ(), "One burst at the shield, on the attacker's side, was " + shield.size());
            member.stopUsingItem(); enemy.invulnerableTime = 0;

            CombatEffects.burst(run, enemy, CombatEffect.Kind.PHASE, CombatEffect.Style.ENRAGE, 8, 20);
            helper.assertTrue(particles(drain(actors.get(0))) == 2, "Bursts stay within two packets");
            // Vanilla itself broadcasts the struck player's grunt; nothing else may reach someone outside the run.
            var leaked = drain(actors.get(1)).stream().filter(packet -> packet instanceof ClientboundLevelParticlesPacket
                            || packet instanceof ClientboundSoundPacket cue && cue.getSound().value() != SoundEvents.PLAYER_HURT)
                    .map(packet -> packet instanceof ClientboundSoundPacket cue ? cue.getSound().value().getLocation().toString()
                            : ((ClientboundLevelParticlesPacket) packet).getParticle().writeToString()).toList();
            helper.assertTrue(leaked.isEmpty(), "A bystander outside the run received " + leaked);
        } finally {
            tactics.close(id); enemy.discard(); runs.remove(id); originals.forEach((at, state) -> level.setBlock(at, state, 2));
            CombatEffectsGameTest.<UUID>map(service, "entityRuns").remove(enemy.getUUID());
            for (var actor : actors) { memberships.remove(actor.player().getUUID()); server.getPlayerList().remove(actor.player()); actor.channel().finishAndReleaseAll(); }
        }
    }

    private static Object controller(EnemyCombatService tactics, UUID enemy) throws Exception { return CombatEffectsGameTest.<Object>map(tactics, "controllers").get(enemy); }
    private static List<Object> drain(CombatGameTest.PortalPeer actor) {
        actor.channel().runPendingTasks(); var result = new ArrayList<>(); Object packet;
        while ((packet = actor.channel().readOutbound()) != null) { result.add(packet); }
        return result;
    }
    private static long particles(List<Object> packets) { return packets.stream().filter(ClientboundLevelParticlesPacket.class::isInstance).count(); }
    private static List<ClientboundLevelParticlesPacket> crits(List<Object> packets) {
        return packets.stream().filter(ClientboundLevelParticlesPacket.class::isInstance).map(ClientboundLevelParticlesPacket.class::cast).filter(packet -> packet.getParticle() == ParticleTypes.CRIT).toList();
    }
    private static long sounds(List<Object> packets, SoundEvent sound) {
        return packets.stream().filter(packet -> packet instanceof ClientboundSoundPacket cue && cue.getSound().value() == sound).count();
    }
    private static long chats(List<Object> packets) { return packets.stream().filter(net.minecraft.network.protocol.game.ClientboundSystemChatPacket.class::isInstance).count(); }
    private static long effects(List<Object> packets) { return packets.stream().filter(packet -> packet instanceof ClientboundLevelParticlesPacket || packet instanceof ClientboundSoundPacket).count(); }
    @SuppressWarnings("unchecked") private static <T> Map<UUID, T> map(Object object, String name) throws Exception {
        var field = object.getClass().getDeclaredField(name); field.setAccessible(true); return (Map<UUID, T>) field.get(object);
    }
}
