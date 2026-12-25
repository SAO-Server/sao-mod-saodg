package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.layout.Cell;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.DungeonSounds;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.SaodgRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.*;

@GameTestHolder("saodg_rune_portal")
@PrefixGameTestTemplate(false)
public final class RunePortalEffectsGameTest {
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void openingStrikesOnceWithWindAndKeepsEffectsInsideRun(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer(); var service = InstanceService.require(server);
        var content = service.content(); var level = server.getLevel(InstanceServiceDimension.KEY);
        var blood = content.rooms().values().stream().filter(room -> room.kind() == Layout.Kind.OUTPOST)
                .sorted(Comparator.comparing(cn.saodg.infrastructure.content.DungeonContent.Room::id)).findFirst().orElseThrow();
        var boss = content.rooms().values().stream().filter(room -> room.kind() == Layout.Kind.BOSS)
                .sorted(Comparator.comparing(cn.saodg.infrastructure.content.DungeonContent.Room::id)).findFirst().orElseThrow();
        var runs = RunePortalEffectsGameTest.<InstanceService.RuntimeRun>map(service, "runs");
        var memberships = RunePortalEffectsGameTest.<UUID>map(service, "playerRuns");
        var actors = new ArrayList<CombatGameTest.PortalPeer>();
        var originals = new HashMap<BlockPos, BlockState>(); UUID id = UUID.randomUUID();
        var update = service.encounters().getClass().getDeclaredMethod("updateDoors", InstanceService.RuntimeRun.class); update.setAccessible(true);
        try {
            for (int i = 0; i < 5; i++) { actors.add(CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2 + i, 2, 2)))); }
            for (int rotation = 0; rotation < 4; rotation++) {
                int turn = rotation;
                var room = new Layout.PlacedRoom(0, blood.id(), Layout.Kind.OUTPOST, new Cell(0, 0), rotation, blood.shape().rotate(rotation),
                        blood.template().ports().stream().map(port -> port.rotate(blood.shape(), turn, blood.shape().cellSize())).toList());
                var arena = new Layout.PlacedRoom(1, boss.id(), Layout.Kind.BOSS, Layout.BOSS_ARENA_ORIGIN, 0, boss.shape(), boss.template().ports());
                var layout = new Layout(0, content.hash(), List.of(room, arena), List.of(new Layout.Link(0, "boss_portal", 1, "portal_arrival", true, true)));
                var members = actors.stream().filter(actor -> actor != actors.get(2)).map(actor -> actor.player().getUUID()).toList();
                var record = new RunRecord(id, 2, members, layout, content, content.dungeons().get("saodg:ruins_01"), "trial");
                var run = new InstanceService.RuntimeRun(record, layout, content); runs.put(id, run);
                members.forEach(member -> memberships.put(member, id));
                var cells = service.encounters().bossPortalCells(run);
                for (var at : cells) { originals.putIfAbsent(at, level.getBlockState(at)); level.setBlock(at, Blocks.AIR.defaultBlockState(), 2); }
                double x = (cells.stream().mapToInt(BlockPos::getX).min().orElseThrow() + cells.stream().mapToInt(BlockPos::getX).max().orElseThrow() + 1) / 2.0;
                double z = (cells.stream().mapToInt(BlockPos::getZ).min().orElseThrow() + cells.stream().mapToInt(BlockPos::getZ).max().orElseThrow() + 1) / 2.0;
                int y = cells.stream().mapToInt(BlockPos::getY).min().orElseThrow();
                for (int i = 0; i < actors.size(); i++) {
                    var target = i == 4 ? helper.getLevel() : level;
                    int distance = i == 1 ? 30 : i == 3 ? 60 : 4;
                    ExitPortalGameTest.teleport(service, actors.get(i).player(), target, BlockPos.containing(x, y, z - distance));
                    drain(actors.get(i));
                }
                record.phase = RunPhase.EXPLORING; update.invoke(service.encounters(), run);
                for (var actor : actors) { helper.assertTrue(effects(drain(actor)) == 0, "Closed portal emits no effects"); }
                record.phase = RunPhase.BOSS_READY; record.completed.add(0); record.keys = 1;
                update.invoke(service.encounters(), run);
                for (int i = 0; i < actors.size(); i++) {
                    var packets = drain(actors.get(i));
                    if (i > 1) { helper.assertTrue(effects(packets) == 0, "Exclude outsider, distant and other-dimension players: " + i); continue; }
                    var bolts = packets.stream().filter(ClientboundAddEntityPacket.class::isInstance).map(ClientboundAddEntityPacket.class::cast)
                            .filter(packet -> packet.getType() == EntityType.LIGHTNING_BOLT).toList();
                    helper.assertTrue(bolts.size() == 1 && bolts.get(0).getX() == x && bolts.get(0).getZ() == z
                            && Math.abs(bolts.get(0).getY() - y - .1) < .001, "One bolt hits the rotated aperture's bottom center");
                    helper.assertTrue(level.getEntity(bolts.get(0).getId()) == null, "No server lightning entity can damage, ignite or trigger entity hooks");
                    helper.assertTrue(packets.stream().filter(ClientboundSoundPacket.class::isInstance).map(ClientboundSoundPacket.class::cast)
                            .filter(packet -> packet.getSound().value() == DungeonSounds.Cue.RUNE_PORTAL_OPEN.event()).count() == 1, "One wind cue reaches near and across-hall members");
                    helper.assertTrue(packets.stream().anyMatch(ClientboundLevelParticlesPacket.class::isInstance), "Opening includes sparks and wind particles");
                }
                update.invoke(service.encounters(), run);
                for (var actor : actors) { helper.assertTrue(effects(drain(actor)) == 0, "Repeated refresh never replays opening"); }
                level.setBlock(cells.get(0), Blocks.AIR.defaultBlockState(), 2); update.invoke(service.encounters(), run);
                for (var actor : actors) { helper.assertTrue(effects(drain(actor)) == 0, "Repairing a partial aperture never replays opening"); }
                var eliminated = actors.get(4);
                ExitPortalGameTest.teleport(service, eliminated.player(), level, BlockPos.containing(x, y, z - 4)); drain(eliminated);
                record.eliminated.add(eliminated.player().getUUID());
                cn.saodg.platform.forge.RunePortalEffects.opened(run, level, cells);
                helper.assertTrue(effects(drain(eliminated)) == 0, "An eliminated member beside the portal receives no scene packets");
                actors.forEach(RunePortalEffectsGameTest::drain);
                var first = cells.get(0); level.setBlock(first, Blocks.DIAMOND_BLOCK.defaultBlockState(), 2);
                boolean refused = false;
                try { update.invoke(service.encounters(), run); }
                catch (java.lang.reflect.InvocationTargetException error) { refused = error.getCause() instanceof java.io.IOException; }
                helper.assertTrue(refused && level.getBlockState(first).is(Blocks.DIAMOND_BLOCK), "Foreign content fails before any opening effects");
                for (var actor : actors) { helper.assertTrue(effects(drain(actor)) == 0, "Failed update emits no effects"); }
                level.setBlock(first, SaodgRegistries.BLOOD_PORTAL.get().defaultBlockState(), 2);
                record.phase = RunPhase.BOSS_ACTIVE; update.invoke(service.encounters(), run);
                for (var actor : actors) { helper.assertTrue(effects(drain(actor)) == 0, "Closing emits no opening effects"); }
                helper.assertTrue(record.keys == 1, "Presentation never consumes a key");
                cells.forEach(at -> level.setBlock(at, originals.get(at), 2));
            }
            helper.succeed();
        } finally {
            runs.remove(id); originals.forEach((at, state) -> level.setBlock(at, state, 2));
            for (var actor : actors) {
                memberships.remove(actor.player().getUUID()); server.getPlayerList().remove(actor.player()); actor.channel().finishAndReleaseAll();
            }
        }
    }

    private static List<Object> drain(CombatGameTest.PortalPeer actor) {
        actor.channel().runPendingTasks(); var result = new ArrayList<>(); Object packet;
        while ((packet = actor.channel().readOutbound()) != null) { result.add(packet); }
        return result;
    }

    private static long effects(List<Object> packets) {
        return packets.stream().filter(packet -> packet instanceof ClientboundLevelParticlesPacket || packet instanceof ClientboundSoundPacket
                || packet instanceof ClientboundAddEntityPacket entity && entity.getType() == EntityType.LIGHTNING_BOLT).count();
    }

    @SuppressWarnings("unchecked")
    private static <T> Map<UUID, T> map(Object object, String name) throws Exception {
        var field = object.getClass().getDeclaredField(name); field.setAccessible(true); return (Map<UUID, T>) field.get(object);
    }
}
