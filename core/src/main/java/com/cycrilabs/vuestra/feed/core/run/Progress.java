package com.cycrilabs.vuestra.feed.core.run;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

/**
 * Snapshot of a running feed.
 *
 * @param estimate
 *         the recent throughput and the time left, empty until there is enough to go by
 */
public record Progress(int total, int completed, int succeeded, int failed,
        Optional<Estimate> estimate) {
    /**
     * @param ratePerSecond
     *         the requests completed per second recently
     * @param remaining
     *         the time the remaining requests take at that rate
     */
    public record Estimate(double ratePerSecond, Duration remaining) {
        /**
         * @return e.g. {@code 85/s, about 1m08s left}
         */
        public String describe() {
            final String rate = ratePerSecond < 10
                    ? String.format(Locale.ROOT, "%.1f", ratePerSecond)
                    : String.valueOf(Math.round(ratePerSecond));
            return "%s/s, about %s left".formatted(rate, format(remaining));
        }

        private static String format(final Duration duration) {
            final long seconds = Math.max(1, Math.round(duration.toMillis() / 1000.0));
            if (seconds < 60) {
                return seconds + "s";
            }
            if (seconds < 3600) {
                return "%dm%02ds".formatted(seconds / 60, seconds % 60);
            }
            return "%dh%02dm".formatted(seconds / 3600, seconds % 3600 / 60);
        }
    }

    /**
     * A snapshot without an estimate, e.g. before the first request completed.
     */
    public Progress(final int total, final int completed, final int succeeded, final int failed) {
        this(total, completed, succeeded, failed, Optional.empty());
    }

    public double fraction() {
        return total == 0 ? 0 : (double) completed / total;
    }
}
