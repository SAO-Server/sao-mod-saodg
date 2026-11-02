package cn.saodg.domain.reward;

/** Immutable opening-time policy; never read a live config while replaying a completion. */
public record RewardTuning(int trialMaximum, int standardMaximum, int eliteMaximum, int circuitBonus, int mathBonus, int extremeMaximum) {
    public RewardTuning(int trial, int standard, int elite, int circuit, int math) { this(trial, standard, elite, circuit, math, 640); }
    public static final RewardTuning DEFAULT = new RewardTuning(120, 240, 420, 60, 30);
    public RewardTuning {
        for (int value : new int[] {trialMaximum, standardMaximum, eliteMaximum, circuitBonus, mathBonus, extremeMaximum}) {
            if (value < 0 || value > 100000) { throw new IllegalArgumentException("invalid reward tuning"); }
        }
    }
    public int maximum(String difficulty) {
        return switch (difficulty) {
            case "trial" -> trialMaximum;
            case "standard" -> standardMaximum;
            case "elite" -> eliteMaximum;
            case "extreme" -> extremeMaximum;
            default -> throw new IllegalArgumentException("unknown difficulty");
        };
    }
    public String fingerprint() {
        return (extremeMaximum == 640 ? "1:" : "2:" + extremeMaximum + ":") + trialMaximum + ":" + standardMaximum + ":" + eliteMaximum + ":" + circuitBonus + ":" + mathBonus;
    }
}
