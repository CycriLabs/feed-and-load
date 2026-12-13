package com.cycrilabs.vuestra.feed.core.auth;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import com.cycrilabs.vuestra.feed.core.config.Environment;

/**
 * Obtains access tokens from Keycloak with the resource owner password grant and caches them
 * until shortly before they expire.
 */
public final class KeycloakTokenProvider implements TokenProvider {
    private final Environment environment;
    private final TokenEndpoint endpoint;
    private final Clock clock;

    private String accessToken;
    private Instant refreshAt = Instant.MIN;

    /**
     * @param environment
     *         the environment with its password, see {@link Environment#withPassword}
     */
    public KeycloakTokenProvider(final HttpClient httpClient, final Environment environment) {
        this(httpClient, environment, Clock.systemUTC());
    }

    KeycloakTokenProvider(final HttpClient httpClient, final Environment environment,
            final Clock clock) {
        this.environment = environment;
        this.endpoint = new TokenEndpoint(httpClient, environment, clock);
        this.clock = clock;
    }

    @Override
    public synchronized String accessToken() {
        if (accessToken == null || !clock.instant().isBefore(refreshAt)) {
            fetchToken();
        }
        return accessToken;
    }

    @Override
    public synchronized void invalidate() {
        accessToken = null;
    }

    private void fetchToken() {
        if (!environment.hasPassword()) {
            throw new AuthenticationException(
                    "No password for %s in environment '%s'".formatted(environment.username(),
                            environment.name()));
        }
        final Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "password");
        form.put("client_id", environment.clientId());
        form.put("username", environment.username());
        form.put("password", environment.password());

        final TokenEndpoint.Tokens tokens =
                endpoint.request(form, "the login of " + environment.username());
        accessToken = tokens.accessToken();
        refreshAt = tokens.refreshAt();
    }
}
