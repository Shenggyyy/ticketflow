package com.ticketflow.ticket.application;

import com.ticketflow.ticket.infrastructure.TicketMapper;
import java.time.*;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Profile("infrastructure")
public class TicketService implements TicketIssuance {
    private final TicketMapper tickets;
    public TicketService(TicketMapper tickets) { this.tickets=tickets; }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void issue(long orderId,long ownerUserId,List<Item> items,Instant now) {
        if(items.isEmpty() || items.size()>4) throw new IllegalStateException("Invalid entitlement count");
        for(var item:items) {
            try { tickets.insert(new TicketMapper.Entitlement(0,orderId,item.orderItemId(),item.sessionSeatId(),ownerUserId,"ISSUED",LocalDateTime.ofInstant(now,ZoneOffset.UTC))); }
            catch(DuplicateKeyException duplicate) {
                var existing=tickets.byItem(item.orderItemId());
                if(existing==null || existing.orderId()!=orderId || existing.ownerUserId()!=ownerUserId || existing.sessionSeatId()!=item.sessionSeatId() || !"ISSUED".equals(existing.status()))
                    throw new IllegalStateException("Entitlement uniqueness invariant failed");
            }
        }
    }
}
