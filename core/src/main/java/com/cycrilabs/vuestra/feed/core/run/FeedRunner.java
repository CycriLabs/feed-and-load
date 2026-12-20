package com.cycrilabs.vuestra.feed.core.run;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

import com.cycrilabs.vuestra.feed.core.auth.KeycloakTokenProvider;
import com.cycrilabs.vuestra.feed.core.auth.TokenProvider;
import com.cycrilabs.vuestra.feed.core.http.ApiClient;
import com.cycrilabs.vuestra.feed.core.http.Json;
import com.cycrilabs.vuestra.feed.core.report.RunReport;
import com.cycrilabs.vuestra.feed.core.scenario.FeedRequest;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioCall;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.TextNode;

/**
 * Feeds the records of a scenario into an environment.
 * <p>
 * After the login, the setup requests and the calls of the scenario, a single dispatcher thread
 * generates the requests in order and paces them to the requested rate; each request is then sent
 * on its own virtual thread, at most {@code concurrency} at once. A called scenario runs the same
 * way, with the same login, concurrency and rate, before the next setup request or call.
 */
public final class FeedRunner {
    private static final int MAX_ERROR_LENGTH = 500;

    private final HttpClient httpClient;

    public FeedRunner() {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
    }

    public FeedRunner(final HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    /**
     * Starts the run in the background, logging in with the password of the environment.
     *
     * @throws IllegalArgumentException
     *         if the scenario parameters or calls are invalid
     */
    public RunHandle start(final RunRequest request, final RunListener listener) {
        return start(request, new KeycloakTokenProvider(httpClient, request.environment()),
                listener);
    }

    /**
     * Starts the run in the background.
     *
     * @param tokenProvider
     *         the login to the request's environment; it may be shared with other runs
     * @throws IllegalArgumentException
     *         if the scenario parameters or calls are invalid
     */
    public RunHandle start(final RunRequest request, final TokenProvider tokenProvider,
            final RunListener listener) {
        final Map<String, String> parameters =
                request.scenario().resolveParameters(request.parameters());
        request.catalog().check(request.scenario());
        final RunHandle handle = new RunHandle();
        Thread.ofVirtual().name("feed-" + request.scenario().id()).start(() -> {
            try {
                handle.completion().complete(
                        execute(request, parameters, tokenProvider, listener, handle));
            } catch (final Throwable e) {
                handle.completion().completeExceptionally(e);
            }
        });
        return handle;
    }

    private RunReport execute(final RunRequest request, final Map<String, String> parameters,
            final TokenProvider tokenProvider, final RunListener listener, final RunHandle handle)
            throws IOException, InterruptedException {
        // Fail before the first request if the login does not work
        tokenProvider.accessToken();
        final ApiClient apiClient =
                new ApiClient(httpClient, request.environment(), tokenProvider);
        return run(request, parameters, apiClient, listener, handle, false).report();
    }

    /**
     * @param responses
     *         the JSON responses of the records in their order, if they were kept
     * @param value
     *         the value of the last setup request or call of a playbook
     */
    private record Outcome(RunReport report, List<JsonNode> responses, Object value) {
    }

    private Outcome run(final RunRequest request, final Map<String, String> parameters,
            final ApiClient apiClient, final RunListener listener, final RunHandle handle,
            final boolean keepResponses) throws IOException, InterruptedException {
        final List<RunReport> calls = new ArrayList<>();
        final Instant openedAt = Instant.now();
        final ScenarioSession session = ScenarioSession.open(request.scenario(), parameters,
                apiClient, (call, arguments) -> call(request, call, arguments, apiClient,
                        listener, handle, calls));

        final RunRecorder recorder = new RunRecorder(request.count(), listener);
        final Map<Long, String> responses = keepResponses ? new ConcurrentHashMap<>() : null;
        final Semaphore permits = new Semaphore(request.concurrency());
        final long intervalNanos = request.ratePerSecond() > 0
                ? (long) (1_000_000_000L / request.ratePerSecond()) : 0;

        // The duration of a playbook is that of its calls, of records only that of the records
        final Instant startedAt = request.scenario().isPlaybook() ? openedAt : Instant.now();
        final long startNanos = System.nanoTime();
        boolean interrupted = false;
        handle.dispatching(Thread.currentThread());
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                for (int i = 0; i < request.count() && !handle.isCancelled(); i++) {
                    pace(startNanos + i * intervalNanos);
                    permits.acquire();

                    final long sequence = i;
                    final FeedRequest feedRequest;
                    try {
                        feedRequest = session.next(sequence);
                    } catch (final RuntimeException e) {
                        permits.release();
                        recorder.record(new RequestResult(sequence, Instant.now(),
                                RequestResult.NO_RESPONSE, 0,
                                "Could not create the request: " + e.getMessage()));
                        continue;
                    }

                    executor.execute(() -> {
                        try {
                            final Sent sent = send(apiClient, sequence, feedRequest);
                            if (responses != null && sent.body() != null) {
                                responses.put(sequence, sent.body());
                            }
                            recorder.record(sent.result());
                        } finally {
                            permits.release();
                        }
                    });
                }
            } catch (final InterruptedException e) {
                interrupted = true;
            } finally {
                handle.dispatched();
            }
        }

        final RunReport report = RunReport.of(request, parameters, session.runTag(), startedAt,
                Instant.now(), interrupted || handle.isCancelled(), recorder.results(), calls);
        return new Outcome(report,
                responses == null ? List.of() : parse(responses, request.count()),
                session.lastValue());
    }

    /**
     * Runs a called scenario.
     *
     * @return the response of its record, the array of the responses of its records if a count
     * is given, or the value of a playbook
     * @throws IllegalStateException
     *         if the scenario cannot run, was cancelled or a request of it failed
     */
    private Object call(final RunRequest caller, final ScenarioCall call,
            final Map<String, String> arguments, final ApiClient apiClient,
            final RunListener listener, final RunHandle handle, final List<RunReport> calls)
            throws IOException, InterruptedException {
        final String what = "The call of '%s' in line %d".formatted(call.scenario(), call.line());
        final RunRequest request;
        final Map<String, String> parameters;
        try {
            final Scenario called = caller.catalog().get(call.scenario());
            request = new RunRequest(caller.environment(), called, call.records(),
                    caller.concurrency(), caller.ratePerSecond(), arguments, caller.catalog());
            parameters = called.resolveParameters(arguments);
        } catch (final IllegalArgumentException e) {
            throw new IllegalStateException("%s cannot start: %s".formatted(what, e.getMessage()),
                    e);
        }
        if (handle.isCancelled()) {
            throw new IllegalStateException(what + " was cancelled");
        }

        listener.onCallStarted(request);
        final Outcome outcome;
        try {
            outcome = run(request, parameters, apiClient, callsOnly(listener), handle, true);
        } catch (final IllegalStateException e) {
            throw new IllegalStateException("%s failed: %s".formatted(what, e.getMessage()), e);
        }
        final RunReport report = outcome.report();
        calls.add(report);
        listener.onCallFinished(report);

        if (report.cancelled()) {
            throw new IllegalStateException(what + " was cancelled");
        }
        if (report.summary().failed() > 0) {
            throw new IllegalStateException("%s failed: %d of %d records failed, e.g. %s".formatted(
                    what, report.summary().failed(), report.requested(),
                    report.topErrors(1).getFirst().getKey()));
        }
        if (request.scenario().isPlaybook()) {
            return outcome.value();
        }
        if (call.count().isEmpty()) {
            return outcome.responses().getFirst();
        }
        final ArrayNode array = Json.MAPPER.createArrayNode();
        outcome.responses().forEach(array::add);
        return array;
    }

    /**
     * @return a listener of the calls of a called scenario, not of its records
     */
    private static RunListener callsOnly(final RunListener listener) {
        return new RunListener() {
            @Override
            public void onResult(final RequestResult result, final Progress progress) {
                // The progress is that of the calling scenario's records
            }

            @Override
            public void onCallStarted(final RunRequest call) {
                listener.onCallStarted(call);
            }

            @Override
            public void onCallFinished(final RunReport report) {
                listener.onCallFinished(report);
            }
        };
    }

    /**
     * @return the responses as JSON, in the order of the records; an empty or non-JSON body is
     * {@code null} or text
     */
    private static List<JsonNode> parse(final Map<Long, String> bodies, final int count) {
        final List<JsonNode> nodes = new ArrayList<>(count);
        for (long sequence = 0; sequence < count; sequence++) {
            final String body = bodies.get(sequence);
            if (body == null || body.isBlank()) {
                nodes.add(NullNode.getInstance());
                continue;
            }
            try {
                nodes.add(Json.MAPPER.readTree(body));
            } catch (final JsonProcessingException e) {
                nodes.add(TextNode.valueOf(body));
            }
        }
        return nodes;
    }

    /**
     * @param body
     *         of a successful response, {@code null} otherwise
     */
    private record Sent(RequestResult result, String body) {
    }

    private static Sent send(final ApiClient apiClient, final long sequence,
            final FeedRequest request) {
        final Instant startedAt = Instant.now();
        final long startNanos = System.nanoTime();
        try {
            final HttpResponse<String> response = apiClient.send(request);
            final int status = response.statusCode();
            final boolean successful = status >= 200 && status < 300;
            final String error = successful ? null
                    : abbreviate(response.body().isBlank() ? "HTTP " + status : response.body());
            return new Sent(new RequestResult(sequence, startedAt, status,
                    millisSince(startNanos), error), successful ? response.body() : null);
        } catch (final IOException | RuntimeException e) {
            return new Sent(new RequestResult(sequence, startedAt, RequestResult.NO_RESPONSE,
                    millisSince(startNanos), abbreviate(describe(e))), null);
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Sent(new RequestResult(sequence, startedAt, RequestResult.NO_RESPONSE,
                    millisSince(startNanos), "Interrupted"), null);
        }
    }

    private static void pace(final long targetNanos) throws InterruptedException {
        final long waitNanos = targetNanos - System.nanoTime();
        if (waitNanos > 0) {
            Thread.sleep(Duration.ofNanos(waitNanos));
        }
    }

    private static double millisSince(final long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000.0;
    }

    private static String describe(final Exception e) {
        // HttpClient exceptions often have no message, e.g. HttpConnectTimeoutException
        return e.getMessage() == null ? e.getClass().getSimpleName()
                : e.getClass().getSimpleName() + ": " + e.getMessage();
    }

    private static String abbreviate(final String value) {
        return value.length() <= MAX_ERROR_LENGTH ? value
                : value.substring(0, MAX_ERROR_LENGTH) + "…";
    }
}
