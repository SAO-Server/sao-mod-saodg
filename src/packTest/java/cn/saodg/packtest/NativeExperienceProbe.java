package cn.saodg.packtest;

import cn.saodg.api.NativeExperiencePort;
import cn.saodg.application.InstanceService;
import cn.saodg.application.NativeExperienceService;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.NativeExperienceRecord;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.integration.sao.SaoExperiencePort;
import cn.saodg.platform.forge.AssetGuard;
import cn.saodg.platform.forge.InstanceServiceDimension;
import com.google.gson.GsonBuilder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Native callback and player-file port boundary, deliberately separate from a real confirmed kill or admission. */
final class NativeExperienceProbe {
    private int ticks, phase, wait;
    private boolean done, addedTicket;
    private net.minecraft.core.BlockPos spawnPosition = new net.minecraft.core.BlockPos(50, 70, 50);
    private net.minecraft.world.level.ChunkPos ticket = new net.minecraft.world.level.ChunkPos(3, 3);
    private ServerLevel world;
    private Zombie target;
    private NativeOwnerProbe.Actor actor;
    private LivingDeathEvent observedDeath;
    private boolean observingDamage, cancelDeath;
    private int observedDeaths;
    private final Map<String, Object> report = new LinkedHashMap<>();
    NativeExperienceProbe() {
        MinecraftForge.EVENT_BUS.addListener(this::tick);
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, true, LivingDeathEvent.class, this::observeDeath);
    }
    private void observeDeath(LivingDeathEvent event) {
        if (!observingDamage || event.getEntity() != target) { return; }
        observedDeath = event; observedDeaths++;
        if (cancelDeath) { event.setCanceled(true); }
    }
    private void tick(TickEvent.ServerTickEvent event) {
        if (done || event.phase != TickEvent.Phase.END || !(Boolean.getBoolean("saodg.packNativeXpAcceptance") || Boolean.getBoolean("saodg.packNativeDamageXpAcceptance")) || ++ticks < 40) { return; }
        var server = event.getServer();
        try {
            require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private directory mismatch");
            require(server.getPlayerList().getPlayerCount() == 0 && InstanceService.require(server).runs().isEmpty(), "No real players or runs may be active");
            if (phase == 0) {
                world = Objects.requireNonNull(server.getLevel(InstanceServiceDimension.KEY));
                if (Boolean.getBoolean("saodg.packNativeDamageXpAcceptance")) {
                    var snapshot = InstanceService.require(server).content(); var definition = snapshot.dungeons().get("saodg:ruins_01");
                    var layout = new LayoutGenerator().generate(73921L, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
                    spawnPosition = cn.saodg.platform.forge.StructurePlacer.origin(0, layout.rooms().get(0)).offset(24, 6, 24);
                    ticket = new net.minecraft.world.level.ChunkPos(spawnPosition);
                }
                addedTicket = !world.getForcedChunks().contains(ticket.toLong());
                if (addedTicket) { world.setChunkForced(ticket.x, ticket.z, true); }
                world.getChunk(ticket.x, ticket.z); phase = 1; return;
            }
            if (phase == 1) {
                if (++wait < 5) { return; } wait = 0;
                target = Objects.requireNonNull(EntityType.ZOMBIE.create(world));
                target.setNoAi(true); target.setNoGravity(true); target.setPos(spawnPosition.getX() + .5, spawnPosition.getY(), spawnPosition.getZ() + .5);
                require(world.addFreshEntity(target), "Native zombie insertion failed"); phase = 2; return;
            }
            if (world.getEntity(target.getUUID()) != target) { require(++wait < 20, "Native zombie was not published"); return; }
            run(server); finish(server, null);
        } catch (Throwable error) { finish(server, error); }
    }
    private void run(MinecraftServer server) throws Exception {
        var runtime = InstanceService.require(server); var saves = PlayerSaveBarrier.singlePlayerFiles(server); var port = new SaoExperiencePort(saves);
        require(port.available(), "Pinned native XP owner must be detected"); report.put("owner", port.id());
        actor = NativeOwnerProbe.prepareActor(server, "dg_native_xp"); var player = actor.player();
        server.getPlayerList().placeNewPlayer(actor.connection(), player); player.setGameMode(GameType.SURVIVAL);
        report.put("actor", player.getUUID().toString()); require(port.readiness(player).isEmpty(), "Actual native profile must be ready");
        player.getInventory().clearContent(); var original = new ItemStack(Items.IRON_INGOT, 7);
        original.getOrCreateTag().putString("saodg_probe_marker", "native-xp-preserved"); player.getInventory().setItem(0, original.copy());
        var initialDungeon = player.getPersistentData().getCompound("PlayerPersisted").getCompound("saodg").copy();
        int before = xp();
        if (Boolean.getBoolean("saodg.packNativeDamageXpAcceptance")) {
            actualDamage(server, runtime, port, before); return;
        }
        var snapshot = runtime.content(); var definition = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(73921L, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(player.getUUID()), layout, snapshot, definition, "trial");
        record.phase = RunPhase.EXPLORING; record.vanillaEnemies = true;
        var run = new InstanceService.RuntimeRun(record, null, null);
        var registration = new RunRecord.ManagedEntity(target.getUUID(), UUID.randomUUID(), 0, "minecraft:zombie", false);
        var directory = server.getWorldPath(LevelResource.ROOT).resolve("data/saodg_test_native_xp_" + UUID.randomUUID());
        var journal = new NativeExperienceService(server, port, () -> true, entry -> true, entry -> false, (id, recipient) -> true, directory);
        var field = InstanceService.class.getDeclaredField("nativeExperience"); field.setAccessible(true); var previous = field.get(runtime);
        Map<UUID, InstanceService.RuntimeRun> runs = map(runtime, "runs"); Map<UUID, UUID> entities = map(runtime, "entityRuns");
        var nativeClass = Class.forName("cn.blockforge.generated.mod1cab0b39.ExternalKillXp");
        var onDeath = nativeClass.getMethod("onDeath", LivingDeathEvent.class);
        int amount = ((Number) nativeClass.getMethod("amount", net.minecraft.world.entity.Mob.class).invoke(null, target)).intValue();
        require(amount > 0 && amount <= 120, "Original native amount must be eligible");
        UUID request;
        runs.put(record.id, run);
        try {
            runtime.registerEnemy(run, registration); field.set(runtime, journal);
            require(runtime.isRegisteredEnemy(run, target), "Exact world object must be authoritatively registered");
            var cancelled = new LivingDeathEvent(target, player.damageSources().playerAttack(player)); cancelled.setCanceled(true); onDeath.invoke(null, cancelled);
            require(journal.seal(run, registration, cancelled, player.getUUID(), record.id) == null && xp() == before, "Canceled original callback cannot capture or grant XP");
            var death = new LivingDeathEvent(target, player.damageSources().playerAttack(player)); onDeath.invoke(null, death); onDeath.invoke(null, death);
            require(xp() == before && !player.getPersistentData().getCompound("SaoProgress").getBoolean("externalXpNoted"), "Actual transformed callback must defer both award and immediate notice");
            request = journal.seal(run, registration, death, player.getUUID(), record.id);
            require(request != null && journal.entry(request).amount == amount && journal.entry(request).type.equals("minecraft:zombie")
                    && journal.entry(request).state == NativeExperienceRecord.State.WAITING_DEATH, "Original native amount is captured once, pending a real death link");
        } finally {
            field.set(runtime, previous); entities.remove(target.getUUID(), record.id); record.managed.remove(target.getUUID()); runs.remove(record.id, run);
        }
        var recovered = new NativeExperienceService(server, port, () -> true, entry -> true, entry -> false, (id, recipient) -> true, directory);
        require(recovered.entry(request).state == NativeExperienceRecord.State.CANCELLED && recovered.pending(player.getUUID()) == 0 && xp() == before,
                "A callback without a confirmed death link must cancel on journal reload without XP");
        report.put("original_amount", amount); report.put("native_callback_deferred", true); report.put("cancelled_callback_and_unconfirmed_link_rejected", true);
        report.put("journal", directory.toString());

        // Separate lower-level port exercise. This is not a fabricated confirmed kill or a service claim bypassing the external owner fence.
        var entry = new NativeExperienceRecord(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), target.getUUID(), UUID.randomUUID(), player.getUUID(),
                amount, "minecraft:zombie", port.id(), "private native XP port");
        var plan = port.prepare(player, entry); require(port.saveBaseline(player, entry, plan), "Real player-file baseline must match");
        entry.before = plan.before().copy(); entry.inventoryBefore = plan.inventory(); entry.expectedXp = plan.expectedXp(); entry.state = NativeExperienceRecord.State.APPLIED_UNCONFIRMED;
        AssetGuard.lock(server, player.getUUID(), entry.id);
        try {
            player.containerMenu = ChestMenu.threeRows(91, player.getInventory());
            try { port.apply(player, entry); throw new AssertionError("Open container must reject native XP application"); }
            catch (IllegalStateException expected) { require("saodg.reward.close_container".equals(expected.getMessage()), "Wrong menu rejection"); }
            finally { player.containerMenu = player.inventoryMenu; }
            require(xp() == before && port.receipt(player, entry) == NativeExperiencePort.Receipt.NONE, "Rejected menu must not mutate XP or receipts");
            port.apply(player, entry);
            require(xp() == plan.expectedXp() && port.receipt(player, entry) == NativeExperiencePort.Receipt.MATCH, "Only the actual native mutator applies the expected amount");
            require(port.saveAndConfirm(player, entry) == NativeExperiencePort.Confirmation.CONFIRMED, "Actual player file must confirm native XP and receipt together");
            var disk = saves.read(player.getUUID());
            require(disk != null && disk.hasUUID("UUID") && disk.getUUID("UUID").equals(player.getUUID())
                    && disk.getCompound("ForgeData").getCompound("SaoProgress").getInt("xp") == plan.expectedXp(), "Disk UUID and actual native XP must match");
            try { port.apply(player, entry); throw new AssertionError("Duplicate native XP application must fail"); }
            catch (IllegalStateException expected) { require("saodg.native_xp.conflict".equals(expected.getMessage()), "Wrong duplicate rejection"); }
            require(xp() == plan.expectedXp() && ItemStack.matches(original, player.getInventory().getItem(0)), "Duplicate attempt preserves XP and full-NBT inventory");
            require(port.saveAndConfirm(player, entry) == NativeExperiencePort.Confirmation.CONFIRMED, "Repeated confirmation cannot issue again");
            var own = player.getPersistentData().getCompound("PlayerPersisted").getCompound("saodg").copy(); own.remove("native_xp_receipts");
            require(own.equals(initialDungeon), "Original XP cannot add dungeon XP or other dungeon rewards");
            report.put("port_operation", entry.id.toString()); report.put("xp_before", before); report.put("xp_after", xp());
            report.put("disk_confirmation", "CONFIRMED"); report.put("menu_and_duplicate_rejected", true); report.put("inventory_and_dungeon_progress_preserved", true);
        } finally { AssetGuard.unlock(server, player.getUUID(), entry.id); }
        require(server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "saodg admin metrics") == 1, "Native metrics command must execute");
        report.put("metrics_command", true);
    }
    /** Exercise the real damage/death event chain without fabricating a confirmed death or bypassing the market owner. */
    private void actualDamage(MinecraftServer server, InstanceService runtime, SaoExperiencePort port, int before) throws Exception {
        report.put("mode", "actual_damage_capture");
        var player = actor.player(); var snapshot = runtime.content(); var definition = snapshot.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(73921L, snapshot.hash(), definition.sequences().get("trial"), snapshot.pool(definition));
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(player.getUUID()), layout, snapshot, definition, "trial");
        record.phase = RunPhase.EXPLORING; record.vanillaEnemies = true;
        record.legacyKillObjectives = cn.saodg.platform.forge.SaodgConfig.ALLOW_LEGACY_KILL_OBJECTIVES.get();
        var run = new InstanceService.RuntimeRun(record, layout, snapshot);
        var registration = new RunRecord.ManagedEntity(target.getUUID(), UUID.randomUUID(), 0, "minecraft:zombie", false);
        var directory = server.getWorldPath(LevelResource.ROOT).resolve("data/saodg_test_damage_xp_" + UUID.randomUUID());
        var journal = new NativeExperienceService(server, port, () -> true, entry -> entry.run.equals(record.id), entry -> false, (id, recipient) -> true, directory);
        var field = InstanceService.class.getDeclaredField("nativeExperience"); field.setAccessible(true); var previous = field.get(runtime);
        Map<UUID, InstanceService.RuntimeRun> runs = map(runtime, "runs"); Map<UUID, UUID> entities = map(runtime, "entityRuns"), members = map(runtime, "playerRuns");
        var move = InstanceService.class.getDeclaredMethod("controlledTeleport", net.minecraft.server.level.ServerPlayer.class, ServerLevel.class,
                double.class, double.class, double.class, float.class, float.class); move.setAccessible(true);
        var homeWorld = player.serverLevel(); var home = player.position(); float yaw = player.getYRot(), pitch = player.getXRot();
        var inventory = player.getInventory().save(new net.minecraft.nbt.ListTag()).copy(); var dungeon = dungeonData(player);
        var firstAttack = server.getAdvancements().getAdvancement(new net.minecraft.resources.ResourceLocation("slashblade:root"));
        var firstGift = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation("slashblade:proudsoul_tiny"));
        require(firstAttack != null && firstGift != null && !player.getAdvancements().getOrStartProgress(firstAttack).isDone()
                && inventory.size() == 1 && inventory.getCompound(0).getByte("Slot") == 0,
                "The pinned pack's fresh actor must start before the native one-time attack advancement, with only its original marked stack");
        // SlashBlade's root advancement grants one tiny proud soul on the first player_hurt_entity trigger, including a later-cancelled death.
        // Preserve that legitimate native advancement; it is neither a per-kill loot grant nor native SAO XP.
        var expectedInventory = inventory.copy(); var gift = new ItemStack(firstGift, 1).save(new net.minecraft.nbt.CompoundTag());
        gift.putByte("Slot", (byte) 1); expectedInventory.add(gift);
        int amount = ((Number) Class.forName("cn.blockforge.generated.mod1cab0b39.ExternalKillXp")
                .getMethod("amount", net.minecraft.world.entity.Mob.class).invoke(null, target)).intValue();
        require(amount > 0 && amount <= 120, "Real vanilla enemy must have an eligible native amount");
        var origin = cn.saodg.platform.forge.StructurePlacer.origin(record.slot, layout.rooms().get(0));
        // No structures or blocks are placed. Both real entities exist in the same legal entrance footprint only during these synchronous calls.
        require(target.blockPosition().equals(spawnPosition) && world.getEntity(target.getUUID()) == target,
                "The native enemy must already be published at its final legal position, never moved after the publication wait");
        runs.put(record.id, run); members.put(player.getUUID(), record.id);
        try {
            runtime.registerEnemy(run, registration); runtime.encounters().entered(run); field.set(runtime, journal);
            move.invoke(runtime, player, world, origin.getX() + 23.5, 70.0, origin.getZ() + 24.5, 0f, 0f);
            target.setHealth(target.getMaxHealth());
            report.put("damage_authorization", Map.of("can_act", runtime.canAct(player.getUUID()), "can_damage", runtime.encounters().canDamage(player, target),
                    "downed", runtime.profiles().downed(player.getUUID()).toString(), "player_owner", String.valueOf(runtime.ownerOf(player)),
                    "enemy_owner", String.valueOf(runtime.ownerOf(target)), "player_legal", runtime.encounters().legalPosition(run, player),
                    "enemy_legal", runtime.encounters().legalPosition(run, target), "player_dimension", player.level().dimension().location().toString(),
                    "player_health", player.getHealth(), "enemy_lookup", world.getEntity(target.getUUID()) == target));
            require(runtime.canAct(player.getUUID()) && runtime.encounters().canDamage(player, target), "Real damage must be authorized through the normal member and room policies");
            observingDamage = true; cancelDeath = true;
            target.invulnerableTime = 0; target.hurt(world.damageSources().playerAttack(player), 10000);
            require(observedDeaths == 1 && observedDeath != null && observedDeath.isCanceled() && !target.isRemoved(), "The real lethal hit must reach the late-cancelled Forge death event");
            require(journal.pending(player.getUUID()) == 0 && xp() == before && record.nativeExperienceLinks.isEmpty(),
                    "A late-cancelled event must not immediately grant XP or produce a death link");
            target.setHealth(target.getMaxHealth()); target.invulnerableTime = 0; cancelDeath = false; observedDeath = null;
            target.hurt(world.damageSources().playerAttack(player), 10000);
            require(observedDeaths == 2 && observedDeath != null && !observedDeath.isCanceled() && target.isDeadOrDying() && target.getHealth() <= 0,
                    "A second actual lethal hit must produce a distinct uncancelled death event");
            UUID request = journal.seal(run, registration, observedDeath, player.getUUID(), record.id);
            require(request != null && journal.entry(request).state == NativeExperienceRecord.State.WAITING_DEATH
                    && journal.entry(request).amount == amount && journal.entry(request).enemy.equals(target.getUUID())
                    && journal.entry(request).player.equals(player.getUUID()) && xp() == before, "The real transformed native listener must capture the exact recipient and amount without an immediate grant");
            var blocked = journal.claim(player, request);
            require(!blocked.confirmed() && blocked.reason().equals("saodg.native_xp.death_pending") && xp() == before,
                    "A genuine callback alone cannot bypass the durable death-link requirement");
            require(player.getAdvancements().getOrStartProgress(firstAttack).isDone()
                    && player.getInventory().save(new net.minecraft.nbt.ListTag()).equals(expectedInventory) && dungeonData(player).equals(dungeon)
                    && !player.getPersistentData().getCompound("SaoProgress").getBoolean("externalXpNoted"),
                    "Both hits must preserve the original inventory plus exactly one native first-attack gift, without dungeon XP or an immediate native notice");
            report.put("mode", "actual_damage_capture"); report.put("run", record.id.toString()); report.put("enemy", target.getUUID().toString());
            report.put("request", request.toString()); report.put("original_amount", amount); report.put("xp_before", before); report.put("xp_after", xp());
            report.put("late_cancelled_death", true); report.put("actual_death_events", observedDeaths); report.put("request_state", journal.entry(request).state.name());
            report.put("confirmed_death_link_fabricated", false); report.put("original_inventory_preserved", true); report.put("dungeon_progress_preserved", true);
            report.put("native_first_attack_gift", "slashblade:proudsoul_tiny"); report.put("native_first_attack_gift_count", 1);
            report.put("legacy_kill_objectives", record.legacyKillObjectives); report.put("journal", directory.toString());
        } finally {
            observingDamage = false; field.set(runtime, previous);
            runtime.encounters().closed(record.id, record.members); entities.remove(target.getUUID(), record.id); record.managed.remove(target.getUUID());
            members.remove(player.getUUID(), record.id); runs.remove(record.id, run);
            move.invoke(runtime, player, homeWorld, home.x, home.y, home.z, yaw, pitch);
        }
        require(runtime.runs().isEmpty() && runtime.ownerOf(target) == null && runtime.runForPlayer(player.getUUID()) == null,
                "Temporary native damage registration must be entirely removed before the real runtime tick");
        report.put("temporary_registration_removed", true);
    }
    private static net.minecraft.nbt.CompoundTag dungeonData(net.minecraft.server.level.ServerPlayer player) {
        return player.getPersistentData().getCompound("PlayerPersisted").getCompound("saodg").copy();
    }
    private int xp() { return actor.player().getPersistentData().getCompound("SaoProgress").getInt("xp"); }
    @SuppressWarnings("unchecked") private static <T> Map<UUID, T> map(InstanceService service, String name) throws Exception {
        var field = InstanceService.class.getDeclaredField(name); field.setAccessible(true); return (Map<UUID, T>) field.get(service);
    }
    private void finish(MinecraftServer server, Throwable error) {
        done = true; report.put("passed", error == null); var log = LoggerFactory.getLogger("SAODG-Native-XP-Probe");
        if (error != null) { report.put("error", error.toString()); log.error("SAODG_NATIVE_XP_FAILED", error); }
        try { if (target != null) { target.discard(); } }
        catch (Throwable failure) { report.put("passed", false); report.put("entity_cleanup_error", failure.toString()); }
        try { if (addedTicket && world != null) { world.setChunkForced(ticket.x, ticket.z, false); } }
        catch (Throwable failure) { report.put("passed", false); report.put("ticket_cleanup_error", failure.toString()); }
        if (actor != null) {
            try { if (server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { server.getPlayerList().remove(actor.player()); } }
            catch (Throwable failure) { report.put("passed", false); report.put("actor_cleanup_error", failure.toString()); }
            finally { actor.channel().finishAndReleaseAll(); }
        }
        try {
            var path = Path.of("native-xp-probe-" + UUID.randomUUID() + ".json");
            Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(report), java.nio.file.StandardOpenOption.CREATE_NEW);
            log.info("SAODG_NATIVE_XP_RESULT {} {}", path, report);
        } catch (Exception failure) { log.error("Private native XP report could not be written", failure); }
    }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
