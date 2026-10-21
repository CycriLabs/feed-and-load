package com.cycrilabs.vuestra.feed.cli;

import java.util.Iterator;

import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.Scenarios;

/**
 * Completion candidates for the scenario argument.
 */
public class ScenarioIds implements Iterable<String> {
    @Override
    public Iterator<String> iterator() {
        return Scenarios.all().stream().map(Scenario::id).iterator();
    }
}
