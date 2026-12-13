package com.cycrilabs.vuestra.feed.core.config;

import java.net.URI;
import java.util.Objects;

/**
 * A Vuestra installation to feed data into, together with how to log in to its Keycloak.
 *
 * @param authMethod
 *         how the access token is obtained
 * @param username
 *         the user of the password login; for the browser login optional, it is filled into the
 *         login form
 * @param password
 *         the password of the password login, {@code null} if it is not stored and has to be
 *         asked for, see {@link #withPassword}
 * @param redirectPort
 *         the local port the browser login redirects to, {@code 0} for any free port
 */
public record Environment(
        String name,
        URI apiUrl,
        URI authUrl,
        String realm,
        String clientId,
        AuthMethod authMethod,
        String username,
        String password,
        int redirectPort
) {
    public Environment {
        name = requireText(name, "The name");
        requireHttpUrl(apiUrl, "The API URL");
        requireHttpUrl(authUrl, "The Keycloak URL");
        realm = requireText(realm, "The realm");
        clientId = requireText(clientId, "The client ID");
        Objects.requireNonNull(authMethod, "authMethod");
        username = username == null || username.isBlank() ? null : username.strip();
        // Passwords may start or end with spaces, only an empty one means none
        password = password == null || password.isEmpty() ? null : password;
        if (authMethod == AuthMethod.PASSWORD && username == null) {
            throw new IllegalArgumentException("The password login needs a username");
        }
        if (redirectPort < 0 || redirectPort > 65535) {
            throw new IllegalArgumentException(
                    "The redirect port must be between 0 and 65535, got " + redirectPort);
        }
    }

    /**
     * An environment with the password login.
     */
    public Environment(final String name, final URI apiUrl, final URI authUrl, final String realm,
            final String clientId, final String username, final String password) {
        this(name, apiUrl, authUrl, realm, clientId, AuthMethod.PASSWORD, username, password, 0);
    }

    /**
     * @return whether the password is known; only relevant for the password login
     */
    public boolean hasPassword() {
        return password != null;
    }

    public Environment withPassword(final String newPassword) {
        return new Environment(name, apiUrl, authUrl, realm, clientId, authMethod, username,
                newPassword, redirectPort);
    }

    public Environment withName(final String newName) {
        return new Environment(newName, apiUrl, authUrl, realm, clientId, authMethod, username,
                password, redirectPort);
    }

    /**
     * @return the Keycloak token endpoint of the realm
     */
    public URI tokenUrl() {
        return URI.create(realmUrl() + "/protocol/openid-connect/token");
    }

    /**
     * @return the Keycloak authorization endpoint of the realm, where the browser login starts
     */
    public URI authorizationUrl() {
        return URI.create(realmUrl() + "/protocol/openid-connect/auth");
    }

    /**
     * @param path
     *         the API path, starting with a slash
     * @return the absolute URL of the path on the API
     */
    public URI apiUrl(final String path) {
        return URI.create(withoutTrailingSlash(apiUrl) + path);
    }

    /**
     * @return the API URL and the login, e.g. {@code https://api.example.com as alice}
     */
    public String describe() {
        return switch (authMethod) {
            case PASSWORD -> "%s as %s".formatted(apiUrl, username);
            case BROWSER -> username == null ? "%s with browser login".formatted(apiUrl)
                    : "%s with browser login as %s".formatted(apiUrl, username);
        };
    }

    @Override
    public String toString() {
        return ("Environment[name=%s, apiUrl=%s, authUrl=%s, realm=%s, clientId=%s, "
                + "authMethod=%s, username=%s, redirectPort=%d]").formatted(name, apiUrl, authUrl,
                realm, clientId, authMethod.key(), username, redirectPort);
    }

    private String realmUrl() {
        return withoutTrailingSlash(authUrl) + "/realms/" + realm;
    }

    private static String requireText(final String value, final String what) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(what + " is missing");
        }
        return value.strip();
    }

    private static void requireHttpUrl(final URI url, final String what) {
        if (url == null || url.toString().isBlank()) {
            throw new IllegalArgumentException(what + " is missing");
        }
        if (!url.isAbsolute() || url.getHost() == null
                || !("http".equals(url.getScheme()) || "https".equals(url.getScheme()))) {
            throw new IllegalArgumentException(
                    "%s must be an http or https URL, e.g. https://example.com, got '%s'"
                            .formatted(what, url));
        }
    }

    private static String withoutTrailingSlash(final URI uri) {
        final String value = uri.toString();
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
