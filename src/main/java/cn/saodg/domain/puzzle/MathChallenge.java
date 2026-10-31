package cn.saodg.domain.puzzle;

import java.util.*;

/** Shared, server-owned five-question session. Version 1 generation is part of the save format. */
public final class MathChallenge {
    public static final String TYPE = "math";
    public static final int VERSION = 1;
    public record Question(String key, List<Integer> arguments, List<String> options, int answer) {
        public Question { arguments = List.copyOf(arguments); options = List.copyOf(options); }
    }
    public record State(long seed, int question, long revision, boolean bonusStarted, boolean skipped, int bonusMask) {}
    public record Answer(boolean correct, boolean cleared, boolean bonus) {}
    private final long seed;
    private final List<Question> questions;
    private int question;
    private long revision;
    private boolean bonusStarted;
    private boolean skipped;
    private int bonusMask;

    public MathChallenge(long seed) { this(new State(seed, 0, 0, false, false, 0)); }
    public MathChallenge(State state) {
        int minimumRevision = state.skipped() ? 4 + (state.bonusStarted() ? 1 : 0) + (state.bonusMask() != 0 ? 1 : 0)
                : state.question() + (state.bonusStarted() ? 1 : 0);
        if (state.question() < 0 || state.question() > 5 || state.revision() < minimumRevision
                || state.revision() > 1_000_000 || state.bonusMask() < 0 || state.bonusMask() > 3
                || state.question() < 3 && (state.bonusStarted() || state.skipped())
                || state.question() == 4 && !state.bonusStarted()
                || state.question() == 5 && !state.bonusStarted() && !state.skipped()
                || state.skipped() && state.question() != 5
                || state.skipped() && (state.bonusMask() & 2) != 0
                || state.question() <= 3 && state.bonusMask() != 0
                || state.question() == 4 && (state.bonusMask() & 2) != 0
                || state.bonusMask() != 0 && !state.bonusStarted()) {
            throw new IllegalArgumentException("invalid math session");
        }
        seed = state.seed(); question = state.question(); revision = state.revision(); bonusStarted = state.bonusStarted();
        skipped = state.skipped(); bonusMask = state.bonusMask(); questions = generate(seed);
    }
    public State state() { return new State(seed, question, revision, bonusStarted, skipped, bonusMask); }
    public List<Question> questions() { return questions; }
    public int question() { return question; }
    public long revision() { return revision; }
    public boolean completed() { return question >= 3; }
    public boolean finished() { return question == 5; }
    public boolean awaitingBonus() { return question == 3 && !bonusStarted; }
    public int bonuses() { return Integer.bitCount(bonusMask); }
    private void require(long expected) {
        if (revision != expected || revision >= 999_999 || finished()) { throw new IllegalStateException("saodg.math.stale"); }
    }
    public void startBonus(long expected) {
        require(expected);
        if (!awaitingBonus()) { throw new IllegalStateException("saodg.math.stale"); }
        bonusStarted = true; revision++;
    }
    public void skipBonus(long expected) {
        require(expected);
        if (!completed()) { throw new IllegalStateException("saodg.math.stale"); }
        question = 5; skipped = true; revision++;
    }
    public Answer answer(long expected, int option) {
        require(expected);
        if (option < 0 || option >= 3 || awaitingBonus()) { throw new IllegalStateException("saodg.math.stale"); }
        boolean correct = questions.get(question).answer() == option;
        boolean bonus = question >= 3 && correct;
        boolean cleared = question == 2 && correct;
        if (bonus) { bonusMask |= 1 << (question - 3); }
        if (correct || question >= 3) { question++; }
        revision++;
        return new Answer(correct, cleared, bonus);
    }
    private static Question choices(Random random, String key, List<Integer> args, String answer, String b, String c) {
        var options = new ArrayList<>(List.of(answer, b, c));
        if (new HashSet<>(options).size() != 3) { throw new IllegalStateException("duplicate math choices"); }
        Collections.shuffle(options, random);
        return new Question("saodg.math.question." + key, args, options, options.indexOf(answer));
    }
    private static Question numeric(Random random, String key, List<Integer> args, int answer, int b, int c) {
        return choices(random, key, args, "" + answer, "" + b, "" + c);
    }
    private static List<Question> generate(long seed) {
        Random r = new Random(seed);
        var categories = new ArrayList<>(List.of(0, 1, 2, 3, 4, 5)); Collections.shuffle(categories, r);
        var result = new ArrayList<Question>();
        for (int category : categories.subList(0, 3)) {
            int a = r.nextInt(3, 13), b = r.nextInt(3, 10), x = r.nextInt(2, 10);
            result.add(switch (category) {
                case 0 -> numeric(r, "order", List.of(a, b, x), a + b*x, (a+b)*x, a+b*x+1);
                case 1 -> numeric(r, "equation", List.of(a, b, a*x+b), x, x-1, x+1);
                case 2 -> numeric(r, "area", List.of(a, b), a*b, a+b, a*b+3);
                case 3 -> numeric(r, "addition", List.of(a*3, b*2), a*3+b*2, a*3+b*2-2, a*3+b*2+2);
                case 4 -> numeric(r, "square", List.of(a), a*a, a*a-a, a*a+a);
                default -> numeric(r, "average", List.of(a, a+2, a+4), a+2, a+1, a+3);
            });
        }
        int bound = r.nextInt(1, 5)*2, factor = r.nextInt(1, 5);
        if (r.nextBoolean()) {
            int answer = factor*bound*bound/2;
            result.add(numeric(r, "integral_linear", List.of(bound, factor), answer, answer+factor, answer+factor*2));
        } else {
            int answer = factor*bound;
            result.add(numeric(r, "integral_constant", List.of(bound, factor), answer, answer+1, answer+2));
        }
        int slope = r.nextInt(1, 5), initial = r.nextInt(1, 10);
        if (r.nextBoolean()) {
            result.add(choices(r, "ode_linear", List.of(slope*2, initial), slope + "x² + " + initial,
                    slope*2 + "x + " + initial, slope + "x²"));
        } else {
            result.add(choices(r, "ode_constant", List.of(slope, initial), slope + "x + " + initial,
                    slope + "x² + " + initial, slope + "x"));
        }
        return List.copyOf(result);
    }
}
