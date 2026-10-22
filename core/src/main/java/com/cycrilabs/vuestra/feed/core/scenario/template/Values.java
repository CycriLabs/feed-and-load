package com.cycrilabs.vuestra.feed.core.scenario.template;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

import com.cycrilabs.vuestra.feed.core.http.Json;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Conversions of the values placeholders evaluate to: strings, numbers, booleans, dates, JSON
 * nodes of setup responses and {@code null}.
 */
final class Values {
    /**
     * JSON that is inserted as is, e.g. the result of the {@code json} filter.
     */
    record RawJson(String json) {
    }

    private Values() {
    }

    static String render(final Object value, final Escaping escaping) {
        return switch (value) {
            case null -> "";
            case final RawJson raw -> raw.json();
            case final JsonNode node when !node.isValueNode() -> node.toString();
            default -> escaping.escape(text(value));
        };
    }

    /**
     * @return the value as plain text; {@code null} becomes the empty string
     */
    static String text(final Object value) {
        return switch (value) {
            case null -> "";
            case final RawJson raw -> raw.json();
            case final JsonNode node when node.isNull() || node.isMissingNode() -> "";
            case final JsonNode node when node.isValueNode() -> node.asText();
            case final JsonNode node -> node.toString();
            case final BigDecimal number -> number.toPlainString();
            case final Double number -> BigDecimal.valueOf(number).toPlainString();
            case final Float number -> BigDecimal.valueOf(number).toPlainString();
            case final LocalDateTime dateTime ->
                    dateTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            default -> value.toString();
        };
    }

    static RawJson json(final Object value) {
        return switch (value) {
            case null -> new RawJson("null");
            case final RawJson raw -> raw;
            case final JsonNode node when node.isMissingNode() -> new RawJson("null");
            case final JsonNode node -> new RawJson(node.toString());
            case final Boolean bool -> new RawJson(bool.toString());
            case final Number number -> new RawJson(text(number));
            default -> new RawJson(Json.write(text(value)));
        };
    }

    static boolean isNull(final Object value) {
        return value == null || value instanceof final JsonNode node
                && (node.isNull() || node.isMissingNode());
    }

    static BigDecimal number(final Object value) {
        if (value instanceof final BigDecimal number) {
            return number;
        }
        if (value instanceof final JsonNode node && node.isNumber()) {
            return node.decimalValue();
        }
        try {
            return new BigDecimal(text(value).strip());
        } catch (final NumberFormatException e) {
            throw new TemplateException("Expected a number but got '%s'".formatted(text(value)));
        }
    }

    static int integer(final Object value) {
        try {
            return number(value).intValueExact();
        } catch (final ArithmeticException e) {
            throw new TemplateException("Expected an integer but got '%s'".formatted(text(value)));
        }
    }

    static LocalDate date(final Object value) {
        if (value instanceof final LocalDate date) {
            return date;
        }
        if (value instanceof final LocalDateTime dateTime) {
            return dateTime.toLocalDate();
        }
        try {
            return LocalDate.parse(text(value).strip());
        } catch (final DateTimeParseException e) {
            throw new TemplateException(
                    "Expected a date like 2026-01-31 but got '%s'".formatted(text(value)));
        }
    }
}
