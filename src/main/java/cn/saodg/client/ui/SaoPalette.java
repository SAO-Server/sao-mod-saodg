package cn.saodg.client.ui;

/**
 * Light and Dark tokens of the SAO interface windows (anime sheet: pale bands, a gray glass body, graphite ink, amber
 * selection). Pure colour data so the client painter and the headless preview sheets share one source.
 */
public record SaoPalette(boolean dark, int band, int body, int lip, int gloss, int edge, int shadow, int rule,
                         int title, int ink, int muted, int row, int rowRim, int rowOff, int badge, int wellRing,
                         int amber, int amberPale, int onAmber, int ok, int no, int chip, int plate, int scrim,
                         int hudBand, int hudBody, int hudInk, int hudQuiet) {
    public static final SaoPalette LIGHT = new SaoPalette(false,
            0xFFF4F6F8, 0xDCCDCECD, 0xDCB1B3B3, 0xDCD8D9D8, 0xFFFCFCFA, 0x10000000, 0xFF8A8A8C,
            0xFF4B4C48, 0xFF3A3A38, 0xFF545252, 0xFFF4F6F8, 0x99FFFFFF, 0x73F4F6F8, 0xFF555355, 0x808A8A8C,
            0xFFF4A908, 0xFFF7D48A, 0xFFFFFFFF, 0xFF448DC8, 0xFFE84F70, 0xFFE6E7E6, 0xFFF4F6F8, 0x40101418,
            0xF2F9F9F9, 0xE0D6D6D6, 0xFF3A3A38, 0xFF6A6868);
    public static final SaoPalette DARK = new SaoPalette(true,
            0xFF1D2432, 0xE0283143, 0xE0212938, 0xE02E384C, 0x40FFFFFF, 0x30000000, 0xFF56617A,
            0xFFDCE2EB, 0xFFDCE2EB, 0xFF9AA4B4, 0xFF161C28, 0x30FFFFFF, 0x80161C28, 0xFF141A25, 0xC056617A,
            0xFFF4A908, 0xFF7A5A1C, 0xFFFFFFFF, 0xFF448DC8, 0xFFE84F70, 0xFF222A3A, 0xFF1D2432, 0x55080A10,
            0xF0303A3F, 0xE01E2427, 0xFFEEF2F2, 0xFFB9C0C0);

    /** Tier accents: 普通 grey, 精良 blue/cyan, 珍藏 gold; anything else (base rewards) takes the rule colour. */
    public static final int TIER_COMMON = 0xFFF1F5F9, TIER_FINE = 0xFF55DD77, TIER_TREASURED = 0xFFBB77EE,
            TIER_CRIMSON = 0xFFFF5555, TIER_AZURE = 0xFF55E5FF;

    public static SaoPalette of(boolean dark) { return dark ? DARK : LIGHT; }

    public int tier(String id) {
        return switch (id) {
            case "common" -> TIER_COMMON;
            case "fine" -> TIER_FINE;
            case "treasured" -> TIER_TREASURED;
            case "crimson" -> TIER_CRIMSON;
            case "azure" -> TIER_AZURE;
            default -> rule;
        };
    }

    /**
     * Lettering that SAODG drew for a navy panel, re-inked for this sheet: neutrals become the sheet's ink or muted ink;
     * coloured runs keep their hue and are moved to 4.6:1 on the body (darkened on Light, lightened on Dark).
     */
    public int text(int legacy) {
        int alpha = (legacy >>> 24) == 0 ? 0xFF000000 : legacy & 0xFF000000, rgb = legacy & 0xFFFFFF;
        if (chroma(rgb) < .08F) { return alpha | (lightness(rgb) >= .78F ? ink : muted) & 0xFFFFFF; }
        return alpha | contrastTo(rgb, body & 0xFFFFFF, 4.6F);
    }

    /** HUD lettering on the HUD plate. */
    public int hudText(int legacy) {
        int alpha = (legacy >>> 24) == 0 ? 0xFF000000 : legacy & 0xFF000000, rgb = legacy & 0xFFFFFF;
        if (chroma(rgb) < .08F) { return alpha | (lightness(rgb) >= .78F ? hudInk : hudQuiet) & 0xFFFFFF; }
        return alpha | contrastTo(rgb, hudBody & 0xFFFFFF, 4.2F);
    }

    /** The pack's Auto clock: Light turns Dark from 12600 until 23200, Dark turns Light only from 23450 until 12350. */
    public static final int DUSK_IN = 12600, DAWN_IN = 23200, DAWN_OUT = 23450, DUSK_OUT = 12350;
    public static boolean clockDark(boolean dark, long time) {
        time = Math.floorMod(time, 24000L);
        return dark ? !(time >= DAWN_OUT || time < DUSK_OUT) : time >= DUSK_IN && time < DAWN_IN;
    }

    // ---- colour maths ----
    public static float chroma(int rgb) { int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255; return (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b))) / 255F; }
    public static float lightness(int rgb) { int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255; return (Math.max(r, Math.max(g, b)) + Math.min(r, Math.min(g, b))) / 510F; }
    private static double channel(int v) { double c = v / 255.0; return c <= .03928 ? c / 12.92 : Math.pow((c + .055) / 1.055, 2.4); }
    public static double luminance(int rgb) { return .2126 * channel(rgb >> 16 & 255) + .7152 * channel(rgb >> 8 & 255) + .0722 * channel(rgb & 255); }
    public static double contrast(int a, int b) { double x = luminance(a & 0xFFFFFF), y = luminance(b & 0xFFFFFF); return (Math.max(x, y) + .05) / (Math.min(x, y) + .05); }
    /** {@code rgb} moved just far enough from {@code panel} (hue kept) to reach {@code target}. */
    public static int contrastTo(int rgb, int panel, float target) {
        rgb &= 0xFFFFFF; if (contrast(rgb, panel) >= target) { return rgb; }
        boolean darken = luminance(panel & 0xFFFFFF) > .18; int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
        float lo = 0, hi = 1; int best = darken ? 0 : 0xFFFFFF;
        for (int i = 0; i < 18; i++) {
            float k = (lo + hi) / 2;
            int t = darken ? Math.round(r * (1 - k)) << 16 | Math.round(g * (1 - k)) << 8 | Math.round(b * (1 - k))
                    : Math.round(r + (255 - r) * k) << 16 | Math.round(g + (255 - g) * k) << 8 | Math.round(b + (255 - b) * k);
            if (contrast(t, panel) >= target) { best = t; hi = k; } else { lo = k; }
        }
        return best;
    }
    public static int alpha(int argb, float opacity) { int a = Math.round((argb >>> 24) * Math.max(0, Math.min(1, opacity))); return a << 24 | argb & 0xFFFFFF; }
    public static int mix(int from, int to, float t) {
        t = Math.max(0, Math.min(1, t)); int color = 0;
        for (int shift = 0; shift <= 24; shift += 8) { color |= Math.round(((from >>> shift) & 255) * (1 - t) + ((to >>> shift) & 255) * t) << shift; }
        return color;
    }
}
