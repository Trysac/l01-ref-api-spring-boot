package dev.aforo.infrastructure.ratelimit;

import dev.aforo.application.port.RateLimiter;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * In-process fixed windows of 60 s per (policy, key), measured on the real monotonic clock even
 * when the business clock is fixed (spec §3.5, §3.8). The window of a key starts with its first
 * request.
 */
@Component
public class FixedWindowRateLimiter implements RateLimiter {

    /** Window length in seconds. */
    public static final int WINDOW_SECONDS = 60;

    private static final Map<String, Integer> QUOTAS = Map.of("user", 120, "login", 10, "register", 10, "refresh", 30);
    private static final long WINDOW_NANOS = WINDOW_SECONDS * 1_000_000_000L;

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final LongSupplier nanoTime;

    /** Uses {@link System#nanoTime()}. */
    public FixedWindowRateLimiter() {
        this(System::nanoTime);
    }

    /** @param nanoTime monotonic clock in nanoseconds (tests) */
    FixedWindowRateLimiter(LongSupplier nanoTime) {
        this.nanoTime = nanoTime;
    }

    private static final class Window {
        private long start;
        private int count;

        private Window(long start) {
            this.start = start;
        }
    }

    @Override
    public Decision hit(String policy, String key) {
        Integer quota = QUOTAS.get(policy);
        if (quota == null) {
            throw new IllegalArgumentException("unknown rate-limit policy " + policy);
        }
        long now = nanoTime.getAsLong();
        Window window = windows.computeIfAbsent(policy + "|" + key, k -> new Window(now));
        synchronized (window) {
            if (now - window.start >= WINDOW_NANOS) {
                window.start = now;
                window.count = 0;
            }
            window.count++;
            long left = WINDOW_NANOS - (now - window.start);
            int reset = (int) Math.max(0, Math.min(WINDOW_SECONDS, (left + 999_999_999L) / 1_000_000_000L));
            boolean allowed = window.count <= quota;
            int remaining = Math.max(0, quota - window.count);
            return new Decision(policy, quota, WINDOW_SECONDS, remaining, reset, allowed);
        }
    }

    /** Drops expired windows so idle keys do not accumulate. */
    @Scheduled(fixedDelay = 60_000)
    void evictExpired() {
        long now = nanoTime.getAsLong();
        windows.entrySet().removeIf(entry -> {
            synchronized (entry.getValue()) {
                return now - entry.getValue().start >= WINDOW_NANOS;
            }
        });
    }

    @Override
    public void clear() {
        windows.clear();
    }
}
