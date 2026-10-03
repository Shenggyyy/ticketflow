package com.ticketflow.order.domain;

import com.ticketflow.shared.api.ApiException;
import java.util.List;

public record OrderTotal(long amountMinor,String currency) {
    public record Price(long amountMinor,String currency) { }
    public static OrderTotal sum(List<Price> prices) {
        if(prices==null || prices.isEmpty() || prices.size()>4) throw ApiException.invalid("Order requires 1–4 prices");
        long total=0;
        for(var price:prices) {
            if(price==null || price.amountMinor()<0 || !"CNY".equals(price.currency())) throw ApiException.invalid("Invalid order price or currency");
            try { total=Math.addExact(total,price.amountMinor()); }
            catch(ArithmeticException overflow) { throw ApiException.invalid("Order total exceeds supported range"); }
        }
        return new OrderTotal(total,"CNY");
    }
}
