package com.cycrilabs.vuestra.feed.cli;

import java.io.IOException;
import java.io.PrintWriter;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import jakarta.inject.Inject;

import com.cycrilabs.vuestra.feed.core.config.Environment;
import com.cycrilabs.vuestra.feed.core.config.FeedConfig;
import com.cycrilabs.vuestra.feed.core.report.ReportFormatter;
import com.cycrilabs.vuestra.feed.core.report.ReportWriter;
import com.cycrilabs.vuestra.feed.core.report.RunReport;
import com.cycrilabs.vuestra.feed.core.run.FeedRunner;
import com.cycrilabs.vuestra.feed.core.run.RunHandle;
import com.cycrilabs.vuestra.feed.core.run.RunListener;
import com.cycrilabs.vuestra.feed.core.run.RunRequest;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioRepository;

import picocli.CommandLine.Command;
import picocli.CommandLine.ExitCode;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

@Command(name = "run", mixinStandardHelpOptions = true,
        description = { "Creates generated records of a scenario in an environment.",
                "The scenarios it calls run first; a playbook runs once, without -n." },
        footer = { "", "Examples:",
                "  feed-and-load run persons -n 200",
                "  feed-and-load run transactions -n 50 -P account-id=<uuid> --report report.json",
                "  feed-and-load run ./contracts.http -n 10",
                "  feed-and-load run seed-all" })
public class RunCommand implements Callable<Integer> {
    /**
     * Exit code when the run completed but some requests failed.
     */
    static final int REQUESTS_FAILED = 3;
    private static final Duration SHUTDOWN_GRACE = Duration.ofSeconds(30);

    @Spec
    CommandSpec spec;

    @Inject
    FeedConfig config;

    @Parameters(index = "0", paramLabel = "SCENARIO",
            description = "Scenario to run, see the list command, or a .http file.")
    String scenarioId;

    @Option(names = { "-e", "--env" }, paramLabel = "NAME",
            description = "Environment, see the list command; defaults to feed.default-environment.")
    String environmentName;

    @Option(names = { "-n", "--count" }, defaultValue = "100", paramLabel = "N",
            description = "Number of records to create (default: ${DEFAULT-VALUE}).")
    int count;

    @Option(names = { "-c", "--concurrency" }, defaultValue = "10", paramLabel = "N",
            description = "Maximum number of requests in flight (default: ${DEFAULT-VALUE}).")
    int concurrency;

    @Option(names = { "-r", "--rate" }, defaultValue = "0", paramLabel = "PER_SECOND",
            description = "Maximum requests per second, 0 for no limit (default: ${DEFAULT-VALUE}).")
    double rate;

    @Option(names = { "-P", "--param" }, paramLabel = "NAME=VALUE",
            description = "Scenario parameter, see the list command.")
    Map<String, String> parameters = new LinkedHashMap<>();

    @Option(names = "--report", paramLabel = "FILE",
            description = "Write the full report with every request as JSON.")
    Path reportFile;

    @Option(names = { "-q", "--quiet" }, description = "Do not print progress.")
    boolean quiet;

    @Override
    public Integer call() throws InterruptedException {
        final PrintWriter out = spec.commandLine().getOut();
        final PrintWriter err = spec.commandLine().getErr();

        final ProgressPrinter progressPrinter = new ProgressPrinter(err);
        final RunHandle handle;
        try {
            final Path workspace = FeedCommand.workspace(spec, config);
            final ScenarioRepository repository = config.scenarioRepository(workspace);
            final Scenario scenario = repository.resolve(scenarioId);
            if (scenario.isPlaybook()
                    && spec.commandLine().getParseResult().hasMatchedOption("--count")) {
                throw new IllegalArgumentException(
                        "'%s' is a playbook and runs once, remove -n".formatted(scenario.id()));
            }
            final Environment environment = config.environmentRepository(workspace).get(
                    environmentName == null ? config.defaultEnvironment() : environmentName);
            final RunRequest request = new RunRequest(environment, scenario, count, concurrency,
                    rate, parameters, repository.load());
            final HttpClient httpClient =
                    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
            handle = new FeedRunner(httpClient).start(request,
                    Logins.tokenProvider(httpClient, environment, err),
                    quiet ? RunListener.NONE : progressPrinter);
        } catch (final IllegalArgumentException e) {
            err.println(e.getMessage());
            err.flush();
            return ExitCode.USAGE;
        } catch (final IOException e) {
            err.println("Could not read the scenario: " + e.getMessage());
            err.flush();
            return ExitCode.SOFTWARE;
        }

        // Ctrl+C: stop starting requests, let those in flight finish and still print the report
        final CountDownLatch reported = new CountDownLatch(1);
        final Thread cancelOnInterrupt = new Thread(() -> {
            handle.cancel();
            try {
                reported.await(SHUTDOWN_GRACE.toMillis(), TimeUnit.MILLISECONDS);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        Runtime.getRuntime().addShutdownHook(cancelOnInterrupt);
        try {
            return awaitAndReport(handle, progressPrinter, out, err);
        } finally {
            reported.countDown();
            removeShutdownHook(cancelOnInterrupt);
        }
    }

    private int awaitAndReport(final RunHandle handle, final ProgressPrinter progressPrinter,
            final PrintWriter out, final PrintWriter err) throws InterruptedException {
        final RunReport report;
        try {
            report = handle.await();
        } catch (final ExecutionException e) {
            progressPrinter.finish();
            err.println("Run failed: " + e.getCause().getMessage());
            err.flush();
            return ExitCode.SOFTWARE;
        }
        progressPrinter.finish();

        out.print(ReportFormatter.summary(report));
        out.flush();

        if (reportFile != null) {
            try {
                ReportWriter.writeJson(report, reportFile);
                out.println("Report written to " + reportFile.toAbsolutePath());
                out.flush();
            } catch (final IOException e) {
                err.println("Could not write the report: " + e.getMessage());
                err.flush();
                return ExitCode.SOFTWARE;
            }
        }
        return report.summary().failed() > 0 ? REQUESTS_FAILED : ExitCode.OK;
    }

    private static void removeShutdownHook(final Thread hook) {
        try {
            Runtime.getRuntime().removeShutdownHook(hook);
        } catch (final IllegalStateException e) {
            // Already shutting down
        }
    }
}
