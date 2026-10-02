package com.ticketflow.identity;

import com.ticketflow.identity.domain.EmailAddress;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class EmailAddressTest {
    @Test
    void normalizesAsciiCaseAndOuterWhitespaceWithoutProviderSpecificRewriting() {
        assertThat(EmailAddress.normalize("  Example+tag@EXAMPLE.COM ")).isEqualTo("example+tag@example.com");
        assertThatThrownBy(() -> EmailAddress.normalize("invalid")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EmailAddress.normalize("用户@example.com")).isInstanceOf(IllegalArgumentException.class);
    }
}
