package com.cycrilabs.vuestra.feed.core.scenario.template;

/**
 * The value of a variable that is not known, e.g. the response of a {@code @call} that a preview
 * does not run. A placeholder using it is left as it is, and the request is incomplete.
 *
 * @param reason
 *         why the value is not known, for messages
 * @see Scope#incomplete()
 */
public record Unavailable(String reason) {
}
