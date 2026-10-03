package com.ticketflow.reservation;

import com.ticketflow.catalog.application.*;
import com.ticketflow.catalog.domain.Money;
import com.ticketflow.reservation.application.InventoryPublication;
import com.ticketflow.support.*;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

class InventorySchemaIT extends DatabaseIntegrationTest {
    @Autowired CatalogService catalog;
    @Autowired VenueService venues;
    @Autowired PricingService prices;
    @Autowired InventoryPublication inventory;
    @Autowired Clock clock;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    @Test void physicalSeatsCanAppearInDifferentSessionsButNeverTwiceInOne() {
        var setup=CatalogFixture.create(catalog,venues,prices,clock,4);
        new TransactionTemplate(transactions).executeWithoutResult(status->inventory.define(setup.definition()));
        var second=catalog.createSession(setup.eventId(),setup.venueId(),setup.window());
        long sessionId=Long.parseLong(second.id());
        var price=prices.create(sessionId,"Standard",new Money(12345,"CNY"),List.of(setup.sectionId()));
        var definition=new InventoryPublication.Definition(sessionId,setup.window().salesStartTime(),setup.window().salesEndTime(),setup.definition().seats().stream().map(seat->
                new InventoryPublication.SeatDefinition(seat.physicalSeatId(),Long.parseLong(price.id()),seat.sectionId(),seat.sectionName(),seat.sectionDisplayOrder(),seat.rowLabel(),seat.seatNumber(),seat.positionInRow(),seat.blockKey(),seat.xCoordinate(),seat.yCoordinate(),seat.amountMinor(),seat.currency())).toList());
        new TransactionTemplate(transactions).executeWithoutResult(status->inventory.define(definition));
        assertThat(inventory.seats(setup.sessionId())).extracting(InventoryPublication.SeatView::seatId)
                .containsExactlyElementsOf(inventory.seats(sessionId).stream().map(InventoryPublication.SeatView::seatId).toList());
        assertThat(inventory.seats(setup.sessionId())).extracting(InventoryPublication.SeatView::id)
                .doesNotContainAnyElementsOf(inventory.seats(sessionId).stream().map(InventoryPublication.SeatView::id).toList());
        assertThatThrownBy(()->jdbc.update("INSERT INTO session_seats(session_id,seat_id,price_tier_id,section_id,section_name,section_display_order,row_label,seat_number,position_in_row,block_key,x_coordinate,y_coordinate,unit_amount_minor,currency,status) SELECT session_id,seat_id,price_tier_id,section_id,section_name,section_display_order,row_label,seat_number,position_in_row,block_key,x_coordinate,y_coordinate,unit_amount_minor,currency,status FROM session_seats WHERE session_id=? LIMIT 1",setup.sessionId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test void invalidCrossSessionPricesRollBackTheEntireInventoryDefinition() {
        var first=CatalogFixture.create(catalog,venues,prices,clock,2);
        var second=catalog.createSession(first.eventId(),first.venueId(),first.window());
        long sessionId=Long.parseLong(second.id());
        var invalid=new InventoryPublication.Definition(sessionId,first.window().salesStartTime(),first.window().salesEndTime(),first.definition().seats());
        assertThatThrownBy(()->new TransactionTemplate(transactions).executeWithoutResult(status->inventory.define(invalid)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inventory_sales WHERE session_id=?",Integer.class,sessionId)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM session_seats WHERE session_id=?",Integer.class,sessionId)).isZero();
    }
}
