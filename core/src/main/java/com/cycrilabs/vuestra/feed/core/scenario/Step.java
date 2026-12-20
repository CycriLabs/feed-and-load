package com.cycrilabs.vuestra.feed.core.scenario;

/**
 * A block of a scenario file that runs once, before the first record: a {@code @setup} request or
 * a {@code @call} of another scenario.
 */
public sealed interface Step permits RequestTemplate, ScenarioCall {
    /**
     * @return the variable the response is bound to, {@code null} if it is not bound
     */
    String setupName();

    /**
     * @return the line of the request or {@code @call} in the file
     */
    int line();
}
