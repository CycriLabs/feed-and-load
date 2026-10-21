package com.cycrilabs.vuestra.feed.core.scenario;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * A value a scenario needs from the user, e.g. the account to create transactions in.
 *
 * @param defaultValue
 *         used when no value is given; {@code null} if the parameter has none
 */
public record ScenarioParameter(
        String name,
        String description,
        boolean required,
        String defaultValue,
        Consumer<String> validator
) {
    public static ScenarioParameter required(final String name, final String description) {
        return new ScenarioParameter(name, description, true, null, value -> {
        });
    }

    public static ScenarioParameter optional(final String name, final String description,
            final String defaultValue) {
        return new ScenarioParameter(name, description, false, defaultValue, value -> {
        });
    }

    public ScenarioParameter uuid() {
        return withValidator(value -> {
            try {
                UUID.fromString(value);
            } catch (final IllegalArgumentException e) {
                throw new IllegalArgumentException(
                        "Parameter '%s' must be a UUID, got '%s'".formatted(name, value));
            }
        });
    }

    public ScenarioParameter date() {
        return withValidator(value -> {
            try {
                LocalDate.parse(value);
            } catch (final DateTimeParseException e) {
                throw new IllegalArgumentException(
                        "Parameter '%s' must be a date like 2026-01-31, got '%s'".formatted(name,
                                value));
            }
        });
    }

    void validate(final String value) {
        validator.accept(value);
    }

    private ScenarioParameter withValidator(final Consumer<String> newValidator) {
        return new ScenarioParameter(name, description, required, defaultValue, newValidator);
    }
}
