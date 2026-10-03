package com.ticketflow.ticket.infrastructure;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface TicketMapper {
    record Entitlement(long id,long orderId,long orderItemId,long sessionSeatId,long ownerUserId,String status,LocalDateTime issuedAt) { }
    @Insert("INSERT INTO tickets(order_id,order_item_id,session_seat_id,owner_user_id,status,issued_at) VALUES(#{orderId},#{orderItemId},#{sessionSeatId},#{ownerUserId},'ISSUED',#{issuedAt})") int insert(Entitlement row);
    @Select("SELECT id,order_id,order_item_id,session_seat_id,owner_user_id,status,issued_at FROM tickets WHERE order_item_id=#{id}") Entitlement byItem(long id);
    @Select("SELECT id,order_id,order_item_id,session_seat_id,owner_user_id,status,issued_at FROM tickets WHERE id=#{id} FOR UPDATE") Entitlement lock(long id);
    record Credential(long ticketId,String ticketCodeHash,String credentialCiphertext) {
        @Override public String toString() { return "Credential[redacted]"; }
    }
    @Select("SELECT id AS ticket_id,ticket_code_hash,credential_ciphertext FROM tickets WHERE id=#{id}") Credential credential(long id);
    @Update("UPDATE tickets SET ticket_code_hash=#{hash},credential_ciphertext=#{ciphertext} WHERE id=#{id} AND ticket_code_hash IS NULL AND credential_ciphertext IS NULL")
    int setCredential(@Param("id") long id,@Param("hash") String hash,@Param("ciphertext") String ciphertext);
    record Snapshot(long ticketId,long sessionId,String eventName,String venueName,LocalDateTime startTime,String timezone,String sectionName,String rowLabel,String seatNumber,long unitAmountMinor,String currency) { }
    @Insert("INSERT INTO ticket_snapshots(ticket_id,session_id,event_name,venue_name,start_time,timezone,section_name,row_label,seat_number,unit_amount_minor,currency) VALUES(#{ticketId},#{sessionId},#{eventName},#{venueName},#{startTime},#{timezone},#{sectionName},#{rowLabel},#{seatNumber},#{unitAmountMinor},#{currency})") int insertSnapshot(Snapshot row);
    @Select("SELECT ticket_id,session_id,event_name,venue_name,start_time,timezone,section_name,row_label,seat_number,unit_amount_minor,currency FROM ticket_snapshots WHERE ticket_id=#{id}") Snapshot snapshot(long id);
    record Projection(long id,long orderId,long orderItemId,long sessionSeatId,String status,LocalDateTime issuedAt,long sessionId,String eventName,String venueName,LocalDateTime startTime,String timezone,String sectionName,String rowLabel,String seatNumber,long unitAmountMinor,String currency) { }
    String PROJECTION="t.id,t.order_id,t.order_item_id,t.session_seat_id,t.status,t.issued_at,s.session_id,s.event_name,s.venue_name,s.start_time,s.timezone,s.section_name,s.row_label,s.seat_number,s.unit_amount_minor,s.currency";
    @Select("SELECT "+PROJECTION+" FROM tickets t JOIN ticket_snapshots s ON s.ticket_id=t.id WHERE t.id=#{id}") Projection projection(long id);
    @Select("SELECT "+PROJECTION+" FROM tickets t JOIN ticket_snapshots s ON s.ticket_id=t.id WHERE t.owner_user_id=#{owner} ORDER BY t.issued_at DESC,t.id DESC LIMIT #{limit} OFFSET #{offset}")
    List<Projection> owned(@Param("owner") long owner,@Param("limit") int limit,@Param("offset") int offset);
}
