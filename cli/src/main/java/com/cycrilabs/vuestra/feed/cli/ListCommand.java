package com.cycrilabs.vuestra.feed.cli;

import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.stream.Collectors;

import jakarta.inject.Inject;

import com.cycrilabs.vuestra.feed.core.config.Environment;
import com.cycrilabs.vuestra.feed.core.config.EnvironmentRepository;
import com.cycrilabs.vuestra.feed.core.config.FeedConfig;
import com.cycrilabs.vuestra.feed.core.scenario.Catalog;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioCall;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioParameter;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioRepository;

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
        final Path workspace = FeedCommand.workspace(spec, config);
        final ScenarioRepository repository = config.scenarioRepository(workspace);
        final Catalog catalog = repository.load();

        out.printf("Workspace: %s%n%n", workspace.toAbsolutePath());
        out.printf("Scenarios (files in %s):%n", repository.directory().toAbsolutePath());
        // With groups, the scenarios are listed under their group, indented once more
        final String indent = catalog.hasGroups() ? "  " : "";
        String group = null;
        for (final Scenario scenario : catalog.scenarios()) {
            if (catalog.hasGroups() && !catalog.group(scenario).equals(group)) {
                group = catalog.group(scenario);
                out.printf("  %s:%n", group.equals(ScenarioRepository.UNGROUPED)
                        ? "Ungrouped" : group);
            }
            out.printf("%s  %-14s %s%s%n", indent, scenario.id(),
                    scenario.isPlaybook() ? "[playbook] " : "", scenario.description());
            if (!scenario.calls().isEmpty()) {
                out.printf("%s    calls %s%n", indent, scenario.calls().stream()
                        .map(ScenarioCall::scenario)
                        .distinct()
                        .collect(Collectors.joining(", ")));
            }
            for (final ScenarioParameter parameter : scenario.parameters()) {
                out.printf("%s    -P %s=…  %s%s%n", indent, parameter.name(),
                        parameter.description(), describeDefault(parameter));
            }
        }
        if (!catalog.problems().isEmpty()) {
            out.println();
            out.println("Invalid scenario files:");
            for (final Catalog.Problem problem : catalog.problems()) {
                out.printf("  %-14s %s%n", problem.group().equals(ScenarioRepository.UNGROUPED)
                        ? problem.id() : problem.group() + "/" + problem.id(), problem.message());
            }
        }

        final EnvironmentRepository environments = config.environmentRepository(workspace);
        final EnvironmentRepository.Listing listing = environments.load();
        out.println();
        out.printf("Environments (files in %s):%n", environments.directory().toAbsolutePath());
        for (final Environment environment : listing.environments()) {
            final String name = environment.name();
            out.printf("  %-14s %s%s%s%n", name, environment.describe(),
                    name.equals(config.defaultEnvironment()) ? " (default)" : "",
                    environments.exists(name) ? " [" + environments.file(name) + "]" : "");
        }
        if (!listing.problems().isEmpty()) {
            out.println();
            out.println("Invalid environment files:");
            for (final EnvironmentRepository.Problem problem : listing.problems()) {
                out.printf("  %-14s %s%n", problem.name(), problem.message());
            }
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
