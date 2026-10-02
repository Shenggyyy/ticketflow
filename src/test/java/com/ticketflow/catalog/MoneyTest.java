package com.ticketflow.catalog;

import com.ticketflow.catalog.domain.Money;
import com.ticketflow.shared.api.ApiException;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class MoneyTest {
    @Test void boundsUnitPricesForFourSeatOrdersWithoutFloatingPoint() {
        assertThat(new Money(12345,"CNY").amountMinor()).isEqualTo(12345);
        assertThat(new Money(0,"CNY").amountMinor()).isZero();
        assertThatThrownBy(()->new Money(-1,"CNY")).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->new Money(Long.MAX_VALUE,"CNY")).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->new Money(1,"USD")).isInstanceOf(ApiException.class);
        assertThat(Math.multiplyExact(new Money(Long.MAX_VALUE/4,"CNY").amountMinor(),4)).isPositive();
    }
}
