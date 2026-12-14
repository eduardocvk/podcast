package com.eduardocvk.podcast;

/** One gesture per physical press, even if a remote repeats DOWN. */
final class TransportPress {
    static final int SKIP_SECONDS = 30;
    private static final long HOLD_MS = 650;

    static long target(long base, long duration, int seconds) {
        long target = base + seconds * 1000L;
        // Don't force completion and deletion at the end of a downloaded episode.
        return target >= duration ? Math.max(base, duration - 1000) : Math.max(0, target);
    }

    enum Action { NONE, BACK, FORWARD, PREVIOUS, NEXT }
    private int code;
    private boolean forward;
    private long started;

    Action down(int key, boolean ahead, long time, boolean repeated, boolean longPress) {
        if (repeated) {
            if (code != key || (!longPress && time - started < HOLD_MS)) return Action.NONE;
            return finish(true);
        }
        Action previous = timeout();
        code = key;
        forward = ahead;
        started = time;
        return previous;
    }

    Action up(int key, long time, boolean cancelled) {
        if (code != key) return Action.NONE;
        if (cancelled) { reset(); return Action.NONE; }
        return finish(time - started >= HOLD_MS);
    }

    boolean pending() { return code != 0; }
    void reset() { code = 0; }
    Action timeout() { return pending() ? finish(false) : Action.NONE; }

    private Action finish(boolean held) {
        reset();
        if (held) return forward ? Action.NEXT : Action.PREVIOUS;
        return forward ? Action.FORWARD : Action.BACK;
    }
}
