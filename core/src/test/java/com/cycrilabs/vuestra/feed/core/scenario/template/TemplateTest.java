package com.cycrilabs.vuestra.feed.core.scenario.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.cycrilabs.vuestra.feed.core.http.Json;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;

import net.datafaker.Faker;

class TemplateTest {
    private static final String PERSONS = """
            {"content": [
              {"id": "p1", "type": "LEGAL", "address": {"city": "Berlin"}},
              {"id": "p2", "type": "NATURAL", "address": {"city": "Hamburg"}},
              {"id": "p3", "type": "NATURAL", "age": 42}
            ]}""";

    private final Faker faker = new Faker();
    private final Map<String, Object> variables = new HashMap<>(Map.of(
            "name", "O'Connor \"Jr\"",
            "account-id", "dc8214da",
            "amount", new BigDecimal("12.50"),
            "persons", json(PERSONS)));

    @Test
    void fillsInVariablesAndFunctions() {
        assertThat(render("/accounts/{{account-id}}/runs/{{$runTag}}-{{ $sequence }}"))
                .isEqualTo("/accounts/dc8214da/runs/ab12-7");
        assertThat(render("{{$unique | upper}}")).isEqualTo("AB127");
        assertThat(render("{{$uuid}}")).matches("[0-9a-f-]{36}");
        assertThat(render("{{$today}}")).isEqualTo(LocalDate.now(ZoneOffset.UTC).toString());
    }

    @Test
    void callsTheFaker() {
        assertThat(render("{{$random.name.firstName}}")).isNotBlank();
        assertThat(render("{{$random.number.numberBetween(5, 6)}}")).isEqualTo("5");
        assertThat(render("{{$random.expression(\"#{numerify '###'}\")}}")).matches("\\d{3}");
    }

    @Test
    void generatesRandomValuesWithinTheirBounds() {
        IntStream.range(0, 200).forEach(i -> {
            assertThat(Long.parseLong(render("{{$random.integer(3, 5)}}"))).isBetween(3L, 4L);
            assertThat(new BigDecimal(render("{{$random.float(1, 2) | round(2)}}")))
                    .isBetween(BigDecimal.ONE, new BigDecimal("2.00"));
            assertThat(render("{{$random.oneOf('a', 'b')}}")).isIn("a", "b");
            assertThat(LocalDate.parse(render("{{$random.date('2025-01-30', '2025-02-01')}}")))
                    .isBetween(LocalDate.of(2025, 1, 30), LocalDate.of(2025, 2, 1));
            final String dateTime = render("{{$random.dateTime('2025-01-01', '2025-01-01')}}");
            // Whole seconds, as APIs often reject fractions
            assertThat(dateTime).matches("2025-01-01T\\d{2}:\\d{2}:\\d{2}");
            assertThat(LocalDateTime.parse(dateTime).toLocalDate())
                    .isEqualTo(LocalDate.of(2025, 1, 1));
        });
        assertThat(render("{{$random.alphabetic(8)}}")).matches("[A-Za-z]{8}");
        assertThat(render("{{$random.hexadecimal(6)}}")).matches("[0-9a-f]{6}");
        assertThatThrownBy(() -> render("{{$random.dateTime('2025-02-01', '2025-01-01')}}"))
                .hasMessageContaining("2025-02-01 is after 2025-01-01");
    }

    @Test
    void appliesFilters() {
        assertThat(render("{{name | slug}}")).isEqualTo("oconnorjr");
        assertThat(render("{{name | letters(3)}}")).isEqualTo("OCO");
        assertThat(render("{{'123' | letters(3, 'PRJ')}}")).isEqualTo("PRJ");
        assertThat(render("{{amount | round(1)}}")).isEqualTo("12.5");
        assertThat(render("{{'2025-03-01' | minusDays(1)}}")).isEqualTo("2025-02-28");
        assertThat(render("{{'a b&c' | urlencode}}")).isEqualTo("a%20b%26c");
        assertThat(render("{{missing | default('fallback')}}")).isEqualTo("fallback");
        assertThat(render("{{name | default('fallback') | lower}}")).isEqualTo("o'connor \"jr\"");
    }

    @Test
    void selectsFromJsonWithPaths() {
        assertThat(render("{{persons | path('$.content[0].id')}}")).isEqualTo("p1");
        assertThat(render("{{persons | path('$.content[-1].age')}}")).isEqualTo("42");
        assertThat(render("{{persons | path('$.content[*].id')}}")).isEqualTo("[\"p1\",\"p2\",\"p3\"]");
        assertThat(render("{{persons | path(\"$['content'][1]['address'].city\")}}"))
                .isEqualTo("Hamburg");
        assertThat(render("{{persons | path('$.content[?(@.type == \"LEGAL\")].id') | pick}}"))
                .isEqualTo("p1");
        assertThat(render("{{persons | path('$.content[?(@.age == 42)].id') | pick(0)}}"))
                .isEqualTo("p3");
        assertThat(render("{{persons | path('$.content[?(@.address.city != null)].id') | pick(-1)}}"))
                .isEqualTo("p2");
        assertThat(render("{{persons | path('$.nothing')}}")).isEmpty();
        IntStream.range(0, 50).forEach(i -> assertThat(render(
                "{{persons | path('$.content[?(@.type != \"LEGAL\")].id') | pick}}")).isIn("p2", "p3"));
    }

    @Test
    void escapesValuesForJsonStringsButNotRawJson() {
        variables.put("missing", null);

        final String json = Template.parse("""
                {"name": "{{name}}", "amount": {{amount}}, "nothing": {{missing | json}},
                 "id": {{account-id | json}}, "first": {{persons | path('$.content[0]')}},
                 "ids": {{persons | path('$.content[*].id') | json}}}""", 1)
                .render(scope(), Escaping.JSON);

        final JsonNode node = json(json);
        assertThat(node.get("name").asText()).isEqualTo("O'Connor \"Jr\"");
        assertThat(node.get("amount").decimalValue()).isEqualByComparingTo("12.50");
        assertThat(node.get("nothing").isNull()).isTrue();
        assertThat(node.get("id").asText()).isEqualTo("dc8214da");
        assertThat(node.at("/first/id").asText()).isEqualTo("p1");
        assertThat(node.get("ids")).hasSize(3);
    }

    @Test
    void evaluatesSinglePlaceholdersToTypedValues() {
        assertThat(Template.parse("{{amount}}", 1).evaluate(scope())).isEqualTo(new BigDecimal("12.50"));
        assertThat(Template.parse("{{persons | path('$.content')}}", 1).evaluate(scope()))
                .isInstanceOf(JsonNode.class);
        assertThat(Template.parse("x{{amount}}", 1).evaluate(scope())).isEqualTo("x12.50");
    }

    @Test
    void reportsSyntaxErrorsWithTheirLine() {
        assertThatThrownBy(() -> Template.parse("a\nb {{name", 5))
                .hasMessage("Line 6: '{{' is not closed with '}}'");
        assertThatThrownBy(() -> Template.parse("{\n\n  \"x\": {{name |}}", 10))
                .hasMessageStartingWith("Line 12: {{name |}}: Expected a filter name");
        assertThatThrownBy(() -> Template.parse("{{persons | path('$.content[')}}", 1)
                .validate(Set.of("persons")))
                .hasMessageContaining("Invalid JSON path");
    }

    @Test
    void reportsUnknownNamesWhenValidated() {
        assertThatThrownBy(() -> Template.parse("{{nmae}}", 3).validate(Set.of("name")))
                .hasMessage("Line 3: {{nmae}}: Unknown variable 'nmae', known variables: [name]");
        assertThatThrownBy(() -> Template.parse("{{$random.nmae.firstName}}", 1).validate(Set.of()))
                .hasMessageContaining("The faker has no provider 'nmae'");
        assertThatThrownBy(() -> Template.parse("{{$random.name.frstName}}", 1).validate(Set.of()))
                .hasMessageContaining("has no method 'frstName' with 0 arguments");
        assertThatThrownBy(() -> Template.parse("{{$random.integer(1, 2, 3)}}", 1).validate(Set.of()))
                .hasMessageContaining("'$random.integer' takes 0 to 2 arguments, got 3");
        assertThatThrownBy(() -> Template.parse("{{$nope}}", 1).validate(Set.of()))
                .hasMessageContaining("Unknown function '$nope'");
        assertThatThrownBy(() -> Template.parse("{{name | shout}}", 1).validate(Set.of("name")))
                .hasMessageContaining("Unknown filter 'shout'");
    }

    @Test
    void reportsEvaluationErrorsWithTheirLine() {
        assertThatThrownBy(() -> render("\n{{persons | path('$.none[*]') | pick}}"))
                .hasMessage("Line 2: {{persons | path('$.none[*]') | pick}}: "
                        + "Nothing to pick from, the array is empty");
        assertThatThrownBy(() -> render("{{name | round(2)}}"))
                .hasMessageContaining("Expected a number");
    }

    private String render(final String template) {
        variables.putIfAbsent("missing", null);
        final Template parsed = Template.parse(template, 1);
        parsed.validate(variables.keySet());
        return parsed.render(scope(), Escaping.NONE);
    }

    private Scope scope() {
        return new Scope(faker, "ab12", 7, variables);
    }

    private static JsonNode json(final String json) {
        try {
            return Json.MAPPER.readTree(json);
        } catch (final JsonProcessingException e) {
            throw new AssertionError(json, e);
        }
    }
}
