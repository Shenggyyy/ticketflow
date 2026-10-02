package com.ticketflow.catalog.application;

import java.math.BigDecimal;
import java.util.List;

/** Narrow venue-owned contract used by catalog publication. */
public interface VenueCatalog {
    record Venue(String id, String name, String address, String timezone) { }
    record PhysicalSeat(String id, String sectionId, String rowLabel, String seatNumber, int positionInRow,
            String blockKey, BigDecimal xCoordinate, BigDecimal yCoordinate, boolean enabled) { }
    record Section(String id, String name, int displayOrder, List<PhysicalSeat> seats) { }
    record Layout(Venue venue, List<Section> sections) { }
    Venue requireVenue(long id);
    Layout layout(long id);
    Venue lock(long id);
    void freeze(long id);
}
