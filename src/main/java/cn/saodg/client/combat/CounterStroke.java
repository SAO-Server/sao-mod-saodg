package cn.saodg.client.combat;

import cn.saodg.platform.forge.network.CombatEffect;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.SwordItem;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

import java.lang.ref.WeakReference;

/** Local vanilla sword response to confirmed hits exchanged with dungeon enemies. */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
public final class CounterStroke {
    public static final float CONTACT = 1.75F;
    static final float END = 13;
    private static Stroke stroke;

    private CounterStroke() {}

    enum Motion {
        CUT, DRIVE, SWEEP_RECOIL, CLEAVE_RECOIL;

        boolean incoming() { return this == SWEEP_RECOIL || this == CLEAVE_RECOIL; }
    }

    private record Stroke(WeakReference<LocalPlayer> owner, Item sword, int slot, int start, int lead, Motion motion) {}

    // Only a real hit on an idle sword can throw the wrist. A windup, a
    // missed cleave or an active guard must never look like a parry.
    static void struck(LocalPlayer player, CombatEffect effect) {
        var mc = Minecraft.getInstance();
        if (!mc.options.getCameraType().isFirstPerson() || mc.getCameraEntity() != player
                || !player.isAlive() || player.isSpectator() || player.isUsingItem() || player.swinging
                || player.getMainHandItem().getItem().getClass() != SwordItem.class
                || player.getAttackStrengthScale(0) < .98F || ModList.get().isLoaded("bettercombat")) { return; }
        var source = player.getLastDamageSource();
        var enemy = player.level().getEntity(effect.entity());
        if (source == null || enemy == null || source.getDirectEntity() != enemy || source.getEntity() != enemy) { return; }
        Motion motion = switch (effect.style()) {
            case BOSS -> Motion.CLEAVE_RECOIL;
            case HEAVY -> Motion.SWEEP_RECOIL;
            default -> null;
        };
        if (motion != null) {
            stroke = new Stroke(new WeakReference<>(player), player.getMainHandItem().getItem(),
                    player.getInventory().selected, player.tickCount, 0, motion);
        }
    }

    /** Called only by the contact filter. After the first lowered tick, leave the swing alone. */
    public static float confirm(LocalPlayer player, boolean sentinel) {
        var mc = Minecraft.getInstance();
        if (!mc.options.getCameraType().isFirstPerson()) { return 2; }
        int lead = player.swingTime;
        if (mc.getCameraEntity() != player || lead < 0 || lead > 1 || !player.isAlive() || player.isSpectator()) { return 1.25F; }
        // Different enemies can acknowledge the same sweep on successive ticks.
        // Keep the first wrist clock so the second packet cannot replay the cut.
        if (stroke == null || stroke.motion.incoming() || stroke.owner.get() != player
                || stroke.start - stroke.lead != player.tickCount - lead) {
            stroke = new Stroke(new WeakReference<>(player), player.getMainHandItem().getItem(),
                    player.getInventory().selected, player.tickCount, lead, sentinel ? Motion.DRIVE : Motion.CUT);
        }
        return CONTACT + stroke.lead;
    }

    record Pose(float x, float y, float z, float yaw, float roll, float pitch) {
        void apply(PoseStack stack, int side) {
            stack.translate(side * x, y, z);
            stack.mulPose(Axis.YP.rotationDegrees(side * yaw));
            stack.mulPose(Axis.ZP.rotationDegrees(side * roll));
            stack.mulPose(Axis.XP.rotationDegrees(pitch));
        }

        Pose to(Pose next, float u) {
            return new Pose(x + (next.x - x) * u, y + (next.y - y) * u, z + (next.z - z) * u,
                    yaw + (next.yaw - yaw) * u, roll + (next.roll - roll) * u, pitch + (next.pitch - pitch) * u);
        }
    }

    // The real handheld model pivots just above the guard. Keep a low line on the
    // way back so the blade doesn't appear to land a second blow on the reticle.
    private static final Pose READY = new Pose(.56F, -.52F, -.72F, 0, 0, 0);
    private static final Pose HIT = new Pose(.39F, -.38F, -.756F, 52, 7, -78);
    private static final Pose STOP = new Pose(-.006F, -.331F, -.781F, 78, 13, -107);
    private static final Pose DRAW = new Pose(.516F, -.364F, -.809F, 26, -8, -66);

    private static float ease(float u) { return u * u * (3 - 2 * u); }

    static Pose sample(float t) {
        if (t <= 0 || t >= END) { return READY; }
        if (t < CONTACT) {
            float u = t / CONTACT;
            float arc = 4 * u * (1 - u);
            Pose p = READY.to(HIT, u * u * (1.85F - .85F * u));
            return new Pose(p.x, p.y + .084F * arc, p.z - .062F * arc, p.yaw, p.roll + 6 * arc, p.pitch);
        }
        if (t < 3.9F) {
            float u = (t - CONTACT) / (3.9F - CONTACT);
            return HIT.to(STOP, u * (1.54F - .08F * u - .46F * u * u));
        }
        if (t < 8) {
            float u = (t - 3.9F) / 4.1F;
            float arc = 4 * u * (1 - u);
            Pose p = STOP.to(DRAW, ease(u));
            return new Pose(p.x + .048F * arc, p.y - .072F * arc, p.z - .074F * arc,
                    p.yaw - 8 * arc, p.roll + 8 * arc, p.pitch - 8 * arc);
        }
        return DRAW.to(READY, ease((t - 8) / (END - 8)));
    }

    private static final Pose SINK = new Pose(.414F, -.482F, -.655F, 23, 31, -112);
    private static final Pose LOOSE = new Pose(.524F, -.387F, -.749F, 16, -12, -42);
    private static final Pose RECOIL = new Pose(.463F, -.421F, -.76F, 27, 17, -61);

    // Move the point down with the blow, overshoot on the rebound and
    // settle. Camera accessibility settings also tame the wrist travel.
    static Pose received(float t, boolean cleave, float amount) {
        if (t <= 0 || t >= END) { return READY; }
        float fall = cleave ? 2.85F : 1.83F;
        float rise = cleave ? 7.25F : 5.12F;
        Pose low = cleave ? SINK : RECOIL;
        Pose recovery = cleave ? LOOSE : READY.to(LOOSE, .51F);
        Pose p;
        if (t < fall) {
            float u = t / fall;
            float arc = 4 * u * (1 - u);
            Pose hit = READY.to(low, u * (1.54F - .08F * u - .46F * u * u));
            // The overhead hit folds the elbow. Let the grip come closer
            // as the point drops below the enemy, away from the thrust line.
            p = cleave
                    ? new Pose(hit.x + .048F * arc, hit.y + .095F * arc, hit.z + .013F * arc,
                            hit.yaw + 7 * arc, hit.roll, hit.pitch)
                    : new Pose(hit.x + .044F * arc, hit.y + .043F * arc, hit.z + .095F * arc,
                            hit.yaw + 4 * arc, hit.roll, hit.pitch);
        } else if (t < rise) {
            float u = (t - fall) / (rise - fall);
            float arc = 4 * u * (1 - u);
            Pose lift = low.to(recovery, ease(u));
            p = cleave
                    ? new Pose(lift.x - .028F * arc, lift.y - .032F * arc, lift.z + .013F * arc,
                            lift.yaw - 5 * arc, lift.roll - 9 * arc, lift.pitch - 6 * arc)
                    : new Pose(lift.x - .021F * arc, lift.y - .038F * arc, lift.z - .042F * arc,
                            lift.yaw, lift.roll - 7 * arc, lift.pitch - 6 * arc);
        } else {
            p = recovery.to(READY, ease((t - rise) / (END - rise)));
        }
        return READY.to(p, .52F + .48F * amount);
    }

    private static final Pose POINT = new Pose(.33F, -.319F, -.99F, 40, 6, -85);
    private static final Pose REACH = new Pose(.217F, -.304F, -1.15F, 49, 12, -98);
    private static final Pose PULL = new Pose(.483F, -.383F, -.782F, 34, -18, -86);

    // Drive point first into the Sentinel, then extract on the sword side
    // instead of sweeping all the way across the body.
    static Pose drive(float t) {
        if (t <= 0 || t >= END) { return READY; }
        if (t < CONTACT) {
            float u = t / CONTACT;
            float arc = 4 * u * (1 - u);
            Pose p = READY.to(POINT, u * u * (1.85F - .85F * u));
            return new Pose(p.x - .04F * arc, p.y - .018F * arc, p.z + .053F * arc,
                    p.yaw + 6 * arc, p.roll + 13 * arc, p.pitch - 11 * arc);
        }
        if (t < 3.45F) {
            float u = (t - CONTACT) / (3.45F - CONTACT);
            return POINT.to(REACH, u * (2 - u));
        }
        if (t < 7) {
            float u = (t - 3.45F) / 3.55F;
            float arc = 4 * u * (1 - u);
            Pose p = REACH.to(PULL, ease(u));
            return new Pose(p.x, p.y - .05F * arc, p.z + .036F * arc, p.yaw, p.roll, p.pitch - 8 * arc);
        }
        return PULL.to(READY, ease((t - 7) / (END - 7)));
    }

    // At swing tick one the vanilla sword has started to lower but has not
    // crossed yet. Carry that small dip into the lift, clear it before contact
    // and play the same follow-through. Never intercept an older downswing.
    static Pose pickup(float age, int lead, float equip, boolean sentinel) {
        Pose p = sentinel ? drive(age) : sample(age);
        if (lead == 0 || age >= 1.45F) { return p; }
        float dip = .6F * Math.min(.4F, equip) * (1 - ease(age / 1.45F));
        return new Pose(p.x, p.y - dip, p.z, p.yaw, p.roll, p.pitch);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void render(RenderHandEvent event) {
        if (stroke == null || event.getHand() != InteractionHand.MAIN_HAND) { return; }
        var mc = Minecraft.getInstance();
        var me = mc.player;
        if (me == null || stroke.owner.get() != me || mc.getCameraEntity() != me || !me.isAlive() || me.isSpectator()
                || me.isUsingItem() || me.getInventory().selected != stroke.slot || !event.getItemStack().is(stroke.sword)
                || !me.getMainHandItem().is(stroke.sword) || (me.swinging && (stroke.motion.incoming() || me.swingingArm != InteractionHand.MAIN_HAND
                || me.tickCount - me.swingTime != stroke.start - stroke.lead))) {
            stroke = null;
            return;
        }
        float t = me.tickCount - stroke.start + event.getPartialTick();
        if (t < 0 || t >= END) { stroke = null; return; }
        boolean left = me.getMainArm() == HumanoidArm.LEFT;
        int side = left ? -1 : 1;
        var context = left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        boolean incoming = stroke.motion.incoming();
        var p = incoming ? received(t, stroke.motion == Motion.CLEAVE_RECOIL, FxSettings.shake())
                : pickup(t, stroke.lead, event.getEquipProgress(), stroke.motion == Motion.DRIVE);
        var stack = event.getPoseStack();
        int light = event.getPackedLight();
        float rim = incoming ? 0 : ease(Math.min(1, t / CONTACT)) * ease(Math.min(1, (END - t) / 7));
        int block = Math.max(LightTexture.block(light), Math.round(12 * rim * FxSettings.flash()));
        stack.pushPose();
        try {
            p.apply(stack, side);
            mc.getEntityRenderDispatcher().getItemInHandRenderer().renderItem(me, event.getItemStack(), context, left,
                    stack, event.getMultiBufferSource(), LightTexture.pack(block, LightTexture.sky(light)));
            event.setCanceled(true);
        } finally { stack.popPose(); }
        var model = mc.getItemRenderer().getModel(event.getItemStack(), me.level(), me, me.getId() + context.ordinal());
        if (!model.isCustomRenderer()) {
            SwordArm.draw(me, left, stack, p, model, context, event.getMultiBufferSource(), light);
        }
    }
}
