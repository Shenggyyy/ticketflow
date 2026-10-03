package com.ticketflow.support;

import com.ticketflow.catalog.application.*;
import com.ticketflow.catalog.domain.*;
import com.ticketflow.reservation.application.InventoryPublication;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.*;

public final class CatalogFixture {
    private CatalogFixture() { }
    public record Setup(long eventId,long venueId,long sectionId,long sessionId,long priceTierId,SalesWindow window,List<VenueCatalog.PhysicalSeat> seats) {
        public InventoryPublication.Definition definition() {
            return new InventoryPublication.Definition(sessionId,window.salesStartTime(),window.salesEndTime(),seats.stream().map(seat->
                    new InventoryPublication.SeatDefinition(Long.parseLong(seat.id()),priceTierId,sectionId,"Floor",0,seat.rowLabel(),seat.seatNumber(),seat.positionInRow(),seat.blockKey(),seat.xCoordinate(),seat.yCoordinate(),12345,"CNY")).toList());
        }
    }
    public static Setup create(CatalogService catalog,VenueService venues,PricingService prices,Clock clock,int count) {
        var venue=venues.createVenue("Synthetic hall","Test address","UTC");
        long venueId=Long.parseLong(venue.id());
        var section=venues.createSection(venueId,"Floor",0);
        long sectionId=Long.parseLong(section.id());
        List<VenueService.SeatInput> seats=new ArrayList<>();
        for(int i=1;i<=count;i++) seats.add(new VenueService.SeatInput("A",Integer.toString(i),i,i<=count/2?"left":"right",BigDecimal.valueOf(i),BigDecimal.ONE,true));
        var physical=venues.addSeats(sectionId,seats);
        var event=catalog.createEvent("Synthetic concert","Test event","MUSIC",null);
        var now=clock.instant(); var window=new SalesWindow(now.plusSeconds(3600),now.minusSeconds(60),now.plusSeconds(1800),"UTC");
        var session=catalog.createSession(Long.parseLong(event.id()),venueId,window);
        var price=prices.create(Long.parseLong(session.id()),"Standard",new Money(12345,"CNY"),List.of(sectionId));
        return new Setup(Long.parseLong(event.id()),venueId,sectionId,Long.parseLong(session.id()),Long.parseLong(price.id()),window,physical);
    }
}
