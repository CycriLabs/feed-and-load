package com.cycrilabs.vuestra.feed.core.scenario;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * The scenarios available at one point in time.
 *
 * @param scenarios
 *         ordered by group, the ungrouped ones last, and id
 * @param groups
 *         the group of each scenario by id, see {@link ScenarioRepository}
 * @param problems
 *         the scenario files that could not be read, ordered like the scenarios
 */
public record Catalog(List<Scenario> scenarios, Map<String, String> groups,
        List<Problem> problems) {
    /**
     * A scenario file that could not be read, e.g. because of a typo in a placeholder.
     */
    public record Problem(String id, String group, String origin, String message) {
    }

    public Catalog {
        groups = Map.copyOf(groups);
        final Map<String, String> groupById = groups;
        scenarios = scenarios.stream()
                .sorted(order(scenario -> groupById.getOrDefault(scenario.id(),
                        ScenarioRepository.UNGROUPED), Scenario::id))
                .toList();
        problems = problems.stream()
                .sorted(order(Problem::group, Problem::id).thenComparing(Problem::origin))
                .toList();
    }

    /**
     * @return the group of the scenario, {@link ScenarioRepository#UNGROUPED} if it has none
     */
    public String group(final Scenario scenario) {
        return groups.getOrDefault(scenario.id(), ScenarioRepository.UNGROUPED);
    }

    /**
     * @return whether a scenario or an invalid file is in a group
     */
    public boolean hasGroups() {
        return Stream.concat(groups.values().stream(), problems.stream().map(Problem::group))
                .anyMatch(group -> !group.equals(ScenarioRepository.UNGROUPED));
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
                                scenarios.stream().map(Scenario::id).sorted().toList()))));
    }

    /**
     * Orders by group, the ungrouped last, then by id.
     */
    private static <T> Comparator<T> order(final Function<T, String> group,
            final Function<T, String> id) {
        return Comparator.<T, Boolean>comparing(
                        item -> group.apply(item).equals(ScenarioRepository.UNGROUPED))
                .thenComparing(group)
                .thenComparing(id);
    }
}
