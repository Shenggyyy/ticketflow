package com.ticketflow.ticket.infrastructure;

import com.ticketflow.shared.idempotency.Idempotency;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Standard JCA AES-GCM; independent persistent key, random 256-bit credentials and fresh 96-bit IVs. */
@Component
@Profile("infrastructure")
public class TicketCredentials {
    private final SecretKey key;
    private final SecureRandom random=new SecureRandom();
    public TicketCredentials(@Value("${ticketflow.ticket.credential-key:}") String encodedKey) {
        byte[] decoded;
        try { decoded=Base64.getDecoder().decode(encodedKey); }
        catch(IllegalArgumentException invalid) { throw new IllegalStateException("TICKET_CREDENTIAL_KEY must be Base64-encoded 32 bytes"); }
        if(decoded.length!=32) throw new IllegalStateException("TICKET_CREDENTIAL_KEY must be Base64-encoded 32 bytes");
        key=new SecretKeySpec(decoded,"AES"); Arrays.fill(decoded,(byte)0);
    }
    public record ProtectedCode(String code,String hash,String ciphertext) {
        @Override public String toString() { return "ProtectedCode[redacted]"; }
    }
    public ProtectedCode create(long ticketId,long ownerUserId) {
        byte[] entropy=new byte[32]; random.nextBytes(entropy);
        String code=Base64.getUrlEncoder().withoutPadding().encodeToString(entropy);
        byte[] iv=new byte[12]; random.nextBytes(iv);
        try {
            var cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,iv)); cipher.updateAAD(aad(ticketId,ownerUserId));
            byte[] encrypted=cipher.doFinal(code.getBytes(StandardCharsets.US_ASCII)); byte[] packed=new byte[iv.length+encrypted.length];
            System.arraycopy(iv,0,packed,0,iv.length); System.arraycopy(encrypted,0,packed,iv.length,encrypted.length);
            return new ProtectedCode(code,Idempotency.hash(code),"v1."+Base64.getUrlEncoder().withoutPadding().encodeToString(packed));
        } catch(GeneralSecurityException failure) { throw new IllegalStateException("Ticket credential encryption unavailable"); }
    }
    public String reveal(long ticketId,long ownerUserId,String ciphertext,String expectedHash) {
        try {
            if(ciphertext==null || ciphertext.length()>256 || !ciphertext.startsWith("v1.")) throw new IllegalArgumentException();
            byte[] packed=Base64.getUrlDecoder().decode(ciphertext.substring(3)); if(packed.length!=71) throw new IllegalArgumentException();
            var cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,Arrays.copyOf(packed,12))); cipher.updateAAD(aad(ticketId,ownerUserId));
            String code=new String(cipher.doFinal(Arrays.copyOfRange(packed,12,packed.length)),StandardCharsets.US_ASCII);
            if(!code.matches("[A-Za-z0-9_-]{43}") || !MessageDigest.isEqual(Idempotency.hash(code).getBytes(StandardCharsets.US_ASCII),expectedHash.getBytes(StandardCharsets.US_ASCII))) throw new IllegalArgumentException();
            return code;
        } catch(GeneralSecurityException | IllegalArgumentException failure) { throw new IllegalStateException("Ticket credential integrity check failed"); }
    }
    private byte[] aad(long ticketId,long ownerUserId) { return ("ticketflow:ticket:v1:"+ticketId+":"+ownerUserId).getBytes(StandardCharsets.US_ASCII); }
    @Override public String toString() { return "TicketCredentials[key=redacted]"; }
}
