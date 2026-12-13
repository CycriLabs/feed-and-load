package com.cycrilabs.vuestra.feed.core.run;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

import com.cycrilabs.vuestra.feed.core.auth.KeycloakTokenProvider;
import com.cycrilabs.vuestra.feed.core.auth.TokenProvider;
import com.cycrilabs.vuestra.feed.core.http.ApiClient;
import com.cycrilabs.vuestra.feed.core.report.RunReport;
import com.cycrilabs.vuestra.feed.core.scenario.FeedRequest;

/**
 * Feeds the records of a scenario into an environment.
 * <p>
 * After the login and the setup requests of the scenario, a single dispatcher thread generates the
 * requests in order and paces them to the requested rate; each request is then sent on its own
 * virtual thread, at most {@code concurrency} at once.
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
     *         if the scenario parameters are invalid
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
     *         if the scenario parameters are invalid
     */
    public RunHandle start(final RunRequest request, final TokenProvider tokenProvider,
            final RunListener listener) {
        final Map<String, String> parameters =
                request.scenario().resolveParameters(request.parameters());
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
        final ScenarioSession session =
                ScenarioSession.open(request.scenario(), parameters, apiClient);

        final RunRecorder recorder = new RunRecorder(request.count(), listener);
        final Semaphore permits = new Semaphore(request.concurrency());
        final long intervalNanos = request.ratePerSecond() > 0
                ? (long) (1_000_000_000L / request.ratePerSecond()) : 0;

        final Instant startedAt = Instant.now();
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
                            recorder.record(send(apiClient, sequence, feedRequest));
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

        return RunReport.of(request, parameters, session.runTag(), startedAt, Instant.now(),
                interrupted || handle.isCancelled(), recorder.results());
    }

    private static RequestResult send(final ApiClient apiClient, final long sequence,
            final FeedRequest request) {
        final Instant startedAt = Instant.now();
        final long startNanos = System.nanoTime();
        try {
            final HttpResponse<String> response = apiClient.send(request);
            final int status = response.statusCode();
            final String error = status >= 200 && status < 300 ? null
                    : abbreviate(response.body().isBlank() ? "HTTP " + status : response.body());
            return new RequestResult(sequence, startedAt, status, millisSince(startNanos), error);
        } catch (final IOException | RuntimeException e) {
            return new RequestResult(sequence, startedAt, RequestResult.NO_RESPONSE,
                    millisSince(startNanos), abbreviate(describe(e)));
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            return new RequestResult(sequence, startedAt, RequestResult.NO_RESPONSE,
                    millisSince(startNanos), "Interrupted");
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
