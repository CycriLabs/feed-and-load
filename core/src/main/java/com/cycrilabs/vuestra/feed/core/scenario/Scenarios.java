package com.cycrilabs.vuestra.feed.core.scenario;

import java.util.List;
import java.util.Optional;

import com.cycrilabs.vuestra.feed.core.scenario.persons.PersonsScenario;
import com.cycrilabs.vuestra.feed.core.scenario.projects.ProjectsScenario;
import com.cycrilabs.vuestra.feed.core.scenario.transactions.TransactionsScenario;

/**
 * The scenarios available to the CLI and the GUI.
 */
public final class Scenarios {
    private static final List<Scenario> ALL = List.of(
            new PersonsScenario(),
            new ProjectsScenario(),
            new TransactionsScenario()
    );

    private Scenarios() {
    }

    public static List<Scenario> all() {
        return ALL;
    }

    public static Optional<Scenario> find(final String id) {
        return ALL.stream().filter(scenario -> scenario.id().equals(id)).findFirst();
    }

    public static Scenario get(final String id) {
        return find(id).orElseThrow(() -> new IllegalArgumentException(
                "Unknown scenario '%s', known scenarios: %s".formatted(id,
                        ALL.stream().map(Scenario::id).toList())));
    }
}
