package com.cycrilabs.vuestra.feed.core.run;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Optional;
import java.util.function.LongSupplier;

/**
 * Estimates the throughput of a run from the requests completed recently, and from it the time
 * the remaining requests take. The recent rather than the overall throughput follows a server
 * that slows down while the run goes on.
 * <p>
 * Not thread-safe; {@link RunRecorder} calls it while holding its lock.
 */
final class ThroughputEstimator {
    static final Duration WINDOW = Duration.ofSeconds(20);
    /**
     * Until then, the warm-up of connections and the JVM makes the throughput swing too much.
     */
    static final Duration WARM_UP = Duration.ofSeconds(3);
    static final int MIN_COMPLETED = 5;

    private static final long SAMPLE_INTERVAL_NANOS = Duration.ofMillis(500).toNanos();

    private record Sample(long nanos, int completed) {
    }

    private final LongSupplier nanoClock;
    private final long startNanos;
    private final ArrayDeque<Sample> samples = new ArrayDeque<>();

    /**
     * @param nanoClock
     *         e.g. {@code System::nanoTime}; the run starts when the estimator is created
     */
    ThroughputEstimator(final LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
        startNanos = nanoClock.getAsLong();
        samples.add(new Sample(startNanos, 0));
    }

    /**
     * @return the estimate, empty while the run is warming up, when it is complete or when no
     *         request completed within the window
     */
    Optional<Progress.Estimate> estimate(final int completed, final int total) {
        final long now = nanoClock.getAsLong();
        if (now - samples.getLast().nanos() >= SAMPLE_INTERVAL_NANOS) {
            samples.addLast(new Sample(now, completed));
        }
        dropSamplesBeforeWindow(now);

        if (completed >= total || completed < MIN_COMPLETED
                || now - startNanos < WARM_UP.toNanos()) {
            return Optional.empty();
        }
        final Sample oldest = samples.getFirst();
        final long spanNanos = now - oldest.nanos();
        final int done = completed - oldest.completed();
        if (spanNanos <= 0 || done <= 0) {
            return Optional.empty();
        }
        final double ratePerSecond = done * 1e9 / spanNanos;
        final Duration remaining =
                Duration.ofNanos((long) ((total - completed) / ratePerSecond * 1e9));
        return Optional.of(new Progress.Estimate(ratePerSecond, remaining));
    }

    /**
     * Keeps the last sample at or before the start of the window, so the rate spans all of it.
     */
    private void dropSamplesBeforeWindow(final long now) {
        final long windowStart = now - WINDOW.toNanos();
        while (samples.size() > 1) {
            final Sample first = samples.removeFirst();
            if (samples.getFirst().nanos() > windowStart) {
                samples.addFirst(first);
                return;
            }
        }
    }
}
