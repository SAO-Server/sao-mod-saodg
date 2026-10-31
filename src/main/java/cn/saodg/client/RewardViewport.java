package cn.saodg.client;

/** Fits a captured reward canvas to the current GUI viewport, including its input coordinates. */
public record RewardViewport(float x, float y, float scale, float sourceX, float sourceY) {
    public static RewardViewport fit(int width, int height, float left, float top, float canvasWidth, float canvasHeight) {
        float scale = Math.min(1, Math.min(Math.max(1, width - 12) / canvasWidth, Math.max(1, height - 12) / canvasHeight));
        return new RewardViewport((width - canvasWidth * scale) / 2, (height - canvasHeight * scale) / 2, scale, left, top);
    }

    public double localX(double screenX) { return (screenX - x) / scale + sourceX; }
    public double localY(double screenY) { return (screenY - y) / scale + sourceY; }
    public double screenX(double localX) { return x + (localX - sourceX) * scale; }
    public double screenY(double localY) { return y + (localY - sourceY) * scale; }
}
