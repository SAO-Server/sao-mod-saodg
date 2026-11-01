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
import cn.saodg.client.DungeonMenuContext.Tab;

public final class DungeonScreen extends Screen {
    private final String clientVersion = net.minecraftforge.fml.ModList.get().getModContainerById("saodg")
            .map(container -> container.getModInfo().getVersion().toString()).orElse("dev");
    private Tab tab;
    private final java.util.Set<Button> mutationButtons = new java.util.HashSet<>();
    private UUID observedRun = ClientState.EMPTY;
    private UUID offer = ClientState.EMPTY;
    private String choice = "";
    private int page;
    private int x, y, panelWidth, panelHeight;
    private String widgetSignature = "";
    private boolean confirmLeave;
    private int pointerX, pointerY;
    private Component overflowText;
    private String leaveContext = "";
    private String previewDifficulty = "";
    private int guideScroll;
    private int rewardScroll;
    private UUID resetRun = ClientState.EMPTY;
    private int resetRoom = -1;
    private long resetRevision = -1;
    private int roomScroll;
    private String roomContext = "";
    private UUID lobbyContext = ClientState.EMPTY;
    private int invitePage, memberScroll;
    private UUID resultId = ClientState.EMPTY;
    private int resultScroll;
    private UUID mapRunContext = ClientState.EMPTY;
    private int mapMemberScroll;

    public DungeonScreen() {
        super(Component.translatable("saodg.ui.title"));
        tab = DungeonMenuContext.initialTab(ClientState.data());
        observedRun = ClientState.uuid(run(), "id");
        if (tab == Tab.RESULTS && DungeonMenuContext.currentResultIndex(ClientState.data()) >= 0) {
            resultId = ClientState.uuid(run(), "id");
        }
    }
    @Override protected void init() {
        panelWidth = Math.min(600, width - 16); panelHeight = Math.min(340, height - 16);
        x = (width - panelWidth) / 2; y = (height - panelHeight) / 2; rebuild(); ClientState.requestFull();
    }
    @Override public boolean isPauseScreen() { return false; }
    private Button button(String key, int bx, int by, int w, Runnable action) {
        var label = Component.translatable(key);
        var widget = addRenderableWidget(Button.builder(label, ignored -> action.run()).bounds(bx, by, w, 20).build());
        if (font.width(label) > w - 8) { widget.setTooltip(net.minecraft.client.gui.components.Tooltip.create(label)); }
        return widget;
    }
    private Button mutationButton(String key, int bx, int by, int w, Runnable action) {
        Button result = button(key, bx, by, w, action); mutationButtons.add(result); return result;
    }
    private CompoundTag root() { return ClientState.data(); }
    private CompoundTag lobby() { return root().getCompound("lobby"); }
    private CompoundTag run() { return root().getCompound("run"); }
    private CompoundTag room() { return run().getCompound("room_objective"); }
    private String leaveContext() {
        var leaving = root().contains("run") ? run() : lobby();
        return ClientState.uuid(leaving, "id") + ":" + leaving.getLong("revision");
    }
    private void requestLeave() {
        String current = leaveContext();
        boolean confirmed = confirmLeave && leaveContext.equals(current);
        leaveContext = current; confirmLeave = !confirmed;
        if (confirmed) { request(ClientAction.Kind.LEAVE); }
        rebuild();
    }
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
        UUID nextMapRun = ClientState.uuid(run(), "id");
        if (!mapRunContext.equals(nextMapRun)) { mapRunContext = nextMapRun; mapMemberScroll = 0; }
        String nextLeaveContext = leaveContext();
        if (!leaveContext.equals(nextLeaveContext)) { confirmLeave = false; leaveContext = nextLeaveContext; }
        UUID nextLobby = ClientState.uuid(lobby(), "id");
        if (!lobbyContext.equals(nextLobby)) { lobbyContext = nextLobby; invitePage = 0; memberScroll = 0; }
        String context = ClientState.uuid(run(), "id") + ":" + (room().isEmpty() ? -1 : room().getInt("id"));
        if (!roomContext.equals(context)) { roomScroll = 0; roomContext = context; }
        if (!resetRun.equals(ClientState.uuid(run(), "id")) || resetRoom != room().getInt("id") || resetRevision != room().getLong("puzzle_revision") || !room().getBoolean("reset_available")) { resetRevision = -1; }
        clearWidgets(); mutationButtons.clear(); int tabWidth = (panelWidth - 16) / Tab.values().length;
        button("saodg.display.open", x + panelWidth - 78, y + 3, 70, () -> minecraft.setScreen(new HudSettingsScreen(this)));
        if (root().getBoolean("operator")) { button("saodg.config.open", x + panelWidth - 156, y + 3, 74, AdminConfigClient::open); }
        for (Tab value : Tab.values()) {
            var tabButton = button("saodg.ui.tab." + value.name().toLowerCase(Locale.ROOT), x + 8 + value.ordinal() * tabWidth, y + 26, tabWidth - 3,
                    () -> { tab = value; page = 0; resultId = ClientState.EMPTY; resultScroll = 0; confirmLeave = false; resetRevision = -1; rebuild(); });
            tabButton.active = value != tab;
        }
        button("gui.done", x + panelWidth - 82, y + panelHeight - 25, 74, this::onClose);
        if (tab == Tab.GUIDE) { guideButtons(); }
        if (tab == Tab.LOBBY) { lobbyButtons(); }
        if (tab == Tab.ROOM) { roomButtons(); }
        if (tab == Tab.REWARDS) { rewardButtons(); }
        if (tab == Tab.RESULTS) { resultButtons(); }
        if (tab == Tab.GUIDE || tab == Tab.LOBBY || tab == Tab.ROOM) {
            var refresh = button("saodg.ui.refresh", x + 12, y + panelHeight - 25, 80, ClientState::requestFull);
            refresh.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("saodg.ui.refresh_help")));
        }
        if (ClientState.waiting()) { mutationButtons.forEach(button -> button.active = false); }
        widgetSignature = signature();
    }
    private String signature() {
        return tab + ":" + ClientState.waiting() + ":" + ClientState.timedOut() + ":" + root().getString("notice") + ":" + root().getString("entry_blocker") + ":" + root().getBoolean("development_enabled") + ":" + root().getBoolean("operator")
                + ":" + root().getCompound("lobby") + ":" + root().getList("nearby", Tag.TAG_COMPOUND)
                + ":" + root().getCompound("invitation") + ":" + root().getList("results", Tag.TAG_COMPOUND)
                + ":" + root().getList("rewards", Tag.TAG_COMPOUND) + ":" + root().getCompound("run").getString("phase")
                + ":" + ClientState.uuid(run(), "id") + ":" + run().getLong("revision") + ":" + run().getBoolean("read_only")
                + ":" + root().getInt("pending_item_returns") + ":" + root().getBoolean("item_returns_available")
                + ":" + root().getCompound("profile") + ":" + root().getCompound("guide")
                + ":" + root().getInt("pending_native_xp") + ":" + root().getBoolean("native_xp_available") + ":" + root().getString("native_xp_status") + ":" + room();
    }
    @Override public void tick() {
        UUID next = ClientState.uuid(run(), "id");
        if (!next.equals(observedRun)) {
            tab = DungeonMenuContext.followActivity(tab, observedRun, root());
            observedRun = next;
        }
        if (!signature().equals(widgetSignature)) { rebuild(); }
    }

    private CompoundTag guideDifficulty() {
        var guide = root().getCompound("guide"); var difficulties = guide.getList("difficulties", Tag.TAG_COMPOUND);
        String selected = previewDifficulty.isEmpty() ? guide.getString("selected") : previewDifficulty;
        for (Tag value : difficulties) { var difficulty = (CompoundTag) value; if (difficulty.getString("id").equals(selected)) { return difficulty; } }
        return difficulties.isEmpty() ? new CompoundTag() : difficulties.getCompound(0);
    }
    private void guideButtons() {
        var difficulties = root().getCompound("guide").getList("difficulties", Tag.TAG_COMPOUND);
        int count = Math.min(8, difficulties.size()), columns = Math.min(4, Math.max(1, count)), buttonWidth = (panelWidth - 24) / columns;
        for (int i = 0; i < count; i++) {
            String id = difficulties.getCompound(i).getString("id");
            button("saodg.difficulty." + id, x + 12 + i % columns * buttonWidth, y + 96 + i / columns * 23, buttonWidth - 3,
                    () -> { previewDifficulty = id; guideScroll = 0; rebuild(); });
        }
        var select = mutationButton(root().contains("lobby") ? "saodg.guide.select" : "saodg.guide.create", x + 12, y + panelHeight - 50, 150, () -> {
            String id = guideDifficulty().getString("id");
            if (root().contains("lobby")) { ClientState.action(ClientAction.Kind.DIFFICULTY, ClientState.uuid(lobby(), "id"), lobby().getLong("revision"), id); }
            else { ClientState.action(ClientAction.Kind.CREATE, ClientState.EMPTY, 0, id); }
            tab = Tab.LOBBY; rebuild();
        });
        String blocker = guideBlocker();
        select.active = blocker.isEmpty();
        if (!blocker.isEmpty()) { select.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable(blocker))); }
    }
    private String guideBlocker() {
        if (guideDifficulty().isEmpty()) { return "saodg.ui.waiting_sync"; }
        if (root().contains("run") && !run().getBoolean("read_only")) { return "saodg.error.busy"; }
        if (root().contains("lobby")) { return lobby().getBoolean("owner") ? "" : "saodg.ui.owner_only"; }
        return "";
    }
    private int guideTop() {
        int count = Math.min(8, root().getCompound("guide").getList("difficulties", Tag.TAG_COMPOUND).size());
        return y + 99 + (count > 4 ? 2 : 1) * 23;
    }
    private int guideBottom() { return Math.max(guideTop() + 11, y + panelHeight - 70); }
    private java.util.List<net.minecraft.util.FormattedCharSequence> guideLines() {
        java.util.List<Component> paragraphs = new java.util.ArrayList<>();
        var guide = root().getCompound("guide"); var difficulty = guideDifficulty();
        String notice = root().getString("notice");
        if (ClientState.waiting()) { paragraphs.add(Component.translatable(ClientState.timedOut() ? "saodg.ui.action_timeout" : "saodg.ui.action_pending")); }
        else if (!notice.isEmpty()) { paragraphs.add(Component.translatable(notice)); }
        String blocker = guideBlocker();
        if (!blocker.isEmpty()) { paragraphs.add(Component.translatable(blocker)); }
        if (!difficulty.isEmpty()) {
            paragraphs.add(Component.translatable("saodg.guide.heading", Component.translatable(guide.getString("name")), Component.translatable("saodg.difficulty." + difficulty.getString("id"))));
            paragraphs.add(Component.translatable(difficulty.getString("overview")));
            paragraphs.add(Component.translatable("saodg.guide.times", ClientState.time(difficulty.getLong("target")), ClientState.time(difficulty.getLong("limit")), guide.getInt("minimum_players"), guide.getInt("maximum_players")));
            if (guide.getInt("server_maximum_players") < guide.getInt("maximum_players")) { paragraphs.add(Component.translatable("saodg.guide.server_party_limit", guide.getInt("server_maximum_players"))); }
            paragraphs.add(Component.translatable(difficulty.getBoolean("unlocked") ? "saodg.progression.unlocked" : difficulty.getString("reason")));
            paragraphs.add(Component.translatable("saodg.guide.minimum_level", difficulty.getInt("minimum_level")));
            for (Tag value : difficulty.getList("requires_clears", Tag.TAG_COMPOUND)) {
                var requirement = (CompoundTag) value;
                paragraphs.add(Component.translatable("saodg.guide.clear_requirement", Component.translatable(requirement.getString("name")),
                        Component.translatable("saodg.difficulty." + requirement.getString("difficulty")), requirement.getInt("completed"), requirement.getInt("required")));
            }
            paragraphs.add(Component.translatable("saodg.guide.clear_count", difficulty.getInt("clear_count")));
            paragraphs.add(Component.translatable(guide.getBoolean("vanilla_enemies") ? "saodg.guide.preparation_vanilla" : difficulty.getString("preparation")));
            if (guide.getBoolean("vanilla_enemies")) { paragraphs.add(Component.translatable("saodg.guide.vanilla_testing")); }
            paragraphs.add(Component.translatable("saodg.guide.starred_rules"));
            paragraphs.add(Component.translatable("saodg.guide.route_rules"));
            paragraphs.add(Component.translatable("saodg.guide.portal_rules"));
            paragraphs.add(Component.translatable("saodg.guide.death_inherit"));
            paragraphs.add(Component.translatable(!guide.getBoolean("rewards_enabled") ? "saodg.guide.rewards_disabled"
                    : !guide.getBoolean("reward_profile_available") ? "saodg.reward.material_profile_missing" : guide.getBoolean("material_rewards") ? "saodg.guide.rewards_material" : difficulty.getString("rewards")));
            if (guide.getBoolean("rewards_enabled")) { paragraphs.add(Component.translatable("saodg.guide.reward_flow")); }
            paragraphs.add(Component.translatable("saodg.guide.qualification"));
            paragraphs.add(Component.translatable("saodg.ui.development_gate"));
        }
        java.util.List<net.minecraft.util.FormattedCharSequence> lines = new java.util.ArrayList<>();
        for (Component paragraph : paragraphs) { lines.addAll(font.split(paragraph, Math.max(40, panelWidth - 26))); }
        return lines;
    }
    private static int mapStride(CompoundTag run) { return run.getInt("cell_stride") == 49 ? 49 : 48; }

    private void renderGuide(GuiGraphics graphics) {
        var profile = root().getCompound("profile");
        if (profile.getBoolean("known")) {
            wrapped(graphics, Component.translatable("saodg.progression.summary", profile.getInt("level"), profile.getLong("xp")), x + 12, y + 59, panelWidth - 24, 1, 0xDCEAF0);
            double fraction = profile.getBoolean("capped") ? 1 : profile.getLong("span") <= 0 ? 0 : profile.getLong("within") / (double) profile.getLong("span");
            graphics.fill(x + 12, y + 76, x + panelWidth - 12, y + 82, 0xFF263B4D);
            graphics.fill(x + 12, y + 76, x + 12 + (int) ((panelWidth - 24) * Math.max(0, Math.min(1, fraction))), y + 82, 0xFF66BAA4);
            graphics.drawString(font, profile.getBoolean("capped") ? Component.translatable("saodg.progression.capped")
                    : Component.translatable("saodg.progression.next", profile.getLong("remaining")), x + 12, y + 84, 0x93ACBD);
        } else { wrapped(graphics, Component.translatable(profile.getString("reason").isEmpty() ? "saodg.progression.unavailable" : profile.getString("reason")), x + 12, y + 62, panelWidth - 24, 2, 0xEFB978); }
        var lines = guideLines(); int top = guideTop(), visible = Math.max(1, (guideBottom() - top) / 11);
        guideScroll = Math.max(0, Math.min(guideScroll, Math.max(0, lines.size() - visible)));
        graphics.enableScissor(x + 10, top, x + panelWidth - 10, guideBottom());
        for (int i = 0; i < visible && guideScroll + i < lines.size(); i++) { graphics.drawString(font, lines.get(guideScroll + i), x + 12, top + i * 11, 0xDCEAF0); }
        graphics.disableScissor();
        if (lines.size() > visible) { UiText.line(graphics, font, Component.translatable("saodg.guide.scroll", guideScroll + 1, lines.size()), x + 12, y + panelHeight - 65, panelWidth - 24, 0x93ACBD); }
    }
    @Override public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        if (tab == Tab.MAP && !run().isEmpty() && amount != 0) {
            var layout = new MapPanelLayout(panelWidth, panelHeight);
            if (mouseX >= x + layout.memberX() && mouseX < x + panelWidth - 12
                    && mouseY >= y + 103 && mouseY < y + layout.memberBottom()) {
                mapMemberScroll = layout.clampScroll(mapMemberScroll + (amount > 0 ? -1 : 1), run().getList("team", Tag.TAG_COMPOUND).size());
                return true;
            }
        }
        if (tab == Tab.RESULTS && mouseX >= x + 12 && mouseX < x + panelWidth - 12 && mouseY >= y + 74 && mouseY < resultBottom()) {
            resultScroll = Math.max(0, resultScroll + (amount > 0 ? -3 : amount < 0 ? 3 : 0)); return true;
        }
        if (tab == Tab.LOBBY && root().contains("lobby") && mouseX >= x + 12 && mouseX < x + panelWidth - 12
                && mouseY >= y + 100 && mouseY < y + panelHeight - 76) {
            int direction = amount > 0 ? -1 : amount < 0 ? 1 : 0;
            if (mouseX < x + panelWidth / 2) {
                memberScroll = Math.max(0, Math.min(Math.max(0, lobby().getList("members", Tag.TAG_COMPOUND).size() - lobbyRows()), memberScroll + direction));
                rebuild();
            } else if (lobby().getBoolean("owner")) {
                invitePage = Math.max(0, Math.min(invitePages() - 1, invitePage + direction)); rebuild();
            }
            return true;
        }
        if (tab == Tab.REWARDS && mouseX >= x + rewardLayout().detailX() && mouseX < x + panelWidth - 12 && mouseY >= y + rewardLayout().detailTop() && mouseY < y + rewardLayout().detailBottom()) {
            rewardScroll = Math.max(0, rewardScroll + (amount > 0 ? -20 : amount < 0 ? 20 : 0)); return true;
        }
        if (tab == Tab.ROOM && mouseX >= x && mouseX <= x + panelWidth && mouseY >= y + 58 && mouseY <= y + panelHeight - 90) {
            roomScroll = Math.max(0, Math.min(Math.max(0, 340 - panelHeight), roomScroll + (amount > 0 ? -18 : amount < 0 ? 18 : 0))); return true;
        }
        if (tab == Tab.GUIDE && mouseX >= x && mouseX <= x + panelWidth && mouseY >= guideTop() && mouseY <= guideBottom()) {
            guideScroll = Math.max(0, guideScroll + (amount > 0 ? -3 : amount < 0 ? 3 : 0)); return true;
        }
        return super.mouseScrolled(mouseX, mouseY, amount);
    }

    private int lobbyRows() { return Math.max(1, Math.min(4, (panelHeight - 210) / 23)); }
    private int invitePages() { return Math.max(1, (root().getList("nearby", Tag.TAG_COMPOUND).size() + lobbyRows() - 1) / lobbyRows()); }
    private int lobbyMaximum() { int configured = root().getCompound("guide").getInt("server_maximum_players"); return configured > 0 ? configured : 4; }
    private void lobbyButtons() {
        if (run().getBoolean("read_only")) { return; }
        int bottom = y + panelHeight - 50;
        int actionWidth = Math.max(40, (panelWidth - 36) / 3);
        if (!root().contains("run") && !root().contains("lobby")) {
            for (int i = 0; i < 3; i++) {
                String difficulty = new String[] {"trial", "standard", "elite"}[i];
                var create = mutationButton("saodg.difficulty." + difficulty, x + 12 + i * (panelWidth - 24) / 3, y + 100, (panelWidth - 30) / 3,
                        () -> ClientState.action(ClientAction.Kind.CREATE, ClientState.EMPTY, 0, difficulty));
                create.active = root().getCompound("guide").getList("difficulties", Tag.TAG_COMPOUND).stream().map(value -> (CompoundTag) value)
                        .anyMatch(value -> value.getString("id").equals(difficulty));
            }
            if (root().contains("invitation")) {
                UUID token = ClientState.uuid(root().getCompound("invitation"), "id");
                int w = (panelWidth - 30) / 2;
                mutationButton("saodg.party.accept", x + 12, bottom, w, () -> ClientState.action(ClientAction.Kind.ACCEPT_INVITE, token, 0, ""));
                mutationButton("saodg.party.decline", x + 18 + w, bottom, w, () -> ClientState.action(ClientAction.Kind.DECLINE_INVITE, token, 0, ""));
            }
            return;
        }
        if (root().contains("lobby")) {
            var ready = mutationButton(selfReady() ? "saodg.ui.ready_yes" : "saodg.ui.ready", x + 12, bottom, actionWidth, () -> request(ClientAction.Kind.READY));
            ready.active = !selfReady() && lobby().getBoolean("content_current") && lobby().getList("members", Tag.TAG_COMPOUND).stream().map(value -> (CompoundTag) value)
                    .filter(value -> minecraft != null && minecraft.player != null && ClientState.uuid(value, "id").equals(minecraft.player.getUUID()))
                    .anyMatch(value -> value.getString("admission").isEmpty());
            var start = mutationButton(ClientState.pendingKind().equals("START") ? "saodg.ui.start_pending" : "saodg.ui.start", x + 18 + actionWidth, bottom, actionWidth, () -> request(ClientAction.Kind.START));
            String startBlocker = startBlocker();
            start.active = startBlocker.isEmpty();
            if (!startBlocker.isEmpty()) { start.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable(startBlocker))); }
            if (lobby().getBoolean("owner")) {
                ListTag members = lobby().getList("members", Tag.TAG_COMPOUND);
                memberScroll = Math.max(0, Math.min(memberScroll, Math.max(0, members.size() - lobbyRows())));
                for (int i = 0; i < lobbyRows() && memberScroll + i < members.size(); i++) {
                    CompoundTag target = members.getCompound(memberScroll + i); UUID targetId = ClientState.uuid(target, "id");
                    if (minecraft != null && minecraft.player != null && targetId.equals(minecraft.player.getUUID())) { continue; }
                    var remove = mutationButton("saodg.ui.remove_member_short", x + panelWidth / 2 - 36, y + 100 + i * 23, 22,
                            () -> ClientState.action(ClientAction.Kind.REMOVE_MEMBER, ClientState.uuid(lobby(), "id"), lobby().getLong("revision"), targetId.toString()));
                    remove.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("saodg.ui.remove_member", target.getString("name"))));
                }
                for (int i = 0; i < 3; i++) {
                    String difficulty = new String[] {"trial", "standard", "elite"}[i];
                    mutationButton("saodg.difficulty." + difficulty, x + 12 + i * (panelWidth - 24) / 3, y + 60, (panelWidth - 30) / 3,
                            () -> ClientState.action(ClientAction.Kind.DIFFICULTY, ClientState.uuid(lobby(), "id"), lobby().getLong("revision"), difficulty));
                }
                ListTag nearby = root().getList("nearby", Tag.TAG_COMPOUND);
                invitePage = Math.max(0, Math.min(invitePage, invitePages() - 1));
                for (int i = 0; i < lobbyRows() && invitePage * lobbyRows() + i < nearby.size(); i++) {
                    CompoundTag target = nearby.getCompound(invitePage * lobbyRows() + i); int by = y + 100 + 23 * i;
                    var invite = addRenderableWidget(Button.builder(Component.translatable("saodg.ui.invite", target.getString("name")), ignored ->
                            ClientState.action(ClientAction.Kind.INVITE, ClientState.uuid(lobby(), "id"), lobby().getLong("revision"), ClientState.uuid(target, "id").toString()))
                            .bounds(x + panelWidth / 2, by, panelWidth / 2 - 12, 20).build());
                    mutationButtons.add(invite);
                    invite.active = lobby().getList("members", Tag.TAG_COMPOUND).size() < lobbyMaximum();
                    invite.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable(invite.active ? "saodg.ui.invite" : "saodg.ui.lobby_full", target.getString("name"))));
                }
                if (invitePages() > 1) {
                    var previous = button("saodg.ui.page_back", x + panelWidth / 2, bottom - 24, 22, () -> { invitePage--; rebuild(); });
                    previous.active = invitePage > 0; previous.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("saodg.ui.previous")));
                    var next = button("saodg.ui.page_forward", x + panelWidth - 34, bottom - 24, 22, () -> { invitePage++; rebuild(); });
                    next.active = invitePage + 1 < invitePages(); next.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("saodg.ui.next")));
                }
            }
        }
        mutationButton(confirmLeave ? "saodg.ui.confirm_leave" : "saodg.ui.leave", root().contains("lobby") ? x + 24 + actionWidth * 2 : x + panelWidth - 170,
                bottom, root().contains("lobby") ? actionWidth : 158, this::requestLeave);
    }
    private void roomAction(String action, long revision) {
        ClientState.action(ClientAction.Kind.ROOM_ACTION, ClientState.uuid(run(), "id"), run().getLong("revision"), action + ":" + room().getInt("id") + ":" + revision);
    }
    private void roomButtons() {
        if (room().isEmpty()) { return; } int bottom = y + panelHeight - 50, width = Math.min(120, Math.max(40, (panelWidth - 36) / 3));
        var hint = mutationButton("saodg.ui.puzzle_hint", x + 12, bottom, width, () -> roomAction("hint", room().getLong("puzzle_revision")));
        hint.active = room().getBoolean("hint_available");
        boolean motor = room().getBoolean("motor_available");
        var reset = mutationButton(motor ? "saodg.ui.motor_start" : resetRevision >= 0 ? "saodg.ui.puzzle_reset_confirm" : "saodg.ui.puzzle_reset", x + 18 + width, bottom, width, () -> {
            if (motor) { roomAction("motor", room().getLong("puzzle_revision")); return; }
            if (resetRevision >= 0) { long revision = resetRevision; resetRevision = -1; roomAction("reset", revision); }
            else { resetRun = ClientState.uuid(run(), "id"); resetRoom = room().getInt("id"); resetRevision = room().getLong("puzzle_revision"); }
            rebuild();
        }); reset.active = motor || room().getBoolean("reset_available");
        var exit = mutationButton("saodg.ui.exit_hint", x + 24 + width * 2, bottom, width, () -> roomAction("exit", 0));
        exit.active = room().getBoolean("exit_available");
    }
    public static Component objective(CompoundTag room) {
        String key = room.getString("objective");
        if (key.isEmpty()) { return Component.translatable("saodg.ui.room_unavailable"); }
        if (key.equals("saodg.objective.combat")) { return Component.translatable(key, room.getInt("remaining"), room.getInt("wave"), room.getInt("waves")); }
        if (key.equals("saodg.objective.starred")) { return Component.translatable(key, room.getInt("remaining")); }
        if (key.equals("saodg.objective.fixed_wait")) { return Component.translatable(key, ClientState.time(room.getLong("prepare"))); }
        if (key.equals("saodg.objective.wave_wait")) { return Component.translatable(key, Math.min(room.getInt("waves"), room.getInt("wave") + 1), room.getInt("waves"), ClientState.time(room.getLong("prepare"))); }
        if (key.equals("saodg.objective.puzzle")) { return Component.translatable(key, Component.translatable("saodg.puzzle.type." + room.getString("puzzle"))); }
        if (key.equals("saodg.objective.boss")) { return Component.translatable(key, Component.translatable("saodg.boss.phase." + room.getString("boss_phase").toLowerCase(Locale.ROOT))); }
        return Component.translatable(key);
    }
    private void renderRoom(GuiGraphics graphics) {
        roomScroll = Math.max(0, Math.min(roomScroll, Math.max(0, 340 - panelHeight)));
        if (panelHeight < 340) { UiText.line(graphics, font, Component.translatable("saodg.ui.room_scroll"), x + 12, y + 48, panelWidth - 24, 0x93ACBD); }
        graphics.enableScissor(x + 10, y + 58, x + panelWidth - 10, Math.max(y + 59, y + panelHeight - 90));
        graphics.pose().pushPose(); graphics.pose().translate(0, -roomScroll, 0);
        renderRoomContent(graphics);
        graphics.pose().popPose(); graphics.disableScissor();
    }
    private void renderRoomContent(GuiGraphics graphics) {
        var room = room();
        String phase = run().getString("phase");
        if (phase.equals("GENERATING") || phase.equals("READY") || phase.equals("RETURNING") || phase.equals("CLEANING")) {
            UiText.line(graphics, font, Component.translatable("saodg.ui.phase." + phase.toLowerCase(Locale.ROOT)), x + 12, y + 65, panelWidth - 24, 0x8DD9F2);
            wrapped(graphics, Component.translatable(phase.equals("GENERATING") || phase.equals("READY") ? "saodg.ui.mission_preparing" : "saodg.ui.mission_returning"), x + 12, y + 88, panelWidth - 24, 4, 0xDCEAF0);
            if (phase.equals("GENERATING")) {
                int progress = run().getInt("generation_progress");
                wrapped(graphics, Component.translatable("saodg.ui.generation_progress", Component.translatable("saodg.ui.generation." + run().getString("generation_stage")), progress), x + 12, y + 140, panelWidth - 24, 2, 0x8DD9F2);
                graphics.fill(x + 12, y + 169, x + panelWidth - 12, y + 175, 0xFF293746);
                graphics.fill(x + 12, y + 169, x + 12 + (panelWidth - 24) * Math.max(0, Math.min(100, progress)) / 100, y + 175, 0xFF58BCD4);
            }
            return;
        }
        if (phase.equals("SETTLING")) {
            UiText.line(graphics, font, Component.translatable("saodg.notice.title.complete"), x + 12, y + 65, panelWidth - 24, 0xF1D58B);
            wrapped(graphics, Component.translatable("saodg.ui.mission_settling"), x + 12, y + 88, panelWidth - 24, 4, 0xDCEAF0); return;
        }
        if (room.isEmpty()) { wrapped(graphics, Component.translatable(run().getBoolean("read_only") ? "saodg.ui.spectating" : "saodg.ui.room_unavailable"), x + 12, y + 65, panelWidth - 24, 3, 0xDCEAF0); return; }
        UiText.line(graphics, font, Component.translatable("saodg.ui.room_heading", room.getInt("id") + 1, Component.translatable("saodg.room.kind." + room.getString("kind").toLowerCase(Locale.ROOT))), x + 12, y + 60, panelWidth - 24, 0x8DD9F2);
        wrapped(graphics, objective(room), x + 12, y + 80, panelWidth - 24, 2, 0xDCEAF0);
        UiText.line(graphics, font, Component.translatable("saodg.ui.room_secrets", room.getInt("secrets_found"), room.getInt("secrets_total")), x + 12, y + 102, panelWidth - 24, 0xEED490);
        if (room.contains("puzzle")) {
            if (room.getString("puzzle").equals("math")) {
                wrapped(graphics, Component.translatable("saodg.math.panel", room.getInt("progress"), room.getInt("math_bonuses")), x + 12, y + 122, panelWidth - 24, 5, 0xDCEAF0);
                return;
            }
            int width = Math.max(80, panelWidth / 2 - 24);
            Component status = room.getString("puzzle").equals("circuit") && room.getBoolean("puzzle_completed") ? objective(room)
                    : room.getBoolean("puzzle_failed") ? Component.translatable("saodg.puzzle.short_failed") : switch (room.getString("puzzle")) {
                case "light" -> Component.translatable(room.getBoolean("puzzle_completed") ? "saodg.ui.light_connected" : "saodg.ui.light_adjust");
                case "balance" -> Component.translatable(room.getBoolean("puzzle_completed") ? "saodg.puzzle.completed" : "saodg.ui.balance_adjust");
                case "flow" -> Component.translatable("saodg.ui.flow_matched", room.getInt("progress"));
                case "circuit" -> Component.translatable("saodg.ui.circuit_connected", room.getInt("progress"));
                default -> Component.translatable("saodg.ui.puzzle_progress", room.getInt("progress"));
            };
            UiText.line(graphics, font, status, x + 12, y + 116, width, 0xDCEAF0);
            UiText.line(graphics, font, Component.translatable("saodg.ui.puzzle_failures", room.getBoolean("failure_recorded") ? 1 : 0), x + 12, y + 136, panelWidth - 24, 0xEFB978);
            if (room.getString("puzzle").equals("seals")) {
                wrapped(graphics, room.getBoolean("solo") ? Component.translatable("saodg.ui.puzzle_solo")
                        : Component.translatable("saodg.ui.puzzle_actors", room.getInt("actors"), room.getInt("required_actors")), x + 12, y + 157, width, 2, 0xDCEAF0);
                if (!room.getBoolean("solo")) { UiText.line(graphics, font, Component.translatable("saodg.ui.puzzle_window", String.format(Locale.ROOT, "%.1f", room.getLong("window") / 20.0)), x + 12, y + 186, panelWidth - 24, 0x8BE3AF); }
            }
            if (room.getString("puzzle").equals("circuit")) {
                int[] contacts = room.getIntArray("controls");
                String[] labels = {"km1", "kmy", "kmd"};
                for (int i = 0; i < Math.min(3, contacts.length); i++) {
                    UiText.line(graphics, font, Component.translatable("saodg.ui.contactor_contact",
                            Component.translatable("saodg.focus.circuit." + labels[i]),
                            Component.translatable(contacts[i] == 1 ? "saodg.puzzle.contactor_closed" : "saodg.puzzle.contactor_open")),
                            x + 12, y + 154 + i * 12, width, contacts[i] == 1 ? 0x8BE3AF : 0xDCEAF0);
                }
                wrapped(graphics, Component.translatable("saodg.ui.contactor_help"), x + 12, y + 192, width, 2, 0x93ACBD);
                if (room.getLong("window") > 0) { UiText.line(graphics, font, Component.translatable("saodg.ui.contactor_wait", String.format(Locale.ROOT, "%.1f", room.getLong("window") / 20.0)), x + 12, y + 218, width, 0xEED490); }
            } else wrapped(graphics, Component.translatable("saodg.ui.puzzle_in_world"), x + 12, y + 212, width, 3, 0x93ACBD);
            if (room.getString("puzzle").equals("light")) { drawLightBoard(graphics, room, x + panelWidth / 2 + 10, y + 107, Math.max(7, Math.min(20, (panelWidth / 2 - 24) / 7))); }
            else if (room.getString("puzzle").equals("circuit")) { drawWiringBoard(graphics, room, x + panelWidth / 2 + 8, y + 110, panelWidth / 2 - 20); }
            else if (java.util.Set.of("balance", "flow").contains(room.getString("puzzle"))) {
                int bx = x + panelWidth / 2 + 10, w = panelWidth / 2 - 22;
                wrapped(graphics, Component.translatable("saodg.ui." + room.getString("puzzle") + "_controls", java.util.Arrays.toString(room.getIntArray("controls"))), bx, y + 115, w, 3, 0xDCEAF0);
                wrapped(graphics, Component.translatable("saodg.ui.puzzle_values", java.util.Arrays.toString(room.getIntArray("values")), java.util.Arrays.toString(room.getIntArray("targets"))), bx, y + 160, w, 4, 0xEED490);
            }
            else {
                for (int control = 0; control < 3; control++) {
                    int index = control; boolean active = java.util.Arrays.stream(room.getIntArray("active")).anyMatch(value -> value == index);
                    int bx = x + panelWidth / 2 + 12 + control * 44;
                    graphics.fill(bx, y + 119, bx + 34, y + 153, active ? 0xFF57B67D : control == 0 ? 0xFF9F4C50 : control == 1 ? 0xFF346F53 : 0xFF426CA0);
                    graphics.drawCenteredString(font, Integer.toString(control + 1), bx + 17, y + 131, 0xFFFFFF);
                }
                String owned = java.util.Arrays.stream(room.getIntArray("owned")).mapToObj(value -> Integer.toString(value + 1)).collect(java.util.stream.Collectors.joining(" / "));
                if (!owned.isEmpty()) { wrapped(graphics, Component.translatable("saodg.ui.puzzle_owned", owned), x + panelWidth / 2 + 12, y + 166, panelWidth / 2 - 24, 2, 0x8BE3AF); }
            }
        } else {
            boolean nativeBoss = room.getString("boss_phase").equals("NATIVE");
            if (room.contains("boss_phase") && !nativeBoss) { UiText.line(graphics, font, Component.translatable("saodg.ui.boss_mechanism", room.getInt("boss_seals"), room.getInt("guards")), x + 12, y + 122, panelWidth - 24, 0xEED490); }
            String hint = room.contains("boss_phase") ? nativeBoss ? "saodg.ui.boss_native_hint" : "saodg.ui.boss_seals_hint"
                    : room.getString("kind").equals("OUTPOST") ? room.getBoolean("completed") ? "saodg.ui.blood_exit_hint" : "saodg.ui.blood_wave_hint"
                    : room.getString("kind").equals("SAFE") ? "saodg.ui.safe_room_hint" : "saodg.ui.combat_room_hint";
            wrapped(graphics, Component.translatable(hint), x + 12, y + 164, panelWidth - 24, 4, 0x93ACBD);
        }
    }
    private void drawWiringBoard(GuiGraphics graphics, CompoundTag room, int x, int y, int width) {
        int[] controls = room.getIntArray("controls");
        if (controls.length != 3 || java.util.Arrays.stream(controls).anyMatch(v -> v < 0 || v > 3)) { return; }
        int gap = Math.max(24, Math.min(42, (width - 24) / 2));
        // Top U1/V1/W1; bottom W2/U2/V2 follows the physical terminal board.
        int[][] points = {{x + 12, y + 16}, {x + 12 + gap, y + 16}, {x + 12 + 2 * gap, y + 16},
                {x + 12 + gap, y + 70}, {x + 12 + 2 * gap, y + 70}, {x + 12, y + 70}, {x + 12 + gap, y + 100}};
        graphics.fill(x, y, x + width, y + 137, 0xB8051018);
        for (var bridge : cn.saodg.domain.puzzle.DeltaStarWiring.contactorBridges(java.util.Arrays.stream(controls).boxed().toList())) {
            var from = points[bridge.from().ordinal()]; var to = points[bridge.to().ordinal()];
            drawLine(graphics, from[0], from[1], to[0], to[1], room.getBoolean("puzzle_failed") ? 0xFFE35247 : (room.getBoolean("motor_started") ? room.getBoolean("circuit_bonus_completed") : room.getBoolean("puzzle_completed")) ? 0xFF65DEA0 : 0xFFE6BA4C);
        }
        UiText.line(graphics, font, Component.translatable(room.getString("motor_status").replace("saodg.puzzle.", "saodg.ui.")), x + 4, y + 126, width - 8, 0xFFE6BA4C);
        for (var terminal : cn.saodg.domain.puzzle.DeltaStarWiring.Terminal.values()) {
            var p = points[terminal.ordinal()]; graphics.fill(p[0] - 3, p[1] - 3, p[0] + 4, p[1] + 4, 0xFF91B7C8);
            graphics.drawCenteredString(font, terminal.name(), p[0], p[1] + 7, 0xFFFFFF);
        }
    }
    private void drawLightBoard(GuiGraphics graphics, CompoundTag room, int bx, int by, int cell) {
        int[] mirrors = room.getIntArray("mirrors"); if (mirrors.length != 3 || java.util.Arrays.stream(mirrors).anyMatch(value -> value < 0 || value > 1)) { return; }
        var trace = cn.saodg.domain.puzzle.PuzzleProgress.beamTrace(mirrors);
        graphics.fill(bx, by, bx + cell * 7, by + cell * 7, 0xB8051018);
        for (int i = 1; i < trace.points().size(); i++) {
            var from = trace.points().get(i - 1); var to = trace.points().get(i);
            drawLine(graphics, bx + (int) ((from.x() + 2.5) * cell), by + (int) ((from.z() + 2.5) * cell),
                    bx + (int) ((to.x() + 2.5) * cell), by + (int) ((to.z() + 2.5) * cell), trace.connected() ? 0xFF65DEA0 : 0xFF65BFE0);
        }
        int[][] nodes = {{0, 2}, {0, 0}, {2, 0}, {-1, 2}, {2, 2}};
        for (int i = 0; i < nodes.length; i++) {
            int px = bx + (int) ((nodes[i][0] + 2.5) * cell), py = by + (int) ((nodes[i][1] + 2.5) * cell);
            int color = i == 3 ? 0xFF69B6E8 : i == 4 ? 0xFFE6BA4C : mirrors[i] == 0 ? 0xFFE9EEEE : 0xFF384351;
            graphics.fill(px - 7, py - 7, px + 8, py + 8, color);
            if (i < 3) { graphics.drawCenteredString(font, Integer.toString(i + 1), px, py - 4, mirrors[i] == 0 ? 0x17232A : 0xFFFFFF); }
        }
    }
    private static void drawLine(GuiGraphics graphics, int x0, int y0, int x1, int y1, int color) {
        int steps = Math.min(512, Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)));
        for (int i = 0; i <= steps; i++) {
            double t = steps == 0 ? 0 : i / (double) steps;
            int px = x0 + (int) Math.round((x1 - x0) * t), py = y0 + (int) Math.round((y1 - y0) * t);
            graphics.fill(px, py, px + 2, py + 2, color);
        }
    }
    private RewardPanelLayout rewardLayout() { return new RewardPanelLayout(panelWidth, panelHeight); }
    private void changeRewardChoice(int direction) {
        var values = selectedOffer().getList("choices", Tag.TAG_COMPOUND);
        if (values.isEmpty() || !selectedOffer().getString("selected").isEmpty()) { return; }
        int current = 0;
        for (int i = 0; i < values.size(); i++) { if (values.getCompound(i).getString("id").equals(choice)) { current = i; break; } }
        choice = values.getCompound(Math.floorMod(current + direction, values.size())).getString("id"); rewardScroll = 0; rebuild();
    }
    private void rewardButtons() {
        var layout = rewardLayout(); int left = x + 10, right = x + layout.detailX(), listWidth = layout.listWidth();
        ListTag offers = offers(); int size = layout.pageSize(); page = Math.max(0, Math.min(page, Math.max(0, (offers.size() - 1) / size)));
        int start = page * size;
        if (selectedOffer().isEmpty() && !offers.isEmpty()) {
            int current = DungeonMenuContext.currentOfferIndex(root()); int index = current >= 0 ? current : start;
            offer = ClientState.uuid(offers.getCompound(index), "id"); choice = ""; rewardScroll = 0;
            page = index / size; start = page * size;
        }
        for (int i = start; i < Math.min(start + size, offers.size()); i++) {
            CompoundTag item = offers.getCompound(i); UUID id = ClientState.uuid(item, "id");
            var select = addRenderableWidget(Button.builder(Component.translatable("saodg.reward.kind." + item.getString("kind").toLowerCase(Locale.ROOT)), ignored -> {
                offer = id; choice = item.getString("selected"); rewardScroll = 0; rebuild();
            }).bounds(left, y + 68 + (i - start) * 25, listWidth, 21).build());
            select.active = !id.equals(offer);
        }
        var previous = button("saodg.ui.previous", left, y + layout.pagingY(), (listWidth - 4) / 2, () -> { page--; rebuild(); }); previous.active = page > 0;
        var next = button("saodg.ui.next", left + (listWidth + 4) / 2, y + layout.pagingY(), (listWidth - 4) / 2, () -> { page++; rebuild(); }); next.active = start + size < offers.size();
        var returns = button("saodg.ui.return_items", left, y + layout.utilityY(), listWidth, () -> {
            if (minecraft != null && minecraft.player != null) { minecraft.player.connection.sendCommand("saodg itemreturns retry"); }
        }); returns.active = root().getInt("pending_item_returns") > 0 && root().getBoolean("item_returns_available");
        if (root().getInt("pending_native_xp") > 0) {
            var status = button("saodg.ui.native_xp_status", right, y + layout.utilityY(), layout.detailWidth(), () -> {
                if (minecraft != null && minecraft.player != null) { minecraft.player.connection.sendCommand("saodg exp"); onClose(); }
            });
            String reason = root().getString("native_xp_status");
            status.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable(reason.isEmpty() ? "saodg.native_xp.unavailable" : reason)));
        }
        if (run().getString("phase").equals("SETTLING")) {
            mutationButton(confirmLeave ? "saodg.ui.confirm_leave" : "saodg.ui.leave", left, y + layout.actionY(), listWidth, this::requestLeave);
        }
        CompoundTag selected = selectedOffer(); ListTag choices = selected.getList("choices", Tag.TAG_COMPOUND);
        if (selected.isEmpty()) {
            if (!root().getList("results", Tag.TAG_COMPOUND).isEmpty()) {
                button("saodg.ui.view_battle_report", right, y + layout.actionY(), layout.detailWidth(), () -> {
                    int current = DungeonMenuContext.currentResultIndex(root());
                    resultId = current >= 0 ? ClientState.uuid(run(), "id") : ClientState.EMPTY;
                    tab = Tab.RESULTS; page = 0; resultScroll = 0; rebuild();
                });
            }
            return;
        }
        if (chosenPayload().isEmpty()) { choice = selected.getString("selected"); if (choice.isEmpty() && !choices.isEmpty()) { choice = choices.getCompound(0).getString("id"); } }
        if (!choices.isEmpty()) {
            var back = button("saodg.ui.previous", right, y + 95, 40, () -> changeRewardChoice(-1));
            var forward = button("saodg.ui.next", right + layout.detailWidth() - 40, y + 95, 40, () -> changeRewardChoice(1));
            back.active = forward.active = choices.size() > 1 && selected.getString("selected").isEmpty();
        }
        var claim = mutationButton("saodg.ui.confirm_claim", right, y + layout.actionY(), layout.detailWidth(), () -> {
            CompoundTag current = selectedOffer(); ClientState.action(ClientAction.Kind.CLAIM, ClientState.uuid(current, "id"), current.getLong("revision"), choice);
        });
        claim.active = !selected.isEmpty() && !chosenPayload().isEmpty() && !chosenPayload().getBoolean("requires_command_preview") && !selected.getString("state").equals("QUARANTINED");
    }
    private CompoundTag chosenPayload() {
        for (Tag value : selectedOffer().getList("choices", Tag.TAG_COMPOUND)) {
            CompoundTag current = (CompoundTag) value; if (current.getString("id").equals(choice)) { return current; }
        }
        return new CompoundTag();
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        pointerX = mouseX; pointerY = mouseY; overflowText = null;
        renderBackground(graphics); graphics.fill(x, y, x + panelWidth, y + panelHeight, 0xEE111B29);
        graphics.renderOutline(x, y, panelWidth, panelHeight, 0xFF4D8CAB);
        if (panelWidth >= 300) {
            graphics.drawCenteredString(font, title, x + panelWidth / 2, y + 9, 0xEAF8FF);
            graphics.drawString(font, clientVersion, x + 10, y + 9, 0x93ACBD);
        } else { UiText.line(graphics, font, title, x + 10, y + 9, panelWidth - 20, 0xEAF8FF); }
        switch (tab) {
            case GUIDE -> renderGuide(graphics);
            case LOBBY -> renderLobby(graphics);
            case MAP -> renderMapTab(graphics);
            case ROOM -> renderRoom(graphics);
            case REWARDS -> renderRewards(graphics, mouseX, mouseY);
            case RESULTS -> renderResults(graphics);
        }
        String notice = root().getString("notice");
        if (ClientState.waiting() && tab != Tab.LOBBY) { notice = ClientState.timedOut() ? "saodg.ui.action_timeout" : "saodg.ui.action_pending"; }
        if (!notice.isEmpty() && tab != Tab.LOBBY && tab != Tab.GUIDE && (tab != Tab.MAP || !root().contains("run"))) { wrapped(graphics, Component.translatable(notice), x + 10, y + panelHeight - 78, panelWidth - 20, 2, 0xFFD18A); }
        super.render(graphics, mouseX, mouseY, partialTick);
        if (overflowText != null) { graphics.renderTooltip(font, font.split(overflowText, Math.max(80, Math.min(360, width - 24))), mouseX, mouseY); }
    }
    private boolean selfReady() {
        if (minecraft == null || minecraft.player == null) { return false; }
        return lobby().getList("members", Tag.TAG_COMPOUND).stream().map(value -> (CompoundTag) value)
                .anyMatch(member -> ClientState.uuid(member, "id").equals(minecraft.player.getUUID()) && member.getBoolean("ready"));
    }
    private String startBlocker() {
        if (!root().getString("entry_blocker").isEmpty()) { return root().getString("entry_blocker"); }
        if (!root().getBoolean("development_enabled")) { return "saodg.ui.development_disabled"; }
        if (!lobby().getBoolean("owner")) { return "saodg.ui.owner_only"; }
        if (!lobby().getBoolean("content_current")) { return "saodg.ui.content_changed_guide"; }
        if (!lobby().getBoolean("progression_ready")) { return "saodg.progression.team_locked"; }
        return lobby().getBoolean("all_ready") ? "" : "saodg.party.waiting_ready";
    }
    private void renderLobby(GuiGraphics graphics) {
        Component feedback = null; int color = 0xFFD18A;
        if (ClientState.waiting()) {
            feedback = Component.translatable(ClientState.timedOut() ? "saodg.ui.action_timeout"
                    : ClientState.pendingKind().equals("START") ? "saodg.ui.start_pending_help" : "saodg.ui.action_pending");
        } else if (!root().getString("notice").isEmpty()) { feedback = Component.translatable(root().getString("notice")); }
        else if (root().contains("lobby")) {
            String blocker = startBlocker();
            feedback = Component.translatable(blocker.isEmpty() ? "saodg.ui.start_available" : blocker);
            color = blocker.isEmpty() ? 0x8BE3AF : 0xFFD18A;
        }
        if (feedback != null) {
            graphics.fill(x + 8, y + panelHeight - 108, x + panelWidth - 8, y + panelHeight - 80, 0xDD08121D);
            wrapped(graphics, feedback, x + 12, y + panelHeight - 104, panelWidth - 24, 2, color);
        }
        if (!root().contains("run") && !root().contains("lobby")) {
            wrapped(graphics, Component.translatable("saodg.ui.introduction"), x + 12, y + 60, panelWidth - 24, 3, 0xDCEAF0);
            boolean invited = root().contains("invitation");
            wrapped(graphics, invited ? Component.translatable("saodg.party.invitation", root().getCompound("invitation").getString("owner"))
                    : Component.translatable("saodg.party.join_help"), x + 12, y + 126, panelWidth - 24,
                    Math.max(1, (panelHeight - 238) / 11), 0xEFB978); return;
        }
        if (root().contains("lobby")) {
            ListTag members = lobby().getList("members", Tag.TAG_COMPOUND);
            int leftWidth = panelWidth / 2 - 24;
            wrapped(graphics, Component.translatable("saodg.ui.lobby_members", members.size(), lobbyMaximum()), x + 12, y + 86, leftWidth, 1, 0x93ACBD);
            memberScroll = Math.max(0, Math.min(memberScroll, Math.max(0, members.size() - lobbyRows())));
            for (int i = 0; i < lobbyRows() && memberScroll + i < members.size(); i++) {
                CompoundTag member = members.getCompound(memberScroll + i); int row = y + 100 + i * 23;
                boolean removable = lobby().getBoolean("owner") && minecraft != null && minecraft.player != null
                        && !ClientState.uuid(member, "id").equals(minecraft.player.getUUID());
                int textWidth = leftWidth - (removable ? 26 : 0);
                wrapped(graphics, member.getBoolean("owner") ? Component.translatable("saodg.party.leader", member.getString("name"))
                        : Component.literal(member.getString("name")), x + 12, row, textWidth, 1, 0xDCEAF0);
                String status = !member.getBoolean("online") ? "saodg.ui.member.offline" : !member.getString("admission").isEmpty()
                        ? member.getString("admission") : member.getBoolean("ready") ? "saodg.ui.ready_yes" : "saodg.ui.ready_no";
                wrapped(graphics, Component.translatable(status), x + 12, row + 11, textWidth, 1, member.getBoolean("ready") && member.getBoolean("online") ? 0x8BE3AF : 0xEFB978);
            }
            if (members.size() > lobbyRows()) {
                wrapped(graphics, Component.translatable("saodg.ui.roster_scroll", memberScroll + 1, Math.min(memberScroll + lobbyRows(), members.size()), members.size()),
                        x + 12, y + panelHeight - 74, leftWidth, 1, 0x93ACBD);
            }
            if (members.size() <= lobbyRows()) {
                wrapped(graphics, Component.translatable("saodg.ui.lobby_expires", ClientState.time(root().getLong("lobby_remaining"))), x + 12, y + panelHeight - 74, leftWidth, 1, 0x93ACBD);
            }
            if (!lobby().getBoolean("owner")) {
                wrapped(graphics, Component.translatable("saodg.ui.selected_difficulty", Component.translatable("saodg.difficulty." + lobby().getString("difficulty"))), x + 12, y + 62, panelWidth - 24, 1, 0x8DD9F2);
            }
            if (lobby().getBoolean("owner")) {
                wrapped(graphics, Component.translatable("saodg.ui.invite_candidates"), x + panelWidth / 2, y + 86, panelWidth / 2 - 12, 1, 0x93ACBD);
                if (root().getList("nearby", Tag.TAG_COMPOUND).isEmpty()) {
                    wrapped(graphics, Component.translatable("saodg.ui.invite_empty"), x + panelWidth / 2, y + 100, panelWidth / 2 - 12, 3, 0x93ACBD);
                } else if (invitePages() > 1) {
                    graphics.drawCenteredString(font, Component.translatable("saodg.ui.invite_page", invitePage + 1, invitePages()),
                            x + panelWidth * 3 / 4 - 6, y + panelHeight - 68, 0x93ACBD);
                }
            }
        } else {
            UiText.line(graphics, font, Component.translatable("saodg.ui.phase." + run().getString("phase").toLowerCase(Locale.ROOT)), x + 12, y + 65, panelWidth - 24, 0x8DD9F2);
            UiText.line(graphics, font, Component.translatable("saodg.ui.progress", run().getInt("completed"), run().getInt("total"), ClientState.time(run().getLong("elapsed"))), x + 12, y + 88, panelWidth - 24, 0xDCEAF0);
            wrapped(graphics, Component.translatable(run().getBoolean("read_only") ? "saodg.ui.spectating" : "saodg.ui.boss_warning"), x + 12, y + 120, panelWidth - 24, 3, 0xEFB978);
            if (!run().getBoolean("read_only")) { drawParticipation(graphics, run().getCompound("participation"), x + 12, y + 170, panelWidth - 24); }
        }
    }
    private void renderMapTab(GuiGraphics graphics) {
        if (!root().contains("run")) { UiText.line(graphics, font, Component.translatable("saodg.ui.no_run"), x + 12, y + 65, panelWidth - 24, 0xDCEAF0); return; }
        var layout = new MapPanelLayout(panelWidth, panelHeight);
        drawMap(graphics, run(), x + 16, y + layout.mapTop(), layout.cellSize());
        int tx = x + layout.memberX(), ty = y + layout.mapTop();
        UiText.line(graphics, font, Component.literal(ClientState.time(run().getLong("elapsed")) + " / " + ClientState.time(run().getLong("limit"))), tx, ty, layout.memberWidth(), 0xDCEAF0);
        wrapped(graphics, Component.translatable("saodg.ui.route_keys_secrets", run().getInt("route_keys"), run().getInt("keys"), run().getInt("secrets")), tx, ty + 18, layout.memberWidth(), 2, 0xF4D483);
        ListTag team = run().getList("team", Tag.TAG_COMPOUND);
        mapMemberScroll = layout.clampScroll(mapMemberScroll, team.size());
        Component heading = team.size() > layout.memberRows()
                ? Component.translatable("saodg.ui.map_members_scroll", mapMemberScroll + 1, Math.min(team.size(), mapMemberScroll + layout.memberRows()), team.size())
                : Component.translatable("saodg.ui.map_members", team.size());
        UiText.line(graphics, font, heading, tx, y + 105, layout.memberWidth(), 0x93ACBD);
        graphics.enableScissor(tx, y + layout.memberTop(), tx + layout.memberWidth(), y + layout.memberBottom());
        for (int row = 0; row < layout.memberRows() && row + mapMemberScroll < team.size(); row++) {
            CompoundTag member = team.getCompound(row + mapMemberScroll);
            var state = PartyMemberView.read(member);
            var status = Component.translatable("saodg.ui.member." + state.status());
            if (state.healthKnown()) { status.append(" " + state.healthText()); }
            wrapped(graphics, Component.translatable("saodg.ui.member", member.getString("name"), status), tx, y + layout.memberTop() + row * 25,
                    layout.memberWidth(), 2, state.color());
        }
        graphics.disableScissor();
        String notice = root().getString("notice");
        String legend = !notice.isEmpty() ? notice : run().getBoolean("read_only") ? "saodg.ui.spectating"
                : run().getBoolean("boss_arena") ? "saodg.ui.map_boss_arena" : "saodg.ui.map_visibility";
        wrapped(graphics, Component.translatable(legend), x + 12, y + layout.legendTop(), panelWidth - 24, 2, notice.isEmpty() ? 0x93ACBD : 0xFFD18A);
    }
    public static void drawMap(GuiGraphics graphics, CompoundTag run, int x, int y, int size) {
        graphics.fill(x - 2, y - 2, x + size * 6 + 2, y + size * 6 + 2, 0xAA050A10);
        var roomShapes = new java.util.HashMap<Integer, cn.saodg.client.map.RoomMapGeometry>();
        for (Tag value : run.getList("rooms", Tag.TAG_COMPOUND)) {
            CompoundTag room = (CompoundTag) value;
            int color = room.getBoolean("failed") ? 0xFFB94D41 : room.getBoolean("completed") ? 0xFF4C9C72 : switch (room.getString("kind")) {
                case "UNKNOWN" -> 0xFF242C35;
                case "BOSS" -> 0xFFC14C55; case "PUZZLE" -> 0xFF8865B4; case "SAFE", "ENTRANCE" -> 0xFF508EAE;
                case "OUTPOST", "ELITE" -> 0xFFB48D48; default -> 0xFF63727D;
            };
            var cells = new java.util.HashSet<cn.saodg.domain.layout.Cell>();
            for (Tag c : room.getList("cells", Tag.TAG_COMPOUND)) {
                CompoundTag cell = (CompoundTag) c; int cx = cell.getInt("x"), cz = cell.getInt("z");
                if (cx < 0 || cz < 0 || cx >= 6 || cz >= 6) { continue; }
                cells.add(new cn.saodg.domain.layout.Cell(cx, cz));
            }
            if (!cells.isEmpty()) {
                var shape = cn.saodg.client.map.RoomMapGeometry.of(cells, size);
                roomShapes.put(room.getInt("id"), shape);
                for (var rect : shape.fills()) { graphics.fill(x + rect.x0(), y + rect.y0(), x + rect.x1(), y + rect.y1(), color); }
                if (room.getString("kind").equals("UNKNOWN")) {
                    for (var rect : shape.borders()) { graphics.fill(x + rect.x0(), y + rect.y0(), x + rect.x1(), y + rect.y1(), 0xFF65717C); }
                }
                if (room.getBoolean("main_route")) {
                    for (var rect : shape.borders()) { graphics.fill(x + rect.x0(), y + rect.y0(), x + rect.x1(), y + rect.y1(), 0xFFFF8A3D); }
                }
                if (room.getInt("id") == run.getInt("current_room")) {
                    for (var rect : shape.borders()) { graphics.fill(x + rect.x0(), y + rect.y0(), x + rect.x1(), y + rect.y1(), 0xFFF2E6AF); }
                }
            }
        }
        if (size >= 10) {
            var mapFont = net.minecraft.client.Minecraft.getInstance().font;
            for (Tag value : run.getList("rooms", Tag.TAG_COMPOUND)) {
                var room = (CompoundTag) value; var shape = roomShapes.get(room.getInt("id")); if (shape == null) { continue; }
                if (size < 18 && !room.getString("kind").equals("UNKNOWN")) { continue; }
                var cell = shape.label(); String label = room.getString("kind").equals("UNKNOWN") ? "?" : Integer.toString(room.getInt("id") + 1);
                graphics.drawString(mapFont, label, x + cell.x() * size + (size - mapFont.width(label)) / 2, y + cell.z() * size + (size - 8) / 2, 0xFFFFFF);
            }
        }
        for (Tag value : run.getList("links", Tag.TAG_COMPOUND)) {
            CompoundTag link = (CompoundTag) value;
            int px = x + (int) ((link.getInt("x") + .5) * size / mapStride(run)), pz = y + (int) ((link.getInt("z") + .5) * size / mapStride(run));
            if (px < x || pz < y || px > x + 6 * size || pz > y + 6 * size) { continue; }
            int color = link.getBoolean("main_route") ? 0xFFFF8A3D : !link.getBoolean("known") ? 0xFF65717C : link.getBoolean("locked") ? 0xFFE39F64 : 0xFFC8DAE4;
            if (link.getBoolean("east_west")) { graphics.fill(px - 1, pz - 2, px + 2, pz + 3, color); }
            else { graphics.fill(px - 2, pz - 1, px + 3, pz + 2, color); }
            if (link.getBoolean("known") && link.getBoolean("locked")) { graphics.fill(px, pz, px + 1, pz + 1, 0xFFFF4E4E); }
        }
        for (Tag value : run.getList("team", Tag.TAG_COMPOUND)) {
            CompoundTag member = (CompoundTag) value;
            if (!member.getBoolean("online") || member.getBoolean("eliminated") || !member.contains("cell_x")) { continue; }
            int cx = member.getInt("cell_x"), cz = member.getInt("cell_z");
            if (cx < 0 || cz < 0 || cx > 5 || cz > 5) { continue; }
            double mapX = member.contains("map_x") ? member.getFloat("map_x") : cx * mapStride(run) + 24;
            double mapZ = member.contains("map_z") ? member.getFloat("map_z") : cz * mapStride(run) + 24;
            if (!Double.isFinite(mapX) || !Double.isFinite(mapZ) || mapX < 0 || mapZ < 0 || mapX >= 6 * mapStride(run) || mapZ >= 6 * mapStride(run)) { continue; }
            int px = x + (int) (mapX * size / mapStride(run)), pz = y + (int) (mapZ * size / mapStride(run));
            int color = member.getBoolean("self") ? 0xFFFFE28B : 0xFFA0E9F0;
            graphics.fill(px - 1, pz - 1, px + 2, pz + 2, 0xFF111820);
            graphics.fill(px, pz, px + 1, pz + 1, color);
            double yaw = Math.toRadians(member.getFloat("yaw"));
            for (int step = 1; step <= 3; step++) {
                int dx = (int) Math.round(-Math.sin(yaw) * step), dz = (int) Math.round(Math.cos(yaw) * step);
                graphics.fill(px + dx, pz + dz, px + dx + 1, pz + dz + 1, color);
            }
        }
    }
    private void renderRewards(GuiGraphics graphics, int mouseX, int mouseY) {
        var layout = rewardLayout(); int right = x + layout.detailX();
        CompoundTag selected = selectedOffer();
        if (selected.isEmpty()) {
            wrapped(graphics, Component.translatable(run().getString("phase").equals("SETTLING") ? "saodg.ui.reward_empty_run" : "saodg.reward.none"), x + 12, y + 62, panelWidth - 24, 3, 0xDCEAF0);
            if (root().getInt("pending_native_xp") > 0) {
                wrapped(graphics, Component.translatable("saodg.native_xp.pending_count", root().getInt("pending_native_xp")), right, y + 102, layout.detailWidth(), 2, 0x8DD9F2);
                wrapped(graphics, Component.translatable(root().getString("native_xp_status")), right, y + 130, layout.detailWidth(), Math.max(1, (layout.utilityY() - 140) / 11), 0xFFD18A);
            }
            return;
        }
        UiText.line(graphics, font, Component.translatable("saodg.reward.state." + selected.getString("state").toLowerCase(Locale.ROOT)), right, y + 64, layout.detailWidth(), 0xA6D6E7);
        UiText.line(graphics, font, Component.translatable("saodg.reward.choice." + choice), right, y + 79, layout.detailWidth(), 0xF4D483);
        CompoundTag payload = chosenPayload(); if (payload.isEmpty()) { return; }
        ListTag items = payload.getList("items", Tag.TAG_COMPOUND);
        int totalHeight = 24 + items.size() * 20 + (payload.getBoolean("requires_command_preview") ? 36 : 0);
        rewardScroll = Math.max(0, Math.min(rewardScroll, Math.max(0, totalHeight - (layout.detailBottom() - layout.detailTop()))));
        graphics.enableScissor(right, y + layout.detailTop(), right + layout.detailWidth(), y + layout.detailBottom());
        int iy = y + layout.detailTop() - rewardScroll;
        UiText.line(graphics, font, Component.translatable("saodg.ui.reward_cost", payload.getLong("xp"), payload.getLong("kol")), right, iy, layout.detailWidth(), 0xF4D483);
        for (int i = 0; i < items.size(); i++) {
            CompoundTag item = items.getCompound(i); int rowY = iy + 24 + i * 20;
            var label = rewardItemName(item).copy().append(" ×" + item.getInt("count") + (item.getBoolean("bound") ? " · " + Component.translatable("saodg.ui.bound_reward").getString() : ""));
            UiText.line(graphics, font, label, right, rowY, layout.detailWidth(), 0xDCEAF0);
        }
        if (payload.getBoolean("requires_command_preview")) { wrapped(graphics, Component.translatable("saodg.ui.use_command_preview"), right, iy + 24 + items.size() * 20, layout.detailWidth(), 3, 0xEFB978); }
        graphics.disableScissor();
        for (int i = 0; i < items.size(); i++) {
            int rowY = iy + 24 + i * 20;
            if (mouseX >= right && mouseX < right + layout.detailWidth() && mouseY >= Math.max(y + layout.detailTop(), rowY) && mouseY < Math.min(y + layout.detailBottom(), rowY + 16)) {
                var item = items.getCompound(i); graphics.renderComponentTooltip(font, java.util.List.of(rewardItemName(item).copy().append(" ×" + item.getInt("count"))), mouseX, mouseY);
            }
        }
    }
    private static Component rewardItemName(CompoundTag item) {
        var id = net.minecraft.resources.ResourceLocation.tryParse(item.getString("item"));
        if (id != null && net.minecraftforge.registries.ForgeRegistries.ITEMS.containsKey(id)) {
            return net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(id).getDescription();
        }
        return Component.literal(item.getString("item"));
    }
    private CompoundTag selectedResult() {
        var results = root().getList("results", Tag.TAG_COMPOUND);
        if (results.isEmpty()) { page = 0; resultId = ClientState.EMPTY; resultScroll = 0; return new CompoundTag(); }
        for (int i = 0; i < results.size(); i++) {
            if (!resultId.equals(ClientState.EMPTY) && ClientState.uuid(results.getCompound(i), "id").equals(resultId)) {
                page = i; return results.getCompound(i);
            }
        }
        page = Math.max(0, Math.min(page, results.size() - 1)); resultScroll = 0;
        var selected = results.getCompound(page); resultId = ClientState.uuid(selected, "id"); return selected;
    }
    private void changeResult(int direction) {
        page += direction; resultId = ClientState.EMPTY; resultScroll = 0; rebuild();
    }
    private void resultButtons() {
        selectedResult(); int count = root().getList("results", Tag.TAG_COMPOUND).size();
        int pagingWidth = Math.min(60, Math.max(0, panelWidth - 102) / 2);
        if (pagingWidth >= 8) {
            var previous = button(pagingWidth < 45 ? "saodg.ui.page_back" : "saodg.ui.previous", x + 10, y + panelHeight - 26, pagingWidth, () -> changeResult(-1)); previous.active = page > 0;
            var next = button(pagingWidth < 45 ? "saodg.ui.page_forward" : "saodg.ui.next", x + 14 + pagingWidth, y + panelHeight - 26, pagingWidth, () -> changeResult(1)); next.active = page + 1 < count;
            previous.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("saodg.ui.previous")));
            next.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("saodg.ui.next")));
        }
        UUID viewedRun = ClientState.uuid(selectedResult(), "id");
        boolean hasOffers = offers().stream().map(value -> (CompoundTag) value).anyMatch(value -> ClientState.uuid(value, "run").equals(viewedRun));
        boolean canReturn = run().getString("phase").equals("SETTLING") && !run().getBoolean("read_only");
        if (canReturn && !hasOffers) {
            button(confirmLeave ? "saodg.ui.confirm_leave" : "saodg.ui.return_to_hub", x + 10, y + panelHeight - 50, panelWidth - 20, this::requestLeave);
            return;
        }
        int rewardWidth = canReturn ? (panelWidth - 26) / 2 : panelWidth - 20;
        var rewardButton = button("saodg.ui.result_rewards", x + 10, y + panelHeight - 50, rewardWidth, () -> {
            UUID selectedRun = ClientState.uuid(selectedResult(), "id");
            offer = ClientState.EMPTY; choice = ""; page = 0; rewardScroll = 0;
            for (int i = 0; i < offers().size(); i++) {
                var candidate = offers().getCompound(i);
                if (ClientState.uuid(candidate, "run").equals(selectedRun)) {
                    offer = ClientState.uuid(candidate, "id"); page = i / rewardLayout().pageSize(); break;
                }
            }
            tab = Tab.REWARDS; confirmLeave = false; rebuild();
        });
        rewardButton.active = hasOffers;
        if (!hasOffers) { rewardButton.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("saodg.ui.result_reward_unavailable"))); }
        if (canReturn) { button(confirmLeave ? "saodg.ui.confirm_leave" : "saodg.ui.return_to_hub", x + 16 + rewardWidth, y + panelHeight - 50, rewardWidth, this::requestLeave); }
    }
    private int resultBottom() { return y + panelHeight - (root().getString("notice").isEmpty() ? 76 : 108); }
    private void renderResults(GuiGraphics graphics) {
        CompoundTag result = selectedResult();
        if (result.isEmpty()) { wrapped(graphics, Component.translatable("saodg.ui.no_results"), x + 12, y + 65, panelWidth - 24, 3, 0xDCEAF0); return; }
        UiText.line(graphics, font, Component.translatable("saodg.ui.result_page", page + 1, root().getList("results", Tag.TAG_COMPOUND).size()), x + 12, y + 56, panelWidth - 24, 0x93ACBD);
        var paragraphs = new java.util.ArrayList<Component>();
        boolean completed = result.getString("outcome").isEmpty() || result.getString("outcome").equals("COMPLETED");
        if (completed) {
            paragraphs.add(Component.translatable("saodg.ui.result_title", result.getInt("score"), result.getString("grade")).withStyle(style -> style.withColor(0xF4D483)));
            paragraphs.add(Component.translatable(result.getBoolean("clear_certified") ? "saodg.progression.certified" : "saodg.progression.not_certified").withStyle(style -> style.withColor(0x93ACBD)));
            for (String key : new String[] {"combat_score", "exploration_score", "time_score", "teamwork_score"}) {
                paragraphs.add(Component.translatable("saodg.ui.score." + key, result.getInt(key)));
            }
        } else {
            paragraphs.add(Component.translatable("saodg.review.outcome." + result.getString("outcome").toLowerCase(Locale.ROOT)).withStyle(style -> style.withColor(0xEFB978)));
            paragraphs.add(Component.translatable(result.getString("reason_key")));
            var progress = result.getCompound("progress");
            if (progress.getBoolean("known")) {
                String[] done = {"combat", "puzzles", "secrets", "discovered"}, totals = {"combat_total", "puzzle_total", "secret_total", "rooms"};
                for (int i = 0; i < done.length; i++) { paragraphs.add(Component.translatable("saodg.review.progress." + done[i], progress.getInt(done[i]), progress.getInt(totals[i]))); }
            } else { paragraphs.add(Component.translatable("saodg.review.progress_unknown")); }
        }
        if (!result.getString("difficulty").isEmpty()) { paragraphs.add(Component.translatable("saodg.ui.result_difficulty", Component.translatable("saodg.difficulty." + result.getString("difficulty")))); }
        paragraphs.add(Component.translatable("saodg.ui.result_time", ClientState.time(result.getLong("elapsed")), result.getInt("deaths")));
        var evidence = result.getCompound("participation");
        if (!evidence.isEmpty()) {
            paragraphs.add(Component.translatable("saodg.ui.participation", ClientState.time(evidence.getLong("present")), ClientState.time(evidence.getLong("required")), evidence.getInt("actions")));
            Component reason = Component.translatable("saodg.ui.qualification." + evidence.getString("reason"));
            paragraphs.add((evidence.getBoolean("final") ? reason : Component.translatable("saodg.ui.qualification.progress", reason))
                    .copy().withStyle(style -> style.withColor(evidence.getBoolean("eligible") ? 0x8BE3AF : 0xEFB978)));
        }
        String note = !completed ? result.getString("outcome").equals("FAILED") ? "saodg.review.no_rewards" : "saodg.review.no_failure"
                : !result.getString("reward_status").equals("OFFERS_PREPARED") ? "saodg.ui.result_no_rewards"
                : evidence.getString("reason").equals("legacy") || evidence.getBoolean("eligible") ? "saodg.ui.result_pending" : "saodg.ui.result_ineligible";
        paragraphs.add(Component.translatable(note).withStyle(style -> style.withColor(0xEFB978)));
        var lines = new java.util.ArrayList<net.minecraft.util.FormattedCharSequence>();
        for (Component paragraph : paragraphs) { lines.addAll(font.split(paragraph, Math.max(32, panelWidth - 32))); lines.add(net.minecraft.util.FormattedCharSequence.EMPTY); }
        int top = y + 74, bottom = Math.max(top + 11, resultBottom()), visible = Math.max(1, (bottom - top) / 11);
        resultScroll = Math.max(0, Math.min(resultScroll, Math.max(0, lines.size() - visible)));
        graphics.enableScissor(x + 12, top, x + panelWidth - 12, bottom);
        for (int i = 0; i < visible && resultScroll + i < lines.size(); i++) { graphics.drawString(font, lines.get(resultScroll + i), x + 16, top + i * 11, 0xDCEAF0); }
        graphics.disableScissor();
        if (lines.size() > visible) { UiText.line(graphics, font, Component.translatable("saodg.ui.result_scroll", resultScroll + 1, Math.min(lines.size(), resultScroll + visible), lines.size()), x + 12, bottom + 4, panelWidth - 24, 0x93ACBD); }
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
        var parts = font.split(text, Math.max(1, maxWidth));
        int count = Math.min(maxLines, parts.size());
        for (int line = 0; line < count; line++) {
            graphics.drawString(font, parts.get(line), x, y + line * 11, color);
        }
        int screenY = y - (tab == Tab.ROOM ? roomScroll : 0);
        if (parts.size() > count && pointerX >= x && pointerX < x + maxWidth
                && pointerY >= screenY && pointerY < screenY + count * 11) { overflowText = text; }
        if (parts.size() > count && count > 0) {
            graphics.fill(x + maxWidth - 10, y + count * 11 - 11, x + maxWidth, y + count * 11, 0xFF111B29);
            graphics.drawString(font, "…", x + maxWidth - 9, y + count * 11 - 11, color);
        }
    }
}
