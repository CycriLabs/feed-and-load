package com.cycrilabs.vuestra.feed.core.scenario.template;

/**
 * A template that cannot be parsed, or a placeholder that cannot be filled in.
 */
public class TemplateException extends IllegalArgumentException {
    public TemplateException(final String message) {
        super(message);
    }

    public TemplateException(final String message, final Throwable cause) {
        super(message, cause);
    }
}
