package com.cycrilabs.vuestra.feed.core.scenario;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import com.cycrilabs.vuestra.feed.core.http.Json;

/**
 * A request to send to the API, with all placeholders filled in.
 *
 * @param url
 *         an API path starting with a slash, or an absolute URL
 * @param headers
 *         in the order of the scenario file
 * @param body
 *         {@code null} if the request has none
 * @param complete
 *         {@code false} if placeholders were left as they are because their values are not known,
 *         e.g. in a preview that does not run the calls of the scenario; such a request must not
 *         be sent
 */
public record FeedRequest(String method, String url, Map<String, String> headers, String body,
        boolean complete) {
    public FeedRequest {
        headers = Collections.unmodifiableMap(new LinkedHashMap<>(headers));
    }

    /**
     * A request with all placeholders filled in.
     */
    public FeedRequest(final String method, final String url, final Map<String, String> headers,
            final String body) {
        this(method, url, headers, body, true);
    }

    /**
     * @return the value of the header, ignoring the case of its name, or {@code null}
     */
    public String header(final String name) {
        return headers.entrySet().stream()
                .filter(header -> header.getKey().equalsIgnoreCase(name))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    /**
     * @return the request in the format of the scenario files, with a pretty-printed JSON body
     */
    public String format() {
        final StringBuilder text = new StringBuilder();
        text.append(method).append(' ').append(url).append('\n');
        headers.forEach((name, value) -> text.append(name).append(": ").append(value).append('\n'));
        if (body != null) {
            text.append('\n').append(complete ? Json.pretty(body) : body).append('\n');
        }
        return text.toString();
    }
}
