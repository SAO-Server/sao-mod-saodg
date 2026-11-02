package cn.saodg.domain.reward;

/** A bounded clear bonus, independent of kills, player level and chest payment. */
public final class CompletionExperience {
    public static final String TYPE = "saodg:completion";
    public static final int MAXIMUM = 720;

    public static int amount(String difficulty, int score) {
        if (score < 0 || score > 300) { throw new IllegalArgumentException("invalid completion score"); }
        int maximum = switch (difficulty) {
            case "trial" -> 180;
            case "standard" -> 360;
            case "elite", "extreme" -> MAXIMUM;
            default -> throw new IllegalArgumentException("unknown difficulty");
        };
        return maximum * (300 + score) / 600;
    }

    private CompletionExperience() {}
}
