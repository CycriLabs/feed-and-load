package com.cycrilabs.vuestra.feed.core.run;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import com.cycrilabs.vuestra.feed.core.report.RunReport;

/**
 * A started run.
 */
public final class RunHandle {
    private final CompletableFuture<RunReport> completion = new CompletableFuture<>();
    private volatile boolean cancelled;
    private Thread dispatcher;

    RunHandle() {
    }

    /**
     * Stops starting new requests. Requests in flight still complete and are part of the report.
     */
    public synchronized void cancel() {
        cancelled = true;
        // Interrupt only while dispatching, so waiting for the requests in flight is not cut short
        if (dispatcher != null) {
            dispatcher.interrupt();
        }
    }

    public boolean isCancelled() {
        return cancelled;
    }

    /**
     * @return completes with the report, or exceptionally if the run could not start, e.g. because
     * the login failed
     */
    public CompletableFuture<RunReport> completion() {
        return completion;
    }

    /**
     * Waits for the run to finish.
     *
     * @throws ExecutionException
     *         wrapping the reason the run could not start
     */
    public RunReport await() throws InterruptedException, ExecutionException {
        return completion.get();
    }

    synchronized void dispatching(final Thread thread) {
        dispatcher = thread;
    }

    void dispatched() {
        synchronized (this) {
            dispatcher = null;
        }
        // Clear an interrupt from a cancel() that raced with the end of dispatching
        Thread.interrupted();
    }
}
