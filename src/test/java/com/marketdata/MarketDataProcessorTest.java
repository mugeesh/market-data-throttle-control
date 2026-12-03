package com.marketdata;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class MarketDataProcessorTest {
    private static final long SECOND_NANOS = Duration.ofSeconds(1).toNanos();
    private static final long TOLERANCE_NANOS = Duration.ofMillis(50).toNanos();

    private RecordingProcessor processor;

    @BeforeEach
    void setUp() {
        processor = new RecordingProcessor();
    }

    @AfterEach
    void tearDown() {
        processor.close();
    }

    @Test
    void publishesNothingWhenNoDataArrives() {
        assertTrue(processor.published.isEmpty());
    }

    @Test
    void publishesSingleMessage() {
        processor.onMessage(marketData("0005.HK", "100", 1));

        waitUntil("the message to be published",
                () -> processor.published.size() == 1,
                Duration.ofSeconds(1)
        );

        assertEquals("0005.HK", processor.published.getFirst().data.symbol());
        assertEquals("100", processor.published.getFirst().data.price().toPlainString());
    }

    @Test
    void publishesLatestTickAndDropsLateTicks() {
        long exchangeTime = 1_000_000L; // exchange timestamp in milliseconds

        processor.onMessage(marketData("0005.HK", "100", exchangeTime));
        processor.onMessage(marketData("0005.HK", "200", exchangeTime + 100));
        processor.onMessage(marketData("0005.HK", "50", exchangeTime - 100));

        waitUntil("the latest HSBC tick to be published",
                () -> lastPublished("0005.HK") != null
                        && lastPublished("0005.HK").price().toPlainString().equals("200"),
                Duration.ofSeconds(3));

        assertTrue(publishedFor("0005.HK").stream()
                        .noneMatch(p -> p.data().price().toPlainString().equals("50")),
                "a late tick must never be published");
    }

    @Test
    void publishesEachSymbolAtMostOncePerSecond() {
        // First burst: all ticks arrive before the first publish.
        for (int i = 0; i < 100; i++) {
            processor.onMessage(marketData("0005.HK", String.valueOf(100 + i), i));
        }
        waitUntil("the first HSBC publish",
                () -> publishedFor("0005.HK").size() == 1,
                Duration.ofSeconds(2));

        // Second burst: arrives immediately after the first publish, so it must wait for cooldown.
        for (int i = 0; i < 100; i++) {
            processor.onMessage(marketData("0005.HK", String.valueOf(200 + i), 1_000 + i));
        }
        waitUntil("the HSBC publish",
                () -> publishedFor("0005.HK").size() == 2,
                Duration.ofSeconds(5));

        List<Long> times = publishedFor("0005.HK").stream().map(Published::atNanos).toList();
        long gap = times.get(1) - times.get(0);
        assertTrue(gap >= SECOND_NANOS - TOLERANCE_NANOS,
                "two HSBC publishes were only " + TimeUnit.NANOSECONDS.toMillis(gap) + "ms apart");
        assertEquals("299", lastPublished("0005.HK").price().toPlainString(),
                "the newest tick of the second burst must be published");
    }
    @Test
    void publishesAtMost100TimesPerSlidingSecond() {
        int symbols = 250;

        // 250 distinct symbols make the global limit observable across several batches.
        for (int i = 0; i < symbols; i++) {
            processor.onMessage(marketData("SYM" + i, "100", i + 1L));
        }
        waitUntil("all " + symbols + " symbols to be published",
                () -> processor.published.stream()
                        .map(p -> p.data().symbol())
                        .distinct()
                        .count() == symbols,
                Duration.ofSeconds(10));

        List<Long> times = processor.published.stream()
                .map(Published::atNanos)
                .sorted()
                .toList();

        assertEquals(symbols, times.size());

        // Any 101 consecutive publishes must span at least one second.
        for (int i = 100; i < times.size(); i++) {
            long gap = times.get(i) - times.get(i - 100);
            assertTrue(gap >= SECOND_NANOS - TOLERANCE_NANOS,
                    "101 publishes happened within " + TimeUnit.NANOSECONDS.toMillis(gap) + "ms");
        }
    }

    private record Published(MarketData data, long atNanos) {
    }

    private static final class RecordingProcessor extends MarketDataProcessor {
        final List<Published> published = new CopyOnWriteArrayList<>();

        @Override
        public void publishAggregatedMarketData(MarketData data) {
            published.add(new Published(data, System.nanoTime()));
        }
    }


    private MarketData lastPublished(String symbol) {
        MarketData last = null;
        for (Published publish : processor.published) {
            if (publish.data().symbol().equals(symbol)) {
                last = publish.data();
            }
        }
        return last;
    }

    private List<Published> publishedFor(String symbol) {
        return processor.published.stream()
                .filter(p -> p.data().symbol().equals(symbol))
                .toList();
    }

    private static MarketData marketData(String symbol, String price, long updateTimeMillis) {
        return new MarketData(symbol, new BigDecimal(price), Instant.ofEpochMilli(updateTimeMillis));
    }

    private static void waitUntil(String description, BooleanSupplier condition, Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() - deadline < 0) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                TimeUnit.MILLISECONDS.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for " + description);
            }
        }
        fail("timed out waiting for " + description);
    }
}
