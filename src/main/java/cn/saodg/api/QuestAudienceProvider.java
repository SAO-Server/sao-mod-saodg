package cn.saodg.api;

import java.util.UUID;

/** UUID string of the quest audience at completion, or empty when genuinely unknown. */
@FunctionalInterface
public interface QuestAudienceProvider {
    String team(UUID player);
    default String route() { return ""; }
}
