package cn.saodg.domain.score;

public record Score(int combat, int exploration, int time, int teamwork, int total, String grade) {
    public static Score calculate(int completedCombat, int totalCombat, boolean boss,
                                  int secrets, int totalSecrets, int puzzles, int totalPuzzles,
                                  long elapsed, long target, long limit, int deaths) {
        if (completedCombat < 0 || totalCombat < completedCombat || secrets < 0 || totalSecrets < secrets
                || puzzles < 0 || totalPuzzles < puzzles || elapsed < 0 || deaths < 0 || target < 0 || limit <= target) {
            throw new IllegalArgumentException("invalid score inputs");
        }
        double c = 70 * ratio(completedCombat, totalCombat) + (boss ? 30 : 0);
        // Prototype profiles explicitly award empty optional categories in full.
        double e = 50 * ratio(secrets, totalSecrets) + 30 * ratio(puzzles, totalPuzzles);
        double t = 80 * Math.max(0, Math.min(1, (limit - (double) elapsed) / (limit - target)));
        int k = Math.max(0, 40 - (int) Math.min(40L, 4L * deaths));
        int total = (int) Math.max(0, Math.min(300, Math.floor(c + e + t + k)));
        String grade = total >= 290 ? "S+" : total >= 270 ? "S" : total >= 230 ? "A"
                : total >= 180 ? "B" : total >= 120 ? "C" : "D";
        return new Score((int) c, (int) e, (int) t, k, total, grade);
    }

    public static boolean eligible(long presentTicks, long runTicks, int distinctActions) {
        return runTicks > 0 && presentTicks >= requiredPresence(runTicks) && distinctActions > 0;
    }

    public static long requiredPresence(long runTicks) {
        if (runTicks < 0) { throw new IllegalArgumentException("negative run time"); }
        return Math.min(6000, (long) Math.ceil(runTicks * 0.4));
    }

    private static double ratio(int count, int total) { return total == 0 ? 1 : count / (double) total; }
}
