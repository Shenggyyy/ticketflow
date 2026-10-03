package com.ticketflow.catalog.infrastructure;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface CatalogMapper {
    record TicketContextRow(long sessionId,String eventName,String venueName,LocalDateTime startTime,String timezone) { }
    @Select("SELECT s.id AS session_id,e.name AS event_name,v.name AS venue_name,s.start_time,s.timezone FROM event_sessions s JOIN events e ON e.id=s.event_id JOIN venues v ON v.id=s.venue_id WHERE s.id=#{sessionId}") TicketContextRow ticketContext(long sessionId);
    class EventRow {
        public Long id; public String name; public String description; public String category; public String posterUrl; public String status;
    }
    class SessionRow {
        public Long id; public long eventId; public long venueId; public LocalDateTime startTime;
        public LocalDateTime salesStartTime; public LocalDateTime salesEndTime; public String timezone; public String status;
    }
    class PriceRow { public Long id; public long sessionId; public String name; public long amountMinor; public String currency; }
    record PriceMapping(long sectionId, long priceTierId, long amountMinor, String currency) { }
    @Insert("INSERT INTO events(name,description,category,poster_url,status) VALUES(#{name},#{description},#{category},#{posterUrl},'DRAFT')")
    @Options(useGeneratedKeys=true,keyProperty="id") int insertEvent(EventRow row);
    @Select("SELECT id,name,description,category,poster_url,status FROM events WHERE id=#{id}") EventRow event(long id);
    @Select("SELECT id,name,description,category,poster_url,status FROM events WHERE id=#{id} FOR UPDATE") EventRow lockEvent(long id);
    @Select("SELECT COUNT(*) FROM event_sessions WHERE event_id=#{eventId}") int sessionCount(long eventId);
    @Select("SELECT e.id,e.name,e.description,e.category,e.poster_url,e.status FROM events e WHERE e.id=#{id} AND e.status='PUBLISHED' AND EXISTS(SELECT 1 FROM event_sessions s WHERE s.event_id=e.id AND s.status='PUBLISHED')") EventRow visibleEvent(long id);
    @Select("SELECT e.id,e.name,e.description,e.category,e.poster_url,e.status FROM events e WHERE e.status='PUBLISHED' AND EXISTS(SELECT 1 FROM event_sessions s WHERE s.event_id=e.id AND s.status='PUBLISHED') ORDER BY e.id LIMIT #{size} OFFSET #{offset}")
    List<EventRow> publicEvents(@Param("size") int size, @Param("offset") int offset);
    @Select("SELECT id,name,description,category,poster_url,status FROM events ORDER BY id LIMIT #{size} OFFSET #{offset}")
    List<EventRow> adminEvents(@Param("size") int size, @Param("offset") int offset);
    @Insert("INSERT INTO event_sessions(event_id,venue_id,start_time,sales_start_time,sales_end_time,timezone,status) VALUES(#{eventId},#{venueId},#{startTime},#{salesStartTime},#{salesEndTime},#{timezone},'DRAFT')")
    @Options(useGeneratedKeys=true,keyProperty="id") int insertSession(SessionRow row);
    @Select("SELECT id,event_id,venue_id,start_time,sales_start_time,sales_end_time,timezone,status FROM event_sessions WHERE id=#{id}") SessionRow session(long id);
    @Select("SELECT id,event_id,venue_id,start_time,sales_start_time,sales_end_time,timezone,status FROM event_sessions WHERE id=#{id} FOR UPDATE") SessionRow lockSession(long id);
    @Select("SELECT id,event_id,venue_id,start_time,sales_start_time,sales_end_time,timezone,status FROM event_sessions WHERE event_id=#{eventId} AND (#{admin}=TRUE OR status='PUBLISHED') ORDER BY start_time,id LIMIT 100")
    List<SessionRow> sessions(@Param("eventId") long eventId, @Param("admin") boolean admin);
    @Insert("INSERT INTO price_tiers(session_id,name,amount_minor,currency) VALUES(#{sessionId},#{name},#{amountMinor},#{currency})")
    @Options(useGeneratedKeys=true,keyProperty="id") int insertPrice(PriceRow row);
    @Select("SELECT id,session_id,name,amount_minor,currency FROM price_tiers WHERE session_id=#{sessionId} ORDER BY id LIMIT 100") List<PriceRow> prices(long sessionId);
    @Select("SELECT id,session_id,name,amount_minor,currency FROM price_tiers WHERE id=#{id} AND session_id=#{sessionId}") PriceRow price(@Param("id") long id,@Param("sessionId") long sessionId);
    @Insert("INSERT INTO section_price_mappings(session_id,section_id,price_tier_id) VALUES(#{sessionId},#{sectionId},#{priceTierId})")
    int mapPrice(@Param("sessionId") long sessionId,@Param("sectionId") long sectionId,@Param("priceTierId") long priceTierId);
    @Select("SELECT m.section_id,m.price_tier_id,p.amount_minor,p.currency FROM section_price_mappings m JOIN price_tiers p ON p.id=m.price_tier_id AND p.session_id=m.session_id WHERE m.session_id=#{sessionId} ORDER BY m.section_id LIMIT 100")
    List<PriceMapping> mappings(long sessionId);
    @Update("UPDATE event_sessions SET status='PUBLISHED' WHERE id=#{id} AND status='DRAFT'") int publishSession(long id);
    @Update("UPDATE events SET status='PUBLISHED' WHERE id=#{id} AND status='DRAFT'") int publishEvent(long id);
}
