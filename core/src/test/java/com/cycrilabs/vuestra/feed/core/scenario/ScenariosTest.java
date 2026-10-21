package com.cycrilabs.vuestra.feed.core.scenario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;

import com.cycrilabs.vuestra.accounting.api.transactions.entity.CreateTransactionDTO;
import com.cycrilabs.vuestra.bpm.api.processes.entity.ProcessRequestDTO;
import com.cycrilabs.vuestra.feed.core.http.Json;
import com.cycrilabs.vuestra.feed.core.scenario.persons.PersonsScenario;
import com.cycrilabs.vuestra.feed.core.scenario.projects.ProjectsScenario;
import com.cycrilabs.vuestra.feed.core.scenario.transactions.TransactionsScenario;
import com.cycrilabs.vuestra.orchestrator.api.business.command.projects.entity.CreateProjectPayloadDTO;
import com.cycrilabs.vuestra.persons.api.persons.entity.CreatePersonDTO;
import com.fasterxml.jackson.databind.JsonNode;

import net.datafaker.Faker;

class ScenariosTest {
    private static final String ACCOUNT_ID = "dc8214da-60ec-4278-a8b2-07b6355662a6";

    private final Faker faker = new Faker();

    @Test
    void personsHaveUniqueValidEmails() {
        final PersonsScenario scenario = new PersonsScenario();

        final List<String> emails = generate(scenario, Map.of(), 300).stream()
                .map(request -> (CreatePersonDTO) data(request))
                .map(CreatePersonDTO::getEmail)
                .toList();

        assertThat(emails).doesNotHaveDuplicates()
                .allMatch(email -> email.matches("[a-z0-9]+\\.[a-z0-9]+\\.ab12\\d+@cycrilabs\\.com"));
    }

    @Test
    void personsUseTheGivenEmailDomain() {
        final CreatePersonDTO person = (CreatePersonDTO) data(
                generate(new PersonsScenario(), Map.of("email-domain", "example.org"), 1).getFirst());

        assertThat(person.getEmail()).endsWith("@example.org");
    }

    @Test
    void projectsHaveUniqueAlphanumericPatternIds() {
        final List<String> patternIds = generate(new ProjectsScenario(), Map.of(), 300).stream()
                .map(request -> (CreateProjectPayloadDTO) data(request))
                .map(payload -> payload.getIdentifierDefinition().getPatternId())
                .toList();

        assertThat(patternIds).doesNotHaveDuplicates()
                .allMatch(patternId -> patternId.matches("[A-Z]{1,3}AB12\\d+"));
    }

    @Test
    void transactionsAreBookedIntoTheAccountWithinTheDateRange() {
        final Map<String, String> parameters = Map.of("account-id", ACCOUNT_ID, "from",
                "2025-01-01", "to", "2025-03-31");

        final List<FeedRequest> requests = generate(new TransactionsScenario(), parameters, 50);

        assertThat(requests).allSatisfy(request -> {
            assertThat(request.path()).isEqualTo(
                    "/business/command/accounting/accounts/" + ACCOUNT_ID + "/transactions");
            final CreateTransactionDTO transaction = (CreateTransactionDTO) data(request);
            assertThat(transaction.getIssueDate())
                    .isBetween(LocalDateTime.of(2025, 1, 1, 0, 0),
                            LocalDateTime.of(2025, 3, 31, 23, 59, 59, 999_999_999));
            assertThat(transaction.getItems()).singleElement()
                    .satisfies(item -> assertThat(item.getAmount())
                            .isEqualByComparingTo(transaction.getAmount()));
            assertThat(transaction.getAmount().scale()).isEqualTo(2);
        });
    }

    @Test
    void transactionsDefaultToTheLast90Days() {
        final Map<String, String> resolved = new TransactionsScenario()
                .resolveParameters(Map.of("account-id", ACCOUNT_ID));

        assertThat(LocalDate.parse(resolved.get("to")))
                .isEqualTo(LocalDate.parse(resolved.get("from")).plusDays(90));
    }

    @Test
    void transactionParametersAreValidated() {
        final TransactionsScenario scenario = new TransactionsScenario();

        assertThatThrownBy(() -> scenario.resolveParameters(Map.of("account-id", "nope")))
                .hasMessageContaining("must be a UUID");
        assertThatThrownBy(() -> scenario.resolveParameters(
                Map.of("account-id", ACCOUNT_ID, "from", "2025-02-01", "to", "2025-01-01")))
                .hasMessageContaining("is after");
        assertThatThrownBy(() -> scenario.resolveParameters(
                Map.of("account-id", ACCOUNT_ID, "from", "01.02.2025")))
                .hasMessageContaining("must be a date");
    }

    @Test
    void requestsSerializeDatesAsIsoStrings() throws Exception {
        final FeedRequest request = generate(new TransactionsScenario(),
                Map.of("account-id", ACCOUNT_ID), 1).getFirst();

        final JsonNode json = Json.MAPPER.readTree(Json.write(request.body()));

        assertThat(json.at("/data/issueDate").isTextual()).isTrue();
        assertThat(json.at("/data/status").asText()).isEqualTo("FINAL");
        assertThat(json.has("metadata")).isTrue();
    }

    @Test
    void slugsDropEverythingButAsciiLettersAndDigits() {
        assertThat(Slugs.alphanumeric("O'Connor-Müller Jr.")).isEqualTo("oconnormullerjr");
        assertThat(Slugs.letterPrefix("3M & Söhne", 3, "PRJ")).isEqualTo("MSO");
        assertThat(Slugs.letterPrefix("123", 3, "PRJ")).isEqualTo("PRJ");
    }

    @Test
    void everyScenarioIsRegisteredUnderItsId() {
        assertThat(Scenarios.all()).extracting(Scenario::id)
                .containsExactly("persons", "projects", "transactions");
        assertThat(Scenarios.get("projects")).isInstanceOf(ProjectsScenario.class);
        assertThatThrownBy(() -> Scenarios.get("unicorns"))
                .hasMessageContaining("known scenarios");
    }

    private List<FeedRequest> generate(final Scenario scenario, final Map<String, String> given,
            final int count) {
        final Map<String, String> parameters = scenario.resolveParameters(given);
        return LongStream.range(0, count)
                .mapToObj(sequence -> scenario.next(
                        new ScenarioContext(faker, "ab12", sequence, parameters)))
                .toList();
    }

    private static Object data(final FeedRequest request) {
        return ((ProcessRequestDTO<?>) request.body()).getData();
    }
}
