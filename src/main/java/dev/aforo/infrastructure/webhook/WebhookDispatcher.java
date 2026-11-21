package dev.aforo.infrastructure.webhook;

import dev.aforo.application.model.WebhookDeliveryEntity;
import dev.aforo.application.model.WebhookSubscriptionEntity;
import dev.aforo.application.port.BusinessClock;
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
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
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
 * In-process webhook dispatcher (spec §3.6). Every 250 ms it claims at most {@value #BATCH} due
 * deliveries (as many as run at once, so every attempt starts well inside its lease) with
 * {@code SELECT ... FOR UPDATE SKIP LOCKED} (plain {@code FOR UPDATE} on H2, which runs one
 * in-process dispatcher), skipping any delivery whose subscription still has an older pending
 * delivery for the same resource, so each subscription receives the changes of a resource in
 * commit order. Each attempt has one overall deadline (headers and body), is signed with the real
 * clock, never follows redirects, re-checks the SSRF policy, carries {@code traceparent}, and is
 * always recorded, fenced on its lease: a broken delivery (undecryptable secret, invalid URL)
 * counts as a failed attempt and never blocks the others. Retries follow after 1, 2, 4, 8, 16
 * and 32 minutes.
 */
@Component
public class WebhookDispatcher {

    private static final Logger LOG = LoggerFactory.getLogger(WebhookDispatcher.class);
    private static final Duration LEASE = Duration.ofSeconds(60);
    private static final Duration GRACE = Duration.ofSeconds(5);
    /** Deliveries claimed per poll: all of them run in parallel. */
    static final int BATCH = 4;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final WebhookDeliveryRepository deliveries;
    private final WebhookSubscriptionRepository subscriptions;
    private final SecretCipher cipher;
    private final WebhookTargetPolicy targets;
    private final TransactionTemplate tx;
    private final boolean enabled;
    private final Duration timeout;
    private final String lockClause;
    private final HttpClient http;
    private final BusinessClock clock;

    WebhookDispatcher(JdbcTemplate jdbc, WebhookDeliveryRepository deliveries,
                      WebhookSubscriptionRepository subscriptions, SecretCipher cipher, WebhookTargetPolicy targets,
                      PlatformTransactionManager transactions, DataSource dataSource, BusinessClock clock,
                      @Value("${aforo.webhooks.dispatch:true}") boolean enabled,
                      @Value("${aforo.webhooks.timeout-ms:10000}") long timeoutMs) throws SQLException {
        this.jdbc = jdbc;
        this.deliveries = deliveries;
        this.subscriptions = subscriptions;
        this.cipher = cipher;
        this.targets = targets;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactions);
        this.enabled = enabled;
        this.timeout = Duration.ofMillis(timeoutMs);
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(timeout)
                .build();
        try (Connection connection = dataSource.getConnection()) {
            boolean h2 = connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("h2");
            this.lockClause = h2 ? " for update" : " for update skip locked";
        }
    }

    /**
     * A claimed attempt; {@code secret} is null when it could not be decrypted.
     *
     * @param deliveryId delivery
     * @param lease      lease value that fences the completion
     * @param manual     whether it is a redelivery
     * @param url        target URL
     * @param secret     signing secret or null
     * @param eventType  event type
     * @param body       payload
     * @param traceId    trace id to propagate, or null
     */
    record Attempt(UUID deliveryId, Instant lease, boolean manual, String url, String secret, String eventType,
                   String body, String traceId) {
    }

    /** Polls for due deliveries (test mode needs the first attempt within 5 s of the commit). */
    @Scheduled(fixedDelayString = "${aforo.webhooks.poll-ms:250}", initialDelay = 1000)
    public void poll() {
        if (enabled) {
            dispatchDue();
        }
    }

    /**
     * Claims and sends one batch of due deliveries.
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
            for (Attempt attempt : attempts) {
                running.add(pool.submit(() -> run(attempt)));
            }
            for (Future<?> future : running) {
                await(future);
            }
            pool.shutdownNow();
        }
        return attempts.size();
    }

    private void await(Future<?> future) {
        try {
            future.get(timeout.plus(GRACE).toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            future.cancel(true);
            LOG.warn("webhook attempt did not finish: {}", e.getClass().getSimpleName());
        }
    }

    private List<Attempt> claim() {
        List<Attempt> claimed = tx.execute(status -> {
            Instant now = Instant.now();
            Instant lease = now.plus(LEASE).truncatedTo(ChronoUnit.MILLIS);
            List<UUID> ids = jdbc.queryForList("""
                    select d.id from aforo.webhook_deliveries d
                    where d.status = 'pending' and d.due_at <= ?
                      and (d.locked_until is null or d.locked_until < ?)
                      and not exists (select 1 from aforo.webhook_deliveries e
                                      where e.webhook_id = d.webhook_id and e.resource_id = d.resource_id
                                        and e.status = 'pending' and e.seq < d.seq)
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
                boolean manual = delivery.claim(now, lease);
                result.add(new Attempt(id, lease, manual, hook.getUrl(), secret(hook), delivery.getEventType(),
                        delivery.getPayload(), delivery.getTraceId()));
            }
            return result;
        });
        return claimed == null ? List.of() : claimed;
    }

    private String secret(WebhookSubscriptionEntity hook) {
        try {
            return cipher.decrypt(hook.getSecretCiphertext());
        } catch (RuntimeException e) {
            LOG.error("webhook {}: signing secret cannot be decrypted (AFORO_SECRET_KEY changed?)", hook.getId());
            return null;
        }
    }

    /**
     * Sends one attempt and always records it.
     *
     * @param attempt the claimed attempt
     */
    void run(Attempt attempt) {
        Integer status = null;
        boolean ok = false;
        try {
            if (attempt.secret() == null) {
                LOG.warn("webhook delivery {} not sent: no signing secret", attempt.deliveryId());
            } else if (!targets.allowed(attempt.url())) {
                LOG.warn("webhook delivery {} not sent: target {} is not allowed", attempt.deliveryId(),
                        redact(attempt.url()));
            } else {
                status = send(attempt);
                ok = status != null && status >= 200 && status < 300;
            }
        } catch (RuntimeException e) {
            LOG.warn("webhook delivery {} to {} failed: {}", attempt.deliveryId(), redact(attempt.url()),
                    e.getClass().getSimpleName());
        } finally {
            record(attempt, ok, status);
        }
    }

    private Integer send(Attempt attempt) {
        CompletableFuture<HttpResponse<Void>> response = http
                .sendAsync(request(attempt), HttpResponse.BodyHandlers.discarding())
                .orTimeout(timeout.toMillis(), TimeUnit.MILLISECONDS);
        try {
            return response.get(timeout.plus(GRACE).toMillis(), TimeUnit.MILLISECONDS).statusCode();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            response.cancel(true);
            return null;
        } catch (ExecutionException | TimeoutException e) {
            response.cancel(true);
            LOG.debug("webhook delivery {} to {}: {}", attempt.deliveryId(), redact(attempt.url()),
                    e.getCause() == null ? e.getClass().getSimpleName() : e.getCause().getClass().getSimpleName());
            return null;
        }
    }

    private void record(Attempt attempt, boolean ok, Integer status) {
        try {
            tx.executeWithoutResult(s -> deliveries.lockById(attempt.deliveryId()).ifPresent(d -> {
                if (!d.complete(attempt.lease(), attempt.manual(), ok, status, Instant.now(), clock.now())) {
                    LOG.warn("webhook delivery {}: lease lost, result dropped", attempt.deliveryId());
                }
            }));
        } catch (RuntimeException e) {
            LOG.error("webhook delivery {}: attempt could not be recorded: {}", attempt.deliveryId(), e.getMessage());
        }
    }

    private HttpRequest request(Attempt attempt) {
        long timestamp = Instant.now().getEpochSecond();
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(attempt.url()))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("User-Agent", "Aforo-Webhooks/1.0")
                .header("Aforo-Event-Type", attempt.eventType())
                .header("Aforo-Delivery-Id", attempt.deliveryId().toString())
                .header("Aforo-Signature", "t=" + timestamp + ",v1=" + sign(attempt.secret(), timestamp, attempt.body()));
        if (attempt.traceId() != null && attempt.traceId().matches("^[0-9a-f]{32}$")) {
            builder.header("traceparent", traceparent(attempt.traceId()));
        }
        return builder.POST(HttpRequest.BodyPublishers.ofString(attempt.body(), StandardCharsets.UTF_8)).build();
    }

    /**
     * W3C {@code traceparent} continuing the trace of the change, with a fresh span id.
     *
     * @param traceId 32 hex
     * @return the header value
     */
    static String traceparent(String traceId) {
        byte[] span = new byte[8];
        RANDOM.nextBytes(span);
        span[0] |= 1;
        return "00-" + traceId + "-" + HexFormat.of().formatHex(span) + "-01";
    }

    /**
     * Webhook URLs may carry credentials in the path or query: logs show scheme and host only.
     *
     * @param url target URL
     * @return {@code scheme://host[:port]}
     */
    static String redact(String url) {
        try {
            URI uri = new URI(url);
            if (uri.getScheme() == null || uri.getHost() == null) {
                return "<invalid url>";
            }
            return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() < 0 ? "" : ":" + uri.getPort());
        } catch (java.net.URISyntaxException e) {
            return "<invalid url>";
        }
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
