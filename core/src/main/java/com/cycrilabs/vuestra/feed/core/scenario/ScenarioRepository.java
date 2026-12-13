package com.cycrilabs.vuestra.feed.core.scenario;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import com.cycrilabs.vuestra.feed.core.scenario.Catalog.Problem;

/**
 * The scenarios in a directory, one {@code .http} file each.
 * <p>
 * The files are read on every {@link #load()}, so changes made with another editor, e.g. IntelliJ,
 * show up without a restart.
 */
public final class ScenarioRepository {
    public static final String EXTENSION = ".http";

    private final Path directory;

    public ScenarioRepository(final Path directory) {
        this.directory = directory;
    }

    public Path directory() {
        return directory;
    }

    public Catalog load() {
        final Map<String, Scenario> scenarios = new TreeMap<>();
        final List<Problem> problems = new ArrayList<>();
        for (final Path file : files()) {
            final String id = Scenario.idOf(file);
            try {
                scenarios.put(id, Scenario.load(file));
            } catch (final IOException | IllegalArgumentException e) {
                problems.add(new Problem(id, file.toString(), e.getMessage()));
            }
        }
        return new Catalog(List.copyOf(scenarios.values()), problems);
    }

    /**
     * @param idOrFile
     *         the id of a scenario, or the path of a {@code .http} file to run without importing it
     * @throws IllegalArgumentException
     *         if there is no such scenario or it is invalid
     */
    public Scenario resolve(final String idOrFile) throws IOException {
        if (idOrFile.endsWith(EXTENSION)) {
            final Path file = Path.of(idOrFile);
            if (!Files.isRegularFile(file)) {
                throw new IllegalArgumentException("There is no file " + file.toAbsolutePath());
            }
            return Scenario.load(file);
        }
        return load().get(idOrFile);
    }

    /**
     * @return whether the directory has a file for the scenario, i.e. saving would replace it
     */
    public boolean exists(final String id) {
        return Files.exists(file(id));
    }

    /**
     * Saves the source as the scenario's file, after checking that it is valid.
     *
     * @throws IllegalArgumentException
     *         if the source is not a valid scenario
     */
    public Scenario save(final String id, final String source) throws IOException {
        final Path file = file(id);
        final Scenario scenario = Scenario.parse(id, file.toString(), source);
        Files.createDirectories(directory);
        Files.writeString(file, source);
        return scenario;
    }

    /**
     * Copies a {@code .http} file into the directory; the scenario id is its name without the
     * extension.
     */
    public Scenario importFile(final Path file) throws IOException {
        return save(Scenario.idOf(file), Files.readString(file));
    }

    public void export(final String id, final Path target) throws IOException {
        Files.writeString(target, load().get(id).source());
    }

    /**
     * Deletes the scenario's file.
     *
     * @throws IllegalArgumentException
     *         if the directory has no file for the scenario
     */
    public void delete(final String id) throws IOException {
        if (!Files.deleteIfExists(file(id))) {
            throw new IllegalArgumentException("There is no scenario file %s".formatted(file(id)));
        }
    }

    public Path file(final String id) {
        return directory.resolve(id + EXTENSION);
    }

    private List<Path> files() {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(file -> file.getFileName().toString().endsWith(EXTENSION))
                    .filter(Files::isRegularFile)
                    .sorted()
                    .toList();
        } catch (final IOException e) {
            throw new UncheckedIOException("Could not list the scenarios in " + directory, e);
        }
    }
}
