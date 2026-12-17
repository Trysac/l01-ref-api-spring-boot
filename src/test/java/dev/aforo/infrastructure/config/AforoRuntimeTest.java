package dev.aforo.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** Test mode switch and its loopback guard (spec §3.9). */
class AforoRuntimeTest {

    @Test
    void testModeAcceptsTrueOrOne() {
        assertThat(new AforoProperties("true", null, null, null, null).testModeEnabled()).isTrue();
        assertThat(new AforoProperties("1", null, null, null, null).testModeEnabled()).isTrue();
        assertThat(new AforoProperties("yes", null, null, null, null).testModeEnabled()).isFalse();
        assertThat(new AforoProperties(null, null, null, null, null).testModeEnabled()).isFalse();
    }

    @Test
    void testModeRefusesNonLoopbackAddresses() {
        AforoProperties on = new AforoProperties("true", null, " 10.0.0.1 ,10.0.0.2", null, null);
        assertThat(new AforoRuntime(on, "127.0.0.1").trustedProxies()).containsExactlyInAnyOrder("10.0.0.1", "10.0.0.2");
        assertThat(new AforoRuntime(on, "::1").testMode()).isTrue();
        assertThatThrownBy(() -> new AforoRuntime(on, "0.0.0.0")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AforoRuntime(on, "")).isInstanceOf(IllegalStateException.class);
        assertThat(new AforoRuntime(new AforoProperties("false", null, null, null, null), "0.0.0.0").testMode()).isFalse();
    }

    @Test
    void bindAnyNeedsTheExplicitOptInAndAWildcardAddress() {
        AforoProperties optIn = new AforoProperties("true", null, null, null, "true");
        assertThat(new AforoRuntime(optIn, "0.0.0.0").testMode()).isTrue();
        assertThat(new AforoRuntime(optIn, "::").testMode()).isTrue();
        assertThat(new AforoRuntime(optIn, "127.0.0.1").testMode()).isTrue();
        assertThatThrownBy(() -> new AforoRuntime(optIn, "10.0.0.1")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AforoRuntime(optIn, "")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AforoRuntime(optIn, null)).isInstanceOf(IllegalStateException.class);
        AforoProperties off = new AforoProperties("true", null, null, null, "false");
        assertThatThrownBy(() -> new AforoRuntime(off, "0.0.0.0")).isInstanceOf(IllegalStateException.class);
        assertThat(new AforoProperties(null, null, null, null, "1").testBindAnyEnabled()).isTrue();
        assertThat(new AforoProperties(null, null, null, null, null).testBindAnyEnabled()).isFalse();
    }
}
