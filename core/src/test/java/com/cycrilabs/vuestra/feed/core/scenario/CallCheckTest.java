package com.cycrilabs.vuestra.feed.core.scenario;

import static com.cycrilabs.vuestra.feed.core.scenario.ScenarioRepository.UNGROUPED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.cycrilabs.vuestra.feed.core.scenario.Catalog.Problem;

class CallCheckTest {
    private static final String PERSONS = """
            # @param type required Type of the persons
            # @param size default=10 Page size
            POST /persons
            """;
    private static final String SEED = """
            # @call accounts
            """;

    @TempDir
    Path directory;

    @Test
    void loadsScenariosWithValidCalls() throws Exception {
        write("people/persons.http", PERSONS);
        write("seed.http", """
                # @setup persons
                # @call persons -n 3 type=NATURAL
                ###
                # @call nested
                """);
        write("nested.http", """
                # @call persons type=LEGAL size=2
                """);

        final Catalog catalog = new ScenarioRepository(directory).load();

        assertThat(catalog.problems()).isEmpty();
        assertThat(catalog.scenarios()).extracting(Scenario::id)
                .containsExactly("persons", "nested", "seed");
    }

    @Test
    void reportsInvalidCallsAsProblems() throws Exception {
        write("persons.http", PERSONS);
        write("unknown.http", "# @call nobody\n");
        write("parameter.http", "# @call persons type=X colour=blue\n");
        write("required.http", "###\n# @call persons\n");
        write("count.http", "# @call seed -n 2\n");
        write("seed.http", SEED);
        write("accounts.http", "GET /accounts\n");
        write("broken.http", "FETCH /x\n");
        write("calls-broken.http", "# @call broken\n");
        write("calls-unknown.http", "# @call unknown\n");

        final Catalog catalog = new ScenarioRepository(directory).load();

        assertThat(catalog.scenarios()).extracting(Scenario::id)
                .containsExactly("accounts", "persons", "seed");
        assertThat(catalog.problems()).extracting(Problem::id, Problem::message)
                .contains(
                        tuple("unknown",
                                "Scenario 'unknown' (%s): Line 1: cannot call 'nobody': Unknown "
                                        .formatted(directory.resolve("unknown.http"))
                                        + "scenario 'nobody', known scenarios: [accounts, "
                                        + "calls-broken, calls-unknown, count, parameter, "
                                        + "persons, required, seed, unknown]"),
                        tuple("parameter",
                                "Scenario 'parameter' (%s): Line 1: scenario 'persons' has no "
                                        .formatted(directory.resolve("parameter.http"))
                                        + "parameter 'colour', known parameters: [size, type]"),
                        tuple("required",
                                "Scenario 'required' (%s): Line 2: scenario 'persons' requires "
                                        .formatted(directory.resolve("required.http"))
                                        + "the parameter 'type' (Type of the persons)"),
                        tuple("count",
                                "Scenario 'count' (%s): Line 1: 'seed' is a playbook and runs "
                                        .formatted(directory.resolve("count.http"))
                                        + "once, remove -n"));
        assertThat(problem(catalog, "calls-broken"))
                .contains("Line 1: cannot call 'broken': Scenario 'broken'")
                .contains("Line 1: expected a request like");
        assertThat(problem(catalog, "calls-unknown"))
                .contains("Line 1: cannot call 'unknown': Scenario 'unknown'")
                .contains("cannot call 'nobody'");
    }

    @Test
    void reportsCycles() throws Exception {
        write("a.http", "# @call b\n");
        write("b.http", "# @call c\n");
        write("c.http", "### Comes back\n# @call a\n");
        write("self.http", "# @call self\n");
        write("caller.http", "# @call a\n");

        final Catalog catalog = new ScenarioRepository(directory).load();

        assertThat(catalog.scenarios()).isEmpty();
        assertThat(problem(catalog, "a")).endsWith(
                "Line 2: calling 'a' makes a cycle: a → b → c → a");
        assertThat(problem(catalog, "c")).endsWith(
                "Line 1: calling 'c' makes a cycle: c → a → b → c");
        assertThat(problem(catalog, "self")).endsWith(
                "Line 1: calling 'self' makes a cycle: self → self");
        assertThat(problem(catalog, "caller")).endsWith(
                "Line 2: calling 'a' makes a cycle: a → b → c → a");
    }

    @Test
    void checksScenariosThatAreSavedOrResolvedFromAFile(@TempDir final Path elsewhere)
            throws Exception {
        write("persons.http", PERSONS);
        final ScenarioRepository repository = new ScenarioRepository(directory);

        assertThatThrownBy(() -> repository.save("seed", UNGROUPED, SEED))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Line 1: cannot call 'accounts': Unknown scenario");
        assertThat(repository.exists("seed")).isFalse();
        assertThatThrownBy(() -> repository.save("persons", UNGROUPED, "# @call persons\n"))
                .hasMessageContaining("calling 'persons' makes a cycle: persons → persons");

        final Path outside = Files.writeString(elsewhere.resolve("seed.http"),
                "# @call persons type=NATURAL\n");
        assertThat(repository.resolve(outside.toString()).isPlaybook()).isTrue();
        Files.writeString(outside, "# @call persons\n");
        assertThatThrownBy(() -> repository.resolve(outside.toString()))
                .hasMessageContaining("requires the parameter 'type'");
    }

    private static String problem(final Catalog catalog, final String id) {
        return catalog.problems().stream()
                .filter(problem -> problem.id().equals(id))
                .findFirst()
                .orElseThrow()
                .message();
    }

    private void write(final String path, final String content) throws Exception {
        final Path file = directory.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
