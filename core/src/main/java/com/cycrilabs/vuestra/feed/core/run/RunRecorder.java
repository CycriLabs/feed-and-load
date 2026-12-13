package com.cycrilabs.vuestra.feed.core.run;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Collects the results of a run and keeps the listener informed. The run is timed from its
 * creation, so create it right before the first request.
 */
final class RunRecorder {
    private final int total;
    private final RunListener listener;
    private final ConcurrentLinkedQueue<RequestResult> results = new ConcurrentLinkedQueue<>();
    private final ThroughputEstimator estimator = new ThroughputEstimator(System::nanoTime);

    private int completed;
    private int succeeded;
    private int failed;

    RunRecorder(final int total, final RunListener listener) {
        this.total = total;
        this.listener = listener;
    }

    void record(final RequestResult result) {
        results.add(result);
        final Progress progress;
        synchronized (this) {
            completed++;
            if (result.successful()) {
                succeeded++;
            } else {
                failed++;
            }
            progress = new Progress(total, completed, succeeded, failed,
                    estimator.estimate(completed, total));
        }
        listener.onResult(result, progress);
    }

    List<RequestResult> results() {
        return results.stream().sorted(Comparator.comparingLong(RequestResult::sequence)).toList();
    }
}
