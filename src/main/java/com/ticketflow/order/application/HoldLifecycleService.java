package com.ticketflow.order.application;

import com.ticketflow.reservation.application.*;
import com.ticketflow.shared.api.ApiException;
import com.ticketflow.shared.transaction.RetryingTransactions;
import com.ticketflow.order.infrastructure.OrderMapper;
import java.time.Clock;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/** Shared hold/order lifecycle using the same transaction and hold-first lock order. */
@Service
@Profile("infrastructure")
public class HoldLifecycleService {
    private final ReservationLifecycle reservations;
    private final RetryingTransactions transactions;
    private final Clock clock;
    private final OrderMapper orders;
    public HoldLifecycleService(ReservationLifecycle reservations,RetryingTransactions transactions,Clock clock,OrderMapper orders) { this.reservations=reservations; this.transactions=transactions; this.clock=clock; this.orders=orders; }
    public void cancel(long userId,long holdId) {
        transactions.execute(()->{
            var hold=reservations.lock(holdId);
            if(hold.userId()!=userId) throw ApiException.hidden();
            var order=orders.lockByHold(holdId);
            if("CONVERTED".equals(hold.status())) throw ApiException.conflict("HOLD_SETTLED","Settled inventory cannot be cancelled");
            if("ACTIVE".equals(hold.status())) {
                reservations.lockSeats(hold);
                String target=clock.instant().isBefore(hold.expiresAt())?"CANCELLED":"EXPIRED";
                terminateOrder(order,target);
                reservations.terminate(hold,target);
            }
            return null;
        });
    }
    public void expire(long holdId) {
        transactions.execute(()->{
            var hold=reservations.lock(holdId);
            var order=orders.lockByHold(holdId);
            if("ACTIVE".equals(hold.status())) {
                reservations.lockSeats(hold);
                if(!clock.instant().isBefore(hold.expiresAt())) {
                    terminateOrder(order,"EXPIRED");
                    reservations.terminate(hold,"EXPIRED");
                }
            }
            return null;
        });
    }
    public void sweep() {
        for(long id:reservations.expiryCandidates()) {
            try { expire(id); }
            catch(RuntimeException failure) { org.slf4j.LoggerFactory.getLogger(HoldLifecycleService.class).warn("Hold expiration failed ({})",failure.getClass().getSimpleName()); }
        }
    }
    private void terminateOrder(OrderMapper.OrderRow order,String target) {
        if(order!=null && (!"PENDING_PAYMENT".equals(order.status) || orders.terminate(order.id,target)!=1)) throw new IllegalStateException("Order termination invariant failed");
    }
}
