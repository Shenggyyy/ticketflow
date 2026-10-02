package com.ticketflow.reservation.application;

import com.ticketflow.reservation.infrastructure.InventoryMapper;
import com.ticketflow.shared.api.ApiException;
import java.time.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Profile("infrastructure")
public class InventoryService implements InventoryPublication {
    private final InventoryMapper inventory;
    public InventoryService(InventoryMapper inventory) { this.inventory=inventory; }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void define(Definition definition) {
        if(definition.sessionId()<=0 || definition.seats()==null || definition.seats().isEmpty() || definition.seats().size()>5000
                || definition.salesStartTime()==null || definition.salesEndTime()==null || !definition.salesStartTime().isBefore(definition.salesEndTime()))
            throw ApiException.invalid("Invalid inventory definition");
        inventory.insertSale(new InventoryMapper.Sale(definition.sessionId(),utc(definition.salesStartTime()),utc(definition.salesEndTime()),"PUBLISHED"));
        Set<Long> seen=new HashSet<>();
        for(var seat:definition.seats()) {
            if(!seen.add(seat.physicalSeatId())) throw ApiException.invalid("Duplicate physical seat");
            var row=new InventoryMapper.SeatRow(); row.sessionId=definition.sessionId(); row.seatId=seat.physicalSeatId(); row.priceTierId=seat.priceTierId();
            row.sectionId=seat.sectionId(); row.sectionName=seat.sectionName(); row.sectionDisplayOrder=seat.sectionDisplayOrder(); row.rowLabel=seat.rowLabel(); row.seatNumber=seat.seatNumber();
            row.positionInRow=seat.positionInRow(); row.blockKey=seat.blockKey(); row.xCoordinate=seat.xCoordinate(); row.yCoordinate=seat.yCoordinate(); row.unitAmountMinor=seat.amountMinor(); row.currency=seat.currency();
            inventory.insertSeat(row);
        }
    }
    @Override public List<SeatView> seats(long sessionId) {
        var sale=inventory.sale(sessionId); if(sale==null || !"PUBLISHED".equals(sale.status())) throw ApiException.hidden();
        return inventory.seats(sessionId).stream().map(row->new SeatView(row.id.toString(),Long.toString(row.seatId),Long.toString(row.sectionId),row.sectionName,row.rowLabel,row.seatNumber,
                row.positionInRow,row.blockKey,row.xCoordinate,row.yCoordinate,Long.toString(row.priceTierId),Long.toString(row.unitAmountMinor),row.currency,row.status,row.version)).toList();
    }
    private LocalDateTime utc(Instant instant) { return LocalDateTime.ofInstant(instant,ZoneOffset.UTC); }
}
