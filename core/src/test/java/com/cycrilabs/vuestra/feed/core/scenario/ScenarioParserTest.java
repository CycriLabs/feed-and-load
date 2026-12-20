package com.cycrilabs.vuestra.feed.core.scenario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.cycrilabs.vuestra.feed.core.http.Json;
import com.cycrilabs.vuestra.feed.core.scenario.template.Scope;

import net.datafaker.Faker;

class ScenarioParserTest {
    @Test
    void readsTheFormatOfTheIntellijHttpClient() {
        final Scenario scenario = Scenario.parse("contracts", "contracts.http", """
                # Free comments are ignored, so are IntelliJ's own tags
                # @description Creates contracts
                // @param account-id required uuid ID of the account
                # @param holder-type default=NATURAL Type of the holders
                # @param note default="a b" Note with spaces
                # @param since date default={{$today | minusDays(30)}} Start of the contracts

                ### Persons
                # @name persons
                # @setup persons
                GET {{apiUrl}}/business/query/persons?type={{holder-type}} HTTP/1.1
                Accept: application/json

                ### A contract per record
                # @no-log
                # @let holder = {{persons | path('$[*].id') | pick}}
                POST /business/command/accounts/{{account-id}}/contracts
                Content-Type: application/json
                # A comment between headers
                X-Holder: {{holder}}


                {
                  "holder": "{{holder}}",
                  "since": "{{since}}",
                  "note": "{{note}}"
                }

                <> 2026-10-22T120000.200.json
                """);

        assertThat(scenario.id()).isEqualTo("contracts");
        assertThat(scenario.description()).isEqualTo("Creates contracts");
        assertThat(scenario.origin()).isEqualTo("contracts.http");
        assertThat(scenario.parameters()).extracting(ScenarioParameter::name)
                .containsExactly("account-id", "holder-type", "note", "since");
        assertThat(scenario.parameters().getFirst().required()).isTrue();
        assertThat(scenario.parameters().getFirst().description()).isEqualTo("ID of the account");
        assertThat(scenario.parameters().get(1).defaultValue()).isEqualTo("NATURAL");
        assertThat(scenario.parameters().get(2).defaultValue()).isEqualTo("a b");
        assertThat(scenario.parameters().get(3).defaultValue())
                .isEqualTo("{{$today | minusDays(30)}}");

        assertThat(scenario.setups()).singleElement().isInstanceOfSatisfying(
                RequestTemplate.class, setup -> {
            assertThat(setup.setupName()).isEqualTo("persons");
            assertThat(setup.method()).isEqualTo("GET");
            assertThat(setup.line()).isEqualTo(11);
            assertThat(setup.body()).isNull();
        });

        final Map<String, String> parameters = scenario.resolveParameters(
                Map.of("account-id", "dc8214da-60ec-4278-a8b2-07b6355662a6"));
        final Map<String, Object> variables = new HashMap<>(parameters);
        variables.put("apiUrl", "http://localhost:3333");
        variables.put("persons",
                Json.MAPPER.createArrayNode().add(Json.MAPPER.createObjectNode().put("id", "p1")));

        final FeedRequest setup = ((RequestTemplate) scenario.setups().getFirst())
                .render(new Scope(new Faker(), "ab12", 0, variables));
        assertThat(setup.url())
                .isEqualTo("http://localhost:3333/business/query/persons?type=NATURAL");
        assertThat(setup.headers()).containsExactly(Map.entry("Accept", "application/json"));

        final FeedRequest request = scenario.next(new Scope(new Faker(), "ab12", 0, variables));
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.url()).isEqualTo(
                "/business/command/accounts/dc8214da-60ec-4278-a8b2-07b6355662a6/contracts");
        assertThat(request.headers()).containsExactly(
                Map.entry("Content-Type", "application/json"), Map.entry("X-Holder", "p1"));
        assertThat(request.body()).startsWith("{\n  \"holder\": \"p1\",\n  \"since\": \"20")
                .endsWith("\"note\": \"a b\"\n}");
    }

    @Test
    void resolvesAndValidatesParameters() {
        final Scenario scenario = Scenario.parse("transactions", "transactions.http", """
                # @param account-id required uuid ID of the account to book into
                # @param category-id uuid ID of the category
                # @param to date default={{$today}} Last issue date
                # @param from date default={{to | minusDays(90)}} First issue date
                POST /accounts/{{account-id}}/transactions
                """);
        final String accountId = "dc8214da-60ec-4278-a8b2-07b6355662a6";

        final Map<String, String> resolved = scenario.resolveParameters(
                Map.of("account-id", accountId));

        assertThat(LocalDate.parse(resolved.get("to"))).isEqualTo(LocalDate.now(ZoneOffset.UTC));
        assertThat(LocalDate.parse(resolved.get("from")))
                .isEqualTo(LocalDate.parse(resolved.get("to")).minusDays(90));
        assertThat(resolved).doesNotContainKey("category-id");
        assertThat(scenario.resolveParameters(Map.of("account-id", accountId, "to", "2025-03-31")))
                .containsEntry("from", "2024-12-31");

        assertThatThrownBy(() -> scenario.resolveParameters(Map.of("account-id", "nope")))
                .hasMessageContaining("must be a UUID");
        assertThatThrownBy(() -> scenario.resolveParameters(
                Map.of("account-id", accountId, "from", "01.02.2025")))
                .hasMessageContaining("must be a date");
        assertThatThrownBy(() -> scenario.resolveParameters(Map.of()))
                .hasMessage("Scenario 'transactions' requires the parameter 'account-id' "
                        + "(ID of the account to book into)");
        assertThatThrownBy(() -> scenario.resolveParameters(
                Map.of("account-id", accountId, "colour", "blue")))
                .hasMessageContaining("Unknown parameter 'colour'");
    }

    @Test
    void sendsTheFirstRequestWithoutSeparatorAndDefaultsToGet() {
        final Scenario scenario = Scenario.parse("ping", "ping.http", "/health\n");

        assertThat(scenario.request().orElseThrow().method()).isEqualTo("GET");
        assertThat(scenario.request().orElseThrow().body()).isNull();
        assertThat(scenario.description()).isEmpty();
    }

    @Test
    void doesNotEscapeBodiesThatAreNotJson() {
        final Scenario scenario = Scenario.parse("note", "note.http", """
                # @param text default='say "hi"'
                POST /notes
                Content-Type: text/plain

                {{text}}
                """);

        final FeedRequest request = scenario.next(new Scope(new Faker(), "ab12", 0,
                scenario.resolveParameters(Map.of())));

        assertThat(request.body()).isEqualTo("say \"hi\"");
    }

    @Test
    void rejectsBodiesThatAreNoLongerJson() {
        final Scenario scenario = Scenario.parse("broken", "broken.http", """
                POST /persons

                {"amount": {{$random.alphabetic(3)}}}
                """);

        assertThatThrownBy(() -> scenario.next(new Scope(new Faker(), "ab12", 0, Map.of())))
                .hasMessageContaining("The body of the request in line 1 is not valid JSON");
    }

    @Test
    void reportsProblemsWithTheirLine() {
        assertProblem("""
                # @param account-id required uuid
                POST /accounts/{{acount-id}}
                """, "Line 2: {{acount-id}}: Unknown variable 'acount-id'");
        assertProblem("""
                POST /persons
                Content-Type application/json
                """, "Line 2: expected a header like 'Content-Type: application/json'");
        assertProblem("""
                FETCH /persons
                """, "Line 1: expected a request like 'POST /business/command/persons'");
        assertProblem("""
                GET /persons

                > {% client.global.set("id", response.body.id) %}
                """, "Line 3: response handler scripts are not supported");
        assertProblem("""
                # @description Nothing to do
                """, "A scenario needs a request, sent for every record, or a @call");
        assertProblem("""
                POST /a
                ###
                POST /b
                """, "at most one request without @setup, sent for every record, but has 2: "
                + "in lines 1, 3");
        assertProblem("""
                # @param id required default=1
                POST /a
                """, "Line 1: parameter 'id' is required, so it cannot have a default");
        assertProblem("""
                # @param id
                # @let id = {{$uuid}}
                POST /a
                """, "Line 2: 'id' is already defined");
        assertProblem("""
                ### Uses the setup before it is requested
                POST /a/{{later}}
                ###
                # @setup later
                GET /b
                """, "Unknown variable 'later'");
        assertProblem("""
                # @param from default={{to}}
                # @param to default={{$today}}
                POST /a
                """, "Line 1: {{to}}: Unknown variable 'to'");
    }

    @Test
    void rejectsInvalidIds() {
        assertThatThrownBy(() -> Scenario.parse("../evil", "x", "GET /"))
                .hasMessageContaining("Invalid scenario id '../evil'");
    }

    private static void assertProblem(final String source, final String message) {
        assertThatThrownBy(() -> Scenario.parse("broken", "broken.http", source))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Scenario 'broken' (broken.http): ")
                .hasMessageContaining(message);
    }
}
