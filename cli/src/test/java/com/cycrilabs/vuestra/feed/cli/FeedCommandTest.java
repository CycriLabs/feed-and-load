package com.cycrilabs.vuestra.feed.cli;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.main.Launch;
import io.quarkus.test.junit.main.LaunchResult;
import io.quarkus.test.junit.main.QuarkusMainTest;

@QuarkusMainTest
class FeedCommandTest {
    @Test
    @Launch("list")
    void listsScenariosAndEnvironments(final LaunchResult result) {
        assertThat(result.getOutput())
                .contains("persons", "projects", "transactions")
                .contains("-P account-id=…  ID of the account to book into (required)")
                .contains("local          http://localhost:3333 as alice@maildrop.cc (default)");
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
}
