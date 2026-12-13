package com.cycrilabs.vuestra.feed.core.auth;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.cycrilabs.vuestra.feed.core.config.Environment;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Obtains access tokens with the authorization code grant and PKCE (RFC 7636): the user logs in
 * with the browser, Keycloak redirects to a local port of this tool (RFC 8252), which exchanges the
 * code for the tokens. The tokens are renewed with the refresh token; only when that no longer
 * works, e.g. after the Keycloak session ended, the browser is opened again.
 * <p>
 * The client needs {@code http://localhost/*} as a valid redirect URI, which Keycloak accepts for
 * any port, or {@code http://localhost:<port>/*} with the environment's fixed redirect port.
 */
public final class BrowserLoginTokenProvider implements TokenProvider {
    /**
     * Opens the login page, e.g. in the system browser.
     */
    @FunctionalInterface
    public interface Browser {
        /**
         * Called on the thread that needs the token; must not wait for the login.
         */
        void open(URI loginUrl);
    }

    public static final Duration LOGIN_TIMEOUT = Duration.ofMinutes(3);
    static final String CALLBACK_PATH = "/feed-and-load/callback";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final Environment environment;
    private final Browser browser;
    private final TokenEndpoint endpoint;
    private final Clock clock;
    private final Duration loginTimeout;

    private String accessToken;
    private Instant refreshAt = Instant.MIN;
    private String refreshToken;
    private Instant refreshTokenExpiresAt = Instant.MIN;

    public BrowserLoginTokenProvider(final HttpClient httpClient, final Environment environment,
            final Browser browser) {
        this(httpClient, environment, browser, Clock.systemUTC(), LOGIN_TIMEOUT);
    }

    BrowserLoginTokenProvider(final HttpClient httpClient, final Environment environment,
            final Browser browser, final Clock clock, final Duration loginTimeout) {
        this.environment = environment;
        this.browser = browser;
        this.endpoint = new TokenEndpoint(httpClient, environment, clock);
        this.clock = clock;
        this.loginTimeout = loginTimeout;
    }

    @Override
    public synchronized String accessToken() {
        final Instant now = clock.instant();
        if (accessToken != null && now.isBefore(refreshAt)) {
            return accessToken;
        }
        if (refreshToken != null && now.isBefore(refreshTokenExpiresAt)) {
            try {
                return use(endpoint.request(refreshForm(), "the token refresh"));
            } catch (final AuthenticationException e) {
                if (!e.isRejected()) {
                    throw e;
                }
                // The Keycloak session ended, e.g. it was idle for too long: log in again
                refreshToken = null;
            }
        }
        return use(login());
    }

    @Override
    public synchronized void invalidate() {
        // The refresh token may still work
        accessToken = null;
    }

    private String use(final TokenEndpoint.Tokens tokens) {
        accessToken = tokens.accessToken();
        refreshAt = tokens.refreshAt();
        // Keycloak may keep the refresh token when it does not rotate them
        if (tokens.refreshToken() != null) {
            refreshToken = tokens.refreshToken();
            refreshTokenExpiresAt = tokens.refreshTokenExpiresAt();
        }
        return accessToken;
    }

    private Map<String, String> refreshForm() {
        final Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "refresh_token");
        form.put("client_id", environment.clientId());
        form.put("refresh_token", refreshToken);
        return form;
    }

    private TokenEndpoint.Tokens login() {
        final String verifier = randomToken(32);
        final String state = randomToken(16);
        final CompletableFuture<String> code = new CompletableFuture<>();
        try (Callback callback = Callback.listen(environment.redirectPort(), state, code)) {
            browser.open(loginUrl(callback.redirectUri(), state, challenge(verifier)));
            final String authorizationCode = await(code);

            final Map<String, String> form = new LinkedHashMap<>();
            form.put("grant_type", "authorization_code");
            form.put("client_id", environment.clientId());
            form.put("code", authorizationCode);
            form.put("redirect_uri", callback.redirectUri().toString());
            form.put("code_verifier", verifier);
            return endpoint.request(form, "the browser login");
        }
    }

    private String await(final CompletableFuture<String> code) {
        try {
            return code.get(loginTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (final TimeoutException e) {
            throw new AuthenticationException("No login in the browser within %d seconds".formatted(
                    loginTimeout.toSeconds()), e);
        } catch (final ExecutionException e) {
            throw e.getCause() instanceof final AuthenticationException cause ? cause
                    : new AuthenticationException(e.getCause().getMessage(), e.getCause());
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuthenticationException("Interrupted while waiting for the browser login",
                    e);
        }
    }

    private URI loginUrl(final URI redirectUri, final String state, final String challenge) {
        final Map<String, String> query = new LinkedHashMap<>();
        query.put("response_type", "code");
        query.put("client_id", environment.clientId());
        query.put("redirect_uri", redirectUri.toString());
        query.put("scope", "openid");
        query.put("state", state);
        query.put("code_challenge", challenge);
        query.put("code_challenge_method", "S256");
        if (environment.username() != null) {
            query.put("login_hint", environment.username());
        }
        return URI.create(environment.authorizationUrl() + "?" + TokenEndpoint.encode(query));
    }

    static String challenge(final String verifier) {
        try {
            final byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (final NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static String randomToken(final int bytes) {
        final byte[] random = new byte[bytes];
        RANDOM.nextBytes(random);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }

    /**
     * Receives the redirect of the browser on the loopback interfaces, IPv4 and, if available,
     * IPv6, as browsers may resolve {@code localhost} to either.
     */
    private static final class Callback implements AutoCloseable {
        private final List<HttpServer> servers;
        private final URI redirectUri;

        private Callback(final List<HttpServer> servers, final int port) {
            this.servers = servers;
            this.redirectUri = URI.create("http://localhost:%d%s".formatted(port, CALLBACK_PATH));
        }

        static Callback listen(final int port, final String state,
                final CompletableFuture<String> code) {
            final List<HttpServer> servers = new ArrayList<>();
            final HttpServer ipv4;
            try {
                ipv4 = HttpServer.create(
                        new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0);
            } catch (final IOException e) {
                throw new AuthenticationException(
                        "Cannot receive the login on port %d: %s".formatted(port, e.getMessage()),
                        e);
            }
            servers.add(ipv4);
            final int boundPort = ipv4.getAddress().getPort();
            try {
                servers.add(HttpServer.create(
                        new InetSocketAddress(InetAddress.getByName("::1"), boundPort), 0));
            } catch (final IOException e) {
                // No IPv6, or the port is taken there: browsers fall back to IPv4
            }
            for (final HttpServer server : servers) {
                server.createContext(CALLBACK_PATH, exchange -> receive(exchange, state, code));
                server.start();
            }
            return new Callback(servers, boundPort);
        }

        URI redirectUri() {
            return redirectUri;
        }

        private static void receive(final HttpExchange exchange, final String state,
                final CompletableFuture<String> code) throws IOException {
            final Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
            if (!state.equals(query.get("state"))) {
                // Not the login this tool started, e.g. an old browser tab: keep waiting
                respond(exchange, 400, "Unknown login",
                        "This login was not started by feed-and-load, or it has already ended. "
                                + "Start it again from feed-and-load.");
                return;
            }
            final String error = query.get("error");
            if (error != null) {
                final String description = query.getOrDefault("error_description", error);
                // Answered first: the waiting thread stops the server once the login completes
                respond(exchange, 400, "Login failed", description);
                code.completeExceptionally(new AuthenticationException(
                        "Keycloak refused the browser login: " + description, true));
                return;
            }
            final String authorizationCode = query.get("code");
            if (authorizationCode == null || authorizationCode.isBlank()) {
                respond(exchange, 400, "Login failed", "Keycloak sent no code.");
                return;
            }
            respond(exchange, 200, "Logged in",
                    "You are logged in to feed-and-load. You can close this tab.");
            code.complete(authorizationCode);
        }

        private static Map<String, String> parseQuery(final String query) {
            final Map<String, String> values = new HashMap<>();
            if (query == null || query.isEmpty()) {
                return values;
            }
            for (final String pair : query.split("&")) {
                final String[] parts = pair.split("=", 2);
                values.putIfAbsent(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                        parts.length > 1 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8)
                                : "");
            }
            return values;
        }

        private static void respond(final HttpExchange exchange, final int status,
                final String title, final String message) throws IOException {
            final byte[] page = """
                    <!DOCTYPE html>
                    <html lang="en"><head><meta charset="utf-8"><title>%1$s</title></head>
                    <body style="font-family: sans-serif; margin: 3em">
                    <h1>%1$s</h1><p>%2$s</p></body></html>
                    """.formatted(escapeHtml(title), escapeHtml(message))
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(status, page.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(page);
            }
        }

        private static String escapeHtml(final String text) {
            return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                    .replace("\"", "&quot;");
        }

        @Override
        public void close() {
            servers.forEach(server -> server.stop(0));
        }
    }
}
