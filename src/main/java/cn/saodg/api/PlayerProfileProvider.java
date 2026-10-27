package cn.saodg.api;

import java.util.UUID;

public interface PlayerProfileProvider {
    record Profile(UUID player, Query<Integer> level, Query<Integer> profession, Query<String> professionName, Query<Boolean> downed) {}
    Profile profile(UUID player);
    Query<Boolean> downed(UUID player);
}
