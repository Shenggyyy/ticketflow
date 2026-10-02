package com.ticketflow.support;

import java.time.*;
import java.util.concurrent.atomic.AtomicReference;

public final class MutableClock extends Clock {
    private final AtomicReference<Instant> time;
    public MutableClock(Instant time) { this.time=new AtomicReference<>(time); }
    public void set(Instant instant) { time.set(instant); }
    @Override public ZoneId getZone() { return ZoneOffset.UTC; }
    @Override public Clock withZone(ZoneId zone) { return Clock.fixed(time.get(),zone); }
    @Override public Instant instant() { return time.get(); }
}
