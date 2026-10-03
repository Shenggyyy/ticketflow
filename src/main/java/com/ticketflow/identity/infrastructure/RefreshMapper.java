package com.ticketflow.identity.infrastructure;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.*;

@Mapper
public interface RefreshMapper {
    record Family(String id, long userId, LocalDateTime expiresAt, LocalDateTime revokedAt) { }
    class Session {
        public Long id;
        public long userId;
        public String tokenHash;
        public String familyId;
        public LocalDateTime expiresAt;
        public LocalDateTime revokedAt;
        public Long replacedBy;
        @Override public String toString() { return "RefreshSession[REDACTED]"; }
    }

    @Insert("INSERT INTO refresh_families(id,user_id,expires_at) VALUES(#{id},#{userId},#{expiresAt})")
    int insertFamily(Family family);

    @Insert("INSERT INTO refresh_sessions(user_id,token_hash,family_id,expires_at) VALUES(#{userId},#{tokenHash},#{familyId},#{expiresAt})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertSession(Session session);

    @Select("SELECT id,user_id,token_hash,family_id,expires_at,revoked_at,replaced_by FROM refresh_sessions WHERE token_hash=#{hash}")
    Session find(String hash);

    @Select("SELECT id,user_id,token_hash,family_id,expires_at,revoked_at,replaced_by FROM refresh_sessions WHERE token_hash=#{hash} FOR UPDATE")
    Session lockSession(String hash);

    @Select("SELECT id,user_id,expires_at,revoked_at FROM refresh_families WHERE id=#{id} FOR UPDATE")
    Family lockFamily(String id);

    @Update("UPDATE refresh_sessions SET revoked_at=#{now},replaced_by=#{replacement} WHERE id=#{id} AND revoked_at IS NULL")
    int rotate(@Param("id") long id, @Param("replacement") long replacement, @Param("now") LocalDateTime now);

    @Update("UPDATE refresh_families SET revoked_at=COALESCE(revoked_at,#{now}) WHERE id=#{id}")
    int revokeFamily(@Param("id") String id, @Param("now") LocalDateTime now);

    @Update("UPDATE refresh_sessions SET revoked_at=COALESCE(revoked_at,#{now}) WHERE family_id=#{familyId}")
    int revokeSessions(@Param("familyId") String familyId, @Param("now") LocalDateTime now);
}
