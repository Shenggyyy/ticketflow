package com.ticketflow.catalog;

import com.ticketflow.catalog.domain.SalesWindow;
import com.ticketflow.shared.api.ApiException;
import java.time.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class SalesWindowTest {
    @Test
    void preservesInstantsAcrossSydneyDaylightSavingAndDatabasePrecision() {
        Instant before = Instant.parse("2026-10-03T15:59:59Z");
        Instant after = Instant.parse("2026-10-03T16:00:00Z");
        assertThat(new SalesWindow(before,before.minusSeconds(60),before,"Australia/Sydney").localStartTime()).endsWith("01:59:59+10:00");
        assertThat(new SalesWindow(after,after.minusSeconds(60),after,"Australia/Sydney").localStartTime()).endsWith("03:00+11:00");
        var offset = OffsetDateTime.parse("2026-10-04T03:00:00+11:00").toInstant();
        assertThat(offset).isEqualTo(after);
        assertThat(new SalesWindow(after.plusNanos(123456789),after.minusSeconds(60),after,"Asia/Shanghai").startTime()).isEqualTo(after.plusNanos(123456000));
    }
    @Test
    void rejectsInvalidWindowsAndNonIanaZones() {
        Instant now = Instant.parse("2026-10-02T10:00:00Z");
        assertThatThrownBy(() -> new SalesWindow(now,now,now,"UTC")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> new SalesWindow(now,now.minusSeconds(60),now.plusSeconds(1),"UTC")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> new SalesWindow(now,now.minusSeconds(60),now,"+10:00")).isInstanceOf(ApiException.class);
    }
}
