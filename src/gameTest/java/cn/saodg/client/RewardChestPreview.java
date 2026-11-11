package cn.saodg.client;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.platform.forge.network.StateUpdate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.nbt.*;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Opt-in screenshot fixture, loaded only by the isolated development-client preview task. */
@Mod.EventBusSubscriber(modid = Saodg.MOD_ID, value = Dist.CLIENT)
public final class RewardChestPreview {
    private static int ticks;
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        String destination = System.getProperty("saodg.rewardChestPreview");
        if (destination == null || event.phase != TickEvent.Phase.END) { return; }
        if (System.getProperty("saodg.uiPreviewTheme") != null) { var original = Path.of(destination); destination = original.getParent().resolve("reward-chest").resolve(System.getProperty("saodg.uiPreviewTheme")).resolve(original.getFileName()).toString(); }
        var client = Minecraft.getInstance();
        if (System.getProperty("saodg.uiPreviewTheme") != null) { ClientOptions.THEME.set(System.getProperty("saodg.uiPreviewTheme")); }
        if (ticks == 0) {
            if (client.screen != null && client.screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen") && client.getOverlay() == null) { client.setScreen(new TitleScreen()); return; }
            if (!(client.screen instanceof TitleScreen) || client.getOverlay() != null) { return; }
            client.options.fullscreen().set(false);
            if (client.getWindow().isFullscreen()) { client.getWindow().toggleFullScreen(); }
            client.getWindow().setWindowed(1280, 720);
            client.options.guiScale().set(2); client.resizeDisplay();
            var root = new CompoundTag(); UUID runId = UUID.randomUUID(); var run = new CompoundTag();
            run.putUUID("id", runId); run.putString("phase", "SETTLING"); run.putLong("revision", 1); root.put("run", run);
            root.putBoolean("open_reward_chest", true); root.putBoolean("open_rewards", true);
            root.putUUID("reward_chest_run", runId); root.putString("reward_chest_tier", "azure");
            var rewards = new ListTag(); var offer = new CompoundTag(); offer.putUUID("id", UUID.randomUUID()); offer.putUUID("run", runId);
            offer.putString("kind", "CHEST"); offer.putString("state", "OFFERED"); offer.putLong("revision", 1);
            var choices = new ListTag();
            for (var tier : new String[] {"common", "fine", "treasured", "crimson", "azure"}) {
                var choice = new CompoundTag(); choice.putString("id", tier); choice.putLong("xp", 0); choice.putLong("kol", 0);
                var items = new ListTag();
                for (var id : tier.equals("common") ? new String[] {"saodg:ruins_fragment"} : new String[] {"saodg:ruins_fragment", "saodg:seal_core"}) {
                    var item = new CompoundTag(); item.putString("item", id); item.putInt("count", tier.equals("common") ? 1 : 2); item.putBoolean("bound", true); items.add(item);
                }
                choice.put("items", items); choices.add(choice);
            }
            offer.put("choices", choices); rewards.add(offer);
            var historical = offer.copy(); historical.putUUID("id", UUID.randomUUID()); historical.putUUID("run", UUID.randomUUID()); rewards.add(historical);
            var base = offer.copy(); base.putUUID("id", UUID.randomUUID()); base.putString("kind", "BASE"); rewards.add(base);
            root.put("rewards", rewards);
            ClientState.accept(StateUpdate.diff(UUID.randomUUID(), 0, true, true, new CompoundTag(), root)); ticks = 1; return;
        }
        ++ticks;
        if (ticks == 41) {
            // Periodic full syncs clear the one-shot opening fields; the screen must retain its captured scope.
            var update = ClientState.data().copy(); update.remove("reward_chest_tier"); update.remove("reward_chest_run");
            ClientState.accept(StateUpdate.diff(UUID.randomUUID(), 0, true, false, new CompoundTag(), update));
            client.resizeDisplay();
            if (client.screen.children().stream().filter(child -> child instanceof net.minecraft.client.gui.components.AbstractButton widget
                    && widget.getMessage().getString().equals(net.minecraft.network.chat.Component.translatable("saodg.reward.choice.azure").getString())).count() != 1
                    || client.screen.children().stream().anyMatch(child -> child instanceof net.minecraft.client.gui.components.AbstractButton widget
                    && widget.getMessage().getString().equals(net.minecraft.network.chat.Component.translatable("saodg.reward.choice.fine").getString()))) {
                throw new AssertionError("Physical azure chest must display only its own tier");
            }
            press(client, "saodg.reward.chest_select"); return;
        }
        if (ticks == 66) { client.setScreen(new ModelPreviewScreen()); return; }
        if (ticks != 40 && ticks != 65 && ticks != 90) { return; }
        try {
            if (client.screen instanceof RewardChestScreen) { UiPreviewAssertions.painter(cn.saodg.client.view.ScreenUi.Surface.REWARD_CHEST); }
            Path path = Path.of(destination);
            if (ticks == 65) { path = path.resolveSibling("reward-chest-confirmation.png"); }
            if (ticks == 90) { path = path.resolveSibling("reward-models.png"); }
            Files.createDirectories(path.getParent());
            try (var image = Screenshot.takeScreenshot(client.getMainRenderTarget())) { image.writeToFile(path); }
            Saodg.LOGGER.info("Reward chest preview saved to {}", path);
        } catch (Exception error) { Saodg.LOGGER.error("Reward chest preview failed", error); }
        finally { if (ticks == 90) { client.stop(); } }
    }
    private static void press(Minecraft client, String key) {
        var message = net.minecraft.network.chat.Component.translatable(key).getString();
        var button = client.screen.children().stream().filter(child -> child instanceof net.minecraft.client.gui.components.AbstractButton widget
                && widget.active && widget.getMessage().getString().equals(message)).findFirst().orElseThrow();
        ((net.minecraft.client.gui.components.AbstractButton) button).onPress();
    }
    private static final class ModelPreviewScreen extends net.minecraft.client.gui.screens.Screen {
        ModelPreviewScreen() { super(net.minecraft.network.chat.Component.translatable("saodg.reward.chest_title")); }
        @Override public void render(net.minecraft.client.gui.GuiGraphics graphics, int x, int y, float partial) {
            graphics.fillGradient(0, 0, width, height, 0xFF152B40, 0xFF050E1B);
            graphics.drawCenteredString(font, title, width / 2, 25, 0xEAFBFF);
            var client = Minecraft.getInstance();
            var tiers = cn.saodg.platform.forge.block.RewardChestTier.values();
            for (int i = 0; i < tiers.length * 2; i++) {
                int column = i % tiers.length, row = i / tiers.length;
                if (row == 0) { graphics.drawCenteredString(font, net.minecraft.network.chat.Component.translatable("saodg.reward.choice." + tiers[column].getSerializedName()), (int) ((column + .5) * width / tiers.length), 55, tiers[column].color()); }
                var pose = graphics.pose(); pose.pushPose(); pose.translate((column + .5) * width / tiers.length, height * (.36 + row * .38), 100);
                float size = 30 * tiers[column].scale();
                pose.scale(size, -size, size); pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(25)); pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(145));
                pose.translate(-.5, -.5, -.5);
                var state = cn.saodg.platform.forge.SaodgRegistries.REWARD_CHEST.get().defaultBlockState()
                        .setValue(cn.saodg.platform.forge.block.RewardChestBlock.TIER, tiers[column]).setValue(cn.saodg.platform.forge.block.RewardChestBlock.OPEN, row == 1);
                client.getBlockRenderer().renderSingleBlock(state, pose, graphics.bufferSource(), net.minecraft.client.renderer.LightTexture.FULL_BRIGHT,
                        net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY); graphics.flush(); pose.popPose();
            }
        }
    }
    private RewardChestPreview() {}
}
