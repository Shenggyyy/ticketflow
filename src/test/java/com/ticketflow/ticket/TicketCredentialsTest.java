package com.ticketflow.ticket;

import com.ticketflow.ticket.infrastructure.TicketCredentials;
import com.ticketflow.ticket.application.TicketQr;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import java.io.ByteArrayInputStream;
import java.security.SecureRandom;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class TicketCredentialsTest {
    String key() { byte[] bytes=new byte[32]; new SecureRandom().nextBytes(bytes); return Base64.getEncoder().encodeToString(bytes); }
    @Test void randomizedAuthenticatedEncryptionBindsTicketAndOwnerAndRedactsRepresentations() {
        var crypto=new TicketCredentials(key()); Set<String> codes=new HashSet<>(),encrypted=new HashSet<>();
        for(int i=0;i<100;i++) { var protectedCode=crypto.create(1,2); codes.add(protectedCode.code()); encrypted.add(protectedCode.ciphertext());
            assertThat(crypto.reveal(1,2,protectedCode.ciphertext(),protectedCode.hash())).isEqualTo(protectedCode.code()); assertThat(protectedCode.toString()).doesNotContain(protectedCode.code(),protectedCode.ciphertext()); }
        assertThat(codes).hasSize(100); assertThat(encrypted).hasSize(100);
        var code=crypto.create(1,2);
        assertThatThrownBy(()->crypto.reveal(2,2,code.ciphertext(),code.hash())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->crypto.reveal(1,3,code.ciphertext(),code.hash())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->crypto.reveal(1,2,"v1."+"A".repeat(95),code.hash())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->new TicketCredentials(key()).reveal(1,2,code.ciphertext(),code.hash())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->new TicketCredentials("private-invalid-key")).hasMessage("TICKET_CREDENTIAL_KEY must be Base64-encoded 32 bytes");
        assertThatThrownBy(()->new TicketCredentials(Base64.getEncoder().encodeToString(new byte[16]))).isInstanceOf(IllegalStateException.class);
    }
    @Test void generatedPngDecodesToTheExactOpaqueCredential() throws Exception {
        var code=new TicketCredentials(key()).create(1,2).code(); var image=ImageIO.read(new ByteArrayInputStream(TicketQr.png(code)));
        int[] pixels=image.getRGB(0,0,image.getWidth(),image.getHeight(),null,0,image.getWidth());
        var decoded=new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(image.getWidth(),image.getHeight(),pixels))));
        assertThat(decoded.getText()).isEqualTo(code); assertThat(image.getWidth()).isEqualTo(256);
    }
}
