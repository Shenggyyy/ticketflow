package com.ticketflow.ticket.application;

import java.time.Instant;
import java.util.List;

public interface TicketIssuance {
    record Item(long orderItemId,long sessionSeatId,long sessionId,String sectionName,String rowLabel,String seatNumber,long unitAmountMinor,String currency) { }
    void issue(long orderId,long ownerUserId,List<Item> items,Instant now);
}
