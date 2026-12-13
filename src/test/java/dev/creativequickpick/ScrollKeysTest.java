package dev.creativequickpick;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ScrollKeysTest {
    private final ScrollKeys keys = new ScrollKeys();

    @Test void tapDoesNotRepeatAfterRelease() {
        assertEquals(-1, keys.press(-1, 0));
        assertEquals(0, keys.poll(249));
        keys.release(-1);
        assertEquals(0, keys.poll(250));
        assertEquals(-1, keys.press(-1, 251));
        assertEquals(0, keys.press(-1, 490));
        assertEquals(-1, keys.poll(501));
        assertEquals(0, keys.poll(501));
        assertEquals(0, keys.poll(584));
        assertEquals(-1, keys.poll(585));
    }

    @Test void longHoldIsIndependentOfFrameRateAndSystemRepeat() {
        for (int step : new int[]{7, 16, 33, 50, 113, 250}) {
            keys.reset();
            assertEquals(1, keys.press(1, 0));
            int rows = 0;
            for (int time = step; time < 60_250; time += step) {
                assertEquals(0, keys.press(1, time));
                rows += keys.poll(time);
            }
            rows += keys.poll(60_250);
            assertEquals(1 + 60 * 12, rows);
        }
    }

    @Test void newestKeyWinsUntilReleasedThenOlderKeyResumesAfterDelay() {
        assertEquals(1, keys.press(1, 0));
        assertEquals(-1, keys.press(-1, 200));
        assertEquals(0, keys.press(1, 245));
        assertEquals(0, keys.poll(250));
        assertEquals(0, keys.press(-1, 300));
        assertEquals(-1, keys.poll(450));
        keys.release(-1);
        assertEquals(0, keys.poll(460));
        assertEquals(0, keys.press(1, 480));
        assertEquals(0, keys.poll(709));
        assertEquals(1, keys.poll(710));
        keys.release(1);
        assertEquals(0, keys.poll(810));
    }

    @Test void releasingOlderKeyDoesNotInterruptCurrentRepeat() {
        keys.press(-1, 0);
        keys.press(1, 80);
        keys.release(-1);
        keys.release(-1);
        assertEquals(1, keys.poll(330));
        assertEquals(3, keys.poll(580));
        keys.release(1);
        assertEquals(0, keys.poll(680));
    }

    @Test void focusLossAndClockDiscontinuitiesDropAllPendingMotion() {
        keys.press(-1, 0);
        keys.press(1, 150);
        keys.reset();
        assertEquals(0, keys.poll(450));
        assertEquals(1, keys.press(1, 500));
        assertEquals(1, keys.poll(750));
        assertEquals(0, keys.poll(600_000));
        assertEquals(0, keys.poll(600_250));
        assertEquals(-1, keys.press(-1, 600_300));
        assertEquals(0, keys.poll(600_200));
        assertEquals(0, keys.poll(600_550));
    }
}
