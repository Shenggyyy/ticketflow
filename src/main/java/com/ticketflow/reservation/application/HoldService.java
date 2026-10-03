package com.ticketflow.reservation.application;

import com.ticketflow.reservation.infrastructure.*;
import com.ticketflow.shared.api.*;
import com.ticketflow.shared.idempotency.Idempotency;
import com.ticketflow.shared.transaction.RetryingTransactions;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Profile("infrastructure")
public class HoldService implements ReservationLifecycle {
    private final HoldMapper holds;
    private final InventoryMapper inventory;
    private final Idempotency idempotency;
    private final RetryingTransactions transactions;
    private final Clock clock;
    private final ReservationProperties properties;
    public HoldService(HoldMapper holds,InventoryMapper inventory,Idempotency idempotency,RetryingTransactions transactions,Clock clock,ReservationProperties properties) {
        this.holds=holds; this.inventory=inventory; this.idempotency=idempotency; this.transactions=transactions; this.clock=clock; this.properties=properties;
    }
    public record ItemView(String sessionSeatId,String unitAmountMinor,String currency) { }
    public record HoldView(String id,String sessionId,String status,Instant expiresAt,Instant serverTime,List<ItemView> items) { }

    public HoldView create(long userId,long sessionId,List<Long> seatIds,String key) {
        Idempotency.validateKey(key);
        if(userId<=0 || sessionId<=0 || seatIds==null || seatIds.isEmpty() || seatIds.size()>4 || seatIds.stream().anyMatch(id->id==null || id<=0)
                || new HashSet<>(seatIds).size()!=seatIds.size()) throw ApiException.invalid("Select 1–4 distinct session seat IDs");
        var ordered=seatIds.stream().sorted().toList();
        String hash=Idempotency.hash(sessionId+":"+ordered.stream().map(String::valueOf).collect(Collectors.joining(",")));
        long id=transactions.execute(()->idempotency.execute(userId,"hold:create",key,hash,()->createLocked(userId,sessionId,ordered)));
        return read(userId,id);
    }
    private long createLocked(long userId,long sessionId,List<Long> ordered) {
        List<InventoryMapper.SeatRow> seats=new ArrayList<>();
        for(long id:ordered) {
            var seat=inventory.lockSeat(id);
            if(seat==null || seat.sessionId!=sessionId) throw ApiException.invalid("All requested seats must exist in the selected session");
            if(!"AVAILABLE".equals(seat.status)) throw ApiException.conflict("SEAT_UNAVAILABLE","One or more seats are unavailable");
            seats.add(seat);
        }
        var sale=inventory.sale(sessionId); var now=clock.instant();
        if(sale==null || !"PUBLISHED".equals(sale.status()) || now.isBefore(sale.salesStartTime().toInstant(ZoneOffset.UTC)) || !now.isBefore(sale.salesEndTime().toInstant(ZoneOffset.UTC)))
            throw ApiException.conflict("NOT_ON_SALE","Session is outside its sale window");
        var row=new HoldMapper.HoldRow(); row.userId=userId; row.sessionId=sessionId; row.createdAt=utc(now); row.expiresAt=utc(now.plusSeconds(properties.holdMinutes()*60L));
        holds.insert(row);
        for(var seat:seats) {
            holds.insertItem(new HoldMapper.Item(row.id,sessionId,seat.id,seat.unitAmountMinor,seat.currency));
            if(inventory.hold(seat.id,row.id)!=1) throw new IllegalStateException("Hold inventory invariant failed");
        }
        return row.id;
    }
    public HoldView read(long userId,long holdId) {
        var row=holds.find(holdId); if(row==null || row.userId!=userId) throw ApiException.hidden();
        return new HoldView(row.id.toString(),Long.toString(row.sessionId),row.status,row.expiresAt.toInstant(ZoneOffset.UTC),clock.instant(),
                holds.items(holdId).stream().map(item->new ItemView(Long.toString(item.sessionSeatId()),Long.toString(item.unitAmountMinor()),item.currency())).toList());
    }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public Hold lock(long holdId) {
        var row=holds.lock(holdId); if(row==null) throw ApiException.hidden();
        return new Hold(row.id,row.userId,row.sessionId,row.status,row.expiresAt.toInstant(ZoneOffset.UTC),holds.items(holdId).stream().map(item->new Item(item.sessionSeatId(),item.unitAmountMinor(),item.currency())).toList());
    }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void lockSeats(Hold hold) {
        for(var item:hold.items().stream().sorted(Comparator.comparingLong(Item::sessionSeatId)).toList()) inventory.lockSeat(item.sessionSeatId());
    }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public List<Seat> requireHeldSeats(Hold hold) {
        List<Seat> result=new ArrayList<>();
        if(hold.items().isEmpty() || hold.items().size()>4) throw new IllegalStateException("Invalid hold item count");
        for(var item:hold.items().stream().sorted(Comparator.comparingLong(Item::sessionSeatId)).toList()) {
            var seat=inventory.lockSeat(item.sessionSeatId());
            if(seat==null || seat.sessionId!=hold.sessionId() || !"HELD".equals(seat.status) || !Objects.equals(seat.holdId,hold.id()) || seat.soldOrderItemId!=null)
                throw ApiException.conflict("HOLD_INVENTORY_CHANGED","Inventory is no longer held by this hold");
            result.add(new Seat(seat.id,seat.sectionName,seat.rowLabel,seat.seatNumber));
        }
        return List.copyOf(result);
    }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void settle(Hold hold,List<SoldItem> items) {
        if(!"ACTIVE".equals(hold.status()) || !items.stream().map(SoldItem::sessionSeatId).sorted().toList().equals(hold.items().stream().map(Item::sessionSeatId).sorted().toList()))
            throw new IllegalStateException("Invalid hold settlement");
        for(var item:items.stream().sorted(Comparator.comparingLong(SoldItem::sessionSeatId)).toList())
            if(inventory.sell(item.sessionSeatId(),hold.id(),item.orderItemId())!=1) throw new IllegalStateException("Sold inventory invariant failed");
        if(holds.terminate(hold.id(),"CONVERTED")!=1) throw new IllegalStateException("Hold conversion invariant failed");
    }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void terminate(Hold hold,String targetState) {
        if(!Set.of("CANCELLED","EXPIRED").contains(targetState) || !"ACTIVE".equals(hold.status())) throw new IllegalStateException("Invalid hold termination");
        for(var item:hold.items()) inventory.release(item.sessionSeatId(),hold.id());
        if(holds.terminate(hold.id(),targetState)!=1) throw new IllegalStateException("Hold termination invariant failed");
    }
    @Override public List<Long> expiryCandidates() { return holds.expiryCandidates(utc(clock.instant())); }
    private LocalDateTime utc(Instant instant) { return LocalDateTime.ofInstant(instant,ZoneOffset.UTC); }
}
