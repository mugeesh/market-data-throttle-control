package com.marketdata;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThrottleEngineTest {

    private static final long SECOND_NANOS = Duration.ofSeconds(1).toNanos();     // 1 sec, 1_000ms
    private static final int MAX_PUBLISHES_PER_WINDOW = 100;

    private final ThrottleEngine throttleEngine = new ThrottleEngine(MAX_PUBLISHES_PER_WINDOW, SECOND_NANOS, SECOND_NANOS);


    @Test
    void symbolQuietForMoreThanIntervalIsPublishedImmediatelyOnNextUpdate() {
        throttleEngine.offer(marketData("0005.HK", "10", 1));
        throttleEngine.poll(0);
        throttleEngine.offer(marketData("0005.HK", "11", 2));
        MarketData published = throttleEngine.poll(3 * SECOND_NANOS);
        assertNotNull(published, "expected an immediate publish");
        assertEquals("11", published.price().toPlainString());
    }


    @Test
    void publishesAtMost100PerWindowAcrossSymbols() {
        for (int i = 0; i < 150; i++) {
            throttleEngine.offer(marketData("S" + i, "100", i + 1));
        }
        assertEquals(100, drainPublished(0).size(), "global cap is 100 publishes per window");
        assertEquals(50, drainPublished(SECOND_NANOS).size(), "remaining symbols publish as the window slides");
    }

    @Test
    void publishesLongestWaitingSymbolFirst() {
        for (int i = 0; i < 100; i++) {
            throttleEngine.offer(marketData("BUSY" + i, "1", 1));
        }
        throttleEngine.offer(marketData("QUIET", "1", 1));
        drainPublished(0); // first 100 publishes, in arrival order

        // Busy symbols update constantly, but QUIET has waited longest and must go next.
        for (int i = 0; i < 100; i++) {
            throttleEngine.offer(marketData("BUSY" + i, "2", 2));
        }
        MarketData published = throttleEngine.poll(SECOND_NANOS);
        assertNotNull(published, "expected a publish at t=1s");
        assertEquals("QUIET", published.symbol(),
                "the longest-waiting symbol must not be starved by busy ones");
    }

    @Test
    void testHighFrequencyUpdates() {
        // 1000 updates per symbol, all arriving in the same 1-second window.
        for (int i = 0; i < 1000; i++) {
            int price = 150 + i % 10;
            throttleEngine.offer(marketData("0005.HK", String.valueOf(price), i + 1));
            throttleEngine.offer(marketData("3988.HK", String.valueOf(2800 + i % 10), i + 1));
        }

        // Only the latest tick per symbol is published, once.
        Map<String, MarketData> firstWindow = drainPublished(0);
        assertEquals(2, firstWindow.size(), "one publish per symbol in the first window");
        assertEquals("159", firstWindow.get("0005.HK").price().toPlainString());
        assertEquals("2809", firstWindow.get("3988.HK").price().toPlainString());

        // New ticks arrive, but the per-symbol 1-second interval is still running.
        throttleEngine.offer(marketData("0005.HK", "160", 1001));
        throttleEngine.offer(marketData("3988.HK", "2810", 1001));
        assertTrue(drainPublished(SECOND_NANOS / 2).isEmpty(), "updates must be throttled within the window");

        // The next window publishes the newest tick for each symbol.
        Map<String, MarketData> secondWindow = drainPublished(SECOND_NANOS);
        assertEquals(2, secondWindow.size(), "one publish per symbol in the second window");
        assertEquals("160", secondWindow.get("0005.HK").price().toPlainString());
        assertEquals("2810", secondWindow.get("3988.HK").price().toPlainString());
    }


    private Map<String, MarketData> drainPublished(long now) {
        Map<String, MarketData> published = new HashMap<>();
        MarketData data;
        while ((data = throttleEngine.poll(now)) != null) {
            published.put(data.symbol(), data);
        }
        return published;
    }

    private static MarketData marketData(String tradeSymbol, String price, long updateTimeMillis) {
        return new MarketData(tradeSymbol, new BigDecimal(price), Instant.ofEpochMilli(updateTimeMillis));
    }
}
