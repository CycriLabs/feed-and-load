package com.cycrilabs.vuestra.feed.core.scenario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.util.Map;
import java.util.OptionalInt;

import org.junit.jupiter.api.Test;

import com.cycrilabs.vuestra.feed.core.http.Json;
import com.cycrilabs.vuestra.feed.core.scenario.template.Scope;

import net.datafaker.Faker;

class ScenarioCallParserTest {
    @Test
    void parsesCallsAmongTheSetupRequests() {
        final Scenario scenario = Scenario.parse("contracts", "contracts.http", """
                # @param currency default=EUR

                ### Seeds persons
                # @setup persons
                # @call create-person -n 20

                ### Seeds an account, without binding it
                # @let owner = {{persons | pick(0) | path('$.id')}}
                # @call create-account owner-id={{owner}} currency={{currency}} name="A {{owner}}" note='x y'

                ###
                # @setup accounts
                GET /accounts

                ###
                POST /contracts/{{persons | pick(-1) | path('$.id')}}
                """);

        assertThat(scenario.isPlaybook()).isFalse();
        assertThat(scenario.setups()).extracting(Step::setupName, Step::line)
                .containsExactly(tuple("persons", 5),
                        tuple(null, 9),
                        tuple("accounts", 13));
        assertThat(scenario.calls()).extracting(ScenarioCall::scenario, ScenarioCall::count)
                .containsExactly(tuple("create-person",
                                OptionalInt.of(20)),
                        tuple("create-account", OptionalInt.empty()));
        assertThat(scenario.calls().getFirst().records()).isEqualTo(20);
        assertThat(scenario.calls().getLast().records()).isEqualTo(1);

        final Scope scope = new Scope(new Faker(), "ab12", 0, Map.of("currency", "CHF",
                "persons", Json.MAPPER.createArrayNode()
                        .add(Json.MAPPER.createObjectNode().put("id", "p1"))));
        assertThat(scenario.calls().getLast().render(scope)).containsExactly(
                Map.entry("owner-id", "p1"), Map.entry("currency", "CHF"),
                Map.entry("name", "A p1"), Map.entry("note", "x y"));
    }

    @Test
    void readsAScenarioWithoutARecordRequestAsAPlaybook() {
        final Scenario scenario = Scenario.parse("seed", "seed.http", """
                # @description Seeds everything
                # @call create-person -n 5
                ###
                # @setup accounts
                # @call create-account
                """);

        assertThat(scenario.isPlaybook()).isTrue();
        assertThat(scenario.request()).isEmpty();
        assertThat(scenario.calls()).extracting(ScenarioCall::scenario)
                .containsExactly("create-person", "create-account");
        assertThatThrownBy(() -> scenario.next(new Scope(new Faker(), "", 0, Map.of())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("'seed' is a playbook, it has no request for records");
    }

    @Test
    void reportsProblemsWithTheLine() {
        assertProblem("""
                # @call persons
                POST /contracts
                """, "Line 2: a block with @call has no request, separate the request with ###");
        assertProblem("""
                # @call persons
                # @call accounts
                """, "Line 2: a block can only have one @call, separate them with ###");
        assertProblem("""
                # @call persons -n 0
                """, "Line 1: -n needs a number of records of at least 1, got '0'");
        assertProblem("""
                # @call persons -n many
                """, "Line 1: -n needs a number of records of at least 1, got 'many'");
        assertProblem("""
                # @call persons size
                """, "Line 1: expected an argument like 'name=value' but got 'size'");
        assertProblem("""
                # @call persons a=1 a=2
                """, "Line 1: the argument 'a' is given twice");
        assertProblem("""
                # @call ../persons
                """, "Line 1: Invalid scenario id '../persons'");
        assertProblem("""
                # @call
                """, "Line 1: expected '@call SCENARIO [-n N] [NAME=VALUE …]'");
        assertProblem("""
                # @call persons name={{nme}}
                """, "Line 1: {{nme}}: Unknown variable 'nme'");
        assertProblem("""
                # @call persons name="unclosed
                """, "Line 1: the value is missing its closing \"");
        assertProblem("""
                # @setup persons
                # @call persons
                ###
                # @setup persons
                GET /persons
                """, "Line 4: 'persons' is already defined");
    }

    private static void assertProblem(final String source, final String message) {
        assertThatThrownBy(() -> Scenario.parse("broken", "broken.http", source))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Scenario 'broken' (broken.http): ")
                .hasMessageContaining(message);
    }
}
