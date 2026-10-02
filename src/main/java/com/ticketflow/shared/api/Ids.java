package com.ticketflow.shared.api;

public final class Ids {
    private Ids() { }
    public static long parse(String value) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}")) throw ApiException.invalid("Invalid identifier");
        try { return Long.parseLong(value); }
        catch (NumberFormatException overflow) { throw ApiException.invalid("Invalid identifier"); }
    }
}
