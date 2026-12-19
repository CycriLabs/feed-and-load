package com.cycrilabs.vuestra.feed.cli;

import java.nio.file.Path;

import com.cycrilabs.vuestra.feed.core.config.FeedConfig;

import io.quarkus.picocli.runtime.annotations.TopCommand;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ScopeType;

@TopCommand
@Command(
        name = "feed-and-load",
        mixinStandardHelpOptions = true,
        description = "Feeds generated data via a REST API.",
        subcommands = { RunCommand.class, RenderCommand.class, ListCommand.class,
                ScenarioCommand.class }
)
public class FeedCommand {
    // Inherited, so it is accepted before and after the subcommand; it is set here either way
    @Option(names = { "-w", "--workspace" }, paramLabel = "DIR", scope = ScopeType.INHERIT,
            description = "Directory of the scenarios and environments; defaults to "
                    + "feed.workspace, i.e. ~/.feed-and-load.")
    Path workspace;

    /**
     * The workspace of the command line: the one of {@code --workspace}, as the configuration is
     * read before the command line is parsed, or else the configured one.
     */
    static Path workspace(final CommandSpec spec, final FeedConfig config) {
        final Path option = ((FeedCommand) spec.root().userObject()).workspace;
        return option == null ? Path.of(config.workspace()) : option;
    }
}
