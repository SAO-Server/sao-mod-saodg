package cn.saodg.domain.layout;

public record Point(int x, int y, int z) {
    public Point add(Point other) { return new Point(x + other.x, y + other.y, z + other.z); }
}
