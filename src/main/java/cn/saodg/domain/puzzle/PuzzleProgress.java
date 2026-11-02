package cn.saodg.domain.puzzle;

import java.util.*;

/** Small server-authoritative puzzles. No answer or seed is accepted from the client. */
public final class PuzzleProgress {
    public static final Set<String> TYPES = Set.of("runes", "light", "seals", "balance", "flow", "circuit");
    private static final int[] WEIGHTS = {2, 3, 5};
    private final String type;
    private final int players;
    private final List<Integer> sequence;
    private final int[] mirrors = new int[3];
    private final int[] initialMirrors = new int[3];
    private final Map<Integer, UUID> seals = new HashMap<>();
    private final Map<Integer, UUID> mirrorEditors = new HashMap<>();
    private final int[] controls = new int[3];
    private final Map<Integer, UUID> controlEditors = new HashMap<>();
    private final int balanceTarget;
    private final List<Integer> flowTargets;
    private final Set<UUID> contributors = new HashSet<>();
    private int progress;
    private long sealDeadline = -1;
    private boolean failed;
    private boolean completed;
    private boolean shortCircuited;
    private boolean failureRecorded;
    public static final long MOTOR_ACCELERATION_TICKS = 100;
    public static final long CONTACTOR_GAP_TICKS = 10;
    private long motorStartedAt = -1;
    private long starOpenedAt = -1;
    private boolean accelerationAnnounced;
    private boolean gapAnnounced;
    private boolean motorStarted;
    private boolean circuitBonusCompleted;
    private final Set<UUID> bonusContributors = new HashSet<>();
    private long revision;
    public record BeamPoint(int x, int z) {}
    public record BeamTrace(List<BeamPoint> points, boolean connected) {
        public BeamTrace { points = List.copyOf(points); }
    }

    public PuzzleProgress(String type, long seed, int players) {
        if (!TYPES.contains(type) || players < 1 || players > 4) { throw new IllegalArgumentException("invalid puzzle"); }
        this.type = type; this.players = players;
        if (type.equals("circuit")) { controls[2] = 1; } // De-energized delta preset.
        Random random = new Random(seed);
        List<Integer> order = new ArrayList<>(List.of(0, 1, 2)); Collections.shuffle(order, random); sequence = List.copyOf(order);
        for (int i = 0; i < 3; i++) { mirrors[i] = random.nextInt(2); }
        if (beamConnected(mirrors)) { mirrors[0] ^= 1; }
        System.arraycopy(mirrors, 0, initialMirrors, 0, 3);
        int[] targets = {7, 8, 11, 13, 16, 19, 22, 25}; balanceTarget = targets[random.nextInt(targets.length)];
        var distribution = new ArrayList<>(List.of(1, 2, 3)); Collections.shuffle(distribution, random); flowTargets = List.copyOf(distribution);
    }
    public String type() { return type; }
    public List<Integer> sequence() { return sequence; }
    public List<Integer> mirrors() { return List.of(mirrors[0], mirrors[1], mirrors[2]); }
    public boolean failed() { return failed; }
    public boolean completed() { return completed; }
    public boolean shortCircuited() { return shortCircuited; }
    public boolean motorStarted() { return motorStarted; }
    public boolean circuitBonusCompleted() { return circuitBonusCompleted; }
    public boolean canStartMotor() {
        return type.equals("circuit") && completed && !circuitBonusCompleted && !shortCircuited
                && controls[0] == 0 && controls[1] == 1 && controls[2] == 0;
    }
    public boolean startMotor(UUID actor, long tick) {
        if (actor == null || tick < 0 || !canStartMotor()) { return false; }
        motorStarted = true; controls[0] = 1; motorStartedAt = tick; starOpenedAt = -1; accelerationAnnounced = false; gapAnnounced = false;
        controlEditors.clear(); bonusContributors.clear(); bonusContributors.add(actor); revision++; return true;
    }
    public String motorStatus(long tick) {
        if (!completed) { return "saodg.puzzle.motor_prepare"; }
        if (circuitBonusCompleted) { return "saodg.puzzle.motor_bonus_done"; }
        if (!motorStarted) { return canStartMotor() ? "saodg.puzzle.motor_ready" : "saodg.puzzle.motor_stopped"; }
        if (controls[0] == 0) { return "saodg.puzzle.motor_stopped"; }
        if (controls[1] == 1) { return tick - motorStartedAt < MOTOR_ACCELERATION_TICKS
                ? "saodg.puzzle.motor_accelerating" : "saodg.puzzle.motor_transfer_ready"; }
        return tick - starOpenedAt < CONTACTOR_GAP_TICKS ? "saodg.puzzle.motor_gap" : "saodg.puzzle.motor_delta_ready";
    }
    /** Public console guidance only: 0..2 contacts, 3 optional start, -1 wait/finished. */
    public int nextContactor(long tick) {
        if (!type.equals("circuit") || circuitBonusCompleted || shortCircuited) { return -1; }
        if (controls[0] == 0) { return controls[2] == 1 ? 2 : controls[1] == 0 ? 1 : 3; }
        if (controls[1] == 1) { return tick - motorStartedAt < MOTOR_ACCELERATION_TICKS ? -1 : 1; }
        return tick - starOpenedAt < CONTACTOR_GAP_TICKS ? -1 : 2;
    }
    public String contactorGuidance(long tick) {
        if (shortCircuited) { return "saodg.ui.motor_failed"; }
        if (circuitBonusCompleted) { return "saodg.guide.circuit.done"; }
        return switch (nextContactor(tick)) {
            case 3 -> "saodg.guide.circuit.optional";
            case 2 -> "saodg.guide.circuit." + (controls[0] == 0 ? "open_delta" : "close_delta");
            case 1 -> "saodg.guide.circuit." + (controls[1] == 0 ? "close_star" : "open_star");
            default -> motorStatus(tick);
        };
    }
    /** KM1 supply, KMY star and KMD delta are group contacts, never loose live wires. */
    private boolean contactor(int control, UUID actor, long tick) {
        if (control == 0) {
            if (!completed) { return false; }
            if (controls[0] == 0) { startMotor(actor, tick); return false; }
            controls[0] = 0; motorStartedAt = -1; starOpenedAt = -1;
            bonusContributors.clear(); controlEditors.clear();
        } else {
            int next = 1 - controls[control];
            // Mechanical/electrical mutual exclusion also applies with supply isolated.
            if (next == 1 && controls[3 - control] == 1) { return false; }
            if (controls[0] == 1) {
                if (control == 1 && (next == 1 || tick - motorStartedAt < MOTOR_ACCELERATION_TICKS)) { return false; }
                if (control == 2 && (starOpenedAt < 0 || tick - starOpenedAt < CONTACTOR_GAP_TICKS)) { return false; }
            }
            controls[control] = next;
            controlEditors.put(control, actor);
            if (controls[0] == 1 && control == 1) { starOpenedAt = tick; }
        }
        revision++;
        if (!completed && controls[0] == 0 && controls[1] == 1 && controls[2] == 0) {
            completed = true; progress = 3; contributors.addAll(controlEditors.values()); return true;
        }
        if (controls[0] == 1 && controls[2] == 1) {
            circuitBonusCompleted = true; bonusContributors.addAll(controlEditors.values());
        }
        return false;
    }
    public Set<UUID> bonusContributors() { return circuitBonusCompleted ? Set.copyOf(bonusContributors) : Set.of(); }
    public int progress() { return progress; }
    public long revision() { return revision; }
    public boolean failureRecorded() { return failureRecorded; }
    public boolean solo() { return players == 1; }
    public boolean statePuzzle() { return Set.of("balance", "flow", "circuit").contains(type); }
    public List<Integer> controlValues() { return List.of(controls[0], controls[1], controls[2]); }
    public List<Integer> weights() { return type.equals("flow") ? List.of(1, 2, 3) : List.of(2, 3, 5); }
    public List<Integer> targetValues() {
        return type.equals("balance") ? List.of(balanceTarget) : type.equals("flow") ? flowTargets : List.of(1, 1, 1);
    }
    public List<Integer> displayValues() {
        if (type.equals("balance")) { return List.of(WEIGHTS[0] * controls[0] + WEIGHTS[1] * controls[1] + WEIGHTS[2] * controls[2]); }
        if (type.equals("flow")) {
            int[] levels = new int[3]; for (int i = 0; i < 3; i++) { levels[controls[i]] += i + 1; }
            return List.of(levels[0], levels[1], levels[2]);
        }
        return completed ? List.of(1, 1, 1) : List.of(controls[0] == 0 ? 1 : 0, controls[1], controls[2] == 0 ? 1 : 0);
    }
    public int requiredActors() { return type.equals("seals") ? Math.min(players, 3) : 1; }
    public int distinctActors() { return new HashSet<>(seals.values()).size(); }
    public long remainingTicks(long tick) {
        if (type.equals("circuit")) {
            return !motorStarted || controls[0] == 0 || circuitBonusCompleted ? 0
                    : controls[1] == 1 ? Math.max(0, motorStartedAt + MOTOR_ACCELERATION_TICKS - tick)
                    : Math.max(0, starOpenedAt + CONTACTOR_GAP_TICKS - tick);
        }
        return completed || sealDeadline < 0 ? 0 : Math.max(0, sealDeadline - tick); }
    public Set<Integer> activeControls() {
        if (statePuzzle()) {
            var active = new HashSet<Integer>(); for (int i = 0; i < 3; i++) { if (controls[i] != 0) { active.add(i); } }
            return Set.copyOf(active);
        }
        return type.equals("seals") && players > 1 ? Set.copyOf(seals.keySet())
                : type.equals("light") ? Set.of() : Set.copyOf(sequence.subList(0, progress));
    }
    public boolean ownedControl(int control, UUID actor) { return actor != null && actor.equals(seals.get(control)); }
    public boolean advance(long tick) {
        if (tick < 0) { throw new IllegalArgumentException("negative puzzle tick"); }
        if (type.equals("circuit") && motorStarted && controls[0] == 1 && !circuitBonusCompleted) {
            if (controls[1] == 1 && !accelerationAnnounced && tick - motorStartedAt >= MOTOR_ACCELERATION_TICKS) {
                accelerationAnnounced = true; return true;
            }
            if (controls[1] == 0 && starOpenedAt >= 0 && !gapAnnounced && tick - starOpenedAt >= CONTACTOR_GAP_TICKS) {
                gapAnnounced = true; return true;
            }
        }
        if (!completed && type.equals("seals") && players > 1 && sealDeadline >= 0 && tick >= sealDeadline) {
            seals.clear(); contributors.clear(); progress = 0; sealDeadline = -1; failed = true; failureRecorded = true; revision++; return true;
        }
        return false;
    }
    public Set<UUID> contributors() { return completed ? Set.copyOf(contributors) : Set.of(); }

    public boolean interact(int control, UUID actor, long tick) {
        if (control < 0 || control > 2 || actor == null || tick < 0 || shortCircuited || circuitBonusCompleted
                || completed && !motorStarted && !type.equals("circuit")) { return false; }
        if (type.equals("circuit")) { return contactor(control, actor, tick); }
        advance(tick); revision++;
        switch (type) {
            case "runes" -> {
                if (control != sequence.get(progress)) { failed = true; failureRecorded = true; progress = 0; contributors.clear(); }
                else { contributors.add(actor); if (++progress == 3) { completed = true; } }
            }
            case "light" -> {
                mirrors[control] ^= 1;
                if (mirrors[control] == initialMirrors[control]) { mirrorEditors.remove(control); } else { mirrorEditors.put(control, actor); }
                completed = beamConnected(mirrors);
                if (completed) { progress = 3; contributors.addAll(mirrorEditors.values()); }
            }
            case "balance", "flow" -> {
                controls[control] = (controls[control] + 1) % (type.equals("flow") ? 3 : 4);
                if (controls[control] == 0) { controlEditors.remove(control); } else { controlEditors.put(control, actor); }
                var shown = displayValues(); var target = targetValues(); completed = shown.equals(target);
                progress = completed ? 3 : type.equals("flow") ? (int) java.util.stream.IntStream.range(0, 3).filter(i -> shown.get(i).equals(target.get(i))).count()
                        : Math.min(2, shown.get(0) * 3 / balanceTarget);
                if (completed) { contributors.addAll(controlEditors.values()); }
            }
            case "seals" -> {
                if (players == 1) {
                    if (control != sequence.get(progress)) { failed = true; failureRecorded = true; progress = 0; contributors.clear(); }
                    else { contributors.add(actor); if (++progress == 3) { completed = true; } }
                } else {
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
        if (!completed && !shortCircuited) { revision++; progress = 0; failed = false; seals.clear(); mirrorEditors.clear(); controlEditors.clear(); contributors.clear(); sealDeadline = -1;
            System.arraycopy(initialMirrors, 0, mirrors, 0, 3); Arrays.fill(controls, 0); if (type.equals("circuit")) { controls[2] = 1; } }
    }

    /** Slash=0 and backslash=1 at (0,2), (0,0), (2,0); receiver at (2,2). */
    public static boolean beamConnected(int[] mirrors) {
        return beamTrace(mirrors).connected();
    }
    public BeamTrace beamTrace() { return beamTrace(mirrors); }
    public static BeamTrace beamTrace(int[] mirrors) {
        if (mirrors.length != 3 || Arrays.stream(mirrors).anyMatch(value -> value < 0 || value > 1)) { throw new IllegalArgumentException("three binary mirrors required"); }
        int x = -1, z = 2, dx = 1, dz = 0;
        List<BeamPoint> points = new ArrayList<>(); points.add(new BeamPoint(x, z));
        Set<String> visited = new HashSet<>();
        for (int steps = 0; steps < 32; steps++) {
            x += dx; z += dz;
            points.add(new BeamPoint(x, z));
            if (x == 2 && z == 2) { return new BeamTrace(points, true); }
            if (x < -1 || z < -1 || x > 3 || z > 3 || !visited.add(x + ":" + z + ":" + dx + ":" + dz)) { return new BeamTrace(points, false); }
            int mirror = x == 0 && z == 2 ? 0 : x == 0 && z == 0 ? 1 : x == 2 && z == 0 ? 2 : -1;
            if (mirror >= 0) {
                int oldDx = dx;
                if ((mirrors[mirror] & 1) == 0) { dx = -dz; dz = -oldDx; }
                else { dx = dz; dz = oldDx; }
            }
        }
        return new BeamTrace(points, false);
    }
}
