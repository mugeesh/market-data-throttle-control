package com.marketdata;

import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The throttling rules
 *
 **/
final class ThrottleEngine {

    enum OfferResult {
        // queued now, publisher would wake up
        SCHEDULED,
        // in already queued
        CONFLATED,
        // data already pending or ignored.
        STALE_DROPPED
    }

    private static final Comparator<TradeSymbolState> BY_ELIGIBILITY =
            Comparator.comparingLong((TradeSymbolState s) -> s.eligibleTimestamp)
                    .thenComparingLong(s -> s.queueSequence);

    private final SlidingWindowRateLimiter slidingWindowRateLimiter;
    private final PriorityQueue<TradeSymbolState> publishQueue = new PriorityQueue<>(BY_ELIGIBILITY);

    // Publisher thread only: arrival order, only the publisher thread runs
    private long nextQueueSequence;


    private final ConcurrentHashMap<String, TradeSymbolState> symbolState = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<TradeSymbolState> inboxQueue = new ConcurrentLinkedQueue<>();

    private final long symbolIntervalNanos;

    ThrottleEngine(int maxPublishesPerWindow, long windowNanos, long symbolIntervalNanos) {
        this.slidingWindowRateLimiter = new SlidingWindowRateLimiter(maxPublishesPerWindow, windowNanos);
        this.symbolIntervalNanos = symbolIntervalNanos;
    }


    OfferResult offer(MarketData data) {
        TradeSymbolState tradeSymbolState = symbolState.computeIfAbsent(data.symbol(), s -> new TradeSymbolState());

        if (isOlder(data, tradeSymbolState.lastPublishedData)) {
            return OfferResult.STALE_DROPPED;  // older than what we already sent
        }

        //pending data override if exits
        MarketData previous = tradeSymbolState.pendingData.getAndAccumulate(data, ThrottleEngine::newer);
        if (isOlder(data, previous)) {
            return OfferResult.STALE_DROPPED;  // older than the tick already waiting
        }

        if (tradeSymbolState.queued.compareAndSet(false, true)) {
            inboxQueue.offer(tradeSymbolState); // add into queue if not
            return OfferResult.SCHEDULED;
        }
        return OfferResult.CONFLATED;// already waiting in the queue
    }

    MarketData poll(long now) {
        drainInboxQueue(now);
        while (true) {
            TradeSymbolState head = publishQueue.peek();
            if (head == null || now - head.eligibleTimestamp < 0
                    //global rate limit hit
                    || slidingWindowRateLimiter.isRateLimited(now)) {
                return null;
            }
            publishQueue.poll();

            //Clear the flag BEFORE emptying the slot
            head.queued.set(false);
            MarketData data = head.pendingData.getAndSet(null);
            if (data == null) {
                continue; // leftover entry: its tick was already taken by an earlier publish
            }
            if (isOlder(data, head.lastPublishedData)) {
                continue; //out of order
            }

            slidingWindowRateLimiter.tryAcquire(now); // always succeeds, availability was checked above

            head.lastPublishedData = data;
            head.lastPublishedTimestamp = now;
            return data;
        }
    }

    //1-second per-symbol cooldown
    private void drainInboxQueue(long now) {
        TradeSymbolState tradeSymbolState;
        while ((tradeSymbolState = inboxQueue.poll()) != null) {
            if (tradeSymbolState.lastPublishedData == null) {
                tradeSymbolState.eligibleTimestamp = now;
            } else {
                tradeSymbolState.eligibleTimestamp = later(now, tradeSymbolState.lastPublishedTimestamp + symbolIntervalNanos);
            }
            tradeSymbolState.queueSequence = nextQueueSequence++;
            publishQueue.add(tradeSymbolState);
        }
    }

    long nextPublishTime(long now) {
        drainInboxQueue(now);
        TradeSymbolState head = publishQueue.peek();
        if (head == null) {
            return Long.MAX_VALUE;
        }
        return later(head.eligibleTimestamp, slidingWindowRateLimiter.nextAvailableAt(now));
    }

    private static boolean isOlder(MarketData data, MarketData reference) {
        return reference != null && data.updateTime().isBefore(reference.updateTime());
    }

    private static MarketData newer(MarketData current, MarketData offered) {
        return current == null || !offered.updateTime().isBefore(current.updateTime()) ? offered : current;
    }

    private static long later(long a, long b) {
        return a - b >= 0 ? a : b;
    }

    private static final class TradeSymbolState {
        //shared thread
        final AtomicReference<MarketData> pendingData = new AtomicReference<>();
        final AtomicBoolean queued = new AtomicBoolean(false);
        volatile MarketData lastPublishedData;
        //for publisher
        long lastPublishedTimestamp;
        long eligibleTimestamp;
        long queueSequence;
    }

}
