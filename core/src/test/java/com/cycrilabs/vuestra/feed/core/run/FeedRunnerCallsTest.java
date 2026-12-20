package com.cycrilabs.vuestra.feed.core.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.cycrilabs.vuestra.feed.core.FakeVuestra;
import com.cycrilabs.vuestra.feed.core.FakeVuestra.Received;
import com.cycrilabs.vuestra.feed.core.FakeVuestra.Reply;
import com.cycrilabs.vuestra.feed.core.http.Json;
import com.cycrilabs.vuestra.feed.core.report.ReportFormatter;
import com.cycrilabs.vuestra.feed.core.report.RunReport;
import com.cycrilabs.vuestra.feed.core.scenario.Catalog;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;

class FeedRunnerCallsTest {
    private static final Scenario PERSON = Scenario.parse("person", "test", """
            # @param type default=NATURAL
            POST /persons

            {"type": "{{type}}", "record": {{$sequence}}}
            """);
    private static final Scenario ACCOUNT = Scenario.parse("account", "test", """
            # @param owner-id required
            POST /accounts

            {"owner": "{{owner-id}}"}
            """);
    private static final Scenario SEED = Scenario.parse("seed", "test", """
            # @setup persons
            # @call person -n 3 type=LEGAL

            ###
            # @call account owner-id={{persons | pick(-1) | path('$.id')}}
            """);
    private static final Catalog CATALOG =
            new Catalog(List.of(PERSON, ACCOUNT, SEED), Map.of(), List.of());

    private final FeedRunner runner = new FeedRunner();
    private FakeVuestra vuestra;

    @BeforeEach
    void startFake() throws Exception {
        vuestra = new FakeVuestra().api(request -> switch (request.path()) {
            // The ids follow the records, whatever order the requests arrive in
            case "/persons" -> new Reply(201, "{\"id\": \"p%d\"}".formatted(
                    Integer.parseInt(body(request, "record")) + 1));
            case "/accounts" -> new Reply(201, "{\"id\": \"a1\", \"owner\": %s}".formatted(
                    body(request, "owner")));
            default -> new Reply(201, "");
        });
    }

    @AfterEach
    void stopFake() {
        vuestra.close();
    }

    @Test
    void runsTheCallsBeforeTheRecordsAndBindsTheirResponses() throws Exception {
        final Scenario contracts = Scenario.parse("contracts", "test", """
                # @setup persons
                # @call person -n 3
                ###
                # @setup account
                # @call account owner-id={{persons | pick(0) | path('$.id')}}
                ###
                POST /contracts

                {"account": "{{account | path('$.id')}}", "holders": {{persons | path('$[*].id') | json}}}
                """);

        final RunReport report = runner.start(request(contracts, 4), RunListener.NONE).await();

        assertThat(vuestra.requests()).extracting(Received::path).containsExactly("/persons",
                "/persons", "/persons", "/accounts", "/contracts", "/contracts", "/contracts",
                "/contracts");
        assertThat(vuestra.requests().get(3).body()).isEqualTo("{\"owner\": \"p1\"}");
        assertThat(vuestra.requests().subList(4, 8)).extracting(Received::body).containsOnly(
                "{\"account\": \"a1\", \"holders\": [\"p1\",\"p2\",\"p3\"]}");
        assertThat(report.summary().succeeded()).isEqualTo(4);
        assertThat(report.calls()).extracting(RunReport::scenario, RunReport::requested)
                .containsExactly(tuple("person", 3),
                        tuple("account", 1));
        assertThat(report.calls().getLast().parameters()).containsEntry("owner-id", "p1");
        assertThat(ReportFormatter.summary(report))
                .contains("Call      person: 3 of 3 succeeded, ")
                .contains("Call      account: 1 of 1 succeeded, ")
                .contains("Requests  4 of 4 completed");
    }

    @Test
    void runsAPlaybookOnce() throws Exception {
        final List<String> events = new CopyOnWriteArrayList<>();
        final RunListener listener = new RunListener() {
            @Override
            public void onResult(final RequestResult result, final Progress progress) {
                events.add("result");
            }

            @Override
            public void onCallStarted(final RunRequest call) {
                events.add("start " + call.scenario().id() + " " + call.count());
            }

            @Override
            public void onCallFinished(final RunReport call) {
                events.add("finish " + call.scenario());
            }
        };

        final RunReport report = runner.start(request(SEED, 100), listener).await();

        assertThat(vuestra.requests()).extracting(Received::path)
                .containsExactly("/persons", "/persons", "/persons", "/accounts");
        assertThat(vuestra.requests().getFirst().body()).startsWith("{\"type\": \"LEGAL\"");
        assertThat(vuestra.requests().getLast().body()).isEqualTo("{\"owner\": \"p3\"}");
        assertThat(events).containsExactly("start person 3", "finish person", "start account 1",
                "finish account");
        assertThat(report.playbook()).isTrue();
        assertThat(report.requested()).isZero();
        assertThat(report.results()).isEmpty();
        assertThat(report.calls()).hasSize(2);
        assertThat(ReportFormatter.summary(report))
                .startsWith("Playbook  seed on test")
                .doesNotContain("Requests");
    }

    @Test
    void bindsTheLastValueOfACalledPlaybook() throws Exception {
        final Scenario contracts = Scenario.parse("contracts", "test", """
                # @setup seeded
                # @call seed
                ###
                POST /contracts

                {"account": "{{seeded | path('$.id')}}"}
                """);
        final List<String> started = new CopyOnWriteArrayList<>();

        final RunReport report = runner.start(request(contracts, 2),
                new RunListener() {
                    @Override
                    public void onResult(final RequestResult result, final Progress progress) {
                    }

                    @Override
                    public void onCallStarted(final RunRequest call) {
                        started.add(call.scenario().id());
                    }
                }).await();

        assertThat(started).containsExactly("seed", "person", "account");
        assertThat(vuestra.requests()).filteredOn(received -> received.path().equals("/contracts"))
                .extracting(Received::body).containsOnly("{\"account\": \"a1\"}");
        assertThat(report.calls()).singleElement().satisfies(seed -> assertThat(seed.calls())
                .extracting(RunReport::scenario).containsExactly("person", "account"));
        assertThat(ReportFormatter.summary(report))
                .contains("Call      seed: playbook, ")
                .contains("Call      seed › person: 3 of 3 succeeded, ")
                .contains("Call      seed › account: 1 of 1 succeeded, ");
    }

    @Test
    void failsBeforeTheFirstRecordWhenACallFails() {
        vuestra.api(request -> request.path().equals("/accounts")
                ? new Reply(500, "{\"message\": \"no owner\"}")
                : new Reply(201, "{\"id\": \"p1\"}"));
        final Scenario contracts = Scenario.parse("contracts", "test", """
                ### Seeds first
                # @call seed
                ###
                POST /contracts
                """);

        final RunHandle handle = runner.start(request(contracts, 5), RunListener.NONE);

        assertThatThrownBy(handle::await)
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The call of 'seed' in line 2 failed: The call of 'account' in line 5 "
                        + "failed: 1 of 1 records failed, e.g. {\"message\": \"no owner\"}");
        assertThat(vuestra.requests()).extracting(Received::path)
                .containsExactly("/persons", "/persons", "/persons", "/accounts");
    }

    @Test
    void rejectsInvalidCallsBeforeStarting() {
        final Scenario unknown = Scenario.parse("contracts", "test", """
                # @call nobody
                ###
                POST /contracts
                """);

        assertThatThrownBy(() -> runner.start(request(unknown, 1), RunListener.NONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Line 1: cannot call 'nobody': Unknown scenario 'nobody'");
        assertThat(vuestra.requests()).isEmpty();
    }

    private RunRequest request(final Scenario scenario, final int count) {
        return new RunRequest(vuestra.environment(), scenario, count, 2, 0, Map.of(), CATALOG);
    }

    private static String body(final Received request, final String field) {
        try {
            return Json.MAPPER.readTree(request.body())
                    .get(field).toString();
        } catch (final Exception e) {
            throw new AssertionError(request.body(), e);
        }
    }
}
