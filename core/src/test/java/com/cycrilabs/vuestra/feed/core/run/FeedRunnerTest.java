package com.cycrilabs.vuestra.feed.core.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.cycrilabs.vuestra.feed.core.FakeVuestra;
import com.cycrilabs.vuestra.feed.core.FakeVuestra.Reply;
import com.cycrilabs.vuestra.feed.core.auth.AuthenticationException;
import com.cycrilabs.vuestra.feed.core.http.Json;
import com.cycrilabs.vuestra.feed.core.report.RunReport;
import com.cycrilabs.vuestra.feed.core.scenario.Catalog;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.fasterxml.jackson.databind.JsonNode;

class FeedRunnerTest {
    private static final Scenario PERSONS = Scenario.parse("persons", "test", """
            POST /business/command/persons
            Content-Type: application/json

            {"data": {"lastName": "{{$random.name.lastName}}"}, "metadata": {}}
            """);
    private static final Catalog NO_CALLS = new Catalog(List.of(), Map.of(), List.of());
    private static final String ACCOUNT_ID = "dc8214da-60ec-4278-a8b2-07b6355662a6";

    private final FeedRunner runner = new FeedRunner();
    private FakeVuestra vuestra;

    @BeforeEach
    void startFake() throws Exception {
        vuestra = new FakeVuestra();
    }

    @AfterEach
    void stopFake() {
        vuestra.close();
    }

    @Test
    void sendsAllRequestsAndCountsStatuses() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        vuestra.api(request -> calls.incrementAndGet() % 2 == 0
                ? new Reply(409, "{\"message\":\"duplicate\"}")
                : new Reply(201, "{}"));
        final AtomicInteger notified = new AtomicInteger();

        final RunReport report = runner.start(request(20, 4, 0),
                (result, progress) -> notified.incrementAndGet()).await();

        assertThat(report.summary().completed()).isEqualTo(20);
        assertThat(report.summary().succeeded()).isEqualTo(10);
        assertThat(report.summary().failed()).isEqualTo(10);
        assertThat(report.statusCounts()).containsExactly(Map.entry("201", 10L),
                Map.entry("409", 10L));
        assertThat(report.topErrors(5)).containsExactly(
                Map.entry("{\"message\":\"duplicate\"}", 10L));
        assertThat(report.results()).extracting(RequestResult::sequence)
                .containsExactly(0L, 1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L, 12L, 13L, 14L,
                        15L, 16L, 17L, 18L, 19L);
        assertThat(report.cancelled()).isFalse();
        assertThat(notified).hasValue(20);
        assertThat(vuestra.requests()).allSatisfy(received -> {
            assertThat(received.method()).isEqualTo("POST");
            assertThat(received.path()).isEqualTo("/business/command/persons");
            assertThat(received.authorization()).isEqualTo("Bearer token-1");
        });
        assertThat(vuestra.tokensIssued()).isEqualTo(1);
    }

    @Test
    void neverExceedsConcurrency() throws Exception {
        final AtomicInteger inFlight = new AtomicInteger();
        final AtomicInteger maxInFlight = new AtomicInteger();
        vuestra.api(request -> {
            maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
            sleep(Duration.ofMillis(30));
            inFlight.decrementAndGet();
            return new Reply(201, "{}");
        });

        final RunReport report = runner.start(request(15, 3, 0), RunListener.NONE).await();

        assertThat(report.summary().succeeded()).isEqualTo(15);
        assertThat(maxInFlight.get()).isBetween(2, 3);
    }

    @Test
    void pacesRequestsToRate() throws Exception {
        final RunReport report = runner.start(request(11, 5, 20), RunListener.NONE).await();

        // 11 requests at 20/s start over 10 intervals of 50 ms
        assertThat(report.summary().durationSeconds()).isGreaterThanOrEqualTo(0.5);
        assertThat(report.summary().succeeded()).isEqualTo(11);
    }

    @Test
    void failsBeforeTheFirstRequestWhenLoginIsRejected() {
        vuestra.loginStatus(401);

        final RunHandle handle = runner.start(request(5, 1, 0), RunListener.NONE);

        assertThatThrownBy(handle::await)
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(AuthenticationException.class)
                .hasMessageContaining("HTTP 401");
        assertThat(vuestra.requests()).isEmpty();
    }

    @Test
    void retriesOnceWithFreshTokenWhenRejected() throws Exception {
        vuestra.api(request -> "Bearer token-1".equals(request.authorization())
                ? new Reply(401, "")
                : new Reply(201, "{}"));

        final RunReport report = runner.start(request(1, 1, 0), RunListener.NONE).await();

        assertThat(report.summary().succeeded()).isEqualTo(1);
        assertThat(vuestra.tokensIssued()).isEqualTo(2);
    }

    @Test
    void urlEncodesCredentials() throws Exception {
        final RunRequest request = new RunRequest(vuestra.environment("p&ss=w+rd"),
                PERSONS, 1, 1, 0, Map.of(), NO_CALLS);

        runner.start(request, RunListener.NONE).await();

        assertThat(vuestra.loginForms()).singleElement()
                .satisfies(form -> assertThat(form)
                        .containsEntry("password", "p&ss=w+rd")
                        .containsEntry("username", "alice@maildrop.cc")
                        .containsEntry("grant_type", "password"));
    }

    @Test
    void cancelStopsStartingRequests() throws Exception {
        final RunHandle handle = runner.start(request(1000, 2, 20), RunListener.NONE);
        Thread.sleep(300);

        handle.cancel();
        final RunReport report = handle.await();

        assertThat(report.cancelled()).isTrue();
        assertThat(report.summary().completed()).isBetween(1, 20);
        assertThat(report.summary().failed()).isZero();
    }

    @Test
    void rejectsInvalidParametersBeforeStarting() {
        final Scenario transactions = Scenario.parse("transactions", "test", """
                # @param account-id required uuid ID of the account to book into
                POST /business/command/accounting/accounts/{{account-id}}/transactions
                """);
        final RunRequest unknown = new RunRequest(vuestra.environment(), PERSONS, 1, 1, 0,
                Map.of("colour", "blue"), NO_CALLS);
        final RunRequest missing = new RunRequest(vuestra.environment(), transactions, 1, 1, 0,
                Map.of(), NO_CALLS);

        assertThatThrownBy(() -> runner.start(unknown, RunListener.NONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown parameter 'colour'");
        assertThatThrownBy(() -> runner.start(missing, RunListener.NONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("requires the parameter 'account-id'");
    }

    @Test
    void picksFromTheResponsesOfSetupRequests() throws Exception {
        final Scenario scenario = Scenario.parse("contracts", "test", """
                # @param account-id required uuid The account
                ### Persons to pick from, requested once
                # @setup persons
                GET /business/query/persons?size={{$random.integer(10, 11)}}

                ### Contracts
                # @let holder = {{persons | path('$.content[?(@.type == "NATURAL")]') | pick}}
                PUT /business/command/accounts/{{account-id}}/contracts
                X-Request-Id: {{$unique}}

                {"holderId": "{{holder | path('$.id')}}", "first": "{{persons | path('$.content[0].id')}}"}
                """);
        vuestra.api(request -> request.method().equals("GET")
                ? new Reply(200, """
                        {"content": [{"id": "p1", "type": "LEGAL"}, {"id": "p2", "type": "NATURAL"},
                                     {"id": "p3", "type": "NATURAL"}]}""")
                : new Reply(201, "{}"));

        final RunReport report = runner.start(new RunRequest(vuestra.environment(), scenario, 20,
                4, 0, Map.of("account-id", ACCOUNT_ID), NO_CALLS), RunListener.NONE).await();

        assertThat(report.summary().succeeded()).isEqualTo(20);
        assertThat(vuestra.requests().getFirst().method()).isEqualTo("GET");
        assertThat(vuestra.requests()).filteredOn(received -> received.method().equals("GET"))
                .hasSize(1);
        final List<JsonNode> bodies = vuestra.requests().stream()
                .filter(received -> received.method().equals("PUT"))
                .peek(received -> assertThat(received.path())
                        .isEqualTo("/business/command/accounts/" + ACCOUNT_ID + "/contracts"))
                .map(received -> read(received.body()))
                .toList();
        assertThat(bodies).hasSize(20)
                .allSatisfy(body -> assertThat(body.get("first").asText()).isEqualTo("p1"))
                .extracting(body -> body.get("holderId").asText())
                .containsOnly("p2", "p3");
    }

    @Test
    void failsBeforeTheFirstRequestWhenASetupRequestFails() {
        final Scenario scenario = Scenario.parse("contracts", "test", """
                # @setup persons
                GET /business/query/persons

                ###
                POST /business/command/contracts

                {"holderId": "{{persons | path('$.content[*].id') | pick}}"}
                """);
        vuestra.api(request -> new Reply(503, "down"));

        final RunHandle handle = runner.start(new RunRequest(vuestra.environment(), scenario, 5,
                1, 0, Map.of(), NO_CALLS), RunListener.NONE);

        assertThatThrownBy(handle::await)
                .isInstanceOf(ExecutionException.class)
                .cause()
                .hasMessageContaining("Setup request 'persons' (GET /business/query/persons) "
                        + "failed with HTTP 503: down");
        assertThat(vuestra.requests()).hasSize(1);
    }

    @Test
    void failsBeforeTheFirstRequestWhenThereIsNothingToPick() {
        final Scenario scenario = Scenario.parse("contracts", "test", """
                # @setup persons
                GET /business/query/persons

                ###
                POST /business/command/contracts

                {"holderId": "{{persons | path('$.content[*].id') | pick}}"}
                """);
        vuestra.api(request -> new Reply(200, "{\"content\": []}"));

        final RunHandle handle = runner.start(new RunRequest(vuestra.environment(), scenario, 5,
                1, 0, Map.of(), NO_CALLS), RunListener.NONE);

        assertThatThrownBy(handle::await)
                .isInstanceOf(ExecutionException.class)
                .cause()
                .hasMessageContaining("Scenario 'contracts' cannot create its requests")
                .hasMessageContaining("Nothing to pick from, the array is empty");
        assertThat(vuestra.requests()).extracting(FakeVuestra.Received::method)
                .containsExactly("GET");
    }

    private static JsonNode read(final String json) {
        try {
            return Json.MAPPER.readTree(json);
        } catch (final Exception e) {
            throw new AssertionError(json, e);
        }
    }

    private RunRequest request(final int count, final int concurrency, final double rate) {
        return new RunRequest(vuestra.environment(), PERSONS, count, concurrency, rate, Map.of(),
                NO_CALLS);
    }

    private static void sleep(final Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
