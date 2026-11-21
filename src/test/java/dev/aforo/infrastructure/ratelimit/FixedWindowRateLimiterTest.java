package dev.aforo.infrastructure.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.aforo.application.port.RateLimiter.Decision;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class FixedWindowRateLimiterTest {

    private static final long SECOND = 1_000_000_000L;

    @Test
    void countsWithinAWindowAndResetsAfterSixtySeconds() {
        AtomicLong now = new AtomicLong(0);
        FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(now::get);
        for (int i = 1; i <= 10; i++) {
            Decision d = limiter.hit("login", "1.2.3.4");
            assertThat(d.allowed()).isTrue();
            assertThat(d.remaining()).isEqualTo(10 - i);
        }
        now.set(15 * SECOND);
        Decision limited = limiter.hit("login", "1.2.3.4");
        assertThat(limited.allowed()).isFalse();
        assertThat(limited.remaining()).isZero();
        assertThat(limited.resetSeconds()).isEqualTo(45);
        assertThat(limiter.hit("login", "5.6.7.8").allowed()).isTrue();
        now.set(60 * SECOND);
        assertThat(limiter.hit("login", "1.2.3.4").remaining()).isEqualTo(9);
    }

    @Test
    void policiesHaveTheirQuotas() {
        FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(() -> 0);
        assertThat(limiter.hit("user", "u").quota()).isEqualTo(120);
        assertThat(limiter.hit("register", "ip").quota()).isEqualTo(10);
        assertThat(limiter.hit("refresh", "ip").quota()).isEqualTo(30);
        assertThatThrownBy(() -> limiter.hit("nope", "x")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void clearAndEvictionDropCounters() {
        AtomicLong now = new AtomicLong(0);
        FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(now::get);
        limiter.hit("login", "k");
        limiter.clear();
        assertThat(limiter.hit("login", "k").remaining()).isEqualTo(9);
        now.set(61 * SECOND);
        limiter.evictExpired();
        assertThat(limiter.hit("login", "k").remaining()).isEqualTo(9);
    }

    @Test
    void invitePolicyAllowsTwentyPerSixHundredSeconds() {
        AtomicLong now = new AtomicLong(0);
        FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(now::get);
        for (int i = 1; i <= 20; i++) {
            assertThat(limiter.hit("invite", "u").allowed()).isTrue();
        }
        now.set(100 * SECOND);
        Decision limited = limiter.hit("invite", "u");
        assertThat(limited.allowed()).isFalse();
        assertThat(limited.quota()).isEqualTo(20);
        assertThat(limited.windowSeconds()).isEqualTo(600);
        assertThat(limited.resetSeconds()).isEqualTo(500);
        now.set(600 * SECOND);
        assertThat(limiter.hit("invite", "u").remaining()).isEqualTo(19);
    }

    @Test
    void evictionKeepsEachWindowItsOwnLength() {
        AtomicLong now = new AtomicLong(0);
        FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(now::get);
        for (int i = 0; i < 21; i++) {
            limiter.hit("invite", "u");
        }
        limiter.hit("login", "k");
        now.set(61 * SECOND);
        limiter.evictExpired();
        assertThat(limiter.hit("invite", "u").allowed()).isFalse();
        assertThat(limiter.hit("login", "k").remaining()).isEqualTo(9);
    }
}
