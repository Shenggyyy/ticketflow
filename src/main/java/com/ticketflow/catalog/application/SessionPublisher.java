package com.ticketflow.catalog.application;

import com.ticketflow.catalog.domain.SalesWindow;
import com.ticketflow.catalog.infrastructure.CatalogMapper;
import com.ticketflow.reservation.application.InventoryPublication;
import com.ticketflow.shared.api.*;
import java.time.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Profile("infrastructure")
public class SessionPublisher {
    private final CatalogMapper catalog;
    private final CatalogService definitions;
    private final VenueCatalog venues;
    private final InventoryPublication inventory;
    private final Clock clock;
    public SessionPublisher(CatalogMapper catalog,CatalogService definitions,VenueCatalog venues,InventoryPublication inventory,Clock clock) {
        this.catalog=catalog; this.definitions=definitions; this.venues=venues; this.inventory=inventory; this.clock=clock;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public CatalogService.Session publish(long sessionId) {
        var observed=catalog.session(sessionId); if(observed==null) throw ApiException.hidden();
        venues.lock(observed.venueId);
        var session=catalog.lockSession(sessionId);
        if("PUBLISHED".equals(session.status)) return definitions.session(sessionId);
        if(!"DRAFT".equals(session.status)) throw ApiException.conflict("INVALID_STATE","Only draft sessions may be published");
        var event=catalog.lockEvent(session.eventId);
        if(event==null || "CLOSED".equals(event.status)) throw ApiException.conflict("INVALID_STATE","Event is closed");
        var window=new SalesWindow(session.startTime.toInstant(ZoneOffset.UTC),session.salesStartTime.toInstant(ZoneOffset.UTC),session.salesEndTime.toInstant(ZoneOffset.UTC),session.timezone);
        if(!clock.instant().isBefore(window.salesEndTime())) throw ApiException.conflict("SALES_ENDED","Cannot publish after sales end");
        var layout=venues.layout(session.venueId);
        Map<Long,CatalogMapper.PriceMapping> mappings=new HashMap<>();
        for(var mapping:catalog.mappings(sessionId)) mappings.put(mapping.sectionId(),mapping);
        List<InventoryPublication.SeatDefinition> seats=new ArrayList<>();
        for(var section:layout.sections()) for(var seat:section.seats()) {
            if(!seat.enabled()) continue;
            var price=mappings.get(Ids.parse(section.id()));
            if(price==null) throw ApiException.conflict("INCOMPLETE_PRICING","Every enabled section needs a price mapping");
            seats.add(new InventoryPublication.SeatDefinition(Ids.parse(seat.id()),price.priceTierId(),Ids.parse(section.id()),section.name(),section.displayOrder(),
                    seat.rowLabel(),seat.seatNumber(),seat.positionInRow(),seat.blockKey(),seat.xCoordinate(),seat.yCoordinate(),price.amountMinor(),price.currency()));
        }
        if(seats.isEmpty() || seats.size()>5000) throw ApiException.conflict("INVALID_LAYOUT","Publication requires 1–5000 enabled seats");
        seats.sort(Comparator.comparingLong(InventoryPublication.SeatDefinition::physicalSeatId));
        inventory.define(new InventoryPublication.Definition(sessionId,window.salesStartTime(),window.salesEndTime(),List.copyOf(seats)));
        venues.freeze(session.venueId);
        if(catalog.publishSession(sessionId)!=1) throw new IllegalStateException("Publication invariant failed");
        catalog.publishEvent(session.eventId);
        return definitions.session(sessionId);
    }
    public List<InventoryPublication.SeatView> seats(long sessionId) {
        var session=definitions.session(sessionId);
        if(!"PUBLISHED".equals(session.status())) throw ApiException.hidden();
        definitions.event(Ids.parse(session.eventId()),false);
        return inventory.seats(sessionId);
    }
}
