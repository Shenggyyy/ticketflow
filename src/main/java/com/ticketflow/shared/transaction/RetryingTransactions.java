package com.ticketflow.shared.transaction;

import com.ticketflow.shared.api.ApiException;
import java.sql.SQLException;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;

@Component
@Profile("infrastructure")
public class RetryingTransactions {
    private final TransactionTemplate transaction;
    public RetryingTransactions(PlatformTransactionManager manager) {
        transaction=new TransactionTemplate(manager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }
    public <T> T execute(Supplier<T> work) {
        if(TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("Retry must wrap the complete outer transaction");
        for(int attempt=0;attempt<3;attempt++) {
            try { return transaction.execute(status->work.get()); }
            catch(PessimisticLockingFailureException lockFailure) {
                boolean retryable=false;
                for(Throwable cause=lockFailure;cause!=null;cause=cause.getCause()) if(cause instanceof SQLException sql && (sql.getErrorCode()==1213 || sql.getErrorCode()==1205)) retryable=true;
                if(!retryable) throw lockFailure;
                if(attempt==2) throw new ApiException(503,"DATABASE_CONTENTION","Database lock wait failed; retry with the same key");
                if(Thread.currentThread().isInterrupted()) throw new ApiException(503,"REQUEST_INTERRUPTED","Request interrupted");
                LockSupport.parkNanos((attempt+1)*10_000_000L);
            }
        }
        throw new IllegalStateException("Unreachable transaction retry state");
    }
}
