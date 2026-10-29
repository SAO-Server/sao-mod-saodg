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
    private ServerPlayer player;
    private InstanceService runtime;
    private InstanceService.RuntimeRun run;
    private LivingEntity target;
    private Method cast, resource, data, age;
    private Field casts;
    private Object previous;
    private Vec3 home, center;
    private float yaw, pitch, health;
    private int selected, displaced = -1, since, stage, lastAge, replacements;
    private boolean hit, closed;

    boolean tick(InstanceService runtime, NativeTrialProbe own, NativeTrialProbe other) throws Exception {
        if (stage == 0) {
            this.runtime = runtime; run = own.run;
            player = own.actors.get(0).player(); target = target(own); home = player.position();
            yaw = player.getYRot(); pitch = player.getXRot(); selected = player.getInventory().selected; health = target.getHealth();
            var combat = Class.forName("cn.blockforge.generated.mod1cab0b39.Combat");
            var nativeData = Class.forName("cn.blockforge.generated.mod1cab0b39.PlayerData");
            cast = combat.getMethod("cast", ServerPlayer.class, int.class); resource = nativeData.getMethod("resource", Player.class); data = nativeData.getMethod("get", Player.class);
            casts = Class.forName("cn.blockforge.generated.mod1cab0b39.IceBowArts").getDeclaredField("CASTS"); casts.setAccessible(true);
            require(records().isEmpty(), "New actor already has a native ice cast");
            equip(); aim();
            int before = resource(), cost = ((int[]) combat.getField("COST").get(null))[0];
            int cooldown = ((int[]) combat.getField("COOLDOWN").get(null))[0];
            require(before >= cost && nativeData().getInt("cd29_0") == 0, "New native actor is not ready for an ordinary skill");
            cast.invoke(null, player, 0);
            require(records().size() == 1 && resource() == before - cost && nativeData().getInt("cd29_0") == cooldown, "Native skill entry, cost or cooldown failed");
            previous = records().get(0); center = ((SaoIceCastAccess) previous).saodg$origin();
            age = previous.getClass().getMethod("age"); age.setAccessible(true);
            require(SaoIceBowHooks.castAllowed(player, previous) && center.distanceToSqr(target.position()) < 9, "Native aim has no valid original field near the target");
            report.put("native_combat_entry_cost_and_cooldown", true); report.put("resource_cost", cost); report.put("cooldown", cooldown);
            cast.invoke(null, player, 0);
            require(records().size() == 1 && records().get(0) == previous && resource() == before - cost, "Cooldown retry consumed resources or created a second cast");
            report.put("cooldown_rejects_duplicate_cast_without_spending", true);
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
        require(player.server.getTickCount() - since < 160, "Native ice skill timeline failed to finish");
        var current = records();
        if (!current.isEmpty()) {
            require(current.size() == 1, "Unexpected concurrent native ice casts"); var next = current.get(0);
            int currentAge = (int) age.invoke(next);
            require(currentAge > lastAge && next != previous && !SaoIceBowHooks.castAllowed(player, previous)
                    && SaoIceBowHooks.castAllowed(player, next) && ((SaoIceCastAccess) next).saodg$origin().equals(center), "Native replacement lost its birth provenance or retained the previous record");
            previous = next; lastAge = currentAge; replacements++;
            if (!hit && target.getHealth() < health) {
                require(currentAge == 22 && target.isAlive() && !SaodgApi.canHarm(player, target)
                        && target.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) && target.getEffect(MobEffects.MOVEMENT_SLOWDOWN).getAmplifier() == 2
                        && SkillAreaPolicy.permission(player, target) == null, "Native end-of-attack burst did not use its original field or leaked its scope");
                hit = true; report.put("native_final_burst_age", currentAge); report.put("actual_health_loss", health - target.getHealth());
                report.put("original_field_hits_after_caster_moves", true);
            }
            return false;
        }
        require(hit && replacements >= 30 && nativeData().getInt("cd29_0") == 0 && !SaoIceBowHooks.castAllowed(player, previous), "Timeline, cooldown decrement or retired record cleanup failed");
        var before = target.saveWithoutId(new CompoundTag());
        SaoIceBowHooks.area(player, previous, center, 3.5, 14F, 60);
        require(target.saveWithoutId(new CompoundTag()).equals(before) && SkillAreaPolicy.permission(player, target) == null, "Retired cast regained damage permission or left an area scope");
        report.put("record_replacements", replacements); report.put("timeline_and_cooldown_finish", true); report.put("retired_cast_rejected_and_scope_unwound", true);
        report.put("scope", "native_combat_cast_entry_and_real_player_ticks_with_controlled_room_teleport_not_remote_input_or_all_four_skills");
        close(); return true;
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
