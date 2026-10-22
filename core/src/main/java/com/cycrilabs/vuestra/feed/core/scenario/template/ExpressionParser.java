package com.cycrilabs.vuestra.feed.core.scenario.template;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import com.cycrilabs.vuestra.feed.core.scenario.template.Expression.Call;
import com.cycrilabs.vuestra.feed.core.scenario.template.Expression.Filtered;
import com.cycrilabs.vuestra.feed.core.scenario.template.Expression.Literal;
import com.cycrilabs.vuestra.feed.core.scenario.template.Expression.Variable;

/**
 * Parses the content of a placeholder:
 *
 * <pre>
 * pipeline  = operand { "|" name [ arguments ] }
 * operand   = "$" name { "." name } [ arguments ] | string | number | true | false | null | name
 * arguments = "(" [ pipeline { "," pipeline } ] ")"
 * </pre>
 * <p>
 * Names may contain hyphens, e.g. {@code account-id}.
 */
final class ExpressionParser {
    private final String text;
    private int position;

    private ExpressionParser(final String text) {
        this.text = text;
    }

    static Expression parse(final String text) {
        final ExpressionParser parser = new ExpressionParser(text);
        final Expression expression = parser.pipeline();
        parser.skipSpaces();
        if (!parser.atEnd()) {
            throw parser.error("Unexpected '%s'".formatted(text.substring(parser.position)));
        }
        return expression;
    }

    private Expression pipeline() {
        Expression expression = operand();
        skipSpaces();
        while (!atEnd() && peek() == '|') {
            position++;
            skipSpaces();
            final String name = name("a filter name");
            expression = new Filtered(expression, name, optionalArguments());
            skipSpaces();
        }
        return expression;
    }

    private Expression operand() {
        skipSpaces();
        if (atEnd()) {
            throw error("Expected a value");
        }
        final char c = peek();
        if (c == '$') {
            position++;
            final StringBuilder name = new StringBuilder(name("a function name"));
            while (!atEnd() && peek() == '.') {
                position++;
                name.append('.').append(name("a function name"));
            }
            return new Call(name.toString(), optionalArguments());
        }
        if (c == '\'' || c == '"') {
            return new Literal(string(c));
        }
        if (c == '-' || Character.isDigit(c)) {
            return new Literal(number());
        }
        final String name = name("a value");
        return switch (name) {
            case "true" -> new Literal(Boolean.TRUE);
            case "false" -> new Literal(Boolean.FALSE);
            case "null" -> new Literal(null);
            default -> new Variable(name);
        };
    }

    private List<Expression> optionalArguments() {
        skipSpaces();
        if (atEnd() || peek() != '(') {
            return List.of();
        }
        position++;
        final List<Expression> arguments = new ArrayList<>();
        skipSpaces();
        if (!atEnd() && peek() == ')') {
            position++;
            return arguments;
        }
        while (true) {
            arguments.add(pipeline());
            skipSpaces();
            if (atEnd()) {
                throw error("Missing ')'");
            }
            final char c = text.charAt(position++);
            if (c == ')') {
                return arguments;
            }
            if (c != ',') {
                throw error("Expected ',' or ')' but got '%s'".formatted(c));
            }
        }
    }

    private String name(final String expected) {
        final int start = position;
        if (atEnd() || !(Character.isLetter(peek()) || peek() == '_')) {
            throw error("Expected " + expected);
        }
        while (!atEnd() && (Character.isLetterOrDigit(peek()) || peek() == '_' || peek() == '-')) {
            position++;
        }
        return text.substring(start, position);
    }

    private String string(final char quote) {
        position++;
        final StringBuilder value = new StringBuilder();
        while (!atEnd()) {
            final char c = text.charAt(position++);
            if (c == quote) {
                return value.toString();
            }
            if (c == '\\' && !atEnd()) {
                value.append(text.charAt(position++));
            } else {
                value.append(c);
            }
        }
        throw error("Missing closing " + quote);
    }

    private Object number() {
        final int start = position;
        if (peek() == '-') {
            position++;
        }
        while (!atEnd() && (Character.isDigit(peek()) || peek() == '.')) {
            position++;
        }
        final String value = text.substring(start, position);
        try {
            return value.contains(".") ? new BigDecimal(value) : (Object) Long.parseLong(value);
        } catch (final NumberFormatException e) {
            throw error("Invalid number '%s'".formatted(value));
        }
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
        return new TemplateException(message + " at position " + (position + 1));
    }
}
