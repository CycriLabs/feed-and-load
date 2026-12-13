package com.cycrilabs.vuestra.feed.core.auth;

public class AuthenticationException extends RuntimeException {
    private final boolean rejected;

    public AuthenticationException(final String message) {
        this(message, false);
    }

    /**
     * @param rejected
     *         whether Keycloak refused the credentials, as opposed to not being reachable
     */
    public AuthenticationException(final String message, final boolean rejected) {
        super(message);
        this.rejected = rejected;
    }

    public AuthenticationException(final String message, final Throwable cause) {
        super(message, cause);
        this.rejected = false;
    }

    /**
     * @return whether Keycloak refused the credentials, e.g. a wrong password; asking for them
     * again may help, unlike when Keycloak could not be reached
     */
    public boolean isRejected() {
        return rejected;
    }
}
