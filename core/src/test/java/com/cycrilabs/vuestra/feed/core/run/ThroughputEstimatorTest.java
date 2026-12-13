package com.cycrilabs.vuestra.feed.core.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Duration;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class ThroughputEstimatorTest {
    private long now;
    private final ThroughputEstimator estimator = new ThroughputEstimator(() -> now);
    private int completed;

    @Test
    void hasNoEstimateWhileWarmingUp() {
        assertThat(complete(100, Duration.ofSeconds(2), 1000)).isEmpty();

        // Past the warm-up, but too few requests completed to go by
        final ThroughputEstimator slow = new ThroughputEstimator(() -> now);
        now += Duration.ofSeconds(4).toNanos();
        assertThat(slow.estimate(ThroughputEstimator.MIN_COMPLETED - 1, 1000)).isEmpty();
    }

    @Test
    void estimatesFromASteadyThroughput() {
        final Progress.Estimate estimate =
                complete(100, Duration.ofSeconds(10), 1000).orElseThrow();

        assertThat(estimate.ratePerSecond()).isCloseTo(10, within(0.01));
        assertThat(estimate.remaining()).isCloseTo(Duration.ofSeconds(90), Duration.ofMillis(100));
    }

    @Test
    void followsAServerThatSlowsDown() {
        complete(3000, Duration.ofSeconds(30), 10_000);

        final Progress.Estimate estimate =
                complete(200, Duration.ofSeconds(20), 10_000).orElseThrow();

        // The overall average would be 64/s and promise 106 s
        assertThat(estimate.ratePerSecond()).isCloseTo(10, within(0.5));
        assertThat(estimate.remaining()).isCloseTo(Duration.ofSeconds(680), Duration.ofSeconds(35));
    }

    @Test
    void hasNoEstimateWhenComplete() {
        assertThat(complete(100, Duration.ofSeconds(10), 100)).isEmpty();
    }

    @Test
    void describesTheEstimate() {
        assertThat(new Progress.Estimate(85.4, Duration.ofSeconds(68)).describe())
                .isEqualTo("85/s, about 1m08s left");
        assertThat(new Progress.Estimate(2.46, Duration.ofMillis(41_600)).describe())
                .isEqualTo("2.5/s, about 42s left");
        assertThat(new Progress.Estimate(12, Duration.ofMinutes(62).plusSeconds(20)).describe())
                .isEqualTo("12/s, about 1h02m left");
        assertThat(new Progress.Estimate(500, Duration.ofMillis(200)).describe())
                .isEqualTo("500/s, about 1s left");
    }

    /**
     * Completes the requests evenly over the duration, asking for an estimate after each.
     *
     * @return the last estimate
     */
    private Optional<Progress.Estimate> complete(final int count, final Duration duration,
            final int total) {
        final long stepNanos = duration.toNanos() / count;
        Optional<Progress.Estimate> estimate = Optional.empty();
        for (int i = 0; i < count; i++) {
            now += stepNanos;
            completed++;
            estimate = estimator.estimate(completed, total);
        }
        return estimate;
    }
}
