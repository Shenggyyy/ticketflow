package com.ticketflow.catalog.domain;

import com.ticketflow.shared.api.ApiException;
import java.time.*;
import java.time.temporal.ChronoUnit;

public record SalesWindow(Instant startTime, Instant salesStartTime, Instant salesEndTime, String timezone) {
    public SalesWindow {
        if (startTime == null || salesStartTime == null || salesEndTime == null || timezone == null
                || !ZoneId.getAvailableZoneIds().contains(timezone)) throw ApiException.invalid("Valid UTC instants and an IANA timezone are required");
        startTime = startTime.truncatedTo(ChronoUnit.MICROS);
        salesStartTime = salesStartTime.truncatedTo(ChronoUnit.MICROS);
        salesEndTime = salesEndTime.truncatedTo(ChronoUnit.MICROS);
        for (Instant instant : new Instant[]{startTime, salesStartTime, salesEndTime}) {
            int year = instant.atOffset(ZoneOffset.UTC).getYear();
            if (year < 1000 || year > 9999) throw ApiException.invalid("Timestamp outside supported database range");
        }
        if (!salesStartTime.isBefore(salesEndTime) || salesEndTime.isAfter(startTime)) throw ApiException.invalid("Require salesStartTime < salesEndTime <= startTime");
    }
    public String localStartTime() { return startTime.atZone(ZoneId.of(timezone)).toOffsetDateTime().toString(); }
}
