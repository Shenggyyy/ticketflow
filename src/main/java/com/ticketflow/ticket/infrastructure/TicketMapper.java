package com.ticketflow.ticket.infrastructure;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.*;

@Mapper
public interface TicketMapper {
    record Entitlement(long id,long orderId,long orderItemId,long sessionSeatId,long ownerUserId,String status,LocalDateTime issuedAt) { }
    @Insert("INSERT INTO tickets(order_id,order_item_id,session_seat_id,owner_user_id,status,issued_at) VALUES(#{orderId},#{orderItemId},#{sessionSeatId},#{ownerUserId},'ISSUED',#{issuedAt})") int insert(Entitlement row);
    @Select("SELECT id,order_id,order_item_id,session_seat_id,owner_user_id,status,issued_at FROM tickets WHERE order_item_id=#{id}") Entitlement byItem(long id);
}
