package com.ticketflow.reservation;

import com.ticketflow.catalog.application.*;
import com.ticketflow.identity.application.AccountService;
import com.ticketflow.reservation.infrastructure.HoldMapper;
import com.ticketflow.support.*;
import java.time.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

class HoldPersistenceIT extends DatabaseIntegrationTest {
    @Autowired CatalogService catalog;
    @Autowired VenueService venues;
    @Autowired PricingService prices;
    @Autowired SessionPublisher publisher;
    @Autowired AccountService accounts;
    @Autowired HoldMapper holds;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;

    @Test void persistsOwnerDeadlineAndImmutablePriceSnapshotsWithCrossSessionProtection() {
        var first=CatalogFixture.create(catalog,venues,prices,clock,2); publisher.publish(first.sessionId());
        var second=CatalogFixture.create(catalog,venues,prices,clock,2); publisher.publish(second.sessionId());
        var user=accounts.register(UUID.randomUUID()+"@example.com","synthetic-long-password","User");
        var now=LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);
        var hold=new HoldMapper.HoldRow(); hold.userId=Long.parseLong(user.id()); hold.sessionId=first.sessionId(); hold.createdAt=now; hold.expiresAt=now.plusMinutes(10);
        holds.insert(hold);
        long seatId=Long.parseLong(publisher.seats(first.sessionId()).getFirst().id());
        holds.insertItem(new HoldMapper.Item(hold.id,first.sessionId(),seatId,12345,"CNY"));
        long foreignSeat=Long.parseLong(publisher.seats(second.sessionId()).getFirst().id());
        assertThatThrownBy(()->holds.insertItem(new HoldMapper.Item(hold.id,first.sessionId(),foreignSeat,12345,"CNY"))).isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("UPDATE price_tiers SET amount_minor=99 WHERE id=?",first.priceTierId());
        assertThat(holds.items(hold.id).getFirst().unitAmountMinor()).isEqualTo(12345);
        assertThat(holds.find(hold.id).userId).isEqualTo(Long.parseLong(user.id()));
        assertThat(holds.find(hold.id).status).isEqualTo("ACTIVE");
        assertThat(holds.find(hold.id).expiresAt).isEqualTo(now.plusMinutes(10));
    }
}
