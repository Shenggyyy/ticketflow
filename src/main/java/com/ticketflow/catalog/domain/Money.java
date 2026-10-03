package com.ticketflow.catalog.domain;

import com.ticketflow.shared.api.ApiException;

public record Money(long amountMinor, String currency) {
    public Money {
        if (amountMinor < 0 || amountMinor > Long.MAX_VALUE/4 || !"CNY".equals(currency))
            throw ApiException.invalid("V1 requires CNY minor units between 0 and Long.MAX_VALUE/4");
    }
}
