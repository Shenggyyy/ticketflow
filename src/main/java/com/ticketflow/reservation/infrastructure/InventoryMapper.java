package com.ticketflow.reservation.infrastructure;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface InventoryMapper {
    record Sale(long sessionId,LocalDateTime salesStartTime,LocalDateTime salesEndTime,String status) { }
    class SeatRow {
        public Long id; public long sessionId; public long seatId; public long priceTierId; public long sectionId;
        public String sectionName; public int sectionDisplayOrder; public String rowLabel; public String seatNumber; public int positionInRow;
        public String blockKey; public BigDecimal xCoordinate; public BigDecimal yCoordinate; public long unitAmountMinor;
        public String currency; public String status; public Long holdId; public Long soldOrderItemId; public long version;
    }
    @Insert("INSERT INTO inventory_sales(session_id,sales_start_time,sales_end_time,status) VALUES(#{sessionId},#{salesStartTime},#{salesEndTime},'PUBLISHED')") int insertSale(Sale row);
    @Select("SELECT session_id,sales_start_time,sales_end_time,status FROM inventory_sales WHERE session_id=#{sessionId}") Sale sale(long sessionId);
    @Insert("INSERT INTO session_seats(session_id,seat_id,price_tier_id,section_id,section_name,section_display_order,row_label,seat_number,position_in_row,block_key,x_coordinate,y_coordinate,unit_amount_minor,currency,status) VALUES(#{sessionId},#{seatId},#{priceTierId},#{sectionId},#{sectionName},#{sectionDisplayOrder},#{rowLabel},#{seatNumber},#{positionInRow},#{blockKey},#{xCoordinate},#{yCoordinate},#{unitAmountMinor},#{currency},'AVAILABLE')")
    @Options(useGeneratedKeys=true,keyProperty="id") int insertSeat(SeatRow row);
    @Select("SELECT id,session_id,seat_id,price_tier_id,section_id,section_name,section_display_order,row_label,seat_number,position_in_row,block_key,x_coordinate,y_coordinate,unit_amount_minor,currency,status,hold_id,sold_order_item_id,version FROM session_seats WHERE session_id=#{sessionId} ORDER BY section_display_order,section_id,row_label,position_in_row,id LIMIT 5000")
    List<SeatRow> seats(long sessionId);
    @Select("SELECT id,session_id,seat_id,price_tier_id,section_id,section_name,section_display_order,row_label,seat_number,position_in_row,block_key,x_coordinate,y_coordinate,unit_amount_minor,currency,status,hold_id,sold_order_item_id,version FROM session_seats WHERE id=#{id} FOR UPDATE") SeatRow lockSeat(long id);
    @Update("UPDATE session_seats SET status='HELD',hold_id=#{holdId},version=version+1 WHERE id=#{id} AND status='AVAILABLE' AND hold_id IS NULL AND sold_order_item_id IS NULL")
    int hold(@Param("id") long id,@Param("holdId") long holdId);
    @Update("UPDATE session_seats SET status='AVAILABLE',hold_id=NULL,version=version+1 WHERE id=#{id} AND status='HELD' AND hold_id=#{holdId} AND sold_order_item_id IS NULL")
    int release(@Param("id") long id,@Param("holdId") long holdId);
    @Update("UPDATE session_seats SET status='SOLD',sold_order_item_id=#{itemId},version=version+1 WHERE id=#{id} AND status='HELD' AND hold_id=#{holdId} AND sold_order_item_id IS NULL")
    int sell(@Param("id") long id,@Param("holdId") long holdId,@Param("itemId") long itemId);
}
