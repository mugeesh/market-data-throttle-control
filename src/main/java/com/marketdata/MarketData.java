package com.marketdata;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record MarketData(String symbol, BigDecimal price, Instant updateTime) {

    public MarketData {
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(updateTime, "updateTime");
        if (symbol.isBlank()) {
            throw new IllegalArgumentException("symbol must not be blank");
        }
    }
}
