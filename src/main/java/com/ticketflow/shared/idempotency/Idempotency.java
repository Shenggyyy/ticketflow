package com.ticketflow.shared.idempotency;

import com.ticketflow.shared.api.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.function.LongSupplier;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;

@Component
@Profile("infrastructure")
public class Idempotency {
    private final IdempotencyMapper records;
    public Idempotency(IdempotencyMapper records) { this.records=records; }
    public static String hash(String canonical) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8))); }
        catch(java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException("SHA-256 unavailable"); }
    }
    public static void validateKey(String key) {
        if(key==null || !key.matches("[A-Za-z0-9._:-]{8,128}")) throw ApiException.invalid("Idempotency-Key must contain 8–128 ASCII letters, digits, dot, underscore, colon or hyphen");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public long execute(long userId,String scope,String key,String hash,LongSupplier action) {
        validateKey(key);
        var entry=new IdempotencyMapper.Entry(userId,scope,key,hash,null);
        try { records.claim(entry); }
        catch(DuplicateKeyException duplicate) {
            var existing=records.lock(entry);
            if(!existing.requestHash().equals(hash)) throw ApiException.conflict("IDEMPOTENCY_KEY_REUSED","Key already used for a different request");
            if(existing.resultId()==null) throw new ApiException(503,"INCOMPLETE_RESULT","Request result unavailable");
            return existing.resultId();
        }
        long result=action.getAsLong();
        if(records.complete(new IdempotencyMapper.Entry(userId,scope,key,hash,result))!=1) throw new IllegalStateException("Idempotency completion invariant failed");
        return result;
    }
}
