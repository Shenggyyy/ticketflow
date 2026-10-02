package com.ticketflow.reservation.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Catalog-approved immutable inventory definition; publication joins the caller's database transaction. */
public interface InventoryPublication {
    record SeatDefinition(long physicalSeatId,long priceTierId,long sectionId,String sectionName,int sectionDisplayOrder,
            String rowLabel,String seatNumber,int positionInRow,String blockKey,BigDecimal xCoordinate,BigDecimal yCoordinate,long amountMinor,String currency) { }
    record Definition(long sessionId,Instant salesStartTime,Instant salesEndTime,List<SeatDefinition> seats) { }
    record SeatView(String id,String seatId,String sectionId,String sectionName,String rowLabel,String seatNumber,int positionInRow,
            String blockKey,BigDecimal xCoordinate,BigDecimal yCoordinate,String priceTierId,String amountMinor,String currency,String status,long version) { }
    void define(Definition definition);
    List<SeatView> seats(long sessionId);
}
