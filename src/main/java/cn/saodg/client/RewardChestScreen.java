package cn.saodg.client;

import cn.saodg.platform.forge.SaodgRegistries;
import cn.saodg.platform.forge.network.ClientAction;
import cn.saodg.client.ui.ChestStage;
import cn.saodg.client.ui.GuiSurface;
import cn.saodg.client.ui.HoldToOpen;
import cn.saodg.client.ui.OpeningClock;
import cn.saodg.client.ui.OpeningPreference;
import cn.saodg.client.ui.ReopenGate;
import cn.saodg.client.ui.RewardChestPaint;
import cn.saodg.client.ui.RewardOpening;
import cn.saodg.client.ui.SaoHint;
import cn.saodg.client.ui.SaoPainter;
import cn.saodg.client.ui.SaodgTheme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Only the current run's reward choices, contents and claim action belong in this screen. */
public final class RewardChestScreen extends Screen {
    private final cn.saodg.client.view.ScreenUi ui = new cn.saodg.client.view.ScreenUi(this, cn.saodg.client.view.ScreenUi.Surface.REWARD_CHEST, this::uiModel);
    public cn.saodg.client.view.UiControls uiControls() { return ui.controls(); }
    private static final int PANEL_WIDTH = 320, SLOT_SIZE = 26, ITEM_PAGE_SIZE = 21, TIER_PAGE_SIZE = 3, OFFER_PAGE_SIZE = 2;
    private final UUID runContext;
    private final String tierContext;
    private cn.saodg.client.view.UiData uiArmedPayload = new cn.saodg.client.view.UiData(new CompoundTag());
    private cn.saodg.client.view.UiData uiOpeningPayload = uiArmedPayload;
    private UUID offer = ClientState.EMPTY;
    private String choice = "", signature = "";
    private int tierPage, itemPage, offerPage;
    private boolean confirm;
    /** 选择 → the chosen card stands lifted → 长按宝箱开启 on it (chest offers only). */
    private final ChestStage stage = new ChestStage();
    /** What the staged card will open: captured on 选择 from the tier cards and wells, sent nothing yet. */
    private Armed staging;
    /** The claim screen's window height at 选择: the staged window eases from it over the lift. */
    private float stagedFrom;
    /** 长按再开一次 on the settled result's emblem. */
    /** 再开一次: the 1 s long press, or with 跳过动画 on a click and a confirm. */
    private final ReopenGate again = new ReopenGate();
    /** 跳过动画, saved in SAODG's client config. */
    /** The main button's share of 开启 (跳过动画 on) against 选择, and when it was last eased. */
    private float openMix = -1; private long mixAt = -1;
    private static final OpeningPreference SKIP = new OpeningPreference(ClientOptions.QUICK_OPENING::get, value -> { ClientOptions.QUICK_OPENING.set(value); ClientOptions.SPEC.save(); });
    private long opened;
    private float scale;
    private int left, top, panelHeight;

    public RewardChestScreen() {
        super(Component.translatable("saodg.reward.chest_title"));
        var root = ClientState.data();
        runContext = root.hasUUID("reward_chest_run") ? root.getUUID("reward_chest_run") : ClientState.uuid(root.getCompound("run"), "id");
        tierContext = root.getString("reward_chest_tier");
    }
    public cn.saodg.client.view.UiModels.Chest uiModel() {
        long now = net.minecraft.Util.getMillis();
        return new cn.saodg.client.view.UiModels.Chest(cn.saodg.client.view.ClientUi.read(), runContext, tierContext,
                new cn.saodg.client.view.UiData(listView("offers", offers())), new cn.saodg.client.view.UiData(selected()),
                new cn.saodg.client.view.UiData(listView("choices", choices())), new cn.saodg.client.view.UiData(payload()),
                choice, offerPage, tierPage, itemPage, confirm, staged(), stage.returning(), stage.sent(), stage.holding(),
                stage.lift(now), stage.charge(now), stage.ring(now), opening != null,
                opening == null ? 0 : openingTime(now), opening == null ? 0 : opening.clock().end(),
                again.confirming(), again.progress(now), xpBalance(), kolBalance(), opening == null ? uiArmedPayload : uiOpeningPayload,
                opening != null ? opening.clock().spec().tier() : staging == null ? "" : staging.spec().tier(),
                opening != null ? opening.clock().spec().quick() : staging != null && staging.spec().quick(),
                opening != null ? opening.clock().spec().reduced() : staging != null && staging.spec().reduced());
    }
    private static CompoundTag listView(String key, ListTag list) { var tag = new CompoundTag(); tag.put(key, list.copy()); return tag; }
    /** Logical widget coordinates map to GUI screen coordinates through this existing scale. */
    public float uiCoordinateScale() { return scale; }
    public enum UiAction { HOLD, RELEASE, BACK, ADVANCE, AGAIN_HOLD, AGAIN_RELEASE, AGAIN_CONFIRM, AGAIN_CANCEL, SKIP }
    /** The non-widget chest controls reuse the native state machine; never send an extra claim packet. */
    public boolean uiAction(UiAction action) {
        if (net.minecraft.client.Minecraft.getInstance().screen != this) { return false; }
        long now = net.minecraft.Util.getMillis();
        switch (action) {
            case HOLD -> { if (!staged() || ClientState.waiting()) { return false; } stage.press(now); }
            case RELEASE -> stage.release(now);
            case BACK -> { if (!staged()) { return false; } stageBack(); }
            case ADVANCE -> { if (opening == null || pendingPrior != null) { return false; } advanceOpening(); }
            case AGAIN_HOLD -> {
                if (opening == null || pendingPrior != null || openingTime(now) < opening.clock().end()
                        || reopenOffer(opening.clock().spec().tier()) == null) { return false; }
                again.press(now, SKIP.quick());
            }
            case AGAIN_RELEASE -> again.release(now);
            case AGAIN_CONFIRM -> { if (opening == null || !again.confirming()) { return false; } confirmAgain(); }
            case AGAIN_CANCEL -> again.cancel();
            case SKIP -> SKIP.toggle();
        }
        return true;
    }

    @Override public void removed() { ui.removed(); super.removed(); }
    @Override public boolean isPauseScreen() { return false; }
    private CompoundTag root() { return ClientState.data(); }
    private ListTag offers() {
        var result = new ListTag();
        for (Tag value : root().getList("rewards", Tag.TAG_COMPOUND)) {
            var tag = (CompoundTag) value;
            if ((runContext.equals(ClientState.EMPTY) || runContext.equals(ClientState.uuid(tag, "run")))
                    && (tierContext.isEmpty() || tag.getString("kind").equals("CHEST"))) { result.add(tag); }
        }
        return result;
    }
    private CompoundTag selected() {
        for (Tag value : offers()) { var tag = (CompoundTag) value; if (offer.equals(ClientState.uuid(tag, "id"))) { return tag; } }
        return new CompoundTag();
    }
    private CompoundTag payload() {
        for (Tag value : choices()) { var tag = (CompoundTag) value; if (choice.equals(tag.getString("id"))) { return tag; } }
        return new CompoundTag();
    }
    private ListTag choices() {
        var result = new ListTag();
        for (Tag value : selected().getList("choices", Tag.TAG_COMPOUND)) {
            var tag = (CompoundTag) value;
            if (tierContext.isEmpty() || tierContext.equals(tag.getString("id"))) { result.add(tag); }
        }
        return result;
    }
    private boolean chest() { return selected().getString("kind").equals("CHEST"); }
    @Override protected void init() {
        font = cn.saodg.client.ui.type.SaoType.screen(font, ui);
        // a resize moves the window: a staged card that has not been opened goes back to the tier cards
        if (stage.staged() && !stage.sent()) { stage.reset(); staging = null; }
        rebuild(); ClientState.requestFull();
    }
    private String signature() { return offers() + ":" + root().getString("notice") + ":" + ClientState.waiting(); }
    @Override public void tick() { if (!signature().equals(signature)) { confirm = false; rebuild(); } }

    private void rebuild() {
        clearWidgets(); var offers = offers();
        if (selected().isEmpty() && !offers.isEmpty()) {
            var candidate = offers.getCompound(0);
            for (Tag value : offers) { var tag = (CompoundTag) value; if (tag.getString("kind").equals("CHEST")) { candidate = tag; break; } }
            offer = ClientState.uuid(candidate, "id"); choice = ""; tierPage = itemPage = 0;
        }
        var selected = selected(); var choices = choices();
        if (!selected.getString("selected").isEmpty() && (tierContext.isEmpty() || tierContext.equals(selected.getString("selected")))) { choice = selected.getString("selected"); }
        if (payload().isEmpty() && !choices.isEmpty()) { choice = choices.getCompound(0).getString("id"); }
        panelHeight = chest() ? 304 : 238;
        scale = Math.max(.1F, Math.min(1, Math.min((width - 12) / (float) PANEL_WIDTH, (height - 12) / (float) panelHeight)));
        left = (int) ((width / scale - PANEL_WIDTH) / 2); top = (int) ((height / scale - panelHeight) / 2);
        if (stage.staged() && staging != null && chest()) {
            // staged: only 返回 (single click; it puts the cards back) and 关闭 under the lifted card
            boolean canClaim = !payload().isEmpty() && !payload().getBoolean("requires_command_preview") && !selected().getString("state").equals("QUARANTINED") && !ClientState.waiting() && (selected().getString("selected").isEmpty() || selected().getString("selected").equals(choice));
            if (!canClaim) { stage.cancelHold(); }
            text(Component.translatable("saodg.reward.chest_back"), left + 46, top + panelHeight - 60, 140, 24, !stage.sent() && !stage.returning(), this::stageBack);
            text(Component.translatable("saodg.reward.close"), left + 198, top + panelHeight - 60, 76, 24, true, this::onClose);
            addRenderableWidget(new SkipTick(left + 10, top + 10));
            signature = signature(); return;
        }

        offerPage = Math.max(0, Math.min(offerPage, Math.max(0, (offers.size() - 1) / OFFER_PAGE_SIZE)));
        int offerCount = Math.min(OFFER_PAGE_SIZE, offers.size() - offerPage * OFFER_PAGE_SIZE), tabWidth = 92;
        if (offers.size() > 1) {
            for (int i = 0; i < offerCount; i++) {
                var value = offers.getCompound(offerPage * OFFER_PAGE_SIZE + i); var id = ClientState.uuid(value, "id");
                var button = text(Component.translatable("saodg.reward.kind." + value.getString("kind").toLowerCase(java.util.Locale.ROOT)),
                        left + (PANEL_WIDTH - offerCount * (tabWidth + 8) + 8) / 2 + i * (tabWidth + 8), top + 38, tabWidth, 20, true,
                        () -> { offer = id; choice = ""; tierPage = itemPage = 0; confirm = false; rebuild(); });
                button.selected = id.equals(offer);
            }
            if (offers.size() > OFFER_PAGE_SIZE) { pageArrows(top + 38, offerPage > 0, (offerPage + 1) * OFFER_PAGE_SIZE < offers.size(), () -> { offerPage--; rebuild(); }, () -> { offerPage++; rebuild(); }); }
        }
        tierPage = Math.max(0, Math.min(tierPage, Math.max(0, (choices.size() - 1) / TIER_PAGE_SIZE)));
        if (chest()) {
            int count = Math.min(TIER_PAGE_SIZE, choices.size() - tierPage * TIER_PAGE_SIZE), stride = 72;
            for (int i = 0; i < count; i++) {
                var value = choices.getCompound(tierPage * TIER_PAGE_SIZE + i); String id = value.getString("id");
                var button = new RewardButton(left + (PANEL_WIDTH - count * stride + 8) / 2 + i * stride, top + 68, 64, 56,
                        Component.translatable("saodg.reward.choice." + id), new ItemStack(SaodgRegistries.rewardChestIcon(id)), true,
                        List.of(Component.translatable("saodg.reward.choice." + id), cost(value)),
                        () -> { choice = id; itemPage = 0; confirm = false; rebuild(); });
                button.selected = choice.equals(id); button.active = selected.getString("selected").isEmpty() && !ClientState.waiting() && (selected().getString("selected").isEmpty() || selected().getString("selected").equals(choice)); addRenderableWidget(button);
            }
            if (choices.size() > TIER_PAGE_SIZE) { pageArrows(top + 84, tierPage > 0, (tierPage + 1) * TIER_PAGE_SIZE < choices.size(), () -> { tierPage--; rebuild(); }, () -> { tierPage++; rebuild(); }); }
        }

        var payload = payload(); var items = payload.getList("items", Tag.TAG_COMPOUND);
        itemPage = Math.max(0, Math.min(itemPage, Math.max(0, (items.size() - 1) / ITEM_PAGE_SIZE)));
        int visible = Math.min(ITEM_PAGE_SIZE, items.size() - itemPage * ITEM_PAGE_SIZE), rows = (visible + 6) / 7;
        int areaTop = top + (chest() ? 140 : 72);
        for (int i = 0; i < visible; i++) {
            int row = i / 7, columns = Math.min(7, visible - row * 7);
            var item = items.getCompound(itemPage * ITEM_PAGE_SIZE + i); var stack = icon(item);
            var tooltip = new ArrayList<Component>(stack.getTooltipLines(minecraft.player, net.minecraft.world.item.TooltipFlag.Default.NORMAL));
            if (item.getBoolean("bound")) { tooltip.add(Component.translatable("saodg.reward.chest_bound")); }
            var button = new RewardButton(left + (PANEL_WIDTH - columns * SLOT_SIZE) / 2 + i % 7 * SLOT_SIZE,
                    areaTop + (78 - rows * SLOT_SIZE) / 2 + row * SLOT_SIZE, SLOT_SIZE, SLOT_SIZE, stack.getHoverName(), stack, false, tooltip, () -> {});
            button.active = false; button.rare = item.getBoolean("rare"); addRenderableWidget(button);
        }
        if (items.size() > ITEM_PAGE_SIZE) { pageArrows(areaTop + 28, itemPage > 0, (itemPage + 1) * ITEM_PAGE_SIZE < items.size(), () -> { itemPage--; rebuild(); }, () -> { itemPage++; rebuild(); }); }

        if (!selected.isEmpty()) {
            boolean canClaim = !payload.isEmpty() && !payload.getBoolean("requires_command_preview")
                    && !selected.getString("state").equals("QUARANTINED") && !ClientState.waiting() && (selected().getString("selected").isEmpty() || selected().getString("selected").equals(choice));
            if (chest()) {
                // 选择: one click stages the chosen tier; the hold that opens it is on the lifted chest, not here
                text(Component.translatable("saodg.reward.chest_select"), left + 46, top + panelHeight - 60, 140, 24, canClaim, this::select);
            } else {
                String action = confirm ? "saodg.ui.confirm_claim" : "saodg.reward.claim_base";
                text(Component.translatable(action), left + 46, top + panelHeight - 60, 140, 24, canClaim, () -> {
                    if (!confirm) { confirm = true; rebuild(); return; }
                    sendClaim();
                }).selected = confirm;
            }
            text(Component.translatable("saodg.reward.close"), left + 198, top + panelHeight - 60, 76, 24, true, this::onClose);
        } else { text(Component.translatable("saodg.reward.close"), left + 110, top + panelHeight - 60, 100, 24, true, this::onClose); }
        if (chest()) { addRenderableWidget(new SkipTick(left + 10, top + 10)); }
        signature = signature();
    }
    /** The player's dungeon EXP when the server knows it (profile.known); -1 hides the chip. */
    private long xpBalance() { var profile = root().getCompound("profile"); return profile.getBoolean("known") ? profile.getLong("xp") : -1; }
    /** 珂尔: SAODG's state sync does not carry the wallet balance today, so this stays -1 (chip hidden) until a "wallet" tag with "balance" arrives. */
    private long kolBalance() { var wallet = root().getCompound("wallet"); return wallet.contains("balance", Tag.TAG_LONG) ? wallet.getLong("balance") : -1; }
    /** Balance chips top right; {@code k} counts from the before-values to the current ones (1 = current). */
    private void balanceChips(GuiSurface surface, cn.saodg.client.ui.SaoPalette palette, int left, int top, long kolBefore, long xpBefore, float k) {
        var labels = new ArrayList<String>(); var kinds = new ArrayList<RewardChestPaint.Chip>();
        long kol = kolBalance(), xp = xpBalance();
        if (kol >= 0) { labels.add(String.format("%,d", kolBefore >= 0 ? Math.round(kolBefore + (kol - kolBefore) * (double) k) : kol)); kinds.add(RewardChestPaint.Chip.COST); }
        if (xp >= 0) { labels.add(String.format("%,d", xpBefore >= 0 ? Math.round(xpBefore + (xp - xpBefore) * (double) k) : xp)); kinds.add(RewardChestPaint.Chip.XP); }
        if (!labels.isEmpty()) { RewardChestPaint.balance(surface, palette, left + PANEL_WIDTH - 8, top + 8, labels, kinds); }
    }
    /**
     * Another chest open the server would accept: an OFFERED chest operation of this run flagged "repeatable" with the same
     * tier, while the 珂尔 balance is known and covers its cost. Angry's server makes one CHEST operation per player per run
     * and never sends "repeatable", so this stays null and 长按再开一次 stays hidden.
     */
    private CompoundTag reopenOffer(String tier) {
        if (!tierContext.isEmpty()) { return null; }
        if (ClientState.waiting()) { return null; }
        long kol = kolBalance();
        for (Tag value : offers()) {
            var tag = (CompoundTag) value;
            if (!tag.getString("kind").equals("CHEST") || !tag.getString("state").equals("OFFERED") || !tag.getBoolean("repeatable") || offer.equals(ClientState.uuid(tag, "id"))) { continue; }
            for (Tag c : tag.getList("choices", Tag.TAG_COMPOUND)) {
                var choiceTag = (CompoundTag) c;
                if (choiceTag.getString("id").equals(tier) && !choiceTag.getBoolean("requires_command_preview") && kol >= 0 && kol + choiceTag.getLong("kol") >= 0) { return tag; }
            }
        }
        return null;
    }
    /** The next chest's cost for the confirm ("150 珂尔"), or its free label; empty when unknown. */
    private String againCost(CompoundTag next, String tier) {
        for (Tag c : next.getList("choices", Tag.TAG_COMPOUND)) {
            var tag = (CompoundTag) c; if (!tag.getString("id").equals(tier)) { continue; }
            return tag.getLong("kol") < 0 ? Component.translatable("saodg.reward.again_cost", -tag.getLong("kol")).getString() : Component.translatable("saodg.reward.chest_free").getString();
        }
        return "";
    }
    /** Pointer in screen pixels, for the confirm's hover. */
    private final double[] mouseXY = new double[2];
    @Override public void mouseMoved(double x, double y) {
        mouseXY[0] = x; mouseXY[1] = y;
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.MOVE, x, y, 0, 0, 0, 0, 0, (char) 0))) { return; }
        super.mouseMoved(x / scale, y / scale);
    }
    /** 开启 on the 再开一次 confirm (or Enter): the same request as the completed hold. */
    private void confirmAgain() {
        if (!again.confirm() || opening == null) { return; }
        var next = reopenOffer(opening.clock().spec().tier());
        if (next != null) { againRing = 0; reopen(next, opening.clock().spec().tier()); } // click + 开启: there was no hold ring
    }
    /**
     * 长按再开一次 completed: the next chest of the same tier, claimed exactly like the first. The finished result stays up
     * (ring full) while the request is out; the grant carries on from it at its height, the old result fading over the burst.
     */
    /** The 再开一次 ring as the request left: 1 after the hold, 0 after click + 开启. */
    private float againRing = 1;
    private void reopen(CompoundTag next, String tier) {
        var prev = opening.armed(); again.cancel();
        offer = ClientState.uuid(next, "id"); choice = tier; confirm = false; rebuild();
        var c = capture();
        if (c == null) { opening = null; wellsAt = -1; sendClaim(); return; }
        armed = new Armed(c.spec().again(prev.spec().finalHeight()), c.items(), c.chest(), c.otherChests(), prev.scale(), prev.left(), prev.top(), prev.height(),
                new boolean[] {ClientState.waiting()}, new long[] {-1}, kolBalance(), xpBalance());
        pendingPrior = prev; claim();
        if (armed == null) { dropPending(); }
    }
    /** The result shown while a 长按再开一次 request is out (null otherwise). */
    private Armed pendingPrior;
    /** The 再开一次 request failed: close the old result so the tier screen and his notice show. */
    private void dropPending() { pendingDirect = false; if (pendingPrior != null) { pendingPrior = null; opening = null; wellsAt = -1; } }
    /** 跳过动画 on: 选择 sent the request straight away; the grant fades the claim screen out under the flash. */
    private boolean pendingDirect;
    /** The claim screen's last drawn window height and notice lines: a direct opening starts from them (no step). */
    private float lastWindowHeight = 294; private List<String> lastLines = List.of();
    /** The claim screen as it stands, for the direct opening to fade out. */
    private RewardOpening.Leaving leaving() {
        var tabs = new ArrayList<String>(); int tab = -1;
        for (var child : children()) { if (child instanceof RewardButton b && b.key().startsWith("saodg.reward.kind.")) { if (b.selected) { tab = tabs.size(); } tabs.add(b.getMessage().getString()); } }
        String subtitle = offers().size() == 1 ? Component.translatable(!tierContext.isEmpty() ? "saodg.reward.one_per_run" : chest() ? "saodg.reward.choose_tier" : "saodg.reward.kind.base").getString() : null;
        return new RewardOpening.Leaving(tabs, tab, subtitle, Component.translatable("saodg.reward.preview").getString(), Component.translatable(ChestStage.selectKey(SKIP.quick())).getString(),
                Component.translatable("saodg.reward.close").getString(), lastLines, panelHeight);
    }
    /** The claim request, exactly as the old 确认领取所选档位 sent it. */
    private void sendClaim() {
        armOpening(); claim();
    }
    private void claim() {
        uiArmedPayload = new cn.saodg.client.view.UiData(payload());
        var current = selected(); ClientState.action(ClientAction.Kind.CLAIM, ClientState.uuid(current, "id"), current.getLong("revision"), choice);
        if (armed != null && ClientState.waiting()) { armed.sawWaiting()[0] = true; } else { armed = null; }
        confirm = false; rebuild();
    }
    /** 选择: stage the chosen tier (cards slide away, the chosen one lifts and waits). Sends nothing. */
    /**
     * 选择. 跳过动画 on: the open request goes at once (no lift, no wait, no hold) and the grant goes straight into the flash,
     * the claim screen fading out under it. Off: stage the card for the 1 s hold. The mode is the one saved when 选择 is
     * pressed; ticking the box later (staged, pending or mid-opening) only applies to the next opening.
     */
    private void select() {
        var captured = capture(); if (captured == null) { return; }
        if (stage.select(net.minecraft.Util.getMillis(), SKIP.quick(), reducedMotion())) {
            armed = new Armed(captured.spec().again(lastWindowHeight), captured.items(), captured.chest(), captured.otherChests(), captured.scale(), captured.left(), captured.top(), captured.height(),
                    new boolean[] {ClientState.waiting()}, new long[] {-1}, kolBalance(), xpBalance());
            pendingDirect = true; claim();
            if (armed == null) { pendingDirect = false; }
            return;
        }
        staging = new Armed(captured.spec().staged(true), captured.items(), captured.chest(), captured.otherChests(), captured.scale(), captured.left(), captured.top(), captured.height(),
                captured.sawWaiting(), captured.ackAt(), captured.kolBefore(), captured.xpBefore());
        stagedFrom = RewardChestPaint.claimWindowHeight(panelHeight, noticeLines().size()); // the height the claim screen had
        rebuild(); setFocused(null);
    }
    /** 返回 (or Esc) while staged: the card goes back down and the others slide in again. */
    private void stageBack() { if (stage.back(net.minecraft.Util.getMillis())) { rebuild(); } }
    /** The full hold on the lifted chest: the open request, exactly as before; the opening continues from the burst once granted. */
    private void sendStagedClaim() {
        var s = staging;
        armed = new Armed(s.spec(), s.items(), s.chest(), s.otherChests(), s.scale(), s.left(), s.top(), s.height(), new boolean[] {ClientState.waiting()}, new long[] {-1}, kolBalance(), xpBalance());
        claim();
    }

    private RewardButton text(Component label, int x, int y, int width, int height, boolean active, Runnable action) {
        var button = new RewardButton(x, y, width, height, label, ItemStack.EMPTY, false, List.of(), action);
        button.active = active; addRenderableWidget(button); return button;
    }
    private void pageArrows(int y, boolean back, boolean next, Runnable previous, Runnable following) {
        if (back) { text(Component.literal("‹"), left + 12, y, 20, 20, true, previous); }
        if (next) { text(Component.literal("›"), left + PANEL_WIDTH - 32, y, 20, 20, true, following); }
    }
    private static Component cost(CompoundTag payload) {
        return payload.getLong("kol") < 0 ? Component.translatable("saodg.reward.chest_cost", -payload.getLong("kol")) : Component.translatable("saodg.reward.chest_free");
    }
    /** Uses the original safe item/tag decoder; the returned stack is detached from all client state. */
    public static ItemStack uiItem(cn.saodg.client.view.UiData item) { return icon(item.copy()); }
    private static ItemStack icon(CompoundTag item) {
        try {
            var id = new ResourceLocation(item.getString("item"));
            if (!net.minecraftforge.registries.ForgeRegistries.ITEMS.containsKey(id)) { return new ItemStack(Items.BARRIER); }
            var stack = new ItemStack(net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(id), Math.max(1, item.getInt("count")));
            if (!item.getString("tag").isEmpty()) { stack.setTag(TagParser.parseTag(item.getString("tag"))); } return stack;
        } catch (Exception invalid) {
            cn.saodg.bootstrap.Saodg.LOGGER.debug("SAODG reward chest icon decode failed for item {}", item.getString("item"), invalid);
            return new ItemStack(Items.BARRIER);
        }
    }
    // ---------------- SAO paint (visual layer only) ----------------
    private long wellsAt = -1;
    private String wellsKey = "";
    /** Armed when the player presses 确认领取 on a chest; becomes the opening once the server's grant arrives. */
    private Armed armed;
    private Opening opening;
    private record Armed(RewardOpening.Spec spec, List<ItemStack> items, ItemStack chest, List<ItemStack> otherChests, float scale, int left, int top, int height, boolean[] sawWaiting, long[] ackAt, long kolBefore, long xpBefore) {}
    /** {@code prior}: the result this opening carries on from (长按再开一次), else null. */
    private record Opening(Armed armed, long start, long[] skipTo, long[] heard, Armed prior, OpeningClock clock, RewardOpening.Leaving leaving) {}

    private List<String> chipLines(CompoundTag payload, List<RewardChestPaint.Chip> kinds) {
        var chips = new ArrayList<String>(); chips.add(cost(payload).getString()); kinds.add(RewardChestPaint.Chip.COST);
        if (payload.getLong("xp") > 0) { chips.add(Component.translatable("saodg.reward.chest_xp", payload.getLong("xp")).getString()); kinds.add(RewardChestPaint.Chip.XP); }
        if (payload.getLong("kol") > 0) { chips.add(Component.translatable("saodg.reward.chest_kol", payload.getLong("kol")).getString()); kinds.add(RewardChestPaint.Chip.KOL); }
        return chips;
    }
    private static boolean reducedMotion() { return SaodgTheme.reducedMotion(); }

    /** Called just before the claim request leaves: remembers what the opening will show. Sends nothing. */
    private void armOpening() { armed = capture(); }
    /** What an opening of the selected tier will show, from the tier cards and wells on screen now; null when none. */
    private Armed capture() {
        if (!chest()) { return null; }
        RewardButton card = null; var wells = new ArrayList<float[]>(); var stacks = new ArrayList<ItemStack>(); var rare = new ArrayList<Boolean>();
        var others = new ArrayList<RewardOpening.Card>(); var otherIcons = new ArrayList<ItemStack>();
        for (var child : children()) {
            if (child instanceof RewardButton b && b.tier && b.selected) { card = b; }
            else if (child instanceof RewardButton b && b.tier) { others.add(cardOf(b)); otherIcons.add(b.icon.copy()); }
            else if (child instanceof RewardButton b && !b.tier && !b.icon.isEmpty()) { wells.add(new float[] {b.getX() + 5, b.getY() + 5}); stacks.add(b.icon.copy()); rare.add(b.rare); }
        }
        if (card == null) { return null; }
        var kinds = new ArrayList<RewardChestPaint.Chip>(); var chips = chipLines(payload(), kinds);
        var spec = RewardOpening.compose(cardOf(card), others, left, top, PANEL_WIDTH, panelHeight - 10, wells, chips, kinds, reducedMotion(), rare).quick(SKIP.quick());
        return new Armed(spec, stacks, card.icon.copy(), otherIcons, scale, left, top, panelHeight, new boolean[] {ClientState.waiting()}, new long[] {-1}, kolBalance(), xpBalance());
    }
    private static RewardOpening.Card cardOf(RewardButton b) {
        String key = b.key(), id = key.startsWith("saodg.reward.choice.") ? key.substring("saodg.reward.choice.".length()) : "";
        return new RewardOpening.Card(id, b.getMessage().getString(), b.getX(), b.getY(), b.getWidth(), b.getHeight());
    }
    /** Watches the armed claim: the grant (notice saodg.reward.applied) starts the opening; anything else drops it and his notice shows. */
    private void watchOpening() {
        if (armed == null) { dropPending(); return; }
        if (opening != null && pendingPrior == null) { return; }
        if (ClientState.waiting()) { armed.sawWaiting()[0] = true; return; }
        if (!armed.sawWaiting()[0]) { armed = null; dropPending(); return; }
        long now = net.minecraft.Util.getMillis(); String notice = root().getString("notice");
        if (notice.equals("saodg.reward.applied")) {
            uiOpeningPayload = uiArmedPayload;
            var granted = armed.spec(); RewardOpening.Leaving left = null; // the mode saved at 选择 / 再开一次 holds (ticking later is for the next one)
            if (pendingDirect) { granted = granted.again(lastWindowHeight); left = leaving(); pendingDirect = false; } // starts at the claim screen's last height
            opening = new Opening(armed, now, new long[] {-1}, new long[] {0}, pendingPrior, new OpeningClock(granted), left); armed = null; pendingPrior = null; stage.reset(); staging = null; rebuild(); return; }
        if (!notice.isEmpty()) { armed = null; dropPending(); return; }
        if (armed.ackAt()[0] < 0) { armed.ackAt()[0] = now; } else if (now - armed.ackAt()[0] > 1500) { armed = null; dropPending(); }
    }
    private long openingTime(long now) { return opening.skipTo()[0] >= 0 ? opening.skipTo()[0] : opening.clock().time(now - opening.start()); }
    /** 跳过动画 clicked during the opening: only the saved mode changes, for the next opening; nothing on screen changes now. */
    private void toggleSkipDuringOpening() { SKIP.toggle(); }
    /** Click / Esc: skip to the result, then close the result. */
    private void advanceOpening() {
        long end = opening.clock().end(), t = openingTime(net.minecraft.Util.getMillis());
        if (t < end) { opening.skipTo()[0] = end; } else { opening = null; wellsAt = -1; }
    }
    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.KEY, 0, 0, 0, 0, key, scan, modifiers, (char) 0))) { return true; }
        if (opening != null && again.confirming()) { // the 再开一次 confirm: Enter = 开启, Esc = 取消
            if (key == 257 || key == 335) { confirmAgain(); return true; }
            if (key == 256) { again.cancel(); return true; }
        }
        if (opening != null && (key == 256 || key == 257 || key == 32)) { if (pendingPrior == null) { advanceOpening(); } return true; }
        if (staged()) {
            if (key == 256) { stageBack(); return true; } // Esc while staged is 返回 (and does nothing once the request is out)
            // Enter / Space with no button focused holds the chest, like the mouse
            if (holdKey(key) && getFocused() == null) { stage.press(net.minecraft.Util.getMillis()); return true; }
        }
        return super.keyPressed(key, scan, modifiers);
    }
    @Override public boolean keyReleased(int key, int scan, int modifiers) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.KEY_RELEASE, 0, 0, 0, 0, key, scan, modifiers, (char) 0))) { return true; }
        if (holdKey(key)) { stage.release(net.minecraft.Util.getMillis()); }
        return super.keyReleased(key, scan, modifiers);
    }
    private boolean staged() { return opening == null && staging != null && stage.staged(); }
    private static boolean holdKey(int key) { return key == 257 || key == 335 || key == 32; }

    /** SAO reward window: title band, see-through body, footer band only as tall as the claim row (and his notice). */
    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        var palette = SaodgTheme.palette(); long now = net.minecraft.Util.getMillis(); if (opened == 0) { opened = now; }
        watchOpening();
        if (staged()) {
            if (stage.settleBack(now)) { staging = null; rebuild(); }
            else if (stage.fire(now)) { sendStagedClaim(); }
            // the request was refused or never went out: the card goes back to the tiers and his notice shows
            if (stage.sent() && armed == null && opening == null) { stage.reset(); staging = null; rebuild(); }
        }
        // The lifted card and the opening stay this host's own painters; only the choosing page goes through the seam.
        if (opening == null && !staged() && ui.render(graphics, mouseX, mouseY, partial)) { return; }
        var surface = new GuiSurface(graphics);
        if (minecraft != null && minecraft.level != null) { SaoPainter.backdrop(surface, palette, width, height, SaoPainter.fadeIn(now - opened)); surface.flush(); }
        else { renderBackground(graphics); }
        if (opening != null) { renderOpening(graphics, surface, palette, now); return; }
        if (staged()) { renderStaged(graphics, surface, palette, mouseX, mouseY, partial, now); return; }
        graphics.pose().pushPose(); graphics.pose().scale(scale, scale, 1);
        int mx = (int) (mouseX / scale), my = (int) (mouseY / scale), center = left + PANEL_WIDTH / 2;
        boolean waiting = ClientState.waiting();
        var payload = payload();
        // 跳过动画 sent: no waiting line (and so no window step) until the grant; a timeout or any other notice still shows
        var lines = cn.saodg.client.ui.ChestStage.claimNoticeShown(pendingDirect, waiting, ClientState.timedOut()) ? noticeLines() : List.<String>of();
        int windowHeight = RewardChestPaint.claimWindowHeight(panelHeight, lines.size());
        lastWindowHeight = windowHeight; lastLines = List.copyOf(lines);
        RewardChestPaint.window(surface, palette, left, top, PANEL_WIDTH, windowHeight, top + panelHeight - 66, now - opened, now);
        surface.flush();
        RewardChestPaint.titleMarks(surface, palette, center, top + 12, cn.saodg.client.ui.type.SaoType.heading(font).width(title)); surface.flush();
        graphics.drawString(cn.saodg.client.ui.type.SaoType.heading(font), title, center - cn.saodg.client.ui.type.SaoType.heading(font).width(title) / 2, top + 12, palette.title(), false);
        if (chest()) { balanceChips(surface, palette, left, top, -1, -1, 1); surface.flush(); }
        if (offers().size() == 1) { RewardChestPaint.subtitle(surface, palette, Component.translatable(!tierContext.isEmpty() ? "saodg.reward.one_per_run" : chest() ? "saodg.reward.choose_tier" : "saodg.reward.kind.base").getString(), center, top + 43); }
        int accent = RewardChestPaint.glow(chest() ? choice : "");
        if (chest() && !selected().isEmpty()) { RewardChestPaint.stage(surface, palette, left + 6, top + 62, PANEL_WIDTH - 12, 66, accent, now); }
        float tx0 = Float.MAX_VALUE, ty0 = Float.MAX_VALUE, tx1 = -Float.MAX_VALUE, ty1 = -Float.MAX_VALUE;
        for (var child : children()) { if (child instanceof RewardButton b && !b.tier && !b.icon.isEmpty()) {
            tx0 = Math.min(tx0, b.getX()); ty0 = Math.min(ty0, b.getY()); tx1 = Math.max(tx1, b.getX() + b.getWidth()); ty1 = Math.max(ty1, b.getY() + b.getHeight()); } }
        if (tx1 > tx0) { RewardChestPaint.tray(surface, palette, tx0 - 4, ty0 + 1, tx1 + 4, ty1 - 1, accent); }
        String key = offer + ":" + choice + ":" + itemPage;
        if (!key.equals(wellsKey)) { wellsKey = key; wellsAt = now; }
        if (!payload.isEmpty()) {
            RewardChestPaint.section(surface, palette, Component.translatable("saodg.reward.preview").getString(), left + 16, top + (chest() ? 128 : 60), PANEL_WIDTH - 32);
            var kinds = new ArrayList<RewardChestPaint.Chip>(); var chips = chipLines(payload, kinds);
            // Every chip keeps its whole value: a row wider than the window shrinks about its centre (the vanilla UiText rule).
            float total = -5; for (String chip : chips) { total += RewardChestPaint.chipWidth(surface, chip) + 5; }
            float fit = Math.min(1, (PANEL_WIDTH - 32) / Math.max(1F, total)); int chipsY = top + panelHeight - 84;
            graphics.pose().pushPose(); graphics.pose().translate(center, chipsY + 7, 0); graphics.pose().scale(fit, fit, 1); graphics.pose().translate(-center, -chipsY - 7, 0);
            RewardChestPaint.summary(surface, palette, chips, kinds, center, chipsY, 1); surface.flush();
            graphics.pose().popPose();
        }
        if (selected().isEmpty()) { SaoPainter.empty(surface, palette, center, top + 96, Component.translatable("saodg.reward.chest_empty").getString()); }
        if (!lines.isEmpty()) { RewardChestPaint.notice(surface, palette, lines, center, top + panelHeight - 30, waiting && !ClientState.timedOut(), now); }
        surface.flush();
        int order = 0; for (var child : children()) { if (child instanceof RewardButton b && !b.tier && !b.icon.isEmpty()) { b.order = order++; } }
        super.render(graphics, mx, my, partial); graphics.pose().popPose();
        boolean hinted = false;
        for (var child : children()) { if (child instanceof RewardButton button
                && mx >= button.getX() && mx < button.getX() + button.getWidth() && my >= button.getY() && my < button.getY() + button.getHeight()) {
            var hintLines = new ArrayList<net.minecraft.util.FormattedCharSequence>(); for (var line : button.tooltip) { hintLines.add(line.getVisualOrderText()); }
            // A caption the SAO row or card had to cut short shows whole in the hint.
            if (hintLines.isEmpty() && button.labelCut()) { hintLines.add(button.getMessage().getVisualOrderText()); }
            if (!hintLines.isEmpty()) { SaoHint.render(graphics, hintLines, mouseX, mouseY); hinted = true; }
        } }
        // A notice longer than its two lines ends in "…"; the whole text shows in the hint under the pointer.
        if (!hinted && !lines.isEmpty() && noticeCut() && mx >= left + 12 && mx < left + PANEL_WIDTH - 12 && my >= top + panelHeight - 30 && my < top + panelHeight - 4) {
            SaoHint.render(graphics, font.split(Component.translatable(noticeKey()), Math.max(80, Math.min(360, width - 24))), mouseX, mouseY);
        }
    }

    /** The claim page's notice lines, cut as the host cuts them; empty while a quick opening waits for its grant. */
    public List<String> uiNotice() {
        return cn.saodg.client.ui.ChestStage.claimNoticeShown(pendingDirect, ClientState.waiting(), ClientState.timedOut()) ? noticeLines() : List.of();
    }
    private String noticeKey() {
        boolean waiting = ClientState.waiting();
        String notice = waiting ? ClientState.timedOut() ? "saodg.ui.action_timeout" : "saodg.ui.action_pending" : root().getString("notice");
        if (selected().getString("state").equals("QUARANTINED")) { notice = "saodg.reward.state.quarantined"; }
        else if (!tierContext.isEmpty() && !selected().getString("selected").isEmpty() && !tierContext.equals(selected().getString("selected"))) { notice = "saodg.reward.other_tier_locked"; }
        else if (payload().getBoolean("requires_command_preview")) { notice = "saodg.ui.use_command_preview"; }
        return notice;
    }
    private boolean noticeCut() { String notice = noticeKey(); return !notice.isEmpty() && font.split(Component.translatable(notice), PANEL_WIDTH - 48).size() > 2; }
    private List<String> noticeLines() {
        String notice = noticeKey();
        var lines = new ArrayList<String>();
        if (!notice.isEmpty()) { for (var text : font.split(Component.translatable(notice), PANEL_WIDTH - 48)) { if (lines.size() == 2) { break; } var b = new StringBuilder(); text.accept((i, st, cp) -> { b.appendCodePoint(cp); return true; }); lines.add(b.toString()); } }
        if (noticeCut()) {
            // The second line ends in "…" so a cut notice reads as cut (its whole text is in the hint).
            String last = lines.get(1); while (!last.isEmpty() && font.width(last + "…") > PANEL_WIDTH - 48) { last = last.substring(0, last.length() - 1); }
            lines.set(1, last + "…");
        }
        return lines;
    }

    /**
     * Staged: the chosen card lifted in the middle of the window, waiting for 长按宝箱开启; the hold plays the charge (ring,
     * pump, shake, darkening). Only 返回 / 关闭 (and 跳过动画) stay live underneath.
     */
    private void renderStaged(GuiGraphics graphics, GuiSurface surface, cn.saodg.client.ui.SaoPalette palette, int mouseX, int mouseY, float partial, long now) {
        var a = staging; var spec = a.spec();
        graphics.pose().pushPose(); graphics.pose().scale(a.scale(), a.scale(), 1);
        int mx = (int) (mouseX / a.scale()), my = (int) (mouseY / a.scale()), center = a.left() + PANEL_WIDTH / 2;
        // one fixed height (the opening's start height), so neither a notice nor the grant moves the window's bottom;
        // once the request is out the charged chest is the feedback: no pending line that would vanish at the grant
        var lines = !stage.sent() || ClientState.timedOut() ? noticeLines() : List.<String>of();
        if (lines.size() > 1) {
            // One line here: it ends in "…" so a cut notice reads as cut.
            String first = lines.get(0); while (!first.isEmpty() && font.width(first + "…") > PANEL_WIDTH - 48) { first = first.substring(0, first.length() - 1); }
            lines = List.of(first + "…");
        }
        int windowHeight = RewardOpening.stagedHeight(spec, stagedFrom, stage.lift(now)); // eased over the lift, no step at 选择
        RewardChestPaint.window(surface, palette, a.left(), a.top(), PANEL_WIDTH, windowHeight, a.top() + a.height() - 66, now - opened, now);
        surface.flush();
        RewardChestPaint.titleMarks(surface, palette, center, a.top() + 12, cn.saodg.client.ui.type.SaoType.heading(font).width(title)); surface.flush();
        graphics.drawString(cn.saodg.client.ui.type.SaoType.heading(font), title, center - cn.saodg.client.ui.type.SaoType.heading(font).width(title) / 2, a.top() + 12, palette.title(), false);
        balanceChips(surface, palette, a.left(), a.top(), -1, -1, 1); surface.flush();
        String hint = stage.hint(now) ? Component.translatable("saodg.reward.chest_hold_hint").getString() : null;
        var sprites = RewardOpening.staged(surface, palette, spec, stage.lift(now), stage.returning(), stage.charge(now), stage.ring(now), hint, now, now);
        surface.flush();
        drawSprites(graphics, a, sprites, now);
        if (!lines.isEmpty()) { RewardChestPaint.notice(surface, palette, lines, center, a.top() + a.height() - 30, ClientState.waiting() && !ClientState.timedOut(), now); surface.flush(); }
        super.render(graphics, mx, my, partial);
        graphics.pose().popPose();
    }
    /** The stack count over a 16-unit icon at (x, y), in the chips' SAO numerals, above the item at {@code z}. */
    private static void count(GuiGraphics graphics, net.minecraft.world.item.ItemStack stack, float x, float y, double z, float opacity) {
        if (stack.getCount() <= 1) { return; }
        graphics.pose().pushPose(); graphics.pose().translate(0, 0, z);
        var surface = new GuiSurface(graphics); cn.saodg.client.ui.ItemCount.paint(surface, x, y, String.valueOf(stack.getCount()), opacity); surface.flush();
        graphics.pose().popPose();
    }
    /** Angry's chest models for the chest sprites, item stacks for the rest. */
    private void drawSprites(GuiGraphics graphics, Armed a, List<RewardOpening.Sprite> sprites, long now) {
        var spec = a.spec();
        for (var sprite : sprites) {
            if (sprite.item() < 0) { // Angry's chest models: the chosen tier closed / open, or a card sliding away
                boolean open = sprite.item() == RewardOpening.OPEN_CHEST; String tier = sprite.item() == -1 || open ? spec.tier() : spec.others().get(-2 - sprite.item()).tier();
                ChestModels.draw(graphics, tier, open, sprite.cx(), sprite.cy(), 16 * sprite.scale(), sprite.item() < -1 && !open ? ChestModels.sway(tier, now) : 0);
                continue;
            }
            var stack = a.items().get(sprite.item());
            graphics.pose().pushPose(); graphics.pose().translate(sprite.cx(), sprite.cy(), 50); graphics.pose().scale(sprite.scale(), sprite.scale(), 1);
            graphics.renderItem(stack, -8, -8); graphics.pose().popPose();
            if (sprite.count()) {
                var origin = spec.wells().get(sprite.item());
                cn.saodg.client.ui.ItemCount.draw(() -> graphics.renderItemDecorations(font, stack, (int) origin[0], (int) origin[1], ""),
                        z -> count(graphics, stack, origin[0], origin[1], z, 1));
            }
        }
    }

    /** The opening, drawn in the window as it stood when 确认领取 was pressed; his widgets wait underneath until it is closed. */
    private void renderOpening(GuiGraphics graphics, GuiSurface surface, cn.saodg.client.ui.SaoPalette palette, long now) {
        var a = opening.armed(); var spec = opening.clock().spec(); long t = openingTime(now); // spec and t on the opening's clock (quick after a skip)
        // a rare find lands: vanilla chime as the UI cue (SAODG ships no sounds of its own); skipped past, it stays quiet
        if (opening.skipTo()[0] < 0 && !spec.reduced()) {
            for (long land : RewardOpening.rareLandings(spec)) {
                if (opening.heard()[0] < land && land <= t && minecraft != null) {
                    minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.AMETHYST_BLOCK_CHIME, 1.25F, 1.0F));
                    minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.PLAYER_LEVELUP, 1.6F, .35F));
                }
            }
        }
        opening.heard()[0] = t;
        graphics.pose().pushPose(); graphics.pose().scale(a.scale(), a.scale(), 1);
        int center = a.left() + PANEL_WIDTH / 2, windowHeight = RewardOpening.windowHeight(spec, t);
        RewardChestPaint.window(surface, palette, a.left(), a.top(), PANEL_WIDTH, windowHeight, a.top() + windowHeight, 10_000, now);
        RewardChestPaint.titleMarks(surface, palette, center, a.top() + 12, cn.saodg.client.ui.type.SaoType.heading(font).width(title)); surface.flush();
        graphics.drawString(cn.saodg.client.ui.type.SaoType.heading(font), title, center - cn.saodg.client.ui.type.SaoType.heading(font).width(title) / 2, a.top() + 12, palette.title(), false);
        // 跳过动画 stays in the title bar through the opening and the result (clickable there too), as on the claim screen
        RewardChestPaint.tick(surface, palette, a.left() + 10, a.top() + 11, SKIP.quick(), false); surface.flush();
        graphics.drawString(font, Component.translatable("saodg.reward.skip_anim"), a.left() + 23, a.top() + 12, palette.muted(), false);
        balanceChips(surface, palette, a.left(), a.top(), a.kolBefore(), a.xpBefore(),
                spec.reduced() || opening.skipTo()[0] >= 0 ? 1 : RewardChestPaint.ease(opening.clock().count(now - opening.start())));
        var handed = List.<RewardOpening.Sprite>of();
        if (opening.prior() != null) { handed = RewardOpening.handover(surface, palette, opening.prior().spec(), spec, t, againRing, now); } // 再开一次: the old result fades out
        // staged: 返回 / 关闭 and their band fade out over the burst instead of vanishing at the grant
        else if (opening.leaving() != null) { handed = RewardOpening.leave(surface, palette, spec, opening.leaving(), t, now); } // 跳过动画: the claim screen fades out under the flash
        else { RewardOpening.footer(surface, palette, spec, t, a.height(), Component.translatable("saodg.reward.chest_back").getString(), Component.translatable("saodg.reward.close").getString()); }
        var sprites = new ArrayList<>(RewardOpening.paint(surface, palette, spec, t, now));
        if ((opening.prior() != null || opening.leaving() != null) && RewardOpening.priorChest(spec, t)) { sprites.removeIf(x -> x.item() == -1); }
        var next = t >= RewardOpening.end(spec) ? reopenOffer(spec.tier()) : null;
        if (pendingPrior != null) { RewardOpening.reopen(surface, palette, spec, "", againRing, now); } // the request is out: the ring as it stood (full after the hold, none after 开启)
        else if (next != null) {
            boolean quick = SKIP.quick();
            String hint = again.confirming() ? "" : Component.translatable(quick ? "saodg.reward.open_again_click" : "saodg.reward.open_again").getString();
            RewardOpening.reopen(surface, palette, spec, hint, again.progress(now), now);
            if (again.confirming()) {
                var box = RewardOpening.confirmBox(spec); float mx = (float) (mouseXY[0] / a.scale()), my = (float) (mouseXY[1] / a.scale());
                RewardOpening.confirm(surface, palette, spec, Component.translatable("saodg.reward.again_title").getString(), againCost(next, spec.tier()),
                        Component.translatable("saodg.reward.again_ok").getString(), Component.translatable("saodg.reward.again_cancel").getString(), box.onOk(mx, my), box.onCancel(mx, my), now);
            }
            if (again.update(now)) { surface.flush(); graphics.pose().popPose(); againRing = 1; reopen(next, spec.tier()); return; }
        } else { again.cancel(); }
        surface.flush();
        if (!handed.isEmpty()) {
            var from = opening.prior() != null ? opening.prior() : a; var wells = opening.prior() != null ? from.spec().wells() : spec.fromWells();
            drawSprites(graphics, from, handed, now);
            // their count labels fade with them (vanilla decorations cannot fade)
            int alpha = Math.round(255 * RewardOpening.handoverAlpha(spec, t));
            if (alpha > 4) {
                for (var x : handed) {
                    if (x.item() < 0) { continue; }
                    var stack = from.items().get(x.item()); var w = wells.get(x.item());
                    count(graphics, stack, w[0], w[1], cn.saodg.client.ui.ItemCount.Z, alpha / 255F);
                }
            }
        }
        drawSprites(graphics, a, sprites, now);
        // the flash's white-out over the chest, in front of the 3D model, hides the closed-to-open swap
        graphics.pose().pushPose(); graphics.pose().translate(0, 0, 400); RewardOpening.over(surface, palette, spec, t, now); surface.flush(); graphics.pose().popPose();
        graphics.pose().popPose();
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.CLICK, x, y, 0, 0, button, 0, 0, (char) 0))) { return true; }
        if (opening != null) {
            var spec = opening.clock().spec(); float sx = (float) (x / opening.armed().scale()), sy = (float) (y / opening.armed().scale());
            float ax = opening.armed().left(), ay = opening.armed().top();
            if (button == 0 && sx >= ax + 10 && sx < ax + 64 && sy >= ay + 10 && sy < ay + 21) { toggleSkipDuringOpening(); return true; } // 跳过动画
            if (pendingPrior != null) { return true; }
            if (again.confirming()) { // 开启 sends; 取消 or a click anywhere else closes it, sending nothing
                var box = RewardOpening.confirmBox(spec);
                if (button == 0 && box.onOk(sx, sy)) { confirmAgain(); } else if (button != 0 || !box.inside(sx, sy) || box.onCancel(sx, sy)) { again.cancel(); }
                return true;
            }
            boolean onEmblem = Math.hypot(sx - spec.cx(), sy - spec.cy()) < 38;
            if (button == 0 && onEmblem && openingTime(net.minecraft.Util.getMillis()) >= opening.clock().end() && reopenOffer(spec.tier()) != null) {
                again.press(net.minecraft.Util.getMillis(), SKIP.quick()); return true; // 跳过动画 on: a click opens the confirm
            }
            advanceOpening(); return true;
        }
        if (staged()) {
            // 长按宝箱开启: the hold is on the lifted card itself; the press alone sends nothing
            float sx = (float) (x / staging.scale()), sy = (float) (y / staging.scale());
            if (button == 0 && RewardOpening.onLifted(staging.spec(), sx, sy)) { setFocused(null); stage.press(net.minecraft.Util.getMillis()); return true; }
            return super.mouseClicked(sx, sy, button);
        }
        return super.mouseClicked(x / scale, y / scale, button);
    }
    @Override public boolean mouseReleased(double x, double y, int button) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.RELEASE, x, y, 0, 0, button, 0, 0, (char) 0))) { return true; }
        if (button == 0) { stage.release(net.minecraft.Util.getMillis()); again.release(net.minecraft.Util.getMillis()); }
        return super.mouseReleased(x / scale, y / scale, button);
    }

    /** 跳过动画: a small SAO tick in the title bar; on, the opening plays the quick version. Saved per player in the client config. */
    private final class SkipTick extends AbstractButton {
        SkipTick(int x, int y) { super(x, y, 54, 11, Component.translatable("saodg.reward.skip_anim")); }
        @Override public void onPress() { SKIP.toggle(); }
        @Override protected void renderWidget(GuiGraphics graphics, int x, int y, float partial) {
            var palette = SaodgTheme.palette(); var surface = new GuiSurface(graphics);
            RewardChestPaint.tick(surface, palette, getX(), getY() + 1, SKIP.quick(), isHoveredOrFocused()); surface.flush();
            graphics.drawString(font, getMessage(), getX() + 13, getY() + 2, isHoveredOrFocused() ? palette.title() : palette.muted(), false);
        }
        @Override protected void updateWidgetNarration(net.minecraft.client.gui.narration.NarrationElementOutput output) { defaultButtonNarrationText(output); }
    }

    private final class RewardButton extends AbstractButton {
        final ItemStack icon;
        final boolean tier;
        final List<Component> tooltip;
        final Runnable action;
        boolean selected;
        /** Paint only: the item only drops by chance (payload "rare"); it lands last in the opening. */
        boolean rare;
        /** Paint only: this reward well's place in the light-up run. */
        int order;
        RewardButton(int x, int y, int width, int height, Component label, ItemStack icon, boolean tier, List<Component> tooltip, Runnable action) {
            super(x, y, width, height, label); this.icon = icon; this.tier = tier; this.tooltip = List.copyOf(tooltip); this.action = action;
        }
        @Override public void onPress() { action.run(); }
        /** The SAO row (or tier card) had to cut its caption short; arrows draw no caption. */
        boolean labelCut() {
            String label = getMessage().getString();
            if (label.equals("‹") || label.equals("›") || !icon.isEmpty() && !tier) { return false; }
            int room = tier ? width - 8 : kindOf() == Kind.TAB ? width - 8 : width - 29;
            return font.width(label) > room;
        }
        private enum Kind { TAB, CLAIM, CLOSE }
        /** Paint role from the button's own caption key; nothing about the button's behaviour depends on it. */
        private String key() { return getMessage().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t ? t.getKey() : ""; }
        private Kind kindOf() {
            return switch (key()) { case "saodg.reward.close" -> Kind.CLOSE; case "saodg.ui.confirm_claim", "saodg.reward.chest_open", "saodg.reward.chest_select", "saodg.reward.chest_back", "saodg.reward.claim_base" -> Kind.CLAIM; default -> Kind.TAB; };
        }
        @Override protected void renderWidget(GuiGraphics graphics, int x, int y, float partial) {
            var palette = SaodgTheme.palette(); var surface = new GuiSurface(graphics); long now = net.minecraft.Util.getMillis(); Kind kind = kindOf();
            boolean hover = isHoveredOrFocused();
            if (icon.isEmpty()) {
                String label = getMessage().getString();
                SaoPainter.Role role = label.equals("‹") ? SaoPainter.Role.ARROW_LEFT : label.equals("›") ? SaoPainter.Role.ARROW_RIGHT
                        : kind == Kind.CLAIM ? SaoPainter.Role.PRIMARY : kind == Kind.CLOSE ? SaoPainter.Role.CLOSE : SaoPainter.Role.TAB;
                boolean keyboard = isFocused() && minecraft != null && minecraft.getLastInputType().isKeyboard();
                if (key().equals("saodg.reward.chest_select")) {
                    // 跳过动画 ticked: one click opens, so 选择 cross-fades to 开启 (and back when unticked).
                    long t = net.minecraft.Util.getMillis();
                    openMix = openMix < 0 ? (SKIP.quick() ? 1 : 0) : ChestStage.labelMix(openMix, SKIP.quick(), t - mixAt); mixAt = t;
                    SaoPainter.button(surface, palette, getX(), getY(), width, height, label, role, active, hover && active, keyboard, selected,
                            Component.translatable(ChestStage.selectKey(true)).getString(), openMix);
                } else { SaoPainter.button(surface, palette, getX(), getY(), width, height, label, role, active, hover && active, keyboard, selected); }
                if (selected && role == SaoPainter.Role.PRIMARY) { RewardChestPaint.confirmHalo(surface, palette, getX(), getY(), width, height, now); }
                surface.flush(); return;
            }
            if (tier) {
                String id = key().startsWith("saodg.reward.choice.") ? key().substring("saodg.reward.choice.".length()) : "";
                boolean lit = hover && active;
                RewardChestPaint.tierCard(surface, palette, getX(), getY(), width, height, getMessage().getString(), id, selected, lit, active || selected, now, 1);
                surface.flush();
                float[] art = RewardChestPaint.tierArt(getX(), getY(), width, height, selected, lit, now);
                ChestModels.draw(graphics, id, false, art[0] + 16, art[1] + 16, 32, ChestModels.sway(id, now));
            } else {
                float k = RewardChestPaint.wellLight(order, wellsAt < 0 ? 10_000 : now - wellsAt);
                String tierId = choice.isEmpty() ? "" : choice;
                if (rare) { RewardChestPaint.goldWell(surface, palette, getX() + 5, getY() + 5, reducedMotion() ? 1 : k, isHovered); }
                else { RewardChestPaint.well(surface, palette, getX() + 5, getY() + 5, reducedMotion() ? 1 : k, isHovered, RewardChestPaint.glow(chest() ? tierId : "")); }
                surface.flush();
                if (reducedMotion() || k >= .35F) {
                    cn.saodg.client.ui.ItemCount.draw(() -> { graphics.renderItem(icon, getX() + 5, getY() + 5); graphics.renderItemDecorations(font, icon, getX() + 5, getY() + 5, ""); },
                            z -> count(graphics, icon, getX() + 5, getY() + 5, z, 1));
                }
            }
        }
        @Override protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }
    }
    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.DRAG, x, y, dx, dy, button, 0, 0, (char) 0))) { return true; }
        return super.mouseDragged(x, y, button, dx, dy);
    }
    @Override public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.SCROLL, mouseX, mouseY, 0, amount, 0, 0, 0, (char) 0))) { return true; }
        return super.mouseScrolled(mouseX, mouseY, amount);
    }
    @Override public boolean charTyped(char character, int modifiers) {
        if (ui.input(new cn.saodg.client.view.ScreenUi.Input(cn.saodg.client.view.ScreenUi.Event.CHARACTER, 0, 0, 0, 0, 0, 0, modifiers, character))) { return true; }
        return super.charTyped(character, modifiers);
    }
}
