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
    void hasNoScenariosWithoutADirectory() {
        final ScenarioRepository repository = new ScenarioRepository(directory.resolve("none"));

        assertThat(repository.load().scenarios()).isEmpty();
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
        assertThat(catalog.problems()).isEmpty();
    }

    @Test
    void reportsBrokenFilesInsteadOfFailing() throws Exception {
        Files.writeString(directory.resolve("broken.http"), "POST /a/{{nope}}\n");
        Files.writeString(directory.resolve("ping.http"), PING);

        final Catalog catalog = new ScenarioRepository(directory).load();

        assertThat(catalog.scenarios()).extracting(Scenario::id).containsExactly("ping");
        assertThat(catalog.problems()).extracting(Problem::id).containsExactly("broken");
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

        repository.save("ping", PING.replace("Pings", "Pings again"));
        assertThat(repository.load().get("ping").description()).isEqualTo("Pings again");

        final Path exported = directory.resolve("exported.http");
        repository.export("ping", exported);
        assertThat(Files.readString(exported)).contains("# @description Pings again");

        repository.delete("ping");
        assertThat(repository.exists("ping")).isFalse();
        assertThat(repository.load().scenarios()).isEmpty();
        assertThatThrownBy(() -> repository.delete("ping"))
                .hasMessage("There is no scenario file " + repository.file("ping"));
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
        assertThatThrownBy(() -> repository.resolve(directory.resolve("nope.http").toString()))
                .hasMessageContaining("There is no file");
    }
}
