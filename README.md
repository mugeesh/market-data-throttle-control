## Market Data Throttle Control

A Java service that ingests ticks on `onMessage` and publishes downstream at most 100 times per rolling second globally and once per symbol per second. Faster updates are conflated to the latest tick per symbol, so the newest data is always published.

### Requirements
1. Java 21
2. Maven

Make sure Maven is using Java 21:

```bash
mvn -version
```

### Run test

```bash
mvn test
```
Expected result:

```text
Tests run: 14, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

See [TEST-RESULTS.md](TEST-RESULTS.md) for a breakdown of what each test covers.

## Design

`onMessage` never blocks. It stores the newest tick in a per-symbol slot and wakes a single
background publisher thread. The publisher orders symbols by when they become eligible,
breaking ties by arrival order so the longest-waiting symbol goes first, then checks the global
sliding-window limiter and the per-symbol 1-second cooldown before calling
`publishAggregatedMarketData`.

`MarketData` is an immutable record of symbol, `BigDecimal` price, and `Instant` update
time. The global limit is an exact sliding window: the limiter remembers the last 100
publish times and only allows another publish once the oldest leaves the 1-second window.


### Assumptions

The feed thread is single, as stated in the brief. `updateTime` is the exchange timestamp
and is assumed monotonic per symbol; older ticks are dropped. If timestamps are equal, the
last arrival wins. The per-symbol cooldown is measured from publish time, and the global
window uses `System.nanoTime()`.

Everything is in memory, so there is no recovery or failover. Pending data may be dropped
when `close()` is called, symbol state is never evicted, and the downstream publish call is
assumed to be fast. A failure in the downstream call is logged and does not stop the
publisher thread.

### Limitations

- Symbol state is never evicted; a long-running process with a changing universe should age out idle symbols.
- One publisher thread: a slow downstream lowers the publish rate, but it never blocks the feed thread. The 100/s guarantee assumes the downstream call is fast; a blocking sink can stretch a batch.
