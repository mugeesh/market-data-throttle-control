# Test Results

**Result: all 14 tests passed.**

```text
Tests run: 14, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

## How to run

```bash
# Requires JDK 21
mvn clean test
```

## What is tested

| Test class | Tests | Coverage |
|---|---:|---|
| `MarketDataProcessorTest` | 5 | End-to-end behaviour with the real publisher thread |
| `SlidingWindowRateLimiterTest` | 5 | Exact sliding-window limit and boundary behaviour |
| `ThrottleEngineTest` | 4 | Per-symbol conflation, global window scheduling, fairness under saturation |

### Requirement coverage

| Requirement | Verified by |
|---|---|
| No more than 100 publishes in any rolling second | `publishesAtMost100TimesPerSlidingSecond`, `publishesAtMost100PerWindowAcrossSymbols`, `isSlidingNotFixedWindow` |
| No more than one update per symbol per second | `publishesEachSymbolAtMostOncePerSecond`, `testHighFrequencyUpdates` |
| Latest market data is published | `publishesLatestTickAndDropsLateTicks`, `testHighFrequencyUpdates` |
| Latest data for every symbol is eventually published | `publishesLatestTickAndDropsLateTicks`, `testHighFrequencyUpdates` |
| No symbol is starved when more than 100 symbols compete | `publishesLongestWaitingSymbolFirst` |
| No input produces no output | `publishesNothingWhenNoDataArrives` |
| Basic single-message path | `publishesSingleMessage` |
| Quiet symbol publishes immediately on its next update | `symbolQuietForMoreThanIntervalIsPublishedImmediatelyOnNextUpdate` |

## Notes

- `MarketDataProcessorTest` runs the real `MarketDataProcessor` and a real publisher
  thread. It waits for observable results instead of using fixed sleeps, so it is not
  sensitive to small timing changes.
- `SlidingWindowRateLimiterTest` and `ThrottleEngineTest` pass explicit timestamps, so the
  exact one-second boundary is tested deterministically.
- Run `mvn clean test` to see the raw Maven output for yourself.
