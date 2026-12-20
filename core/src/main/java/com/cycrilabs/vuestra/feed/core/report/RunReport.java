package com.cycrilabs.vuestra.feed.core.report;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.cycrilabs.vuestra.feed.core.run.RequestResult;
import com.cycrilabs.vuestra.feed.core.run.RunRequest;

/**
 * Everything about a finished run, including every single request, so that reports can be built
 * from the JSON written by {@link ReportWriter}.
 *
 * @param requested
 *         the number of records, {@code 0} for a playbook
 * @param calls
 *         the reports of the scenarios called before the first record, in order
 */
public record RunReport(
        String scenario,
        String environment,
        String apiUrl,
        Map<String, String> parameters,
        String runTag,
        int requested,
        int concurrency,
        double ratePerSecond,
        Instant startedAt,
        Instant finishedAt,
        boolean cancelled,
        Summary summary,
        Map<String, Long> statusCounts,
        List<RequestResult> results,
        List<RunReport> calls
) {
    public static final String NO_RESPONSE = "no response";

    /**
     * @param throughputPerSecond
     *         completed requests per second of the run
     */
    public record Summary(
            int completed,
            int succeeded,
            int failed,
            double durationSeconds,
            double throughputPerSecond,
            LatencyStats latency
    ) {
    }

    public static RunReport of(final RunRequest request, final Map<String, String> parameters,
            final String runTag, final Instant startedAt, final Instant finishedAt,
            final boolean cancelled, final List<RequestResult> results,
            final List<RunReport> calls) {
        final int succeeded = (int) results.stream().filter(RequestResult::successful).count();
        final double durationSeconds = Duration.between(startedAt, finishedAt).toNanos() / 1e9;
        final Summary summary = new Summary(
                results.size(),
                succeeded,
                results.size() - succeeded,
                durationSeconds,
                durationSeconds > 0 ? results.size() / durationSeconds : 0,
                LatencyStats.of(results.stream()
                        .filter(RequestResult::responded)
                        .map(RequestResult::durationMillis)
                        .toList()));

        final Map<String, Long> statusCounts = results.stream()
                .map(result -> result.responded() ? String.valueOf(result.status()) : NO_RESPONSE)
                .collect(Collectors.groupingBy(Function.identity(), TreeMap::new,
                        Collectors.counting()));

        return new RunReport(request.scenario().id(), request.environment().name(),
                request.environment().apiUrl().toString(), Map.copyOf(parameters), runTag,
                request.count(), request.concurrency(), request.ratePerSecond(), startedAt,
                finishedAt, cancelled, summary, statusCounts, List.copyOf(results),
                List.copyOf(calls));
    }

    /**
     * @return whether the scenario is a playbook, which has no requests for records
     */
    public boolean playbook() {
        return requested == 0;
    }

    /**
     * @return the distinct error messages with how often they occurred, most frequent first
     */
    public List<Map.Entry<String, Long>> topErrors(final int limit) {
        return results.stream()
                .filter(result -> !result.successful())
                .collect(Collectors.groupingBy(RequestResult::error, Collectors.counting()))
                .entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(limit)
                .toList();
    }
}
