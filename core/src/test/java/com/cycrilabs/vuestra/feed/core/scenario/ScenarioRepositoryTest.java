package com.cycrilabs.vuestra.feed.core.scenario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
    void offersTheBundledScenariosWithoutADirectory() {
        final ScenarioRepository repository = new ScenarioRepository(directory.resolve("none"));

        assertThat(repository.load().scenarios()).extracting(Scenario::id)
                .containsExactly("persons", "projects", "transactions");
    }

    @Test
    void addsAndReplacesScenariosWithFiles() throws Exception {
        Files.writeString(directory.resolve("ping.http"), PING);
        Files.writeString(directory.resolve("persons.http"), PING.replace("Pings", "My persons"));
        Files.writeString(directory.resolve("notes.txt"), "ignored");
        final ScenarioRepository repository = new ScenarioRepository(directory);

        final Catalog catalog = repository.load();

        assertThat(catalog.scenarios()).extracting(Scenario::id)
                .containsExactly("persons", "ping", "projects", "transactions");
        assertThat(catalog.get("persons").description()).isEqualTo("My persons");
        assertThat(catalog.get("persons").origin())
                .isEqualTo(directory.resolve("persons.http").toString());
        assertThat(catalog.get("projects").isBundled()).isTrue();
        assertThat(catalog.problems()).isEmpty();
    }

    @Test
    void reportsBrokenFilesInsteadOfFailing() throws Exception {
        Files.writeString(directory.resolve("broken.http"), "POST /a/{{nope}}\n");
        Files.writeString(directory.resolve("projects.http"), "POST /a/{{nope}}\n");

        final Catalog catalog = new ScenarioRepository(directory).load();

        assertThat(catalog.scenarios()).extracting(Scenario::id)
                .containsExactly("persons", "transactions");
        assertThat(catalog.problems()).extracting(Problem::id)
                .containsExactly("broken", "projects");
        assertThatThrownBy(() -> catalog.get("broken"))
                .hasMessageContaining("Unknown variable 'nope'");
    }

    @Test
    void savesImportsExportsAndDeletes() throws Exception {
        final ScenarioRepository repository = new ScenarioRepository(directory.resolve("scenarios"));
        final Path source = directory.resolve("ping.http");
        Files.writeString(source, PING);

        assertThat(repository.importFile(source).id()).isEqualTo("ping");
        assertThat(repository.exists("ping")).isTrue();
        assertThat(Files.readString(repository.file("ping"))).isEqualTo(PING);

        repository.save("persons", PING);
        assertThat(repository.load().get("persons").description()).isEqualTo("Pings");

        final Path exported = directory.resolve("exported.http");
        repository.export("transactions", exported);
        assertThat(Files.readString(exported)).contains("@param account-id required uuid");

        repository.delete("persons");
        assertThat(repository.load().get("persons").isBundled()).isTrue();
        assertThatThrownBy(() -> repository.delete("persons"))
                .hasMessage("Scenario 'persons' is bundled and cannot be deleted");
    }

    @Test
    void doesNotSaveInvalidScenarios() {
        final ScenarioRepository repository = new ScenarioRepository(directory);

        assertThatThrownBy(() -> repository.save("ping", "POST /a/{{nope}}"))
                .hasMessageContaining("Unknown variable 'nope'");
        assertThatThrownBy(() -> repository.save("../ping", PING))
                .hasMessageContaining("Invalid scenario id");
        assertThat(repository.exists("ping")).isFalse();
    }

    @Test
    void resolvesFilesThatAreNotImported() throws Exception {
        final Path file = directory.resolve("ping.http");
        Files.writeString(file, PING);
        final ScenarioRepository repository = new ScenarioRepository(directory.resolve("other"));

        assertThat(repository.resolve(file.toString()).description()).isEqualTo("Pings");
        assertThat(repository.resolve("persons").isBundled()).isTrue();
        assertThatThrownBy(() -> repository.resolve(directory.resolve("nope.http").toString()))
                .hasMessageContaining("There is no file");
    }
}
