package com.cycrilabs.vuestra.feed.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.main.Launch;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainLauncher;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class FeedCommandTest {
    @BeforeAll
    static void writeScenarios() throws Exception {
        // feed.workspace of the test profile
        final Path directory = Files.createDirectories(Path.of("target/test-workspace/scenarios"));
        Files.writeString(directory.resolve("persons.http"), """
                # @description Creates natural persons
                # @param email-domain default=example.com Domain of the email addresses
                POST /business/command/persons
                Content-Type: application/json

                {"data": {"personType": "NATURAL", "email": "{{$unique}}@{{email-domain}}"}}
                """);
        Files.writeString(directory.resolve("transactions.http"), """
                # @description Creates transactions in an account
                # @param account-id required uuid ID of the account to book into
                POST /business/command/accounting/accounts/{{account-id}}/transactions
                """);
        Files.writeString(directory.resolve("seed.http"), """
                # @description Seeds persons
                # @call persons -n 2 email-domain=seed.example
                """);
    }

    @Test
    @Launch("list")
    void listsScenariosAndEnvironments(final LaunchResult result) {
        assertThat(result.getOutput())
                .contains("persons        Creates natural persons")
                .contains("transactions   Creates transactions in an account")
                .contains("-P account-id=…  ID of the account to book into (required)")
                .contains("-P email-domain=…  Domain of the email addresses (default: example.com)")
                .contains("local          http://localhost:3333 as alice@maildrop.cc (default)")
                .containsPattern("Workspace: .*target/test-workspace\\R");
    }

    @Test
    void usesTheWorkspaceOfTheCommandLine(final QuarkusMainLauncher launcher) throws Exception {
        final Path workspace = Path.of("target/cli-test/other-workspace");
        Files.writeString(Files.createDirectories(workspace.resolve("scenarios"))
                .resolve("ping.http"), """
                # @description Pings the API
                GET /ping
                """);
        Files.writeString(Files.createDirectories(workspace.resolve("environments"))
                .resolve("qa.properties"), """
                api-url=http://127.0.0.1:9
                auth-url=http://127.0.0.1:9
                realm=eam
                client-id=eam-js
                username=feeder@example.com
                """);

        // Before and after the subcommand
        for (final String[] args : new String[][] {
                { "--workspace", workspace.toString(), "list" },
                { "list", "-w", workspace.toString() } }) {
            final LaunchResult list = launcher.launch(args);
            assertThat(list.exitCode()).isZero();
            assertThat(list.getOutput())
                    .contains("Workspace: " + workspace.toAbsolutePath())
                    .contains("ping           Pings the API")
                    .contains("qa             http://127.0.0.1:9")
                    .doesNotContain("persons");
        }
        assertThat(launcher.launch("-w", workspace.toString(), "render", "ping", "-e", "qa")
                .getOutput()).contains("GET /ping");

        final Path file = Files.writeString(workspace.resolve("health.http"), "GET /health\n");
        final LaunchResult imported = launcher.launch("scenario", "import", "-f", "-w",
                workspace.toString(), file.toString());
        assertThat(imported.exitCode()).isZero();
        assertThat(workspace.resolve("scenarios/health.http")).exists();
        assertThat(launcher.launch("render", "health").exitCode()).isEqualTo(2);
    }

    @Test
    void listsAndChecksPlaybooks(final QuarkusMainLauncher launcher) {
        assertThat(launcher.launch("list").getOutput())
                .contains("seed           [playbook] Seeds persons")
                .contains("    calls persons");

        final LaunchResult run = launcher.launch("run", "seed", "-n", "5");
        assertThat(run.exitCode()).isEqualTo(2);
        assertThat(run.getErrorOutput()).contains("'seed' is a playbook and runs once, remove -n");

        final LaunchResult render = launcher.launch("render", "seed");
        assertThat(render.exitCode()).isEqualTo(2);
        assertThat(render.getErrorOutput())
                .contains("'seed' is a playbook: it has no request for records to render");
    }

    @Test
    void rendersWithoutRunningCalls(final QuarkusMainLauncher launcher) throws Exception {
        final Path file = Files.writeString(
                Files.createDirectories(Path.of("target/cli-test")).resolve("contracts.http"), """
                # @setup persons
                # @call persons -n 2
                ###
                POST /contracts

                {"holder": "{{persons | pick | path('$.id')}}", "note": "fine"}
                """);

        final LaunchResult rendered = launcher.launch("render", file.toString());

        assertThat(rendered.exitCode()).isZero();
        assertThat(rendered.getOutput())
                .contains("POST /contracts")
                .contains("{\"holder\": \"{{persons | pick | path('$.id')}}\", "
                        + "\"note\": \"fine\"}");
        assertThat(rendered.getErrorOutput()).contains("Not run: the call of 'persons' in "
                + "line 2. The placeholders using their responses are left as they are.");

        Files.writeString(file, "# @call unicorns\n");
        final LaunchResult unknown = launcher.launch("run", file.toString());
        assertThat(unknown.exitCode()).isEqualTo(2);
        assertThat(unknown.getErrorOutput()).contains("Line 1: cannot call 'unicorns'");
    }

    @Test
    @Launch(value = { "run", "unicorns" }, exitCode = 2)
    void rejectsUnknownScenarios(final LaunchResult result) {
        assertThat(result.getErrorOutput()).contains("Unknown scenario 'unicorns'");
    }

    @Test
    @Launch(value = { "run", "transactions", "-n", "1" }, exitCode = 2)
    void rejectsMissingParameters(final LaunchResult result) {
        assertThat(result.getErrorOutput())
                .contains("Scenario 'transactions' requires the parameter 'account-id'");
    }

    @Test
    @Launch(value = { "run", "persons", "-e", "staging" }, exitCode = 2)
    void rejectsUnknownEnvironments(final LaunchResult result) {
        assertThat(result.getErrorOutput())
                .contains("Unknown environment 'staging', known environments: [local]");
    }

    @Test
    @Launch(value = { "render", "persons", "-n", "2", "-P", "email-domain=example.org" })
    void rendersRequestsWithoutSendingThem(final LaunchResult result) {
        assertThat(result.getOutput())
                .contains("### Record 0", "### Record 1")
                .contains("POST /business/command/persons")
                .contains("Content-Type: application/json")
                .contains("\"personType\" : \"NATURAL\"")
                .containsPattern("\"email\" : \"[a-z0-9]{4}1@example\\.org\"");
    }

    @Test
    void importsRendersExportsAndDeletesScenarioFiles(final QuarkusMainLauncher launcher)
            throws Exception {
        final Path directory = Files.createDirectories(Path.of("target/cli-test"));
        final Path file = Files.writeString(directory.resolve("ping.http"), """
                # @description Pings the API
                # @param id default=42 The id
                GET /ping/{{id}}
                """);

        assertThat(launcher.launch("scenario", "import", file.toString()).exitCode()).isZero();
        final LaunchResult again = launcher.launch("scenario", "import", file.toString());
        assertThat(again.exitCode()).isEqualTo(2);
        assertThat(again.getErrorOutput()).contains("already exists");

        assertThat(launcher.launch("list").getOutput()).contains("ping           Pings the API");
        assertThat(launcher.launch("render", "ping").getOutput()).contains("GET /ping/42");
        assertThat(launcher.launch("scenario", "export", "ping").getOutput())
                .contains("# @description Pings the API");

        assertThat(launcher.launch("scenario", "delete", "ping").exitCode()).isZero();
        assertThat(launcher.launch("render", "ping").getErrorOutput())
                .contains("Unknown scenario 'ping'");
    }

    @Test
    void importsIntoGroupsAndListsThem(final QuarkusMainLauncher launcher) throws Exception {
        final Path file = Files.writeString(
                Files.createDirectories(Path.of("target/cli-test")).resolve("health.http"), """
                # @description Checks the health
                GET /health
                """);

        final LaunchResult imported =
                launcher.launch("scenario", "import", "--group", "monitoring", file.toString());
        assertThat(imported.exitCode()).isZero();
        assertThat(imported.getOutput()).contains("target/test-workspace/scenarios/monitoring/health.http");
        try {
            assertThat(launcher.launch("list").getOutput())
                    .contains("""
                              monitoring:
                                health         Checks the health
                              Ungrouped:
                                persons        Creates natural persons
                            """);
            assertThat(launcher.launch("render", "health").getOutput()).contains("GET /health");
        } finally {
            assertThat(launcher.launch("scenario", "delete", "health").exitCode()).isZero();
        }
    }

    @Test
    void usesEnvironmentFiles(final QuarkusMainLauncher launcher) throws Exception {
        final Path directory = Files.createDirectories(Path.of("target/test-workspace/environments"));
        final Path staging = Files.writeString(directory.resolve("staging.properties"), """
                api-url=https://api.staging.example.com
                auth-url=https://login.staging.example.com
                realm=eam
                client-id=eam-js
                auth=browser
                """);
        final Path qa = Files.writeString(directory.resolve("qa.properties"), """
                api-url=http://127.0.0.1:9
                auth-url=http://127.0.0.1:9
                realm=eam
                client-id=eam-js
                username=feeder@example.com
                """);
        try {
            assertThat(launcher.launch("list").getOutput())
                    .contains("staging        https://api.staging.example.com with browser "
                            + "login [")
                    .contains("qa             http://127.0.0.1:9 as feeder@example.com [");

            // No password and no terminal to ask for it
            final LaunchResult run = launcher.launch("run", "persons", "-n", "1", "-e", "qa");
            assertThat(run.exitCode()).isEqualTo(1);
            assertThat(run.getErrorOutput())
                    .contains("Environment 'qa' has no stored password");
            // Without setup requests, rendering needs no login
            assertThat(launcher.launch("render", "persons", "-e", "qa").exitCode()).isZero();
        } finally {
            Files.delete(staging);
            Files.delete(qa);
        }
    }

    @Test
    void reportsInvalidScenarioFiles(final QuarkusMainLauncher launcher) throws Exception {
        final Path file = Files.writeString(
                Files.createDirectories(Path.of("target/cli-test")).resolve("typo.http"),
                "POST /persons/{{nmae}}\n");

        final LaunchResult imported = launcher.launch("scenario", "import", file.toString());
        assertThat(imported.exitCode()).isEqualTo(2);
        assertThat(imported.getErrorOutput()).contains("Line 1: {{nmae}}: Unknown variable 'nmae'");

        final LaunchResult rendered = launcher.launch("render", file.toString());
        assertThat(rendered.exitCode()).isEqualTo(2);
        assertThat(rendered.getErrorOutput()).contains("Unknown variable 'nmae'");
    }
}
