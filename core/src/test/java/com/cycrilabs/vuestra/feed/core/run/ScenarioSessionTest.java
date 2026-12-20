package com.cycrilabs.vuestra.feed.core.run;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpClient;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.cycrilabs.vuestra.feed.core.FakeVuestra;
import com.cycrilabs.vuestra.feed.core.FakeVuestra.Received;
import com.cycrilabs.vuestra.feed.core.FakeVuestra.Reply;
import com.cycrilabs.vuestra.feed.core.auth.KeycloakTokenProvider;
import com.cycrilabs.vuestra.feed.core.http.ApiClient;
import com.cycrilabs.vuestra.feed.core.scenario.FeedRequest;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioCall;

class ScenarioSessionTest {
    private FakeVuestra vuestra;

    @BeforeEach
    void startFake() throws Exception {
        vuestra = new FakeVuestra().api(request -> new Reply(200, "{\"id\": \"x1\"}"));
    }

    @AfterEach
    void stopFake() {
        vuestra.close();
    }

    @Test
    void leavesThePlaceholdersOfSkippedCallsAsTheyAre() throws Exception {
        final Scenario scenario = Scenario.parse("contracts", "test", """
                # @setup account
                # @call account
                ###
                # @setup owner
                GET /persons/{{account | path('$.owner')}}
                ###
                # @setup categories
                GET /categories
                ###
                # @let amount = {{account | path('$.limit')}}
                POST /accounts/{{account | path('$.id')}}/contracts

                {"amount": {{amount}}, "owner": "{{owner | path('$.id')}}", "category": "{{categories | path('$.id')}}"}
                """);
        final HttpClient httpClient = HttpClient.newHttpClient();

        final ScenarioSession session = ScenarioSession.open(scenario, Map.of(),
                new ApiClient(httpClient, vuestra.environment(),
                        new KeycloakTokenProvider(httpClient, vuestra.environment())),
                Calls.SKIP);
        final FeedRequest request = session.next(0);

        assertThat(session.skippedCalls()).extracting(ScenarioCall::scenario)
                .containsExactly("account");
        assertThat(vuestra.requests()).extracting(Received::path).containsExactly("/categories");
        assertThat(request.complete()).isFalse();
        assertThat(request.url()).isEqualTo("/accounts/{{account | path('$.id')}}/contracts");
        assertThat(request.body()).isEqualTo("{\"amount\": {{amount}}, \"owner\": "
                + "\"{{owner | path('$.id')}}\", \"category\": \"x1\"}");
    }

    @Test
    void createsCompleteRequestsWithoutCalls() throws Exception {
        final Scenario scenario = Scenario.parse("persons", "test", """
                POST /persons

                {"name": "{{$random.name.lastName}}"}
                """);
        final HttpClient httpClient = HttpClient.newHttpClient();

        final ScenarioSession session = ScenarioSession.open(scenario, Map.of(),
                new ApiClient(httpClient, vuestra.environment(),
                        new KeycloakTokenProvider(httpClient, vuestra.environment())),
                Calls.SKIP);

        assertThat(session.skippedCalls()).isEmpty();
        assertThat(session.next(0).complete()).isTrue();
    }
}
