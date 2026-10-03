package com.ticketflow.reservation.infrastructure;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface HoldMapper {
    class HoldRow { public Long id; public long userId; public long sessionId; public String status; public LocalDateTime expiresAt; public LocalDateTime createdAt; }
    record Item(long holdId,long sessionId,long sessionSeatId,long unitAmountMinor,String currency) { }
    @Insert("INSERT INTO seat_holds(user_id,session_id,status,expires_at,created_at) VALUES(#{userId},#{sessionId},'ACTIVE',#{expiresAt},#{createdAt})")
    @Options(useGeneratedKeys=true,keyProperty="id") int insert(HoldRow row);
    @Insert("INSERT INTO seat_hold_items(hold_id,session_id,session_seat_id,unit_amount_minor,currency) VALUES(#{holdId},#{sessionId},#{sessionSeatId},#{unitAmountMinor},#{currency})") int insertItem(Item row);
    @Select("SELECT id,user_id,session_id,status,expires_at,created_at FROM seat_holds WHERE id=#{id}") HoldRow find(long id);
    @Select("SELECT id,user_id,session_id,status,expires_at,created_at FROM seat_holds WHERE id=#{id} FOR UPDATE") HoldRow lock(long id);
    @Select("SELECT hold_id,session_id,session_seat_id,unit_amount_minor,currency FROM seat_hold_items WHERE hold_id=#{holdId} ORDER BY session_seat_id LIMIT 4") List<Item> items(long holdId);
    @Update("UPDATE seat_holds SET status=#{status} WHERE id=#{id} AND status='ACTIVE'") int terminate(@Param("id") long id,@Param("status") String status);
    @Select("SELECT id FROM seat_holds WHERE status='ACTIVE' AND expires_at<=#{now} ORDER BY expires_at,id LIMIT 100") List<Long> expiryCandidates(LocalDateTime now);
}
