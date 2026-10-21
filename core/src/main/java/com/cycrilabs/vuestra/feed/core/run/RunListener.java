package com.cycrilabs.vuestra.feed.core.run;

/**
 * Notified about every finished request. Called concurrently from the request threads, so
 * implementations must be thread-safe and should return quickly.
 */
@FunctionalInterface
public interface RunListener {
    RunListener NONE = (result, progress) -> {
    };

    void onResult(RequestResult result, Progress progress);
}
