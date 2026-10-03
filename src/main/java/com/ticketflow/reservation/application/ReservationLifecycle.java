package com.ticketflow.reservation.application;

import java.time.Instant;
import java.util.List;

/** Hold-first lifecycle contract for checkout. Call lock, existing-order lock, lockSeats, then guarded writes in one transaction. */
public interface ReservationLifecycle {
    record Item(long sessionSeatId,long unitAmountMinor,String currency) { }
    record Hold(long id,long userId,long sessionId,String status,Instant expiresAt,List<Item> items) { }
    record Seat(long id,String sectionName,String rowLabel,String seatNumber) { }
    record SoldItem(long sessionSeatId,long orderItemId) { }
    Hold lock(long holdId);
    void lockSeats(Hold hold);
    List<Seat> requireHeldSeats(Hold hold);
    void settle(Hold hold,List<SoldItem> items);
    void terminate(Hold hold,String targetState);
    List<Long> expiryCandidates();
}
