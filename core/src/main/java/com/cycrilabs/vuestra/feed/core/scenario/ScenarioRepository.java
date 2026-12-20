package com.cycrilabs.vuestra.feed.core.scenario;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.cycrilabs.vuestra.feed.core.scenario.Catalog.Problem;

/**
 * The scenarios in a directory, one {@code .http} file each. The folders directly in the
 * directory are groups; the files directly in it have no group. Deeper folders are ignored.
 * <p>
 * The scenario id is the file name, whatever the group, so a scenario keeps its id when it moves
 * to another group. Files of the same name in several groups are reported as problems.
 * <p>
 * The files are read on every {@link #load()}, so changes made with another editor, e.g. IntelliJ,
 * show up without a restart.
 */
public final class ScenarioRepository {
    public static final String EXTENSION = ".http";
    /**
     * The group of the files directly in the directory.
     */
    public static final String UNGROUPED = "";

    private final Path directory;

    public ScenarioRepository(final Path directory) {
        this.directory = directory;
    }

    public Path directory() {
        return directory;
    }

    public Catalog load() {
        final Map<String, List<Located>> byId = new HashMap<>();
        for (final Located located : locateAll()) {
            byId.computeIfAbsent(located.id(), id -> new ArrayList<>()).add(located);
        }

        final List<Scenario> scenarios = new ArrayList<>();
        final Map<String, String> groups = new LinkedHashMap<>();
        final List<Problem> problems = new ArrayList<>();
        for (final List<Located> files : byId.values()) {
            if (files.size() > 1) {
                final String message = "Scenario '%s' is in several groups: %s; keep one file"
                        .formatted(files.getFirst().id(), files.stream()
                                .map(located -> located.file().toString())
                                .collect(Collectors.joining(", ")));
                files.forEach(located -> problems.add(new Problem(located.id(), located.group(),
                        located.file().toString(), message)));
                continue;
            }
            final Located located = files.getFirst();
            try {
                scenarios.add(Scenario.load(located.file()));
                groups.put(located.id(), located.group());
            } catch (final IOException | IllegalArgumentException e) {
                problems.add(new Problem(located.id(), located.group(), located.file().toString(),
                        e.getMessage()));
            }
        }
        return checkCalls(new Catalog(scenarios, groups, problems));
    }

    /**
     * @return the catalog with the scenarios whose calls fail {@link Catalog#check(Scenario)} as
     * problems
     */
    private static Catalog checkCalls(final Catalog parsed) {
        final List<Scenario> scenarios = new ArrayList<>();
        final List<Problem> problems = new ArrayList<>(parsed.problems());
        for (final Scenario scenario : parsed.scenarios()) {
            try {
                parsed.check(scenario);
                scenarios.add(scenario);
            } catch (final IllegalArgumentException e) {
                problems.add(new Problem(scenario.id(), parsed.group(scenario),
                        scenario.origin(), e.getMessage()));
            }
        }
        return new Catalog(scenarios, parsed.groups(), problems);
    }

    /**
     * @return the names of the groups, also of those without scenarios, sorted
     */
    public List<String> groups() {
        return folders().stream().map(folder -> folder.getFileName().toString()).toList();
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
            final Scenario scenario = Scenario.load(file);
            load().check(scenario);
            return scenario;
        }
        return load().get(idOrFile);
    }

    /**
     * @return whether a group has a file for the scenario
     */
    public boolean exists(final String id) {
        return locateAll().stream().anyMatch(located -> located.id().equals(id));
    }

    /**
     * @return the file of the scenario
     * @throws IllegalArgumentException
     *         if there is no file for the scenario, or one in several groups
     */
    public Path file(final String id) {
        final List<Path> files = locateAll().stream()
                .filter(located -> located.id().equals(id))
                .map(Located::file)
                .toList();
        if (files.isEmpty()) {
            throw new IllegalArgumentException("There is no scenario file for '%s' in %s"
                    .formatted(id, directory));
        }
        if (files.size() > 1) {
            throw new IllegalArgumentException("Scenario '%s' is in several groups: %s"
                    .formatted(id, files));
        }
        return files.getFirst();
    }

    /**
     * @return the group the scenario's file is in
     * @throws IllegalArgumentException
     *         if there is no file for the scenario, or one in several groups
     */
    public String group(final String id) {
        final Path folder = file(id).getParent();
        return folder.equals(directory) ? UNGROUPED : folder.getFileName().toString();
    }

    /**
     * @return where the file of the scenario in the group is, or would be
     * @throws IllegalArgumentException
     *         if the group or the id is invalid
     */
    public Path file(final String id, final String group) {
        ScenarioParser.requireValidId(id);
        return folder(group).resolve(id + EXTENSION);
    }

    /**
     * Saves the source as the scenario's file in the group, after checking that it is valid,
     * also its calls.
     *
     * @throws IllegalArgumentException
     *         if the source is not a valid scenario, or another group has a file for it
     */
    public Scenario save(final String id, final String group, final String source)
            throws IOException {
        final Path file = file(id, group);
        final Scenario scenario = Scenario.parse(id, file.toString(), source);
        requireNotInOtherGroup(id, group);
        load().check(scenario);
        Files.createDirectories(file.getParent());
        Files.writeString(file, source);
        return scenario;
    }

    /**
     * Copies a {@code .http} file into the group; the scenario id is its name without the
     * extension.
     *
     * @throws IllegalArgumentException
     *         if the file is not a valid scenario, or another group has a file for it
     */
    public Scenario importFile(final Path file, final String group) throws IOException {
        return save(Scenario.idOf(file), group, Files.readString(file));
    }

    public void export(final String id, final Path target) throws IOException {
        Files.writeString(target, load().get(id).source());
    }

    /**
     * Moves the scenario's file to another group.
     *
     * @throws IllegalArgumentException
     *         if the group has no file for the scenario, or the target group has one already
     */
    public void move(final String id, final String fromGroup, final String toGroup)
            throws IOException {
        final Path source = file(id, fromGroup);
        final Path target = file(id, toGroup);
        if (!Files.exists(source)) {
            throw new IllegalArgumentException("There is no scenario file " + source);
        }
        if (Files.exists(target)) {
            throw new IllegalArgumentException("There is a scenario file " + target + " already");
        }
        Files.createDirectories(target.getParent());
        Files.move(source, target);
    }

    /**
     * Deletes the scenario's file, in whatever group it is.
     *
     * @throws IllegalArgumentException
     *         if there is no file for the scenario, or one in several groups
     */
    public void delete(final String id) throws IOException {
        Files.delete(file(id));
    }

    /**
     * Deletes the scenario's file in the group.
     *
     * @throws IllegalArgumentException
     *         if the group has no file for the scenario
     */
    public void delete(final String id, final String group) throws IOException {
        if (!Files.deleteIfExists(file(id, group))) {
            throw new IllegalArgumentException(
                    "There is no scenario file %s".formatted(file(id, group)));
        }
    }

    private void requireNotInOtherGroup(final String id, final String group) {
        locateAll().stream()
                .filter(located -> located.id().equals(id) && !located.group().equals(group))
                .findFirst()
                .ifPresent(located -> {
                    throw new IllegalArgumentException(("Scenario '%s' is in %s already; move or "
                            + "delete it first").formatted(id, located.group().equals(UNGROUPED)
                            ? "no group" : "group '" + located.group() + "'"));
                });
    }

    private Path folder(final String group) {
        if (group.equals(UNGROUPED)) {
            return directory;
        }
        if (group.isBlank() || !group.equals(group.strip()) || group.startsWith(".")
                || group.contains("/") || group.contains("\\")) {
            throw new IllegalArgumentException(("Invalid group '%s', use a folder name that does "
                    + "not start with '.'").formatted(group));
        }
        return directory.resolve(group);
    }

    private record Located(String id, String group, Path file) {
    }

    /**
     * @return the scenario files of all groups, the ungrouped ones last
     */
    private List<Located> locateAll() {
        final List<Located> located = new ArrayList<>();
        for (final Path folder : folders()) {
            final String group = folder.getFileName().toString();
            files(folder).forEach(file -> located.add(new Located(Scenario.idOf(file), group, file)));
        }
        files(directory).forEach(file -> located.add(
                new Located(Scenario.idOf(file), UNGROUPED, file)));
        return located;
    }

    /**
     * @return the folders of the groups; hidden ones, e.g. {@code .git}, are no group
     */
    private List<Path> folders() {
        return list(directory, path -> Files.isDirectory(path)
                && !path.getFileName().toString().startsWith("."));
    }

    private static List<Path> files(final Path folder) {
        return list(folder, path -> Files.isRegularFile(path)
                && path.getFileName().toString().endsWith(EXTENSION));
    }

    private static List<Path> list(final Path folder, final Predicate<Path> filter) {
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.list(folder)) {
            return paths.filter(filter).sorted(Comparator.comparing(Path::toString)).toList();
        } catch (final IOException e) {
            throw new UncheckedIOException("Could not list the scenarios in " + folder, e);
        }
    }
}
