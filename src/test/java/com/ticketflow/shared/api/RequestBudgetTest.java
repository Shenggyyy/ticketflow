package com.ticketflow.shared.api;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class RequestBudgetTest {
    @Test void windowsHaveExactBoundaryAndBoundedKeysWithoutExtendingRejection() {
        var time = new AtomicLong(); var budget = new RequestBudget(2, time::get);
        assertThat(budget.acquire("a",2)).isZero(); assertThat(budget.acquire("a",2)).isZero();
        assertThat(budget.acquire("a",2)).isEqualTo(60);
        assertThat(budget.acquire("b",1)).isZero(); assertThat(budget.acquire("c",1)).isEqualTo(60);
        time.set(59_999_999_999L); assertThat(budget.acquire("a",2)).isEqualTo(1);
        time.set(60_000_000_000L); assertThat(budget.acquire("c",1)).isZero(); assertThat(budget.acquire("a",2)).isZero();
    }
    @Test void concurrentRequestsConsumeOneSharedBudget() throws Exception {
        var budget = new RequestBudget(10, () -> 0); var gate = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(8)) {
            var calls = new java.util.ArrayList<Future<Integer>>();
            for (int i=0;i<32;i++) calls.add(executor.submit(() -> { gate.await(); return budget.acquire("account",4); }));
            gate.countDown(); int allowed=0;
            for (var call:calls) if(call.get(5,TimeUnit.SECONDS)==0) allowed++;
            assertThat(allowed).isEqualTo(4);
        }
    }
}
