package com.cycrilabs.vuestra.feed.core.run;

import java.time.Instant;

/**
 * The outcome of one request.
 *
 * @param status
 *         HTTP status, {@code 0} if there was no response
 * @param durationMillis
 *         time until the response arrived or the request failed
 * @param error
 *         {@code null} on success, otherwise the (abbreviated) response body or exception message
 */
public record RequestResult(
        long sequence,
        Instant startedAt,
        int status,
        double durationMillis,
        String error
) {
    public static final int NO_RESPONSE = 0;

    public boolean successful() {
        return error == null && status >= 200 && status < 300;
    }

    public boolean responded() {
        return status != NO_RESPONSE;
    }
}
