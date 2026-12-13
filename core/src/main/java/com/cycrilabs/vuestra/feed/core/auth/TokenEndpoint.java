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
import java.util.Map;
import java.util.stream.Collectors;

import com.cycrilabs.vuestra.feed.core.config.Environment;
import com.cycrilabs.vuestra.feed.core.http.Json;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * The Keycloak token endpoint of an environment.
 */
final class TokenEndpoint {
    /**
     * Tokens are renewed this long before they expire.
     */
    static final Duration EXPIRY_MARGIN = Duration.ofSeconds(30);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final int MAX_ERROR_LENGTH = 300;

    /**
     * @param refreshAt
     *         when to get a new access token
     * @param refreshToken
     *         the refresh token, {@code null} if Keycloak returned none
     * @param refreshTokenExpiresAt
     *         when the refresh token can no longer be used
     */
    record Tokens(String accessToken, Instant refreshAt, String refreshToken,
            Instant refreshTokenExpiresAt) {
    }

    private final HttpClient httpClient;
    private final Environment environment;
    private final Clock clock;

    TokenEndpoint(final HttpClient httpClient, final Environment environment, final Clock clock) {
        this.httpClient = httpClient;
        this.environment = environment;
        this.clock = clock;
    }

    /**
     * Posts the form to the token endpoint.
     *
     * @param what
     *         what is posted, for error messages, e.g. {@code the login of alice}
     * @throws AuthenticationException
     *         if Keycloak cannot be reached or does not issue a token
     */
    Tokens request(final Map<String, String> form, final String what) {
        final HttpRequest request = HttpRequest.newBuilder(environment.tokenUrl())
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(encode(form)))
                .build();

        final Instant sentAt = clock.instant();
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
            // 4xx: the credentials, code or refresh token are not accepted
            throw new AuthenticationException("Keycloak rejected %s (HTTP %d): %s".formatted(what,
                    response.statusCode(), abbreviate(response.body())),
                    response.statusCode() >= 400 && response.statusCode() < 500);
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
        final String refreshToken = body.path("refresh_token").asText(null);
        // 0 for offline tokens, which do not expire with the session
        final long refreshLifetime = body.path("refresh_expires_in").asLong(0);
        return new Tokens(token, sentAt.plus(lifetime).minus(EXPIRY_MARGIN),
                refreshToken == null || refreshToken.isBlank() ? null : refreshToken,
                refreshLifetime > 0
                        ? sentAt.plusSeconds(refreshLifetime).minus(EXPIRY_MARGIN)
                        : Instant.MAX);
    }

    static String encode(final Map<String, String> form) {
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
