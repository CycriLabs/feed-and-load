package com.cycrilabs.vuestra.feed.core.scenario;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import com.cycrilabs.vuestra.feed.core.scenario.Catalog.Problem;

/**
 * The scenarios that come with the tool, overlaid by the {@code .http} files in a directory. A file
 * with the name of a bundled scenario replaces it; deleting the file brings the bundled one back.
 * <p>
 * The files are read on every {@link #load()}, so changes made with another editor, e.g. IntelliJ,
 * show up without a restart.
 */
public final class ScenarioRepository {
    public static final String EXTENSION = ".http";

    private static final String BUNDLED_DIRECTORY = "scenarios/";
    private static final List<String> BUNDLED = List.of("persons", "projects", "transactions");

    private final Path directory;

    public ScenarioRepository(final Path directory) {
        this.directory = directory;
    }

    public Path directory() {
        return directory;
    }

    public Catalog load() {
        final Map<String, Scenario> scenarios = new TreeMap<>();
        for (final String id : BUNDLED) {
            scenarios.put(id, Scenario.parse(id, Scenario.BUNDLED, bundledSource(id)));
        }

        final List<Problem> problems = new ArrayList<>();
        for (final Path file : files()) {
            final String id = Scenario.idOf(file);
            // A broken file still hides the bundled scenario, the user meant to replace it
            scenarios.remove(id);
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
     * Deletes the scenario's file. A bundled scenario it replaced becomes available again.
     *
     * @throws IllegalArgumentException
     *         if the directory has no file for the scenario
     */
    public void delete(final String id) throws IOException {
        if (!Files.deleteIfExists(file(id))) {
            throw new IllegalArgumentException(isBundled(id)
                    ? "Scenario '%s' is bundled and cannot be deleted".formatted(id)
                    : "There is no scenario file %s".formatted(file(id)));
        }
    }

    /**
     * @return whether a scenario with the id comes with the tool
     */
    public boolean isBundled(final String id) {
        return BUNDLED.contains(id);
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

    private static String bundledSource(final String id) {
        final String resource = BUNDLED_DIRECTORY + id + EXTENSION;
        try (InputStream in = ScenarioRepository.class.getClassLoader()
                .getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("The bundled scenario " + resource + " is missing");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException e) {
            throw new UncheckedIOException("Could not read the bundled scenario " + resource, e);
        }
    }
}
