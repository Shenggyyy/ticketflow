package com.ticketflow.catalog.infrastructure;

import java.math.BigDecimal;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface VenueMapper {
    class VenueRow { public Long id; public String name; public String address; public String timezone; public boolean layoutFrozen; }
    class SectionRow { public Long id; public long venueId; public String name; public int displayOrder; }
    class SeatRow {
        public Long id; public long sectionId; public String rowLabel; public String seatNumber;
        public int positionInRow; public String blockKey; public BigDecimal xCoordinate; public BigDecimal yCoordinate; public boolean enabled;
    }
    record LayoutRow(long sectionId, String sectionName, int displayOrder, Long seatId, String rowLabel,
            String seatNumber, Integer positionInRow, String blockKey, BigDecimal xCoordinate, BigDecimal yCoordinate, Boolean enabled) { }

    @Insert("INSERT INTO venues(name,address,timezone) VALUES(#{name},#{address},#{timezone})")
    @Options(useGeneratedKeys = true, keyProperty = "id") int insertVenue(VenueRow row);
    @Select("SELECT id,name,address,timezone FROM venues WHERE id=#{id}") VenueRow venue(long id);
    @Select("SELECT id,name,address,timezone,layout_frozen FROM venues WHERE id=#{id} FOR UPDATE") VenueRow lockVenue(long id);
    @Update("UPDATE venues SET layout_frozen=TRUE WHERE id=#{id}") int freeze(long id);
    @Select("SELECT id,name,address,timezone FROM venues ORDER BY id LIMIT #{size} OFFSET #{offset}")
    List<VenueRow> venues(@Param("size") int size, @Param("offset") int offset);

    @Insert("INSERT INTO sections(venue_id,name,display_order) VALUES(#{venueId},#{name},#{displayOrder})")
    @Options(useGeneratedKeys = true, keyProperty = "id") int insertSection(SectionRow row);
    @Select("SELECT id,venue_id,name,display_order FROM sections WHERE id=#{id}") SectionRow section(long id);
    @Select("SELECT COUNT(*) FROM sections WHERE venue_id=#{venueId}") int sectionCount(long venueId);
    @Select("SELECT id,venue_id,name,display_order FROM sections WHERE venue_id=#{venueId} ORDER BY display_order,id LIMIT 100")
    List<SectionRow> sections(long venueId);

    @Insert("INSERT INTO seats(section_id,row_label,seat_number,position_in_row,block_key,x_coordinate,y_coordinate,enabled) VALUES(#{sectionId},#{rowLabel},#{seatNumber},#{positionInRow},#{blockKey},#{xCoordinate},#{yCoordinate},#{enabled})")
    @Options(useGeneratedKeys = true, keyProperty = "id") int insertSeat(SeatRow row);
    @Select("SELECT COUNT(*) FROM seats s JOIN sections sec ON sec.id=s.section_id WHERE sec.venue_id=#{venueId}") int seatCount(long venueId);

    @Select("SELECT sec.id AS section_id,sec.name AS section_name,sec.display_order,s.id AS seat_id,s.row_label,s.seat_number,s.position_in_row,s.block_key,s.x_coordinate,s.y_coordinate,s.enabled FROM sections sec LEFT JOIN seats s ON s.section_id=sec.id WHERE sec.venue_id=#{venueId} ORDER BY sec.display_order,sec.id,s.row_label,s.position_in_row,s.id LIMIT 5100")
    List<LayoutRow> layout(long venueId);
}
