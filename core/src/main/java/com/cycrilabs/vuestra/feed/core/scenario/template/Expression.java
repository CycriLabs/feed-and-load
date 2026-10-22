package com.cycrilabs.vuestra.feed.core.scenario.template;

import java.util.List;

/**
 * The parsed content of a {@code {{…}}} placeholder.
 */
sealed interface Expression {
    /**
     * A string, number, boolean or {@code null}.
     */
    record Literal(Object value) implements Expression {
    }

    /**
     * A scenario parameter, {@code @let} value, {@code @setup} response or environment value.
     */
    record Variable(String name) implements Expression {
    }

    /**
     * A built-in function such as {@code $random.integer(1, 10)}.
     *
     * @param name
     *         without the dollar sign, e.g. {@code random.integer}
     */
    record Call(String name, List<Expression> arguments) implements Expression {
    }

    /**
     * A filter applied to a value, such as {@code firstName | slug}.
     */
    record Filtered(Expression input, String name, List<Expression> arguments)
            implements Expression {
    }
}
