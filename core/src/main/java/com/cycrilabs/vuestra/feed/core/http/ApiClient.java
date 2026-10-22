package com.cycrilabs.vuestra.feed.core.http;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

import com.cycrilabs.vuestra.feed.core.auth.TokenProvider;
import com.cycrilabs.vuestra.feed.core.config.Environment;
import com.cycrilabs.vuestra.feed.core.scenario.FeedRequest;

/**
 * Sends authenticated requests to the Vuestra API. The login happens with the first request.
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
     * Sends the request; JSON is the default content type of a body. A request rejected with 401
     * is retried once with a fresh token, as the cached one may have been revoked or expired early.
     * The request's own {@code Authorization} header, if any, replaces the token.
     *
     * @throws IllegalArgumentException
     *         if the URL or a header is invalid
     */
    public HttpResponse<String> send(final FeedRequest request)
            throws IOException, InterruptedException {
        final HttpResponse<String> response = attempt(request);
        if (response.statusCode() == 401 && request.header("Authorization") == null) {
            tokenProvider.invalidate();
            return attempt(request);
        }
        return response;
    }

    /**
     * @return the absolute URL of an API path, or the URL itself if it is absolute
     */
    public URI resolve(final String url) {
        return url.startsWith("http://") || url.startsWith("https://") ? URI.create(url)
                : environment.apiUrl(url.startsWith("/") ? url : "/" + url);
    }

    private HttpResponse<String> attempt(final FeedRequest request)
            throws IOException, InterruptedException {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(resolve(request.url()))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .method(request.method(), request.body() == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(request.body()));
        if (request.header("Authorization") == null) {
            builder.header("Authorization", "Bearer " + tokenProvider.accessToken());
        }
        if (request.body() != null && request.header("Content-Type") == null) {
            builder.header("Content-Type", "application/json");
        }
        for (final Map.Entry<String, String> header : request.headers().entrySet()) {
            builder.setHeader(header.getKey(), header.getValue());
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
