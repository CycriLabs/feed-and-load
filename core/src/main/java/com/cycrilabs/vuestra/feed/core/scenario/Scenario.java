package com.cycrilabs.vuestra.feed.core.scenario;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.cycrilabs.vuestra.feed.core.scenario.template.Escaping;
import com.cycrilabs.vuestra.feed.core.scenario.template.Scope;
import com.cycrilabs.vuestra.feed.core.scenario.template.Template;

import net.datafaker.Faker;

/**
 * The requests that create one kind of data, read from a {@code .http} file.
 *
 * @see ScenarioParser for the file format
 */
public final class Scenario {
    /**
     * The origin of the scenarios that come with the tool.
     */
    public static final String BUNDLED = "bundled";

    private final String id;
    private final String description;
    private final String origin;
    private final String source;
    private final List<ScenarioParameter> parameters;
    private final Map<String, Template> defaults;
    private final List<RequestTemplate> setups;
    private final RequestTemplate request;

    Scenario(final String id, final String description, final String origin, final String source,
            final List<ScenarioParameter> parameters, final Map<String, Template> defaults,
            final List<RequestTemplate> setups, final RequestTemplate request) {
        this.id = id;
        this.description = description;
        this.origin = origin;
        this.source = source;
        this.parameters = List.copyOf(parameters);
        this.defaults = Map.copyOf(defaults);
        this.setups = List.copyOf(setups);
        this.request = request;
    }

    /**
     * @param origin
     *         where the source comes from, e.g. the file, for messages
     * @throws IllegalArgumentException
     *         naming the line of the first problem in the source
     */
    public static Scenario parse(final String id, final String origin, final String source) {
        return ScenarioParser.parse(id, origin, source);
    }

    /**
     * Reads a scenario file; the id is the file name without the extension.
     */
    public static Scenario load(final Path file) throws IOException {
        return parse(idOf(file), file.toString(), Files.readString(file));
    }

    /**
     * @return the id of the scenario in the file: its name without the extension
     */
    public static String idOf(final Path file) {
        final String name = file.getFileName().toString();
        return name.endsWith(ScenarioRepository.EXTENSION)
                ? name.substring(0, name.length() - ScenarioRepository.EXTENSION.length()) : name;
    }

    /**
     * @return the short name used on the command line, e.g. {@code persons}
     */
    public String id() {
        return id;
    }

    public String description() {
        return description;
    }

    /**
     * @return {@link #BUNDLED} or the file the scenario was read from
     */
    public String origin() {
        return origin;
    }

    public boolean isBundled() {
        return BUNDLED.equals(origin);
    }

    /**
     * @return the content of the {@code .http} file
     */
    public String source() {
        return source;
    }

    public List<ScenarioParameter> parameters() {
        return parameters;
    }

    /**
     * @return the requests to send once before the first record, in order
     */
    public List<RequestTemplate> setups() {
        return setups;
    }

    /**
     * @return the request to send for every record
     */
    public RequestTemplate request() {
        return request;
    }

    /**
     * Creates the request for the next record. The scope must be a new one for every record, as
     * the {@code @let} values are defined in it.
     */
    public FeedRequest next(final Scope scope) {
        return request.render(scope);
    }

    /**
     * Validates the given parameters against {@link #parameters()} and fills in defaults, which
     * may refer to the parameters declared before them.
     *
     * @return the parameters with a value, given or default
     * @throws IllegalArgumentException
     *         if a parameter is unknown, a required one is missing or a value is invalid
     */
    public Map<String, String> resolveParameters(final Map<String, String> given) {
        final Set<String> known = parameters.stream()
                .map(ScenarioParameter::name)
                .collect(Collectors.toSet());
        for (final String name : given.keySet()) {
            if (!known.contains(name)) {
                throw new IllegalArgumentException(
                        "Unknown parameter '%s' for scenario '%s', known parameters: %s".formatted(
                                name, id, known.stream().sorted().toList()));
            }
        }

        final Map<String, String> resolved = new LinkedHashMap<>();
        // Defaults may refer to optional parameters without a value as well
        final Scope scope = new Scope(new Faker(), "", 0, Map.of());
        for (final ScenarioParameter parameter : parameters) {
            final String value = given.get(parameter.name());
            if (value != null && !value.isBlank()) {
                parameter.validate(value.strip());
                resolved.put(parameter.name(), value.strip());
            } else if (defaults.containsKey(parameter.name())) {
                final String defaultValue =
                        defaults.get(parameter.name()).render(scope, Escaping.NONE);
                parameter.validate(defaultValue);
                resolved.put(parameter.name(), defaultValue);
            } else if (parameter.required()) {
                throw new IllegalArgumentException(
                        "Scenario '%s' requires the parameter '%s' (%s)".formatted(id,
                                parameter.name(), parameter.description()));
            }
            scope.define(parameter.name(), resolved.get(parameter.name()));
        }
        return resolved;
    }

    @Override
    public String toString() {
        return id;
    }
}
