package com.cycrilabs.vuestra.feed.core.config;

import java.net.URI;
import java.util.Objects;

/**
 * A Vuestra installation to feed data into, together with the Keycloak user to authenticate as.
 */
public record Environment(
        String name,
        URI apiUrl,
        URI authUrl,
        String realm,
        String clientId,
        String username,
        String password
) {
    public Environment {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(apiUrl, "apiUrl");
        Objects.requireNonNull(authUrl, "authUrl");
        Objects.requireNonNull(realm, "realm");
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(password, "password");
    }

    /**
     * @return the Keycloak token endpoint of the realm
     */
    public URI tokenUrl() {
        return URI.create(withoutTrailingSlash(authUrl) + "/realms/" + realm
                + "/protocol/openid-connect/token");
    }

    /**
     * @param path
     *         the API path, starting with a slash
     * @return the absolute URL of the path on the API
     */
    public URI apiUrl(final String path) {
        return URI.create(withoutTrailingSlash(apiUrl) + path);
    }

    @Override
    public String toString() {
        return "Environment[name=%s, apiUrl=%s, authUrl=%s, realm=%s, clientId=%s, username=%s]"
                .formatted(name, apiUrl, authUrl, realm, clientId, username);
    }

    private static String withoutTrailingSlash(final URI uri) {
        final String value = uri.toString();
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
