package com.ticketflow.order.application;

import com.ticketflow.order.domain.OrderTotal;
import com.ticketflow.order.infrastructure.OrderMapper;
import com.ticketflow.reservation.application.ReservationLifecycle;
import com.ticketflow.shared.api.ApiException;
import com.ticketflow.shared.transaction.RetryingTransactions;
import java.time.*;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("infrastructure")
public class OrderService {
    private final OrderMapper orders;
    private final ReservationLifecycle reservations;
    private final RetryingTransactions transactions;
    private final Clock clock;
    public OrderService(OrderMapper orders,ReservationLifecycle reservations,RetryingTransactions transactions,Clock clock) {
        this.orders=orders; this.reservations=reservations; this.transactions=transactions; this.clock=clock;
    }
    public record ItemView(String id,String sessionSeatId,String unitAmountMinor,String currency,String sectionName,String rowLabel,String seatNumber) { }
    public record OrderView(String id,String holdId,String sessionId,String status,String totalAmountMinor,String currency,Instant expiresAt,Instant paidAt,Instant createdAt,Instant serverTime,List<ItemView> items) { }
    public OrderView create(long userId,long holdId) {
        long id=transactions.execute(()->{
            var hold=reservations.lock(holdId);
            if(hold.userId()!=userId) throw ApiException.hidden();
            var existing=orders.lockByHold(holdId);
            if(existing!=null) return existing.id;
            if(!"ACTIVE".equals(hold.status())) throw ApiException.conflict("HOLD_INACTIVE","Hold is no longer active");
            var seats=reservations.requireHeldSeats(hold);
            var now=clock.instant();
            if(!now.isBefore(hold.expiresAt())) throw ApiException.conflict("HOLD_EXPIRED","Hold deadline has elapsed");
            var total=OrderTotal.sum(hold.items().stream().map(item->new OrderTotal.Price(item.unitAmountMinor(),item.currency())).toList());
            var row=new OrderMapper.OrderRow(); row.userId=userId; row.holdId=holdId; row.sessionId=hold.sessionId();
            row.currency=total.currency(); row.totalAmountMinor=total.amountMinor(); row.expiresAt=utc(hold.expiresAt()); row.createdAt=utc(now);
            orders.insert(row);
            for(var item:hold.items()) {
                var seat=seats.stream().filter(s->s.id()==item.sessionSeatId()).findFirst().orElseThrow();
                var line=new OrderMapper.ItemRow(); line.orderId=row.id; line.holdId=holdId; line.sessionId=hold.sessionId(); line.sessionSeatId=item.sessionSeatId();
                line.unitAmountMinor=item.unitAmountMinor(); line.currency=item.currency(); line.sectionName=seat.sectionName(); line.rowLabel=seat.rowLabel(); line.seatNumber=seat.seatNumber();
                orders.insertItem(line);
            }
            return row.id;
        });
        return read(userId,id);
    }
    public OrderView read(long userId,long id) {
        var row=orders.find(id); if(row==null || row.userId!=userId) throw ApiException.hidden(); return view(row);
    }
    public List<OrderView> list(long userId,int page,int size) {
        if(page<0 || page>10000 || size<1 || size>100) throw ApiException.invalid("Invalid pagination");
        return orders.owned(userId,size,page*size).stream().map(this::view).toList();
    }
    private OrderView view(OrderMapper.OrderRow row) {
        return new OrderView(row.id.toString(),Long.toString(row.holdId),Long.toString(row.sessionId),row.status,Long.toString(row.totalAmountMinor),row.currency,
                row.expiresAt.toInstant(ZoneOffset.UTC),row.paidAt==null?null:row.paidAt.toInstant(ZoneOffset.UTC),row.createdAt.toInstant(ZoneOffset.UTC),clock.instant(),
                orders.items(row.id).stream().map(item->new ItemView(item.id.toString(),Long.toString(item.sessionSeatId),Long.toString(item.unitAmountMinor),item.currency,item.sectionName,item.rowLabel,item.seatNumber)).toList());
    }
    static LocalDateTime utc(Instant time) { return LocalDateTime.ofInstant(time,ZoneOffset.UTC); }
}
