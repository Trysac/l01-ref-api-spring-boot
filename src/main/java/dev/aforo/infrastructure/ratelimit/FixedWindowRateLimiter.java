package dev.aforo.infrastructure.ratelimit;

import dev.aforo.application.port.RateLimiter;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * In-process fixed windows per (policy, key), measured on the real monotonic clock even when the
 * business clock is fixed (spec §3.5, §3.8): 60 s for every policy except {@code invite} (600 s,
 * spec 2.0). The window of a key starts with its first request, and each window keeps its own
 * length, also when expired windows are swept.
 */
@Component
public class FixedWindowRateLimiter implements RateLimiter {

    /** Window length in seconds of every policy except {@code invite}. */
    public static final int WINDOW_SECONDS = 60;

    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    private record Policy(int quota, int windowSeconds) {
        long windowNanos() {
            return windowSeconds * NANOS_PER_SECOND;
        }
    }

    private static final Map<String, Policy> POLICIES = Map.of(
            "user", new Policy(120, WINDOW_SECONDS),
            "login", new Policy(10, WINDOW_SECONDS),
            "register", new Policy(10, WINDOW_SECONDS),
            "refresh", new Policy(30, WINDOW_SECONDS),
            "invite", new Policy(20, 600));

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
        private final long length;
        private long start;
        private int count;

        private Window(long start, long length) {
            this.start = start;
            this.length = length;
        }
    }

    @Override
    public Decision hit(String policy, String key) {
        Policy limits = POLICIES.get(policy);
        if (limits == null) {
            throw new IllegalArgumentException("unknown rate-limit policy " + policy);
        }
        long now = nanoTime.getAsLong();
        long length = limits.windowNanos();
        Window window = windows.computeIfAbsent(policy + "|" + key, k -> new Window(now, length));
        synchronized (window) {
            if (now - window.start >= window.length) {
                window.start = now;
                window.count = 0;
            }
            window.count++;
            long left = window.length - (now - window.start);
            int reset = (int) Math.max(0, Math.min(limits.windowSeconds(),
                    (left + NANOS_PER_SECOND - 1) / NANOS_PER_SECOND));
            boolean allowed = window.count <= limits.quota();
            int remaining = Math.max(0, limits.quota() - window.count);
            return new Decision(policy, limits.quota(), limits.windowSeconds(), remaining, reset, allowed);
        }
    }

    /** Drops expired windows so idle keys do not accumulate. */
    @Scheduled(fixedDelay = 60_000)
    void evictExpired() {
        long now = nanoTime.getAsLong();
        windows.entrySet().removeIf(entry -> {
            synchronized (entry.getValue()) {
                return now - entry.getValue().start >= entry.getValue().length;
            }
        });
    }

    @Override
    public void clear() {
        windows.clear();
    }
}
