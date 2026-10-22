package com.cycrilabs.vuestra.feed.core.scenario.template;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.cycrilabs.vuestra.feed.core.http.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.BooleanNode;
import com.fasterxml.jackson.databind.node.DecimalNode;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.TextNode;

/**
 * The subset of JSONPath needed to select values from setup responses: {@code $}, {@code .name},
 * {@code ['name']}, {@code [0]}, {@code [-1]}, {@code [*]}, {@code .*} and filters like
 * {@code [?(@.type == 'SOFTWARE')]} with {@code ==} and {@code !=}.
 * <p>
 * A path with a wildcard or filter evaluates to an array of all matches, any other path to the
 * single match or {@code null}.
 */
final class JsonPath {
    private static final Map<String, JsonPath> COMPILED = new ConcurrentHashMap<>();

    private sealed interface Step {
    }

    private record Field(String name) implements Step {
    }

    private record Index(int index) implements Step {
    }

    private record Wildcard() implements Step {
    }

    private record Filter(List<String> fields, boolean equal, JsonNode value) implements Step {
    }

    private final List<Step> steps;
    private final boolean definite;

    private JsonPath(final List<Step> steps) {
        this.steps = steps;
        this.definite = steps.stream().noneMatch(s -> s instanceof Wildcard || s instanceof Filter);
    }

    static JsonPath compile(final String expression) {
        return COMPILED.computeIfAbsent(expression, JsonPath::parse);
    }

    JsonNode evaluate(final JsonNode root) {
        List<JsonNode> current = List.of(root);
        for (final Step step : steps) {
            final List<JsonNode> next = new ArrayList<>();
            for (final JsonNode node : current) {
                apply(step, node, next);
            }
            current = next;
        }
        if (definite) {
            return current.isEmpty() ? NullNode.getInstance() : current.getFirst();
        }
        final ArrayNode matches = Json.MAPPER.createArrayNode();
        current.forEach(matches::add);
        return matches;
    }

    private static void apply(final Step step, final JsonNode node, final List<JsonNode> next) {
        switch (step) {
            case Field(final String name) -> {
                if (node.isObject() && node.has(name)) {
                    next.add(node.get(name));
                }
            }
            case Index(final int index) -> {
                final int position = index < 0 ? node.size() + index : index;
                if (node.isArray() && position >= 0 && position < node.size()) {
                    next.add(node.get(position));
                }
            }
            case Wildcard() -> {
                if (node.isContainerNode()) {
                    node.forEach(next::add);
                }
            }
            case Filter(final List<String> fields, final boolean equal, final JsonNode value) -> {
                if (node.isContainerNode()) {
                    for (final JsonNode element : node) {
                        if (matches(resolve(element, fields), value) == equal) {
                            next.add(element);
                        }
                    }
                }
            }
        }
    }

    private static JsonNode resolve(final JsonNode element, final List<String> fields) {
        JsonNode node = element;
        for (final String field : fields) {
            node = node == null ? null : node.get(field);
        }
        return node;
    }

    private static boolean matches(final JsonNode actual, final JsonNode expected) {
        if (expected.isNull()) {
            return actual == null || actual.isNull();
        }
        if (actual == null) {
            return false;
        }
        if (expected.isNumber()) {
            return actual.isNumber() && actual.decimalValue().compareTo(expected.decimalValue()) == 0;
        }
        return actual.equals(expected);
    }

    private static JsonPath parse(final String expression) {
        return new Parser(expression).parse();
    }

    private static final class Parser {
        private final String text;
        private int position;

        Parser(final String text) {
            this.text = text.strip();
        }

        JsonPath parse() {
            expect('$');
            final List<Step> steps = new ArrayList<>();
            while (!atEnd()) {
                final char c = text.charAt(position++);
                if (c == '.') {
                    if (!atEnd() && peek() == '*') {
                        position++;
                        steps.add(new Wildcard());
                    } else {
                        steps.add(new Field(name()));
                    }
                } else if (c == '[') {
                    steps.add(bracket());
                } else {
                    throw error("Unexpected '%s'".formatted(c));
                }
            }
            return new JsonPath(List.copyOf(steps));
        }

        private Step bracket() {
            if (atEnd()) {
                throw error("Missing ']'");
            }
            final Step step;
            if (peek() == '*') {
                position++;
                step = new Wildcard();
            } else if (peek() == '\'' || peek() == '"') {
                step = new Field(string());
            } else if (peek() == '?') {
                step = filter();
            } else {
                final int start = position;
                while (!atEnd() && (Character.isDigit(peek()) || peek() == '-')) {
                    position++;
                }
                try {
                    step = new Index(Integer.parseInt(text.substring(start, position)));
                } catch (final NumberFormatException e) {
                    throw error("Expected an index, '*', a quoted name or a filter");
                }
            }
            expect(']');
            return step;
        }

        private Filter filter() {
            expect('?');
            expect('(');
            skipSpaces();
            expect('@');
            final List<String> fields = new ArrayList<>();
            while (!atEnd() && peek() == '.') {
                position++;
                fields.add(name());
            }
            skipSpaces();
            final boolean equal;
            if (text.startsWith("==", position)) {
                equal = true;
            } else if (text.startsWith("!=", position)) {
                equal = false;
            } else {
                throw error("Expected '==' or '!='");
            }
            position += 2;
            skipSpaces();
            final JsonNode value = literal();
            skipSpaces();
            expect(')');
            return new Filter(List.copyOf(fields), equal, value);
        }

        private JsonNode literal() {
            if (atEnd()) {
                throw error("Expected a value");
            }
            if (peek() == '\'' || peek() == '"') {
                return TextNode.valueOf(string());
            }
            final int start = position;
            while (!atEnd() && peek() != ')' && !Character.isWhitespace(peek())) {
                position++;
            }
            final String value = text.substring(start, position);
            return switch (value) {
                case "true" -> BooleanNode.TRUE;
                case "false" -> BooleanNode.FALSE;
                case "null" -> NullNode.getInstance();
                default -> {
                    try {
                        yield DecimalNode.valueOf(new BigDecimal(value));
                    } catch (final NumberFormatException e) {
                        throw error("Expected a quoted string, number, true, false or null");
                    }
                }
            };
        }

        private String name() {
            final int start = position;
            while (!atEnd() && (Character.isLetterOrDigit(peek()) || peek() == '_'
                    || peek() == '-' || peek() == '$')) {
                position++;
            }
            if (start == position) {
                throw error("Expected a name");
            }
            return text.substring(start, position);
        }

        private String string() {
            final char quote = text.charAt(position++);
            final int end = text.indexOf(quote, position);
            if (end < 0) {
                throw error("Missing closing " + quote);
            }
            final String value = text.substring(position, end);
            position = end + 1;
            return value;
        }

        private void expect(final char c) {
            if (atEnd() || peek() != c) {
                throw error("Expected '%s'".formatted(c));
            }
            position++;
        }

        private void skipSpaces() {
            while (!atEnd() && Character.isWhitespace(peek())) {
                position++;
            }
        }

        private char peek() {
            return text.charAt(position);
        }

        private boolean atEnd() {
            return position >= text.length();
        }

        private TemplateException error(final String message) {
            return new TemplateException(
                    "Invalid JSON path '%s': %s at position %d".formatted(text, message,
                            position + 1));
        }
    }
}
