package cn.saodg.client.ui.window;

import cn.saodg.client.RewardChestScreen;
import cn.saodg.client.ui.RewardChestPaint;
import cn.saodg.client.ui.SaoPalette;
import cn.saodg.client.view.ScreenUi;
import cn.saodg.client.view.UiControls.Entry;
import cn.saodg.client.view.UiData;
import cn.saodg.client.view.UiModels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.ArrayList;
import java.util.List;

/**
 * The reward chest's choosing page: its tiers as tiles with their chests floating, its preview as item tiles, its cost
 * as chips, its action and 关闭 centred at the foot. The lifted card and the opening stay the host's own painters.
 */
final class ChestWindow implements ScreenUi.Painter {
    private static final float TIER_W = 78, TIER_H = 56, ITEM = 26;
    private final WindowKit.Motion motion = new WindowKit.Motion();
    private final RewardChestScreen host;

    ChestWindow(Screen host) { this.host = (RewardChestScreen) host; }
    private static Component tr(String key, Object... args) { return Component.translatable(key, args); }
    private static boolean arrow(Entry entry) { String label = entry.label().getString(); return label.equals("‹") || label.equals("›"); }

    @Override public void render(ScreenUi.Frame frame, GuiGraphics g, int mx, int my, float partial) {
        var model = (UiModels.Chest) frame.model();
        var kit = new WindowKit(g, motion); var board = new Board(frame, mx, my, host.uiCoordinateScale());
        var selected = model.selectedOffer(); boolean chest = selected.text("kind").equals("CHEST");
        // The host's order: offer tabs, their arrows, tiers, their arrows, wells, their arrows, actions.
        var offers = new ArrayList<Entry>(); var tiers = new ArrayList<Entry>(); var wells = new ArrayList<Entry>(); var actions = new ArrayList<Entry>();
        List<Entry> offerArrows = new ArrayList<>(), tierArrows = new ArrayList<>(), wellArrows = new ArrayList<>();
        Entry close = null, skip = null;
        for (var entry : frame.entries()) {
            String key = entry.key();
            if (key.equals("saodg.reward.close")) { close = entry; }
            else if (key.equals("saodg.reward.skip_anim")) { skip = entry; }
            else if (arrow(entry)) { (!wells.isEmpty() ? wellArrows : !tiers.isEmpty() ? tierArrows : offerArrows).add(entry); }
            else if (key.startsWith("saodg.reward.kind.")) { offers.add(entry); }
            else if (key.startsWith("saodg.reward.choice.")) { tiers.add(entry); }
            else if (key.startsWith("saodg.")) { actions.add(entry); }
            else if (entry.type().endsWith("RewardButton")) { wells.add(entry); }
            else { actions.add(entry); }
        }
        var items = model.payload().rows("items");
        int rows = 0; for (var choice : model.choices().rows("choices")) { rows = Math.max(rows, Math.min(3, (choice.rows("items").size() + 6) / 7)); }
        rows = Math.max(rows, (wells.size() + 6) / 7);
        var notes = host.uiNotice(); var chips = chips(model.payload());
        String tierLabel = tr(!model.tierContext().isEmpty() ? "saodg.reward.one_per_run" : chest ? "saodg.reward.choose_tier" : "saodg.reward.kind.base").getString();
        boolean showTier = model.offers().rows("offers").size() == 1;

        int w = Math.min(WindowKit.SMALL_W, frame.width() - 2 * WindowKit.PAD);
        float need = WindowKit.HEAD + 6;
        if (!offers.isEmpty()) { need += WindowKit.BUTTON + 6; }
        if (showTier) { need += 17; }
        if (!tiers.isEmpty()) { need += TIER_H + 8; }
        if (!model.payload().empty()) { need += 17 + WindowKit.CHIP_H + 5; }
        need += rows * (ITEM + 3) + 3 + notes.size() * WindowKit.LINE + WindowKit.TAIL;
        if (selected.empty()) { need = Math.max(need, WindowKit.HEAD + 58 + WindowKit.TAIL); }
        int h = Math.min(frame.height() - 12, (int) Math.ceil(need));
        int x = (frame.width() - w) / 2, y = (frame.height() - h) / 2, pad = WindowKit.PAD;
        kit.window(x, y, w, h, WindowKit.HEAD, WindowKit.TAIL);
        kit.title("claim", frame.host().getTitle(), x + pad, y, WindowKit.HEAD);
        // Head right: 跳过动画 and the balances.
        float right = x + w - pad;
        if (skip != null) {
            float sw = 13 + kit.width(skip.label()), sy = y + (WindowKit.HEAD - 11) / 2F, sx = right - sw;
            board.place(skip, sx, sy, sw, 11);
            boolean over = board.hot(sx, sy, sw, 11);
            RewardChestPaint.tick(kit.s, kit.p, sx, sy + 1, model.state().preferences().quickOpening(), over);
            kit.text(skip.label(), sx + 13, sy + 2, over ? kit.p.title() : kit.p.muted());
            right = sx - 8;
        }
        var balances = new ArrayList<String>(); var kinds = new ArrayList<RewardChestPaint.Chip>();
        if (model.kolBalance() >= 0) { balances.add(String.format("%,d", model.kolBalance())); kinds.add(RewardChestPaint.Chip.COST); }
        if (model.xpBalance() >= 0) { balances.add(String.format("%,d", model.xpBalance())); kinds.add(RewardChestPaint.Chip.XP); }
        if (!balances.isEmpty() && chest) { RewardChestPaint.balance(kit.s, kit.p, right, y + (WindowKit.HEAD - 11) / 2F, balances, kinds); }

        float at = y + WindowKit.HEAD + 6;
        if (!offers.isEmpty()) {
            float total = 0; for (var entry : offers) { total += 92 + 4; }
            float ox = x + (w - total + 4) / 2F; var offerRows = model.offers().rows("offers");
            for (int i = 0; i < offers.size(); i++) {
                var entry = offers.get(i); int index = model.offerPage() * 2 + i;
                boolean open = index < offerRows.size() && offerRows.get(index).id("id").equals(selected.id("id"));
                board.plate(kit, entry, "claim", ox, at, 92, WindowKit.BUTTON, open); ox += 96;
            }
            arrows(kit, board, offerArrows, x + pad, x + w - pad, at, WindowKit.BUTTON);
            at += WindowKit.BUTTON + 6;
        }
        if (selected.empty()) {
            kit.badge("claim", x + w / 2F, at + 10, 9, false);
            String empty = tr("saodg.reward.chest_empty").getString();
            kit.text(empty, x + (w - kit.width(empty)) / 2F, at + 24, kit.p.muted());
        } else {
            if (showTier) { kit.section(tierLabel, x + pad, at, w - 2 * pad); at += 17; }
            if (!tiers.isEmpty()) {
                float total = tiers.size() * TIER_W + (tiers.size() - 1) * 5, tx = x + (w - total) / 2F; var choiceRows = model.choices().rows("choices");
                for (int i = 0; i < tiers.size(); i++) {
                    var entry = tiers.get(i); int index = model.tierPage() * 3 + i;
                    tier(kit, board, entry, model.choice(), index < choiceRows.size() ? choiceRows.get(index) : null, tx + i * (TIER_W + 5), at);
                }
                arrows(kit, board, tierArrows, x + pad - 6, x + w - pad + 6, at, TIER_H);
                at += TIER_H + 8;
            }
            if (!model.payload().empty()) { kit.section(tr("saodg.reward.preview").getString(), x + pad, at, w - 2 * pad); at += 17; }
            // Preview items, row by row, as the host deals them out; the frame's height holds for the tallest tier.
            float wellTop = at;
            for (int i = 0; i < wells.size(); i++) {
                int row = i / 7, columns = Math.min(7, wells.size() - row * 7), index = model.itemPage() * 21 + i;
                float bx = x + (w - columns * (ITEM + 3) + 3) / 2F + i % 7 * (ITEM + 3), by = wellTop + row * (ITEM + 3);
                well(kit, board, wells.get(i), index < items.size() ? items.get(index) : null, bx, by);
            }
            arrows(kit, board, wellArrows, x + pad - 6, x + w - pad + 6, wellTop, ITEM);
            at += rows * (ITEM + 3) + 3;
            if (!chips.isEmpty()) {
                float total = -3; for (String chip : chips) { total += kit.chipWidth(chip) + 3; }
                float cx = x + (w - total) / 2F;
                for (int i = 0; i < chips.size(); i++) { cx += kit.chip(chips.get(i), cx, at, i == 0 ? (kit.dark ? 0xFF5A4318 : 0xFFF7E4BB) : kit.chip, kit.p.ink()) + 3; }
                at += WindowKit.CHIP_H + 5;
            }
            for (String note : notes) { kit.text(note, x + (w - kit.width(note)) / 2F, at, kit.p.text(0xEFB978)); at += WindowKit.LINE; }
        }
        // 选择 / 开启 and 关闭 centred under the content.
        float fy = y + h - WindowKit.TAIL + (WindowKit.TAIL - WindowKit.BUTTON) / 2F, foot = 0;
        for (var entry : actions) { foot += kit.plateWidth(label(model, entry), "claim") + 5; }
        if (close != null) { foot += Math.max(70, kit.plateWidth(close.label(), null)); }
        float bx = x + (w - foot) / 2F;
        for (var entry : actions) {
            float bw = kit.plateWidth(label(model, entry), "claim"); board.place(entry, bx, fy, bw, WindowKit.BUTTON);
            boolean over = board.hot(bx, fy, bw, WindowKit.BUTTON);
            kit.plate(label(model, entry), "claim", bx, fy, bw, WindowKit.BUTTON, model.confirm() || entry.active() && (over || entry.focused()), entry.active(), over && entry.active() && Minecraft.getInstance().mouseHandler.isLeftPressed());
            bx += bw + 5;
        }
        if (close != null) { board.plate(kit, close, null, bx, fy, Math.max(70, kit.plateWidth(close.label(), null)), WindowKit.BUTTON, false); }
        board.finish(kit);
    }
    /** 跳过动画 on: one click opens, so 选择 reads 开启, as the host's own button does. */
    private static Component label(UiModels.Chest model, Entry entry) {
        return entry.key().equals("saodg.reward.chest_select") && model.state().preferences().quickOpening() ? tr("saodg.reward.chest_open") : entry.label();
    }
    private static List<String> chips(UiData payload) {
        var out = new ArrayList<String>(); if (payload.empty()) { return out; }
        out.add((payload.number("kol") < 0 ? tr("saodg.reward.chest_cost", -payload.number("kol")) : tr("saodg.reward.chest_free")).getString());
        if (payload.number("xp") > 0) { out.add(tr("saodg.reward.chest_xp", payload.number("xp")).getString()); }
        if (payload.number("kol") > 0) { out.add(tr("saodg.reward.chest_kol", payload.number("kol")).getString()); }
        return out;
    }
    private void tier(WindowKit kit, Board board, Entry entry, String choice, UiData row, float bx, float by) {
        String id = entry.key().substring("saodg.reward.choice.".length()); boolean selected = id.equals(choice), over = board.hot(bx, by, TIER_W, TIER_H);
        board.place(entry, bx, by, TIER_W, TIER_H);
        kit.s.fill(bx, by, bx + TIER_W, by + TIER_H, selected ? kit.p.amber() : entry.active() ? kit.plate : SaoPalette.alpha(kit.plate, .7F));
        if (over && !selected && entry.active()) { cn.saodg.client.ui.SaoPainter.outline(kit.s, bx, by, TIER_W, TIER_H, 1, kit.p.amber()); }
        float bob = selected && !kit.still ? (float) Math.sin(kit.seconds() * 2.4F) * 1.4F : 0;
        var stack = new ItemStack(cn.saodg.platform.forge.SaodgRegistries.rewardChestIcon(id));
        kit.flush(); kit.g.pose().pushPose(); kit.g.pose().translate(bx + TIER_W / 2 - 12, by + 6 + bob, 0); kit.g.pose().scale(1.5F, 1.5F, 1); kit.g.renderItem(stack, 0, 0); kit.g.pose().popPose();
        String label = entry.label().getString();
        kit.fit(label, bx + Math.max(2, (TIER_W - kit.width(label)) / 2), by + TIER_H - 14, TIER_W - 4, selected ? WindowKit.AMBER_INK : WindowKit.PLATE_INK);
        if (over && row != null) {
            board.hintLines(List.of(entry.label().getVisualOrderText(), (row.number("kol") < 0 ? tr("saodg.reward.chest_cost", -row.number("kol")) : tr("saodg.reward.chest_free")).getVisualOrderText()));
        }
    }
    private void well(WindowKit kit, Board board, Entry entry, UiData item, float bx, float by) {
        board.place(entry, bx, by, ITEM, ITEM);
        boolean over = board.hot(bx, by, ITEM, ITEM), rare = item != null && item.flag("rare");
        kit.s.fill(bx, by, bx + ITEM, by + ITEM, over ? 0x40F4A908 : rare ? 0x50F4C542 : kit.dark ? 0x60000000 : 0x24000000);
        if (rare) { cn.saodg.client.ui.SaoPainter.outline(kit.s, bx, by, ITEM, ITEM, .8F, SaoPalette.alpha(kit.p.amber(), kit.pulse(3))); }
        if (item == null) { return; }
        var stack = RewardChestScreen.uiItem(item);
        kit.flush(); int ix = Math.round(bx + 5), iy = Math.round(by + 5);
        kit.g.renderItem(stack, ix, iy); kit.g.renderItemDecorations(kit.font, stack, ix, iy);
        if (over) {
            var lines = new ArrayList<FormattedCharSequence>();
            for (var line : stack.getTooltipLines(Minecraft.getInstance().player, TooltipFlag.Default.NORMAL)) { lines.add(line.getVisualOrderText()); }
            if (item.flag("bound")) { lines.add(tr("saodg.reward.chest_bound").getVisualOrderText()); }
            board.hintLines(lines);
        }
    }
    /** Chevrons either side of the row they turn. */
    private void arrows(WindowKit kit, Board board, List<Entry> arrows, float left, float right, float rowY, float rowH) {
        for (var entry : arrows) {
            boolean forward = entry.label().getString().equals("›"); float bx = forward ? right - 14 : left, by = rowY + (rowH - 18) / 2;
            board.place(entry, bx, by, 14, 18);
            boolean over = board.hot(bx, by, 14, 18) && entry.active();
            kit.s.fill(bx, by, bx + 14, by + 18, over ? kit.p.amber() : kit.plate);
            kit.icon(forward ? "next" : "previous", bx + 7, by + 9, 5, over ? WindowKit.AMBER_INK : WindowKit.PLATE_INK);
        }
    }
    @Override public boolean input(ScreenUi.Frame frame, ScreenUi.Input input) { return false; }
}
