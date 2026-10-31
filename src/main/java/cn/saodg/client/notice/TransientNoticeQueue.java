package cn.saodg.client.notice;

import java.util.ArrayDeque;

/** Bounded, coalescing presentation queue. Carries no gameplay state or authority. */
public final class TransientNoticeQueue<T> {
    public record Notice<T>(String group, int priority, long duration, T value) {}
    public record Active<T>(Notice<T> notice, long age) {}
    private final ArrayDeque<Notice<T>> pending = new ArrayDeque<>();
    private Notice<T> current;
    private long since;
    private java.util.UUID context;

    /** Context is the admitted run (or lobby), never a reusable physical slot. */
    public void context(java.util.UUID next) {
        if (!java.util.Objects.equals(context, next)) { clear(); context = next; }
    }

    public void offer(Notice<T> notice, long now) {
        if (notice.duration() <= 0 || notice.duration() > 15000) { throw new IllegalArgumentException("invalid notice duration"); }
        advance(now);
        if (current == null || current.group().equals(notice.group()) && notice.priority() >= current.priority() || notice.priority() > current.priority()) {
            pending.removeIf(old -> old.group().equals(notice.group())); current = notice; since = now; return;
        }
        pending.removeIf(old -> old.group().equals(notice.group()));
        if (pending.size() >= 3) { if (notice.priority() < pending.peekFirst().priority()) { return; } pending.removeFirst(); }
        pending.addLast(notice);
    }
    public Active<T> active(long now) { advance(now); return current == null ? null : new Active<>(current, Math.max(0, now - since)); }
    public int pendingCount() { return pending.size(); }
    public void clear() { current = null; pending.clear(); }
    private void advance(long now) {
        if (current != null && now - since >= current.duration()) { current = pending.pollFirst(); since = now; }
    }
}
