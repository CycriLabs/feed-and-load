package com.cycrilabs.vuestra.feed.core.report;

import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Plain-text summary of a run for the terminal and the GUI log.
 */
public final class ReportFormatter {
    private static final int TOP_ERRORS = 5;

    private ReportFormatter() {
    }

    public static String summary(final RunReport report) {
        final RunReport.Summary summary = report.summary();
        final LatencyStats latency = summary.latency();
        final StringBuilder text = new StringBuilder();
        line(text, report.playbook() ? "Playbook" : "Scenario", "%s on %s (%s), run tag %s",
                report.scenario(), report.environment(), report.apiUrl(), report.runTag());
        calls(text, "", report);
        if (report.playbook()) {
            line(text, "Duration", "%.1f s%s", summary.durationSeconds(),
                    report.cancelled() ? " (cancelled)" : "");
            return text.toString();
        }
        line(text, "Requests", "%d of %d completed, %d succeeded, %d failed%s",
                summary.completed(), report.requested(), summary.succeeded(), summary.failed(),
                report.cancelled() ? " (cancelled)" : "");
        line(text, "Duration", "%.1f s, %.1f req/s", summary.durationSeconds(),
                summary.throughputPerSecond());
        line(text, "Latency", "min %.0f ms, mean %.0f ms, p50 %.0f ms, p95 %.0f ms, p99 %.0f ms, "
                        + "max %.0f ms", latency.minMillis(), latency.meanMillis(),
                latency.p50Millis(), latency.p95Millis(), latency.p99Millis(),
                latency.maxMillis());
        line(text, "Statuses", "%s", report.statusCounts().entrySet().stream()
                .map(entry -> entry.getKey() + ": " + entry.getValue())
                .collect(Collectors.joining(", ")));

        if (summary.failed() > 0) {
            text.append("Most frequent errors:\n");
            for (final Map.Entry<String, Long> error : report.topErrors(TOP_ERRORS)) {
                text.append("  %5d× %s%n".formatted(error.getValue(),
                        error.getKey().replace('\n', ' ')));
            }
        }
        return text.toString();
    }

    /**
     * @return e.g. {@code persons: 20 of 20 succeeded, 1.2 s}, or for a playbook
     * {@code seed: playbook, 0.4 s}
     */
    public static String call(final RunReport call) {
        final RunReport.Summary summary = call.summary();
        return String.format(Locale.ROOT, "%s: %s, %.1f s%s", call.scenario(), call.playbook()
                        ? "playbook" : "%d of %d succeeded".formatted(summary.succeeded(),
                        call.requested()), summary.durationSeconds(),
                call.cancelled() ? " (cancelled)" : "");
    }

    /**
     * A line per call, also of the called scenarios, e.g. {@code seed › persons: …}.
     */
    private static void calls(final StringBuilder text, final String path,
            final RunReport report) {
        for (final RunReport call : report.calls()) {
            line(text, "Call", "%s%s", path, call(call));
            calls(text, path + call.scenario() + " › ", call);
        }
    }

    private static void line(final StringBuilder text, final String label, final String format,
            final Object... arguments) {
        text.append("%-9s %s%n".formatted(label, String.format(Locale.ROOT, format, arguments)));
    }
}
