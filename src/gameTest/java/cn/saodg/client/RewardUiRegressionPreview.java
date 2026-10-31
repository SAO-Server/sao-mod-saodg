package cn.saodg.client;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.client.ui.*;
import cn.saodg.platform.forge.network.StateUpdate;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** Isolated client presentation checks. Grants are injected projections; server transactions have a separate GameTest. */
@Mod.EventBusSubscriber(modid = Saodg.MOD_ID, value = Dist.CLIENT)
public final class RewardUiRegressionPreview {
    private static int ticks;
    private static boolean originalSkip;
    private static final UUID STREAM = UUID.randomUUID();
    private static RewardChestScreen screen;

    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        String destination = System.getProperty("saodg.rewardUiRegressionPreview");
        if (destination == null || event.phase != TickEvent.Phase.END) { return; }
        var client = Minecraft.getInstance();
        try {
            if (ticks == 0) {
                if (!(client.screen instanceof TitleScreen) || client.getOverlay() != null) { return; }
                Files.createDirectories(Path.of(destination));
                Files.deleteIfExists(Path.of(destination).resolve("failure.txt"));
                Files.deleteIfExists(Path.of(destination).resolve("result.json"));
                originalSkip = ClientOptions.QUICK_OPENING.get();
                resize(client, 1280, 720, 2); open(client, false); ticks = 1; return;
            }
            ticks++;
            if (ticks == 20 || ticks == 190) {
                press("saodg.reward.chest_select");
                var stage = (ChestStage) field(screen, "stage");
                check(stage.staged() && !stage.sent() && field(screen, "armed") == null, "Selection must be local in either mode");
                long now = Util.getMillis(); stage.press(now);
                check(!stage.fire(now + 999), "No claim before a full hold"); stage.release(now + 999);
                check(!stage.fire(now + 2000), "An early release cannot consume the chest");
            }
            if (ticks == 40) { shot(client, destination, "staged-confirmation"); }
            if (ticks == 50 || ticks == 210) { grant(); }
            if (ticks == 70) { shot(client, destination, "opening-animation"); }
            if (ticks == 130) { shot(client, destination, "result"); }
            if (ticks == 131) { resize(client, 854, 480, 3); }
            if (ticks == 150) {
                checkOpening(client, false); shot(client, destination, "result-resized");
                var opening = field(screen, "opening"); var armed = field(opening, "armed");
                var view = (RewardViewport) invoke(screen, "viewport", armed);
                int left = (int) field(armed, "left"), top = (int) field(armed, "top");
                screen.mouseClicked(view.screenX(left + 15), view.screenY(top + 15), 0);
                check(ClientOptions.QUICK_OPENING.get(), "The resized skip tick must keep its painted hit target");
                check(field(screen, "opening") == opening, "Changing the preference must not reset the active result");
            }
            if (ticks == 170) { resize(client, 1280, 720, 2); open(client, true); }
            if (ticks == 215) { checkOpening(client, true); shot(client, destination, "skip-result"); }
            if (ticks == 230) { client.setScreen(new HudPreview()); }
            if (ticks == 250) { shot(client, destination, "hud-notice"); }
            if (ticks == 251) { resize(client, 854, 480, 3); }
            if (ticks == 270) { shot(client, destination, "hud-notice-small"); }
            if (ticks == 280) {
                Files.writeString(Path.of(destination).resolve("result.json"), "{\"passed\":true,\"checks\":[\"selection-and-cancel-in-both-modes\",\"grant-only-opening\",\"resized-result-and-hit-target\",\"skip-only-after-confirmation\",\"hud-notice-separation\"],\"grant_source\":\"injected_projection\"}");
                ClientOptions.QUICK_OPENING.set(originalSkip); ClientOptions.SPEC.save(); client.stop();
            }
        } catch (Throwable error) {
            Saodg.LOGGER.error("Reward UI regression preview failed at tick {}", ticks, error);
            try { Files.createDirectories(Path.of(destination)); Files.writeString(Path.of(destination).resolve("failure.txt"), error.toString()); }
            catch (Exception ignored) { }
            ClientOptions.QUICK_OPENING.set(originalSkip); client.stop();
        }
    }

    private static void open(Minecraft client, boolean skip) {
        ClientState.clear(); ClientOptions.QUICK_OPENING.set(skip);
        var root = new CompoundTag(); var run = new CompoundTag(); UUID runId = UUID.randomUUID(); run.putUUID("id", runId); root.put("run", run);
        var offer = new CompoundTag(); offer.putUUID("id", UUID.randomUUID()); offer.putUUID("run", runId);
        offer.putString("kind", "CHEST"); offer.putString("state", "OFFERED"); offer.putLong("revision", 1);
        var choices = new ListTag();
        for (String tier : new String[] {"common", "fine", "treasured"}) {
            var choice = new CompoundTag(); choice.putString("id", tier); choice.putLong("xp", 120);
            var items = new ListTag(); var item = new CompoundTag(); item.putString("item", "saodg:ruins_fragment"); item.putInt("count", 3); items.add(item);
            choice.put("items", items); choices.add(choice);
        }
        offer.put("choices", choices); var rewards = new ListTag(); rewards.add(offer); root.put("rewards", rewards);
        ClientState.accept(StateUpdate.diff(STREAM, 0, true, false, new CompoundTag(), root));
        screen = new RewardChestScreen(); client.setScreen(screen);
    }

    private static void grant() throws Exception {
        // Complete the same hold gate the screen uses, then inject a server acknowledgement for rendering only.
        var stage = (ChestStage) field(screen, "stage"); long now = Util.getMillis();
        stage.cancelHold(); stage.press(now); check(stage.fire(now + HoldToOpen.HOLD), "Full confirmation must fire exactly once");
        var armed = field(screen, "staging"); ((boolean[]) field(armed, "sawWaiting"))[0] = true;
        var member = screen.getClass().getDeclaredField("armed"); member.setAccessible(true); member.set(screen, armed);
        var root = ClientState.data().copy(); root.putString("notice", "saodg.reward.applied"); root.put("rewards", new ListTag());
        ClientState.accept(StateUpdate.diff(STREAM, ClientState.revision(), true, false, ClientState.data(), root));
    }

    private static void checkOpening(Minecraft client, boolean skipped) throws Exception {
        var opening = field(screen, "opening"); check(opening != null, "The acknowledged chest must retain its result");
        var armed = field(opening, "armed"); var view = (RewardViewport) invoke(screen, "viewport", armed);
        int left = (int) field(armed, "left"), top = (int) field(armed, "top");
        check(view.screenX(left) >= 5.9 && view.screenX(left + 320) <= screen.width - 5.9, "Result must fit the new viewport horizontally");
        check(view.screenY(top) >= 5.9, "Result must fit vertically");
        var clock = (OpeningClock) field(opening, "clock");
        check(((long[]) field(opening, "skipTo"))[0] == (skipped ? clock.end() : -1), "Skip changes the post-grant presentation only");
    }

    private static void press(String key) {
        var label = Component.translatable(key).getString();
        screen.children().stream().filter(c -> c instanceof AbstractButton b && b.active && b.getMessage().getString().equals(label))
                .map(c -> (AbstractButton) c).findFirst().orElseThrow().onPress();
    }
    private static Object field(Object target, String name) throws Exception {
        var field = target.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(target);
    }
    private static Object invoke(Object target, String name, Object argument) throws Exception {
        var method = java.util.Arrays.stream(target.getClass().getDeclaredMethods()).filter(m -> m.getName().equals(name)).findFirst().orElseThrow();
        method.setAccessible(true); return method.invoke(target, argument);
    }
    private static void check(boolean condition, String message) { if (!condition) { throw new IllegalStateException(message); } }
    private static void resize(Minecraft client, int width, int height, int scale) {
        client.options.fullscreen().set(false); if (client.getWindow().isFullscreen()) { client.getWindow().toggleFullScreen(); }
        client.getWindow().setWindowed(width, height); client.options.guiScale().set(scale); client.resizeDisplay();
    }
    private static void shot(Minecraft client, String destination, String name) throws Exception {
        var directory = Path.of(destination); Files.createDirectories(directory);
        try (var image = Screenshot.takeScreenshot(client.getMainRenderTarget())) { image.writeToFile(directory.resolve(name + ".png")); }
    }

    private static final class HudPreview extends Screen {
        HudPreview() { super(Component.literal("HUD preview")); }
        @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
            renderBackground(graphics); var palette = SaoPalette.DARK; var surface = new GuiSurface(graphics);
            var data = new DungeonHudPainter.Data("探索中", false, "房间 3/12 · 01:30", .25F, 90, "枯萎 1 · 首领 0 · 秘密 2", "确认阵亡 0 次", 0, "清除房内敌人", "", false, List.of());
            var hud = HudDock.place(width, height, minecraft.getWindow().getGuiScale(), DungeonHudPainter.size(false, 0, false), DungeonHudPainter.size(false, 0, true), .85, 0, .5);
            var size = DungeonHudPainter.size(false, 0, hud.horizontal()); int[] card = {132, DungeonHudPainter.noticeHeight(2)};
            var layout = HudDock.column(width, height, minecraft.getWindow().getGuiScale(), hud, size, card[1], card[0], card[1], .85, true);
            hud = layout.hud(); var c = layout.card(); card[0] = c.width();
            var notice = new HudDock.Placement((int) c.x(), (int) c.y(), c.scale(), false);
            check(!HudDock.overlaps(notice, card, hud, size), "The notice must not cover the HUD");
            graphics.pose().pushPose(); graphics.pose().translate(hud.x(), hud.y(), 0); graphics.pose().scale((float) hud.scale(), (float) hud.scale(), 1);
            DungeonHudPainter.paint(surface, palette, data, DungeonHudPainter.Motion.still(data), hud.horizontal(), 2000); surface.flush(); graphics.pose().popPose();
            graphics.pose().pushPose(); graphics.pose().translate(notice.x(), notice.y(), 300); graphics.pose().scale((float) notice.scale(), (float) notice.scale(), 1);
            DungeonHudPainter.notice(surface, palette, c.width(), "SYSTEM", List.of("房间清理完成", "前往下一间房"), 0x8BE3AF, 1, 2000, 0, 1, 2000); surface.flush(); graphics.pose().popPose();
        }
    }
}
