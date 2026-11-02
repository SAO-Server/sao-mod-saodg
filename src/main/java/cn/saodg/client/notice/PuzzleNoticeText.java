package cn.saodg.client.notice;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SAODG's multi-line puzzle and room instructions (sent as system chat to the player who acted, or to the run) turned
 * into a card body: one block per sentence, their words kept in order. Ordered steps ({@code a → b → c}) become chips
 * joined by arrows, readings ({@code U2 → STAR | V2 → 断开}, {@code 1=/、2=\}) become chips, the rest stays text. A
 * sentence about a short, a failure or a lost reward is a warning, one about a reward is gold, one about a finished
 * step is green. Only the sentence ends (。；) are dropped; every other character is kept. Pure: tested without Minecraft.
 */
public final class PuzzleNoticeText {
    private PuzzleNoticeText() {}

    public enum Tone { TEXT, DONE, REWARD, WARN }
    public enum Kind { TEXT, LABEL, CHIP, ARROW }
    public record Token(Kind kind, String text, Tone tone) {}
    public record Block(Tone tone, List<Token> tokens) {
        public String plain() {
            var out = new StringBuilder(); Kind last = null;
            for (var t : tokens) {
                if (t.kind() == Kind.CHIP && last == Kind.CHIP) { out.append("、"); }
                else if (t.kind() == Kind.CHIP && last == Kind.LABEL && !out.toString().endsWith("：")) { out.append(' '); }
                out.append(t.kind() == Kind.ARROW ? " → " : t.text()); last = t.kind();
            }
            return out.toString();
        }
    }

    /** Covered keys and the lang key of the card's heading. */
    static final Map<String, String> HEADINGS = Map.ofEntries(
            Map.entry("saodg.puzzle.circuit", "saodg.puzzle.type.circuit"), Map.entry("saodg.puzzle.circuit_delta", "saodg.puzzle.type.circuit"),
            Map.entry("saodg.puzzle.motor_ready", "saodg.puzzle.type.circuit"), Map.entry("saodg.puzzle.motor_running", "saodg.puzzle.type.circuit"),
            Map.entry("saodg.puzzle.motor_bonus_done", "saodg.puzzle.type.circuit"), Map.entry("saodg.puzzle.motor_failed", "saodg.puzzle.type.circuit"),
            Map.entry("saodg.puzzle.circuit_bonus", "saodg.puzzle.type.circuit"), Map.entry("saodg.puzzle.motor_short_circuit", "saodg.puzzle.type.circuit"),
            Map.entry("saodg.puzzle.light", "saodg.puzzle.type.light"), Map.entry("saodg.puzzle.runes", "saodg.puzzle.type.runes"),
            Map.entry("saodg.puzzle.seals", "saodg.puzzle.type.seals"), Map.entry("saodg.puzzle.balance", "saodg.puzzle.type.balance"),
            Map.entry("saodg.puzzle.flow", "saodg.puzzle.type.flow"),
            Map.entry("saodg.puzzle.enter", "saodg.room.kind.puzzle"), Map.entry("saodg.puzzle.reset_crouch", "saodg.room.kind.puzzle"),
            Map.entry("saodg.puzzle.state", "saodg.room.kind.puzzle"), Map.entry("saodg.puzzle.completed", "saodg.room.kind.puzzle"),
            Map.entry("saodg.puzzle.short_failed", "saodg.room.kind.puzzle"), Map.entry("saodg.puzzle.short_circuit", "saodg.room.kind.puzzle"),
            Map.entry("saodg.ui.exit_step", "saodg.ui.exit_hint"));
    /** Arguments each covered key is sent with; any other count is not ours and stays in chat. */
    static final Map<String, Integer> ARGS = Map.ofEntries(
            Map.entry("saodg.puzzle.circuit", 1), Map.entry("saodg.puzzle.circuit_delta", 1), Map.entry("saodg.puzzle.circuit_bonus", 1),
            Map.entry("saodg.puzzle.motor_short_circuit", 1), Map.entry("saodg.puzzle.short_circuit", 1), Map.entry("saodg.puzzle.light", 3),
            Map.entry("saodg.puzzle.runes", 4), Map.entry("saodg.puzzle.seals", 4), Map.entry("saodg.puzzle.balance", 3), Map.entry("saodg.puzzle.flow", 3),
            Map.entry("saodg.puzzle.state", 2), Map.entry("saodg.ui.exit_step", 2));

    public static boolean covered(String key, int args) { return HEADINGS.containsKey(key) && ARGS.getOrDefault(key, 0) == args; }
    public static String heading(String key) { return HEADINGS.get(key); }
    /** Warnings come first, then rewards (a run-wide short or bonus outranks a reading). */
    public static int priority(String key) { return key.endsWith("short_circuit") ? 2 : 1; }

    private static final Pattern SENTENCE = Pattern.compile("[^。；！!]+[！!]?[。；]?");
    private static final Pattern READING = Pattern.compile("[^、,，\\s]{1,6}[=–][^、,，\\s]{1,4}");
    private static final Pattern VALUES = Pattern.compile("\\[[^\\]]*\\]");
    private static final Pattern ROUTE_HEAD = Pattern.compile("^(.*?)\\s*([A-Za-z0-9]{1,6}\\s*→.*)$");
    private static final Pattern WARN = Pattern.compile("短路|爆炸|雷击|失败|失效|无法重试");
    private static final Pattern REWARD = Pattern.compile("奖励|经验");
    private static final Pattern DONE = Pattern.compile("完成|已清除|成功|已记录|接通|亮起");

    public static Tone tone(String sentence) {
        return WARN.matcher(sentence).find() ? Tone.WARN : REWARD.matcher(sentence).find() ? Tone.REWARD : DONE.matcher(sentence).find() ? Tone.DONE : Tone.TEXT;
    }

    /** A sentence without its step chains: a short named as one step does not turn the whole sentence red. */
    static String prose(String sentence) {
        int colon = sentence.indexOf('：');
        return colon > 0 && sentence.substring(colon + 1).contains("→") && !sentence.contains(" | ") ? sentence.substring(0, colon) : sentence;
    }

    /** {@code heading} is the card's title: a sentence's own "heading：" lead is not repeated under it. */
    public static List<Block> parse(String text, String heading) {
        var blocks = new ArrayList<Block>();
        Matcher m = SENTENCE.matcher(text);
        while (m.find()) {
            String sentence = m.group().replaceAll("[。；]$", "").strip();
            if (sentence.isEmpty()) { continue; }
            var tokens = new ArrayList<Token>(); Tone tone = tone(prose(sentence));
            String rest = sentence;
            int colon = rest.indexOf('：');
            if (colon > 0 && colon <= 10) {
                String label = rest.substring(0, colon);
                if (!label.equals(heading)) { tokens.add(new Token(Kind.LABEL, label + "：", tone)); }
                rest = rest.substring(colon + 1).strip();
            }
            clauses(rest, tone, tokens);
            if (!tokens.isEmpty()) { blocks.add(new Block(tone, List.copyOf(tokens))); }
        }
        return List.copyOf(blocks);
    }

    private static void clauses(String text, Tone tone, List<Token> out) {
        if (text.contains(" | ")) {
            String[] items = text.split(" \\| ");
            Matcher head = ROUTE_HEAD.matcher(items[0]);
            if (head.matches()) {
                if (!head.group(1).isEmpty()) { out.add(new Token(Kind.LABEL, head.group(1), tone)); }
                items[0] = head.group(2);
            }
            for (String item : items) { out.add(new Token(Kind.CHIP, item.strip(), chipTone(item, tone))); }
            return;
        }
        // Split on the clause commas, keeping them as text, so each clause can be a chip run or prose.
        String[] parts = text.split("(?<=，)");
        for (String part : parts) { clause(part, tone, out); }
    }

    private static void clause(String part, Tone tone, List<Token> out) {
        String comma = part.endsWith("，") ? "，" : "", body = comma.isEmpty() ? part : part.substring(0, part.length() - 1);
        // Readings: 1=/、2=\、3=/ (or 红=1、绿=2、蓝=3).
        String[] readings = body.split("、"); String lead = "";
        int gap = readings[0].lastIndexOf(' ');
        if (readings.length > 1 && gap > 0) { lead = readings[0].substring(0, gap + 1); readings[0] = readings[0].substring(gap + 1); }
        if (readings.length > 1 && java.util.Arrays.stream(readings).allMatch(r -> READING.matcher(r.strip()).matches())) {
            if (!lead.isEmpty()) { out.add(new Token(Kind.TEXT, lead, tone)); }
            for (String r : readings) { out.add(new Token(Kind.CHIP, r.strip(), tone == Tone.WARN ? Tone.TEXT : tone)); }
            if (!comma.isEmpty()) { out.add(new Token(Kind.TEXT, comma, tone)); }
            return;
        }
        // Ordered steps: a → b → c, with a short lead / tail word kept as text (按 2 → 1 → 3 依次点亮).
        if (body.contains("→")) {
            String[] steps = body.split("\\s*→\\s*");
            String head = "", tail = "";
            int space = steps[0].lastIndexOf(' ');
            if (space > 0 && steps[0].substring(space + 1).matches("[A-Za-z0-9%]{1,3}")) { head = steps[0].substring(0, space + 1); steps[0] = steps[0].substring(space + 1); }
            String last = steps[steps.length - 1]; int first = last.indexOf(' ');
            if (first > 0 && last.substring(0, first).matches("[A-Za-z0-9%]{1,3}")) { tail = last.substring(first); steps[steps.length - 1] = last.substring(0, first); }
            if (!head.isEmpty()) { out.add(new Token(Kind.TEXT, head, tone)); }
            for (int i = 0; i < steps.length; i++) {
                if (i > 0) { out.add(new Token(Kind.ARROW, "→", tone)); }
                out.add(new Token(Kind.CHIP, steps[i].strip(), chipTone(steps[i], Tone.TEXT)));
            }
            if (!tail.isEmpty()) { out.add(new Token(Kind.TEXT, tail, tone)); }
            if (!comma.isEmpty()) { out.add(new Token(Kind.TEXT, comma, tone)); }
            return;
        }
        // Prose, with any bracketed reading ([1, 0, 2]) as a value chip.
        Matcher values = VALUES.matcher(part); int at = 0;
        while (values.find()) {
            if (values.start() > at) { out.add(new Token(Kind.TEXT, part.substring(at, values.start()), tone)); }
            out.add(new Token(Kind.CHIP, values.group(), tone == Tone.WARN ? Tone.TEXT : tone)); at = values.end();
        }
        if (at < part.length()) { out.add(new Token(Kind.TEXT, part.substring(at), tone)); }
    }

    private static Tone chipTone(String text, Tone fallback) { return WARN.matcher(text).find() ? Tone.WARN : fallback == Tone.WARN ? Tone.TEXT : fallback; }

    /** The one chat line that stays: the card's heading and its first sentence. */
    public static String shortForm(String heading, List<Block> blocks) {
        return blocks.isEmpty() ? heading : heading + " · " + blocks.get(0).plain();
    }

    /** How long the card stays: long enough to read every word, within the queue's limit. */
    public static long duration(String text) { return Math.max(3400, Math.min(15000, 2400 + 75L * text.codePointCount(0, text.length()))); }
}
