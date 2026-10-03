package com.ticketflow.catalog.application;

import com.ticketflow.catalog.domain.SalesWindow;
import com.ticketflow.catalog.infrastructure.CatalogMapper;
import com.ticketflow.shared.api.ApiException;
import java.net.URI;
import java.time.*;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("infrastructure")
public class CatalogService implements TicketCatalog {
    private final CatalogMapper catalog;
    private final VenueCatalog venues;
    public CatalogService(CatalogMapper catalog, VenueCatalog venues) { this.catalog = catalog; this.venues = venues; }
    public record Event(String id, String name, String description, String category, String posterUrl, String status) { }
    public record Session(String id, String eventId, String venueId, Instant startTime, Instant salesStartTime, Instant salesEndTime, String timezone, String localStartTime, String status) { }

    @Transactional
    public Event createEvent(String name, String description, String category, String posterUrl) {
        if (name == null || name.isBlank() || name.length() > 120 || description == null || description.length() > 4000
                || category == null || category.isBlank() || category.length() > 40) throw ApiException.invalid("Invalid event fields");
        if (posterUrl != null) {
            if (posterUrl.length() > 2048) throw ApiException.invalid("Invalid poster URL");
            var uri = URI.create(posterUrl);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) throw ApiException.invalid("Poster URL must be HTTPS");
        }
        var row = new CatalogMapper.EventRow(); row.name=name.strip(); row.description=description; row.category=category.strip(); row.posterUrl=posterUrl; row.status="DRAFT";
        catalog.insertEvent(row); return eventView(row);
    }
    public Event event(long id, boolean admin) {
        var row = admin ? catalog.event(id) : catalog.visibleEvent(id); if (row == null) throw ApiException.hidden(); return eventView(row);
    }
    public List<Event> events(int page, int size, boolean admin) {
        if (page < 0 || page > 10000 || size < 1 || size > 100) throw ApiException.invalid("Invalid pagination");
        return (admin ? catalog.adminEvents(size, page*size) : catalog.publicEvents(size, page*size)).stream().map(this::eventView).toList();
    }
    @Transactional
    public Session createSession(long eventId, long venueId, SalesWindow window) {
        if (catalog.lockEvent(eventId) == null) throw ApiException.hidden();
        venues.requireVenue(venueId);
        if (catalog.sessionCount(eventId) >= 100) throw ApiException.conflict("SESSION_LIMIT", "Event session limit reached");
        var row = new CatalogMapper.SessionRow(); row.eventId=eventId; row.venueId=venueId;
        row.startTime=utc(window.startTime()); row.salesStartTime=utc(window.salesStartTime()); row.salesEndTime=utc(window.salesEndTime()); row.timezone=window.timezone(); row.status="DRAFT";
        catalog.insertSession(row); return sessionView(row);
    }
    public Session session(long id) {
        var row = catalog.session(id); if (row == null) throw ApiException.hidden(); return sessionView(row);
    }
    @Override public TicketCatalog.Context ticketContext(long sessionId) {
        var row=catalog.ticketContext(sessionId); if(row==null) throw ApiException.hidden();
        return new TicketCatalog.Context(row.sessionId(),row.eventName(),row.venueName(),row.startTime().toInstant(ZoneOffset.UTC),row.timezone());
    }
    public List<Session> sessions(long eventId, boolean admin) {
        event(eventId, admin); return catalog.sessions(eventId, admin).stream().map(this::sessionView).toList();
    }
    private Event eventView(CatalogMapper.EventRow row) { return new Event(row.id.toString(),row.name,row.description,row.category,row.posterUrl,row.status); }
    private Session sessionView(CatalogMapper.SessionRow row) {
        var window = new SalesWindow(row.startTime.toInstant(ZoneOffset.UTC),row.salesStartTime.toInstant(ZoneOffset.UTC),row.salesEndTime.toInstant(ZoneOffset.UTC),row.timezone);
        return new Session(row.id.toString(),Long.toString(row.eventId),Long.toString(row.venueId),window.startTime(),window.salesStartTime(),window.salesEndTime(),row.timezone,window.localStartTime(),row.status);
    }
    private LocalDateTime utc(Instant instant) { return LocalDateTime.ofInstant(instant,ZoneOffset.UTC); }
}
