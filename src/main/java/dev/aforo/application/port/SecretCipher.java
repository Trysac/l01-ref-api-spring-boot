package dev.aforo.application.port;

/** Encrypts secrets at rest that must stay recoverable (webhook signing secrets, spec §3.6). */
public interface SecretCipher {

    /**
     * @param plain clear text
     * @return opaque ciphertext
     */
    String encrypt(String plain);

    /**
     * @param cipher ciphertext from {@link #encrypt(String)}
     * @return clear text
     */
    String decrypt(String cipher);
}
