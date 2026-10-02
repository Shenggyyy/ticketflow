package com.ticketflow.identity.infrastructure;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface UserMapper {
    @Insert("INSERT INTO users(email_normalized,password_hash,display_name,role,status) VALUES(#{emailNormalized},#{passwordHash},#{displayName},#{role},#{status})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(UserRow row);

    @Select("SELECT id,email_normalized,password_hash,display_name,role,status FROM users WHERE email_normalized=#{email}")
    UserRow findByEmail(String email);

    @Select("SELECT id,email_normalized,password_hash,display_name,role,status FROM users WHERE id=#{id}")
    UserRow findById(long id);
}
