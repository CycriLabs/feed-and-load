package com.cycrilabs.vuestra.feed.core.scenario.template;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.cycrilabs.vuestra.feed.core.scenario.template.Expression.Call;
import com.cycrilabs.vuestra.feed.core.scenario.template.Expression.Filtered;
import com.cycrilabs.vuestra.feed.core.scenario.template.Expression.Literal;
import com.cycrilabs.vuestra.feed.core.scenario.template.Expression.Variable;

/**
 * Text with {@code {{…}}} placeholders, e.g. {@code "{{firstName | slug}}@{{email-domain}}"}.
 */
public final class Template {
    private static final String OPEN = "{{";
    private static final String CLOSE = "}}";

    private sealed interface Segment {
    }

    private record Text(String text) implements Segment {
    }

    private record Placeholder(String source, Expression expression, int line) implements Segment {
    }

    private final List<Segment> segments;

    private Template(final List<Segment> segments) {
        this.segments = segments;
    }

    /**
     * @param line
     *         the line the text starts at in its file, for error messages
     * @throws TemplateException
     *         if a placeholder is not closed or cannot be parsed
     */
    public static Template parse(final String text, final int line) {
        final List<Segment> segments = new ArrayList<>();
        int position = 0;
        while (position < text.length()) {
            final int open = text.indexOf(OPEN, position);
            if (open < 0) {
                segments.add(new Text(text.substring(position)));
                break;
            }
            if (open > position) {
                segments.add(new Text(text.substring(position, open)));
            }
            final int placeholderLine = line + count(text, '\n', open);
            final int close = text.indexOf(CLOSE, open + OPEN.length());
            if (close < 0) {
                throw new TemplateException("Line %d: '%s' is not closed with '%s'".formatted(
                        placeholderLine, OPEN, CLOSE));
            }
            final String source = text.substring(open + OPEN.length(), close);
            try {
                segments.add(new Placeholder(source.strip(), ExpressionParser.parse(source),
                        placeholderLine));
            } catch (final TemplateException e) {
                throw new TemplateException("Line %d: {{%s}}: %s".formatted(placeholderLine,
                        source.strip(), e.getMessage()), e);
            }
            position = close + CLOSE.length();
        }
        return new Template(List.copyOf(segments));
    }

    /**
     * Checks that every variable, function and filter exists, so that typos are reported when a
     * scenario is loaded rather than for every request.
     *
     * @param variables
     *         the names that are defined where the template is used
     * @throws TemplateException
     *         naming the line of the first problem
     */
    public void validate(final Set<String> variables) {
        for (final Segment segment : segments) {
            if (segment instanceof final Placeholder placeholder) {
                try {
                    validate(placeholder.expression(), variables);
                } catch (final TemplateException e) {
                    throw new TemplateException("Line %d: {{%s}}: %s".formatted(placeholder.line(),
                            placeholder.source(), e.getMessage()), e);
                }
            }
        }
    }

    /**
     * Fills in the placeholders. A placeholder that uses an {@link Unavailable} value is left as it
     * is and marks the scope {@link Scope#incomplete() incomplete}.
     */
    public String render(final Scope scope, final Escaping escaping) {
        final StringBuilder text = new StringBuilder();
        for (final Segment segment : segments) {
            switch (segment) {
                case Text(final String value) -> text.append(value);
                case final Placeholder placeholder -> {
                    try {
                        text.append(Values.render(evaluate(placeholder, scope), escaping));
                    } catch (final UnavailableValue e) {
                        scope.unavailable(e.value());
                        text.append(OPEN).append(placeholder.source()).append(CLOSE);
                    }
                }
            }
        }
        return text.toString();
    }

    /**
     * @return the typed value if the template is a single placeholder, e.g. a number or the JSON
     * of a setup response, otherwise the rendered text; {@link Unavailable} if the single
     * placeholder uses such a value
     */
    public Object evaluate(final Scope scope) {
        if (segments.size() == 1 && segments.getFirst() instanceof final Placeholder placeholder) {
            try {
                return evaluate(placeholder, scope);
            } catch (final UnavailableValue e) {
                return e.value();
            }
        }
        return render(scope, Escaping.NONE);
    }

    private static Object evaluate(final Placeholder placeholder, final Scope scope) {
        try {
            return evaluate(placeholder.expression(), scope);
        } catch (final UnavailableValue e) {
            throw e;
        } catch (final RuntimeException e) {
            throw new TemplateException("Line %d: {{%s}}: %s".formatted(placeholder.line(),
                    placeholder.source(), e.getMessage()), e);
        }
    }

    private static Object evaluate(final Expression expression, final Scope scope) {
        return switch (expression) {
            case Literal(final Object value) -> value;
            case Variable(final String name) -> {
                final Object value = scope.variable(name);
                if (value instanceof final Unavailable unavailable) {
                    throw new UnavailableValue(unavailable);
                }
                yield value;
            }
            case Call(final String name, final List<Expression> arguments) ->
                    Functions.call(name, evaluate(arguments, scope), scope);
            case Filtered(final Expression input, final String name,
                          final List<Expression> arguments) ->
                    Filters.apply(name, evaluate(input, scope), evaluate(arguments, scope));
        };
    }

    private static List<Object> evaluate(final List<Expression> expressions, final Scope scope) {
        // Not Stream.toList(), the values may be null
        final List<Object> values = new ArrayList<>(expressions.size());
        for (final Expression expression : expressions) {
            values.add(evaluate(expression, scope));
        }
        return values;
    }

    private static void validate(final Expression expression, final Set<String> variables) {
        switch (expression) {
            case Literal literal -> {
            }
            case Variable(final String name) -> {
                if (!variables.contains(name)) {
                    throw new TemplateException("Unknown variable '%s', known variables: %s"
                            .formatted(name, variables.stream().sorted().toList()));
                }
            }
            case Call(final String name, final List<Expression> arguments) -> {
                Functions.validate(name, arguments.size());
                arguments.forEach(argument -> validate(argument, variables));
            }
            case Filtered(final Expression input, final String name,
                          final List<Expression> arguments) -> {
                validate(input, variables);
                Filters.validate(name, arguments);
                arguments.forEach(argument -> validate(argument, variables));
            }
        }
    }

    /**
     * Ends the evaluation of a placeholder that uses an {@link Unavailable} value.
     */
    private static final class UnavailableValue extends RuntimeException {
        private final transient Unavailable value;

        UnavailableValue(final Unavailable value) {
            super(value.reason(), null, false, false);
            this.value = value;
        }

        Unavailable value() {
            return value;
        }
    }

    private static int count(final String text, final char c, final int end) {
        int count = 0;
        for (int i = 0; i < end; i++) {
            if (text.charAt(i) == c) {
                count++;
            }
        }
        return count;
    }
}
