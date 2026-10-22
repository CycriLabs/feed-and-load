package com.cycrilabs.vuestra.feed.cli;

import io.quarkus.picocli.runtime.annotations.TopCommand;
import picocli.CommandLine.Command;

@TopCommand
@Command(
        name = "feed-and-load",
        mixinStandardHelpOptions = true,
        description = "Feeds generated data into the Vuestra platform.",
        subcommands = { RunCommand.class, RenderCommand.class, ListCommand.class,
                ScenarioCommand.class }
)
public class FeedCommand {
}
