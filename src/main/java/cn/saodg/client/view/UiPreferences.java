package cn.saodg.client.view;

import cn.saodg.client.ClientOptions;
import cn.saodg.client.ui.SaodgTheme;
import net.minecraftforge.common.ForgeConfigSpec;

/** Local preference actions only. Original sliders and reset keep their existing behaviour. */
public final class UiPreferences {
    public enum Toggle { HUD, MINIMAP, TEAM, QUICK_OPENING }
    public enum Slider { SCALE, MAP_SIZE, X, Y }
    public enum Theme { FOLLOW_PACK, LIGHT, DARK, AUTO }
    public static UiModels.Preferences read() {
        return new UiModels.Preferences(ClientOptions.HUD.get(), ClientOptions.MINIMAP.get(), ClientOptions.TEAM.get(),
                ClientOptions.SCALE.get(), ClientOptions.MAP_SIZE.get(), ClientOptions.X.get(), ClientOptions.Y.get(), ClientOptions.QUICK_OPENING.get(),
                ClientOptions.THEME.get(), SaodgTheme.dark(), SaodgTheme.reducedMotion());
    }
    public static void toggle(Toggle toggle) {
        ForgeConfigSpec.BooleanValue value = switch (toggle) {
            case HUD -> ClientOptions.HUD; case MINIMAP -> ClientOptions.MINIMAP;
            case TEAM -> ClientOptions.TEAM; case QUICK_OPENING -> ClientOptions.QUICK_OPENING;
        };
        value.set(!value.get());
    }
    public static boolean slide(Slider slider, double value) {
        if (!Double.isFinite(value)) { return false; }
        double minimum = switch (slider) { case SCALE -> .5; case MAP_SIZE -> .75; case X, Y -> 0; };
        double maximum = switch (slider) { case SCALE -> 2; case MAP_SIZE -> 1.25; case X, Y -> 1; };
        ForgeConfigSpec.DoubleValue preference = switch (slider) {
            case SCALE -> ClientOptions.SCALE; case MAP_SIZE -> ClientOptions.MAP_SIZE;
            case X -> ClientOptions.X; case Y -> ClientOptions.Y;
        };
        preference.set(Math.round(Math.max(minimum, Math.min(maximum, value)) * 100) / 100.0);
        return true;
    }
    public static void theme(Theme theme) { ClientOptions.THEME.set(theme.name().toLowerCase(java.util.Locale.ROOT)); }
    public static void save() { ClientOptions.SPEC.save(); }
    private UiPreferences() {}
}
