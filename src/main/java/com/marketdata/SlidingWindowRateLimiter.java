package com.marketdata;

/**
 * Exact sliding-window limiter:
 **/

final class SlidingWindowRateLimiter {

    private final long[] timestamps;
    private final long windowInNanos;

    private int size;
    private int oldest;

    public SlidingWindowRateLimiter(int maxPublishesPerWindow, long windowNanos) {
        if (maxPublishesPerWindow <= 0)
            throw new IllegalArgumentException("maxPublishesPerWindow must be > 0");
        if (windowNanos <= 0) {
            throw new IllegalArgumentException("windowNanos must be > 0");
        }
        this.timestamps = new long[maxPublishesPerWindow];
        this.windowInNanos = windowNanos;
    }

    public long nextAvailableAt(long now) {
        if (size < timestamps.length) {
            return now;
        }
        long availableAt = timestamps[oldest] + windowInNanos;
        return availableAt - now > 0 ? availableAt : now;
    }

    public boolean tryAcquire(long now) {
        if (size < timestamps.length) {
            int index = (oldest + size) % timestamps.length;
            timestamps[index] = now;
            size++;
            return true;
        }
        if (now - timestamps[oldest] < windowInNanos) {
            return false;
        }
        // Window is full: overwrite the oldest timestamp, which has just slid out of the window.
        timestamps[oldest] = now;
        oldest = (oldest + 1) % timestamps.length;
        return true;
    }

}
