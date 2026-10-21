package com.cycrilabs.vuestra.feed.cli;

import java.io.PrintWriter;

import jakarta.inject.Inject;

import com.cycrilabs.vuestra.feed.core.config.Environment;
import com.cycrilabs.vuestra.feed.core.config.FeedConfig;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioParameter;
import com.cycrilabs.vuestra.feed.core.scenario.Scenarios;

import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Spec;

@Command(name = "list", mixinStandardHelpOptions = true,
        description = "Lists the scenarios with their parameters and the configured environments.")
public class ListCommand implements Runnable {
    @Spec
    CommandSpec spec;

    @Inject
    FeedConfig config;

    @Override
    public void run() {
        final PrintWriter out = spec.commandLine().getOut();

        out.println("Scenarios:");
        for (final Scenario scenario : Scenarios.all()) {
            out.printf("  %-14s %s%n", scenario.id(), scenario.description());
            for (final ScenarioParameter parameter : scenario.parameters()) {
                out.printf("    -P %s=…  %s%s%n", parameter.name(), parameter.description(),
                        describeDefault(parameter));
            }
        }

        out.println();
        out.println("Environments:");
        for (final String name : config.environmentNames()) {
            final Environment environment = config.environment(name);
            out.printf("  %-14s %s as %s%s%n", name, environment.apiUrl(),
                    environment.username(),
                    name.equals(config.defaultEnvironment()) ? " (default)" : "");
        }
        out.flush();
    }

    private static String describeDefault(final ScenarioParameter parameter) {
        if (parameter.required()) {
            return " (required)";
        }
        return parameter.defaultValue() == null ? "" : " (default: " + parameter.defaultValue()
                + ")";
    }
}
