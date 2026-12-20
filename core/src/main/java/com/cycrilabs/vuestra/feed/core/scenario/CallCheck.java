package com.cycrilabs.vuestra.feed.core.scenario;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Checks the {@code @call}s of a scenario, and those of the scenarios it calls: the called
 * scenarios exist and are valid, the arguments are their parameters, and no scenario calls itself,
 * directly or through others.
 */
final class CallCheck {
    private CallCheck() {
    }

    /**
     * @param lookup
     *         the scenario of an id; throws {@link IllegalArgumentException} if there is none
     * @throws IllegalArgumentException
     *         naming the scenario and the line of the first problem
     */
    static void check(final Scenario scenario, final Function<String, Scenario> lookup) {
        check(scenario, lookup, new ArrayList<>(List.of(scenario.id())));
    }

    private static void check(final Scenario scenario, final Function<String, Scenario> lookup,
            final List<String> path) {
        for (final ScenarioCall call : scenario.calls()) {
            try {
                check(call, lookup, path);
            } catch (final IllegalArgumentException e) {
                throw new IllegalArgumentException("Scenario '%s' (%s): %s".formatted(
                        scenario.id(), scenario.origin(), e.getMessage()), e);
            }
        }
    }

    private static void check(final ScenarioCall call, final Function<String, Scenario> lookup,
            final List<String> path) {
        if (path.contains(call.scenario())) {
            final List<String> cycle = new ArrayList<>(path.subList(
                    path.indexOf(call.scenario()), path.size()));
            cycle.add(call.scenario());
            throw new IllegalArgumentException("Line %d: calling '%s' makes a cycle: %s".formatted(
                    call.line(), call.scenario(), String.join(" → ", cycle)));
        }
        final Scenario called;
        try {
            called = lookup.apply(call.scenario());
        } catch (final IllegalArgumentException e) {
            throw cannotCall(call, e);
        }
        call.checkAgainst(called);
        path.add(called.id());
        try {
            check(called, lookup, path);
        } catch (final IllegalArgumentException e) {
            throw cannotCall(call, e);
        } finally {
            path.removeLast();
        }
    }

    private static IllegalArgumentException cannotCall(final ScenarioCall call,
            final IllegalArgumentException cause) {
        return new IllegalArgumentException("Line %d: cannot call '%s': %s".formatted(call.line(),
                call.scenario(), cause.getMessage()), cause);
    }
}
