package com.cycrilabs.vuestra.feed.core.scenario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;

import com.cycrilabs.vuestra.feed.core.http.Json;
import com.cycrilabs.vuestra.feed.core.scenario.template.Scope;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;

import net.datafaker.Faker;

/**
 * The scenarios that replaced the Java ones create the same requests.
 */
class BundledScenariosTest {
    private static final String ACCOUNT_ID = "dc8214da-60ec-4278-a8b2-07b6355662a6";
    private static final String CATEGORY_ID = "11111111-60ec-4278-a8b2-07b6355662a6";

    private final Catalog catalog = new ScenarioRepository(Path.of("target/no-scenarios")).load();
    private final Faker faker = new Faker();

    @Test
    void areAllAvailable() {
        assertThat(catalog.scenarios()).extracting(Scenario::id)
                .containsExactly("persons", "projects", "transactions");
        assertThat(catalog.scenarios()).allSatisfy(scenario -> {
            assertThat(scenario.isBundled()).isTrue();
            assertThat(scenario.description()).isNotBlank();
        });
        assertThat(catalog.problems()).isEmpty();
        assertThatThrownBy(() -> catalog.get("unicorns")).hasMessageContaining("known scenarios");
    }

    @Test
    void personsHaveUniqueValidEmails() {
        final List<FeedRequest> requests = generate("persons", Map.of(), 300);

        assertThat(requests).allSatisfy(request -> {
            assertThat(request.method()).isEqualTo("POST");
            assertThat(request.url()).isEqualTo("/business/command/persons");
            assertThat(request.header("content-type")).isEqualTo("application/json");
        });
        final List<JsonNode> persons = requests.stream().map(BundledScenariosTest::data).toList();
        assertThat(persons).allSatisfy(person -> {
            assertThat(person.get("personType").asText()).isEqualTo("NATURAL");
            assertThat(person.get("firstName").asText()).isNotBlank();
            assertThat(person.get("lastName").asText()).isNotBlank();
        });
        assertThat(persons).extracting(person -> person.get("email").asText())
                .doesNotHaveDuplicates()
                .allMatch(email -> email.matches("[a-z0-9]+\\.[a-z0-9]+\\.ab12\\d+@cycrilabs\\.com"));
    }

    @Test
    void personsUseTheGivenEmailDomain() {
        final JsonNode person = data(generate("persons", Map.of("email-domain", "example.org"), 1)
                .getFirst());

        assertThat(person.get("email").asText()).endsWith("@example.org");
    }

    @Test
    void projectsHaveUniqueAlphanumericPatternIds() {
        final List<JsonNode> projects = generate("projects", Map.of(), 300).stream()
                .map(BundledScenariosTest::data)
                .toList();

        assertThat(projects).extracting(payload -> payload.at("/identifierDefinition/patternId")
                        .asText())
                .doesNotHaveDuplicates()
                .allMatch(patternId -> patternId.matches("[A-Z]{1,3}AB12\\d+"));
        assertThat(projects).allSatisfy(payload -> {
            assertThat(payload.at("/identifierDefinition/pattern"))
                    .isEqualTo(payload.at("/identifierDefinition/patternId"));
            assertThat(payload.at("/project/state").asText())
                    .isIn("ACTIVE", "INACTIVE", "ARCHIVED");
            assertThat(payload.at("/project/type").asText())
                    .isIn("SOFTWARE", "MARKETING", "BUSINESS");
            assertThat(payload.at("/project/title").asText()).isNotBlank();
        });
    }

    @Test
    void transactionsAreBookedIntoTheAccountWithinTheDateRange() {
        final Map<String, String> parameters = Map.of("account-id", ACCOUNT_ID, "category-id",
                CATEGORY_ID, "from", "2025-01-01", "to", "2025-03-31");

        final List<FeedRequest> requests = generate("transactions", parameters, 50);

        assertThat(requests).allSatisfy(request -> {
            assertThat(request.url()).isEqualTo(
                    "/business/command/accounting/accounts/" + ACCOUNT_ID + "/transactions");
            final JsonNode transaction = data(request);
            assertThat(LocalDateTime.parse(transaction.get("issueDate").asText()))
                    .isBetween(LocalDateTime.of(2025, 1, 1, 0, 0),
                            LocalDateTime.of(2025, 3, 31, 23, 59, 59, 999_999_999));
            assertThat(transaction.get("status").asText()).isEqualTo("FINAL");
            assertThat(transaction.get("categoryId").asText()).isEqualTo(CATEGORY_ID);
            final BigDecimal amount = transaction.get("amount").decimalValue();
            assertThat(amount.scale()).isLessThanOrEqualTo(2);
            assertThat(amount).isBetween(new BigDecimal("30"), new BigDecimal("130"));
            assertThat(transaction.get("items")).singleElement().satisfies(item -> {
                assertThat(item.get("amount").decimalValue()).isEqualByComparingTo(amount);
                assertThat(item.get("description")).isEqualTo(transaction.get("description"));
            });
        });
    }

    @Test
    void transactionsWithoutCategoryHaveNone() {
        final JsonNode transaction = data(generate("transactions",
                Map.of("account-id", ACCOUNT_ID), 1).getFirst());

        assertThat(transaction.get("categoryId").isNull()).isTrue();
    }

    @Test
    void transactionsDefaultToTheLast90Days() {
        final Map<String, String> resolved = catalog.get("transactions")
                .resolveParameters(Map.of("account-id", ACCOUNT_ID));

        assertThat(LocalDate.parse(resolved.get("to"))).isEqualTo(LocalDate.now(ZoneOffset.UTC));
        assertThat(LocalDate.parse(resolved.get("to")))
                .isEqualTo(LocalDate.parse(resolved.get("from")).plusDays(90));
        assertThat(resolved).doesNotContainKey("category-id");
    }

    @Test
    void transactionParametersAreValidated() {
        final Scenario scenario = catalog.get("transactions");

        assertThatThrownBy(() -> scenario.resolveParameters(Map.of("account-id", "nope")))
                .hasMessageContaining("must be a UUID");
        assertThatThrownBy(() -> scenario.resolveParameters(
                Map.of("account-id", ACCOUNT_ID, "from", "01.02.2025")))
                .hasMessageContaining("must be a date");
        assertThatThrownBy(() -> scenario.resolveParameters(Map.of()))
                .hasMessage("Scenario 'transactions' requires the parameter 'account-id' "
                        + "(ID of the account to book into)");
        assertThatThrownBy(() -> scenario.resolveParameters(Map.of("colour", "blue")))
                .hasMessageContaining("Unknown parameter 'colour'");
    }

    @Test
    void transactionsCannotBeCreatedWhenFromIsAfterTo() {
        final Map<String, String> parameters = Map.of("account-id", ACCOUNT_ID, "from",
                "2025-02-01", "to", "2025-01-01");

        assertThatThrownBy(() -> generate("transactions", parameters, 1))
                .hasMessageContaining("2025-02-01 is after 2025-01-01");
    }

    private List<FeedRequest> generate(final String id, final Map<String, String> given,
            final int count) {
        final Scenario scenario = catalog.get(id);
        final Map<String, String> parameters = scenario.resolveParameters(given);
        final Map<String, Object> variables = new HashMap<>();
        scenario.parameters().forEach(parameter -> variables.put(parameter.name(),
                parameters.get(parameter.name())));
        return LongStream.range(0, count)
                .mapToObj(sequence -> scenario.next(new Scope(faker, "ab12", sequence, variables)))
                .toList();
    }

    private static JsonNode data(final FeedRequest request) {
        try {
            return Json.MAPPER.readTree(request.body()).get("data");
        } catch (final JsonProcessingException e) {
            throw new AssertionError(request.body(), e);
        }
    }
}
