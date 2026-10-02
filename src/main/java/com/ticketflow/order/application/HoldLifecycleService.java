package com.ticketflow.order.application;

import com.ticketflow.reservation.application.*;
import com.ticketflow.shared.api.ApiException;
import com.ticketflow.shared.transaction.RetryingTransactions;
import java.time.Clock;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/** Lifecycle orchestration; existing-order locking joins between the hold and seats when orders are introduced. */
@Service
@Profile("infrastructure")
public class HoldLifecycleService {
    private final ReservationLifecycle reservations;
    private final RetryingTransactions transactions;
    private final Clock clock;
    public HoldLifecycleService(ReservationLifecycle reservations,RetryingTransactions transactions,Clock clock) { this.reservations=reservations; this.transactions=transactions; this.clock=clock; }
    public void cancel(long userId,long holdId) {
        transactions.execute(()->{
            var hold=reservations.lock(holdId);
            if(hold.userId()!=userId) throw ApiException.hidden();
            if("CONVERTED".equals(hold.status())) throw ApiException.conflict("HOLD_SETTLED","Settled inventory cannot be cancelled");
            if("ACTIVE".equals(hold.status())) {
                reservations.lockSeats(hold);
                reservations.terminate(hold,clock.instant().isBefore(hold.expiresAt())?"CANCELLED":"EXPIRED");
            }
            return null;
        });
    }
    public void expire(long holdId) {
        transactions.execute(()->{
            var hold=reservations.lock(holdId);
            if("ACTIVE".equals(hold.status())) {
                reservations.lockSeats(hold);
                if(!clock.instant().isBefore(hold.expiresAt())) reservations.terminate(hold,"EXPIRED");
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
}
