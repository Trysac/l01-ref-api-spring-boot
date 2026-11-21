package dev.aforo.application.port;

/**
 * SSRF policy of webhook targets (spec §3.6): in test mode any http(s) URL, loopback included;
 * otherwise only {@code https} URLs whose every resolved address is globally routable. Checked
 * at creation and again before every attempt.
 */
public interface WebhookTargetPolicy {

    /**
     * @param url target URL
     * @return true when the URL may be called
     */
    boolean allowed(String url);
}
