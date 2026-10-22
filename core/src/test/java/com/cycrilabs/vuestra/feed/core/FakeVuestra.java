package com.cycrilabs.vuestra.feed.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import com.cycrilabs.vuestra.feed.core.config.Environment;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * In-process stand-in for Keycloak and the Vuestra API.
 */
public final class FakeVuestra implements AutoCloseable {
    public static final String TOKEN_PATH = "/realms/eam/protocol/openid-connect/token";

    public record Received(String method, String path, String authorization, String body) {
    }

    public record Reply(int status, String body) {
    }

    private final HttpServer server;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final AtomicInteger tokensIssued = new AtomicInteger();
    private final List<Map<String, String>> loginForms = new CopyOnWriteArrayList<>();
    private final List<Received> requests = new CopyOnWriteArrayList<>();

    private volatile int loginStatus = 200;
    private volatile Function<Received, Reply> api = request -> new Reply(201, "{}");

    public FakeVuestra() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(executor);
        server.createContext(TOKEN_PATH, this::token);
        server.createContext("/", this::api);
        server.start();
    }

    public Environment environment() {
        return environment("alice");
    }

    public Environment environment(final String password) {
        final URI url = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        return new Environment("test", url, url, "eam", "eam-js", "alice@maildrop.cc", password);
    }

    public FakeVuestra loginStatus(final int status) {
        loginStatus = status;
        return this;
    }

    public FakeVuestra api(final Function<Received, Reply> handler) {
        api = handler;
        return this;
    }

    public int tokensIssued() {
        return tokensIssued.get();
    }

    public List<Map<String, String>> loginForms() {
        return loginForms;
    }

    public List<Received> requests() {
        return requests;
    }

    private void token(final HttpExchange exchange) throws IOException {
        loginForms.add(parseForm(read(exchange)));
        if (loginStatus != 200) {
            respond(exchange, loginStatus, "{\"error\":\"invalid_grant\"}");
            return;
        }
        final int token = tokensIssued.incrementAndGet();
        respond(exchange, 200,
                "{\"access_token\":\"token-%d\",\"expires_in\":300}".formatted(token));
    }

    private void api(final HttpExchange exchange) throws IOException {
        final Received received = new Received(exchange.getRequestMethod(),
                exchange.getRequestURI().getPath(),
                exchange.getRequestHeaders().getFirst("Authorization"), read(exchange));
        requests.add(received);
        final Reply reply = api.apply(received);
        respond(exchange, reply.status(), reply.body());
    }

    private static String read(final HttpExchange exchange) throws IOException {
        try (InputStream body = exchange.getRequestBody()) {
            return new String(body.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void respond(final HttpExchange exchange, final int status, final String body)
            throws IOException {
        final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static Map<String, String> parseForm(final String form) {
        final Map<String, String> values = new HashMap<>();
        for (final String pair : form.split("&")) {
            final String[] parts = pair.split("=", 2);
            values.put(URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                    parts.length > 1 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "");
        }
        return values;
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
