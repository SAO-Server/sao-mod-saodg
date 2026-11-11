package cn.saodg.client;

import cn.saodg.client.ui.DungeonHudPainter;
import cn.saodg.client.ui.GuiSurface;
import cn.saodg.client.ui.SaodgTheme;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.gui.overlay.ForgeGui;

import java.util.ArrayList;

public final class DungeonOverlay {
    private static final DungeonHudPainter.Motion MOTION = new DungeonHudPainter.Motion();

    public static void render(ForgeGui gui, GuiGraphics graphics, float partialTick, int width, int height) {
        renderContent(gui, graphics, partialTick, width, height);
        // Independent foreground layer: a replacement HUD must not skip the settlement timer.
        renderSettlementTimer(graphics, width, height);
    }

    private static void renderSettlementTimer(GuiGraphics graphics, int width, int height) {
        var minecraft = Minecraft.getInstance(); var run = ClientState.data().getCompound("run");
        if (minecraft.player != null && !minecraft.options.hideGui && !run.getBoolean("read_only")
                && run.getString("phase").equals("SETTLING") && run.contains("settlement_remaining")) {
            graphics.drawCenteredString(cn.saodg.client.ui.type.SaoType.hud(), Component.translatable("saodg.notice.rewards",
                    (Math.max(0, run.getLong("settlement_remaining")) + 19) / 20), width / 2, Math.max(4, height - 82), 0xF1D58B);
        }
    }

    private static void renderContent(ForgeGui gui, GuiGraphics graphics, float partialTick, int width, int height) {
        if (cn.saodg.client.view.HudUi.installed() && cn.saodg.client.view.HudUi.render(uiModel(width, height), graphics, partialTick, width, height)) { return; }
        var minecraft = Minecraft.getInstance(); var run = ClientState.data().getCompound("run");
        double guiScale = minecraft.getWindow().getGuiScale();
        boolean hud = !(minecraft.player == null || width <= 0 || height <= 0 || minecraft.options.hideGui || minecraft.screen instanceof DungeonScreen
                || minecraft.screen instanceof HudSettingsScreen || run.isEmpty() || run.getBoolean("read_only") || !ClientOptions.HUD.get());
        if (!hud) {
            // No HUD on screen: the SYSTEM card takes the HUD's spot.
            var notice = DungeonNotifications.frame(width, height, DungeonHudPainter.NOTICE_W);
            if (notice != null) {
                DungeonNotifications.paint(graphics, notice, HudDock.card(width, height, guiScale, DungeonHudPainter.NOTICE_W, notice.height(),
                        ClientOptions.SCALE.get(), ClientOptions.X.get(), ClientOptions.Y.get()));
            }
            return;
        }
        var data = data(run, ClientOptions.MINIMAP.get(), ClientOptions.TEAM.get());
        double mapScale = ClientOptions.MAP_SIZE.get();
        int members = Math.min(4, data.team().size());
        var place = HudDock.place(width, height, guiScale,
                DungeonHudPainter.size(data.map(), members, false, mapScale), DungeonHudPainter.size(data.map(), members, true, mapScale),
                ClientOptions.SCALE.get(), ClientOptions.X.get(), ClientOptions.Y.get());
        int[] size = DungeonHudPainter.size(data.map(), members, place.horizontal(), mapScale);
        // The card is one more block of the HUD column: the HUD's width, left edge, scale and gap.
        var notice = DungeonNotifications.frame(width, height, size[0]);
        if (notice == null) { notice = DungeonNotifications.consoleFrame(run.getCompound("room_objective"), size[0], Util.getMillis()); }
        HudDock.Card card = null;
        if (notice != null) {
            var stack = HudDock.stack(width, height, guiScale, place, size, notice.height(), ClientOptions.SCALE.get(),
                    HudDock.docked(ClientOptions.X.get(), ClientOptions.Y.get()));
            place = stack.hud(); card = stack.card();
        }
        long now = Util.getMillis(); MOTION.update(data, now);
        graphics.pose().pushPose(); graphics.pose().translate(place.x(), place.y(), 0); graphics.pose().scale((float) place.scale(), (float) place.scale(), 1);
        var surface = new GuiSurface(graphics);
        int[] map = DungeonHudPainter.paint(surface, SaodgTheme.palette(), data, MOTION, place.horizontal(), now, mapScale);
        surface.flush();
        if (map != null) { DungeonScreen.drawMap(graphics, run, map[0], map[1], map[2]); }
        graphics.pose().popPose();
        if (card != null) { DungeonNotifications.paint(graphics, notice, card); }
    }

    /** The HUD's own lines, as before: phase, progress and clock, keys and secrets, deaths, objective, focus, team. */
    static DungeonHudPainter.Data data(CompoundTag run, boolean minimap, boolean showTeam) {
        String phase = run.getString("phase");
        var room = run.getCompound("room_objective"); String objective = "", focus = "";
        if (!room.isEmpty()) {
            objective = DungeonScreen.objective(room).getString();
            var tag = room.getCompound("focus");
            if (!tag.getString("label").isEmpty()) { focus = Component.translatable(tag.getString("label"), tag.getInt("number")).getString(); }
        }
        var team = new ArrayList<DungeonHudPainter.Member>();
        var list = run.getList("team", Tag.TAG_COMPOUND);
        for (int i = 0; showTeam && i < Math.min(4, list.size()); i++) {
            var member = list.getCompound(i); var state = PartyMemberView.read(member);
            String detail = Component.translatable("saodg.ui.hud_member." + state.status()).getString();
            if (state.healthKnown()) { detail += " " + state.healthText(); }
            team.add(new DungeonHudPainter.Member(member.getString("name"), detail, state.color(), state.fraction(), state.healthKnown()));
        }
        int total = run.getInt("total");
        return new DungeonHudPainter.Data(
                Component.translatable("saodg.ui.phase." + phase.toLowerCase(java.util.Locale.ROOT)).getString(),
                phase.equals("BOSS_READY") || phase.equals("BOSS_ACTIVE"),
                Component.translatable("saodg.ui.progress", run.getInt("completed"), total, ClientState.time(run.getLong("elapsed"))).getString(),
                total > 0 ? Math.min(1, run.getInt("completed") / (float) total) : 0, Math.max(0, run.getLong("elapsed")) / 20,
                Component.translatable("saodg.ui.route_keys_secrets", run.getInt("route_keys"), run.getInt("keys"), run.getInt("secrets")).getString(),
                Component.translatable("saodg.ui.hud_deaths", run.getInt("deaths")).getString(), run.getInt("deaths"),
                objective, focus, minimap, team);
    }
    private static cn.saodg.client.view.UiModels.State hudState;
    private static long hudStateAt;
    public static cn.saodg.client.view.UiModels.Hud uiModel(int width, int height) {
        var client = Minecraft.getInstance(); long time = net.minecraft.Util.getMillis();
        // The whole projection is copied per read: at most four times a second here, and at once after a sync.
        if (hudState == null || hudState.generation() != ClientState.generation() || time - hudStateAt >= 250) { hudState = cn.saodg.client.view.ClientUi.read(); hudStateAt = time; }
        var state = hudState;
        boolean suppressed = client.screen instanceof DungeonScreen || client.screen instanceof HudSettingsScreen;
        boolean visible = client.player != null && width > 0 && height > 0 && !client.options.hideGui && !suppressed
                && !state.run().empty() && !state.run().flag("read_only") && state.preferences().hud();
        long now = net.minecraft.Util.getMillis();
        return new cn.saodg.client.view.UiModels.Hud(state, visible, client.player != null, client.options.hideGui, suppressed, now, DungeonNotifications.uiNotice(now));
    }
    private DungeonOverlay() {}
}
