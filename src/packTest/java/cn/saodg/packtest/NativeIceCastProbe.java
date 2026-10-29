package cn.saodg.packtest;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import cn.saodg.application.SkillAreaPolicy;
import cn.saodg.domain.layout.Layout;
import cn.saodg.integration.sao.SaoIceBowHooks;
import cn.saodg.integration.sao.SaoSkillHooks;
import cn.saodg.integration.sao.mixin.SaoIceCastAccess;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Native Combat.cast resource/cooldown entry and the unaccelerated IceBowArts timeline. */
final class NativeIceCastProbe {
    final Map<String, Object> report = new LinkedHashMap<>();
    private final int slot;
    private final boolean charged;
    private final List<Integer> hitAges = new java.util.ArrayList<>();
    private CompoundTag fixtureData, fixtureBefore;
    private record TargetFixture(LivingEntity entity, double maximum, float health) {}
    private final List<TargetFixture> targets = new java.util.ArrayList<>();
    private int deathsBefore;
    private ServerPlayer player;
    private InstanceService runtime;
    private InstanceService.RuntimeRun run;
    private LivingEntity target;
    private Method cast, resource, data, age;
    private Field casts;
    private Object previous;
    private Vec3 home, center;
    private float yaw, pitch, health, originalHealth;
    private int selected, displaced = -1, since, stage, lastAge, replacements;
    private boolean hit, closed;

    NativeIceCastProbe() { this(0, false); }
    NativeIceCastProbe(int slot, boolean charged) {
        if (slot < 0 || slot > 3 || charged && slot != 3) { throw new IllegalArgumentException("Invalid native ice case"); }
        this.slot = slot; this.charged = charged;
        report.put("slot", slot); report.put("charged", charged);
    }

    boolean tick(InstanceService runtime, NativeTrialProbe own, NativeTrialProbe other) throws Exception {
        if (closed) { return true; }
        if (stage == 0) {
            this.runtime = runtime; run = own.run;
            player = own.actors.get(0).player(); target = target(own); home = player.position();
            yaw = player.getYRot(); pitch = player.getXRot(); selected = player.getInventory().selected; health = target.getHealth(); originalHealth = health;
            var combat = Class.forName("cn.blockforge.generated.mod1cab0b39.Combat");
            var nativeData = Class.forName("cn.blockforge.generated.mod1cab0b39.PlayerData");
            cast = combat.getMethod("cast", ServerPlayer.class, int.class); resource = nativeData.getMethod("resource", Player.class); data = nativeData.getMethod("get", Player.class);
            casts = Class.forName("cn.blockforge.generated.mod1cab0b39.IceBowArts").getDeclaredField("CASTS"); casts.setAccessible(true);
            require(records().isEmpty(), "New actor already has a native ice cast");
            equip(); aim();
            runtime.encounters().authorizedSkillLocation(run, player);
            if (slot > 0) { prepareFixture(nativeData); }
            int before = resource(), cost = charged ? before : ((int[]) combat.getField("COST").get(null))[slot];
            int cooldown = ((int[]) combat.getField("COOLDOWN").get(null))[slot];
            report.put("entry_conditions", Map.of("allowed", SaoSkillHooks.cast(player), "style", combat.getMethod("style", Player.class).invoke(null, player),
                    "mastery29", nativeData().getInt("mastery29"), "combo", nativeData().getInt("combo"), "resource", before,
                    "windup", nativeData().getInt("windup"), "hitsLeft", nativeData().getInt("hitsLeft"), "recovery", nativeData().getInt("recovery")));
            require(before >= cost && nativeData().getInt(cooldownKey()) == 0, "Native actor is not ready for the selected skill");
            cast.invoke(null, player, slot);
            report.put("entry_observed", Map.of("records", records().size(), "resource", resource(), "cooldown", nativeData().getInt(cooldownKey()), "expected_cost", cost, "expected_cooldown", cooldown));
            require(records().size() == 1 && resource() == before - cost && nativeData().getInt(cooldownKey()) == cooldown, "Native skill entry, cost or cooldown failed");
            require(slot != 3 || nativeData().getBoolean("iceBowEternal") == charged, "Native finisher selected the wrong charge branch");
            previous = records().get(0); center = ((SaoIceCastAccess) previous).saodg$origin();
            age = previous.getClass().getMethod("age"); age.setAccessible(true);
            require(SaoIceBowHooks.castAllowed(player, previous) && center.distanceToSqr(target.position()) < 9, "Native aim has no valid original field near the target");
            report.put("native_combat_entry_cost_and_cooldown", true); report.put("resource_cost", cost); report.put("cooldown", cooldown);
            cast.invoke(null, player, slot);
            require(records().size() == 1 && records().get(0) == previous && resource() == before - cost, "Cooldown retry consumed resources or created a second cast");
            report.put("duplicate_cast_rejected_without_spending", true);
            var foreign = target(other); var foreignBefore = foreign.saveWithoutId(new CompoundTag());
            SaoIceBowHooks.area(player, previous, foreign.position(), 3.5, 14F, 60);
            require(foreign.saveWithoutId(new CompoundTag()).equals(foreignBefore), "A cast accepted a different instance's center");
            report.put("foreign_center_rebinding_rejected", true);
            int room = distantRoom(runtime, own);
            runtime.teleportToRoom(own.run, player, room);
            runtime.encounters().authorizedSkillLocation(own.run, player);
            require(SaoSkillHooks.cast(player) && !SaodgApi.canHarm(player, target) && player.distanceToSqr(target) > 32 * 32, "Movement control does not distinguish original field from current caster");
            report.put("caster_moved_to_other_room_without_direct_target_permission", room);
            since = player.server.getTickCount(); stage = 1; return false;
        }
        require(player.server.getTickCount() - since < 460, "Native ice skill timeline or cooldown failed to finish");
        if (stage == 2) {
            if (nativeData().getInt(cooldownKey()) > 0) { return false; }
            report.put("timeline_and_cooldown_finish", true);
            close(); return true;
        }
        var current = records();
        if (!current.isEmpty()) {
            require(current.size() == 1, "Unexpected concurrent native ice casts"); var next = current.get(0);
            int currentAge = (int) age.invoke(next);
            require(currentAge > lastAge && next != previous && !SaoIceBowHooks.castAllowed(player, previous)
                    && SaoIceBowHooks.castAllowed(player, next) && ((SaoIceCastAccess) next).saodg$origin().equals(center), "Native replacement lost its birth provenance or retained the previous record");
            previous = next; lastAge = currentAge; replacements++;
            if (target.getHealth() < health) {
                require((slot == 1 ? currentAge >= 20 && currentAge <= 70 && currentAge % 10 == 0 : hit ? charged && currentAge > 56 && (currentAge - 56) % 8 == 0 : currentAge == (slot == 3 ? 56 : 22))
                        && target.isAlive() && !SaodgApi.canHarm(player, target)
                        && target.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) && target.getEffect(MobEffects.MOVEMENT_SLOWDOWN).getAmplifier() >= (slot == 3 && !hit ? 6 : 2)
                        && SkillAreaPolicy.permission(player, target) == null, "Native end-of-attack burst did not use its original field or leaked its scope");
                hitAges.add(currentAge); health = target.getHealth(); hit = true;
                report.put("native_damage_ages", hitAges); report.put("actual_health_loss", (slot == 0 ? originalHealth : 512F) - health);
                report.put("original_field_hits_after_caster_moves", true);
            }
            if ((slot == 2 && currentAge == 22) || (slot == 3 && currentAge == 56)) {
                require(SaoSkillHooks.boundEffect(target, "ice_frost") && target.getPersistentData().getUUID("IceFrostOwner").equals(player.getUUID()), "Native cage or dragon did not bind frost to its caster");
                if (slot == 3) {
                    require(SaoSkillHooks.boundEffect(target, "ice_freeze") && target.getPersistentData().getLong("IceFrozenUntil") == player.serverLevel().getGameTime() + (charged ? 70 : 40), "Native dragon freeze duration or instance binding changed");
                }
                report.put("native_frost_and_freeze_binding", true);
            }
            return false;
        }
        require(hit && replacements >= 30 && !SaoIceBowHooks.castAllowed(player, previous), "Timeline or retired record cleanup failed");
        require(slot != 1 || hitAges.stream().anyMatch(value -> value != 30), "Only the shared final burst hit; native rain damage remains unverified");
        require(!charged || hitAges.stream().anyMatch(value -> value > 56), "Charged finisher sustained damage remains unverified");
        require(slot == 0 || run.record.confirmedEnemyDeaths.size() == deathsBefore, "Nonlethal skill fixture caused a death or XP award");
        var before = target.saveWithoutId(new CompoundTag());
        SaoIceBowHooks.area(player, previous, center, 3.5, 14F, 60);
        require(target.saveWithoutId(new CompoundTag()).equals(before) && SkillAreaPolicy.permission(player, target) == null, "Retired cast regained damage permission or left an area scope");
        report.put("record_replacements", replacements); report.put("retired_cast_rejected_and_scope_unwound", true);
        report.put("scope", "native_combat_cast_entry_real_player_ticks_controlled_teleport_and_fixture_inputs_not_remote_input");
        stage = 2; return false;
    }

    private String cooldownKey() { return "cd29_" + slot; }
    private void prepareFixture(Class<?> nativeData) throws Exception {
        // New isolated actors only: seed unlock/resource inputs; never fabricate Casts, ages, damage or cooldowns.
        fixtureData = nativeData(); fixtureBefore = fixtureData.copy();
        var tuning = Class.forName("local.sao.gameplay.CombatTuning");
        int requiredLevel = (int) tuning.getMethod("requirement", boolean.class, int.class).invoke(null, false, slot);
        int experience = (int) Class.forName("local.sao.gameplay.GrowthPolicy").getMethod("floor", int.class).invoke(null, requiredLevel);
        fixtureData.putInt("xp", experience);
        require((int) nativeData.getMethod("level", Player.class).invoke(null, player) == requiredLevel, "Native fixture level did not match the pack's skill requirement");
        int maximum = (int) nativeData.getMethod("maxResource", Player.class).invoke(null, player);
        String resourceKey = (String) nativeData.getMethod("activeResource", Player.class).invoke(null, player);
        require(resourceKey.equals("stamina") && maximum > 41, "Unexpected native resource contract");
        fixtureData.putInt("mastery29", 36); fixtureData.putInt("combo", 3); fixtureData.putInt(resourceKey, charged ? maximum : maximum - 1);
        deathsBefore = run.record.confirmedEnemyDeaths.size();
        for (var managed : run.record.managed.values()) {
            var entity = player.serverLevel().getEntity(managed.id());
            if (managed.required() && entity instanceof LivingEntity living && living.isAlive()) {
                targets.add(new TargetFixture(living, living.getAttribute(Attributes.MAX_HEALTH).getBaseValue(), living.getHealth()));
                living.getAttribute(Attributes.MAX_HEALTH).setBaseValue(512); living.setHealth(512);
            }
        }
        health = target.getHealth();
        report.put("fixture_inputs", Map.of("mastery29", 36, "combo", 3, "stamina", charged ? maximum : maximum - 1, "target_health", 512,
                "native_level", requiredLevel, "temporary_xp", experience, "protected_targets", targets.size()));
    }

    private int distantRoom(InstanceService runtime, NativeTrialProbe team) {
        var targetRoom = runtime.encounters().roomAt(team.run, target.blockPosition());
        for (var room : team.run.layout.rooms().stream().sorted(java.util.Comparator.comparingInt(room -> room.kind() == Layout.Kind.SAFE || room.kind() == Layout.Kind.ENTRANCE ? 0 : 1)).toList()) {
            if (room.kind() == Layout.Kind.BOSS || runtime.encounters().canMoveBetween(team.run, room.index(), targetRoom.index())) { continue; }
            var definition = team.run.snapshot.rooms().get(room.definitionId()); var block = StructurePlacer.world(team.run.record.slot, room, definition, definition.arrival());
            var point = new Vec3(block.getX() + .5, block.getY(), block.getZ() + .5);
            if (point.distanceToSqr(target.position()) > 32 * 32 && ReturnLocation.safe(player.serverLevel(), point.x, point.y, point.z)) { return room.index(); }
        }
        throw new IllegalStateException("No legal distant room for the native fixed-field control");
    }
    private void aim() {
        var point = target.position().add(0, -.2, 0);
        for (var offset : new Vec3[] {new Vec3(0, 0, -5), new Vec3(0, 0, 5), new Vec3(-5, 0, 0), new Vec3(5, 0, 0)}) {
            var approach = target.position().add(offset); var eye = approach.add(0, player.getEyeHeight(), 0);
            var hit = player.serverLevel().clip(new ClipContext(eye, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            if (!ReturnLocation.safe(player.serverLevel(), approach.x, approach.y, approach.z) || hit.getType() != HitResult.Type.BLOCK || hit.getLocation().distanceToSqr(target.position()) >= 9) { continue; }
            player.setPos(approach); var direction = point.subtract(eye);
            player.setYRot((float) Math.toDegrees(Math.atan2(-direction.x, direction.z)));
            player.setXRot((float) -Math.toDegrees(Math.atan2(direction.y, Math.sqrt(direction.x * direction.x + direction.z * direction.z)))); return;
        }
        throw new IllegalStateException("No safe native field aiming point near target");
    }
    private void equip() {
        var bow = ForgeRegistries.ITEMS.getValues().stream().filter(item -> item.getClass().getName().equals("cn.blockforge.generated.mod1cab0b39.ElementalBow")).findFirst().orElseThrow();
        if (!player.getMainHandItem().isEmpty()) {
            for (int index = 9; index < 36; index++) { if (player.getInventory().getItem(index).isEmpty()) { displaced = index; break; } }
            require(displaced >= 0, "No free inventory slot; do not overwrite starter items");
            player.getInventory().setItem(displaced, player.getMainHandItem()); player.getInventory().setItem(selected, ItemStack.EMPTY);
        }
        player.getInventory().setItem(selected, new ItemStack(bow));
    }
    @SuppressWarnings("unchecked")
    private List<Object> records() throws IllegalAccessException {
        return ((List<Object>) casts.get(null)).stream().filter(value -> value instanceof SaoIceCastAccess record && record.saodg$player().equals(player.getUUID())).toList();
    }
    private CompoundTag nativeData() throws Exception { return (CompoundTag) data.invoke(null, player); }
    private int resource() throws Exception { return (int) resource.invoke(null, player); }
    void close() {
        if (closed) { return; } closed = true;
        if (player == null) { return; }
        if (fixtureBefore != null) {
            for (String key : List.of("mastery29", "combo", "stamina", "xp")) {
                if (fixtureBefore.contains(key)) { fixtureData.put(key, fixtureBefore.get(key).copy()); } else { fixtureData.remove(key); }
            }
            for (var value : targets) {
                if (value.entity().isAlive()) { value.entity().getAttribute(Attributes.MAX_HEALTH).setBaseValue(value.maximum()); value.entity().setHealth(value.health()); }
            }
            report.put("fixture_inputs_and_target_health_restored", true);
        }
        if (displaced >= 0) {
            var bow = player.getInventory().getItem(selected); var original = player.getInventory().getItem(displaced);
            player.getInventory().setItem(selected, original); player.getInventory().setItem(displaced, bow);
        }
        player.setPos(home); player.setYRot(yaw); player.setXRot(pitch);
        runtime.encounters().authorizedSkillLocation(run, player);
    }
    private static LivingEntity target(NativeTrialProbe team) {
        var level = team.actors.get(0).player().serverLevel();
        return team.run.record.managed.values().stream().filter(value -> value.required()).map(value -> level.getEntity(value.id()))
                .filter(value -> value instanceof LivingEntity living && living.isAlive()).map(value -> (LivingEntity) value).findFirst().orElseThrow();
    }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
