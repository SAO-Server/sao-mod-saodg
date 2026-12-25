package cn.saodg.client;

import cn.saodg.platform.forge.network.ClientAction;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import cn.saodg.client.ui.RoomColumnPainter;
import java.util.Locale;
import java.util.UUID;
import cn.saodg.client.DungeonMenuContext.Tab;
import cn.saodg.client.ui.GuiSurface;
import cn.saodg.client.ui.SaoButton;
import cn.saodg.client.ui.SaoHint;
import cn.saodg.client.ui.SaoPainter;
import cn.saodg.client.ui.SaoPainter.Role;
import cn.saodg.client.ui.SaoPalette;
import cn.saodg.client.ui.SaoTierCard;
import cn.saodg.client.ui.SaodgTheme;

public final class DungeonScreen extends Screen {
    private final cn.saodg.client.view.ScreenUi ui = new cn.saodg.client.view.ScreenUi(this, cn.saodg.client.view.ScreenUi.Surface.DUNGEON, this::uiModel);
    public cn.saodg.client.view.UiControls uiControls() { return ui.controls(); }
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
    private long opened;
    private SaoPalette palette = SaoPalette.DARK;
    private java.util.List<net.minecraft.util.FormattedCharSequence> hint;

    public DungeonScreen() {
        super(Component.translatable("saodg.ui.title"));
        tab = DungeonMenuContext.initialTab(ClientState.data());
        observedRun = ClientState.uuid(run(), "id");
        if (tab == Tab.RESULTS && DungeonMenuContext.currentResultIndex(ClientState.data()) >= 0) {
            resultId = ClientState.uuid(run(), "id");
        }
    }
    @Override protected void init() {
        font = cn.saodg.client.ui.type.SaoType.screen(font, ui);
        panelWidth = Math.min(600, width - 16); panelHeight = Math.min(340, height - 16);
        x = (width - panelWidth) / 2; y = (height - panelHeight) / 2; rebuild(); ClientState.requestFull();
    }
    public cn.saodg.client.view.UiModels.Dungeon uiModel() {
        return new cn.saodg.client.view.UiModels.Dungeon(cn.saodg.client.view.ClientUi.read(), clientVersion, tab,
                new cn.saodg.client.view.UiData(guideDifficulty()), new cn.saodg.client.view.UiData(selectedOffer()),
                new cn.saodg.client.view.UiData(chosenPayload()), new cn.saodg.client.view.UiData(uiSelectedResult()),
                offer, choice, page, guideScroll, roomScroll, rewardScroll, resultScroll, invitePage, memberScroll, mapMemberScroll,
                confirmLeave, resetRevision >= 0, guideBlocker(), startBlocker());
    }

    @Override public void removed() { ui.removed(); super.removed(); }
    @Override public boolean isPauseScreen() { return false; }
    private Button button(String key, int bx, int by, int w, Runnable action) { return button(key, bx, by, w, action, Role.PLAIN); }
    private Button button(String key, int bx, int by, int w, Runnable action, Role role) {
        var label = Component.translatable(key);
        var widget = addRenderableWidget(new SaoButton(bx, by, w, 20, label, ignored -> action.run(), role));
        // A caption the SAO row has to cut short keeps its full text as the SAO hint (the O / X rows give up room to the icon).
        int room = role == Role.PRIMARY || role == Role.CLOSE || role == Role.DONE ? w - 29 : w - 8;
        if (role != Role.ARROW_LEFT && role != Role.ARROW_RIGHT && font.width(label) > room) { widget.setTooltip(net.minecraft.client.gui.components.Tooltip.create(label)); }
        return widget;
    }
    private Button mutationButton(String key, int bx, int by, int w, Runnable action) { return mutationButton(key, bx, by, w, action, Role.PLAIN); }
    private Button mutationButton(String key, int bx, int by, int w, Runnable action, Role role) {
        Button result = button(key, bx, by, w, action, role); mutationButtons.add(result); return result;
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
        clearWidgets(); mutationButtons.clear(); int tabWidth = (panelWidth - 16) / DungeonMenuContext.NAVIGATION.size();
        for (int i = 0; i < DungeonMenuContext.NAVIGATION.size(); i++) {
            Tab value = DungeonMenuContext.NAVIGATION.get(i);
            var tabButton = button("saodg.ui.section." + value.name().toLowerCase(Locale.ROOT), x + 8 + i * tabWidth, y + 26, tabWidth - 3,
                    () -> { tab = value; page = 0; resultId = ClientState.EMPTY; resultScroll = 0; confirmLeave = false; resetRevision = -1; rebuild(); }, Role.TAB);
            tabButton.active = tab == Tab.GUIDE || value != DungeonMenuContext.section(tab);
        }
        int headerActionWidth = Math.min(132, Math.max(60, panelWidth / 3));
        if (tab == Tab.MAP || tab == Tab.ROOM) {
            button(tab == Tab.MAP ? "saodg.ui.room_details" : "saodg.ui.map_overview", x + panelWidth - headerActionWidth - 10, y + 3, headerActionWidth,
                    () -> { tab = tab == Tab.MAP ? Tab.ROOM : Tab.MAP; rebuild(); });
        }
        button("gui.done", x + panelWidth - 82, y + panelHeight - 25, 74, this::onClose, Role.DONE);
        if (tab == Tab.GUIDE) { guideButtons(); }
        if (tab == Tab.LOBBY) { lobbyButtons(); }
        if (tab == Tab.ROOM) { roomButtons(); }
        if (tab == Tab.REWARDS) { rewardButtons(); }
        if (tab == Tab.RESULTS) { resultButtons(); }
        if (tab == Tab.REWARDS || tab == Tab.RESULTS) {
            var details = button(tab == Tab.REWARDS ? "saodg.ui.result_report" : "saodg.ui.result_rewards", x + panelWidth - headerActionWidth - 10, y + 3, headerActionWidth,
                    () -> { if (tab == Tab.REWARDS) { showOfferReport(); } else { showResultRewards(); } });
            UUID viewedRun = tab == Tab.REWARDS ? ClientState.uuid(selectedOffer(), "run") : ClientState.uuid(selectedResult(), "id");
            details.active = tab == Tab.REWARDS
                    ? root().getList("results", Tag.TAG_COMPOUND).stream().map(value -> (CompoundTag) value).anyMatch(value -> viewedRun.equals(ClientState.EMPTY) || ClientState.uuid(value, "id").equals(viewedRun))
                    : offers().stream().map(value -> (CompoundTag) value).anyMatch(value -> ClientState.uuid(value, "run").equals(viewedRun));
            if (!details.active) { details.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("saodg.ui.result_reward_unavailable"))); }
        }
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
    private java.util.List<Component> guideParagraphs() {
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
            paragraphs.add(Component.translatable("saodg.guide.required_floor", difficulty.getInt("required_floor")));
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
        return paragraphs;
    }
    /** Original complete paragraphs, before wrapping/clipping, with their translation keys and arguments. */
    public java.util.List<Component> uiGuideText() { return java.util.List.copyOf(guideParagraphs()); }
    /** The room page's own content (heading, objective, counts, board, hint) at this place; returns the text cut short under the pointer. */
    private int renderedRoomHeight = 110;
    public int uiRoomHeight() { return renderedRoomHeight; }
    public Component uiRenderRoom(GuiGraphics graphics, int left, int top, int width, int mouseX, int mouseY) {
        int oldX = x, oldY = y, oldWidth = panelWidth;
        x = left - 12; y = top - 58; panelWidth = width + 24; palette = SaodgTheme.palette(); pointerX = mouseX; pointerY = mouseY; overflowText = null; roomScroll = 0;
        renderedRoomHeight = 110;
        try { renderRoomContent(graphics); } finally { x = oldX; y = oldY; panelWidth = oldWidth; }
        return overflowText;
    }
    public void uiOpenDisplay() { if (minecraft != null && minecraft.screen == this) { minecraft.setScreen(new HudSettingsScreen(this)); } }
    public void uiOpenAdmin() { if (minecraft != null && minecraft.screen == this) { AdminConfigClient.open(); } }
    private java.util.List<net.minecraft.util.FormattedCharSequence> guideLines() {
        java.util.List<net.minecraft.util.FormattedCharSequence> lines = new java.util.ArrayList<>();
        for (Component paragraph : guideParagraphs()) { lines.addAll(font.split(paragraph, Math.max(40, panelWidth - 26))); }
        return lines;
    }
    private static int mapStride(CompoundTag run) { return switch (run.getInt("cell_stride")) { case 33 -> 33; case 49 -> 49; default -> 48; }; }

    private void renderGuide(GuiGraphics graphics) {
        var profile = root().getCompound("profile");
        if (profile.getBoolean("known")) {
            wrapped(graphics, Component.translatable("saodg.progression.summary", profile.getInt("level"), profile.getLong("xp")), x + 12, y + 59, panelWidth - 24, 1, 0xDCEAF0);
            double fraction = profile.getBoolean("capped") ? 1 : profile.getLong("span") <= 0 ? 0 : profile.getLong("within") / (double) profile.getLong("span");
            graphics.fill(x + 12, y + 78, x + panelWidth - 12, y + 80, SaoPalette.alpha(palette.rule(), .6F));
            graphics.fill(x + 12, y + 78, x + 12 + (int) ((panelWidth - 24) * Math.max(0, Math.min(1, fraction))), y + 80, palette.amber());
            text(graphics, profile.getBoolean("capped") ? Component.translatable("saodg.progression.capped")
                    : Component.translatable("saodg.progression.next", profile.getLong("remaining")), x + 12, y + 84, 0x93ACBD);
        } else { wrapped(graphics, Component.translatable(profile.getString("reason").isEmpty() ? "saodg.progression.unavailable" : profile.getString("reason")), x + 12, y + 62, panelWidth - 24, 2, 0xEFB978); }
        var lines = guideLines(); int top = guideTop(), visible = Math.max(1, (guideBottom() - top) / 11);
        guideScroll = Math.max(0, Math.min(guideScroll, Math.max(0, lines.size() - visible)));
        graphics.enableScissor(x + 10, top, x + panelWidth - 10, guideBottom());
        for (int i = 0; i < visible && guideScroll + i < lines.size(); i++) { text(graphics, lines.get(guideScroll + i), x + 12, top + i * 11, 0xDCEAF0); }
        graphics.disableScissor();
        if (lines.size() > visible) { line(graphics, Component.translatable("saodg.guide.scroll", guideScroll + 1, lines.size()), x + 12, y + panelHeight - 65, panelWidth - 24, 0x93ACBD); }
    }
    @Override public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.SCROLL, mouseX, mouseY, 0, amount, 0, 0, 0, (char) 0))) { return true; }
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

    private Component difficultyRequirement(String id) {
        for (Tag raw : root().getCompound("guide").getList("difficulties", Tag.TAG_COMPOUND)) {
            var value = (CompoundTag) raw;
            if (value.getString("id").equals(id)) { return Component.translatable("saodg.difficulty." + id).append("\n")
                    .append(Component.translatable("saodg.guide.required_floor", value.getInt("required_floor")))
                    .append("\n").append(Component.translatable(value.getBoolean("unlocked") ? "saodg.progression.unlocked" : value.getString("reason"))); }
        }
        return Component.translatable("saodg.ui.waiting_sync");
    }
    private int lobbyRows() { return Math.max(1, Math.min(4, (panelHeight - 210) / 23)); }
    private int invitePages() { return Math.max(1, (root().getList("nearby", Tag.TAG_COMPOUND).size() + lobbyRows() - 1) / lobbyRows()); }
    private int lobbyMaximum() { int configured = root().getCompound("guide").getInt("server_maximum_players"); return configured > 0 ? configured : 4; }
    private void lobbyButtons() {
        if (run().getBoolean("read_only")) { return; }
        int bottom = y + panelHeight - 50;
        int actionWidth = Math.max(40, (panelWidth - 36) / 3);
        if (!root().contains("run") && !root().contains("lobby")) {
            for (int i = 0; i < 4; i++) {
                String difficulty = cn.saodg.platform.forge.SaodgConfig.DIFFICULTIES.get(i);
                var create = mutationButton("saodg.difficulty." + difficulty, x + 12 + i * (panelWidth - 24) / 4, y + 100, (panelWidth - 33) / 4,
                        () -> ClientState.action(ClientAction.Kind.CREATE, ClientState.EMPTY, 0, difficulty));
                create.setTooltip(net.minecraft.client.gui.components.Tooltip.create(difficultyRequirement(difficulty)));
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
            var ready = mutationButton(selfReady() ? "saodg.ui.unready" : lobby().getBoolean("death_risk") ? "saodg.ui.confirm_loss_ready" : "saodg.ui.ready", x + 12, bottom, actionWidth, this::requestReady);
            ready.active = selfReady() || lobby().getBoolean("content_current") && lobby().getList("members", Tag.TAG_COMPOUND).stream().map(value -> (CompoundTag) value)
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
                for (int i = 0; i < 4; i++) {
                    String difficulty = cn.saodg.platform.forge.SaodgConfig.DIFFICULTIES.get(i);
                    var selectDifficulty = mutationButton("saodg.difficulty." + difficulty, x + 12 + i * (panelWidth - 24) / 4, y + 60, (panelWidth - 33) / 4,
                            () -> ClientState.action(ClientAction.Kind.DIFFICULTY, ClientState.uuid(lobby(), "id"), lobby().getLong("revision"), difficulty));
                    selectDifficulty.setTooltip(net.minecraft.client.gui.components.Tooltip.create(difficultyRequirement(difficulty)));
                }
                ListTag nearby = root().getList("nearby", Tag.TAG_COMPOUND);
                invitePage = Math.max(0, Math.min(invitePage, invitePages() - 1));
                for (int i = 0; i < lobbyRows() && invitePage * lobbyRows() + i < nearby.size(); i++) {
                    CompoundTag target = nearby.getCompound(invitePage * lobbyRows() + i); int by = y + 100 + 23 * i;
                    var invite = addRenderableWidget(new SaoButton(x + panelWidth / 2, by, panelWidth / 2 - 12, 20, Component.translatable("saodg.ui.invite", target.getString("name")), ignored ->
                            ClientState.action(ClientAction.Kind.INVITE, ClientState.uuid(lobby(), "id"), lobby().getLong("revision"), ClientState.uuid(target, "id").toString()), Role.PLAIN));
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
    private void requestReady() {
        if (selfReady()) { request(ClientAction.Kind.UNREADY); return; }
        if (!lobby().getBoolean("death_risk")) { request(ClientAction.Kind.READY); return; }
        UUID lobbyId = ClientState.uuid(lobby(), "id"); long revision = lobby().getLong("revision");
        minecraft.setScreen(new net.minecraft.client.gui.screens.ConfirmScreen(accepted -> {
            minecraft.setScreen(this);
            if (accepted) { ClientState.action(ClientAction.Kind.READY, lobbyId, revision, "accept_death_risk"); }
        }, Component.translatable("saodg.ui.death_risk_title"), Component.translatable("saodg.ui.death_risk_warning")));
    }
    private void showOfferReport() {
        UUID viewedRun = ClientState.uuid(selectedOffer(), "run");
        resultId = viewedRun; page = 0; resultScroll = 0; tab = Tab.RESULTS; rebuild();
    }
    private void showResultRewards() {
        UUID viewedRun = ClientState.uuid(selectedResult(), "id");
        offer = ClientState.EMPTY; choice = ""; page = 0; rewardScroll = 0;
        for (int i = 0; i < offers().size(); i++) {
            if (ClientState.uuid(offers().getCompound(i), "run").equals(viewedRun)) {
                offer = ClientState.uuid(offers().getCompound(i), "id"); page = i / rewardLayout().pageSize(); break;
            }
        }
        tab = Tab.REWARDS; rebuild();
    }
    private void roomAction(String action, long revision) {
        ClientState.action(ClientAction.Kind.ROOM_ACTION, ClientState.uuid(run(), "id"), run().getLong("revision"), action + ":" + room().getInt("id") + ":" + revision);
    }
    private void roomButtons() {
        if (room().isEmpty()) { return; } int bottom = y + panelHeight - 50, width = Math.min(120, Math.max(40, (panelWidth - 36) / 3));
        boolean event = room().getBoolean("event_pending");
        var hint = mutationButton(event ? room().getString("event").equals("whisper") ? "saodg.ui.event_guide" : "saodg.ui.event_claim" : "saodg.ui.puzzle_hint", x + 12, bottom, width,
                () -> roomAction(event ? "event" : "hint", event ? 0 : room().getLong("puzzle_revision")));
        hint.active = room().getBoolean(event ? "event_available" : "hint_available");
        if (event && !room().getString("event_blocker").isEmpty()) { hint.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable(room().getString("event_blocker")))); }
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
        if (panelHeight < 340) { line(graphics, Component.translatable("saodg.ui.room_scroll"), x + 12, y + 48, panelWidth - 24, 0x93ACBD); }
        graphics.enableScissor(x + 10, y + 58, x + panelWidth - 10, Math.max(y + 59, y + panelHeight - 90));
        graphics.pose().pushPose(); graphics.pose().translate(0, -roomScroll, 0);
        renderRoomContent(graphics);
        graphics.pose().popPose(); graphics.disableScissor();
    }
    private void renderRoomContent(GuiGraphics graphics) {
        var room = room();
        String phase = run().getString("phase");
        if (phase.equals("GENERATING") || phase.equals("READY") || phase.equals("RETURNING") || phase.equals("CLEANING")) {
            line(graphics, Component.translatable("saodg.ui.phase." + phase.toLowerCase(Locale.ROOT)), x + 12, y + 65, panelWidth - 24, 0x8DD9F2);
            wrapped(graphics, Component.translatable(phase.equals("GENERATING") || phase.equals("READY") ? "saodg.ui.mission_preparing" : "saodg.ui.mission_returning"), x + 12, y + 88, panelWidth - 24, 4, 0xDCEAF0);
            if (phase.equals("GENERATING")) {
                int progress = run().getInt("generation_progress");
                wrapped(graphics, Component.translatable("saodg.ui.generation_progress", Component.translatable("saodg.ui.generation." + run().getString("generation_stage")), progress), x + 12, y + 140, panelWidth - 24, 2, 0x8DD9F2);
                graphics.fill(x + 12, y + 171, x + panelWidth - 12, y + 173, SaoPalette.alpha(palette.rule(), .6F));
                graphics.fill(x + 12, y + 171, x + 12 + (panelWidth - 24) * Math.max(0, Math.min(100, progress)) / 100, y + 173, palette.amber());
            }
            return;
        }
        if (phase.equals("SETTLING")) {
            line(graphics, Component.translatable("saodg.notice.title.complete"), x + 12, y + 65, panelWidth - 24, 0xF1D58B);
            wrapped(graphics, Component.translatable("saodg.ui.mission_settling"), x + 12, y + 88, panelWidth - 24, 4, 0xDCEAF0); return;
        }
        if (room.isEmpty()) { wrapped(graphics, Component.translatable(run().getBoolean("read_only") ? "saodg.ui.spectating" : "saodg.ui.room_unavailable"), x + 12, y + 65, panelWidth - 24, 3, 0xDCEAF0); return; }
        line(graphics, Component.translatable("saodg.ui.room_heading", room.getInt("id") + 1, Component.translatable("saodg.room.kind." + room.getString("kind").toLowerCase(Locale.ROOT))), x + 12, y + 60, panelWidth - 24, 0x8DD9F2);
        // One grid: the objective, the room's counts as chips and the in-world hint on the left; the board on the right.
        String objectiveText = objective(room).getString();
        var stats = new ArrayList<RoomColumnPainter.Stat>();
        stats.addAll(stats("saodg.ui.room_secrets", RoomColumnPainter.Tone.SECRET, room.getInt("secrets_found"), room.getInt("secrets_total")));
        boolean puzzle = room.contains("puzzle");
        String hint; int boardBottom = y + BODY_Y, columnWidth = puzzle ? panelWidth / 2 - 24 : panelWidth - 24;
        if (puzzle) {
            String kind = room.getString("puzzle"); boolean completed = room.getBoolean("puzzle_completed");
            if (kind.equals("circuit") && completed) { stats.add(new RoomColumnPainter.Stat(objectiveText, "", "", RoomColumnPainter.Tone.GOOD)); }
            else if (room.getBoolean("puzzle_failed")) { stats.addAll(stats("saodg.puzzle.short_failed", RoomColumnPainter.Tone.WARN)); }
            else switch (kind) {
                case "light" -> stats.addAll(stats(completed ? "saodg.ui.light_connected" : "saodg.ui.light_adjust", completed ? RoomColumnPainter.Tone.GOOD : RoomColumnPainter.Tone.PLAIN));
                case "balance" -> stats.addAll(stats(completed ? "saodg.puzzle.completed" : "saodg.ui.balance_adjust", completed ? RoomColumnPainter.Tone.GOOD : RoomColumnPainter.Tone.PLAIN));
                case "flow" -> stats.addAll(stats("saodg.ui.flow_matched", RoomColumnPainter.Tone.PLAIN, room.getInt("progress")));
                case "circuit" -> stats.addAll(stats("saodg.ui.circuit_connected", RoomColumnPainter.Tone.PLAIN, room.getInt("progress")));
                default -> stats.addAll(stats("saodg.ui.puzzle_progress", RoomColumnPainter.Tone.PLAIN, room.getInt("progress")));
            }
            stats.addAll(stats("saodg.ui.puzzle_failures", RoomColumnPainter.Tone.WARN, room.getBoolean("failure_recorded") ? 1 : 0));
            if (kind.equals("seals")) {
                if (room.getBoolean("solo")) { stats.addAll(stats("saodg.ui.puzzle_solo", RoomColumnPainter.Tone.PLAIN)); }
                else {
                    stats.addAll(stats("saodg.ui.puzzle_actors", RoomColumnPainter.Tone.PLAIN, room.getInt("actors"), room.getInt("required_actors")));
                    stats.addAll(stats("saodg.ui.puzzle_window", RoomColumnPainter.Tone.GOOD, String.format(Locale.ROOT, "%.1f", room.getLong("window") / 20.0)));
                }
            }
            hint = Component.translatable("saodg.ui.puzzle_in_world").getString();
            if (kind.equals("circuit")) {
                int[] contacts = room.getIntArray("controls"); String[] labels = {"km1", "kmy", "kmd"};
                for (int i = 0; i < Math.min(3, contacts.length); i++) {
                    stats.addAll(stats("saodg.ui.contactor_contact", room.contains("console_next") && room.getInt("console_next") == i
                                    ? RoomColumnPainter.Tone.WARN : contacts[i] == 1 ? RoomColumnPainter.Tone.GOOD : RoomColumnPainter.Tone.PLAIN,
                            Component.translatable("saodg.guide.circuit." + labels[i]).getString(),
                            Component.translatable(contacts[i] == 1 ? "saodg.puzzle.contactor_closed" : "saodg.puzzle.contactor_open").getString()));
                }
                hint = Component.translatable(room.contains("console_step") ? room.getString("console_step") : "saodg.ui.contactor_help").getString();
                if (room.getLong("window") > 0) { stats.addAll(stats("saodg.ui.contactor_wait", RoomColumnPainter.Tone.WARN, String.format(Locale.ROOT, "%.1f", room.getLong("window") / 20.0))); }
            }
            int bx = x + panelWidth / 2 + 8, bw = panelWidth / 2 - 20, by = y + BODY_Y;
            if (kind.equals("light")) {
                int cell = Math.max(7, Math.min(20, bw / 7)); drawLightBoard(graphics, room, bx + (bw - cell * 7) / 2, by, cell); boardBottom = by + cell * 7;
            } else if (kind.equals("circuit")) { drawWiringBoard(graphics, room, bx, by, bw); boardBottom = by + cn.saodg.client.ui.PuzzleBoardPainter.WIRING_H; }
            else if (kind.equals("balance") || kind.equals("flow")) { drawReadout(graphics, room, bx, by, bw); boardBottom = by + cn.saodg.client.ui.PuzzleBoardPainter.READOUT_H; }
            else {
                boolean[] lit = new boolean[3];
                for (int value : room.getIntArray("active")) { if (value >= 0 && value < 3) { lit[value] = true; } }
                var seals = new GuiSurface(graphics);
                cn.saodg.client.ui.PuzzleBoardPainter.sealsBoard(seals, palette, bx, by, bw, lit, net.minecraft.Util.getMillis()); seals.flush();
                boardBottom = by + cn.saodg.client.ui.PuzzleBoardPainter.SEALS_H;
                String owned = java.util.Arrays.stream(room.getIntArray("owned")).mapToObj(value -> Integer.toString(value + 1)).collect(java.util.stream.Collectors.joining(" / "));
                if (!owned.isEmpty()) { wrapped(graphics, Component.translatable("saodg.ui.puzzle_owned", owned), bx + 4, by + cn.saodg.client.ui.PuzzleBoardPainter.SEALS_H + 6, bw - 8, 2, 0x8BE3AF); boardBottom += 26; }
            }
        } else {
            boolean nativeBoss = room.getString("boss_phase").equals("NATIVE");
            if (room.contains("boss_phase") && !nativeBoss) { stats.addAll(stats("saodg.ui.boss_mechanism", RoomColumnPainter.Tone.SECRET, room.getInt("boss_seals"), room.getInt("guards"))); }
            hint = Component.translatable(room.contains("boss_phase") ? nativeBoss ? "saodg.ui.boss_native_hint" : "saodg.ui.boss_seals_hint"
                    : room.getString("kind").equals("OUTPOST") ? room.getBoolean("completed") ? "saodg.ui.blood_exit_hint" : "saodg.ui.blood_wave_hint"
                    : room.getString("kind").equals("SAFE") ? "saodg.ui.safe_room_hint" : "saodg.ui.combat_room_hint").getString();
        }
        if (room.getBoolean("event_pending")) {
            stats.add(new RoomColumnPainter.Stat(Component.translatable("saodg.ui.room_event", Component.translatable("saodg.event.name." + room.getString("event")),
                    Component.translatable(room.getBoolean("event_required") ? "saodg.event.required" : "saodg.event.optional")).getString(), "", "", RoomColumnPainter.Tone.WARN));
            hint = Component.translatable(room.getString("event").equals("whisper") ? "saodg.ui.event_whisper_help" : "saodg.ui.event_boon_help").getString();
        }
        var column = new GuiSurface(graphics);
        float columnBottom = RoomColumnPainter.column(column, palette, x + 12, y + BODY_Y, columnWidth, objectiveText, stats, hint, boardBottom);
        renderedRoomHeight = Math.max(110, (int) Math.ceil(Math.max(columnBottom, boardBottom) - (y + 58)) + 8);
        column.flush();
    }
    /** A formatted count line as chips: its arguments become the large counts; " · " parts become separate chips. */
    private static List<RoomColumnPainter.Stat> stats(String key, RoomColumnPainter.Tone tone, Object... args) {
        Object[] marked = new Object[args.length];
        for (int i = 0; i < args.length; i++) { marked[i] = "\u0001" + args[i] + "\u0002"; }
        var out = new ArrayList<RoomColumnPainter.Stat>();
        for (String part : Component.translatable(key, marked).getString().split(" · ")) { out.add(RoomColumnPainter.stat(part, tone)); }
        return out;
    }
    /** Star-delta terminal board as an SAO plate: open wires amber, the solved state green, a short in the sheet's red. */
    private void drawWiringBoard(GuiGraphics graphics, CompoundTag room, int x, int y, int width) {
        int state = room.getBoolean("puzzle_failed") ? 2
                : (room.getBoolean("motor_started") ? room.getBoolean("circuit_bonus_completed") : room.getBoolean("puzzle_completed")) ? 1 : 0;
        int stage = wiringStage(room.getBoolean("puzzle_completed"), room.getBoolean("motor_started"), room.getBoolean("circuit_bonus_completed"));
        var labels = new cn.saodg.client.ui.PuzzleBoardPainter.WiringLabels(Component.translatable("saodg.ui.wiring.star").getString(),
                Component.translatable("saodg.ui.wiring.y").getString(), Component.translatable("saodg.ui.wiring.motor").getString(), Component.translatable("saodg.ui.wiring.delta").getString());
        var surface = new GuiSurface(graphics);
        cn.saodg.client.ui.PuzzleBoardPainter.contactorWiring(surface, palette, x, y, width, room.getIntArray("controls"), state, stage, labels, net.minecraft.Util.getMillis());
        surface.flush();
    }
    /** Y → motor → delta: 0 wiring Y, 1 Y done, 2 motor running, 3 delta done. */
    static int wiringStage(boolean completed, boolean motor, boolean bonus) { return !completed ? 0 : !motor ? 1 : bonus ? 3 : 2; }
    /** The room tab's body grid: the left column's body and the board share this top. */
    static final int BODY_Y = 78;
    private void drawLightBoard(GuiGraphics graphics, CompoundTag room, int bx, int by, int cell) {
        var surface = new GuiSurface(graphics);
        cn.saodg.client.ui.PuzzleBoardPainter.light(surface, palette, bx, by, cell, room.getIntArray("mirrors"), net.minecraft.Util.getMillis());
        surface.flush();
    }
    /**
     * Balance / flow: the controls line keeps its wording with the settings as value chips, then current against
     * target as two rows of cells (a column turns green when it meets its target).
     */
    private void drawReadout(GuiGraphics graphics, CompoundTag room, int bx, int by, int w) {
        String[] control = Component.translatable("saodg.ui." + room.getString("puzzle") + "_controls", "\u0001").getString().split("\u0001", -1);
        String[] values = Component.translatable("saodg.ui.puzzle_values", "\u0001", "\u0002").getString().split("[\u0001\u0002]", -1);
        String current = values[0].trim(), target = values.length > 1 ? values[1].replaceAll("^[；;,，\\s]+", "").trim() : "";
        var surface = new GuiSurface(graphics);
        cn.saodg.client.ui.PuzzleBoardPainter.readout(surface, palette, bx, by, w, control[0].trim(), control.length > 1 ? control[1].trim() : "",
                room.getIntArray("controls"), current, target, room.getIntArray("values"), room.getIntArray("targets"), net.minecraft.Util.getMillis());
        surface.flush();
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
            var select = addRenderableWidget(new SaoButton(left, y + 68 + (i - start) * 25, listWidth, 21, Component.translatable("saodg.reward.kind." + item.getString("kind").toLowerCase(Locale.ROOT)), ignored -> {
                offer = id; choice = item.getString("selected"); rewardScroll = 0; rebuild();
            }, Role.SELECT));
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
            var back = button("saodg.ui.previous", right, y + layout.arrowY(), layout.arrowWidth(), () -> changeRewardChoice(-1), Role.ARROW_LEFT);
            var forward = button("saodg.ui.next", x + layout.rightArrowX(), y + layout.arrowY(), layout.arrowWidth(), () -> changeRewardChoice(1), Role.ARROW_RIGHT);
            back.active = forward.active = choices.size() > 1 && selected.getString("selected").isEmpty();
            back.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("saodg.ui.previous")));
            forward.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("saodg.ui.next")));
            // The tiers as SAO cards between the arrows: choosing a card sets the same local choice the arrows step through.
            int count = choices.size(), current = 0;
            for (int i = 0; i < count; i++) { if (choices.getCompound(i).getString("id").equals(choice)) { current = i; break; } }
            int first = layout.firstCard(count, current), shown = Math.min(layout.visibleCards(count), count - first);
            boolean open = selected.getString("selected").isEmpty();
            for (int slot = 0; slot < shown; slot++) {
                String id = choices.getCompound(first + slot).getString("id");
                var card = addRenderableWidget(new SaoTierCard(x + layout.cardX(count, slot), y + layout.tierTop(), layout.cardWidth(count), layout.tierHeight(),
                        Component.translatable("saodg.reward.choice." + id), id, id.equals(choice), ignored -> {
                            if (selectedOffer().getString("selected").isEmpty()) { choice = id; rewardScroll = 0; rebuild(); }
                        }));
                card.active = open;
            }
        }
        var claim = mutationButton("saodg.ui.confirm_claim", right, y + layout.actionY(), layout.detailWidth(), () -> {
            CompoundTag current = selectedOffer(); ClientState.action(ClientAction.Kind.CLAIM, ClientState.uuid(current, "id"), current.getLong("revision"), choice);
        }, Role.PRIMARY);
        claim.active = !selected.isEmpty() && !chosenPayload().isEmpty() && !chosenPayload().getBoolean("requires_command_preview") && !selected.getString("state").equals("QUARANTINED");
    }
    private CompoundTag chosenPayload() {
        for (Tag value : selectedOffer().getList("choices", Tag.TAG_COMPOUND)) {
            CompoundTag current = (CompoundTag) value; if (current.getString("id").equals(choice)) { return current; }
        }
        return new CompoundTag();
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (ui.render(graphics, mouseX, mouseY, partialTick)) { return; }
        pointerX = mouseX; pointerY = mouseY; overflowText = null;
        palette = SaodgTheme.palette(); hint = null; long now = net.minecraft.Util.getMillis(); if (opened == 0) { opened = now; }
        if (minecraft != null && minecraft.level != null) { var scrim = new GuiSurface(graphics); SaoPainter.backdrop(scrim, palette, width, height, SaoPainter.fadeIn(now - opened)); scrim.flush(); }
        else { renderBackground(graphics); }
        var chrome = new DungeonWindowLayout(panelWidth, panelHeight); var surface = new GuiSurface(graphics);
        SaoPainter.window(surface, palette, x, y, panelWidth, panelHeight, chrome.header(), chrome.footer()); surface.flush();
        if (panelWidth >= 300) {
            var heading = title.getVisualOrderText();
            graphics.drawString(font, heading, x + panelWidth / 2 - font.width(heading) / 2, y + chrome.titleY(), palette.title(), false);
            graphics.drawString(font, clientVersion, x + 10, y + chrome.titleY(), palette.muted(), false);
        } else { UiText.line(graphics, font, title, x + 10, y + chrome.titleY(), panelWidth - 20, palette.title(), false); }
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
        // A wrapped line cut short under the pointer shows its whole text in the same SAO hint card, unless a widget hint is up.
        if (hint == null && overflowText != null) { hint = font.split(overflowText, Math.max(80, Math.min(360, width - 24))); }
        if (hint != null) { SaoHint.render(graphics, hint, mouseX, mouseY); hint = null; }
    }
    /** Widget tooltips (and the reward item hint) are drawn once per frame as the SAO hint card, not the vanilla one. */
    @Override public void setTooltipForNextRenderPass(java.util.List<net.minecraft.util.FormattedCharSequence> lines,
                                                      net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner positioner, boolean focused) {
        if (hint == null || focused) { hint = lines; }
    }
    private void text(GuiGraphics graphics, Component value, int tx, int ty, int color) { graphics.drawString(font, value, tx, ty, palette.text(color), false); }
    private void text(GuiGraphics graphics, String value, int tx, int ty, int color) { graphics.drawString(font, value, tx, ty, palette.text(color), false); }
    private void text(GuiGraphics graphics, net.minecraft.util.FormattedCharSequence value, int tx, int ty, int color) { graphics.drawString(font, value, tx, ty, palette.text(color), false); }
    /** One line in the sheet's ink that keeps its whole text (counts included), shrunk to {@code available} when it is wider. */
    private void line(GuiGraphics graphics, Component value, int tx, int ty, int available, int color) { UiText.line(graphics, font, value, tx, ty, available, palette.text(color), false); }
    private void centered(GuiGraphics graphics, Component value, int cx, int ty, int color) {
        var sequence = value.getVisualOrderText(); graphics.drawString(font, sequence, cx - font.width(sequence) / 2, ty, palette.text(color), false);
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
        if (root().contains("lobby") && lobby().getBoolean("death_risk") && !ClientState.waiting() && root().getString("notice").isEmpty()) {
            feedback = Component.translatable("saodg.ui.death_risk_warning"); color = 0xFF8274;
        }
        if (feedback != null) {
            var strip = new GuiSurface(graphics); SaoPainter.chip(strip, palette, x + 8, y + panelHeight - 108, panelWidth - 16, 28); strip.flush();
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
                    centered(graphics, Component.translatable("saodg.ui.invite_page", invitePage + 1, invitePages()),
                            x + panelWidth * 3 / 4 - 6, y + panelHeight - 68, 0x93ACBD);
                }
            }
        } else {
            line(graphics, Component.translatable("saodg.ui.phase." + run().getString("phase").toLowerCase(Locale.ROOT)), x + 12, y + 65, panelWidth - 24, 0x8DD9F2);
            line(graphics, Component.translatable("saodg.ui.progress", run().getInt("completed"), run().getInt("total"), ClientState.time(run().getLong("elapsed"))), x + 12, y + 88, panelWidth - 24, 0xDCEAF0);
            wrapped(graphics, Component.translatable(run().getBoolean("read_only") ? "saodg.ui.spectating" : "saodg.ui.boss_warning"), x + 12, y + 120, panelWidth - 24, 3, 0xEFB978);
            if (!run().getBoolean("read_only")) { drawParticipation(graphics, run().getCompound("participation"), x + 12, y + 170, panelWidth - 24); }
        }
    }
    private void renderMapTab(GuiGraphics graphics) {
        if (!root().contains("run")) { line(graphics, Component.translatable("saodg.ui.no_run"), x + 12, y + 65, panelWidth - 24, 0xDCEAF0); return; }
        var layout = new MapPanelLayout(panelWidth, panelHeight);
        drawMap(graphics, run(), x + 16, y + layout.mapTop(), layout.cellSize());
        int tx = x + layout.memberX(), ty = y + layout.mapTop();
        line(graphics, room().isEmpty() ? Component.literal(ClientState.time(run().getLong("elapsed"))) : objective(room()), tx, ty, layout.memberWidth(), 0xDCEAF0);
        wrapped(graphics, Component.translatable("saodg.ui.route_keys_secrets", run().getInt("route_keys"), run().getInt("keys"), run().getInt("secrets")), tx, ty + 18, layout.memberWidth(), 2, 0xF4D483);
        ListTag team = run().getList("team", Tag.TAG_COMPOUND);
        mapMemberScroll = layout.clampScroll(mapMemberScroll, team.size());
        Component heading = team.size() > layout.memberRows()
                ? Component.translatable("saodg.ui.map_members_scroll", mapMemberScroll + 1, Math.min(team.size(), mapMemberScroll + layout.memberRows()), team.size())
                : Component.translatable("saodg.ui.map_members", team.size());
        line(graphics, heading, tx, y + 105, layout.memberWidth(), 0x93ACBD);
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
            var mapFont = cn.saodg.client.ui.type.SaoType.small();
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
        line(graphics, Component.translatable("saodg.reward.state." + selected.getString("state").toLowerCase(Locale.ROOT)), right, y + layout.stateY(), layout.detailWidth(), 0xA6D6E7);
        if (selected.getList("choices", Tag.TAG_COMPOUND).isEmpty()) {
            line(graphics, Component.translatable("saodg.reward.choice." + choice), right, y + layout.tierTop() + 4, layout.detailWidth(), 0xF4D483);
        }
        CompoundTag payload = chosenPayload(); if (payload.isEmpty()) { return; }
        ListTag items = payload.getList("items", Tag.TAG_COMPOUND);
        int totalHeight = RewardPanelLayout.COST_HEIGHT + items.size() * RewardPanelLayout.ROW_PITCH + (payload.getBoolean("requires_command_preview") ? 36 : 0);
        rewardScroll = Math.max(0, Math.min(rewardScroll, Math.max(0, totalHeight - (layout.detailBottom() - layout.detailTop()))));
        graphics.enableScissor(right, y + layout.detailTop(), right + layout.detailWidth(), y + layout.detailBottom());
        int iy = y + layout.detailTop() - rewardScroll;
        var surface = new GuiSurface(graphics);
        SaoPainter.chip(surface, palette, right, iy, layout.detailWidth(), 16); surface.flush();
        line(graphics, Component.translatable("saodg.ui.reward_cost", payload.getLong("xp"), payload.getLong("kol")), right + 6, iy + 4, layout.detailWidth() - 12, 0xF4D483);
        int hovered = -1;
        for (int i = 0; i < items.size(); i++) {
            int rowY = iy + RewardPanelLayout.COST_HEIGHT + i * RewardPanelLayout.ROW_PITCH;
            if (mouseX >= right && mouseX < right + layout.detailWidth() && mouseY >= Math.max(y + layout.detailTop(), rowY - 4) && mouseY < Math.min(y + layout.detailBottom(), rowY + 16)) { hovered = i; }
        }
        for (int i = 0; i < items.size(); i++) {
            CompoundTag item = items.getCompound(i); int rowY = iy + RewardPanelLayout.COST_HEIGHT + i * RewardPanelLayout.ROW_PITCH;
            SaoPainter.well(surface, palette, x + layout.wellX(), rowY - 4, true, i == hovered); surface.flush();
            surface.item(item.getString("item"), x + layout.wellX(), rowY - 4);
            var label = rewardItemName(item).copy().append(" ×" + item.getInt("count") + (item.getBoolean("bound") ? " · " + Component.translatable("saodg.ui.bound_reward").getString() : ""));
            line(graphics, label, x + layout.itemLabelX(), rowY, layout.detailWidth() - 22, 0xDCEAF0);
        }
        if (payload.getBoolean("requires_command_preview")) { wrapped(graphics, Component.translatable("saodg.ui.use_command_preview"), right, iy + RewardPanelLayout.COST_HEIGHT + items.size() * RewardPanelLayout.ROW_PITCH, layout.detailWidth(), 3, 0xEFB978); }
        graphics.disableScissor();
        if (hovered >= 0) {
            var item = items.getCompound(hovered);
            hint = java.util.List.of(rewardItemName(item).copy().append(" ×" + item.getInt("count")).getVisualOrderText());
        }
    }
    private static Component rewardItemName(CompoundTag item) {
        var id = net.minecraft.resources.ResourceLocation.tryParse(item.getString("item"));
        if (id != null && net.minecraftforge.registries.ForgeRegistries.ITEMS.containsKey(id)) {
            return net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(id).getDescription();
        }
        return Component.literal(item.getString("item"));
    }
    private CompoundTag uiSelectedResult() {
        var results = root().getList("results", Tag.TAG_COMPOUND);
        if (results.isEmpty()) { return new CompoundTag(); }
        for (var raw : results) {
            var value = (CompoundTag) raw;
            if (!resultId.equals(ClientState.EMPTY) && ClientState.uuid(value, "id").equals(resultId)) { return value; }
        }
        return results.getCompound(Math.max(0, Math.min(page, results.size() - 1)));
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
        line(graphics, Component.translatable("saodg.ui.result_page", page + 1, root().getList("results", Tag.TAG_COMPOUND).size()), x + 12, y + 56, panelWidth - 24, 0x93ACBD);
        var paragraphs = new java.util.ArrayList<Component>();
        boolean completed = result.getString("outcome").isEmpty() || result.getString("outcome").equals("COMPLETED");
        if (completed) {
            paragraphs.add(Component.translatable("saodg.ui.result_title", result.getInt("score"), result.getString("grade")).withStyle(style -> style.withColor(palette.text(0xF4D483) & 0xFFFFFF)));
            paragraphs.add(Component.translatable(result.getBoolean("clear_certified") ? "saodg.progression.certified" : "saodg.progression.not_certified").withStyle(style -> style.withColor(palette.text(0x93ACBD) & 0xFFFFFF)));
            for (String key : new String[] {"combat_score", "exploration_score", "time_score", "teamwork_score"}) {
                paragraphs.add(Component.translatable("saodg.ui.score." + key, result.getInt(key)));
            }
        } else {
            paragraphs.add(Component.translatable("saodg.review.outcome." + result.getString("outcome").toLowerCase(Locale.ROOT)).withStyle(style -> style.withColor(palette.text(0xEFB978) & 0xFFFFFF)));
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
        paragraphs.add(Component.translatable(note).withStyle(style -> style.withColor(palette.text(0xEFB978) & 0xFFFFFF)));
        var lines = new java.util.ArrayList<net.minecraft.util.FormattedCharSequence>();
        for (Component paragraph : paragraphs) { lines.addAll(font.split(paragraph, Math.max(32, panelWidth - 32))); lines.add(net.minecraft.util.FormattedCharSequence.EMPTY); }
        int top = y + 74, bottom = Math.max(top + 11, resultBottom()), visible = Math.max(1, (bottom - top) / 11);
        resultScroll = Math.max(0, Math.min(resultScroll, Math.max(0, lines.size() - visible)));
        graphics.enableScissor(x + 12, top, x + panelWidth - 12, bottom);
        for (int i = 0; i < visible && resultScroll + i < lines.size(); i++) { text(graphics, lines.get(resultScroll + i), x + 16, top + i * 11, 0xDCEAF0); }
        graphics.disableScissor();
        if (lines.size() > visible) { line(graphics, Component.translatable("saodg.ui.result_scroll", resultScroll + 1, Math.min(lines.size(), resultScroll + visible), lines.size()), x + 12, bottom + 4, panelWidth - 24, 0x93ACBD); }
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
        var parts = font.getSplitter().splitLines(text, Math.max(1, maxWidth), net.minecraft.network.chat.Style.EMPTY);
        int count = Math.min(maxLines, parts.size());
        boolean cut = parts.size() > count && count > 0;
        for (int line = 0; line < count; line++) {
            net.minecraft.network.chat.FormattedText part = parts.get(line);
            // The last line of a cut-short text ends in the sheet's own ellipsis instead of running on.
            if (cut && line == count - 1) { part = net.minecraft.network.chat.FormattedText.composite(font.substrByWidth(part, Math.max(0, maxWidth - font.width("…"))), net.minecraft.network.chat.FormattedText.of("…")); }
            text(graphics, net.minecraft.locale.Language.getInstance().getVisualOrder(part), x, y + line * 11, color);
        }
        int screenY = y - (tab == Tab.ROOM ? roomScroll : 0);
        if (parts.size() > count && pointerX >= x && pointerX < x + maxWidth
                && pointerY >= screenY && pointerY < screenY + count * 11) { overflowText = text; }
    }
    @Override public boolean mouseClicked(double x, double y, int button) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.CLICK, x, y, 0, 0, button, 0, 0, (char) 0))) { return true; }
        return super.mouseClicked(x, y, button);
    }
    @Override public boolean mouseReleased(double x, double y, int button) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.RELEASE, x, y, 0, 0, button, 0, 0, (char) 0))) { return true; }
        return super.mouseReleased(x, y, button);
    }
    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.DRAG, x, y, dx, dy, button, 0, 0, (char) 0))) { return true; }
        return super.mouseDragged(x, y, button, dx, dy);
    }
    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.KEY, 0, 0, 0, 0, key, scan, modifiers, (char) 0))) { return true; }
        return super.keyPressed(key, scan, modifiers);
    }
    @Override public boolean keyReleased(int key, int scan, int modifiers) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.KEY_RELEASE, 0, 0, 0, 0, key, scan, modifiers, (char) 0))) { return true; }
        return super.keyReleased(key, scan, modifiers);
    }
    @Override public boolean charTyped(char character, int modifiers) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.CHARACTER, 0, 0, 0, 0, 0, 0, modifiers, character))) { return true; }
        return super.charTyped(character, modifiers);
    }
    @Override public void mouseMoved(double x, double y) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.MOVE, x, y, 0, 0, 0, 0, 0, (char) 0))) { return; }
        super.mouseMoved(x, y);
    }
}
