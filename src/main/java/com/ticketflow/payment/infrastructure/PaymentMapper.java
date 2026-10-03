package com.ticketflow.payment.infrastructure;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PaymentMapper {
    class AttemptRow {
        public Long id; public long orderId; public long userId; public long amountMinor; public String currency; public String status;
        public String provider; public String providerReference; public String idempotencyKey; public String requestHash; public LocalDateTime createdAt;
    }
    @Insert("INSERT INTO payment_attempts(order_id,user_id,amount_minor,currency,status,provider,provider_reference,idempotency_key,request_hash,created_at) VALUES(#{orderId},#{userId},#{amountMinor},#{currency},'INITIATED','SIMULATOR',#{providerReference},#{idempotencyKey},#{requestHash},#{createdAt})")
    @Options(useGeneratedKeys=true,keyProperty="id") int insert(AttemptRow row);
    @Update("UPDATE payment_attempts SET status=#{status} WHERE id=#{id} AND status='INITIATED'") int finish(@Param("id") long id,@Param("status") String status);
    @Insert("INSERT INTO successful_payments(order_id,attempt_id) VALUES(#{orderId},#{attemptId})") int success(@Param("orderId") long orderId,@Param("attemptId") long attemptId);
    @Select("SELECT attempt_id FROM successful_payments WHERE order_id=#{orderId}") Long successful(long orderId);
    @Select("SELECT id,order_id,user_id,amount_minor,currency,status,provider,provider_reference,created_at FROM payment_attempts WHERE id=#{id}") AttemptRow find(long id);
}
