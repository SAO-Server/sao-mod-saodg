package cn.saodg;

import cn.saodg.api.RewardTransactionPort;
import cn.saodg.application.InstanceService;
import cn.saodg.application.RewardService;
import cn.saodg.domain.instance.SlotAllocator;
import cn.saodg.domain.reward.RewardOperation;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.infrastructure.persistence.RewardCodec;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.CleanupJob;
import cn.saodg.platform.forge.AssetGuard;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.NativeRewardTransactionPort;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.SaodgRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;

/** T05/T06/T07/T08: real successful run and claim at explicit persistence/response fault boundaries. */
final class RewardClaimRecoveryFixture {
    static void claimAndHalt(GameTestHelper helper, InstanceService.RuntimeRun run, ServerPlayer player) throws Exception {
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        var directory = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getParent();
        boolean intentOnly = "reward_intent".equals(System.getProperty("saodg.recoveryCheckpoint"));
        check(ProcessRecoveryGameTest.preparingSettlement() && directory.getFileName().toString().startsWith("gameTestServer-recovery-"), "Explicit private crash experiment required");
        check(run.record.phase == RunPhase.SETTLING && run.rewardChest != null
                && player.level().getBlockState(run.rewardChest).is(SaodgRegistries.REWARD_CHEST.get()), "A real completed boss and reward chest must precede the claim");
        var offers = runtime.rewards().offers(player.getUUID()).stream().filter(value -> value.runId().equals(run.record.id)).toList();
        check(offers.size() == 2, "The completed real run must have its two personal offers");
        var offer = offers.stream().filter(value -> value.kind() == RewardOperation.Kind.CHEST).findFirst().orElseThrow();
        String choice = offer.choices().keySet().stream().sorted().findFirst().orElseThrow();
        var payload = offer.choices().get(choice);
        check(payload.kolDelta() == 0 && payload.items().size() == 1 && payload.items().get(0).id().equals("saodg:trial_token")
                && payload.items().get(0).tag().isEmpty() && payload.items().get(0).boundTo() == null, "This fixture must verify its exact standalone token payload");
        check(player.getInventory().countItem(Items.DIAMOND) == 3 && player.getInventory().countItem(SaodgRegistries.TRIAL_TOKEN.get()) == 0,
                "The original three diamonds and no previous reward tokens are required");
        long beforeXp = NativeRewardTransactionPort.dungeonData(player).getCompound("progress").getLong("dungeon_xp");
        ListTag beforeInventory = player.getInventory().save(new ListTag()).copy();
        CompoundTag beforeProgress = NativeRewardTransactionPort.dungeonData(player).getCompound("progress").copy();
        runtime.checkpoint(); server.saveEverything(false, true, true);
        if ("reward_response".equals(System.getProperty("saodg.recoveryCheckpoint"))) {
            haltDroppedResponse(helper, runtime, run, player, offer, choice, beforeInventory, beforeProgress, directory); return;
        }
        if ("reward_unsaved".equals(System.getProperty("saodg.recoveryCheckpoint"))) {
            haltUnsaved(helper, runtime, run, player, offer, choice, beforeInventory, beforeProgress, directory); return;
        }
        var field = RewardService.class.getDeclaredField("barrier"); field.setAccessible(true);
        var original = (RewardService.Barrier) field.get(runtime.rewards());
        int[] saves = {0};
        // Test-only decorator. T05 stops after the first real save; T07 before the second real save.
        field.set(runtime.rewards(), (RewardService.Barrier) () -> {
            saves[0]++;
            var current = runtime.rewards().operation(offer.id());
            if (intentOnly) {
                check(saves[0] == 1 && current.state() == RewardOperation.State.INTENT, "The intent fault must be the first claim barrier, before applying assets");
                original.save();
            } else {
                if (current.state() != RewardOperation.State.CONFIRMED) { original.save(); return; }
                check(saves[0] == 2, "The receipt fault must follow one durable intent and the player's successful saveAndConfirm");
            }
            check(offer.id().equals(AssetGuard.owner(server, player.getUUID())), "The unacknowledged reward must still hold its player's asset lock");
            var diskState = journal(server); var diskOperation = operation(diskState, offer.id());
            check(diskOperation.state() == RewardOperation.State.INTENT && diskOperation.selected().equals(choice)
                    && diskOperation.choices().equals(offer.choices()), "World disk must still contain the selected original INTENT, never a confirmation");
            check(diskState.getList("outbox", Tag.TAG_COMPOUND).stream().noneMatch(value -> ((CompoundTag) value).getCompound("data").getString("operation").equals(offer.id().toString())),
                    "The committed fact cannot already be durable before the interrupted acknowledgement");
            var disk = PlayerSaveBarrier.singlePlayerFiles(server).read(player.getUUID());
            var receipt = receipt(player, offer.id());
            if (intentOnly) {
                check(disk != null && disk.getUUID("UUID").equals(player.getUUID()) && receipt.isEmpty()
                        && !savedDungeon(disk).getCompound("reward_receipts").contains(offer.id().toString())
                        && disk.getList("Inventory", Tag.TAG_COMPOUND).equals(beforeInventory)
                        && player.getInventory().save(new ListTag()).equals(beforeInventory)
                        && savedDungeon(disk).getCompound("progress").equals(beforeProgress)
                        && NativeRewardTransactionPort.dungeonData(player).getCompound("progress").equals(beforeProgress),
                        "At the durable intent boundary neither disk nor memory may contain a grant, XP change or receipt");
            } else {
                check(disk != null && disk.getUUID("UUID").equals(player.getUUID()) && savedDungeon(disk).getCompound("reward_receipts").getCompound(offer.id().toString()).equals(receipt)
                        && receipt.getUUID("operation").equals(offer.id()) && receipt.getString("hash").equals(payload.hash()) && receipt.getString("choice").equals(choice),
                        "The real player file must already contain this exact matching reward receipt");
                check(new NativeRewardTransactionPort(PlayerSaveBarrier.singlePlayerFiles(server)).receipt(player, current) == RewardTransactionPort.Receipt.MATCH,
                        "The unchanged native owner must recognize the applied receipt");
                check(player.getInventory().countItem(SaodgRegistries.TRIAL_TOKEN.get()) == payload.items().get(0).count()
                        && NativeRewardTransactionPort.dungeonData(player).getCompound("progress").getLong("dungeon_xp") == beforeXp + payload.dungeonXp(),
                        "Exactly one fixed item grant and dungeon XP application must precede the crash");
                check(disk.getList("Inventory", Tag.TAG_COMPOUND).equals(player.getInventory().save(new ListTag())), "Player-file inventory must match all actual applied assets");
            }
            var fixture = new CompoundTag(); fixture.putBoolean("reward_receipt", !intentOnly); fixture.putBoolean("reward_intent", intentOnly);
            fixture.putUUID("run", run.record.id); fixture.putUUID("player", player.getUUID()); fixture.putUUID("operation", offer.id()); fixture.putInt("slot", run.record.slot);
            fixture.put("operation_intent", RewardCodec.operation(diskOperation)); fixture.put("receipt", receipt.copy());
            fixture.put("inventory_after", disk.getList("Inventory", Tag.TAG_COMPOUND).copy()); fixture.put("progress_after", savedDungeon(disk).getCompound("progress").copy());
            if (intentOnly) {
                check(beforeInventory.size() == 1 && beforeInventory.getCompound(0).getByte("Slot") == 0
                        && ItemStack.of(beforeInventory.getCompound(0)).is(Items.DIAMOND), "Independent expected inventory requires only the original diamond stack in slot zero");
                fixture.put("inventory_before", beforeInventory); fixture.put("progress_before", beforeProgress);
                var expectedInventory = beforeInventory.copy();
                var expectedToken = new ItemStack(SaodgRegistries.TRIAL_TOKEN.get(), payload.items().get(0).count()).save(new CompoundTag()); expectedToken.putByte("Slot", (byte) 1);
                expectedInventory.add(expectedToken); fixture.put("inventory_after", expectedInventory);
                var expectedProgress = beforeProgress.copy(); long expectedXp = Math.addExact(beforeXp, payload.dungeonXp());
                expectedProgress.putLong("dungeon_xp", expectedXp); expectedProgress.putInt("level", cn.saodg.domain.progression.DungeonLevel.of(expectedXp).level());
                fixture.put("progress_after", expectedProgress);
            }
            fixture.put("regions", run.record.save().getList("regions", Tag.TAG_COMPOUND).copy()); fixture.put("review", review(runtime, player.getUUID(), run.record.id).copy());
            fixture.put("home", new ReturnLocation(helper.getLevel().dimension(), 1000.5, 70, 1000.5, 0, 0, GameType.CREATIVE).save());
            var originalOffers = new ListTag(); offers.stream().sorted(Comparator.comparing(value -> value.id().toString())).forEach(value -> originalOffers.add(RewardCodec.operation(value)));
            fixture.put("offers", originalOffers);
            new AtomicNbtStore(directory.resolve("recovery-fixture.nbt")).save(fixture);
            Files.writeString(directory.resolve("recovery-prepared.json"), resultJson(fixture, false));
            System.out.println("SAODG_REWARD_" + (intentOnly ? "INTENT" : "RECEIPT") + "_BOUNDARY operation=" + offer.id()
                    + " world=INTENT player=" + (intentOnly ? "NONE tokens=0" : "MATCH tokens=" + payload.items().get(0).count()));
            System.out.println("SAODG_RECOVERY_CRASH_READY " + run.record.id); System.out.flush(); Runtime.getRuntime().halt(73);
        });
        try {
            var result = runtime.rewards().claim(player, offer.id(), choice, offer.revision());
            throw new GameTestAssertException("Claim returned without reaching the actual confirmation boundary: " + result);
        } finally { field.set(runtime.rewards(), original); }
    }

    private static void haltUnsaved(GameTestHelper helper, InstanceService runtime, InstanceService.RuntimeRun run, ServerPlayer player,
                                    RewardOperation offer, String choice, ListTag beforeInventory, CompoundTag beforeProgress, Path directory) throws Exception {
        var server = helper.getLevel().getServer(); var payload = offer.choices().get(choice);
        check(!AssetGuard.frozen(player) && beforeInventory.size() == 1 && beforeInventory.getCompound(0).getByte("Slot") == 0,
                "The baseline must have an unlocked ordinary inventory with its original diamond stack");
        player.inventoryMenu.clicked(36, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
        check(player.inventoryMenu.getCarried().is(Items.DIAMOND), "A normal pickup must work before the pending asset lease");
        player.inventoryMenu.clicked(36, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
        check(player.inventoryMenu.getCarried().isEmpty() && player.getInventory().save(new ListTag()).equals(beforeInventory), "The control pickup must restore the exact baseline");
        var resolverField = RewardService.class.getDeclaredField("assetResolver"); resolverField.setAccessible(true);
        var port = ((java.util.function.Supplier<?>) resolverField.get(runtime.rewards())).get();
        check(port instanceof NativeRewardTransactionPort, "Only the real standalone native owner may be faulted");
        var savesField = NativeRewardTransactionPort.class.getDeclaredField("saves"); savesField.setAccessible(true);
        var original = (PlayerSaveBarrier) savesField.get(port); int[] swallowedSaves = {0};
        // Emulate the public save API swallowing a lower-level write failure. Read the unchanged real file.
        savesField.set(port, new PlayerSaveBarrier() {
            @Override public void save(ServerPlayer target) {
                check(target == player, "The injected failure must be scoped to the actual claiming player"); swallowedSaves[0]++;
            }
            @Override public CompoundTag read(UUID id) throws Exception { return original.read(id); }
        });
        try {
            check(runtime.rewards().claim(player, offer.id(), choice, offer.revision()).status() == RewardService.Status.UNCONFIRMED,
                    "A silently missing player write must not report success");
            var inventoryAfter = player.getInventory().save(new ListTag()).copy();
            var progressAfter = NativeRewardTransactionPort.dungeonData(player).getCompound("progress").copy();
            var memoryReceipt = receipt(player, offer.id()).copy();
            check(player.getInventory().countItem(SaodgRegistries.TRIAL_TOKEN.get()) == payload.items().get(0).count()
                    && progressAfter.getLong("dungeon_xp") == beforeProgress.getLong("dungeon_xp") + payload.dungeonXp()
                    && memoryReceipt.hasUUID("commit"), "The actual pending application must grant its fixed assets once in memory");
            for (int i = 0; i < 10; i++) {
                check(runtime.rewards().claim(player, offer.id(), choice, offer.revision()).status() == RewardService.Status.UNCONFIRMED
                        && inventoryAfter.equals(player.getInventory().save(new ListTag()))
                        && progressAfter.equals(NativeRewardTransactionPort.dungeonData(player).getCompound("progress"))
                        && memoryReceipt.equals(receipt(player, offer.id())), "Retries before restart may only retry saving, never apply assets again");
            }
            check(swallowedSaves[0] == 11 && offer.id().equals(AssetGuard.owner(server, player.getUUID())) && AssetGuard.frozen(player),
                    "Every real confirmation must attempt a save and retain the pending lease");
            player.inventoryMenu.clicked(36, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
            check(player.inventoryMenu.getCarried().isEmpty() && inventoryAfter.equals(player.getInventory().save(new ListTag())), "The actual container mixin must block the previously working pickup while frozen");
            check(!player.drop(true) && inventoryAfter.equals(player.getInventory().save(new ListTag())), "The actual drop hook must not transfer unconfirmed assets");
            var disk = original.read(player.getUUID());
            check(disk != null && disk.getUUID("UUID").equals(player.getUUID()) && disk.getList("Inventory", Tag.TAG_COMPOUND).equals(beforeInventory)
                    && savedDungeon(disk).getCompound("progress").equals(beforeProgress)
                    && !savedDungeon(disk).getCompound("reward_receipts").contains(offer.id().toString()), "The real player file must retain its pre-grant baseline and no receipt");
            runtime.checkpoint(); // Save only the world-side APPLIED_UNCONFIRMED, never the pending player.
            var diskState = journal(server); var pending = operation(diskState, offer.id());
            check(pending.state() == RewardOperation.State.APPLIED_UNCONFIRMED && pending.selected().equals(choice) && pending.choices().equals(offer.choices()),
                    "The durable world must retain the exact pending application and selection");
            check(diskState.getList("outbox", Tag.TAG_COMPOUND).stream().noneMatch(value -> ((CompoundTag) value).getCompound("data").getString("operation").equals(offer.id().toString())),
                    "A failed player save cannot create a committed fact");
            var fixture = new CompoundTag(); fixture.putBoolean("reward_unsaved", true);
            fixture.putUUID("run", run.record.id); fixture.putUUID("player", player.getUUID()); fixture.putUUID("operation", offer.id()); fixture.putInt("slot", run.record.slot);
            fixture.put("operation_pending", RewardCodec.operation(pending)); fixture.put("lost_memory_receipt", memoryReceipt);
            fixture.put("inventory_before", beforeInventory); fixture.put("progress_before", beforeProgress);
            var expectedInventory = beforeInventory.copy(); var token = new ItemStack(SaodgRegistries.TRIAL_TOKEN.get(), payload.items().get(0).count()).save(new CompoundTag());
            token.putByte("Slot", (byte) 1); expectedInventory.add(token); fixture.put("inventory_after", expectedInventory);
            var expectedProgress = beforeProgress.copy(); long xp = Math.addExact(beforeProgress.getLong("dungeon_xp"), payload.dungeonXp());
            expectedProgress.putLong("dungeon_xp", xp); expectedProgress.putInt("level", cn.saodg.domain.progression.DungeonLevel.of(xp).level()); fixture.put("progress_after", expectedProgress);
            check(expectedInventory.equals(inventoryAfter) && expectedProgress.equals(progressAfter), "Independent fixed-payload expectations must match the actual in-memory application");
            fixture.put("regions", run.record.save().getList("regions", Tag.TAG_COMPOUND).copy()); fixture.put("review", review(runtime, player.getUUID(), run.record.id).copy());
            fixture.put("home", new ReturnLocation(helper.getLevel().dimension(), 1000.5, 70, 1000.5, 0, 0, GameType.CREATIVE).save());
            var offers = new ListTag();
            runtime.rewards().offers(player.getUUID()).stream().filter(value -> value.runId().equals(run.record.id))
                    .sorted(Comparator.comparing(value -> value.id().toString())).forEach(value -> offers.add(RewardCodec.operation(value))); fixture.put("offers", offers);
            new AtomicNbtStore(directory.resolve("recovery-fixture.nbt")).save(fixture);
            Files.writeString(directory.resolve("recovery-prepared.json"), resultJson(fixture, false));
            System.out.println("SAODG_REWARD_UNSAVED_BOUNDARY operation=" + offer.id() + " world=APPLIED_UNCONFIRMED diskReceipt=NONE swallowedSaves=" + swallowedSaves[0]);
            System.out.println("SAODG_RECOVERY_CRASH_READY " + run.record.id); System.out.flush(); Runtime.getRuntime().halt(73);
        } finally { savesField.set(port, original); }
    }

    private static void haltDroppedResponse(GameTestHelper helper, InstanceService runtime, InstanceService.RuntimeRun run, ServerPlayer player,
                                           RewardOperation offer, String choice, ListTag beforeInventory, CompoundTag beforeProgress, Path directory) throws Exception {
        var server = helper.getLevel().getServer();
        var channelField = net.minecraft.network.Connection.class.getDeclaredField("channel"); channelField.setAccessible(true);
        var channel = (io.netty.channel.Channel) channelField.get(player.connection.connection);
        check(channel instanceof io.netty.channel.embedded.EmbeddedChannel && !player.hasPermissions(2), "Use a real non-OP PlayerList actor with an isolated packet transport");
        var transport = (io.netty.channel.embedded.EmbeddedChannel) channel; int[] dropped = {0};
        transport.pipeline().addFirst("drop_reward_response", new io.netty.channel.ChannelOutboundHandlerAdapter() {
            @Override public void write(io.netty.channel.ChannelHandlerContext context, Object message, io.netty.channel.ChannelPromise promise) throws Exception {
                if (message instanceof net.minecraft.network.protocol.game.ClientboundSystemChatPacket packet
                        && packet.content().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents text
                        && text.getKey().equals("saodg.reward.applied")) {
                    dropped[0]++; io.netty.util.ReferenceCountUtil.release(message); promise.setSuccess(); return;
                }
                context.write(message, promise);
            }
        });
        int command = server.getCommands().getDispatcher().execute("saodg claim " + offer.id() + " " + choice + " " + offer.revision(), player.createCommandSourceStack());
        transport.runPendingTasks();
        var confirmed = runtime.rewards().operation(offer.id());
        check(command == 1 && dropped[0] == 1 && confirmed.state() == RewardOperation.State.CONFIRMED
                && confirmed.selected().equals(choice) && confirmed.choices().equals(offer.choices()), "The actual command must commit the fixed reward and lose exactly its success packet");
        check(AssetGuard.owner(server, player.getUUID()) == null, "A committed transaction cannot retain its asset lease because the response was lost");
        var fixture = new CompoundTag(); fixture.putBoolean("reward_response", true);
        fixture.putUUID("run", run.record.id); fixture.putUUID("player", player.getUUID()); fixture.putUUID("operation", offer.id()); fixture.putInt("slot", run.record.slot);
        fixture.put("operation_confirmed", RewardCodec.operation(confirmed)); fixture.put("receipt", receipt(player, offer.id()).copy());
        check(beforeInventory.size() == 1 && beforeInventory.getCompound(0).getByte("Slot") == 0
                && ItemStack.of(beforeInventory.getCompound(0)).is(Items.DIAMOND), "Independent expected inventory requires only the original diamond stack");
        var expectedInventory = beforeInventory.copy(); var payload = confirmed.payload();
        var token = new ItemStack(SaodgRegistries.TRIAL_TOKEN.get(), payload.items().get(0).count()).save(new CompoundTag()); token.putByte("Slot", (byte) 1);
        expectedInventory.add(token); fixture.put("inventory_after", expectedInventory);
        var expectedProgress = beforeProgress.copy(); long xp = Math.addExact(beforeProgress.getLong("dungeon_xp"), payload.dungeonXp());
        expectedProgress.putLong("dungeon_xp", xp); expectedProgress.putInt("level", cn.saodg.domain.progression.DungeonLevel.of(xp).level()); fixture.put("progress_after", expectedProgress);
        fixture.put("regions", run.record.save().getList("regions", Tag.TAG_COMPOUND).copy()); fixture.put("review", review(runtime, player.getUUID(), run.record.id).copy());
        fixture.put("home", new ReturnLocation(helper.getLevel().dimension(), 1000.5, 70, 1000.5, 0, 0, GameType.CREATIVE).save());
        var offers = new ListTag(); runtime.rewards().offers(player.getUUID()).stream().filter(value -> value.runId().equals(run.record.id))
                .sorted(Comparator.comparing(value -> value.id().toString())).forEach(value -> offers.add(RewardCodec.operation(value))); fixture.put("offers", offers);
        assertMemoryAssets(player, fixture); assertDiskAssets(server, player.getUUID(), fixture);
        check(operation(journal(server), offer.id()).equals(confirmed), "The world confirmation must already be durable before disconnecting");
        server.getPlayerList().remove(player); transport.finishAndReleaseAll();
        check(server.getPlayerList().getPlayer(player.getUUID()) == null && !channel.isOpen(), "The original player must actually disconnect after the missing reply");
        check(runtime.rewards().claim(player, offer.id(), choice, offer.revision()).status() == RewardService.Status.REJECTED,
                "A stale disconnected player object cannot replay the claim");
        assertDiskAssets(server, player.getUUID(), fixture); runtime.checkpoint();
        new AtomicNbtStore(directory.resolve("recovery-fixture.nbt")).save(fixture);
        Files.writeString(directory.resolve("recovery-prepared.json"), resultJson(fixture, false));
        System.out.println("SAODG_REWARD_RESPONSE_BOUNDARY operation=" + offer.id() + " world=CONFIRMED player=MATCH dropped=" + dropped[0] + " disconnected=true");
        System.out.println("SAODG_RECOVERY_CRASH_READY " + run.record.id); System.out.flush(); Runtime.getRuntime().halt(73);
    }

    static void verify(GameTestHelper helper, AtomicNbtStore marker, Path directory) throws Exception {
        var fixture = marker.load(); check(fixture != null && (fixture.getBoolean("reward_receipt") || fixture.getBoolean("reward_intent") || fixture.getBoolean("reward_unsaved") || fixture.getBoolean("reward_response")), "The original claim-boundary fixture is required");
        boolean unsaved = fixture.getBoolean("reward_unsaved"), needsGrant = fixture.getBoolean("reward_intent") || unsaved;
        boolean response = fixture.getBoolean("reward_response");
        String checkpoint = response ? "reward_response" : unsaved ? "reward_unsaved" : needsGrant ? "reward_intent" : "reward_receipt";
        check(checkpoint.equals(System.getProperty("saodg.recoveryCheckpoint")), "The restart must select the original claim checkpoint");
        var server = helper.getLevel().getServer(); var runtime = InstanceService.require(server);
        UUID playerId = fixture.getUUID("player"), runId = fixture.getUUID("run"), operationId = fixture.getUUID("operation");
        var intent = RewardCodec.operation(fixture.getCompound(response ? "operation_confirmed" : unsaved ? "operation_pending" : "operation_intent"));
        check(runtime.rewards().operation(operationId).equals(intent), "Startup without the player must retain the exact durable reward operation");
        check(review(runtime, playerId, runId).equals(fixture.getCompound("review")), "The completed run must not turn into a restart failure");
        if (unsaved) { check(operationId.equals(AssetGuard.owner(server, playerId)), "Startup must restore the pending application lock before the player logs in"); }
        if (needsGrant) {
            var disk = PlayerSaveBarrier.singlePlayerFiles(server).read(playerId);
            check(disk != null && disk.getUUID("UUID").equals(playerId) && disk.getList("Inventory", Tag.TAG_COMPOUND).equals(fixture.getList("inventory_before", Tag.TAG_COMPOUND))
                    && savedDungeon(disk).getCompound("progress").equals(fixture.getCompound("progress_before"))
                    && !savedDungeon(disk).getCompound("reward_receipts").contains(operationId.toString()), "Before login the original ungranted player file must remain unchanged");
        } else { assertDiskAssets(server, playerId, fixture); }
        var actor = ProcessRecoveryGameTest.login(server, playerId); var player = actor.player();
        if (response) {
            assertMemoryAssets(player, fixture); assertDiskAssets(server, playerId, fixture);
            assertClaimedQuery(runtime, player, fixture);
        }
        if (needsGrant) {
            var firstReceipt = receipt(player, operationId);
            check(firstReceipt.hasUUID("commit") && firstReceipt.getUUID("operation").equals(operationId)
                    && firstReceipt.getUUID("run").equals(runId) && firstReceipt.getUUID("player").equals(playerId)
                    && firstReceipt.getString("choice").equals(intent.selected()) && firstReceipt.getString("hash").equals(intent.payload().hash())
                    && new NativeRewardTransactionPort(PlayerSaveBarrier.singlePlayerFiles(server)).receipt(player, runtime.rewards().operation(operationId)) == RewardTransactionPort.Receipt.MATCH,
                    "Login must apply the original intent once and create one valid fixed-payload receipt");
            fixture.put("receipt", firstReceipt.copy());
            if (unsaved) { check(!firstReceipt.getUUID("commit").equals(fixture.getCompound("lost_memory_receipt").getUUID("commit")), "The lost unsaved commit must not masquerade as a disk-confirmed receipt"); }
        }
        CleanupJob[] cleanup = {runtime.run(runId) == null ? null : runtime.run(runId).cleanup};
        helper.onEachTick(() -> {
            try {
                var run = runtime.run(runId); if (run != null && run.cleanup != null) { cleanup[0] = run.cleanup; }
                if (run != null || runtime.pendingReturns() != 0) { return; }
                check(cleanup[0] != null && cleanup[0].ticketCount() == 0 && runtime.slots().get(fixture.getInt("slot")).state() == SlotAllocator.State.FREE,
                        "Actual restarted cleanup must release all job tickets and the original slot");
                var home = ReturnLocation.load(fixture.getCompound("home"));
                check(player.level().dimension().equals(home.dimension()) && player.position().distanceToSqr(home.x(), home.y(), home.z()) < .01
                        && player.gameMode.getGameModeForPlayer() == home.gameMode(), "The same actual player must safely return home");
                var operation = runtime.rewards().operation(operationId);
                check(operation.state() == RewardOperation.State.CONFIRMED && operation.selected().equals(intent.selected()) && operation.choices().equals(intent.choices()),
                        "Login must complete the original fixed selection and acknowledgement without rerolling");
                check(AssetGuard.owner(server, playerId) == null, "The repaired acknowledgement must release the pending asset lock");
                assertMemoryAssets(player, fixture); assertDiskAssets(server, playerId, fixture);
                for (int i = 0; i < 10; i++) {
                    var duplicate = runtime.rewards().claim(player, operationId, intent.selected(), intent.revision());
                    check(duplicate.status() == RewardService.Status.ALREADY_APPLIED, "Every replay of the old request must report already applied");
                    assertMemoryAssets(player, fixture);
                }
                if (response) { assertClaimedQuery(runtime, player, fixture); }
                for (Tag value : fixture.getList("offers", Tag.TAG_COMPOUND)) {
                    var original = RewardCodec.operation((CompoundTag) value);
                    if (!original.id().equals(operationId)) { check(runtime.rewards().operation(original.id()).equals(original), "Repair must leave the other pending reward untouched"); }
                }
                check(runtime.rewards().facts().stream().filter(fact -> fact.type().equals("saodg:reward_committed") && operationId.toString().equals(fact.data().get("operation"))).count() == 1,
                        "Recovery and ten duplicate requests must create exactly one committed fact");
                runtime.loggedIn(player); runtime.checkpoint();
                var durable = journal(server);
                check(operation(durable, operationId).state() == RewardOperation.State.CONFIRMED, "The repaired acknowledgement must be durable on world disk");
                check(durable.getList("outbox", Tag.TAG_COMPOUND).stream().filter(value -> ((CompoundTag) value).getString("type").equals("saodg:reward_committed")
                        && ((CompoundTag) value).getCompound("data").getString("operation").equals(operationId.toString())).count() == 1, "Exactly one committed fact must also be durable");
                check(review(runtime, playerId, runId).equals(fixture.getCompound("review")), "Repeated login must preserve the single original success result");
                assertMemoryAssets(player, fixture); assertDiskAssets(server, playerId, fixture);
                var dungeon = server.getLevel(InstanceServiceDimension.KEY);
                for (Tag value : fixture.getList("regions", Tag.TAG_COMPOUND)) {
                    var region = (CompoundTag) value; int stride = RunRecord.regionStride(region);
                    var base = new BlockPos(fixture.getInt("slot") * 1024 + region.getInt("x") * stride, 64, region.getInt("z") * stride);
                    for (var at : BlockPos.betweenClosed(base, base.offset(stride - 1, region.getInt("height") - 1, stride - 1))) {
                        check(dungeon.getBlockState(at).isAir(), "All persisted rooms, connectors and reward chest must be cleaned after restart");
                    }
                }
                server.getPlayerList().remove(player); actor.channel().finishAndReleaseAll();
                Files.writeString(directory.resolve("recovery-passed.json"), resultJson(fixture, true)); helper.succeed();
            } catch (Exception error) { throw new GameTestAssertException("Reward receipt recovery failed: " + error); }
        });
    }

    private static void assertMemoryAssets(ServerPlayer player, CompoundTag fixture) {
        check(player.getInventory().save(new ListTag()).equals(fixture.getList("inventory_after", Tag.TAG_COMPOUND))
                && NativeRewardTransactionPort.dungeonData(player).getCompound("progress").equals(fixture.getCompound("progress_after"))
                && receipt(player, fixture.getUUID("operation")).equals(fixture.getCompound("receipt")), "Recovery must preserve full inventory, progression and the original receipt/commit UUID");
        check(player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getLong("sao_kol_balance") == 456789L, "The test wallet field must remain unchanged");
    }
    private static void assertClaimedQuery(InstanceService runtime, ServerPlayer player, CompoundTag fixture) throws Exception {
        var method = cn.saodg.platform.forge.UiSyncService.class.getDeclaredMethod("snapshot", ServerPlayer.class, String.class); method.setAccessible(true);
        var snapshot = (CompoundTag) method.invoke(runtime.ui(), player, "");
        var pending = snapshot.getList("rewards", Tag.TAG_COMPOUND);
        check(pending.stream().noneMatch(value -> ((CompoundTag) value).getUUID("id").equals(fixture.getUUID("operation"))), "A fresh reward-page projection must not offer the committed reward again");
        for (Tag value : fixture.getList("offers", Tag.TAG_COMPOUND)) {
            var original = RewardCodec.operation((CompoundTag) value);
            if (!original.id().equals(fixture.getUUID("operation"))) {
                check(pending.stream().anyMatch(entry -> ((CompoundTag) entry).getUUID("id").equals(original.id())
                        && ((CompoundTag) entry).getString("state").equals(original.state().name())), "The fresh reward page must retain the other unclaimed offer");
            }
        }
    }
    private static void assertDiskAssets(MinecraftServer server, UUID player, CompoundTag fixture) throws Exception {
        var disk = PlayerSaveBarrier.singlePlayerFiles(server).read(player);
        check(disk != null && disk.getUUID("UUID").equals(player) && disk.getList("Inventory", Tag.TAG_COMPOUND).equals(fixture.getList("inventory_after", Tag.TAG_COMPOUND))
                && savedDungeon(disk).getCompound("progress").equals(fixture.getCompound("progress_after"))
                && savedDungeon(disk).getCompound("reward_receipts").getCompound(fixture.getUUID("operation").toString()).equals(fixture.getCompound("receipt")),
                "The actual saved player assets and receipt must remain identical after restart/duplicates");
    }
    private static CompoundTag savedDungeon(CompoundTag disk) { return disk.getCompound("ForgeData").getCompound(Player.PERSISTED_NBT_TAG).getCompound("saodg"); }
    private static CompoundTag receipt(ServerPlayer player, UUID operation) { return NativeRewardTransactionPort.dungeonData(player).getCompound("reward_receipts").getCompound(operation.toString()); }
    private static CompoundTag journal(MinecraftServer server) throws Exception { return new AtomicNbtStore(server.getWorldPath(LevelResource.ROOT).resolve("data/saodg/state.nbt")).load(); }
    private static RewardOperation operation(CompoundTag journal, UUID id) throws java.io.IOException {
        for (Tag value : journal.getList("rewards", Tag.TAG_COMPOUND)) {
            var operation = RewardCodec.operation((CompoundTag) value); if (operation.id().equals(id)) { return operation; }
        }
        throw new IllegalStateException("Original operation is missing from the authoritative journal");
    }
    private static CompoundTag review(InstanceService runtime, UUID player, UUID run) {
        var values = runtime.resultSummaries(player, 100).stream().map(value -> (CompoundTag) value).filter(value -> value.getUUID("id").equals(run)).toList();
        check(values.size() == 1 && values.get(0).getString("outcome").equals("COMPLETED"), "Exactly one original successful review is required"); return values.get(0);
    }
    private static String resultJson(CompoundTag fixture, boolean passed) {
        return "{\"passed\":" + passed + ",\"run\":\"" + fixture.getUUID("run") + "\",\"player\":\"" + fixture.getUUID("player") + "\",\"operation\":\"" + fixture.getUUID("operation") + "\"}";
    }
    private static void check(boolean condition, String message) { if (!condition) { throw new GameTestAssertException(message); } }
    private RewardClaimRecoveryFixture() {}
}
