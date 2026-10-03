package com.ticketflow.order;

import com.ticketflow.order.domain.OrderTotal;
import com.ticketflow.shared.api.ApiException;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class OrderTotalTest {
    @Test void checkedMinorUnitsRejectOverflowAndCurrencyMismatch() {
        assertThat(OrderTotal.sum(List.of(new OrderTotal.Price(12345,"CNY"),new OrderTotal.Price(0,"CNY"))).amountMinor()).isEqualTo(12345);
        assertThatThrownBy(()->OrderTotal.sum(List.of(new OrderTotal.Price(Long.MAX_VALUE,"CNY"),new OrderTotal.Price(1,"CNY")))).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->OrderTotal.sum(List.of(new OrderTotal.Price(-1,"CNY")))).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->OrderTotal.sum(List.of(new OrderTotal.Price(1,"USD")))).isInstanceOf(ApiException.class);
    }
}
