package com.ticketflow.identity.infrastructure;

public class UserRow {
    public Long id;
    public String emailNormalized;
    public String passwordHash;
    public String displayName;
    public String role;
    public String status;

    @Override
    public String toString() { return "UserRow[credentials=REDACTED]"; }
}
