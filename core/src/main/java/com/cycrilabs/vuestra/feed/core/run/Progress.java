package com.cycrilabs.vuestra.feed.core.run;

/**
 * Snapshot of a running feed.
 */
public record Progress(int total, int completed, int succeeded, int failed) {
    public double fraction() {
        return total == 0 ? 0 : (double) completed / total;
    }
}
