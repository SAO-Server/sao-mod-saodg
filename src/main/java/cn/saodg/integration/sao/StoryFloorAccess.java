package cn.saodg.integration.sao;

/** Pure parser for the server-authored story clearance tag. */
public final class StoryFloorAccess {
    public static final String PREFIX = "sao_oath_open_floor_v1:";
    public static int contract() { return 1; }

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
