package com.ticketflow.reservation;

import com.ticketflow.catalog.application.*;
import com.ticketflow.identity.application.AccountService;
import com.ticketflow.reservation.application.HoldService;
import com.ticketflow.reservation.infrastructure.InventoryMapper;
import com.ticketflow.shared.api.ApiException;
import com.ticketflow.support.*;
import java.sql.*;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.*;
import org.apache.ibatis.session.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

@Import(RowLockingIT.Tracing.class)
class RowLockingIT extends DatabaseIntegrationTest {
    @Autowired CatalogService catalog;
    @Autowired VenueService venues;
    @Autowired PricingService prices;
    @Autowired SessionPublisher publisher;
    @Autowired HoldService holds;
    @Autowired AccountService accounts;
    @Autowired Clock clock;
    @Autowired JdbcTemplate jdbc;
    @Autowired SqlSessionFactory mybatis;
    @Autowired LockTrace trace;
    @Autowired com.ticketflow.shared.transaction.RetryingTransactions transactions;
    @TestConfiguration(proxyBeanMethods=false)
    static class Tracing { @Bean LockTrace trace() { return new LockTrace(); } }
    @Intercepts(@Signature(type=Executor.class,method="query",args={MappedStatement.class,Object.class,RowBounds.class,ResultHandler.class}))
    static class LockTrace implements Interceptor {
        final List<Long> ids=new CopyOnWriteArrayList<>();
        @Override public Object intercept(Invocation invocation) throws Throwable {
            if(((MappedStatement)invocation.getArgs()[0]).getId().equals(InventoryMapper.class.getName()+".lockSeat")) ids.add((Long)invocation.getArgs()[1]);
            return invocation.proceed();
        }
    }
    record Fixture(long sessionId,List<Long> seats) { }
    Fixture fixture() {
        var setup=CatalogFixture.create(catalog,venues,prices,clock,4); publisher.publish(setup.sessionId());
        return new Fixture(setup.sessionId(),publisher.seats(setup.sessionId()).stream().map(seat->Long.parseLong(seat.id())).toList());
    }
    String sql() { return mybatis.getConfiguration().getMappedStatement(InventoryMapper.class.getName()+".lockSeat").getBoundSql(1L).getSql(); }
    Connection connection() throws Exception {
        var connection=DriverManager.getConnection(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword());
        connection.setAutoCommit(false); return connection;
    }
    void lock(Connection connection,long id) throws Exception {
        try(var statement=connection.prepareStatement(sql())) { statement.setLong(1,id); try(var rows=statement.executeQuery()) { assertThat(rows.next()).isTrue(); } }
    }

    @Test void actualMybatisSqlLocksPrimaryKeyPointsInAscendingOrder() {
        assertThat(transactions.execute(()->jdbc.queryForObject("SELECT @@transaction_isolation",String.class))).isEqualTo("READ-COMMITTED");
        var fixture=fixture(); long owner=Long.parseLong(accounts.register(UUID.randomUUID()+"@example.com","synthetic-long-password","User").id());
        assertThat(sql()).contains("WHERE id=? FOR UPDATE");
        String plan=jdbc.queryForObject("EXPLAIN FORMAT=JSON "+sql(),String.class,fixture.seats().getFirst());
        assertThat(plan).matches("(?s).*\"key\"\\s*:\\s*\"PRIMARY\".*");
        trace.ids.clear(); var reversed=new ArrayList<>(fixture.seats()); Collections.reverse(reversed);
        holds.create(owner,fixture.sessionId(),reversed,UUID.randomUUID().toString());
        assertThat(trace.ids).containsExactlyElementsOf(fixture.seats().stream().sorted().toList());
    }

    @Test void twoRealConnectionsWaitAndProceedOnlyAfterTheFirstTransactionCommits() throws Exception {
        var fixture=fixture(); long seat=fixture.seats().getFirst();
        try(var first=connection();var second=connection();var executor=Executors.newSingleThreadExecutor()) {
            lock(first,seat); var started=new CountDownLatch(1);
            var waiting=executor.submit(()->{ started.countDown(); lock(second,seat); second.commit(); return true; });
            assertThat(started.await(2,TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(()->waiting.get(150,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            first.commit(); assertThat(waiting.get(5,TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test void actualDeadlockHasOneVictimWithMysql1213AndNoInventedBusinessConflict() throws Exception {
        var fixture=fixture(); long a=fixture.seats().get(0),b=fixture.seats().get(1);
        try(var first=connection();var second=connection();var executor=Executors.newFixedThreadPool(2)) {
            lock(first,a); lock(second,b); var gate=new CountDownLatch(1);
            var one=executor.submit(()->deadlockAttempt(first,b,gate));
            var two=executor.submit(()->deadlockAttempt(second,a,gate));
            gate.countDown();
            assertThat(List.of(one.get(5,TimeUnit.SECONDS),two.get(5,TimeUnit.SECONDS))).containsExactlyInAnyOrder(0,1213);
        }
    }
    int deadlockAttempt(Connection connection,long seat,CountDownLatch gate) throws Exception {
        gate.await();
        try { lock(connection,seat); connection.commit(); return 0; }
        catch(SQLException error) { connection.rollback(); return error.getErrorCode(); }
    }

    @Test void completeTransactionRetriesARealDeadlockWithoutPreservingRolledBackWrites() throws Exception {
        var fixture=fixture(); long a=fixture.seats().get(0),b=fixture.seats().get(1);
        var firstLocks=new CountDownLatch(2); var attempts=new java.util.concurrent.atomic.AtomicIntegerArray(2);
        String prefix="retry-probe-"+UUID.randomUUID();
        try(var executor=Executors.newFixedThreadPool(2)) {
            var calls=new ArrayList<Future<Boolean>>();
            for(int i=0;i<2;i++) {
                int worker=i; long first=worker==0?a:b,second=worker==0?b:a;
                calls.add(executor.submit(()->transactions.execute(()->{
                    int attempt=attempts.incrementAndGet(worker);
                    jdbc.queryForObject("SELECT id FROM session_seats WHERE id=? FOR UPDATE",Long.class,first);
                    jdbc.update("INSERT INTO platform_metadata(metadata_key,metadata_value) VALUES(?,?)",prefix+worker,"attempt-"+attempt);
                    if(attempt==1) {
                        firstLocks.countDown();
                        try { if(!firstLocks.await(5,TimeUnit.SECONDS)) throw new IllegalStateException("Deadlock probe gate timed out"); }
                        catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IllegalStateException("Interrupted probe"); }
                    }
                    // Intentional reverse lock order only in this isolated retry probe.
                    jdbc.queryForObject("SELECT id FROM session_seats WHERE id=? FOR UPDATE",Long.class,second);
                    return true;
                })));
            }
            for(var call:calls) assertThat(call.get(10,TimeUnit.SECONDS)).isTrue();
        }
        assertThat(attempts.get(0)+attempts.get(1)).isEqualTo(3);
        assertThat(jdbc.queryForList("SELECT metadata_value FROM platform_metadata WHERE metadata_key LIKE ? ORDER BY metadata_key",String.class,prefix+"%"))
                .containsExactlyInAnyOrder("attempt-1","attempt-2");
    }

    @Test void exhaustedRealLockTimeoutReturns503AndRollsBackClaimsAndHolds() throws Exception {
        var fixture=fixture(); long owner=Long.parseLong(accounts.register(UUID.randomUUID()+"@example.com","synthetic-long-password","User").id()); String key=UUID.randomUUID().toString();
        try(var blocking=connection()) {
            lock(blocking,fixture.seats().getFirst());
            assertThatThrownBy(()->holds.create(owner,fixture.sessionId(),List.of(fixture.seats().getFirst()),key)).isInstanceOf(ApiException.class)
                    .satisfies(error->{ assertThat(((ApiException)error).status()).isEqualTo(503); assertThat(((ApiException)error).code()).isEqualTo("DATABASE_CONTENTION"); });
            blocking.commit();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM idempotency_records WHERE user_id=? AND idempotency_key=?",Integer.class,owner,key)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM seat_holds WHERE session_id=?",Integer.class,fixture.sessionId())).isZero();
        assertThat(holds.create(owner,fixture.sessionId(),List.of(fixture.seats().getFirst()),key).status()).isEqualTo("ACTIVE");
    }
}
