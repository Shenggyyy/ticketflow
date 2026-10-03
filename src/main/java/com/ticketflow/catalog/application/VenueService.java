package com.ticketflow.catalog.application;

import com.ticketflow.shared.api.ApiException;
import com.ticketflow.catalog.infrastructure.VenueMapper;
import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;

@Service
@Profile("infrastructure")
public class VenueService implements VenueCatalog {
    private final VenueMapper venues;
    public VenueService(VenueMapper venues) { this.venues = venues; }
    public record SeatInput(String rowLabel, String seatNumber, int positionInRow, String blockKey,
            BigDecimal xCoordinate, BigDecimal yCoordinate, boolean enabled) { }

    @Transactional
    public Venue createVenue(String name, String address, String timezone) {
        if (!ZoneId.getAvailableZoneIds().contains(timezone)) throw ApiException.invalid("An IANA timezone is required");
        var row = new VenueMapper.VenueRow(); row.name = text(name, 120); row.address = text(address, 255); row.timezone = timezone;
        venues.insertVenue(row); return view(row);
    }
    @Override public Venue requireVenue(long id) {
        var row = venues.venue(id); if (row == null) throw ApiException.hidden(); return view(row);
    }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public Venue lock(long id) {
        var row=venues.lockVenue(id); if(row==null) throw ApiException.hidden(); return view(row);
    }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void freeze(long id) { lock(id); venues.freeze(id); }
    public List<Venue> list(int page, int size) {
        if (page < 0 || page > 10000 || size < 1 || size > 100) throw ApiException.invalid("Invalid pagination");
        return venues.venues(size, page * size).stream().map(this::view).toList();
    }
    @Transactional
    public Section createSection(long venueId, String name, int displayOrder) {
        var locked=venues.lockVenue(venueId);
        if (locked == null) throw ApiException.hidden();
        if (locked.layoutFrozen) throw ApiException.conflict("LAYOUT_FROZEN", "Published venue layout is frozen");
        if (displayOrder < 0 || displayOrder > 10000) throw ApiException.invalid("Invalid display order");
        if (venues.sectionCount(venueId) >= 100) throw ApiException.conflict("LAYOUT_LIMIT", "Venue section limit reached");
        var row = new VenueMapper.SectionRow(); row.venueId = venueId; row.name = text(name, 80); row.displayOrder = displayOrder;
        try { venues.insertSection(row); }
        catch (DuplicateKeyException duplicate) { throw ApiException.conflict("SECTION_EXISTS", "Section name already exists in venue"); }
        return new Section(row.id.toString(), row.name, row.displayOrder, List.of());
    }
    public List<Section> sections(long venueId) {
        requireVenue(venueId);
        return venues.sections(venueId).stream().map(row -> new Section(row.id.toString(), row.name, row.displayOrder, List.of())).toList();
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<PhysicalSeat> addSeats(long sectionId, List<SeatInput> inputs) {
        var section = venues.section(sectionId); if (section == null) throw ApiException.hidden();
        var locked=venues.lockVenue(section.venueId);
        if (locked.layoutFrozen) throw ApiException.conflict("LAYOUT_FROZEN", "Published venue layout is frozen");
        if (inputs == null || inputs.isEmpty() || inputs.size() > 100) throw ApiException.invalid("Seat batch must contain 1–100 seats");
        if (venues.seatCount(section.venueId) + inputs.size() > 5000) throw ApiException.conflict("LAYOUT_LIMIT", "Venue seat limit reached");
        Set<String> numbers = new HashSet<>(); Set<String> positions = new HashSet<>();
        List<PhysicalSeat> result = new ArrayList<>();
        for (var input : inputs) {
            if (input == null) throw ApiException.invalid("Invalid seat");
            String rowLabel = text(input.rowLabel(), 16), number = text(input.seatNumber(), 16), block = text(input.blockKey(), 40);
            if (input.positionInRow() < 1 || input.positionInRow() > 10000 || !block.matches("[A-Za-z0-9_-]+")) throw ApiException.invalid("Invalid seat topology");
            coordinate(input.xCoordinate()); coordinate(input.yCoordinate());
            if (!numbers.add(rowLabel + "\u0000" + number) || !positions.add(rowLabel + "\u0000" + input.positionInRow())) throw ApiException.invalid("Duplicate seat in batch");
            var row = new VenueMapper.SeatRow(); row.sectionId = sectionId; row.rowLabel = rowLabel; row.seatNumber = number;
            row.positionInRow = input.positionInRow(); row.blockKey = block; row.xCoordinate = input.xCoordinate(); row.yCoordinate = input.yCoordinate(); row.enabled = input.enabled();
            try { venues.insertSeat(row); }
            catch (DuplicateKeyException duplicate) { throw ApiException.conflict("SEAT_EXISTS", "Seat number or position already exists"); }
            result.add(new PhysicalSeat(row.id.toString(), Long.toString(sectionId), rowLabel, number, row.positionInRow, block, row.xCoordinate, row.yCoordinate, row.enabled));
        }
        return List.copyOf(result);
    }
    @Override public Layout layout(long venueId) {
        Venue venue = requireVenue(venueId);
        Map<Long, List<PhysicalSeat>> seats = new LinkedHashMap<>(); Map<Long, VenueMapper.LayoutRow> sections = new LinkedHashMap<>();
        for (var row : venues.layout(venueId)) {
            sections.putIfAbsent(row.sectionId(), row); seats.computeIfAbsent(row.sectionId(), ignored -> new ArrayList<>());
            if (row.seatId() != null) seats.get(row.sectionId()).add(new PhysicalSeat(row.seatId().toString(), Long.toString(row.sectionId()), row.rowLabel(), row.seatNumber(),
                    row.positionInRow(), row.blockKey(), row.xCoordinate(), row.yCoordinate(), row.enabled()));
        }
        return new Layout(venue, sections.values().stream().map(row -> new Section(Long.toString(row.sectionId()), row.sectionName(), row.displayOrder(), List.copyOf(seats.get(row.sectionId())))).toList());
    }
    private String text(String value, int limit) {
        if (value == null || value.isBlank() || value.strip().length() > limit || value.indexOf('\u0000') >= 0) throw ApiException.invalid("Invalid text field");
        return value.strip();
    }
    private void coordinate(BigDecimal value) {
        if (value == null || value.signum() < 0 || value.compareTo(BigDecimal.valueOf(10000)) > 0 || value.scale() > 3) throw ApiException.invalid("Coordinates must be 0–10000 with at most 3 decimal places");
    }
    private Venue view(VenueMapper.VenueRow row) { return new Venue(row.id.toString(), row.name, row.address, row.timezone); }
}
