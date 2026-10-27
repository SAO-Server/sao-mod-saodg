package cn.saodg.api;

public record Query<T>(Status status, T value, String reason) {
    public enum Status { KNOWN, UNAVAILABLE, UNSUPPORTED, ERROR }
    public Query {
        if (status == null || reason == null || (status == Status.KNOWN) != (value != null)) { throw new IllegalArgumentException("invalid integration query"); }
    }
    public boolean known() { return status == Status.KNOWN; }
    public static <T> Query<T> known(T value) { return new Query<>(Status.KNOWN, value, ""); }
    public static <T> Query<T> unknown(Status status, String reason) { return new Query<>(status, null, reason); }
}
