package com.cycrilabs.eam;

import org.jspecify.annotations.Nullable;

public class RandomFaker {
    /**
     * Returns a random enum value from the given enum class.
     *
     * @param enumClass
     *         the enum class
     * @param <T>
     *         the enum type
     * @return a random enum constant
     */
    public static <T extends Enum<T>> T randomEnum(final Class<T> enumClass) {
        final T[] values = enumClass.getEnumConstants();
        if (values == null || values.length == 0) {
            throw new IllegalArgumentException("Enum class must have at least one constant");
        }
        final int randomIndex = (int) (Math.random() * values.length);
        return values[randomIndex];
    }

    /**
     * Converts a string to an enum constant of the specified enum class, ignoring case.
     *
     * @param value
     *         the string value to convert
     * @param enumClass
     *         the enum class to convert to
     * @param <T>
     *         the enum type
     * @return the corresponding enum constant, or null if no match is found
     */
    public static <T extends Enum<T>> T stringToEnum(final @Nullable String value,
            final Class<T> enumClass) {
        if (value != null) {
            for (final T enumConstant : enumClass.getEnumConstants()) {
                if (enumConstant.name().equalsIgnoreCase(value)) {
                    return enumConstant;
                }
            }
        }
        return null;
    }

    /**
     * Generates a random string based on the provided pattern and length.
     *
     * @param input
     *         the input to use for generating the string
     * @param length
     *         the desired length of the generated string
     * @return a random string based on the input and length, all uppercase
     */
    public static String randomPattern(final String input, final int length) {
        if (input == null || input.isEmpty() || length <= 0) {
            throw new IllegalArgumentException(
                    "Input string must not be null/empty and length must be positive");
        }
        final StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            final int randomIndex = (int) (Math.random() * input.length());
            final char c = input.charAt(randomIndex);
            sb.append(Character.toUpperCase(c));
        }
        return sb.toString();
    }
}
