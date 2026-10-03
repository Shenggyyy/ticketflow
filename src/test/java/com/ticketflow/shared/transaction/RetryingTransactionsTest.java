package com.ticketflow.shared.transaction;

import com.ticketflow.shared.api.ApiException;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.transaction.*;
import org.springframework.transaction.support.SimpleTransactionStatus;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RetryingTransactionsTest {
    @Test void rollsBackEachFailedWholeTransactionBeforeRetryingAndCommitsOnce() {
        var manager=mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenAnswer(invocation->new SimpleTransactionStatus());
        var attempts=new AtomicInteger();
        String result=new RetryingTransactions(manager).execute(()->{
            if(attempts.incrementAndGet()<3) throw new PessimisticLockingFailureException("Synthetic deadlock",new SQLException("Synthetic","40001",1213));
            return "committed";
        });
        assertThat(result).isEqualTo("committed"); assertThat(attempts.get()).isEqualTo(3);
        verify(manager,times(2)).rollback(any()); verify(manager,times(1)).commit(any());
    }
    @Test void boundsRetriesAndNeverReclassifiesUnrecognizedFailuresAsInventoryConflicts() {
        var manager=mock(PlatformTransactionManager.class); when(manager.getTransaction(any())).thenAnswer(invocation->new SimpleTransactionStatus());
        var transactions=new RetryingTransactions(manager);
        assertThatThrownBy(()->transactions.execute(()->{ throw new PessimisticLockingFailureException("Synthetic lock timeout",new SQLException("Synthetic","HY000",1205)); }))
                .isInstanceOf(ApiException.class).extracting(error->((ApiException)error).status()).isEqualTo(503);
        verify(manager,times(3)).rollback(any()); verify(manager,never()).commit(any());
        clearInvocations(manager);
        assertThatThrownBy(()->transactions.execute(()->{ throw new PessimisticLockingFailureException("Unknown database failure"); })).isInstanceOf(PessimisticLockingFailureException.class);
        verify(manager,times(1)).rollback(any());
    }
}
