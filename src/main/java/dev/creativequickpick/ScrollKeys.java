package dev.creativequickpick;

/** Two opposing scroll keys. Use one monotonic millisecond clock for press and poll. */
final class ScrollKeys {
    private static final int DELAY_MS = 250;
    private static final int ROWS_PER_SECOND = 12;
    private static final int STALL_MS = 500;

    private int active;
    private boolean otherHeld, resume;
    private long startedAt, lastPoll, repeated;

    int press(int direction, long nowMs) {
        if (direction != -1 && direction != 1) return 0;
        if (active == direction || otherHeld) return 0; // ignore OS repeats from either key
        otherHeld = active != 0;
        active = direction;
        start(nowMs);
        return active;
    }

    void release(int direction) {
        if (direction != -1 && direction != 1) return;
        if (direction == active) {
            // The most recently pressed key wins. Resume the older key without a phantom tap.
            active = otherHeld ? -active : 0;
            resume = otherHeld;
        }
        otherHeld = false;
    }

    private void start(long nowMs) {
        resume = false;
        startedAt = lastPoll = nowMs;
        repeated = 0;
    }

    int poll(long nowMs) {
        if (active == 0) return 0;
        long gap = nowMs - lastPoll;
        if (gap < 0 || gap > STALL_MS) {
            reset();
            return 0;
        }
        if (resume) start(nowMs);
        lastPoll = nowMs;
        long elapsed = nowMs - startedAt - DELAY_MS;
        if (elapsed < 0) return 0;
        // Derive the total before rounding so 83⅓ ms intervals don't drift at any frame rate.
        long due = 1 + elapsed * ROWS_PER_SECOND / 1000;
        int rows = (int) (due - repeated);
        repeated = due;
        return active * rows;
    }

    void reset() {
        active = 0;
        otherHeld = resume = false;
    }
}
