package com.cycrilabs.vuestra.feed.cli;

import java.io.PrintWriter;

import com.cycrilabs.vuestra.feed.core.report.ReportFormatter;
import com.cycrilabs.vuestra.feed.core.report.RunReport;
import com.cycrilabs.vuestra.feed.core.run.Progress;
import com.cycrilabs.vuestra.feed.core.run.RequestResult;
import com.cycrilabs.vuestra.feed.core.run.RunListener;
import com.cycrilabs.vuestra.feed.core.run.RunRequest;

/**
 * Prints the progress on one line that is rewritten in place on a terminal, and every tenth of
 * the run otherwise, e.g. when the output goes to a CI log. Calls of other scenarios get a line
 * when they start and when they finish.
 */
final class ProgressPrinter implements RunListener {
    private static final long INTERVAL_NANOS = 200_000_000L;

    private final PrintWriter err;
    private final boolean terminal = System.console() != null;
    private long lastPrintNanos;
    private boolean lineOpen;
    private int lineLength;
    private int lastTenth;

    ProgressPrinter(final PrintWriter err) {
        this.err = err;
    }

    @Override
    public synchronized void onResult(final RequestResult result, final Progress progress) {
        final boolean last = progress.completed() == progress.total();
        if (terminal) {
            final long now = System.nanoTime();
            if (last || now - lastPrintNanos >= INTERVAL_NANOS) {
                lastPrintNanos = now;
                final String line = describe(progress);
                // Overwrite what is left of a longer line, e.g. when the time left gets shorter
                err.print("\r" + line + " ".repeat(Math.max(0, lineLength - line.length())));
                lineLength = line.length();
                lineOpen = true;
                err.flush();
            }
        } else {
            final int tenth = (int) (progress.fraction() * 10);
            if (tenth > lastTenth || last) {
                lastTenth = tenth;
                err.println(describe(progress));
                err.flush();
            }
        }
    }

    @Override
    public synchronized void onCallStarted(final RunRequest call) {
        finish();
        err.println(call.scenario().isPlaybook()
                ? "Calling the playbook %s…".formatted(call.scenario().id())
                : "Calling %s for %d record%s…".formatted(call.scenario().id(), call.count(),
                        call.count() == 1 ? "" : "s"));
        err.flush();
    }

    @Override
    public synchronized void onCallFinished(final RunReport report) {
        err.println("Called " + ReportFormatter.call(report));
        err.flush();
    }

    /**
     * Ends the line rewritten in place, so that what follows starts on its own line.
     */
    synchronized void finish() {
        if (lineOpen) {
            err.println();
            err.flush();
            lineOpen = false;
            lineLength = 0;
        }
    }

    private static String describe(final Progress progress) {
        return "%d/%d (%3.0f%%)  ok %d  failed %d%s".formatted(progress.completed(),
                progress.total(), progress.fraction() * 100, progress.succeeded(),
                progress.failed(),
                progress.estimate().map(estimate -> "  " + estimate.describe()).orElse(""));
    }
}
