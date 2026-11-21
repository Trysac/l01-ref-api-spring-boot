package dev.aforo.application.port;

import java.util.Set;

/** Runtime switches the web layer needs (spec §3.5, §3.9). */
public interface RuntimeSettings {

    /** @return true in test mode */
    boolean testMode();

    /** @return exact IPs trusted to set {@code X-Forwarded-For} */
    Set<String> trustedProxies();
}
