package cn.saodg.client;

/** Tracks one mutation until the server acknowledges it. A refresh never retries a mutation. */
public final class PendingUiAction {
    private long sequence;
    private long started;
    private String kind = "";

    public boolean begin(long request, String action, long now) {
        if (waiting()) { return false; }
        sequence = request; kind = action; started = now; return true;
    }
    public boolean waiting() { return !kind.isEmpty(); }
    public String kind() { return kind; }
    public boolean timedOut(long now) { return waiting() && now - started >= 10000; }
    /** Releases input only; the accompanying authoritative state determines the operation's result. */
    public void acknowledge(long request) { if (request >= sequence) { clear(); } }
    public void clear() { sequence = 0; started = 0; kind = ""; }
}
