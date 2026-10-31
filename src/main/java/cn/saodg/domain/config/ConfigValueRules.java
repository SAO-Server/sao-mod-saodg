package cn.saodg.domain.config;

import java.util.List;

/** Shared scalar rules; accepted values still require server-side authorization and context checks. */
public final class ConfigValueRules {
    public enum Kind { BOOLEAN, INTEGER, DECIMAL, ENUM, DIMENSION }
    private ConfigValueRules() {}
    public static Object parse(Kind kind, String input, double minimum, double maximum, List<String> choices) {
        if (input == null || input.length() > 64 || !input.equals(input.trim())) { throw new IllegalArgumentException("saodg.config.invalid"); }
        try {
            return switch (kind) {
                case BOOLEAN -> {
                    if (!input.equals("true") && !input.equals("false")) { throw new IllegalArgumentException(); }
                    yield Boolean.valueOf(input);
                }
                case INTEGER -> {
                    int value = Integer.parseInt(input);
                    if (value < minimum || value > maximum) { throw new IllegalArgumentException(); }
                    yield value;
                }
                case DECIMAL -> {
                    double value = Double.parseDouble(input);
                    if (!Double.isFinite(value) || value < minimum || value > maximum) { throw new IllegalArgumentException(); }
                    yield value;
                }
                case ENUM -> {
                    if (!choices.contains(input)) { throw new IllegalArgumentException(); }
                    yield input;
                }
                case DIMENSION -> {
                    if (!input.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) { throw new IllegalArgumentException(); }
                    yield input;
                }
            };
        } catch (IllegalArgumentException error) { throw new IllegalArgumentException("saodg.config.invalid"); }
    }
}
