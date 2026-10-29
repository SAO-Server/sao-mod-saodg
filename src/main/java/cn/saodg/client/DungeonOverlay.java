package cn.saodg.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.gui.overlay.ForgeGui;

public final class DungeonOverlay {
    public static void render(ForgeGui gui, GuiGraphics graphics, float partialTick, int width, int height) {
        var minecraft = Minecraft.getInstance(); var run = ClientState.data().getCompound("run");
        if (minecraft.player == null || minecraft.options.hideGui || minecraft.screen instanceof DungeonScreen || run.isEmpty() || run.getBoolean("read_only") || !ClientOptions.HUD.get()) { return; }
        double scale = ClientOptions.SCALE.get(); int blockWidth = 190;
        int blockHeight = ClientOptions.MINIMAP.get() ? 208 : 124;
        int x = (int) ((width / scale - blockWidth - 8) * ClientOptions.X.get()) + 4;
        int y = (int) ((height / scale - blockHeight - 8) * ClientOptions.Y.get()) + 4;
        graphics.pose().pushPose(); graphics.pose().scale((float) scale, (float) scale, 1);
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
        if (ClientOptions.MINIMAP.get()) {
            DungeonScreen.drawMap(graphics, run, x + 8, y + 108, 14);
            var team = run.getList("team", Tag.TAG_COMPOUND);
            for (int i = 0; i < Math.min(4, team.size()); i++) {
                var member = team.getCompound(i); var state = PartyMemberView.read(member); int row = y + 109 + i * 23;
                String name = font.plainSubstrByWidth(member.getString("name"), 81);
                graphics.drawString(font, name, x + 102, row, state.color());
                String detail = Component.translatable("saodg.ui.hud_member." + state.status()).getString();
                if (state.healthKnown()) { detail += " " + state.healthText(); }
                graphics.drawString(font, font.plainSubstrByWidth(detail, 81), x + 102, row + 10, state.color());
                graphics.fill(x + 102, row + 20, x + 183, row + 22, 0xFF35414B);
                if (state.healthKnown()) { graphics.fill(x + 102, row + 20, x + 102 + Math.round(81 * state.fraction()), row + 22, 0xFF000000 | state.color()); }
            }
        }
        graphics.pose().popPose();
    }
    private DungeonOverlay() {}
}
