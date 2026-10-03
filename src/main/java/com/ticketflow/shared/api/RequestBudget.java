package com.ticketflow.shared.api;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/** Bounded single-instance fixed windows; no distributed admission or capacity claim. */
public final class RequestBudget {
    private static final long WINDOW = 60_000_000_000L;
    private final Map<String, Window> windows = new HashMap<>();
    private final int maximumKeys;
    private final LongSupplier time;
    private record Window(long started, int used) { }
    public RequestBudget(int maximumKeys, LongSupplier time) {
        if (maximumKeys < 1) throw new IllegalArgumentException("Positive key bound required");
        this.maximumKeys = maximumKeys; this.time = time;
    }
    /** Zero permits; positive seconds reject without consuming or extending the window. */
    public synchronized int acquire(String key, int limit) {
        if (limit < 1) throw new IllegalArgumentException("Positive request budget required");
        long now = time.getAsLong();
        var window = windows.get(key);
        if (window != null && now - window.started() >= WINDOW) { windows.remove(key); window = null; }
        if (window == null) {
            if (windows.size() >= maximumKeys) windows.values().removeIf(value -> now - value.started() >= WINDOW);
            if (windows.size() >= maximumKeys) return 60;
            windows.put(key, new Window(now, 1)); return 0;
        }
        if (window.used() >= limit) return Math.max(1, (int)((WINDOW - (now - window.started()) + 999_999_999L) / 1_000_000_000L));
        windows.put(key, new Window(window.started(), window.used() + 1)); return 0;
    }
}
