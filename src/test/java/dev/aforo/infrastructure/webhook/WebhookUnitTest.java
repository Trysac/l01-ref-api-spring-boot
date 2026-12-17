package dev.aforo.infrastructure.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import dev.aforo.application.model.WebhookDeliveryEntity;
import dev.aforo.infrastructure.config.AforoProperties;
import dev.aforo.infrastructure.config.AforoRuntime;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** SSRF policy, signature and the delivery retry schedule. */
class WebhookUnitTest {

    private static final AforoRuntime DEPLOYED = new AforoRuntime(new AforoProperties("false", null, null, null, null), "");
    private static final AforoRuntime TEST = new AforoRuntime(new AforoProperties("true", null, null, null, null), "127.0.0.1");

    private static InetAddress ip(String text) throws UnknownHostException {
        return InetAddress.getByName(text);
    }

    @Test
    void onlyGloballyRoutableAddressesAreAllowed() throws UnknownHostException {
        for (String blocked : new String[] {"127.0.0.1", "10.1.2.3", "172.16.0.1", "192.168.1.1", "169.254.1.1",
            "100.64.0.1", "100.127.255.255", "0.0.0.0", "224.0.0.1", "240.0.0.1", "192.0.2.1", "198.18.0.1",
            "198.51.100.1", "203.0.113.1", "::1", "fe80::1", "fc00::1", "2001:db8::1", "::ffff:10.0.0.1", "ff02::1",
            "2002:c0a8:0101::1", "2001:0:4136:e378:8000:63bf:3fff:fdd2", "2001:2::1", "2001:10::1"}) {
            assertThat(PublicAddressTargetPolicy.isGlobal(ip(blocked))).as(blocked).isFalse();
        }
        for (String allowed : new String[] {"93.184.216.34", "100.128.0.1", "2606:4700::1111", "::ffff:8.8.8.8"}) {
            assertThat(PublicAddressTargetPolicy.isGlobal(ip(allowed))).as(allowed).isTrue();
        }
    }

    @Test
    void outsideTestModeOnlyHttpsToPublicAddresses() throws UnknownHostException {
        InetAddress pub = ip("93.184.216.34");
        InetAddress loop = ip("127.0.0.1");
        PublicAddressTargetPolicy policy = new PublicAddressTargetPolicy(DEPLOYED,
                host -> host.equals("public.example") ? new InetAddress[] {pub}
                        : host.equals("rebind.example") ? new InetAddress[] {pub, loop}
                        : host.equals("empty.example") ? new InetAddress[0] : failing(host));
        assertThat(policy.allowed("https://public.example/hook")).isTrue();
        assertThat(policy.allowed("http://public.example/hook")).isFalse();
        assertThat(policy.allowed("https://rebind.example/hook")).isFalse();
        assertThat(policy.allowed("https://empty.example/hook")).isFalse();
        assertThat(policy.allowed("https://unknown.example/hook")).isFalse();
        assertThat(policy.allowed("https://user:pw@public.example/hook")).isFalse();
        assertThat(policy.allowed("not a url")).isFalse();
        assertThat(new PublicAddressTargetPolicy(TEST).allowed("http://127.0.0.1:29101/hooks/x")).isTrue();
        assertThat(new PublicAddressTargetPolicy(TEST).allowed("ftp://127.0.0.1/x")).isFalse();
    }

    private static InetAddress[] failing(String host) throws UnknownHostException {
        throw new UnknownHostException(host);
    }

    @Test
    void logsShowSchemeAndHostOnly() {
        assertThat(WebhookDispatcher.redact("https://user:pw@hooks.example:8443/t/secret?token=abc"))
                .isEqualTo("https://hooks.example:8443");
        assertThat(WebhookDispatcher.redact("http://hooks.example/p")).isEqualTo("http://hooks.example");
        assertThat(WebhookDispatcher.redact("not a url")).isEqualTo("<invalid url>");
        assertThat(WebhookDispatcher.redact("/relative")).isEqualTo("<invalid url>");
    }

    @Test
    void traceparentContinuesTheTraceWithANewSpan() {
        assertThat(WebhookDispatcher.traceparent("4bf92f3577b34da6a3ce929d0e0e4736"))
                .matches("^00-4bf92f3577b34da6a3ce929d0e0e4736-[0-9a-f]{16}-01$")
                .isNotEqualTo(WebhookDispatcher.traceparent("4bf92f3577b34da6a3ce929d0e0e4736"));
    }

    @Test
    void dnsResolutionIsBounded() throws Exception {
        assertThat(PublicAddressTargetPolicy.resolveWithTimeout("127.0.0.1")).isNotEmpty();
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> PublicAddressTargetPolicy.resolveWithTimeout("no-such-host.invalid"))
                .isInstanceOf(UnknownHostException.class);
    }

    @Test
    void signatureIsHmacOfTimestampAndBody() {
        assertThat(WebhookDispatcher.sign("whsec_test", 1700000000L, "{}"))
                .matches("^[0-9a-f]{64}$")
                .isEqualTo(WebhookDispatcher.sign("whsec_test", 1700000000L, "{}"))
                .isNotEqualTo(WebhookDispatcher.sign("whsec_test", 1700000001L, "{}"));
    }

    @Test
    void retriesBackOffThenFailAfterSevenAutomaticAttempts() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        Instant business = Instant.parse("2027-03-01T12:00:00Z");
        WebhookDeliveryEntity d = new WebhookDeliveryEntity(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                null, "booking.confirmed", UUID.randomUUID(), UUID.randomUUID(), "{}", business, now, null);
        assertThat(d.getNextAttemptAt()).isEqualTo(business);
        assertThat(d.getDueAt()).isEqualTo(now);
        int[] minutes = {1, 2, 4, 8, 16, 32};
        for (int i = 0; i < 6; i++) {
            assertThat(d.claim(now, now.plusSeconds(60))).isFalse();
            d.complete(now.plusSeconds(60), false, false, 500, now, business);
            assertThat(d.getStatus()).isEqualTo("pending");
            // Spec 1.1 (#17): wire times on the business clock, scheduling on the real clock.
            assertThat(d.getLastAttemptAt()).isEqualTo(business);
            assertThat(d.getNextAttemptAt()).isEqualTo(business.plusSeconds(60L * minutes[i]));
            assertThat(d.getDueAt()).isEqualTo(now.plusSeconds(60L * minutes[i]));
        }
        d.claim(now, now.plusSeconds(60));
        d.complete(now.plusSeconds(60), false, false, null, now, business);
        assertThat(d.getStatus()).isEqualTo("failed");
        assertThat(d.getAutoAttempts()).isEqualTo(7);
        assertThat(d.getNextAttemptAt()).isNull();
        assertThat(d.getDueAt()).isNull();
        d.requestRedelivery(now, business);
        assertThat(d.getStatus()).isEqualTo("pending");
        assertThat(d.getNextAttemptAt()).isEqualTo(business);
        assertThat(d.getDueAt()).isEqualTo(now);
        assertThat(d.claim(now, now.plusSeconds(60))).isTrue();
        d.complete(now.plusSeconds(60), true, false, 500, now, business);
        assertThat(d.getStatus()).isEqualTo("failed");
        assertThat(d.getAttempts()).isEqualTo(8);
    }

    @Test
    void aRedeliveryRequestedInFlightRunsAfterTheAttempt() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        WebhookDeliveryEntity d = new WebhookDeliveryEntity(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                null, "booking.confirmed", UUID.randomUUID(), UUID.randomUUID(), "{}", now, now, null);
        d.claim(now, now.plusSeconds(60));
        d.requestRedelivery(now, now);
        assertThat(d.isRedeliverRequested()).isTrue();
        d.complete(now.plusSeconds(60), false, true, 204, now, now);
        assertThat(d.getStatus()).isEqualTo("pending");
        assertThat(d.getNextAttemptAt()).isEqualTo(now);
        assertThat(d.claim(now, now.plusSeconds(60))).isTrue();
        d.complete(now.plusSeconds(60), true, true, 204, now, now);
        assertThat(d.getStatus()).isEqualTo("succeeded");
        assertThat(d.getLockedUntil()).isNull();
    }
}
