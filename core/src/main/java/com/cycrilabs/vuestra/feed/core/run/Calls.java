package com.cycrilabs.vuestra.feed.core.run;

import java.io.IOException;
import java.util.Map;

import com.cycrilabs.vuestra.feed.core.scenario.ScenarioCall;
import com.cycrilabs.vuestra.feed.core.scenario.template.Unavailable;

/**
 * Runs the {@code @call}s of a scenario while its {@link ScenarioSession} opens.
 */
@FunctionalInterface
public interface Calls {
    /**
     * Does not run the calls, e.g. for a preview, as they create data. Their values are
     * {@link Unavailable}, so the placeholders using them are left as they are.
     */
    Calls SKIP = (call, arguments) -> new Unavailable(
            "the call of '%s' in line %d is not run here".formatted(call.scenario(), call.line()));

    /**
     * @param arguments
     *         the filled-in arguments of the call
     * @return the value of the call, bound to its setup name
     * @throws IllegalStateException
     *         if the called scenario cannot run or a request of it fails
     */
    Object run(ScenarioCall call, Map<String, String> arguments)
            throws IOException, InterruptedException;
}
