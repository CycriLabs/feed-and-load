package com.cycrilabs.vuestra.feed.core.run;

import java.util.Map;
import java.util.Objects;

import com.cycrilabs.vuestra.feed.core.config.Environment;
import com.cycrilabs.vuestra.feed.core.scenario.Catalog;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;

/**
 * What to feed where.
 *
 * @param count
 *         number of records to create; {@code 0} for a playbook, which runs once, whatever is given
 * @param concurrency
 *         maximum number of requests in flight, also in the calls of the scenario
 * @param ratePerSecond
 *         maximum number of requests started per second, {@code 0} for no limit; also in the calls
 * @param parameters
 *         scenario parameters, validated when the run starts
 * @param catalog
 *         the scenarios the scenario can call
 */
public record RunRequest(
        Environment environment,
        Scenario scenario,
        int count,
        int concurrency,
        double ratePerSecond,
        Map<String, String> parameters,
        Catalog catalog
) {
    public RunRequest {
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(scenario, "scenario");
        Objects.requireNonNull(catalog, "catalog");
        if (scenario.isPlaybook()) {
            count = 0;
        } else if (count < 1) {
            throw new IllegalArgumentException("count must be at least 1, got " + count);
        }
        if (concurrency < 1) {
            throw new IllegalArgumentException(
                    "concurrency must be at least 1, got " + concurrency);
        }
        if (ratePerSecond < 0 || Double.isNaN(ratePerSecond)) {
            throw new IllegalArgumentException(
                    "rate must not be negative, got " + ratePerSecond);
        }
        parameters = Map.copyOf(parameters);
    }
}
