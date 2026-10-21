package com.cycrilabs.vuestra.feed.core.http;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import com.cycrilabs.vuestra.feed.core.auth.TokenProvider;
import com.cycrilabs.vuestra.feed.core.config.Environment;

/**
 * Sends authenticated JSON requests to the Vuestra API.
 */
public final class ApiClient {
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);

    private final HttpClient httpClient;
    private final Environment environment;
    private final TokenProvider tokenProvider;

    public ApiClient(final HttpClient httpClient, final Environment environment,
            final TokenProvider tokenProvider) {
        this.httpClient = httpClient;
        this.environment = environment;
        this.tokenProvider = tokenProvider;
    }

    /**
     * Posts the JSON body to the path. A request rejected with 401 is retried once with a fresh
     * token, as the cached one may have been revoked or expired early.
     */
    public HttpResponse<String> post(final String path, final String json)
            throws IOException, InterruptedException {
        final HttpResponse<String> response = send(path, json);
        if (response.statusCode() == 401) {
            tokenProvider.invalidate();
            return send(path, json);
        }
        return response;
    }

    private HttpResponse<String> send(final String path, final String json)
            throws IOException, InterruptedException {
        final HttpRequest request = HttpRequest.newBuilder(environment.apiUrl(path))
                .timeout(REQUEST_TIMEOUT)
                .header("Authorization", "Bearer " + tokenProvider.accessToken())
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
