package com.ticketflow.ticket.application;

import com.ticketflow.ticket.infrastructure.TicketMapper;
import com.ticketflow.ticket.infrastructure.TicketCredentials;
import com.ticketflow.catalog.application.TicketCatalog;
import com.ticketflow.shared.api.ApiException;
import java.time.*;
import java.util.List;
import java.util.HashSet;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Profile("infrastructure")
public class TicketService implements TicketIssuance {
    private final TicketMapper tickets;
    private final TicketCredentials credentials;
    private final TicketCatalog catalog;
    public TicketService(TicketMapper tickets,TicketCredentials credentials,TicketCatalog catalog) { this.tickets=tickets; this.credentials=credentials; this.catalog=catalog; }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void issue(long orderId,long ownerUserId,List<Item> items,Instant now) {
        if(items.isEmpty() || items.size()>4 || new HashSet<>(items.stream().map(Item::sessionSeatId).toList()).size()!=items.size()
                || new HashSet<>(items.stream().map(Item::orderItemId).toList()).size()!=items.size()) throw new IllegalStateException("Invalid entitlement count");
        for(var item:items) {
            try {
                tickets.insert(new TicketMapper.Entitlement(0,orderId,item.orderItemId(),item.sessionSeatId(),ownerUserId,"ISSUED",LocalDateTime.ofInstant(now,ZoneOffset.UTC)));
            }
            catch(DuplicateKeyException duplicate) {
                var existing=tickets.byItem(item.orderItemId());
                if(existing==null || existing.orderId()!=orderId || existing.ownerUserId()!=ownerUserId || existing.sessionSeatId()!=item.sessionSeatId() || !"ISSUED".equals(existing.status()))
                    throw new IllegalStateException("Entitlement uniqueness invariant failed");
                continue;
            }
            var inserted=tickets.byItem(item.orderItemId()); var context=catalog.ticketContext(item.sessionId());
            tickets.insertSnapshot(new TicketMapper.Snapshot(inserted.id(),item.sessionId(),context.eventName(),context.venueName(),LocalDateTime.ofInstant(context.startTime(),ZoneOffset.UTC),context.timezone(),item.sectionName(),item.rowLabel(),item.seatNumber(),item.unitAmountMinor(),item.currency()));
            initializeCredential(inserted);
        }
    }
    public record TicketView(String id,String orderId,String orderItemId,String sessionSeatId,String status,Instant issuedAt,String sessionId,String eventName,String venueName,Instant startTime,String timezone,String localStartTime,String sectionName,String rowLabel,String seatNumber,String unitAmountMinor,String currency) { }
    public record Detail(TicketView ticket,String ticketCode) {
        @Override public String toString() { return "TicketDetail[id="+ticket.id()+",credential=redacted]"; }
    }
    public List<TicketView> list(long owner,int page,int size) {
        if(page<0 || page>10000 || size<1 || size>100) throw ApiException.invalid("Invalid pagination");
        return tickets.owned(owner,size,page*size).stream().map(this::view).toList();
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Detail read(long owner,long ticketId) {
        var ticket=tickets.lock(ticketId); if(ticket==null || ticket.ownerUserId()!=owner) throw ApiException.hidden();
        if(!"ISSUED".equals(ticket.status())) throw ApiException.conflict("TICKET_INACTIVE","Ticket credential is inactive");
        var credential=tickets.credential(ticketId);
        if(credential.ticketCodeHash()==null) { initializeCredential(ticket); credential=tickets.credential(ticketId); }
        return new Detail(view(tickets.projection(ticketId)),credentials.reveal(ticketId,owner,credential.credentialCiphertext(),credential.ticketCodeHash()));
    }
    private void initializeCredential(TicketMapper.Entitlement ticket) {
        var code=credentials.create(ticket.id(),ticket.ownerUserId());
        if(tickets.setCredential(ticket.id(),code.hash(),code.ciphertext())!=1) throw new IllegalStateException("Ticket credential initialization invariant failed");
    }
    private TicketView view(TicketMapper.Projection row) {
        var start=row.startTime().toInstant(ZoneOffset.UTC);
        return new TicketView(Long.toString(row.id()),Long.toString(row.orderId()),Long.toString(row.orderItemId()),Long.toString(row.sessionSeatId()),row.status(),row.issuedAt().toInstant(ZoneOffset.UTC),Long.toString(row.sessionId()),row.eventName(),row.venueName(),start,row.timezone(),start.atZone(ZoneId.of(row.timezone())).toOffsetDateTime().toString(),row.sectionName(),row.rowLabel(),row.seatNumber(),Long.toString(row.unitAmountMinor()),row.currency());
    }
}
