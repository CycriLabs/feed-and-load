package com.cycrilabs.vuestra.feed.core.scenario;

import java.util.List;
import java.util.Optional;

/**
 * The scenarios available at one point in time.
 *
 * @param scenarios
 *         ordered by id
 * @param problems
 *         the scenario files that could not be read
 */
public record Catalog(List<Scenario> scenarios, List<Problem> problems) {
    /**
     * A scenario file that could not be read, e.g. because of a typo in a placeholder.
     */
    public record Problem(String id, String origin, String message) {
    }

    public Catalog {
        scenarios = List.copyOf(scenarios);
        problems = List.copyOf(problems);
    }

    public Optional<Scenario> find(final String id) {
        return scenarios.stream().filter(scenario -> scenario.id().equals(id)).findFirst();
    }

    /**
     * @throws IllegalArgumentException
     *         if there is no such scenario or its file is invalid
     */
    public Scenario get(final String id) {
        return find(id).orElseThrow(() -> problems.stream()
                .filter(problem -> problem.id().equals(id))
                .findFirst()
                .map(problem -> new IllegalArgumentException(problem.message()))
                .orElseGet(() -> new IllegalArgumentException(
                        "Unknown scenario '%s', known scenarios: %s".formatted(id,
                                scenarios.stream().map(Scenario::id).toList()))));
    }
}
