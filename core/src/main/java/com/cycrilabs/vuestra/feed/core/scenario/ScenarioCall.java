package com.cycrilabs.vuestra.feed.core.scenario;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;

import com.cycrilabs.vuestra.feed.core.scenario.RequestTemplate.Let;
import com.cycrilabs.vuestra.feed.core.scenario.template.Escaping;
import com.cycrilabs.vuestra.feed.core.scenario.template.Scope;
import com.cycrilabs.vuestra.feed.core.scenario.template.Template;

/**
 * {@code # @call SCENARIO [-n N] [NAME=VALUE …]}: runs another scenario once, before the first
 * record, e.g. to seed the data the records refer to.
 *
 * @param setupName
 *         the variable the response is bound to, {@code null} if there is no {@code @setup}
 * @param line
 *         of the {@code @call} in the file
 * @param lets
 *         evaluated in order before the arguments are filled in
 * @param scenario
 *         the id of the scenario to run
 * @param count
 *         the number of records, empty if not given; then one record is created and its response
 *         is the value, otherwise the value is the array of all responses
 * @param arguments
 *         the parameters of the scenario, in the order given
 */
public record ScenarioCall(
        String setupName,
        int line,
        List<Let> lets,
        String scenario,
        OptionalInt count,
        Map<String, Template> arguments
) implements Step {
    public ScenarioCall {
        lets = List.copyOf(lets);
        arguments = Collections.unmodifiableMap(new LinkedHashMap<>(arguments));
    }

    /**
     * @return the number of records to create
     */
    public int records() {
        return count.orElse(1);
    }

    /**
     * Evaluates the {@code @let}s into the scope and fills in the arguments.
     */
    public Map<String, String> render(final Scope scope) {
        Let.evaluate(lets, scope);
        final Map<String, String> values = new LinkedHashMap<>();
        arguments.forEach((name, value) -> values.put(name, value.render(scope, Escaping.NONE)));
        return values;
    }

    /**
     * Checks that the called scenario can run with the arguments.
     *
     * @throws IllegalArgumentException
     *         if an argument is not a parameter of the scenario, a required one is missing, or
     *         the scenario is a playbook and a count is given
     */
    void checkAgainst(final Scenario called) {
        final Set<String> known = called.parameterNames();
        for (final String name : arguments.keySet()) {
            if (!known.contains(name)) {
                throw new IllegalArgumentException(
                        "Line %d: scenario '%s' has no parameter '%s', known parameters: %s"
                                .formatted(line, scenario, name, known.stream().sorted().toList()));
            }
        }
        for (final ScenarioParameter parameter : called.parameters()) {
            if (parameter.required() && !arguments.containsKey(parameter.name())) {
                throw new IllegalArgumentException(
                        "Line %d: scenario '%s' requires the parameter '%s' (%s)".formatted(line,
                                scenario, parameter.name(), parameter.description()));
            }
        }
        if (called.isPlaybook() && count.isPresent()) {
            throw new IllegalArgumentException(("Line %d: '%s' is a playbook and runs once, "
                    + "remove -n").formatted(line, scenario));
        }
    }
}
