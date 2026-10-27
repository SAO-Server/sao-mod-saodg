package cn.saodg.domain.layout;

public record Cell(int x, int z) {
    public Cell add(Cell other) { return new Cell(x + other.x, z + other.z); }
    public Cell add(int dx, int dz) { return new Cell(x + dx, z + dz); }
}
