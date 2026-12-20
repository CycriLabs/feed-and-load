package com.cycrilabs.vuestra.feed.cli;

import java.io.IOException;
import java.io.PrintWriter;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;

import jakarta.inject.Inject;

import com.cycrilabs.vuestra.feed.core.auth.AuthenticationException;
import com.cycrilabs.vuestra.feed.core.config.Environment;
import com.cycrilabs.vuestra.feed.core.config.FeedConfig;
import com.cycrilabs.vuestra.feed.core.http.ApiClient;
import com.cycrilabs.vuestra.feed.core.run.Calls;
import com.cycrilabs.vuestra.feed.core.run.ScenarioSession;
import com.cycrilabs.vuestra.feed.core.scenario.FeedRequest;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;

import picocli.CommandLine.Command;
import picocli.CommandLine.ExitCode;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

@Command(name = "render", mixinStandardHelpOptions = true,
        description = { "Prints the requests a scenario would send, without sending them.",
                "Setup requests are sent, so a scenario with setup requests logs in.",
                "Calls of other scenarios are not run, as they create data: the placeholders",
                "using their responses are left as they are." },
        footer = { "", "Examples:",
                "  feed-and-load render persons -n 3",
                "  feed-and-load render ./contracts.http -P account-id=<uuid>" })
public class RenderCommand implements Callable<Integer> {
    @Spec
    CommandSpec spec;

    @Inject
    FeedConfig config;

    @Parameters(index = "0", paramLabel = "SCENARIO",
            description = "Scenario to render, see the list command, or a .http file.")
    String scenarioId;

    @Option(names = { "-e", "--env" }, paramLabel = "NAME",
            description = "Environment, see the list command; defaults to feed.default-environment.")
    String environmentName;

    @Option(names = { "-n", "--count" }, defaultValue = "1", paramLabel = "N",
            description = "Number of requests to print (default: ${DEFAULT-VALUE}).")
    int count;

    @Option(names = { "-P", "--param" }, paramLabel = "NAME=VALUE",
            description = "Scenario parameter, see the list command.")
    Map<String, String> parameters = new LinkedHashMap<>();

    @Override
    public Integer call() throws InterruptedException {
        final PrintWriter out = spec.commandLine().getOut();
        final PrintWriter err = spec.commandLine().getErr();
        try {
            final Path workspace = FeedCommand.workspace(spec, config);
            final Scenario scenario = config.scenarioRepository(workspace).resolve(scenarioId);
            if (scenario.isPlaybook()) {
                throw new IllegalArgumentException(("'%s' is a playbook: it has no request for "
                        + "records to render").formatted(scenario.id()));
            }
            final Environment environment = config.environmentRepository(workspace).get(
                    environmentName == null ? config.defaultEnvironment() : environmentName);
            final HttpClient httpClient =
                    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
            final ScenarioSession session = ScenarioSession.open(scenario,
                    scenario.resolveParameters(parameters), new ApiClient(httpClient, environment,
                            Logins.tokenProvider(httpClient, environment, err)), Calls.SKIP);
            for (int i = 0; i < count; i++) {
                print(out, i, session.next(i));
            }
            out.flush();
            if (!session.skippedCalls().isEmpty()) {
                err.printf("Not run: %s. The placeholders using their responses are left as they "
                        + "are.%n", session.skippedCalls().stream()
                        .map(call -> "the call of '%s' in line %d".formatted(call.scenario(),
                                call.line()))
                        .collect(Collectors.joining(", ")));
                err.flush();
            }
            return ExitCode.OK;
        } catch (final IllegalArgumentException e) {
            err.println(e.getMessage());
            err.flush();
            return ExitCode.USAGE;
        } catch (final IOException | IllegalStateException | AuthenticationException e) {
            err.println(e.getMessage());
            err.flush();
            return ExitCode.SOFTWARE;
        }
    }

    private static void print(final PrintWriter out, final long sequence,
            final FeedRequest request) {
        out.printf("### Record %d%n", sequence);
        out.println(request.format());
    }
}
