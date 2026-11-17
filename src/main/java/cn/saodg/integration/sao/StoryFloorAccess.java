package cn.saodg.integration.sao;

/** Read-only bridge from server-authored story clearance to native gear access. */
public final class StoryFloorAccess {
    public static final String PREFIX = "sao_oath_open_floor_v1:";
    public static final String TARGET = "local.sao.gameplay.WeaponAccess";
    private static final java.util.Set<String> OWNERS = java.util.Set.of(
            "00592ad7fdcb2396add188db54bd5b77f92e304d4847571a7fb0e10d9b76b815",
            "22b42251fd82cd527d6b9705ff829839d87f5d472325714f2632e42ece1123c1");

    public static int contract() { return 1; }
    public static boolean supportedOwner(String digest) { return OWNERS.contains(digest); }

    public static int unlocked(int legacy, Iterable<String> tags) {
        int story = 1;
        boolean seen = false;
        for (String tag : tags) {
            if (!tag.startsWith(PREFIX)) { continue; }
            if (seen) { return legacy; }
            seen = true;
            String value = tag.substring(PREFIX.length());
            if (!value.matches("[2-9]|10|11")) { return legacy; }
            story = Integer.parseInt(value);
        }
        return Math.max(legacy, story);
    }

    private StoryFloorAccess() {}
}
