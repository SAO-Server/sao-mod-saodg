package cn.saodg.packtest;

import cn.saodg.api.CompanionPort;
import cn.saodg.api.NativeExperiencePort;
import cn.saodg.application.InstanceService;
import cn.saodg.application.PointsExperienceSettlement;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.NativeExperienceRecord;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.integration.NativeEncounterEntities;
import cn.saodg.integration.sao.SaoAbilityItems;
import cn.saodg.integration.sao.SaoCompanions;
import cn.saodg.integration.sao.SaoCoreApiBridge;
import cn.saodg.integration.sao.SaoExperiencePort;
import cn.saodg.integration.sao.SaoPointsExperiencePort;
import cn.saodg.integration.sao.SaoRangedItems;
import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Joint NeoForge smoke using the two production-mapped JARs and disposable player files. */
final class CoreConsolidationProbe {
    private static final Logger LOG = LoggerFactory.getLogger("SAODG-Core-Probe");

    CoreConsolidationProbe() {
        if (Boolean.getBoolean("saodg.packCoreConsolidationAcceptance")) {
            MinecraftForge.EVENT_BUS.addListener(this::started);
        }
    }

    private void started(ServerStartedEvent event) {
        var server = event.getServer();
        var directory = Path.of("").toAbsolutePath().normalize();
        if (!(directory.endsWith(Path.of("build", "p3b-step2", "joint-runtime"))
                || directory.endsWith(Path.of("build", "recovery-gaps", "joint-runtime")))
                || server.getPlayerList().getPlayerCount() != 0) {
            LOG.error("SAODG_CORE_CONSOLIDATION_FAILED: expected a fresh isolated directory with zero players");
            return;
        }
        var actors = new ArrayList<NativeOwnerProbe.Actor>();
        PlayerTeam team = null;
        Throwable failure = null;
        try {
            var runtime = InstanceService.require(server);
            require(runtime.runs().isEmpty(), "Joint probe requires zero active runs");
            require(SaoCoreApiBridge.isLoaded(), "Core is missing");
            classify(server.overworld());
            for (String name : Set.of("dg_core_a", "dg_core_b")) {
                var actor = NativeOwnerProbe.prepareActor(server, name);
                actors.add(actor);
                server.getPlayerList().placeNewPlayer(actor.connection(), actor.player());
                actor.player().setGameMode(GameType.SURVIVAL);
            }
            team = CorePartyFixture.create(server, actors);
            var player = actors.get(0).player();
            var party = runtime.profiles().party(player.getUUID());
            require(party.known() && party.value().socialId().equals(team.getName())
                    && Set.copyOf(party.value().onlineMembers()).equals(Set.of(player.getUUID(), actors.get(1).player().getUUID())),
                    "The Core party profile must report the two disposable teammates");
            var profile = runtime.profiles().profile(player.getUUID());
            require(profile.level().known() && profile.downed().known() && !profile.downed().value(), "Core profile unavailable");
            require(player.addTag("sao_oath_open_floor_v1:6") && SaoCoreApiBridge.unlockedFloor(player) == 6,
                    "Core story-floor access must recognize the authoritative unlock tag");
            verifyPayments(player);
            verifyKillExperience(player);
            verifyPetRecovery(player);
        } catch (Throwable error) {
            failure = error;
        } finally {
            try {
                CorePartyFixture.remove(server, team);
                for (var actor : actors) {
                    try {
                        if (server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) {
                            server.getPlayerList().remove(actor.player());
                        }
                    } finally {
                        actor.channel().finishAndReleaseAll();
                    }
                }
            } catch (Throwable cleanup) {
                if (failure == null) { failure = cleanup; } else { failure.addSuppressed(cleanup); }
            }
            if (failure == null) { LOG.info("SAODG_CORE_CONSOLIDATION_PASSED"); }
            else { LOG.error("SAODG_CORE_CONSOLIDATION_FAILED", failure); }
            server.halt(false);
        }
    }

    private static void classify(net.minecraft.server.level.ServerLevel level) {
        var bow = ForgeRegistries.ITEMS.getValue(new ResourceLocation("sao_core", "northern_icebow"));
        var sword = ForgeRegistries.ITEMS.getValue(new ResourceLocation("sao_core", "elucidator"));
        require(bow != null && SaoRangedItems.bow(new ItemStack(bow)), "Ice bow did not use the Core ranged policy");
        require(sword != null && SaoAbilityItems.ability(new ItemStack(sword)), "Core sword did not use the cast policy");
        require(!SaoRangedItems.bow(new ItemStack(Items.BOW)) && !SaoAbilityItems.ability(new ItemStack(Items.STICK)),
                "Core classification changed the handling of vanilla items");
        var nativeMob = NativeEncounterEntities.create(level, "sao_core:green_goblin");
        var ordinary = Objects.requireNonNull(EntityType.ZOMBIE.create(level));
        try {
            require(NativeEncounterEntities.matches(nativeMob) && !NativeEncounterEntities.matches(ordinary),
                    "Only an approved native entity must match");
        } finally {
            nativeMob.discard();
            ordinary.discard();
        }
    }

    private static void verifyPayments(ServerPlayer player) throws Exception {
        var saves = PlayerSaveBarrier.singlePlayerFiles(player.server);
        var port = new SaoExperiencePort(saves);
        int before = SaoCoreApiBridge.xp(player);
        var entry = new NativeExperienceRecord(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), player.getUUID(), 13, "minecraft:zombie", port.id(), "Core probe");
        var plan = port.prepare(player, entry);
        require(port.saveBaseline(player, entry, plan), "Core XP baseline did not match the player file");
        entry.before = plan.before();
        entry.expectedXp = plan.expectedXp();
        entry.inventoryBefore = plan.inventory();
        port.apply(player, entry);
        require(SaoCoreApiBridge.xp(player) == before + 13 && port.receipt(player, entry) == NativeExperiencePort.Receipt.MATCH
                && port.saveAndConfirm(player, entry) == NativeExperiencePort.Confirmation.CONFIRMED,
                "The XP award and receipt must share the same verified player save");

        var points = new SaoPointsExperiencePort();
        UUID source = UUID.randomUUID();
        require(points.available() && points.eligible(player) && !points.full(player), "Core points owner is ineligible");
        require(points.award(player, 1, source), "A fractional award must produce a source receipt");
        var paid = points.profile(player);
        require(PointsExperienceSettlement.hasReceipt(paid, source), "The native points award must seal the exact source");
        require(points.award(player, 1, source) && paid.equals(points.profile(player)), "Replaying a source changed points or the receipt");
        saves.save(player);
        var disk = Objects.requireNonNull(saves.read(player.getUUID()));
        require(disk.hasUUID("UUID") && disk.getUUID("UUID").equals(player.getUUID()) && paid.equals(points.profileFromSave(disk)),
                "The points receipt must match the player file");
    }

    private static void verifyKillExperience(ServerPlayer player) {
        var dungeon = Objects.requireNonNull(player.server.getLevel(InstanceServiceDimension.KEY));
        var vanilla = Objects.requireNonNull(EntityType.ZOMBIE.create(player.serverLevel()));
        var dungeonVanilla = Objects.requireNonNull(EntityType.ZOMBIE.create(dungeon));
        var nativeMob = NativeEncounterEntities.create(player.serverLevel(), "sao_core:green_goblin");
        var dungeonNative = NativeEncounterEntities.create(dungeon, "sao_core:green_goblin");
        var shard = ForgeRegistries.ITEMS.getValue(new ResourceLocation("sao_core", "crystal_shard"));
        require(shard != null, "Native crystal shard is missing");
        try {
            for (var pair : java.util.List.of(java.util.List.of(vanilla, dungeonVanilla), java.util.List.of(nativeMob, dungeonNative))) {
                int before = SaoCoreApiBridge.xp(player);
                int shards = player.getInventory().countItem(shard);
                MinecraftForge.EVENT_BUS.post(new LivingDeathEvent(pair.get(0), player.damageSources().playerAttack(player)));
                int after = SaoCoreApiBridge.xp(player);
                require(after > before, "Ordinary-world death must exercise the positive Core XP path");
                require(player.getInventory().countItem(shard) == shards + (pair.get(0) == nativeMob ? 1 : 0),
                        "Ordinary-world Core monster deaths must still grant one native crystal shard");
                MinecraftForge.EVENT_BUS.post(new LivingDeathEvent(pair.get(1), player.damageSources().playerAttack(player)));
                require(SaoCoreApiBridge.xp(player) == after, "Dungeon death leaked direct Core XP");
            }
        } finally {
            vanilla.discard();
            dungeonVanilla.discard();
            nativeMob.discard();
            dungeonNative.discard();
        }
    }

    private static void verifyPetRecovery(ServerPlayer nearby) throws Exception {
        var server = nearby.server;
        var offline = NativeOwnerProbe.prepareActor(server, "dg_core_pet");
        var type = Objects.requireNonNull(ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation("sao_core", "pet_assassin")));
        var pet = Objects.requireNonNull(type.create(nearby.serverLevel()));
        try {
            require(server.getPlayerList().getPlayer(offline.player().getUUID()) == null, "Pet owner must be offline");
            pet.setPos(nearby.position());
            // Seed ownership through Core's native registration. The assertions use the production adapter.
            pet.getClass().getMethod("begin", ServerPlayer.class).invoke(pet, offline.player());
            var adapter = new SaoCompanions(server);
            var binding = adapter.inspect(pet).orElseThrow();
            require(binding.owner().equals(offline.player().getUUID()) && adapter.matches(binding, pet), "Native deployment identity mismatch");
            require(adapter.recall(binding) == CompanionPort.Recall.WAITING, "Current unloaded body must keep its lease");
            require(nearby.serverLevel().addFreshEntity(pet) && nearby.serverLevel().getEntity(pet.getUUID()) == pet,
                    "Pet body must be loaded for the offline owner");
            require(adapter.entryBindings(offline.player()).equals(java.util.List.of(binding)), "Roster and entity bindings disagree");
            var wrongNonce = binding.token();
            wrongNonce.putUUID("deployment", UUID.randomUUID());
            var superseded = new CompanionPort.Binding(binding.owner(), binding.entity(), binding.entityType(), binding.port(), wrongNonce);
            require(adapter.recall(superseded) == CompanionPort.Recall.CONFLICT && !pet.isRemoved(),
                    "An old nonce must preserve a loaded body with the same entity UUID");
            var wrongType = new CompanionPort.Binding(binding.owner(), binding.entity(), "minecraft:zombie", binding.port(), binding.token());
            require(adapter.recall(wrongType) == CompanionPort.Recall.CONFLICT && !pet.isRemoved(), "A false body type must block native recall");
            var wrongSchema = binding.token();
            wrongSchema.putInt("schema", 2);
            rejectPetRecall(adapter, new CompanionPort.Binding(binding.owner(), binding.entity(), binding.entityType(), binding.port(), wrongSchema));
            rejectPetRecall(adapter, new CompanionPort.Binding(nearby.getUUID(), binding.entity(), binding.entityType(), binding.port(), binding.token()));
            require(!pet.isRemoved(), "Invalid leases must preserve the original body");

            var file = server.getWorldPath(LevelResource.ROOT).resolve("data/sao_pet_roster.dat");
            require(!Files.exists(file), "Pet save-failure probe requires a fresh roster file");
            Files.createDirectory(file);
            try {
                rejectPetRecall(adapter, binding);
                require(pet.isRemoved(), "Native storage must retire the body before disk confirmation");
            } finally {
                Files.delete(file);
            }
            require(adapter.recall(binding) == CompanionPort.Recall.CONFIRMED
                    && adapter.recall(binding) == CompanionPort.Recall.CONFIRMED, "Retry must confirm the same already stored deployment");
            var rows = AtomicNbtStore.decode(Files.readAllBytes(file)).getCompound("data")
                    .getCompound("Owners").getList(binding.owner().toString(), Tag.TAG_COMPOUND);
            require(rows.size() == 1 && rows.getCompound(0).getUUID("Id").equals(binding.token().getUUID("record"))
                    && !rows.getCompound(0).getBoolean("Deployed"), "Disk must contain the single stored pet");
            require(adapter.entryBindings(offline.player()).isEmpty(), "Stored pet still appeared active");
        } finally {
            if (!pet.isRemoved()) pet.discard();
            offline.channel().finishAndReleaseAll();
        }
    }

    private static void rejectPetRecall(SaoCompanions adapter, CompanionPort.Binding binding) throws Exception {
        try {
            adapter.recall(binding);
        } catch (IOException expected) {
            return;
        }
        throw new IllegalStateException("Invalid or unconfirmed pet recall was accepted");
    }

    private static void require(boolean value, String message) {
        if (!value) { throw new IllegalStateException(message); }
    }
}
