package cn.saodg.domain.progression;

/** Dungeon XP belongs to SAODG; it never modifies the native SAO level or combat attributes. */
public record DungeonLevel(long xp, int level, long floor, long ceiling) {
    public static final int MAX_LEVEL = 20;
    public DungeonLevel {
        if (xp < 0 || level < 1 || level > MAX_LEVEL || floor != threshold(level)
                || ceiling != threshold(level == MAX_LEVEL ? level : level + 1) || xp < floor || level < MAX_LEVEL && xp >= ceiling) {
            throw new IllegalArgumentException("invalid dungeon level snapshot");
        }
    }

    public static DungeonLevel of(long xp) {
        if (xp < 0) { throw new IllegalArgumentException("negative dungeon XP"); }
        int level = 1;
        while (level < MAX_LEVEL && xp >= threshold(level + 1)) { level++; }
        return new DungeonLevel(xp, level, threshold(level), level == MAX_LEVEL ? threshold(level) : threshold(level + 1));
    }
    public static long threshold(int level) {
        if (level < 1 || level > MAX_LEVEL) { throw new IllegalArgumentException("invalid dungeon level"); }
        return 100L * (level - 1) * (level - 1);
    }
    public boolean capped() { return level == MAX_LEVEL; }
    public long remaining() { return capped() ? 0 : ceiling - xp; }
    public long withinLevel() { return capped() ? 0 : xp - floor; }
    public long span() { return capped() ? 0 : ceiling - floor; }
}
