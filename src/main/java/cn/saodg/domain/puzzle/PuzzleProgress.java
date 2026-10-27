package cn.saodg.domain.puzzle;

import java.util.*;

/** Small server-authoritative puzzles. No answer or seed is accepted from the client. */
public final class PuzzleProgress {
    private final String type;
    private final int players;
    private final List<Integer> sequence;
    private final int[] mirrors = new int[3];
    private final int[] initialMirrors = new int[3];
    private final Map<Integer, UUID> seals = new HashMap<>();
    private final Map<Integer, UUID> mirrorEditors = new HashMap<>();
    private final Set<UUID> contributors = new HashSet<>();
    private int progress;
    private long sealDeadline = -1;
    private boolean failed;
    private boolean completed;

    public PuzzleProgress(String type, long seed, int players) {
        if (!Set.of("runes", "light", "seals").contains(type) || players < 1 || players > 4) { throw new IllegalArgumentException("invalid puzzle"); }
        this.type = type; this.players = players;
        Random random = new Random(seed);
        List<Integer> order = new ArrayList<>(List.of(0, 1, 2)); Collections.shuffle(order, random); sequence = List.copyOf(order);
        for (int i = 0; i < 3; i++) { mirrors[i] = random.nextInt(2); }
        if (beamConnected(mirrors)) { mirrors[0] ^= 1; }
        System.arraycopy(mirrors, 0, initialMirrors, 0, 3);
    }
    public String type() { return type; }
    public List<Integer> sequence() { return sequence; }
    public List<Integer> mirrors() { return List.of(mirrors[0], mirrors[1], mirrors[2]); }
    public boolean failed() { return failed; }
    public boolean completed() { return completed; }
    public int progress() { return progress; }
    public Set<UUID> contributors() { return completed ? Set.copyOf(contributors) : Set.of(); }

    public boolean interact(int control, UUID actor, long tick) {
        if (control < 0 || control > 2 || actor == null || tick < 0 || completed) { return false; }
        switch (type) {
            case "runes" -> {
                if (control != sequence.get(progress)) { failed = true; progress = 0; contributors.clear(); }
                else { contributors.add(actor); if (++progress == 3) { completed = true; } }
            }
            case "light" -> {
                mirrors[control] ^= 1; mirrorEditors.put(control, actor); completed = beamConnected(mirrors);
                if (completed) { contributors.addAll(mirrorEditors.values()); }
            }
            case "seals" -> {
                if (players == 1) {
                    if (control != sequence.get(progress)) { failed = true; progress = 0; contributors.clear(); }
                    else { contributors.add(actor); if (++progress == 3) { completed = true; } }
                } else {
                    if (sealDeadline >= 0 && tick > sealDeadline) { seals.clear(); failed = true; }
                    if (seals.isEmpty()) { sealDeadline = tick + 100; }
                    seals.put(control, actor); progress = seals.size();
                    completed = seals.size() == 3 && new HashSet<>(seals.values()).size() >= Math.min(players, 3);
                    if (completed) { contributors.addAll(seals.values()); }
                }
            }
            default -> throw new IllegalStateException("unknown puzzle");
        }
        return completed;
    }
    public void reset() {
        if (!completed) { progress = 0; failed = false; seals.clear(); mirrorEditors.clear(); contributors.clear(); sealDeadline = -1; System.arraycopy(initialMirrors, 0, mirrors, 0, 3); }
    }

    /** Slash=0 and backslash=1 at (0,2), (0,0), (2,0); receiver at (2,2). */
    public static boolean beamConnected(int[] mirrors) {
        if (mirrors.length != 3) { throw new IllegalArgumentException("three mirrors required"); }
        int x = -1, z = 2, dx = 1, dz = 0;
        Set<String> visited = new HashSet<>();
        for (int steps = 0; steps < 32; steps++) {
            x += dx; z += dz;
            if (x == 2 && z == 2) { return true; }
            if (x < -1 || z < -1 || x > 3 || z > 3 || !visited.add(x + ":" + z + ":" + dx + ":" + dz)) { return false; }
            int mirror = x == 0 && z == 2 ? 0 : x == 0 && z == 0 ? 1 : x == 2 && z == 0 ? 2 : -1;
            if (mirror >= 0) {
                int oldDx = dx;
                if ((mirrors[mirror] & 1) == 0) { dx = -dz; dz = -oldDx; }
                else { dx = dz; dz = oldDx; }
            }
        }
        return false;
    }
}
