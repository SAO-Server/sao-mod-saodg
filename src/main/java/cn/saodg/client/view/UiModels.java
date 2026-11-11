package cn.saodg.client.view;

import cn.saodg.client.DungeonMenuContext;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Read-only screen state. Numbers/timers are server values, never locally predicted gameplay. */
public final class UiModels {
    public interface ScreenModel { State state(); }
    public record State(UiData root, long revision, long receivedAt, long generation,
                        boolean waiting, boolean timedOut, String pendingKind,
                        Preferences preferences, List<UiMessages.Message> messages) {
        public State { messages = List.copyOf(messages); }
        public UiData run() { return root.child("run"); }
        public UiData room() { return run().child("room_objective"); }
        public UiData guide() { return root.child("guide"); }
        public UiData lobby() { return root.child("lobby"); }
        public UiData profile() { return root.child("profile"); }
        public List<UiData> rewards() { return root.rows("rewards"); }
        public List<UiData> results() { return root.rows("results"); }
        public List<UiData> team() { return run().rows("team"); }
        public List<UiData> rooms() { return run().rows("rooms"); }
        public List<UiData> enemyHighlights() { return run().rows("enemy_highlights"); }
    }
    public record Preferences(boolean hud, boolean minimap, boolean team, double scale, double mapSize, double x, double y,
                              boolean quickOpening, String theme, boolean dark, boolean reducedMotion) {}
    public record Dungeon(State state, String version, DungeonMenuContext.Tab tab, UiData difficulty,
                          UiData selectedOffer, UiData payload, UiData selectedResult,
                          UUID offerId, String choice, int page, int guideScroll, int roomScroll,
                          int rewardScroll, int resultScroll, int invitePage, int memberScroll, int mapMemberScroll,
                          boolean confirmLeave, boolean confirmReset, String guideBlocker, String startBlocker) implements ScreenModel {}
    public record Chest(State state, UUID runContext, String tierContext, UiData offers, UiData selectedOffer,
                        UiData choices, UiData payload, String choice, int offerPage, int tierPage, int itemPage,
                        boolean confirm, boolean staged, boolean returning, boolean sent, boolean holding,
                        long lift, float charge, float ring, boolean opening, long openingTime, long openingEnd,
                        boolean confirmAgain, float againProgress, long xpBalance, long kolBalance,
                        UiData openingPayload, String openingTier, boolean openingQuick, boolean openingReduced) implements ScreenModel {}
    public record Display(State state, int scroll, int visibleRows) implements ScreenModel {}
    public record Admin(State state, UiData schema, List<String> groups, String group, Map<String, String> drafts,
                        String status, int scroll, int visibleRows, boolean waiting, boolean valid,
                        boolean blockedDraft, boolean confirmClose, boolean confirmRefresh) implements ScreenModel {
        public Admin { groups = List.copyOf(groups); drafts = Map.copyOf(drafts); }
    }
    public record Hud(State state, boolean visible, boolean playerPresent, boolean hideGui, boolean screenSuppressesHud,
                      long now, UiMessages.Notice notice) {}
    private UiModels() {}
}
