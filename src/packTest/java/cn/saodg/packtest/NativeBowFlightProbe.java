package cn.saodg.packtest;

import cn.saodg.application.InstanceService;
import cn.saodg.integration.sao.SaoIceBowHooks;
import cn.saodg.integration.sao.SaoSkillHooks;
import cn.saodg.platform.forge.ProjectileDebits;
import cn.saodg.platform.forge.RangedUsePolicy;
import cn.saodg.platform.forge.ReturnLocation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Real item use, charge ticks, release, registered projectile flight and physical impact. */
final class NativeBowFlightProbe {
    final Map<String, Object> report = new LinkedHashMap<>();
    private ServerPlayer player;
    private LivingEntity target;
    private AbstractArrow arrow;
    private Vec3 home, origin;
    private int selected, since, stage, ammunition;
    private int displacedSlot = -1, bowSlot = -1;
    private float yaw, pitch, health;
    private Set<UUID> previousArrows;
    private boolean impact, closed;

    NativeBowFlightProbe() { MinecraftForge.EVENT_BUS.register(this); }

    boolean tick(InstanceService runtime, NativeTrialProbe own, NativeTrialProbe other) throws Exception {
        if (stage == 0) {
            player = own.actors.get(0).player(); home = player.position(); selected = player.getInventory().selected;
            yaw = player.getYRot(); pitch = player.getXRot();
            target = target(own); health = target.getHealth();
            require(!player.isCreative(), "Native bow test requires real ammunition consumption");
            var bow = nativeItem("ElementalBow");
            require(RangedUsePolicy.ranged(new ItemStack(bow))
                    && RangedUsePolicy.ranged(new ItemStack(Items.BOW))
                    && !RangedUsePolicy.ranged(new ItemStack(Items.STICK)), "Pinned native bow or ordinary item policy incorrect");
            report.put("native_registered_bow", ForgeRegistries.ITEMS.getKey(bow).toString());
            int slot = -1; for (int index = 0; index < 9; index++) { if (player.getInventory().getItem(index).isEmpty()) { slot = index; break; } }
            if (slot < 0) {
                for (int index = 9; index < 36; index++) { if (player.getInventory().getItem(index).isEmpty()) { displacedSlot = index; break; } }
                require(displacedSlot >= 0, "New test actor needs inventory space; do not overwrite assets");
                slot = selected; player.getInventory().setItem(displacedSlot, player.getInventory().getItem(slot));
                player.getInventory().setItem(slot, ItemStack.EMPTY);
            }
            bowSlot = slot;
            player.getInventory().setItem(slot, new ItemStack(bow)); player.getInventory().selected = slot;
            var arrows = new ItemStack(Items.ARROW, 4); require(player.getInventory().add(arrows) && arrows.isEmpty(), "New ammunition did not fit without asset loss");
            ammunition = countArrows(player);
            aim();
            previousArrows = player.serverLevel().getEntitiesOfClass(AbstractArrow.class, player.getBoundingBox().inflate(16)).stream().map(AbstractArrow::getUUID).collect(Collectors.toSet());
            player.connection.handleUseItem(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, player.server.getTickCount()));
            require(player.isUsingItem() && player.getUseItem() == player.getMainHandItem(), "Native bow right-click failed to start item use");
            report.put("native_right_click_started", true); since = player.server.getTickCount(); stage = 1; return false;
        }
        require(player.server.getTickCount() - since < 160, "Native bow draw/flight timed out");
        if (stage == 1) {
            if (player.server.getTickCount() - since < 25) { return false; }
            require(player.isUsingItem() && player.getTicksUsingItem() >= 20, "Actual native player ticks did not charge the bow");
            player.releaseUsingItem();
            var created = player.serverLevel().getEntitiesOfClass(AbstractArrow.class, player.getBoundingBox().inflate(16)).stream()
                    .filter(value -> value.getOwner() == player && !previousArrows.contains(value.getUUID())).toList();
            require(created.size() == 1, "Actual native bow release must produce exactly one arrow"); arrow = created.get(0); origin = arrow.position();
            var lease = own.run.record.projectiles.get(arrow.getUUID());
            require(lease != null && runtime.projectiles().tracked(arrow) && lease.player.equals(player.getUUID())
                    && arrow.getPersistentData().getBoolean("NorthernIceArrow") && arrow.getPersistentData().getBoolean("NorthernIceCharged")
                    && !player.getPersistentData().getBoolean("NorthernIceCharged") && arrow.getDeltaMovement().lengthSqr() > 0
                    && countArrows(player) == ammunition - 1 && player.getMainHandItem().getDamageValue() == 1
                    && ProjectileDebits.proves(runtime, player.server, own.run.record.id, lease), "Native arrow, weapon/ammunition debit or persisted provenance mismatch");
            report.put("charged_release_registration_and_saved_debit", true); report.put("arrow", arrow.getUUID().toString());
            var foreign = target(other); var before = foreign.saveWithoutId(new CompoundTag());
            foreign.hurt(foreign.damageSources().arrow(arrow, player), 1F);
            SaoIceBowHooks.arrowHit(player, foreign, arrow);
            require(foreign.saveWithoutId(new CompoundTag()).equals(before), "Foreign projectile damage or native hit bridge changed another instance");
            report.put("foreign_damage_call_and_hit_bridge_rejected", true); stage = 2; return false;
        }
        if (!impact || target.getHealth() >= health || target.getPersistentData().getInt("IceFrostStacks") < 1) { return false; }
        require(target.isAlive() && arrow.position().distanceToSqr(origin) > 1
                && target.getPersistentData().getUUID("IceFrostOwner").equals(player.getUUID())
                && SaoSkillHooks.boundEffect(target, "ice_frost") && SaoSkillHooks.boundEffect(target, "ice_freeze")
                && target.getPersistentData().getLong("IceFrozenUntil") > player.serverLevel().getGameTime(), "Physical native arrow hit did not retain ice effects and provenance");
        report.put("physical_flight_impact_and_native_ice_effects", true); report.put("actual_health_loss", health - target.getHealth());
        report.put("scope", "server_use_packet_real_charge_release_flight_impact_with_explicit_foreign_negative_calls_not_remote_input");
        close(); return true;
    }

    private void aim() {
        for (Vec3 offset : new Vec3[] {new Vec3(0, 0, -5), new Vec3(0, 0, 5), new Vec3(-5, 0, 0), new Vec3(5, 0, 0)}) {
            var point = target.position().add(offset); var eye = point.add(0, player.getEyeHeight(), 0); var center = target.position().add(0, target.getBbHeight() * .6, 0);
            if (!ReturnLocation.safe(player.serverLevel(), point.x, point.y, point.z)
                    || player.serverLevel().clip(new ClipContext(eye, center, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) { continue; }
            player.setPos(point); var direction = center.subtract(eye);
            player.setYRot((float) Math.toDegrees(Math.atan2(-direction.x, direction.z)));
            player.setXRot((float) -Math.toDegrees(Math.atan2(direction.y, Math.sqrt(direction.x * direction.x + direction.z * direction.z))));
            return;
        }
        throw new IllegalStateException("No safe visible native bow approach");
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void impact(ProjectileImpactEvent event) {
        if (event.getProjectile() == arrow && event.getRayTraceResult() instanceof EntityHitResult hit && hit.getEntity() == target) { impact = true; }
    }

    void close() {
        if (closed) { return; } closed = true; MinecraftForge.EVENT_BUS.unregister(this);
        if (player != null) {
            player.stopUsingItem();
            if (displacedSlot >= 0 && bowSlot >= 0) {
                var bow = player.getInventory().getItem(bowSlot); var original = player.getInventory().getItem(displacedSlot);
                player.getInventory().setItem(bowSlot, original); player.getInventory().setItem(displacedSlot, bow);
            }
            player.getInventory().selected = selected; player.setPos(home); player.setYRot(yaw); player.setXRot(pitch);
        }
    }
    private static Item nativeItem(String name) {
        return ForgeRegistries.ITEMS.getValues().stream().filter(item -> item.getClass().getName().equals("cn.blockforge.generated.mod1cab0b39." + name))
                .findFirst().orElseThrow(() -> new IllegalStateException("Native item unavailable: " + name));
    }
    private static LivingEntity target(NativeTrialProbe team) {
        var level = team.actors.get(0).player().serverLevel();
        return team.run.record.managed.values().stream().filter(value -> value.required()).map(value -> level.getEntity(value.id()))
                .filter(value -> value instanceof LivingEntity living && living.isAlive()).map(value -> (LivingEntity) value).findFirst().orElseThrow();
    }
    private static int countArrows(ServerPlayer player) { return player.getInventory().items.stream().filter(stack -> stack.is(Items.ARROW)).mapToInt(ItemStack::getCount).sum(); }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
