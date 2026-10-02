package com.ticketflow.identity.domain;

import java.util.Locale;

public final class EmailAddress {
    private EmailAddress() { }

    // V1 treats ASCII email addresses as case insensitive, including the local part.
    public static String normalize(String value) {
        if (value == null) throw new IllegalArgumentException("Invalid email");
        String normalized = value.strip().toLowerCase(Locale.ROOT);
        if (normalized.length() > 254 || !normalized.matches("[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?\\.[a-z]{2,63}")) {
            throw new IllegalArgumentException("Invalid email");
        }
        return normalized;
    }
}
