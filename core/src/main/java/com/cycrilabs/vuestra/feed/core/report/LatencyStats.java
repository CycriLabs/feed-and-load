package com.cycrilabs.vuestra.feed.core.report;

import java.util.List;

/**
 * Response times in milliseconds of the requests that got a response.
 */
public record LatencyStats(
        double minMillis,
        double meanMillis,
        double p50Millis,
        double p95Millis,
        double p99Millis,
        double maxMillis
) {
    public static final LatencyStats EMPTY = new LatencyStats(0, 0, 0, 0, 0, 0);

    public static LatencyStats of(final List<Double> durations) {
        if (durations.isEmpty()) {
            return EMPTY;
        }
        final double[] sorted = durations.stream().mapToDouble(Double::doubleValue).sorted()
                .toArray();
        final double mean = durations.stream().mapToDouble(Double::doubleValue).average()
                .orElse(0);
        return new LatencyStats(sorted[0], mean, percentile(sorted, 50), percentile(sorted, 95),
                percentile(sorted, 99), sorted[sorted.length - 1]);
    }

    /**
     * Nearest-rank percentile.
     */
    private static double percentile(final double[] sorted, final int percentile) {
        final int rank = (int) Math.ceil(percentile / 100.0 * sorted.length);
        return sorted[Math.max(0, rank - 1)];
    }
}
