package cn.saodg.api;

import java.util.List;
import java.util.UUID;

public interface PartyProvider {
    record Party(String socialId, List<UUID> onlineMembers, int unresolvedMembers, boolean leaderKnown) {
        public Party { onlineMembers = List.copyOf(onlineMembers); }
    }
    Query<Party> party(UUID player);
}
