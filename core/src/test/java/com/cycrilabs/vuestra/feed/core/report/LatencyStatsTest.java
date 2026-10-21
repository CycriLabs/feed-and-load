package com.cycrilabs.vuestra.feed.core.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class LatencyStatsTest {
    @Test
    void computesNearestRankPercentiles() {
        final List<Double> durations = IntStream.rangeClosed(1, 100)
                .mapToObj(Double::valueOf)
                .toList();

        final LatencyStats stats = LatencyStats.of(durations);

        assertThat(stats.minMillis()).isEqualTo(1);
        assertThat(stats.meanMillis()).isEqualTo(50.5);
        assertThat(stats.p50Millis()).isEqualTo(50);
        assertThat(stats.p95Millis()).isEqualTo(95);
        assertThat(stats.p99Millis()).isEqualTo(99);
        assertThat(stats.maxMillis()).isEqualTo(100);
    }

    @Test
    void isEmptyWithoutResponses() {
        assertThat(LatencyStats.of(List.of())).isEqualTo(LatencyStats.EMPTY);
    }
}
