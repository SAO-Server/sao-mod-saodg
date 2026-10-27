package cn.saodg.client;

import cn.saodg.platform.forge.network.ClientAction;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.UUID;

public final class DungeonScreen extends Screen {
    private enum Tab { LOBBY, MAP, REWARDS, RESULTS }
    private Tab tab = Tab.LOBBY;
    private UUID offer = ClientState.EMPTY;
    private String choice = "";
    private int page;
    private int x, y, panelWidth, panelHeight;
    private String widgetSignature = "";
    private boolean confirmLeave;

    public DungeonScreen() { super(Component.translatable("saodg.ui.title")); }
    @Override protected void init() {
        panelWidth = Math.min(600, width - 16); panelHeight = Math.min(340, height - 16);
        x = (width - panelWidth) / 2; y = (height - panelHeight) / 2; rebuild(); ClientState.requestFull();
    }
    @Override public boolean isPauseScreen() { return false; }
    private Button button(String key, int bx, int by, int w, Runnable action) {
        return addRenderableWidget(Button.builder(Component.translatable(key), ignored -> action.run()).bounds(bx, by, w, 20).build());
    }
    private CompoundTag root() { return ClientState.data(); }
    private CompoundTag lobby() { return root().getCompound("lobby"); }
    private CompoundTag run() { return root().getCompound("run"); }
    private void request(ClientAction.Kind action) {
        var context = root().contains("run") ? run() : lobby();
        ClientState.action(action, ClientState.uuid(context, "id"), context.getLong("revision"), "");
    }
    private ListTag offers() { return root().getList("rewards", Tag.TAG_COMPOUND); }
    private CompoundTag selectedOffer() {
        for (Tag value : offers()) { CompoundTag current = (CompoundTag) value; if (ClientState.uuid(current, "id").equals(offer)) { return current; } }
        return new CompoundTag();
    }
    private void rebuild() {
        clearWidgets(); int tabWidth = (panelWidth - 16) / 4;
        for (Tab value : Tab.values()) {
            button("saodg.ui.tab." + value.name().toLowerCase(Locale.ROOT), x + 8 + value.ordinal() * tabWidth, y + 26, tabWidth - 3,
                    () -> { tab = value; page = 0; confirmLeave = false; rebuild(); });
        }
        button("gui.done", x + panelWidth - 82, y + panelHeight - 25, 74, this::onClose);
        if (tab == Tab.LOBBY) { lobbyButtons(); }
        if (tab == Tab.REWARDS) { rewardButtons(); }
        if (tab == Tab.RESULTS) {
            button("saodg.ui.previous", x + 10, y + panelHeight - 26, 60, () -> { page = Math.max(0, page - 1); });
            button("saodg.ui.next", x + 74, y + panelHeight - 26, 60, () -> { page++; });
        }
        widgetSignature = signature();
    }
    private String signature() {
        return tab + ":" + root().getCompound("lobby") + ":" + root().getList("nearby", Tag.TAG_COMPOUND)
                + ":" + root().getList("rewards", Tag.TAG_COMPOUND) + ":" + root().getCompound("run").getString("phase")
                + ":" + root().getInt("pending_item_returns") + ":" + root().getBoolean("item_returns_available");
    }
    @Override public void tick() { if (!signature().equals(widgetSignature)) { rebuild(); } }

    private void lobbyButtons() {
        int bottom = y + panelHeight - 50;
        if (!root().contains("run") && !root().contains("lobby")) {
            for (int i = 0; i < 3; i++) {
                String difficulty = new String[] {"trial", "standard", "elite"}[i];
                var create = button("saodg.difficulty." + difficulty, x + 12 + i * (panelWidth - 24) / 3, y + 100, (panelWidth - 30) / 3,
                        () -> ClientState.action(ClientAction.Kind.CREATE, ClientState.EMPTY, 0, difficulty));
                create.active = root().getBoolean("operator") && root().getBoolean("development_enabled");
            }
            return;
        }
        if (root().contains("lobby")) {
            button("saodg.ui.ready", x + 12, bottom, 76, () -> request(ClientAction.Kind.READY));
            var start = button("saodg.ui.start", x + 94, bottom, 76, () -> request(ClientAction.Kind.START));
            start.active = lobby().getBoolean("owner") && root().getBoolean("operator") && root().getBoolean("development_enabled");
            if (lobby().getBoolean("owner")) {
                for (int i = 0; i < 3; i++) {
                    String difficulty = new String[] {"trial", "standard", "elite"}[i];
                    button("saodg.difficulty." + difficulty, x + 12 + i * 80, y + 60, 76,
                            () -> ClientState.action(ClientAction.Kind.DIFFICULTY, ClientState.uuid(lobby(), "id"), lobby().getLong("revision"), difficulty));
                }
                ListTag nearby = root().getList("nearby", Tag.TAG_COMPOUND);
                for (int i = 0; i < Math.min(nearby.size(), 4); i++) {
                    CompoundTag target = nearby.getCompound(i); int by = y + 100 + 23 * i;
                    if (by + 20 >= bottom) { break; }
                    addRenderableWidget(Button.builder(Component.translatable("saodg.ui.invite", target.getString("name")), ignored ->
                            ClientState.action(ClientAction.Kind.INVITE, ClientState.uuid(lobby(), "id"), lobby().getLong("revision"), ClientState.uuid(target, "id").toString()))
                            .bounds(x + panelWidth / 2, by, panelWidth / 2 - 12, 20).build());
                }
            }
        }
        if (run().getString("phase").equals("BOSS_READY")) { button("saodg.ui.boss_ready", x + 12, bottom, 158, () -> request(ClientAction.Kind.BOSS_READY)); }
        button(confirmLeave ? "saodg.ui.confirm_leave" : "saodg.ui.leave", x + panelWidth - 170, bottom, 158, () -> {
            if (confirmLeave) { request(ClientAction.Kind.LEAVE); confirmLeave = false; } else { confirmLeave = true; } rebuild();
        });
    }
    private void rewardButtons() {
        var returns = button("saodg.ui.return_items", x + 10, y + panelHeight - 78, 112, () -> {
            if (minecraft != null && minecraft.player != null) { minecraft.player.connection.sendCommand("saodg itemreturns retry"); }
        });
        returns.active = root().getInt("pending_item_returns") > 0 && root().getBoolean("item_returns_available");
        int start = Math.max(0, page * 4); ListTag offers = offers();
        if (selectedOffer().isEmpty() && !offers.isEmpty()) { offer = ClientState.uuid(offers.getCompound(Math.min(start, offers.size() - 1)), "id"); choice = ""; }
        for (int i = start; i < Math.min(start + 4, offers.size()); i++) {
            CompoundTag item = offers.getCompound(i); UUID id = ClientState.uuid(item, "id");
            addRenderableWidget(Button.builder(Component.translatable("saodg.reward.kind." + item.getString("kind").toLowerCase(Locale.ROOT)), ignored -> {
                offer = id; choice = item.getString("selected"); rebuild();
            }).bounds(x + 10, y + 68 + (i - start) * 25, 112, 21).build());
        }
        button("saodg.ui.previous", x + 10, y + panelHeight - 50, 52, () -> { page = Math.max(0, page - 1); rebuild(); });
        button("saodg.ui.next", x + 66, y + panelHeight - 50, 52, () -> { if ((page + 1) * 4 < offers.size()) { page++; } rebuild(); });
        CompoundTag selected = selectedOffer(); ListTag choices = selected.getList("choices", Tag.TAG_COMPOUND);
        if (choice.isEmpty()) { choice = selected.getString("selected"); }
        int count = Math.min(choices.size(), 8), buttonWidth = Math.max(52, (panelWidth - 150) / 4);
        for (int i = 0; i < count; i++) {
            String id = choices.getCompound(i).getString("id");
            var option = button("saodg.reward.choice." + id, x + 134 + i % 4 * buttonWidth, y + 95 + i / 4 * 23, buttonWidth - 3, () -> { choice = id; rebuild(); });
            option.active = selected.getString("selected").isEmpty() || selected.getString("selected").equals(id);
        }
        var claim = button("saodg.ui.confirm_claim", x + 134, y + panelHeight - 50, Math.max(80, panelWidth - 224), () -> {
            CompoundTag current = selectedOffer(); ClientState.action(ClientAction.Kind.CLAIM, ClientState.uuid(current, "id"), current.getLong("revision"), choice);
        });
        CompoundTag selectedChoice = chosenPayload();
        claim.active = !selected.isEmpty() && !choice.isEmpty() && !selectedChoice.getBoolean("requires_command_preview")
                && !selected.getString("state").equals("QUARANTINED");
    }
    private CompoundTag chosenPayload() {
        for (Tag value : selectedOffer().getList("choices", Tag.TAG_COMPOUND)) {
            CompoundTag current = (CompoundTag) value; if (current.getString("id").equals(choice)) { return current; }
        }
        return new CompoundTag();
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics); graphics.fill(x, y, x + panelWidth, y + panelHeight, 0xEE111B29);
        graphics.renderOutline(x, y, panelWidth, panelHeight, 0xFF4D8CAB);
        graphics.drawCenteredString(font, title, x + panelWidth / 2, y + 9, 0xEAF8FF);
        switch (tab) {
            case LOBBY -> renderLobby(graphics);
            case MAP -> renderMapTab(graphics);
            case REWARDS -> renderRewards(graphics, mouseX, mouseY);
            case RESULTS -> renderResults(graphics);
        }
        String notice = root().getString("notice");
        if (!notice.isEmpty()) { wrapped(graphics, Component.translatable(notice), x + 10, y + panelHeight - 78, panelWidth - 20, 2, 0xFFD18A); }
        super.render(graphics, mouseX, mouseY, partialTick);
    }
    private void renderLobby(GuiGraphics graphics) {
        if (!root().contains("run") && !root().contains("lobby")) {
            wrapped(graphics, Component.translatable("saodg.ui.introduction"), x + 12, y + 60, panelWidth - 24, 3, 0xDCEAF0);
            wrapped(graphics, Component.translatable("saodg.ui.development_gate"), x + 12, y + 138, panelWidth - 24, 4, 0xEFB978); return;
        }
        if (root().contains("lobby")) {
            ListTag members = lobby().getList("members", Tag.TAG_COMPOUND);
            for (int i = 0; i < members.size(); i++) {
                CompoundTag member = members.getCompound(i);
                graphics.drawString(font, Component.translatable("saodg.ui.member", member.getString("name"),
                        Component.translatable(member.getBoolean("ready") ? "saodg.ui.ready_yes" : "saodg.ui.ready_no")), x + 12, y + 100 + i * 22, member.getBoolean("ready") ? 0x8BE3AF : 0xDCEAF0);
            }
        } else {
            graphics.drawString(font, Component.translatable("saodg.ui.phase." + run().getString("phase").toLowerCase(Locale.ROOT)), x + 12, y + 65, 0x8DD9F2);
            graphics.drawString(font, Component.translatable("saodg.ui.progress", run().getInt("completed"), run().getInt("total"), ClientState.time(run().getLong("elapsed"))), x + 12, y + 88, 0xDCEAF0);
            wrapped(graphics, Component.translatable("saodg.ui.boss_warning"), x + 12, y + 120, panelWidth - 24, 3, 0xEFB978);
            drawParticipation(graphics, run().getCompound("participation"), x + 12, y + 170, panelWidth - 24);
        }
    }
    private void renderMapTab(GuiGraphics graphics) {
        if (!root().contains("run")) { graphics.drawString(font, Component.translatable("saodg.ui.no_run"), x + 12, y + 65, 0xDCEAF0); return; }
        int cell = Math.max(10, Math.min(32, (panelWidth - 160) / 6)); drawMap(graphics, run(), x + 16, y + 65, cell);
        int tx = x + cell * 6 + 30, ty = y + 65;
        graphics.drawString(font, ClientState.time(run().getLong("elapsed")) + " / " + ClientState.time(run().getLong("limit")), tx, ty, 0xDCEAF0);
        graphics.drawString(font, Component.translatable("saodg.ui.keys_secrets", run().getInt("keys"), run().getInt("secrets")), tx, ty + 18, 0xF4D483);
        ListTag team = run().getList("team", Tag.TAG_COMPOUND);
        for (int i = 0; i < team.size(); i++) {
            CompoundTag member = team.getCompound(i);
            String status = member.getBoolean("eliminated") ? "out" : !member.getBoolean("online") ? "offline"
                    : !member.getBoolean("downed_known") ? "unknown" : member.getBoolean("downed") ? "downed" : "online";
            wrapped(graphics, Component.translatable("saodg.ui.member", member.getString("name"), Component.translatable("saodg.ui.member." + status)), tx, ty + 45 + i * 25,
                    panelWidth - (tx - x) - 12, 2, member.getBoolean("eliminated") ? 0xC28D8D : 0xDCEAF0);
        }
        wrapped(graphics, Component.translatable("saodg.ui.map_visibility"), x + 12, y + panelHeight - 72, panelWidth - 24, 2, 0x93ACBD);
    }
    public static void drawMap(GuiGraphics graphics, CompoundTag run, int x, int y, int size) {
        graphics.fill(x - 2, y - 2, x + size * 6 + 2, y + size * 6 + 2, 0xAA050A10);
        for (Tag value : run.getList("rooms", Tag.TAG_COMPOUND)) {
            CompoundTag room = (CompoundTag) value;
            int color = room.getBoolean("completed") ? 0xFF4C9C72 : switch (room.getString("kind")) {
                case "BOSS" -> 0xFFC14C55; case "PUZZLE" -> 0xFF8865B4; case "SAFE", "ENTRANCE" -> 0xFF508EAE;
                case "OUTPOST", "ELITE" -> 0xFFB48D48; default -> 0xFF63727D;
            };
            for (Tag c : room.getList("cells", Tag.TAG_COMPOUND)) {
                CompoundTag cell = (CompoundTag) c; int cx = cell.getInt("x"), cz = cell.getInt("z");
                if (cx < 0 || cz < 0 || cx >= 6 || cz >= 6) { continue; }
                graphics.fill(x + cx * size + 1, y + cz * size + 1, x + (cx + 1) * size - 1, y + (cz + 1) * size - 1, color);
                if (room.getInt("id") == run.getInt("current_room")) { graphics.renderOutline(x + cx * size + 1, y + cz * size + 1, size - 2, size - 2, 0xFFF2E6AF); }
            }
        }
        for (Tag value : run.getList("links", Tag.TAG_COMPOUND)) {
            CompoundTag link = (CompoundTag) value;
            int px = x + (int) ((link.getInt("x") + .5) * size / 48.0), pz = y + (int) ((link.getInt("z") + .5) * size / 48.0);
            if (px < x || pz < y || px > x + 6 * size || pz > y + 6 * size) { continue; }
            int color = link.getBoolean("locked") ? 0xFFE39F64 : 0xFFC8DAE4;
            if (link.getBoolean("east_west")) { graphics.fill(px - 1, pz - 2, px + 2, pz + 3, color); }
            else { graphics.fill(px - 2, pz - 1, px + 3, pz + 2, color); }
        }
        for (Tag value : run.getList("team", Tag.TAG_COMPOUND)) {
            CompoundTag member = (CompoundTag) value;
            if (!member.getBoolean("online") || member.getBoolean("eliminated") || !member.contains("cell_x")) { continue; }
            int cx = member.getInt("cell_x"), cz = member.getInt("cell_z");
            if (cx < 0 || cz < 0 || cx > 5 || cz > 5) { continue; }
            int px = x + cx * size + size / 2, pz = y + cz * size + size / 2;
            graphics.fill(px - 1, pz - 1, px + 2, pz + 2, 0xFFA0E9F0);
        }
    }
    private void renderRewards(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, Component.translatable("saodg.item_return.pending_count", root().getInt("pending_item_returns")), x + 10, y + panelHeight - 96, 0xB9CDD9);
        CompoundTag selected = selectedOffer();
        if (selected.isEmpty()) { graphics.drawString(font, Component.translatable("saodg.reward.none"), x + 12, y + 64, 0xDCEAF0); return; }
        graphics.drawString(font, Component.translatable("saodg.reward.state." + selected.getString("state").toLowerCase(Locale.ROOT)), x + 134, y + 64, 0xA6D6E7);
        graphics.drawString(font, offer.toString().substring(0, 8), x + 134, y + 79, 0x93ACBD);
        CompoundTag payload = chosenPayload();
        if (!payload.isEmpty()) {
            int iy = y + 148; ListTag items = payload.getList("items", Tag.TAG_COMPOUND);
            for (int i = 0; i < Math.min(4, items.size()); i++) {
                CompoundTag item = items.getCompound(i); graphics.drawString(font, item.getString("item") + " ×" + item.getInt("count"), x + 134, iy + i * 16, 0xDCEAF0);
                if (mouseX >= x + 134 && mouseX < x + panelWidth - 12 && mouseY >= iy + i * 16 && mouseY < iy + i * 16 + 14 && !item.getString("tag").isEmpty()) {
                    graphics.renderComponentTooltip(font, java.util.List.of(Component.literal(item.getString("item")), Component.literal(item.getString("tag"))), mouseX, mouseY);
                }
            }
            graphics.drawString(font, Component.translatable("saodg.ui.reward_cost", payload.getLong("xp"), payload.getLong("kol")), x + 134, iy + 70, 0xF4D483);
            if (payload.getBoolean("requires_command_preview")) { wrapped(graphics, Component.translatable("saodg.ui.use_command_preview"), x + 134, iy + 88, panelWidth - 148, 2, 0xEFB978); }
        }
    }
    private void renderResults(GuiGraphics graphics) {
        ListTag results = root().getList("results", Tag.TAG_COMPOUND);
        if (results.isEmpty()) { graphics.drawString(font, Component.translatable("saodg.ui.no_results"), x + 12, y + 65, 0xDCEAF0); return; }
        page = Math.min(page, results.size() - 1); CompoundTag result = results.getCompound(page);
        graphics.drawCenteredString(font, Component.translatable("saodg.ui.result_title", result.getInt("score"), result.getString("grade")), x + panelWidth / 2, y + 67, 0xF4D483);
        String[] keys = {"combat_score", "exploration_score", "time_score", "teamwork_score"};
        for (int i = 0; i < keys.length; i++) { graphics.drawString(font, Component.translatable("saodg.ui.score." + keys[i], result.getInt(keys[i])), x + 20, y + 100 + i * 18, 0xDCEAF0); }
        graphics.drawString(font, Component.translatable("saodg.ui.result_time", ClientState.time(result.getLong("elapsed")), result.getInt("deaths")), x + 20, y + 177, 0x93ACBD);
        drawParticipation(graphics, result.getCompound("participation"), x + 20, y + 197, panelWidth - 40);
        String rewardNote = !result.getString("reward_status").equals("OFFERS_PREPARED") ? "saodg.ui.result_no_rewards"
                : result.getCompound("participation").getString("reason").equals("legacy") ? "saodg.ui.result_pending"
                : result.getCompound("participation").getBoolean("eligible") ? "saodg.ui.result_pending" : "saodg.ui.result_ineligible";
        wrapped(graphics, Component.translatable(rewardNote), x + 20, y + 244, panelWidth - 40, 2, 0xEFB978);
    }
    private void drawParticipation(GuiGraphics graphics, CompoundTag evidence, int left, int top, int available) {
        if (evidence.isEmpty()) { return; }
        wrapped(graphics, Component.translatable("saodg.ui.participation", ClientState.time(evidence.getLong("present")),
                ClientState.time(evidence.getLong("required")), evidence.getInt("actions")), left, top, available, 1, 0xB9CDD9);
        Component reason = Component.translatable("saodg.ui.qualification." + evidence.getString("reason"));
        wrapped(graphics, evidence.getBoolean("final") ? reason : Component.translatable("saodg.ui.qualification.progress", reason),
                left, top + 15, available, 2, evidence.getBoolean("eligible") ? 0x8BE3AF : 0xEFB978);
    }
    private void wrapped(GuiGraphics graphics, Component text, int x, int y, int maxWidth, int maxLines, int color) {
        int line = 0; for (var part : font.split(text, Math.max(32, maxWidth))) { if (line >= maxLines) { break; } graphics.drawString(font, part, x, y + line++ * 11, color); }
    }
}
