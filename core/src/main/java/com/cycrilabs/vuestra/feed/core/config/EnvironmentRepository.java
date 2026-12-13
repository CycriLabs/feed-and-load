package com.cycrilabs.vuestra.feed.core.config;

import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The environments of the configuration, overlaid by the {@code .properties} files in a directory,
 * one per environment. A file with the name of a configured environment replaces it; deleting the
 * file brings the configured one back.
 * <p>
 * The files are written readable by their owner only, as they may contain a password. They are
 * read on every {@link #load()}, so changes made with another editor show up without a restart.
 */
public final class EnvironmentRepository {
    public static final String EXTENSION = ".properties";

    static final String API_URL = "api-url";
    static final String AUTH_URL = "auth-url";
    static final String REALM = "realm";
    static final String CLIENT_ID = "client-id";
    static final String AUTH = "auth";
    static final String USERNAME = "username";
    static final String PASSWORD = "password";
    static final String REDIRECT_PORT = "redirect-port";
    private static final Set<String> KEYS =
            Set.of(API_URL, AUTH_URL, REALM, CLIENT_ID, AUTH, USERNAME, PASSWORD, REDIRECT_PORT);
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

    /**
     * A file that could not be read.
     */
    public record Problem(String name, Path file, String message) {
    }

    /**
     * All environments, sorted by name, and the files that could not be read.
     */
    public record Listing(List<Environment> environments, List<Problem> problems) {
        public List<String> names() {
            return environments.stream().map(Environment::name).toList();
        }

        public Optional<Environment> find(final String name) {
            return environments.stream().filter(e -> e.name().equals(name)).findFirst();
        }
    }

    private final Path directory;
    private final Map<String, Environment> configured;

    /**
     * @param configured
     *         the environments of the configuration, by name
     */
    public EnvironmentRepository(final Path directory, final Map<String, Environment> configured) {
        this.directory = directory;
        this.configured = Map.copyOf(configured);
    }

    public Path directory() {
        return directory;
    }

    /**
     * @throws IllegalArgumentException
     *         if the name cannot be the name of a file
     */
    public Path file(final String name) {
        requireValidName(name);
        return directory.resolve(name + EXTENSION);
    }

    /**
     * @return whether the configuration has an environment of the name, which a file of the name
     * replaces
     */
    public boolean isConfigured(final String name) {
        return configured.containsKey(name);
    }

    /**
     * @return whether the directory has a file for the environment
     */
    public boolean exists(final String name) {
        return isValidName(name) && Files.isRegularFile(file(name));
    }

    public Listing load() {
        final Map<String, Environment> environments = new TreeMap<>(configured);
        final List<Problem> problems = new ArrayList<>();
        for (final Path file : files()) {
            final String name = nameOf(file);
            // A broken file still hides the configured environment, the user meant to replace it
            environments.remove(name);
            try {
                environments.put(name, parse(name, Files.readString(file)));
            } catch (final IOException | IllegalArgumentException e) {
                problems.add(new Problem(name, file, e.getMessage()));
            }
        }
        return new Listing(List.copyOf(environments.values()), List.copyOf(problems));
    }

    /**
     * @throws IllegalArgumentException
     *         if there is no such environment or its file is invalid
     */
    public Environment get(final String name) {
        final Listing listing = load();
        return listing.find(name).orElseThrow(() -> listing.problems().stream()
                .filter(problem -> problem.name().equals(name))
                .findFirst()
                .map(problem -> new IllegalArgumentException(
                        "The environment file %s is invalid: %s".formatted(problem.file(),
                                problem.message())))
                .orElseGet(() -> new IllegalArgumentException(
                        "Unknown environment '%s', known environments: %s".formatted(name,
                                listing.names()))));
    }

    /**
     * Writes the environment's file, readable by its owner only.
     *
     * @param rememberPassword
     *         whether the password goes into the file; if not, it is asked for at the login
     * @throws IllegalArgumentException
     *         if the name cannot be the name of a file
     */
    public void save(final Environment environment, final boolean rememberPassword)
            throws IOException {
        final Path file = file(environment.name());
        Files.createDirectories(directory);
        final boolean posix =
                FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
        // Written next to the file and moved, so the password is never readable by others
        final Path temporary = posix
                ? Files.createTempFile(directory, environment.name(), ".tmp",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
                : Files.createTempFile(directory, environment.name(), ".tmp");
        try {
            Files.writeString(temporary, format(environment, rememberPassword));
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /**
     * Deletes the environment's file. A configured environment it replaced becomes available again.
     *
     * @throws IllegalArgumentException
     *         if the directory has no file for the environment
     */
    public void delete(final String name) throws IOException {
        if (!Files.deleteIfExists(file(name))) {
            throw new IllegalArgumentException(isConfigured(name)
                    ? "Environment '%s' is in the configuration and cannot be deleted here"
                    .formatted(name)
                    : "There is no environment file %s".formatted(file(name)));
        }
    }

    public static boolean isValidName(final String name) {
        return name != null && NAME.matcher(name).matches();
    }

    /**
     * @throws IllegalArgumentException
     *         if the name cannot be the name of a file
     */
    public static void requireValidName(final String name) {
        if (!isValidName(name)) {
            throw new IllegalArgumentException(("Invalid environment name '%s': use letters, "
                    + "digits, '.', '-' and '_', starting with a letter or digit").formatted(name));
        }
    }

    /**
     * @throws IllegalArgumentException
     *         if the text is not a valid environment
     */
    static Environment parse(final String name, final String text) {
        final Properties properties = new Properties();
        try {
            properties.load(new StringReader(text));
        } catch (final IOException | IllegalArgumentException e) {
            throw new IllegalArgumentException("Unreadable properties: " + e.getMessage(), e);
        }
        for (final String key : properties.stringPropertyNames()) {
            if (!KEYS.contains(key)) {
                throw new IllegalArgumentException(
                        "Unknown key '%s', expected %s".formatted(key, KEYS.stream().sorted()
                                .toList()));
            }
        }
        final String port = properties.getProperty(REDIRECT_PORT, "0").strip();
        final int redirectPort;
        try {
            redirectPort = Integer.parseInt(port);
        } catch (final NumberFormatException e) {
            throw new IllegalArgumentException("The redirect port is not a number: " + port, e);
        }
        return new Environment(name,
                uri(properties.getProperty(API_URL)),
                uri(properties.getProperty(AUTH_URL)),
                properties.getProperty(REALM),
                properties.getProperty(CLIENT_ID),
                AuthMethod.of(properties.getProperty(AUTH, AuthMethod.PASSWORD.key())),
                properties.getProperty(USERNAME),
                properties.getProperty(PASSWORD),
                redirectPort);
    }

    static String format(final Environment environment, final boolean rememberPassword) {
        final StringBuilder text = new StringBuilder();
        text.append("# Environment '").append(environment.name())
                .append("' of feed-and-load, see its README\n");
        line(text, API_URL, environment.apiUrl().toString());
        line(text, AUTH_URL, environment.authUrl().toString());
        line(text, REALM, environment.realm());
        line(text, CLIENT_ID, environment.clientId());
        line(text, AUTH, environment.authMethod().key());
        if (environment.username() != null) {
            line(text, USERNAME, environment.username());
        }
        if (rememberPassword && environment.hasPassword()
                && environment.authMethod() == AuthMethod.PASSWORD) {
            line(text, PASSWORD, environment.password());
        }
        if (environment.redirectPort() != 0) {
            line(text, REDIRECT_PORT, Integer.toString(environment.redirectPort()));
        }
        return text.toString();
    }

    private List<Path> files() {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(file -> file.getFileName().toString().endsWith(EXTENSION))
                    .filter(file -> isValidName(nameOf(file)))
                    .filter(Files::isRegularFile)
                    .sorted()
                    .toList();
        } catch (final IOException e) {
            throw new IllegalStateException("Cannot list " + directory + ": " + e.getMessage(), e);
        }
    }

    private static String nameOf(final Path file) {
        final String fileName = file.getFileName().toString();
        return fileName.substring(0, fileName.length() - EXTENSION.length());
    }

    private static URI uri(final String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return new URI(value.strip());
        } catch (final URISyntaxException e) {
            throw new IllegalArgumentException("Invalid URL '%s': %s".formatted(value,
                    e.getReason()), e);
        }
    }

    private static void line(final StringBuilder text, final String key, final String value) {
        text.append(key).append('=');
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            switch (c) {
                case '\\' -> text.append("\\\\");
                case '\n' -> text.append("\\n");
                case '\r' -> text.append("\\r");
                case '\t' -> text.append("\\t");
                case '\f' -> text.append("\\f");
                // Leading spaces would be dropped when reading
                case ' ' -> text.append(i == 0 ? "\\ " : " ");
                default -> text.append(c);
            }
        }
        text.append('\n');
    }
}
