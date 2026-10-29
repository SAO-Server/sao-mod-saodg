package cn.saodg.packtest;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.infrastructure.persistence.CompanionLease;
import cn.saodg.integration.sao.SaoCompanions;
import cn.saodg.platform.forge.ReturnLocation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.registries.RegistryObject;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Native registration fixture, then real PetSystem summon, pet melee, contribution and owner-led storage. */
final class NativePetProbe {
    final Map<String, Object> report = new LinkedHashMap<>();
    private ServerPlayer player;
    private Mob pet;
    private LivingEntity target;
    private Object ledger;
    private Method pets;
    private CompoundTag row, beforeOwners;
    private CompanionLease lease;
    private InstanceService runtime;
    private InstanceService.RuntimeRun run;
    private net.minecraft.world.phys.Vec3 home;
    private int stage, since, actionsBefore;
    private boolean closed;
    private final boolean ai = Boolean.getBoolean("saodg.packNativePetAiAcceptance");
    private record TargetFixture(LivingEntity entity, double maximum, float health) {}
    private final java.util.List<TargetFixture> aiTargets = new java.util.ArrayList<>();
    private net.minecraft.world.phys.Vec3 aiStart;
    private boolean pathObserved;
    private double maximumMovement;

    boolean tick(InstanceService service, NativeTrialProbe own, NativeTrialProbe other) throws Exception {
        if (closed) { return true; }
        if (stage == 0) {
            runtime = service; run = own.run; player = own.actors.get(0).player(); home = player.position();
            since = player.server.getTickCount(); target = target(own);
            var nativePet = Class.forName("cn.blockforge.generated.mod1cab0b39.SaoPet");
            var nativeLedger = Class.forName("cn.blockforge.generated.mod1cab0b39.PetLedger");
            var system = Class.forName("cn.blockforge.generated.mod1cab0b39.PetSystem");
            ledger = nativeLedger.getMethod("get", net.minecraft.server.MinecraftServer.class).invoke(null, player.server);
            pets = nativeLedger.getMethod("pets", UUID.class);
            require(((ListTag) pets.invoke(ledger, player.getUUID())).isEmpty(), "Fixture requires a new actor with no existing pet assets");
            beforeOwners = ((SavedData) ledger).save(new CompoundTag()).getCompound("Owners").copy();
            beforeOwners.remove(player.getUUID().toString());
            @SuppressWarnings("unchecked") var types = (Map<String, RegistryObject<EntityType<?>>>) Class.forName("cn.blockforge.generated.mod1cab0b39.GeneratedMod").getField("PET_TYPES").get(null);
            var type = types.entrySet().stream().sorted(Map.Entry.comparingByKey()).findFirst().orElseThrow().getValue().get();
            var seed = (Mob) type.create(player.serverLevel()); require(seed != null && nativePet.isInstance(seed), "Registered native pet factory unavailable");
            // Prepare one new native roster record, without claiming a wild capture or forging ledger/deployment tags.
            seed.setPos(player.position()); nativePet.getMethod("begin", ServerPlayer.class).invoke(seed, player);
            nativeLedger.getMethod("store", nativePet, boolean.class).invoke(ledger, seed, false);
            require(seed.isRemoved(), "Native preparation store must retire its original body");
            var rows = (ListTag) pets.invoke(ledger, player.getUUID()); require(rows.size() == 1, "Native pet preparation did not create exactly one record");
            row = rows.getCompound(0); require(!row.getBoolean("Deployed") && row.hasUUID("Id"), "Native record must be stored before summon");
            report.put("fixture_native_registration_not_wild_capture", true); report.put("record", row.getUUID("Id").toString());
            var approach = target.position().add(0, 0, 4);
            require(ReturnLocation.safe(player.serverLevel(), approach.x, approach.y, approach.z), "Pet fixture owner approach is unsafe");
            player.setPos(approach); runtime.encounters().authorizedSkillLocation(run, player);
            system.getMethod("select", ServerPlayer.class, int.class).invoke(null, player, 0);
            system.getMethod("summon", ServerPlayer.class).invoke(null, player);
            require(row.getBoolean("Deployed") && row.hasUUID("Entity"), "Actual native summon did not deploy the stored pet");
            pet = (Mob) player.serverLevel().getEntity(row.getUUID("Entity"));
            require(pet != null && nativePet.isInstance(pet), "Summoned native body missing from live entity index");
            pet.setNoAi(true);
            lease = run.record.companions.values().stream().filter(value -> value.binding.entity().equals(pet.getUUID())).findFirst().orElseThrow();
            require(run.record.id.equals(runtime.ownerOf(pet)) && player.getUUID().equals(runtime.contributingPlayer(pet))
                    && lease.state == CompanionLease.State.ACTIVE, "Actual native pet was not bound to its instance and contributor");
            report.put("native_summon_and_authoritative_lease", true); report.put("type", String.valueOf(net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(type)));
            if (Boolean.getBoolean("saodg.packNativePetRestartPrepare")) {
                NativePetRestartProbe.checkpoint(runtime, own, other, pet, lease, ledger, row);
                throw new IllegalStateException("Explicit restart checkpoint unexpectedly returned");
            }
            var clone = type.create(player.serverLevel()); require(clone != null, "Native clone control unavailable");
            try {
                clone.load(pet.saveWithoutId(new CompoundTag())); clone.setPos(pet.position());
                require(new SaoCompanions(player.server).inspect(clone).isPresent() && runtime.ownerOf(clone) == null
                        && runtime.contributingPlayer(clone) == null && !SaodgApi.canHarm(clone, target), "Copied native deployment must not grant authority to another body");
            } finally { clone.discard(); }
            report.put("copied_actual_native_deployment_rejected", true);
            var petHome = pet.position(); var foreign = target(other); var before = foreign.saveWithoutId(new CompoundTag());
            pet.setPos(foreign.position().add(0, 0, 1)); pet.doHurtTarget(foreign);
            require(!SaodgApi.canHarm(pet, foreign) && foreign.saveWithoutId(new CompoundTag()).equals(before), "Colocated native pet melee modified another instance");
            pet.setPos(petHome); report.put("colocated_foreign_native_melee_rejected", true);
            if (Boolean.getBoolean("saodg.packNativePetFollowAcceptance")) {
                report.put("native_follow", NativePetFollowProbe.verify(runtime, run, player, pet, other));
            }
            if (ai) {
                for (var managed : run.record.managed.values()) {
                    var entity = player.serverLevel().getEntity(managed.id());
                    if (entity instanceof LivingEntity living && living.isAlive()) {
                        aiTargets.add(new TargetFixture(living, living.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).getBaseValue(), living.getHealth()));
                        living.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(512); living.setHealth(512);
                    }
                }
                actionsBefore = run.record.actions.getOrDefault(player.getUUID(), 0);
                aiStart = pet.position(); pet.setTarget(null); pet.setNoAi(false);
                report.put("fixture_target_health", 512); report.put("native_ai_enabled_without_forced_target_or_navigation", true);
                stage = 10; return false;
            }
            pet.setPos(target.position().add(0, 0, 1));
            require(SaodgApi.canHarm(pet, target), "Legitimate native pet lost own-room attack permission");
            float health = target.getHealth(); target.invulnerableTime = 0;
            actionsBefore = run.record.actions.getOrDefault(player.getUUID(), 0);
            require(pet.doHurtTarget(target) && target.isAlive() && target.getHealth() < health, "Actual native pet melee did not damage its own target");
            report.put("native_melee_health_loss", health - target.getHealth()); stage = 1; return false;
        }
        require(player.server.getTickCount() - since < (ai ? 500 : 160), "Native pet flow did not finish at stage " + stage);
        if (stage == 10) {
            require(!pet.isNoAi() && runtime.ownerOf(pet) != null, "Native AI body lost its active deployment");
            pathObserved |= pet.getNavigation().getPath() != null;
            maximumMovement = Math.max(maximumMovement, pet.position().distanceToSqr(aiStart));
            var chosen = pet.getTarget();
            if (chosen != null && run.record.managed.containsKey(chosen.getUUID())) { report.put("native_ai_selected_managed_target", chosen.getUUID().toString()); }
            var hit = aiTargets.stream().map(TargetFixture::entity).filter(entity -> entity == chosen && entity.isAlive() && entity.getHealth() < 512).findFirst();
            if (hit.isEmpty() || !pathObserved || maximumMovement <= 1 || run.record.actions.getOrDefault(player.getUUID(), 0) <= actionsBefore) { return false; }
            target = hit.get();
            require(SaodgApi.canHarm(pet, target), "AI damaged target without current own-instance permission");
            report.put("native_ai_actual_health_loss", 512 - target.getHealth()); report.put("native_ai_path_observed", true);
            report.put("native_ai_maximum_movement_squared", maximumMovement); report.put("ai_damage_contribution_bound_to_owner", true);
            target.setHealth(1); target.invulnerableTime = 0; stage = 11; return false;
        }
        if (stage == 11) {
            if (target.isAlive()) { return false; }
            report.put("native_ai_lethal_attack_without_manual_damage_call", true); stage = 2;
        }
        if (stage == 1) {
            if (run.record.actions.getOrDefault(player.getUUID(), 0) <= actionsBefore) { return false; }
            report.put("melee_contribution_bound_to_owner", true);
            // One controlled lethal target input; actual SaoPet.doHurtTarget and Forge death/XP events remain unchanged.
            target.setHealth(1); target.invulnerableTime = 0;
            require(pet.doHurtTarget(target) && !target.isAlive(), "Native pet lethal melee failed"); stage = 2; return false;
        }
        if (stage == 2) {
            if (!run.record.confirmedEnemyDeaths.contains(target.getUUID())) { return false; }
            var link = run.record.nativeExperienceLinks.get(target.getUUID());
            if (link != null) { require(runtime.nativeExperience().entry(link).player.equals(player.getUUID()), "Pet kill XP assigned to another member"); }
            report.put("confirmed_pet_kill", target.getUUID().toString()); report.put("player_native_xp_link", link == null ? "none_observed" : link.toString());
            runtime.companions().requestReturn(run, player.getUUID()); stage = 3; return false;
        }
        if (lease.state != CompanionLease.State.CONFIRMED) { return false; }
        require(pet.isRemoved() && !row.getBoolean("Deployed") && runtime.ownerOf(pet) == null, "Owner-led recall retained a deployed body or combat authority");
        var expected = ((SavedData) ledger).save(new CompoundTag());
        var disk = AtomicNbtStore.decode(Files.readAllBytes(player.server.getWorldPath(LevelResource.ROOT).resolve("data/sao_pet_roster.dat")));
        require(expected.equals(disk.getCompound("data")), "Native recalled roster was not confirmed on disk");
        var owners = expected.getCompound("Owners").copy(); owners.remove(player.getUUID().toString());
        require(owners.equals(beforeOwners), "Other native pet owners' records changed");
        report.put("native_storage_disk_confirmation_and_other_owners_preserved", true);
        report.put("scope", ai ? "native_pet_goal_targeting_path_and_damage_controlled_high_health_then_one_health_target_not_wild_capture_or_all_pet_skills"
                : "native_registered_pet_summon_melee_owner_credit_and_storage_not_wild_capture_ai_or_all_pet_skills");
        java.nio.file.Files.writeString(java.nio.file.Path.of("native-pet-probe-" + player.getUUID() + ".json"), new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(report), java.nio.file.StandardOpenOption.CREATE_NEW);
        close(); return true;
    }

    void close() {
        if (closed) { return; } closed = true;
        if (player == null) { return; }
        for (var fixture : aiTargets) {
            if (fixture.entity().isAlive()) {
                fixture.entity().getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(fixture.maximum());
                fixture.entity().setHealth(fixture.health());
            }
        }
        player.setPos(home); runtime.encounters().authorizedSkillLocation(run, player);
    }
    private static LivingEntity target(NativeTrialProbe team) {
        var level = team.actors.get(0).player().serverLevel();
        return team.run.record.managed.values().stream().filter(value -> value.required()).map(value -> level.getEntity(value.id()))
                .filter(value -> value instanceof LivingEntity living && living.isAlive()).map(value -> (LivingEntity) value).findFirst().orElseThrow();
    }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
