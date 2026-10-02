package com.ticketflow.order.infrastructure;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface OrderMapper {
    class OrderRow {
        public Long id; public long userId; public long holdId; public long sessionId;
        public String status; public String currency; public long totalAmountMinor;
        public LocalDateTime expiresAt; public LocalDateTime paidAt; public LocalDateTime createdAt;
    }
    class ItemRow {
        public Long id; public long orderId; public long holdId; public long sessionId; public long sessionSeatId;
        public long unitAmountMinor; public String currency; public String sectionName; public String rowLabel; public String seatNumber;
    }
    String COLUMNS="id,user_id,hold_id,session_id,status,currency,total_amount_minor,expires_at,paid_at,created_at";
    @Insert("INSERT INTO orders(user_id,hold_id,session_id,status,currency,total_amount_minor,expires_at,created_at) VALUES(#{userId},#{holdId},#{sessionId},'PENDING_PAYMENT',#{currency},#{totalAmountMinor},#{expiresAt},#{createdAt})")
    @Options(useGeneratedKeys=true,keyProperty="id") int insert(OrderRow row);
    @Insert("INSERT INTO order_items(order_id,hold_id,session_id,session_seat_id,unit_amount_minor,currency,section_name,row_label,seat_number) VALUES(#{orderId},#{holdId},#{sessionId},#{sessionSeatId},#{unitAmountMinor},#{currency},#{sectionName},#{rowLabel},#{seatNumber})")
    @Options(useGeneratedKeys=true,keyProperty="id") int insertItem(ItemRow row);
    @Select("SELECT "+COLUMNS+" FROM orders WHERE id=#{id}") OrderRow find(long id);
    @Select("SELECT "+COLUMNS+" FROM orders WHERE hold_id=#{holdId} FOR UPDATE") OrderRow lockByHold(long holdId);
    @Select("SELECT id,order_id,hold_id,session_id,session_seat_id,unit_amount_minor,currency,section_name,row_label,seat_number FROM order_items WHERE order_id=#{orderId} ORDER BY session_seat_id LIMIT 4") List<ItemRow> items(long orderId);
    @Select("SELECT "+COLUMNS+" FROM orders WHERE user_id=#{userId} ORDER BY created_at DESC,id DESC LIMIT #{limit} OFFSET #{offset}")
    List<OrderRow> owned(@Param("userId") long userId,@Param("limit") int limit,@Param("offset") int offset);
    @Update("UPDATE orders SET status=#{status} WHERE id=#{id} AND status='PENDING_PAYMENT'")
    int terminate(@Param("id") long id,@Param("status") String status);
    @Update("UPDATE orders SET status='PAID',paid_at=#{now} WHERE id=#{id} AND status='PENDING_PAYMENT'")
    int pay(@Param("id") long id,@Param("now") LocalDateTime now);
}
