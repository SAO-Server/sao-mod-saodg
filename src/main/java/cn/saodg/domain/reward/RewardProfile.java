package cn.saodg.domain.reward;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Optional;
import java.util.random.RandomGenerator;

public record RewardProfile(String version, List<Drop> base, List<Chest> chests) {
    public static final int CIRCUIT_BONUS_XP = 60;
    public static final int MATH_BONUS_XP = 30;
    public record Drop(String item, int minimum, int maximum, String tag, double chance, boolean bound, Set<String> difficulties) {
        public Drop(String item, int minimum, int maximum, String tag) { this(item, minimum, maximum, tag, 1, false, Set.of("trial", "standard", "elite", "extreme")); }
        public Drop {
            difficulties = Set.copyOf(difficulties);
            new RewardPayload.Item(item, minimum, tag);
            if (maximum < minimum || maximum > 4096 || !Double.isFinite(chance) || chance <= 0 || chance > 1
                    || difficulties.isEmpty() || !Set.of("trial", "standard", "elite", "extreme").containsAll(difficulties)
                    || bound && !MaterialBinding.supports(item)) { throw new IllegalArgumentException("invalid reward range/rule"); }
        }
        public Optional<RewardPayload.Item> roll(RandomGenerator random, String difficulty, UUID player) {
            if (bound && player == null) { throw new IllegalArgumentException("bound reward requires a recipient"); }
            if (!difficulties.contains(difficulty) || chance < 1 && random.nextDouble() >= chance) { return Optional.empty(); }
            return Optional.of(new RewardPayload.Item(item, random.nextInt(minimum, maximum + 1), tag, bound ? player : null));
        }
    }
    public record Chest(String id, int minimumScore, long kolDelta, List<Drop> drops) {
        public Chest {
            drops = List.copyOf(drops);
            if (id == null || !id.matches("[a-z0-9_]{1,32}") || minimumScore < 0 || minimumScore > 300 || drops.size() > 64) {
                throw new IllegalArgumentException("invalid reward chest");
            }
        }
    }
    public RewardProfile {
        base = List.copyOf(base); chests = List.copyOf(chests);
        if (version == null || version.isBlank() || version.length() > 128 || base.size() > 64 || chests.isEmpty() || chests.size() > 8
                || chests.stream().map(Chest::id).distinct().count() != chests.size()
                || chests.stream().noneMatch(c -> c.minimumScore() == 0 && c.kolDelta() == 0)) { throw new IllegalArgumentException("invalid reward profile"); }
    }
    /**
     * Items in {@code choice} ("base" or a chest id) that can only come from a chance roll (every drop of that item has
     * chance &lt; 1): the client shows them as rare finds. Display only; it never changes what is rolled or granted.
     */
    public Set<String> chanceItems(String choice) {
        List<Drop> drops = "base".equals(choice) ? base : chests.stream().filter(c -> c.id().equals(choice)).findFirst().map(Chest::drops).orElse(List.of());
        var rare = new java.util.HashSet<String>(); var sure = new java.util.HashSet<String>();
        for (Drop d : drops) { (d.chance() < 1 ? rare : sure).add(d.item()); }
        rare.removeAll(sure); return Set.copyOf(rare);
    }
    public RewardPayload base(String difficulty, int score, RandomGenerator random) {
        return base(difficulty, score, random, null);
    }
    public RewardPayload base(String difficulty, int score, RandomGenerator random, UUID player) {
        return base(difficulty, score, random, player, 0);
    }
    public RewardPayload base(String difficulty, int score, RandomGenerator random, UUID player, int circuitBonuses) {
        return base(difficulty, score, random, player, circuitBonuses, 0);
    }
    public RewardPayload base(String difficulty, int score, RandomGenerator random, UUID player, int circuitBonuses, int mathBonuses) {
        return base(difficulty, score, random, player, circuitBonuses, mathBonuses, RewardTuning.DEFAULT);
    }
    public RewardPayload base(String difficulty, int score, RandomGenerator random, UUID player, int circuitBonuses, int mathBonuses, RewardTuning tuning) {
        if (score < 0 || score > 300) { throw new IllegalArgumentException("invalid reward score"); }
        if (circuitBonuses < 0 || circuitBonuses > 36) { throw new IllegalArgumentException("invalid circuit bonus count"); }
        if (mathBonuses < 0 || mathBonuses > 72) { throw new IllegalArgumentException("invalid math bonus count"); }
        int maximum = tuning.maximum(difficulty);
        long xp = (long) maximum * (300 + score) / 600 + (long) circuitBonuses * tuning.circuitBonus() + (long) mathBonuses * tuning.mathBonus();
        return new RewardPayload(version, "base", base.stream().flatMap(drop -> drop.roll(random, difficulty, player).stream()).toList(), xp, 0);
    }
    public Map<String, RewardPayload> chests(int score, RandomGenerator random) {
        return chests("standard", score, random, null);
    }
    public Map<String, RewardPayload> chests(String difficulty, int score, RandomGenerator random, UUID player) {
        if (!Set.of("trial", "standard", "elite", "extreme").contains(difficulty)) { throw new IllegalArgumentException("unknown difficulty"); }
        Map<String, RewardPayload> result = new LinkedHashMap<>();
        for (Chest chest : chests) {
            if (score >= chest.minimumScore()) { result.put(chest.id(), new RewardPayload(version, chest.id(), chest.drops().stream().flatMap(drop -> drop.roll(random, difficulty, player).stream()).toList(), 0, chest.kolDelta())); }
        }
        return Map.copyOf(result);
    }
}
