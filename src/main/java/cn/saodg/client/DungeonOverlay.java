package cn.saodg.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.gui.overlay.ForgeGui;

public final class DungeonOverlay {
    public static void render(ForgeGui gui, GuiGraphics graphics, float partialTick, int width, int height) {
        DungeonNotifications.render(graphics, width, height);
        var minecraft = Minecraft.getInstance(); var run = ClientState.data().getCompound("run");
        if (minecraft.player == null || width <= 0 || height <= 0 || minecraft.options.hideGui || minecraft.screen instanceof DungeonScreen
                || minecraft.screen instanceof HudSettingsScreen || run.isEmpty() || run.getBoolean("read_only") || !ClientOptions.HUD.get()) { return; }
        boolean minimap = ClientOptions.MINIMAP.get(), showTeam = ClientOptions.TEAM.get();
        int blockWidth = 190, blockHeight = minimap || showTeam ? 208 : 106, x = 0, y = 0;
        var layout = HudLayout.fit(width, height, blockWidth, blockHeight, ClientOptions.SCALE.get(), ClientOptions.X.get(), ClientOptions.Y.get());
        graphics.pose().pushPose(); graphics.pose().translate(layout.x(), layout.y(), 0); graphics.pose().scale((float) layout.scale(), (float) layout.scale(), 1);
        graphics.fill(x, y, x + blockWidth, y + blockHeight, 0xB8101A25);
        graphics.renderOutline(x, y, blockWidth, blockHeight, 0xBD508DAB);
        var font = minecraft.font;
        graphics.drawString(font, Component.translatable("saodg.ui.phase." + run.getString("phase").toLowerCase(java.util.Locale.ROOT)), x + 7, y + 7, 0x8DD9F2);
        graphics.drawString(font, Component.translatable("saodg.ui.progress", run.getInt("completed"), run.getInt("total"), ClientState.time(run.getLong("elapsed"))), x + 7, y + 23, 0xE6F1F6);
        graphics.drawString(font, Component.translatable("saodg.ui.route_keys_secrets", run.getInt("route_keys"), run.getInt("keys"), run.getInt("secrets")), x + 7, y + 39, 0xEED490);
        graphics.drawString(font, Component.translatable("saodg.ui.hud_deaths", run.getInt("deaths")), x + 7, y + 55, 0xC8D6DE);
        var room = run.getCompound("room_objective");
        if (!room.isEmpty()) {
            graphics.drawString(font, font.plainSubstrByWidth(DungeonScreen.objective(room).getString(), blockWidth - 14), x + 7, y + 71, 0xDCEAF0);
            var focus = room.getCompound("focus");
            if (!focus.getString("label").isEmpty()) { graphics.drawString(font, font.plainSubstrByWidth(Component.translatable(focus.getString("label"), focus.getInt("number")).getString(), blockWidth - 14), x + 7, y + 87, 0xF0D693); }
        }
        if (minimap) { DungeonScreen.drawMap(graphics, run, x + (showTeam ? 8 : 53), y + 108, 14); }
        int teamX = x + (minimap ? 102 : 8), teamWidth = minimap ? 81 : blockWidth - 16;
        var team = run.getList("team", Tag.TAG_COMPOUND);
        for (int i = 0; showTeam && i < Math.min(4, team.size()); i++) {
            var member = team.getCompound(i); var state = PartyMemberView.read(member); int row = y + 109 + i * 23;
            String name = font.plainSubstrByWidth(member.getString("name"), teamWidth);
            graphics.drawString(font, name, teamX, row, state.color());
            String detail = Component.translatable("saodg.ui.hud_member." + state.status()).getString();
            if (state.healthKnown()) { detail += " " + state.healthText(); }
            graphics.drawString(font, font.plainSubstrByWidth(detail, teamWidth), teamX, row + 10, state.color());
            graphics.fill(teamX, row + 20, teamX + teamWidth, row + 22, 0xFF35414B);
            if (state.healthKnown()) { graphics.fill(teamX, row + 20, teamX + Math.round(teamWidth * state.fraction()), row + 22, 0xFF000000 | state.color()); }
        }
        graphics.pose().popPose();
    }
    private DungeonOverlay() {}
}
