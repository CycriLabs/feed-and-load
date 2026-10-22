package com.cycrilabs.vuestra.feed.core.scenario.template;

import com.fasterxml.jackson.core.io.JsonStringEncoder;

/**
 * How the text of a placeholder is inserted into the surrounding template.
 */
public enum Escaping {
    /**
     * As is, e.g. into URLs and headers.
     */
    NONE {
        @Override
        String escape(final String text) {
            return text;
        }
    },
    /**
     * Escaped for use within a JSON string, so that {@code "{{name}}"} stays valid JSON when the
     * name contains quotes. Raw JSON values, such as those of the {@code json} filter, are not
     * escaped.
     */
    JSON {
        @Override
        String escape(final String text) {
            return new String(JsonStringEncoder.getInstance().quoteAsString(text));
        }
    };

    abstract String escape(String text);
}
