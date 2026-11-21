package dev.aforo.infrastructure.webhook;

import dev.aforo.application.model.WebhookDeliveryEntity;
import dev.aforo.application.model.WebhookSubscriptionEntity;
import dev.aforo.application.port.SecretCipher;
import dev.aforo.application.port.WebhookDeliveryRepository;
import dev.aforo.application.port.WebhookSubscriptionRepository;
import dev.aforo.application.port.WebhookTargetPolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * In-process webhook dispatcher (spec §3.6). Every 250 ms it claims due deliveries with
 * {@code SELECT ... FOR UPDATE SKIP LOCKED} (plain {@code FOR UPDATE} on H2, which runs one
 * in-process dispatcher) and a lease, skipping any delivery whose subscription still has an
 * older pending delivery for the same resource, so each subscription receives the changes of a
 * resource in commit order. Attempts are signed with the real clock, time out after 10 s, never
 * follow redirects, re-check the SSRF policy, and are retried after 1, 2, 4, 8, 16 and 32 minutes.
 */
@Component
public class WebhookDispatcher {

    private static final Logger LOG = LoggerFactory.getLogger(WebhookDispatcher.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Duration LEASE = Duration.ofSeconds(60);
    private static final int BATCH = 50;
    /** Concurrent attempts per poll: small receivers have short accept backlogs. */
    private static final int PARALLEL = 4;

    private final JdbcTemplate jdbc;
    private final WebhookDeliveryRepository deliveries;
    private final WebhookSubscriptionRepository subscriptions;
    private final SecretCipher cipher;
    private final WebhookTargetPolicy targets;
    private final TransactionTemplate tx;
    private final boolean enabled;
    private final String lockClause;
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(TIMEOUT)
            .build();

    WebhookDispatcher(JdbcTemplate jdbc, WebhookDeliveryRepository deliveries,
                      WebhookSubscriptionRepository subscriptions, SecretCipher cipher, WebhookTargetPolicy targets,
                      PlatformTransactionManager transactions, DataSource dataSource,
                      @Value("${aforo.webhooks.dispatch:true}") boolean enabled) throws SQLException {
        this.jdbc = jdbc;
        this.deliveries = deliveries;
        this.subscriptions = subscriptions;
        this.cipher = cipher;
        this.targets = targets;
        this.tx = new TransactionTemplate(transactions);
        this.enabled = enabled;
        try (Connection connection = dataSource.getConnection()) {
            boolean h2 = connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("h2");
            this.lockClause = h2 ? " for update" : " for update skip locked";
        }
    }

    /** A claimed attempt. */
    record Attempt(UUID deliveryId, boolean manual, String url, String secret, String eventType, String body) {
    }

    /** Polls for due deliveries (test mode needs the first attempt within 5 s of the commit). */
    @Scheduled(fixedDelayString = "${aforo.webhooks.poll-ms:250}", initialDelay = 1000)
    public void poll() {
        if (enabled) {
            dispatchDue();
        }
    }

    /**
     * Claims and sends every due delivery once.
     *
     * @return number of attempts made
     */
    public int dispatchDue() {
        List<Attempt> attempts;
        try {
            attempts = claim();
        } catch (RuntimeException e) {
            LOG.warn("webhook claim failed: {}", e.getMessage());
            return 0;
        }
        if (attempts.isEmpty()) {
            return 0;
        }
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> running = new ArrayList<>();
            Semaphore slots = new Semaphore(PARALLEL);
            for (Attempt attempt : attempts) {
                running.add(pool.submit(() -> {
                    slots.acquireUninterruptibly();
                    try {
                        run(attempt);
                    } finally {
                        slots.release();
                    }
                }));
            }
            for (Future<?> future : running) {
                try {
                    future.get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (java.util.concurrent.ExecutionException e) {
                    LOG.warn("webhook attempt failed: {}", e.getCause().getMessage());
                }
            }
        }
        return attempts.size();
    }

    private List<Attempt> claim() {
        List<Attempt> claimed = tx.execute(status -> {
            Instant now = Instant.now();
            List<UUID> ids = jdbc.queryForList("""
                    select d.id from aforo.webhook_deliveries d
                    where d.status = 'pending' and d.next_attempt_at <= ?
                      and (d.locked_until is null or d.locked_until < ?)
                      and not exists (select 1 from aforo.webhook_deliveries e
                                      where e.webhook_id = d.webhook_id and e.resource_id = d.resource_id
                                        and e.seq < d.seq and e.status = 'pending')
                    order by d.seq
                    fetch first %d rows only""".formatted(BATCH) + lockClause,
                    UUID.class, Timestamp.from(now), Timestamp.from(now));
            List<Attempt> result = new ArrayList<>();
            for (UUID id : ids) {
                WebhookDeliveryEntity delivery = deliveries.lockById(id).orElse(null);
                if (delivery == null) {
                    continue;
                }
                WebhookSubscriptionEntity hook = subscriptions.findById(delivery.getWebhookId()).orElse(null);
                if (hook == null) {
                    continue;
                }
                boolean manual = delivery.claim(now, now.plus(LEASE));
                result.add(new Attempt(id, manual, hook.getUrl(), cipher.decrypt(hook.getSecretCiphertext()),
                        delivery.getEventType(), delivery.getPayload()));
            }
            return result;
        });
        return claimed == null ? List.of() : claimed;
    }

    private void run(Attempt attempt) {
        Integer status = null;
        boolean ok = false;
        if (targets.allowed(attempt.url())) {
            try {
                HttpResponse<Void> response = http.send(request(attempt), HttpResponse.BodyHandlers.discarding());
                status = response.statusCode();
                ok = status >= 200 && status < 300;
            } catch (java.io.IOException e) {
                LOG.debug("webhook {} to {} failed: {}", attempt.deliveryId(), attempt.url(), e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        } else {
            LOG.warn("webhook {} target {} is not allowed", attempt.deliveryId(), attempt.url());
        }
        Integer responseStatus = status;
        boolean succeeded = ok;
        tx.executeWithoutResult(s -> deliveries.lockById(attempt.deliveryId())
                .ifPresent(d -> d.complete(attempt.manual(), succeeded, responseStatus, Instant.now())));
    }

    private static HttpRequest request(Attempt attempt) {
        long timestamp = Instant.now().getEpochSecond();
        return HttpRequest.newBuilder(URI.create(attempt.url()))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("User-Agent", "Aforo-Webhooks/1.0")
                .header("Aforo-Event-Type", attempt.eventType())
                .header("Aforo-Delivery-Id", attempt.deliveryId().toString())
                .header("Aforo-Signature", "t=" + timestamp + ",v1=" + sign(attempt.secret(), timestamp, attempt.body()))
                .POST(HttpRequest.BodyPublishers.ofString(attempt.body(), StandardCharsets.UTF_8))
                .build();
    }

    /**
     * {@code hex(HMAC-SHA256(secret, "<t>.<raw body>"))}.
     *
     * @param secret    subscription secret
     * @param timestamp unix seconds (real clock)
     * @param body      raw body
     * @return the hex digest
     */
    static String sign(String secret, long timestamp, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
