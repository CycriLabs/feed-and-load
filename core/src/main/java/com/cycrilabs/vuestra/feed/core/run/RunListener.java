package com.cycrilabs.vuestra.feed.core.run;

import com.cycrilabs.vuestra.feed.core.report.RunReport;

/**
 * Notified about every finished request of the records, and about the calls of other scenarios.
 * Called concurrently from the request threads, so implementations must be thread-safe and should
 * return quickly.
 */
@FunctionalInterface
public interface RunListener {
    RunListener NONE = (result, progress) -> {
    };

    /**
     * A request for a record of the scenario finished; those of called scenarios are not
     * reported.
     */
    void onResult(RequestResult result, Progress progress);

    /**
     * A {@code @call} of another scenario starts, also one in a called scenario.
     *
     * @param call
     *         the scenario called, with its parameters and number of records
     */
    default void onCallStarted(final RunRequest call) {
    }

    /**
     * A {@code @call} of another scenario finished, successfully or not.
     */
    default void onCallFinished(final RunReport report) {
    }
}
