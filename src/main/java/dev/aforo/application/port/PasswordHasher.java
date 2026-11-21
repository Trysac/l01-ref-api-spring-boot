package dev.aforo.application.port;

/** Password hashing with argon2id, m = 19 MiB, t = 2, p = 1 (spec §3.2). */
public interface PasswordHasher {

    /**
     * @param password clear-text password
     * @return encoded hash (PHC string format)
     */
    String hash(String password);

    /**
     * @param password clear-text password
     * @param encoded  hash produced by {@link #hash(String)}
     * @return true when the password matches
     */
    boolean matches(String password, String encoded);
}
