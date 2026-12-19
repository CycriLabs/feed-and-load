package com.cycrilabs.vuestra.feed.cli;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.List;

import jakarta.inject.Inject;

import com.cycrilabs.vuestra.feed.core.config.FeedConfig;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioRepository;

import picocli.CommandLine.Command;
import picocli.CommandLine.ExitCode;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

@Command(name = "scenario", mixinStandardHelpOptions = true,
        description = { "Manages the .http scenario files.",
                "They are kept in the scenarios directory of the workspace; its folders are the "
                        + "groups." })
public class ScenarioCommand implements Runnable {
    @Spec
    CommandSpec spec;

    @Inject
    FeedConfig config;

    private ScenarioRepository repository() {
        return config.scenarioRepository(FeedCommand.workspace(spec, config));
    }

    @Override
    public void run() {
        throw new ParameterException(spec.commandLine(),
                "Missing subcommand: import, export or delete");
    }

    @Command(name = "import", mixinStandardHelpOptions = true,
            description = "Copies .http files into the scenarios, named after the file.")
    int importFiles(
            @Parameters(paramLabel = "FILE", arity = "1..*") final List<Path> files,
            @Option(names = { "-g", "--group" }, paramLabel = "GROUP",
                    description = "Group to import into, created if needed; none by default.")
            final String group,
            @Option(names = { "-f", "--force" },
                    description = "Replace scenario files that already exist.") final boolean force) {
        final ScenarioRepository repository = repository();
        for (final Path file : files) {
            final String id = Scenario.idOf(file);
            if (repository.exists(id) && !force) {
                return fail("Scenario '%s' already exists in %s, use --force to replace it"
                        .formatted(id, repository.file(id)), ExitCode.USAGE);
            }
            try {
                final Scenario scenario = repository.importFile(file,
                        group == null ? ScenarioRepository.UNGROUPED : group);
                out().printf("Imported %s as '%s' to %s%n", file, scenario.id(),
                        repository.file(scenario.id()));
            } catch (final IllegalArgumentException e) {
                return fail(e.getMessage(), ExitCode.USAGE);
            } catch (final IOException e) {
                return fail("Could not import %s: %s".formatted(file, e.getMessage()),
                        ExitCode.SOFTWARE);
            }
        }
        out().flush();
        return ExitCode.OK;
    }

    @Command(name = "export", mixinStandardHelpOptions = true,
            description = "Writes a scenario as .http file.")
    int export(
            @Parameters(paramLabel = "SCENARIO") final String id,
            @Option(names = { "-o", "--output" }, paramLabel = "FILE",
                    description = "File to write, instead of printing the scenario.")
            final Path target) {
        final ScenarioRepository repository = repository();
        try {
            if (target == null) {
                out().print(repository.load().get(id).source());
            } else {
                repository.export(id, target);
                out().printf("Exported '%s' to %s%n", id, target.toAbsolutePath());
            }
            out().flush();
            return ExitCode.OK;
        } catch (final IllegalArgumentException e) {
            return fail(e.getMessage(), ExitCode.USAGE);
        } catch (final IOException e) {
            return fail("Could not export '%s': %s".formatted(id, e.getMessage()),
                    ExitCode.SOFTWARE);
        }
    }

    @Command(name = "delete", mixinStandardHelpOptions = true,
            description = "Deletes a scenario file.")
    int delete(@Parameters(paramLabel = "SCENARIO") final String id) {
        final ScenarioRepository repository = repository();
        try {
            final Path file = repository.file(id);
            repository.delete(id);
            out().printf("Deleted %s%n", file);
            out().flush();
            return ExitCode.OK;
        } catch (final IllegalArgumentException e) {
            return fail(e.getMessage(), ExitCode.USAGE);
        } catch (final IOException e) {
            return fail("Could not delete '%s': %s".formatted(id, e.getMessage()),
                    ExitCode.SOFTWARE);
        }
    }

    private PrintWriter out() {
        return spec.commandLine().getOut();
    }

    private int fail(final String message, final int exitCode) {
        final PrintWriter err = spec.commandLine().getErr();
        err.println(message);
        err.flush();
        return exitCode;
    }
}
