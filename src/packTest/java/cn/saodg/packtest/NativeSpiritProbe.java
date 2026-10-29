package cn.saodg.packtest;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import cn.saodg.infrastructure.persistence.CompanionLease;
import cn.saodg.infrastructure.persistence.PlayerSaveBarrier;
import cn.saodg.platform.forge.ReturnLocation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Actual finite native summons, unaccelerated expiry, asset guard and settlement cleanup. */
final class NativeSpiritProbe {
    final Map<String, Object> report = new LinkedHashMap<>();
    private ServerPlayer owner;
    private InstanceService.RuntimeRun run;
    private Mob first, lasting;
    private CompanionLease firstLease, lastingLease;
    private Method summon, expire;
    private Vec3 home;
    private float yaw, pitch;
    private UUID itemProof;
    private int since, stage;
    private boolean ended;

    boolean tick(InstanceService runtime, NativeTrialProbe team) throws Exception {
        if (stage == 2) { return true; }
        if (stage == 0) {
            owner = team.actors.get(0).player(); run = team.run; home = owner.position(); yaw = owner.getYRot(); pitch = owner.getXRot();
            since = owner.server.getTickCount();
            var target = run.record.managed.values().stream().filter(value -> value.required()).map(value -> owner.serverLevel().getEntity(value.id())).filter(value -> value != null && value.isAlive()).findFirst().orElseThrow();
            var point = target.position().add(0, 0, 4); require(ReturnLocation.safe(owner.serverLevel(), point.x, point.y, point.z), "Spirit owner approach unsafe");
            owner.setPos(point); owner.setYRot(180); owner.setXRot(0); runtime.encounters().authorizedSkillLocation(run, owner);
            summon = Class.forName("cn.blockforge.generated.mod1cab0b39.SpiritPets").getMethod("summon", ServerPlayer.class, int.class, long.class);
            expire = Class.forName("cn.blockforge.generated.mod1cab0b39.SaoMount").getMethod("expireSpiritPet");
            firstLease = create(runtime, 60); first = (Mob) owner.serverLevel().getEntity(firstLease.binding.entity()); first.setNoAi(true);
            report.put("actual_native_birth_nonce_owner_and_run", true); report.put("native_duration", 60); report.put("type", firstLease.binding.entityType());
            var clone = first.getType().create(owner.serverLevel()); require(clone != null, "Spirit copied-body control unavailable");
            try {
                clone.load(first.saveWithoutId(new CompoundTag()));
                require(runtime.ownerOf(clone) == null && runtime.ownerOf(first).equals(run.record.id), "Only actual indexed spirit may acquire combat authority");
                expire.invoke(clone);
                report.put("copied_body_marked_real_lease_ended", firstLease.nativeEndObserved);
                report.put("original_body_alive_after_copied_end", !first.isRemoved() && first.isAlive());
                require(!firstLease.nativeEndObserved && !first.isRemoved(), "Copied spirit body forged native end confirmation for the live original");
            } finally { clone.discard(); }
            report.put("copied_body_cannot_confirm_original_end", true);
            require(first.getMainHandItem().isEmpty(), "Fixture must not overwrite existing spirit equipment");
            itemProof = UUID.randomUUID(); var asset = new ItemStack(Items.IRON_INGOT); asset.getOrCreateTag().putUUID("saodg_spirit_fixture", itemProof);
            first.setItemSlot(EquipmentSlot.MAINHAND, asset); var before = first.saveWithoutId(new CompoundTag()); expire.invoke(first);
            require(!first.isRemoved() && first.saveWithoutId(new CompoundTag()).equals(before) && !firstLease.nativeEndObserved,
                    "Native end erased a spirit carrying an item or changed its assets");
            if (Boolean.getBoolean("saodg.packNativeSpiritCorruptBindingAcceptance")) { corruptBindings(runtime); }
            require(owner.getInventory().add(first.getMainHandItem().copy()), "No inventory space to retain the fixture-owned spirit item");
            first.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY); report.put("nonempty_spirit_preserved_item_transferred_to_owner", true);
            stage = 1; return false;
        }
        require(owner.server.getTickCount() - since < 180, "Native finite spirit did not expire and settle");
        if (!first.isRemoved() || firstLease.state != CompanionLease.State.CONFIRMED) { return false; }
        require(firstLease.nativeEndObserved && owner.serverLevel().getGameTime() >= firstLease.binding.token().getLong("until")
                && runtime.ownerOf(first) == null, "Natural spirit expiry lacks original end provenance or retired authority");
        report.put("natural_expiry_and_confirmed_native_end", true);
        lastingLease = create(runtime, 4000); lasting = (Mob) owner.serverLevel().getEntity(lastingLease.binding.entity()); lasting.setNoAi(true);
        report.put("second_long_lived_native_birth", true); restore(runtime); stage = 2; return true;
    }

    private CompanionLease create(InstanceService runtime, long duration) throws Exception {
        var before = java.util.Set.copyOf(run.record.companions.keySet()); summon.invoke(null, owner, 0, duration);
        var added = run.record.companions.values().stream().filter(value -> !before.contains(value.id)).toList();
        require(added.size() == 1, "Actual native summon did not create exactly one companion lease"); var lease = added.get(0);
        var body = owner.serverLevel().getEntity(lease.binding.entity());
        require(body instanceof Mob && lease.binding.port().equals("sao:spirit_birth_v1") && lease.state == CompanionLease.State.ACTIVE
                && runtime.ownerOf(body).equals(run.record.id) && owner.getUUID().equals(runtime.contributingPlayer(body))
                && body.getPersistentData().getCompound("saodg").getUUID("birth_nonce").equals(lease.binding.token().getUUID("birth"))
                && lease.binding.token().getLong("until") == owner.serverLevel().getGameTime() + duration, "Native birth timing or instance/owner binding failed");
        return lease;
    }

    private void corruptBindings(InstanceService runtime) throws Exception {
        var nativeMount = Class.forName("cn.blockforge.generated.mod1cab0b39.SaoMount");
        String ownerKey = (String) nativeMount.getField("TAG_PET_OWNER").get(null), untilKey = (String) nativeMount.getField("TAG_PET_UNTIL").get(null);
        var original = first.getPersistentData().copy(); var results = new LinkedHashMap<String, Object>(); report.put("corrupt_binding_end_controls", results);
        for (String control : java.util.List.of("nonce_missing", "nonce_changed", "marker_wrong_type", "owner_missing", "owner_changed", "until_missing", "until_changed")) {
            var data = first.getPersistentData();
            try {
                switch (control) {
                    case "nonce_missing" -> data.getCompound("saodg").remove("birth_nonce");
                    case "nonce_changed" -> data.getCompound("saodg").putUUID("birth_nonce", UUID.randomUUID());
                    case "marker_wrong_type" -> data.putString("saodg", "invalid_fixture_marker");
                    case "owner_missing" -> data.remove(ownerKey);
                    case "owner_changed" -> data.putUUID(ownerKey, UUID.randomUUID());
                    case "until_missing" -> data.remove(untilKey);
                    case "until_changed" -> data.putLong(untilKey, data.getLong(untilKey) + 1);
                    default -> throw new IllegalStateException(control);
                }
                require(runtime.ownerOf(first) == null, "Corrupt binding retained native spirit combat authority");
                var before = first.saveWithoutId(new CompoundTag()); expire.invoke(first);
                results.put(control, Map.of("original_body_alive", !first.isRemoved() && first.isAlive(), "native_end_observed", firstLease.nativeEndObserved,
                        "item_count_on_body", first.getMainHandItem().getCount()));
                require(!first.isRemoved() && first.saveWithoutId(new CompoundTag()).equals(before) && !firstLease.nativeEndObserved,
                        "Unresolved spirit binding allowed native deletion of its item-bearing body: " + control);
            } finally {
                for (String key : data.getAllKeys().stream().toList()) { data.remove(key); }
                for (String key : original.getAllKeys()) { data.put(key, original.get(key).copy()); }
            }
        }
        require(run.record.id.equals(runtime.ownerOf(first)), "Restoring the fixture's original fields did not restore its original identity");
        report.put("original_fields_restored_without_rebinding", true);
    }

    void observe(InstanceService runtime) {
        if (lasting == null || ended || !lasting.isRemoved()) { return; }
        require(lasting.level().getGameTime() < lastingLease.binding.token().getLong("until") && lastingLease.nativeEndObserved,
                "Long-lived spirit did not produce a native end before its natural deadline");
        require(!run.record.phase.isCombatTimed(), "Long spirit ended before settlement or return");
        ended = true; report.put("long_spirit_end_observed_phase", run.record.phase.name()); report.put("long_spirit_ended_before_deadline", true);
    }
    void returned(InstanceService runtime) throws Exception {
        observe(runtime);
        require(ended && lastingLease.state == CompanionLease.State.CONFIRMED && owner.level() == owner.server.overworld()
                && runtime.run(run.record.id) == null && runtime.ownerOf(lasting) == null, "Settlement/return did not finish the long spirit lease");
        var saves = PlayerSaveBarrier.nativeFiles(owner.server); saves.save(owner); var file = saves.read(owner.getUUID()); int count = 0;
        for (var tag : file.getList("Inventory", Tag.TAG_COMPOUND)) {
            var stack = ItemStack.of((CompoundTag) tag);
            if (stack.hasTag() && stack.getTag().hasUUID("saodg_spirit_fixture") && stack.getTag().getUUID("saodg_spirit_fixture").equals(itemProof)) { count += stack.getCount(); }
        }
        require(count == 1, "Fixture-owned protected spirit item was lost or duplicated after return");
        report.put("settlement_return_cleanup_and_saved_item", true);
        report.put("scope", "native_summon_helper_birth_expiry_end_identity_asset_preservation_and_settlement_not_skill_costs_or_all_spirits");
        java.nio.file.Files.writeString(java.nio.file.Path.of("native-spirit-probe-" + owner.getUUID() + ".json"), new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(report), java.nio.file.StandardOpenOption.CREATE_NEW);
    }
    void restore(InstanceService runtime) {
        // A negative control may expose deletion. Retain only the uniquely marked item created by this fixture,
        // then let the actual original body's native callback confirm its end; never erase unknown equipment.
        if (first != null && first.isRemoved() && firstLease != null && !firstLease.nativeEndObserved && itemProof != null) {
            try {
                var item = first.getMainHandItem();
                if (item.hasTag() && item.getTag().hasUUID("saodg_spirit_fixture") && item.getTag().getUUID("saodg_spirit_fixture").equals(itemProof)
                        && owner.getInventory().add(item.copy())) {
                    first.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY); expire.invoke(first);
                    report.put("fixture_item_retained_after_negative_control", true);
                }
            } catch (Exception error) { report.put("fixture_cleanup_error", error.toString()); }
        }
        if (owner != null && home != null && runtime.runForPlayer(owner.getUUID()) == run) {
            owner.setPos(home); owner.setYRot(yaw); owner.setXRot(pitch); runtime.encounters().authorizedSkillLocation(run, owner);
        }
    }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
