package com.cycrilabs.vuestra.feed.core.scenario.template;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.datafaker.Faker;

/**
 * What the placeholders of one request can see. Not thread-safe, like the faker.
 *
 * @see Template#render(Scope, Escaping)
 */
public final class Scope {
    private final Faker faker;
    private final String runTag;
    private final long sequence;
    private final Map<String, Object> variables;
    private final List<Unavailable> unavailable = new ArrayList<>();

    /**
     * @param runTag
     *         short random tag of the run; combined with the sequence it makes values unique across
     *         runs, e.g. for emails or identifier patterns
     * @param sequence
     *         zero-based number of the record within the run
     * @param variables
     *         copied, so that {@link #define(String, Object)} does not change them
     */
    public Scope(final Faker faker, final String runTag, final long sequence,
            final Map<String, ?> variables) {
        this.faker = faker;
        this.runTag = runTag;
        this.sequence = sequence;
        this.variables = new LinkedHashMap<>(variables);
    }

    public Faker faker() {
        return faker;
    }

    public String runTag() {
        return runTag;
    }

    public long sequence() {
        return sequence;
    }

    /**
     * @return a token unique to this record, e.g. {@code k3f912}
     */
    public String uniqueSuffix() {
        return runTag + sequence;
    }

    public Object variable(final String name) {
        if (!variables.containsKey(name)) {
            throw new TemplateException("Unknown variable '%s'".formatted(name));
        }
        return variables.get(name);
    }

    public void define(final String name, final Object value) {
        variables.put(name, value);
    }

    /**
     * @return whether a placeholder was left as it is because it uses an {@link Unavailable}
     * value
     */
    public boolean incomplete() {
        return !unavailable.isEmpty();
    }

    /**
     * @return the reasons of the {@link Unavailable} values placeholders used, in order
     */
    public List<String> unavailableReasons() {
        return unavailable.stream().map(Unavailable::reason).distinct().toList();
    }

    void unavailable(final Unavailable value) {
        unavailable.add(value);
    }
}
