package cn.saodg.client;

/** Places the complete overlay inside the current GUI viewport, retaining the user's preferred scale. */
public record HudLayout(int x, int y, double scale) {
    public static HudLayout fit(int width, int height, int contentWidth, int contentHeight,
                                double preferredScale, double anchorX, double anchorY) {
        if (width <= 0 || height <= 0 || contentWidth <= 0 || contentHeight <= 0) {
            throw new IllegalArgumentException("positive viewport and overlay dimensions required");
        }
        int paddingX = width > 8 ? 4 : 0, paddingY = height > 8 ? 4 : 0;
        int availableWidth = width - 2 * paddingX, availableHeight = height - 2 * paddingY;
        double preferred = Double.isFinite(preferredScale) && preferredScale > 0 ? preferredScale : .85;
        double scale = Math.min(preferred, Math.min((double) availableWidth / contentWidth, (double) availableHeight / contentHeight));
        int x = paddingX + (int) Math.floor(Math.max(0, availableWidth - contentWidth * scale) * anchor(anchorX));
        int y = paddingY + (int) Math.floor(Math.max(0, availableHeight - contentHeight * scale) * anchor(anchorY));
        return new HudLayout(x, y, scale);
    }

    private static double anchor(double value) { return Double.isFinite(value) ? Math.max(0, Math.min(1, value)) : 0; }
}
