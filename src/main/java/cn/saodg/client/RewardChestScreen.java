package cn.saodg.client;

import cn.saodg.platform.forge.SaodgRegistries;
import cn.saodg.platform.forge.network.ClientAction;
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
    private static final int PANEL_WIDTH = 320, SLOT_SIZE = 26, ITEM_PAGE_SIZE = 21, TIER_PAGE_SIZE = 3, OFFER_PAGE_SIZE = 2;
    private final UUID runContext;
    private UUID offer = ClientState.EMPTY;
    private String choice = "", signature = "";
    private int tierPage, itemPage, offerPage;
    private boolean confirm;
    private float scale;
    private int left, top, panelHeight;

    public RewardChestScreen() {
        super(Component.translatable("saodg.reward.chest_title"));
        runContext = ClientState.uuid(ClientState.data().getCompound("run"), "id");
    }
    @Override public boolean isPauseScreen() { return false; }
    private CompoundTag root() { return ClientState.data(); }
    private ListTag offers() {
        var result = new ListTag();
        for (Tag value : root().getList("rewards", Tag.TAG_COMPOUND)) {
            var tag = (CompoundTag) value;
            if (runContext.equals(ClientState.EMPTY) || runContext.equals(ClientState.uuid(tag, "run"))) { result.add(tag); }
        }
        return result;
    }
    private CompoundTag selected() {
        for (Tag value : offers()) { var tag = (CompoundTag) value; if (offer.equals(ClientState.uuid(tag, "id"))) { return tag; } }
        return new CompoundTag();
    }
    private CompoundTag payload() {
        for (Tag value : selected().getList("choices", Tag.TAG_COMPOUND)) { var tag = (CompoundTag) value; if (choice.equals(tag.getString("id"))) { return tag; } }
        return new CompoundTag();
    }
    private boolean chest() { return selected().getString("kind").equals("CHEST"); }
    @Override protected void init() { rebuild(); ClientState.requestFull(); }
    private String signature() { return offers() + ":" + root().getString("notice") + ":" + ClientState.waiting(); }
    @Override public void tick() { if (!signature().equals(signature)) { confirm = false; rebuild(); } }

    private void rebuild() {
        clearWidgets(); var offers = offers();
        if (selected().isEmpty() && !offers.isEmpty()) {
            var candidate = offers.getCompound(0);
            for (Tag value : offers) { var tag = (CompoundTag) value; if (tag.getString("kind").equals("CHEST")) { candidate = tag; break; } }
            offer = ClientState.uuid(candidate, "id"); choice = ""; tierPage = itemPage = 0;
        }
        var selected = selected(); var choices = selected.getList("choices", Tag.TAG_COMPOUND);
        if (!selected.getString("selected").isEmpty()) { choice = selected.getString("selected"); }
        if (payload().isEmpty() && !choices.isEmpty()) { choice = choices.getCompound(0).getString("id"); }
        panelHeight = chest() ? 304 : 238;
        scale = Math.max(.1F, Math.min(1, Math.min((width - 12) / (float) PANEL_WIDTH, (height - 12) / (float) panelHeight)));
        left = (int) ((width / scale - PANEL_WIDTH) / 2); top = (int) ((height / scale - panelHeight) / 2);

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
                button.selected = choice.equals(id); button.active = selected.getString("selected").isEmpty() && !ClientState.waiting(); addRenderableWidget(button);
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
            button.active = false; addRenderableWidget(button);
        }
        if (items.size() > ITEM_PAGE_SIZE) { pageArrows(areaTop + 28, itemPage > 0, (itemPage + 1) * ITEM_PAGE_SIZE < items.size(), () -> { itemPage--; rebuild(); }, () -> { itemPage++; rebuild(); }); }

        if (!selected.isEmpty()) {
            boolean canClaim = !payload.isEmpty() && !payload.getBoolean("requires_command_preview")
                    && !selected.getString("state").equals("QUARANTINED") && !ClientState.waiting();
            String action = confirm ? "saodg.ui.confirm_claim" : chest() ? "saodg.reward.chest_open" : "saodg.reward.claim_base";
            text(Component.translatable(action), left + 46, top + panelHeight - 60, 140, 24, canClaim, () -> {
                if (!confirm) { confirm = true; rebuild(); return; }
                var current = selected(); ClientState.action(ClientAction.Kind.CLAIM, ClientState.uuid(current, "id"), current.getLong("revision"), choice);
                confirm = false; rebuild();
            }).selected = confirm;
            text(Component.translatable("saodg.reward.close"), left + 198, top + panelHeight - 60, 76, 24, true, this::onClose);
        } else { text(Component.translatable("saodg.reward.close"), left + 110, top + panelHeight - 60, 100, 24, true, this::onClose); }
        signature = signature();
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
    private static ItemStack icon(CompoundTag item) {
        try {
            var id = new ResourceLocation(item.getString("item"));
            if (!net.minecraftforge.registries.ForgeRegistries.ITEMS.containsKey(id)) { return new ItemStack(Items.BARRIER); }
            var stack = new ItemStack(net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(id), Math.max(1, item.getInt("count")));
            if (!item.getString("tag").isEmpty()) { stack.setTag(TagParser.parseTag(item.getString("tag"))); } return stack;
        } catch (Exception invalid) { return new ItemStack(Items.BARRIER); }
    }
    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        renderBackground(graphics); graphics.pose().pushPose(); graphics.pose().scale(scale, scale, 1);
        int mx = (int) (mouseX / scale), my = (int) (mouseY / scale), center = left + PANEL_WIDTH / 2;
        graphics.fillGradient(left, top, left + PANEL_WIDTH, top + panelHeight, 0xF01A2B3D, 0xF008101C);
        graphics.renderOutline(left, top, PANEL_WIDTH, panelHeight, 0xFF446376);
        graphics.hLine(left + 18, left + PANEL_WIDTH - 19, top + 1, 0xFF7DD9F0);
        graphics.drawCenteredString(font, title, center, top + 16, 0xEAFBFF);
        if (offers().size() == 1) { graphics.drawCenteredString(font, Component.translatable(chest() ? "saodg.reward.choose_tier" : "saodg.reward.kind.base"), center, top + 43, 0x86ABB9); }
        var payload = payload();
        if (!payload.isEmpty()) {
            graphics.drawCenteredString(font, Component.translatable("saodg.reward.preview"), center, top + (chest() ? 128 : 60), 0x86ABB9);
            var summary = Component.empty().append(cost(payload));
            if (payload.getLong("xp") > 0) { summary.append(" · ").append(Component.translatable("saodg.reward.chest_xp", payload.getLong("xp"))); }
            if (payload.getLong("kol") > 0) { summary.append(" · ").append(Component.translatable("saodg.reward.chest_kol", payload.getLong("kol"))); }
            UiText.centered(graphics, font, summary, center, top + panelHeight - 80, PANEL_WIDTH - 32, 0xD8BE86);
        }
        if (selected().isEmpty()) { graphics.drawCenteredString(font, Component.translatable("saodg.reward.chest_empty"), center, top + 110, 0xB9D6E2); }
        String notice = ClientState.waiting() ? ClientState.timedOut() ? "saodg.ui.action_timeout" : "saodg.ui.action_pending" : root().getString("notice");
        if (selected().getString("state").equals("QUARANTINED")) { notice = "saodg.reward.state.quarantined"; }
        else if (payload.getBoolean("requires_command_preview")) { notice = "saodg.ui.use_command_preview"; }
        int line = 0;
        boolean longNotice = !notice.isEmpty() && font.split(Component.translatable(notice), PANEL_WIDTH - 48).size() > 2;
        if (!notice.isEmpty()) { for (var text : font.split(Component.translatable(notice), PANEL_WIDTH - 48)) {
            if (line == 2) { break; } graphics.drawCenteredString(font, text, center, top + panelHeight - 30 + line++ * 10, 0xE7CA80);
        } }
        if (longNotice) { graphics.drawString(font, "…", left + PANEL_WIDTH - 20, top + panelHeight - 20, 0xE7CA80); }
        super.render(graphics, mx, my, partial); graphics.pose().popPose();
        if (longNotice && mx >= left + 12 && mx < left + PANEL_WIDTH - 12
                && my >= top + panelHeight - 30 && my < top + panelHeight - 4) {
            graphics.renderTooltip(font, font.split(Component.translatable(notice), Math.max(80, Math.min(360, width - 24))), mouseX, mouseY);
        }
        for (var child : children()) { if (child instanceof RewardButton button && !button.tooltip.isEmpty()
                && mx >= button.getX() && mx < button.getX() + button.getWidth() && my >= button.getY() && my < button.getY() + button.getHeight()) {
            graphics.renderComponentTooltip(font, button.tooltip, mouseX, mouseY);
        } }
    }
    @Override public boolean mouseClicked(double x, double y, int button) { return super.mouseClicked(x / scale, y / scale, button); }
    @Override public boolean mouseReleased(double x, double y, int button) { return super.mouseReleased(x / scale, y / scale, button); }
    @Override public void mouseMoved(double x, double y) { super.mouseMoved(x / scale, y / scale); }

    private final class RewardButton extends AbstractButton {
        final ItemStack icon;
        final boolean tier;
        final List<Component> tooltip;
        final Runnable action;
        boolean selected;
        RewardButton(int x, int y, int width, int height, Component label, ItemStack icon, boolean tier, List<Component> tooltip, Runnable action) {
            super(x, y, width, height, label); this.icon = icon; this.tier = tier; this.tooltip = List.copyOf(tooltip); this.action = action;
        }
        @Override public void onPress() { action.run(); }
        @Override protected void renderWidget(GuiGraphics graphics, int x, int y, float partial) {
            int border = selected ? 0xFFE7CA80 : isHoveredOrFocused() ? 0xFF87DFF2 : 0xFF344E61;
            graphics.fill(getX(), getY(), getX() + width, getY() + height, selected ? 0x604C4230 : 0xB00A1724);
            graphics.renderOutline(getX(), getY(), width, height, border);
            if (icon.isEmpty()) { UiText.centered(graphics, font, getMessage(), getX() + width / 2, getY() + (height - 8) / 2, width - 10, active ? 0xEAFBFF : 0x637D8F); return; }
            if (tier) {
                graphics.pose().pushPose(); graphics.pose().translate(getX() + (width - 32) / 2F, getY() + 4, 0); graphics.pose().scale(2, 2, 1);
                graphics.renderItem(icon, 0, 0); graphics.pose().popPose(); UiText.centered(graphics, font, getMessage(), getX() + width / 2, getY() + 43, width - 8, selected ? 0xE7CA80 : 0xB9D6E2);
            } else { graphics.renderItem(icon, getX() + 5, getY() + 5); graphics.renderItemDecorations(font, icon, getX() + 5, getY() + 5); }
        }
        @Override protected void updateWidgetNarration(NarrationElementOutput output) { defaultButtonNarrationText(output); }
    }
}
