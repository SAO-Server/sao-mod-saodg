package cn.saodg;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.instance.SlotAllocator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.CleanupJob;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.SaodgConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Opt-in fault at the real Forge dimension-change callback inside the first admission teleport. */
final class TransferRecoveryFixture {
    static void prepare(GameTestHelper helper, AtomicNbtStore marker, Path directory) throws Exception {
        check(marker.load() == null && !Files.exists(directory.resolve("recovery-passed.json")), "Never reuse an admission experiment");
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        check(runtime.runs().isEmpty() && runtime.pendingReturns() == 0, "Admission experiment requires a fresh world");
        SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(true); SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(false);
        SaodgConfig.GENERATION_TIMEOUT_TICKS.set(1800);
        helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(true, server);
        List<ProcessRecoveryGameTest.Actor> actors = new ArrayList<>(); var members = new ListTag();
        for (int index = 0; index < 2; index++) {
            var actor = ProcessRecoveryGameTest.login(server, UUID.randomUUID()); actors.add(actor); var player = actor.player();
            var home = new BlockPos(1000 + index * 4, 70, 1000);
            helper.getLevel().setBlock(home.below(), Blocks.STONE.defaultBlockState(), 2);
            helper.getLevel().setBlock(home, Blocks.AIR.defaultBlockState(), 2); helper.getLevel().setBlock(home.above(), Blocks.AIR.defaultBlockState(), 2);
            player.teleportTo(helper.getLevel(), home.getX() + .5, home.getY(), home.getZ() + .5, 27 + index * 2, 13 + index * 2);
            player.setGameMode(index == 0 ? GameType.CREATIVE : GameType.SURVIVAL);
            var stack = new ItemStack(Items.DIAMOND, 3 + index * 2); stack.getOrCreateTag().putUUID("transfer_fixture_owner", player.getUUID());
            player.getInventory().setItem(0, stack);
            long wallet = 456789L + index;
            var persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG); persisted.putLong("sao_kol_balance", wallet);
            player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
            var expected = new CompoundTag(); expected.putUUID("player", player.getUUID()); expected.put("home", ReturnLocation.capture(player).save());
            expected.put("inventory", player.getInventory().save(new ListTag())); expected.putLong("wallet", wallet); members.add(expected);
        }
        server.saveEverything(false, true, true);
        var leader = actors.get(0).player(); runtime.createLobby(leader, "trial"); var lobby = runtime.invite(leader, actors.get(1).player());
        lobby = runtime.joinLobby(actors.get(1).player(), leader.getUUID());
        for (var actor : actors) { runtime.confirm(actor.player(), lobby.revision()); }
        UUID runId = runtime.startLobby(leader, lobby.revision(), 88413L);
        Throwable[] callbackFailure = {null};
        Consumer<PlayerEvent.PlayerChangedDimensionEvent> listener = event -> {
            if (event.getEntity().level().getServer() != server || !event.getTo().equals(InstanceServiceDimension.KEY)
                    || actors.stream().noneMatch(actor -> actor.player() == event.getEntity())) { return; }
            try {
                var run = runtime.run(runId);
                check(run != null && run.record.phase == RunPhase.READY && runtime.pendingReturns() == 2
                                && runtime.slots().get(run.record.slot).state() == SlotAllocator.State.RESERVED,
                        "The callback must interrupt READY before the lease becomes ACTIVE, retaining both return records");
                check(actors.stream().filter(actor -> actor.player().level().dimension().equals(InstanceServiceDimension.KEY)).count() == 1,
                        "Exactly one actual ServerPlayer must have moved; the peer must still be outside");
                runtime.checkpoint(); server.saveEverything(false, true, true);
                for (int index = 0; index < actors.size(); index++) {
                    var player = actors.get(index).player(); boolean admitted = player.level().dimension().equals(InstanceServiceDimension.KEY);
                    var expected = members.getCompound(index); expected.putBoolean("admitted", admitted);
                    var disk = PlayerSaveBarrier.singlePlayerFiles(server).read(player.getUUID());
                    check(disk != null && disk.getString("Dimension").equals(player.level().dimension().location().toString())
                                    && disk.getInt("playerGameType") == (admitted ? GameType.ADVENTURE.getId() : ReturnLocation.load(expected.getCompound("home")).gameMode().getId())
                                    && disk.getList("Inventory", Tag.TAG_COMPOUND).equals(expected.getList("inventory", Tag.TAG_COMPOUND)),
                            "Both actual player files must confirm different admission states with their full original item NBT");
                }
                var record = run.record.save();
                var journal = new AtomicNbtStore(server.getWorldPath(LevelResource.ROOT).resolve("data/saodg/state.nbt")).load();
                check(journal != null && journal.getList("runs", Tag.TAG_COMPOUND).stream().anyMatch(record::equals)
                                && journal.getList("returns", Tag.TAG_COMPOUND).size() == 2,
                        "The real world journal must preserve READY and both return records before the halt");
                var fixture = new CompoundTag(); fixture.putBoolean("transfer", true); fixture.putUUID("run", runId);
                fixture.putUUID("player", leader.getUUID()); fixture.putInt("slot", run.record.slot); fixture.put("members", members);
                fixture.put("regions", record.getList("regions", Tag.TAG_COMPOUND).copy()); marker.save(fixture);
                Files.writeString(directory.resolve("recovery-prepared.json"), resultJson(fixture, false));
                System.out.println("SAODG_TRANSFER_PARTIAL " + members); System.out.println("SAODG_RECOVERY_CRASH_READY " + runId);
                System.out.flush(); Runtime.getRuntime().halt(73);
            } catch (Exception error) { callbackFailure[0] = error; throw new IllegalStateException("Admission fault checkpoint failed", error); }
        };
        MinecraftForge.EVENT_BUS.addListener(listener);
        helper.onEachTick(() -> {
            if (callbackFailure[0] != null) {
                MinecraftForge.EVENT_BUS.unregister(listener); throw new GameTestAssertException("Admission callback failed: " + callbackFailure[0]);
            }
            var run = runtime.run(runId);
            if (run == null || run.record.phase != RunPhase.GENERATING && run.record.phase != RunPhase.READY) {
                MinecraftForge.EVENT_BUS.unregister(listener); throw new GameTestAssertException("The real admission callback did not interrupt the transfer");
            }
        });
    }

    static void verify(GameTestHelper helper, AtomicNbtStore marker, Path directory) throws Exception {
        var fixture = marker.load(); check(fixture != null && fixture.getBoolean("transfer"), "Original transfer checkpoint is required");
        var members = fixture.getList("members", Tag.TAG_COMPOUND); check(members.size() == 2, "Both original members must be retained");
        check(!members.getCompound(0).getUUID("player").equals(members.getCompound(1).getUUID("player"))
                        && members.stream().filter(value -> ((CompoundTag) value).getBoolean("admitted")).count() == 1,
                "The persisted fault must contain two distinct players with exactly one admitted");
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server); UUID runId = fixture.getUUID("run");
        List<ProcessRecoveryGameTest.Actor> actors = new ArrayList<>(); List<CompoundTag> reviews = new ArrayList<>();
        for (Tag value : members) {
            UUID id = ((CompoundTag) value).getUUID("player"); var review = review(runtime, id, runId);
            check(review.getString("outcome").equals("ABORTED") && review.getString("reason_key").equals("saodg.review.reason.restart")
                            && !review.contains("score") && !review.getBoolean("clear_certified") && !review.getCompound("progress").getBoolean("known"),
                    "Each member must receive exactly one restart abort without fabricated success");
            reviews.add(review.copy()); actors.add(ProcessRecoveryGameTest.login(server, id));
        }
        CleanupJob[] cleanup = {runtime.run(runId) == null ? null : runtime.run(runId).cleanup};
        helper.onEachTick(() -> {
            try {
                var run = runtime.run(runId); if (run != null && run.cleanup != null) { cleanup[0] = run.cleanup; }
                if (run != null || runtime.pendingReturns() != 0) { return; }
                check(runtime.slots().get(fixture.getInt("slot")).state() == SlotAllocator.State.FREE
                                && cleanup[0] != null && cleanup[0].ticketCount() == 0, "Only completed cleanup may release the lease and actual job tickets");
                for (int index = 0; index < actors.size(); index++) {
                    var player = actors.get(index).player(); var expected = members.getCompound(index); var home = ReturnLocation.load(expected.getCompound("home"));
                    check(player.level().dimension().equals(home.dimension()) && player.position().distanceToSqr(home.x(), home.y(), home.z()) < .01
                                    && player.gameMode.getGameModeForPlayer() == home.gameMode() && Math.abs(player.getYRot() - home.yaw()) < .01
                                    && Math.abs(player.getXRot() - home.pitch()) < .01, "Both members must recover their own position, facing and original game mode");
                    check(player.getInventory().save(new ListTag()).equals(expected.getList("inventory", Tag.TAG_COMPOUND))
                                    && player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getLong("sao_kol_balance") == expected.getLong("wallet"),
                            "Each member's separate inventory NBT and existing wallet must survive without transfer or duplication");
                    check(!player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg").hasUUID("active_run"),
                            "Neither the admitted member nor the untouched peer may retain stale run ownership");
                    runtime.loggedIn(player); runtime.checkpoint();
                    check(review(runtime, player.getUUID(), runId).equals(reviews.get(index)) && runtime.rewards().offers(player.getUUID()).isEmpty(),
                            "Repeated recovery cannot duplicate reviews or create rewards");
                    var disk = PlayerSaveBarrier.singlePlayerFiles(server).read(player.getUUID());
                    check(disk != null && disk.getString("Dimension").equals(home.dimension().location().toString())
                                    && disk.getInt("playerGameType") == home.gameMode().getId()
                                    && disk.getList("Inventory", Tag.TAG_COMPOUND).equals(expected.getList("inventory", Tag.TAG_COMPOUND)),
                            "Both returned player files must confirm the original mode and full inventory");
                }
                check(runtime.rewards().facts().stream().noneMatch(value -> value.runId().equals(runId)), "Interrupted admission cannot publish successful-run facts");
                for (Tag value : fixture.getList("regions", Tag.TAG_COMPOUND)) {
                    var region = (CompoundTag) value; int stride = RunRecord.regionStride(region);
                    var base = new BlockPos(fixture.getInt("slot") * 1024 + region.getInt("x") * stride, 64, region.getInt("z") * stride);
                    for (var at : BlockPos.betweenClosed(base, base.offset(stride - 1, region.getInt("height") - 1, stride - 1))) {
                        check(server.getLevel(InstanceServiceDimension.KEY).getBlockState(at).isAir(), "Every persisted room and connector must be cleared after interrupted admission");
                    }
                }
                for (var actor : actors) { server.getPlayerList().remove(actor.player()); actor.channel().finishAndReleaseAll(); }
                Files.writeString(directory.resolve("recovery-passed.json"), resultJson(fixture, true)); helper.succeed();
            } catch (Exception error) { throw new GameTestAssertException("Transfer recovery verification failed: " + error); }
        });
    }

    private static CompoundTag review(InstanceService runtime, UUID player, UUID run) {
        var values = runtime.resultSummaries(player, 100).stream().map(value -> (CompoundTag) value).filter(value -> value.getUUID("id").equals(run)).toList();
        check(values.size() == 1, "Each original member must have exactly one durable review"); return values.get(0);
    }
    private static String resultJson(CompoundTag fixture, boolean passed) {
        var members = fixture.getList("members", Tag.TAG_COMPOUND).stream().map(value -> "\"" + ((CompoundTag) value).getUUID("player") + "\"").toList();
        return "{\"passed\":" + passed + ",\"run\":\"" + fixture.getUUID("run") + "\",\"player\":\"" + fixture.getUUID("player")
                + "\",\"members\":[" + String.join(",", members) + "]}";
    }
    private static void check(boolean condition, String message) { if (!condition) { throw new GameTestAssertException(message); } }
    private TransferRecoveryFixture() {}
}
