package com.cycrilabs.vuestra.feed.core.scenario.template;

import static java.util.Map.entry;

import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import com.cycrilabs.vuestra.feed.core.http.Json;
import com.cycrilabs.vuestra.feed.core.scenario.Slugs;
import com.cycrilabs.vuestra.feed.core.scenario.template.Expression.Literal;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * The filters, applied with {@code value | filter(arguments)}.
 */
final class Filters {
    @FunctionalInterface
    private interface Body {
        Object apply(Object input, List<Object> arguments);
    }

    private record Filter(int minArguments, int maxArguments, Body body) {
    }

    private static final Map<String, Filter> FILTERS = Map.ofEntries(
            entry("slug", filter(0, 0, (input, args) -> Slugs.alphanumeric(Values.text(input)))),
            entry("upper", filter(0, 0,
                    (input, args) -> Values.text(input).toUpperCase(Locale.ROOT))),
            entry("lower", filter(0, 0,
                    (input, args) -> Values.text(input).toLowerCase(Locale.ROOT))),
            entry("trim", filter(0, 0, (input, args) -> Values.text(input).strip())),
            entry("letters", filter(1, 2, (input, args) -> Slugs.letterPrefix(Values.text(input),
                    Values.integer(args.getFirst()),
                    args.size() > 1 ? Values.text(args.get(1)) : "X"))),
            entry("round", filter(1, 1, (input, args) -> Values.number(input)
                    .setScale(Values.integer(args.getFirst()), RoundingMode.HALF_UP))),
            entry("path", filter(1, 1, Filters::path)),
            entry("pick", filter(0, 1, Filters::pick)),
            entry("json", filter(0, 0, (input, args) -> Values.json(input))),
            entry("urlencode", filter(0, 0, (input, args) -> URLEncoder.encode(
                    Values.text(input), StandardCharsets.UTF_8).replace("+", "%20"))),
            entry("default", filter(1, 1, (input, args) ->
                    Values.isNull(input) || Values.text(input).isBlank() ? args.getFirst() : input)),
            entry("plusDays", filter(1, 1, (input, args) -> Values.date(input)
                    .plusDays(Values.number(args.getFirst()).longValue()))),
            entry("minusDays", filter(1, 1, (input, args) -> Values.date(input)
                    .minusDays(Values.number(args.getFirst()).longValue())))
    );

    private Filters() {
    }

    /**
     * @throws TemplateException
     *         if there is no such filter, it does not take that many arguments or a literal
     *         argument is invalid, e.g. a JSON path
     */
    static void validate(final String name, final List<Expression> arguments) {
        final Filter filter = FILTERS.get(name);
        if (filter == null) {
            throw new TemplateException("Unknown filter '%s', known filters: %s".formatted(name,
                    FILTERS.keySet().stream().sorted().toList()));
        }
        if (arguments.size() < filter.minArguments() || arguments.size() > filter.maxArguments()) {
            throw new TemplateException("Filter '%s' takes %s arguments, got %d".formatted(name,
                    filter.minArguments() == filter.maxArguments()
                            ? String.valueOf(filter.minArguments())
                            : filter.minArguments() + " to " + filter.maxArguments(),
                    arguments.size()));
        }
        if (name.equals("path") && arguments.getFirst() instanceof Literal(final Object path)) {
            JsonPath.compile(Values.text(path));
        }
    }

    static Object apply(final String name, final Object input, final List<Object> arguments) {
        return FILTERS.get(name).body().apply(input, arguments);
    }

    private static Object path(final Object input, final List<Object> arguments) {
        final JsonNode node = input instanceof final JsonNode json ? json
                : Json.MAPPER.valueToTree(input);
        return JsonPath.compile(Values.text(arguments.getFirst())).evaluate(node);
    }

    /**
     * Picks a random element of an array, or the one at the given index; negative indexes count
     * from the end. Anything else is returned as is.
     */
    private static Object pick(final Object input, final List<Object> arguments) {
        if (Values.isNull(input)) {
            throw new TemplateException("Nothing to pick from, the value is null");
        }
        if (!(input instanceof final JsonNode node) || !node.isArray()) {
            return input;
        }
        if (node.isEmpty()) {
            throw new TemplateException("Nothing to pick from, the array is empty");
        }
        if (arguments.isEmpty()) {
            return node.get(ThreadLocalRandom.current().nextInt(node.size()));
        }
        final int index = Values.integer(arguments.getFirst());
        final int position = index < 0 ? node.size() + index : index;
        if (position < 0 || position >= node.size()) {
            throw new TemplateException("Cannot pick element %d of an array of %d".formatted(index,
                    node.size()));
        }
        return node.get(position);
    }

    private static Filter filter(final int minArguments, final int maxArguments, final Body body) {
        return new Filter(minArguments, maxArguments, body);
    }
}
