package com.marketdata;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlidingWindowRateLimiterTest {

    private static final long ONE_SEC_WINDOW_MILLIS = Duration.ofSeconds(1).toMillis();   // 1000 ms

    @Test
    void allowsUpToLimitThenBlocksWithinWindow() {
        SlidingWindowRateLimiter limiter = new SlidingWindowRateLimiter(3, ONE_SEC_WINDOW_MILLIS);
        assertTrue(limiter.tryAcquire(0));
        assertTrue(limiter.tryAcquire(10));
        assertTrue(limiter.tryAcquire(20));
        //more than 3
        assertFalse(limiter.tryAcquire(30));
        assertFalse(limiter.tryAcquire(999));
    }

    @Test
    void permitFreesExactlyOneWindowAfterOldestAcquisition() {
        SlidingWindowRateLimiter limiter = new SlidingWindowRateLimiter(3, ONE_SEC_WINDOW_MILLIS);
        assertTrue(limiter.tryAcquire(0));
        assertTrue(limiter.tryAcquire(10));
        assertTrue(limiter.tryAcquire(20));

        assertEquals(1_000, limiter.nextAvailableAt(500));
        assertTrue(limiter.tryAcquire(1_000));
        // Next permit frees when the acquisition at t=10 leaves the window
        assertFalse(limiter.tryAcquire(1_009));
        assertTrue(limiter.tryAcquire(1_010));
        assertFalse(limiter.tryAcquire(1_015));
        assertTrue(limiter.tryAcquire(2_015));
    }

    @Test
    void isSlidingNotFixedWindow() {
        // A fixed window [0,1000) [1000,2000) would allow 2 at t=999 and 2 more at t=1000.
        SlidingWindowRateLimiter limiter = new SlidingWindowRateLimiter(2, ONE_SEC_WINDOW_MILLIS);
        assertTrue(limiter.tryAcquire(999));
        assertTrue(limiter.tryAcquire(999));
        assertFalse(limiter.tryAcquire(1_000));
        assertTrue(limiter.tryAcquire(1_999));
    }


    @Test
    void nextAvailableAtIsNowWhenCapacityRemains() {
        SlidingWindowRateLimiter limiter = new SlidingWindowRateLimiter(2, ONE_SEC_WINDOW_MILLIS);
        limiter.tryAcquire(0);
        assertEquals(5, limiter.nextAvailableAt(5));
    }


    @Test
    void worksWithNegativeNanoTimeValues() {
        // System.nanoTime() may be negative; only differences are meaningful.
        SlidingWindowRateLimiter limiter = new SlidingWindowRateLimiter(1, ONE_SEC_WINDOW_MILLIS);
        long start = Long.MIN_VALUE + 10;
        assertTrue(limiter.tryAcquire(start));
        assertFalse(limiter.tryAcquire(start + 999));
        assertTrue(limiter.tryAcquire(start + 1_000));
    }


}
