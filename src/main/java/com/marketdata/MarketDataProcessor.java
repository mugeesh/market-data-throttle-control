package com.marketdata;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import java.util.logging.Level;
import java.util.logging.Logger;

public class MarketDataProcessor implements AutoCloseable {

    private static final Logger LOGGER = Logger.getLogger(MarketDataProcessor.class.getName());


    public static final int MAX_PUBLISHES_PER_WINDOW = 100;
    public static final Duration DEFAULT_WINDOW = Duration.ofSeconds(1);
    public static final Duration DEFAULT_PER_SYMBOL_INTERVAL = Duration.ofSeconds(1);

    private final AtomicBoolean started = new AtomicBoolean(false);
    private volatile boolean closed;

    private final ThrottleEngine throttleEngine;
    private final Thread publisherThread;

    public MarketDataProcessor() {
        this.throttleEngine = new ThrottleEngine(MAX_PUBLISHES_PER_WINDOW, DEFAULT_WINDOW.toNanos(), DEFAULT_PER_SYMBOL_INTERVAL.toNanos());
        this.publisherThread = Thread.ofPlatform()
                .daemon()
                .name("market-data-publisher")
                .unstarted(this::publishLoop);
    }

    public void onMessage(MarketData data) {
        if (data == null || closed) {
            //bad data
            return;
        }
        start(); // After the very first message

        if (throttleEngine.offer(data) == ThrottleEngine.OfferResult.SCHEDULED) {
            LockSupport.unpark(publisherThread);
        }
    }

    public void start() {
        if (!closed && started.compareAndSet(false, true)) {
            publisherThread.start();
        }
    }

    private void publishLoop() {
        while (!closed) {
            MarketData data = throttleEngine.poll(System.nanoTime());
            if (data != null) {
                publishSafely(data);
                continue; // publish everything that is due before sleeping
            }
            long now = System.nanoTime();
            long next = throttleEngine.nextPublishTime(now);

            if (next == Long.MAX_VALUE) {
                LockSupport.park(this);
            } else {
                long delay = next - now;
                if (delay > 0) {
                    LockSupport.parkNanos(this, delay);
                }
            }
        }
    }

    private void publishSafely(MarketData data) {
        try {
            publishAggregatedMarketData(data);
        } catch (RuntimeException e) {
            LOGGER.log(Level.WARNING, "Failed to publish " + data, e);
        }
    }

    // Publish aggregated and throttled market data
    public void publishAggregatedMarketData(MarketData data) {
        // Do Nothing, assume implemented.
    }


    @Override
    public void close() {
        closed = true;
        LockSupport.unpark(publisherThread);
        if (!started.get()) {
            return;
        }
        try {
            publisherThread.join(2_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

