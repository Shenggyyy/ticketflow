package com.ticketflow.catalog.application;

import java.time.Instant;

/** Read-only catalog display context for ticket snapshots; no repository crosses module boundaries. */
public interface TicketCatalog {
    record Context(long sessionId,String eventName,String venueName,Instant startTime,String timezone) { }
    Context ticketContext(long sessionId);
}
