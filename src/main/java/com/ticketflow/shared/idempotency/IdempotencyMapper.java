package com.ticketflow.shared.idempotency;

import org.apache.ibatis.annotations.*;

@Mapper
public interface IdempotencyMapper {
    record Entry(long userId,String scope,String key,String requestHash,Long resultId) { }
    @Insert("INSERT INTO idempotency_records(user_id,scope,idempotency_key,request_hash) VALUES(#{userId},#{scope},#{key},#{requestHash})") int claim(Entry entry);
    @Select("SELECT user_id,scope,idempotency_key AS `key`,request_hash,result_id FROM idempotency_records WHERE user_id=#{userId} AND scope=#{scope} AND idempotency_key=#{key} FOR UPDATE") Entry lock(Entry entry);
    @Update("UPDATE idempotency_records SET result_id=#{resultId} WHERE user_id=#{userId} AND scope=#{scope} AND idempotency_key=#{key} AND result_id IS NULL") int complete(Entry entry);
}
