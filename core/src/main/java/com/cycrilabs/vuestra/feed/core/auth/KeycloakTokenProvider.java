package com.cycrilabs.vuestra.feed.core.auth;

import java.io.IOException;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import com.cycrilabs.vuestra.feed.core.config.Environment;
import com.cycrilabs.vuestra.feed.core.http.Json;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Obtains access tokens from Keycloak with the resource owner password grant and caches them
 * until shortly before they expire.
 */
public final class KeycloakTokenProvider implements TokenProvider {
    private static final Duration EXPIRY_MARGIN = Duration.ofSeconds(30);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final int MAX_ERROR_LENGTH = 300;

    private final HttpClient httpClient;
    private final Environment environment;
    private final Clock clock;

    private String accessToken;
    private Instant refreshAt = Instant.MIN;

    public KeycloakTokenProvider(final HttpClient httpClient, final Environment environment) {
        this(httpClient, environment, Clock.systemUTC());
    }

    KeycloakTokenProvider(final HttpClient httpClient, final Environment environment,
            final Clock clock) {
        this.httpClient = httpClient;
        this.environment = environment;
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
        final Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "password");
        form.put("client_id", environment.clientId());
        form.put("username", environment.username());
        form.put("password", environment.password());

        final HttpRequest request = HttpRequest.newBuilder(environment.tokenUrl())
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(encode(form)))
                .build();

        final HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (final IOException e) {
            throw new AuthenticationException(
                    "Could not reach Keycloak at " + environment.tokenUrl(), e);
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuthenticationException("Interrupted while authenticating", e);
        }

        if (response.statusCode() != 200) {
            throw new AuthenticationException(
                    "Keycloak rejected the login of %s (HTTP %d): %s".formatted(
                            environment.username(), response.statusCode(),
                            abbreviate(response.body())));
        }

        final JsonNode body;
        try {
            body = Json.MAPPER.readTree(response.body());
        } catch (final IOException e) {
            throw new AuthenticationException("Keycloak returned an unreadable token response", e);
        }
        final String token = body.path("access_token").asText(null);
        if (token == null || token.isBlank()) {
            throw new AuthenticationException("Keycloak response contains no access token");
        }

        final Duration lifetime = Duration.ofSeconds(body.path("expires_in").asLong(60));
        accessToken = token;
        refreshAt = clock.instant().plus(lifetime).minus(EXPIRY_MARGIN);
    }

    private static String encode(final Map<String, String> form) {
        return form.entrySet().stream()
                .map(entry -> URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    private static String abbreviate(final String value) {
        return value.length() <= MAX_ERROR_LENGTH ? value
                : value.substring(0, MAX_ERROR_LENGTH) + "…";
    }
}
