package com.cycrilabs.vuestra.feed.core.scenario;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Generates the requests that create one kind of data.
 */
public interface Scenario {
    /**
     * @return the short name used on the command line, e.g. {@code persons}
     */
    String id();

    String description();

    default List<ScenarioParameter> parameters() {
        return List.of();
    }

    /**
     * Creates the request for the next record. Called sequentially from a single thread, so
     * implementations may use the context's faker without synchronization.
     */
    FeedRequest next(ScenarioContext context);

    /**
     * Validates the given parameters against {@link #parameters()} and fills in defaults.
     *
     * @throws IllegalArgumentException
     *         if a parameter is unknown, a required one is missing or a value is invalid
     */
    default Map<String, String> resolveParameters(final Map<String, String> given) {
        final Set<String> known = parameters().stream()
                .map(ScenarioParameter::name)
                .collect(Collectors.toSet());
        for (final String name : given.keySet()) {
            if (!known.contains(name)) {
                throw new IllegalArgumentException(
                        "Unknown parameter '%s' for scenario '%s', known parameters: %s".formatted(
                                name, id(), known.stream().sorted().toList()));
            }
        }

        final Map<String, String> resolved = new LinkedHashMap<>();
        for (final ScenarioParameter parameter : parameters()) {
            final String value = given.get(parameter.name());
            if (value != null && !value.isBlank()) {
                parameter.validate(value.strip());
                resolved.put(parameter.name(), value.strip());
            } else if (parameter.defaultValue() != null) {
                resolved.put(parameter.name(), parameter.defaultValue());
            } else if (parameter.required()) {
                throw new IllegalArgumentException(
                        "Scenario '%s' requires the parameter '%s' (%s)".formatted(id(),
                                parameter.name(), parameter.description()));
            }
        }
        return resolved;
    }
}
