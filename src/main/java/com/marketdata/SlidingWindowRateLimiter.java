package com.marketdata;

/**
 * Exact sliding-window limiter:
 **/

final class SlidingWindowRateLimiter {

    private final long[] timestamps;
    private final long window;

    private int size;
    private int oldest;

    public SlidingWindowRateLimiter(int maxPublishesPerWindow, long window) {
        if (maxPublishesPerWindow <= 0) {
            throw new IllegalArgumentException("maxPublishesPerWindow must be > 0");
        }
        if (window <= 0) {
            throw new IllegalArgumentException("windowNanos must be > 0");
        }
        this.timestamps = new long[maxPublishesPerWindow];
        this.window = window;
    }

    public boolean isRateLimited(long now) {
        return size >= timestamps.length && now - timestamps[oldest] < window;
    }

    public long nextAvailableAt(long now) {
        if (size < timestamps.length) {
            return now; // room available now
        }
        long availableAt = timestamps[oldest] + window;
        return availableAt - now > 0 ? availableAt : now;
    }

    public boolean tryAcquire(long now) {
        if (size < timestamps.length) {
            int index = (oldest + size) % timestamps.length;
            timestamps[index] = now;
            size++;
            return true;
        }
        // Full buffer: reject unless the oldest permit has aged out of the window.
        long age = now - timestamps[oldest];
        if (age < window) {
            return false;
        }
        // Overwrite the oldest permit, which has just aged out of the window.
        timestamps[oldest] = now;
        oldest = (oldest + 1) % timestamps.length;
        return true;
    }

}
