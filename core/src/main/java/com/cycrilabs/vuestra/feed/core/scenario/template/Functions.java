package com.cycrilabs.vuestra.feed.core.scenario.template;

import static java.util.Map.entry;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The built-in functions, written with a leading dollar sign. The {@code $random.*} names follow
 * the dynamic variables of the IntelliJ HTTP client; any other {@code $random.<provider>.<method>}
 * calls the faker.
 */
final class Functions {
    private static final String RANDOM = "random.";
    private static final String ALPHABETIC = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final String DIGITS = "0123456789";
    private static final String HEXADECIMAL = "0123456789abcdef";
    private static final int DEFAULT_MAX = 1000;

    @FunctionalInterface
    private interface Body {
        Object apply(Scope scope, List<Object> arguments);
    }

    private record Function(int minArguments, int maxArguments, Body body) {
    }

    private static final Map<String, Function> FUNCTIONS = Map.ofEntries(
            entry("uuid", function(0, 0, (scope, args) -> UUID.randomUUID().toString())),
            entry("random.uuid", function(0, 0, (scope, args) -> UUID.randomUUID().toString())),
            entry("timestamp", function(0, 0, (scope, args) -> Instant.now().getEpochSecond())),
            entry("isoTimestamp", function(0, 0, (scope, args) -> Instant.now().toString())),
            entry("randomInt", function(0, 0, (scope, args) -> random().nextLong(DEFAULT_MAX))),
            entry("today", function(0, 0, (scope, args) -> LocalDate.now(ZoneOffset.UTC))),
            entry("runTag", function(0, 0, (scope, args) -> scope.runTag())),
            entry("sequence", function(0, 0, (scope, args) -> scope.sequence())),
            entry("unique", function(0, 0, (scope, args) -> scope.uniqueSuffix())),
            entry("random.integer", function(0, 2, Functions::integer)),
            entry("random.float", function(0, 2, Functions::decimal)),
            entry("random.alphabetic", function(1, 1,
                    (scope, args) -> characters(ALPHABETIC, args.getFirst()))),
            entry("random.alphanumeric", function(1, 1,
                    (scope, args) -> characters(ALPHABETIC + DIGITS + "_", args.getFirst()))),
            entry("random.hexadecimal", function(1, 1,
                    (scope, args) -> characters(HEXADECIMAL, args.getFirst()))),
            entry("random.email", function(0, 0,
                    (scope, args) -> scope.faker().internet().emailAddress())),
            entry("random.oneOf", function(1, Integer.MAX_VALUE,
                    (scope, args) -> args.get(random().nextInt(args.size())))),
            entry("random.date", function(2, 2, Functions::date)),
            entry("random.dateTime", function(2, 2, Functions::dateTime)),
            entry("random.expression", function(1, 1,
                    (scope, args) -> scope.faker().expression(Values.text(args.getFirst()))))
    );

    private Functions() {
    }

    /**
     * @throws TemplateException
     *         if there is no such function or it does not take that many arguments
     */
    static void validate(final String name, final int arguments) {
        final Function function = FUNCTIONS.get(name);
        if (function == null) {
            if (name.startsWith(RANDOM)) {
                FakerCalls.validate(name.substring(RANDOM.length()), arguments);
                return;
            }
            throw new TemplateException("Unknown function '$%s'".formatted(name));
        }
        if (arguments < function.minArguments() || arguments > function.maxArguments()) {
            throw new TemplateException("'$%s' takes %s arguments, got %d".formatted(name,
                    function.minArguments() == function.maxArguments()
                            ? String.valueOf(function.minArguments())
                            : function.minArguments() + " to " + function.maxArguments(),
                    arguments));
        }
    }

    static Object call(final String name, final List<Object> arguments, final Scope scope) {
        final Function function = FUNCTIONS.get(name);
        if (function == null) {
            return FakerCalls.call(scope.faker(), name.substring(RANDOM.length()), arguments);
        }
        return function.body().apply(scope, arguments);
    }

    /**
     * @return a random integer from the first argument, inclusive, to the second, exclusive
     */
    private static Object integer(final Scope scope, final List<Object> arguments) {
        final long from = arguments.isEmpty() ? 0 : Values.number(arguments.get(0)).longValue();
        final long to = arguments.size() < 2 ? DEFAULT_MAX
                : Values.number(arguments.get(1)).longValue();
        requireOrdered(from, to);
        return from == to ? from : random().nextLong(from, to);
    }

    private static Object decimal(final Scope scope, final List<Object> arguments) {
        final double from = arguments.isEmpty() ? 0 : Values.number(arguments.get(0)).doubleValue();
        final double to = arguments.size() < 2 ? DEFAULT_MAX
                : Values.number(arguments.get(1)).doubleValue();
        requireOrdered(from, to);
        return from == to ? BigDecimal.valueOf(from) : BigDecimal.valueOf(random().nextDouble(from, to));
    }

    /**
     * @return a random date from the first argument to the second, both inclusive
     */
    private static Object date(final Scope scope, final List<Object> arguments) {
        final LocalDate from = Values.date(arguments.get(0));
        final LocalDate to = Values.date(arguments.get(1));
        requireOrdered(from, to);
        return from.plusDays(random().nextLong(ChronoUnit.DAYS.between(from, to) + 1));
    }

    /**
     * @return a random date and time, with milliseconds, from the start of the first date to the
     * end of the second, in UTC
     */
    private static Object dateTime(final Scope scope, final List<Object> arguments) {
        final LocalDate from = Values.date(arguments.get(0));
        final LocalDate to = Values.date(arguments.get(1));
        requireOrdered(from, to);
        final long start = from.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli();
        final long end = to.atTime(LocalTime.MAX).toInstant(ZoneOffset.UTC).toEpochMilli();
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(random().nextLong(start, end + 1)),
                ZoneOffset.UTC);
    }

    private static String characters(final String alphabet, final Object length) {
        final int count = Values.integer(length);
        final StringBuilder value = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            value.append(alphabet.charAt(random().nextInt(alphabet.length())));
        }
        return value.toString();
    }

    private static <T extends Comparable<T>> void requireOrdered(final T from, final T to) {
        if (from.compareTo(to) > 0) {
            throw new TemplateException("%s is after %s".formatted(from, to));
        }
    }

    private static Function function(final int minArguments, final int maxArguments,
            final Body body) {
        return new Function(minArguments, maxArguments, body);
    }

    private static ThreadLocalRandom random() {
        return ThreadLocalRandom.current();
    }
}
