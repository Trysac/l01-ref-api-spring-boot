package dev.aforo.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** Test mode switch and its loopback guard (spec §3.9). */
class AforoRuntimeTest {

    @Test
    void testModeAcceptsTrueOrOne() {
        assertThat(new AforoProperties("true", null, null, null).testModeEnabled()).isTrue();
        assertThat(new AforoProperties("1", null, null, null).testModeEnabled()).isTrue();
        assertThat(new AforoProperties("yes", null, null, null).testModeEnabled()).isFalse();
        assertThat(new AforoProperties(null, null, null, null).testModeEnabled()).isFalse();
    }

    @Test
    void testModeRefusesNonLoopbackAddresses() {
        AforoProperties on = new AforoProperties("true", null, " 10.0.0.1 ,10.0.0.2", null);
        assertThat(new AforoRuntime(on, "127.0.0.1").trustedProxies()).containsExactlyInAnyOrder("10.0.0.1", "10.0.0.2");
        assertThat(new AforoRuntime(on, "::1").testMode()).isTrue();
        assertThatThrownBy(() -> new AforoRuntime(on, "0.0.0.0")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AforoRuntime(on, "")).isInstanceOf(IllegalStateException.class);
        assertThat(new AforoRuntime(new AforoProperties("false", null, null, null), "0.0.0.0").testMode()).isFalse();
    }
}
