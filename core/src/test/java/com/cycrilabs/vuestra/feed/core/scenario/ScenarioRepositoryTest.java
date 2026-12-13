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

class ScenarioRepositoryTest {
    private static final String PING = """
            # @description Pings
            GET /health
            """;

    @TempDir
    Path directory;

    @Test
    void hasNoScenariosWithoutADirectory() {
        final ScenarioRepository repository = new ScenarioRepository(directory.resolve("none"));

        assertThat(repository.load().scenarios()).isEmpty();
        assertThat(repository.groups()).isEmpty();
        assertThatThrownBy(() -> repository.resolve("persons"))
                .hasMessage("Unknown scenario 'persons', known scenarios: []");
    }

    @Test
    void readsTheScenarioFiles() throws Exception {
        Files.writeString(directory.resolve("ping.http"), PING);
        Files.writeString(directory.resolve("persons.http"), PING.replace("Pings", "My persons"));
        Files.writeString(directory.resolve("notes.txt"), "ignored");
        final ScenarioRepository repository = new ScenarioRepository(directory);

        final Catalog catalog = repository.load();

        assertThat(catalog.scenarios()).extracting(Scenario::id)
                .containsExactly("persons", "ping");
        assertThat(catalog.get("persons").description()).isEqualTo("My persons");
        assertThat(catalog.get("persons").origin())
                .isEqualTo(directory.resolve("persons.http").toString());
        assertThat(catalog.group(catalog.get("persons"))).isEqualTo(UNGROUPED);
        assertThat(catalog.hasGroups()).isFalse();
        assertThat(catalog.problems()).isEmpty();
    }

    @Test
    void readsTheFoldersAsGroups() throws Exception {
        write("ping.http", PING);
        write("policies/policy-1000.http", PING);
        write("policies/deeper/ignored.http", PING);
        write("accounting/transactions.http", PING);
        write("empty/notes.txt", "");
        write(".git/hidden.http", PING);
        final ScenarioRepository repository = new ScenarioRepository(directory);

        final Catalog catalog = repository.load();

        assertThat(repository.groups()).containsExactly("accounting", "empty", "policies");
        assertThat(catalog.hasGroups()).isTrue();
        assertThat(catalog.scenarios()).extracting(Scenario::id)
                .containsExactly("transactions", "policy-1000", "ping");
        assertThat(catalog.scenarios()).extracting(catalog::group)
                .containsExactly("accounting", "policies", UNGROUPED);
        assertThat(repository.resolve("policy-1000").origin())
                .isEqualTo(directory.resolve("policies/policy-1000.http").toString());
        assertThat(catalog.problems()).isEmpty();
    }

    @Test
    void reportsBrokenFilesInsteadOfFailing() throws Exception {
        write("broken.http", "POST /a/{{nope}}\n");
        write("ping.http", PING);
        write("policies/typo.http", "POST /a/{{nope}}\n");

        final Catalog catalog = new ScenarioRepository(directory).load();

        assertThat(catalog.scenarios()).extracting(Scenario::id).containsExactly("ping");
        assertThat(catalog.problems()).extracting(Problem::id, Problem::group)
                .containsExactly(tuple("typo", "policies"), tuple("broken", UNGROUPED));
        assertThatThrownBy(() -> catalog.get("broken"))
                .hasMessageContaining("Unknown variable 'nope'");
    }

    @Test
    void reportsScenariosInSeveralGroups() throws Exception {
        write("ping.http", PING);
        write("health/ping.http", PING);
        final ScenarioRepository repository = new ScenarioRepository(directory);

        final Catalog catalog = repository.load();

        assertThat(catalog.scenarios()).isEmpty();
        assertThat(catalog.problems()).extracting(Problem::group)
                .containsExactly("health", UNGROUPED);
        assertThatThrownBy(() -> catalog.get("ping"))
                .hasMessageStartingWith("Scenario 'ping' is in several groups: ");
        assertThatThrownBy(() -> repository.delete("ping"))
                .hasMessageStartingWith("Scenario 'ping' is in several groups: ");

        repository.delete("ping", "health");
        assertThat(repository.load().get("ping")).isNotNull();
    }

    @Test
    void savesImportsExportsAndDeletes() throws Exception {
        final ScenarioRepository repository = new ScenarioRepository(directory.resolve("scenarios"));
        final Path source = directory.resolve("ping.http");
        Files.writeString(source, PING);

        assertThat(repository.importFile(source, UNGROUPED).id()).isEqualTo("ping");
        assertThat(repository.exists("ping")).isTrue();
        assertThat(repository.file("ping")).isEqualTo(repository.file("ping", UNGROUPED));
        assertThat(Files.readString(repository.file("ping"))).isEqualTo(PING);

        repository.save("ping", UNGROUPED, PING.replace("Pings", "Pings again"));
        assertThat(repository.load().get("ping").description()).isEqualTo("Pings again");

        final Path exported = directory.resolve("exported.http");
        repository.export("ping", exported);
        assertThat(Files.readString(exported)).contains("# @description Pings again");

        repository.delete("ping");
        assertThat(repository.exists("ping")).isFalse();
        assertThat(repository.load().scenarios()).isEmpty();
        assertThatThrownBy(() -> repository.delete("ping"))
                .hasMessageStartingWith("There is no scenario file for 'ping'");
    }

    @Test
    void savesAndMovesScenariosBetweenGroups() throws Exception {
        final ScenarioRepository repository = new ScenarioRepository(directory);

        repository.save("ping", "health", PING);
        assertThat(repository.file("ping")).isEqualTo(directory.resolve("health/ping.http"));
        assertThat(repository.group("ping")).isEqualTo("health");
        assertThatThrownBy(() -> repository.save("ping", UNGROUPED, PING))
                .hasMessage("Scenario 'ping' is in group 'health' already; move or delete it "
                        + "first");

        repository.move("ping", "health", "monitoring");
        assertThat(repository.file("ping")).isEqualTo(directory.resolve("monitoring/ping.http"));
        // The folder stays, as a group without scenarios
        assertThat(repository.groups()).containsExactly("health", "monitoring");

        repository.move("ping", "monitoring", UNGROUPED);
        assertThat(repository.group("ping")).isEqualTo(UNGROUPED);
        assertThat(repository.load().group(repository.resolve("ping"))).isEqualTo(UNGROUPED);
        assertThatThrownBy(() -> repository.move("ping", "monitoring", "health"))
                .hasMessageStartingWith("There is no scenario file ");

        repository.delete("ping", UNGROUPED);
        assertThat(repository.exists("ping")).isFalse();
    }

    @Test
    void rejectsInvalidGroupsAndIds() {
        final ScenarioRepository repository = new ScenarioRepository(directory);

        for (final String group : new String[] { "..", ".hidden", "a/b", "a\\b", " ", " a" }) {
            assertThatThrownBy(() -> repository.save("ping", group, PING))
                    .as(group)
                    .hasMessageStartingWith("Invalid group '%s'".formatted(group));
        }
        assertThatThrownBy(() -> repository.file("../ping", "health"))
                .hasMessageContaining("Invalid scenario id");
        assertThatThrownBy(() -> repository.move("../ping", "health", UNGROUPED))
                .hasMessageContaining("Invalid scenario id");
    }

    @Test
    void doesNotSaveInvalidScenarios() {
        final ScenarioRepository repository = new ScenarioRepository(directory);

        assertThatThrownBy(() -> repository.save("ping", UNGROUPED, "POST /a/{{nope}}"))
                .hasMessageContaining("Unknown variable 'nope'");
        assertThatThrownBy(() -> repository.save("../ping", UNGROUPED, PING))
                .hasMessageContaining("Invalid scenario id");
        assertThat(repository.exists("ping")).isFalse();
    }

    @Test
    void resolvesFilesThatAreNotImported() throws Exception {
        final Path file = directory.resolve("ping.http");
        Files.writeString(file, PING);
        final ScenarioRepository repository = new ScenarioRepository(directory.resolve("other"));

        assertThat(repository.resolve(file.toString()).description()).isEqualTo("Pings");
        assertThatThrownBy(() -> repository.resolve(directory.resolve("nope.http").toString()))
                .hasMessageContaining("There is no file");
    }

    private void write(final String path, final String content) throws Exception {
        final Path file = directory.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
