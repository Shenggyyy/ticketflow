package com.ticketflow.order.application;

import com.ticketflow.order.infrastructure.OrderMapper;
import com.ticketflow.payment.application.*;
import com.ticketflow.reservation.application.ReservationLifecycle;
import com.ticketflow.shared.api.ApiException;
import com.ticketflow.shared.idempotency.Idempotency;
import com.ticketflow.shared.transaction.RetryingTransactions;
import com.ticketflow.ticket.application.TicketIssuance;
import java.time.Clock;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("infrastructure")
public class CheckoutService {
    private final OrderMapper orders; private final ReservationLifecycle reservations; private final RetryingTransactions transactions;
    private final Idempotency idempotency; private final PaymentAttempts payments; private final PaymentGateway gateway; private final PaymentSimulationPolicy policy;
    private final TicketIssuance tickets; private final Clock clock;
    public CheckoutService(OrderMapper orders,ReservationLifecycle reservations,RetryingTransactions transactions,Idempotency idempotency,
            PaymentAttempts payments,PaymentGateway gateway,PaymentSimulationPolicy policy,TicketIssuance tickets,Clock clock) {
        this.orders=orders; this.reservations=reservations; this.transactions=transactions; this.idempotency=idempotency;
        this.payments=payments; this.gateway=gateway; this.policy=policy; this.tickets=tickets; this.clock=clock;
    }
    public PaymentAttempts.Attempt simulate(long userId,long orderId,String key,PaymentGateway.Outcome outcome) {
        policy.requireEnabled(); Idempotency.validateKey(key);
        var observed=orders.find(orderId); if(observed==null || observed.userId!=userId) throw ApiException.hidden();
        String hash=Idempotency.hash(orderId+":"+outcome.name());
        long attempt=transactions.execute(()->{
            var hold=reservations.lock(observed.holdId);
            var order=orders.lockByHold(hold.id());
            if(order==null || order.id!=orderId || order.userId!=userId || hold.userId()!=userId) throw ApiException.hidden();
            return idempotency.execute(userId,"payment:simulate",key,hash,()->{
                if("PAID".equals(order.status)) {
                    Long success=payments.successful(orderId); if(success==null) throw new IllegalStateException("Paid order lacks settlement"); return success;
                }
                if(!"PENDING_PAYMENT".equals(order.status) || !"ACTIVE".equals(hold.status())) throw ApiException.conflict("ORDER_INACTIVE","Order cannot be settled");
                reservations.requireHeldSeats(hold);
                var now=clock.instant();
                if(!now.isBefore(hold.expiresAt()) || !now.isBefore(order.expiresAt.toInstant(java.time.ZoneOffset.UTC))) throw ApiException.conflict("ORDER_EXPIRED","Order deadline has elapsed");
                var result=gateway.simulate(order.totalAmountMinor,order.currency,outcome);
                long id=payments.begin(userId,orderId,order.totalAmountMinor,order.currency,key,hash,now);
                payments.finish(id,result);
                if(result==PaymentGateway.Outcome.SUCCEEDED) {
                    var items=orders.items(orderId);
                    if(items.size()!=hold.items().size()) throw new IllegalStateException("Order item count invariant failed");
                    reservations.settle(hold,items.stream().map(item->new ReservationLifecycle.SoldItem(item.sessionSeatId,item.id)).toList());
                    if(orders.pay(orderId,OrderService.utc(now))!=1) throw new IllegalStateException("Order payment invariant failed");
                    payments.recordSuccess(orderId,id);
                    tickets.issue(orderId,userId,items.stream().map(item->new TicketIssuance.Item(item.id,item.sessionSeatId,item.sessionId,item.sectionName,item.rowLabel,item.seatNumber,item.unitAmountMinor,item.currency)).toList(),now);
                }
                return id;
            });
        });
        return payments.read(userId,attempt);
    }
}
