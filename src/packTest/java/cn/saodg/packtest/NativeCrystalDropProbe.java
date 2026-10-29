package cn.saodg.packtest;

import cn.saodg.application.InstanceService;
import cn.saodg.domain.instance.SlotAllocator;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.integration.sao.SaoHookStatus;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.SaodgConfig;
import com.google.gson.GsonBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;

/** Deterministic calls to the actual transformed native drop handler, not a probabilistic kill loop. */
final class NativeCrystalDropProbe {
    private static final UUID RUN = UUID.fromString("f99ebe03-0e35-4e73-822a-063b6b01c318");
    private static final UUID TARGET = UUID.fromString("c1efef37-7f7a-4eac-8b05-3b3faa891b65");
    private static final UUID ORIGINAL_ITEM = UUID.fromString("5807e079-af9f-4057-92de-000f4bfec4c6");
    private static final String OWNER = "cn.blockforge.generated.mod1cab0b39.MoonlightCrystalDrops";
    private final Map<String, Object> report = new LinkedHashMap<>();
    private NativeTrialProbe connection;
    private boolean done, forced, targetForced, itemForced;
    private int ticks, since;

    NativeCrystalDropProbe() {
        if (Boolean.getBoolean("saodg.packNativeCrystalDropAcceptance")) { MinecraftForge.EVENT_BUS.addListener(this::tick); }
    }

    private void tick(TickEvent.ServerTickEvent event) {
        if (done || event.phase != TickEvent.Phase.END || ++ticks < 40) { return; }
        var server = event.getServer(); var runtime = InstanceService.require(server); var level = server.getLevel(InstanceServiceDimension.KEY);
        try {
            require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private directory mismatch");
            require(!SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get() && !SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get()
                    && !SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get() && !SaodgConfig.DEVELOPMENT_MATERIAL_REWARDS.get()
                    && SaodgConfig.PRESET.get() == SaodgConfig.Preset.SAO_SERVER && runtime.healthy(), "Private gates or journal changed");
            var run = runtime.run(RUN);
            require(run != null && runtime.slots().get(run.record.slot).state() == SlotAllocator.State.QUARANTINED, "Known asset quarantine must stay intact");
            if (!forced) {
                require(server.getPlayerList().getPlayerCount() == 0, "No existing online players allowed");
                targetForced = level.getForcedChunks().contains(net.minecraft.world.level.ChunkPos.asLong(14, 4));
                itemForced = level.getForcedChunks().contains(net.minecraft.world.level.ChunkPos.asLong(14, 5));
                level.setChunkForced(14, 4, true); level.setChunkForced(14, 5, true);
                level.getChunk(14, 4); level.getChunk(14, 5); forced = true; since = server.getTickCount(); return;
            }
            require(server.getTickCount() - since < 200, "Known fixture entity chunk loading timed out");
            if (!level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(14, 4)) || !level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.asLong(14, 5))) { return; }
            require(level.getEntity(TARGET) instanceof Zombie, "Known live managed target missing");
            var target = (Zombie) level.getEntity(TARGET);
            require(target.isAlive() && runtime.isRegisteredEnemy(run, target) && RUN.equals(runtime.ownerOf(target)), "Managed target must have exact runtime registration");
            require(level.getEntity(ORIGINAL_ITEM) instanceof ItemEntity, "Existing quarantined item must remain physically present");
            var original = (ItemEntity) level.getEntity(ORIGINAL_ITEM); var originalStack = original.getItem().copy();
            require(itemId(originalStack).equals("mod_1cab0b39:moonlight_crystal") && originalStack.getCount() == 1, "Existing physical asset does not match evidence");
            connection = new NativeTrialProbe(false); var actor = NativeOwnerProbe.prepareActor(server, "dg_crystal"); connection.actors.add(actor);
            server.getPlayerList().placeNewPlayer(actor.connection(), actor.player()); var player = actor.player();
            require(player.level() == server.overworld() && runtime.runForPlayer(player.getUUID()) == null, "Probe actor must stay outside every instance");
            var nativeHandler = Class.forName(OWNER).getMethod("onDeath", LivingDeathEvent.class);
            var ordinary = Objects.requireNonNull(EntityType.ZOMBIE.create(server.overworld())); ordinary.moveTo(player.getX(), player.getY(), player.getZ(), 0, 0);
            var forged = new CompoundTag(); forged.putUUID("run_id", RUN); ordinary.getPersistentData().put("saodg", forged);
            long seed = dropSeed(ordinary); ordinary.getRandom().setSeed(seed);
            var bounds = player.getBoundingBox().inflate(4); var beforeItems = server.overworld().getEntitiesOfClass(ItemEntity.class, bounds).stream().map(ItemEntity::getUUID).collect(java.util.stream.Collectors.toSet());
            nativeHandler.invoke(null, new LivingDeathEvent(ordinary, ordinary.damageSources().playerAttack(player)));
            var created = server.overworld().getEntitiesOfClass(ItemEntity.class, bounds).stream().filter(item -> !beforeItems.contains(item.getUUID())).toList();
            require(created.size() == 1 && itemId(created.get(0).getItem()).equals("mod_1cab0b39:moonlight_crystal") && created.get(0).getItem().getCount() == 1,
                    "Seeded native ordinary-world callback must still produce exactly one real crystal despite forged run NBT");
            var positive = created.get(0); var crystal = positive.getItem().getItem(); int oldCount = count(player.getInventory().items, crystal);
            positive.setNoPickUpDelay(); positive.playerTouch(player);
            require(positive.isRemoved() && count(player.getInventory().items, crystal) == oldCount + 1, "Positive-control crystal must be preserved through actual pickup");
            var saves = PlayerSaveBarrier.nativeFiles(server); saves.save(player); var disk = saves.read(player.getUUID());
            int stored = disk == null ? -1 : disk.getList("Inventory", Tag.TAG_COMPOUND).stream().map(tag -> ItemStack.of((CompoundTag) tag)).filter(stack -> stack.is(crystal)).mapToInt(ItemStack::getCount).sum();
            require(stored == oldCount + 1, "Actual player file must retain the positive-control crystal");
            var managedBounds = target.getBoundingBox().inflate(8); var beforeManagedItems = level.getEntitiesOfClass(ItemEntity.class, managedBounds).stream().map(ItemEntity::getUUID).collect(java.util.stream.Collectors.toSet());
            float health = target.getHealth(); var deaths = Set.copyOf(run.record.confirmedEnemyDeaths); var links = Map.copyOf(run.record.nativeExperienceLinks);
            target.getRandom().setSeed(seed); var managedEvent = new LivingDeathEvent(target, target.damageSources().playerAttack(player));
            nativeHandler.invoke(null, managedEvent);
            require(level.getEntitiesOfClass(ItemEntity.class, managedBounds).stream().map(ItemEntity::getUUID).collect(java.util.stream.Collectors.toSet()).equals(beforeManagedItems)
                    && !managedEvent.isCanceled() && target.isAlive() && target.getHealth() == health
                    && run.record.confirmedEnemyDeaths.equals(deaths) && run.record.nativeExperienceLinks.equals(links), "Managed native drop callback must create no item and change no death or XP facts");
            require(SaoHookStatus.binary(OWNER).equals("HOOK_OBSERVED"), "Actual native handler must execute the applied pinned mixin");
            require(level.getEntity(ORIGINAL_ITEM) == original && ItemStack.matches(original.getItem(), originalStack)
                    && runtime.slots().get(run.record.slot).state() == SlotAllocator.State.QUARANTINED, "Existing unknown asset and quarantine must stay intact");
            report.put("scope", "actual_native_transformed_drop_handler_seeded_explicit_death_events_not_real_kill_or_full_dual_trial");
            report.put("actor", player.getUUID().toString()); report.put("seed", seed); report.put("positive_control_item", positive.getUUID().toString());
            report.put("ordinary_forged_nbt_drop_and_saved_pickup", true); report.put("managed_native_callback_suppressed", true);
            report.put("original_asset_and_quarantine_preserved", true); report.put("hook_status", SaoHookStatus.binary(OWNER)); finish(server, true);
        } catch (Throwable error) {
            report.put("error", error.toString()); LoggerFactory.getLogger("SAODG-Native-Crystal").error("SAODG_NATIVE_CRYSTAL_FAILED", error); finish(server, false);
        }
    }

    private void finish(MinecraftServer server, boolean passed) {
        if (done) { return; } done = true;
        if (connection != null) { connection.closeActors(server); report.put("connection", connection.report); }
        if (forced) { var level = server.getLevel(InstanceServiceDimension.KEY); level.setChunkForced(14, 4, targetForced); level.setChunkForced(14, 5, itemForced); }
        report.put("passed", passed && (connection == null || !connection.report.containsKey("cleanup_error")));
        try {
            var file = Path.of("native-crystal-drop-probe-" + UUID.randomUUID() + ".json");
            Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(report), StandardOpenOption.CREATE_NEW);
            LoggerFactory.getLogger("SAODG-Native-Crystal").info("SAODG_NATIVE_CRYSTAL_RESULT {} {}", file, report);
        } catch (Exception error) { LoggerFactory.getLogger("SAODG-Native-Crystal").error("Private crystal report write failed", error); }
    }

    private static long dropSeed(Zombie zombie) {
        for (long seed = 0; seed < 100000; seed++) { zombie.getRandom().setSeed(seed); if (zombie.getRandom().nextDouble() < .003) { return seed; } }
        throw new IllegalStateException("No bounded deterministic drop seed found");
    }
    private static int count(List<ItemStack> stacks, Item item) { return stacks.stream().filter(stack -> stack.is(item)).mapToInt(ItemStack::getCount).sum(); }
    private static String itemId(ItemStack stack) { return Objects.requireNonNull(net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem())).toString(); }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
