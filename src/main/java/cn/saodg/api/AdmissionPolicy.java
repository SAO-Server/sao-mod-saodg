package cn.saodg.api;

import java.util.List;
import java.util.UUID;

/** Empty string permits; non-empty returns a localized rejection key. No asset side effects. */
@FunctionalInterface
public interface AdmissionPolicy {
    record Request(UUID lobby, long revision, String dungeon, String difficulty, List<UUID> members) {
        public Request { members = List.copyOf(members); }
    }
    String rejectReason(Request request);
}
