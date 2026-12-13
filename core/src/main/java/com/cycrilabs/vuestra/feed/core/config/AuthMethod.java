package com.cycrilabs.vuestra.feed.core.config;

import java.util.Arrays;
import java.util.Locale;

/**
 * How the tool obtains its access token from Keycloak.
 */
public enum AuthMethod {
    /**
     * Resource owner password grant: the tool sends username and password to Keycloak.
     */
    PASSWORD("password", "Password"),
    /**
     * Authorization code grant with PKCE: the user logs in with the browser, the tool receives the
     * redirect on a local port. No password is known to the tool.
     */
    BROWSER("browser", "Browser login");

    private final String key;
    private final String label;

    AuthMethod(final String key, final String label) {
        this.key = key;
        this.label = label;
    }

    /**
     * @return the value in configuration and environment files, e.g. {@code browser}
     */
    public String key() {
        return key;
    }

    public String label() {
        return label;
    }

    /**
     * @throws IllegalArgumentException
     *         if there is no such method
     */
    public static AuthMethod of(final String key) {
        final String normalized = key.strip().toLowerCase(Locale.ROOT);
        return Arrays.stream(values())
                .filter(method -> method.key.equals(normalized))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unknown login method '%s', expected %s".formatted(key,
                                Arrays.stream(values()).map(AuthMethod::key).toList())));
    }
}
