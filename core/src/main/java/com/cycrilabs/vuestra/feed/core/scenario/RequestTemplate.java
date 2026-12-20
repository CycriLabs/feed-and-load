package com.cycrilabs.vuestra.feed.core.scenario;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.cycrilabs.vuestra.feed.core.http.Json;
import com.cycrilabs.vuestra.feed.core.scenario.template.Escaping;
import com.cycrilabs.vuestra.feed.core.scenario.template.Scope;
import com.cycrilabs.vuestra.feed.core.scenario.template.Template;
import com.cycrilabs.vuestra.feed.core.scenario.template.TemplateException;
import com.fasterxml.jackson.core.JsonProcessingException;

/**
 * One request of a scenario file, between two {@code ###} separators: a {@code @setup} request or
 * the request sent for every record.
 *
 * @param setupName
 *         the variable the response is bound to for a {@code @setup} request, {@code null} for
 *         the request sent for every record
 * @param line
 *         of the request line in the file
 * @param lets
 *         evaluated in order before the request is filled in
 * @param body
 *         {@code null} if the request has none
 */
public record RequestTemplate(
        String setupName,
        int line,
        List<Let> lets,
        String method,
        Template url,
        List<Header> headers,
        Template body
) implements Step {
    public static final String CONTENT_TYPE = "Content-Type";

    /**
     * {@code # @let name = value}
     */
    public record Let(String name, Template value) {
        /**
         * Defines the values in the scope, in order.
         */
        static void evaluate(final List<Let> lets, final Scope scope) {
            for (final Let let : lets) {
                scope.define(let.name(), let.value().evaluate(scope));
            }
        }
    }

    public record Header(String name, Template value) {
    }

    public RequestTemplate {
        lets = List.copyOf(lets);
        headers = List.copyOf(headers);
    }

    public boolean isSetup() {
        return setupName != null;
    }

    /**
     * Evaluates the {@code @let}s into the scope and fills in the request. A JSON body is checked
     * to still be valid JSON, unless the request is not {@link FeedRequest#complete() complete}.
     *
     * @throws TemplateException
     *         if a placeholder cannot be filled in or the body is not valid JSON
     */
    public FeedRequest render(final Scope scope) {
        Let.evaluate(lets, scope);

        final Map<String, String> renderedHeaders = new LinkedHashMap<>();
        for (final Header header : headers) {
            renderedHeaders.put(header.name(), header.value().render(scope, Escaping.NONE));
        }
        final String url = this.url.render(scope, Escaping.NONE).strip();

        if (body == null) {
            return new FeedRequest(method, url, renderedHeaders, null, !scope.incomplete());
        }
        final boolean json = isJson(renderedHeaders);
        final String renderedBody = body.render(scope, json ? Escaping.JSON : Escaping.NONE);
        if (scope.incomplete()) {
            return new FeedRequest(method, url, renderedHeaders, renderedBody, false);
        }
        if (json) {
            try {
                Json.MAPPER.readTree(renderedBody);
            } catch (final JsonProcessingException e) {
                throw new TemplateException(
                        "The body of the request in line %d is not valid JSON: %s".formatted(line,
                                e.getOriginalMessage()));
            }
        }
        return new FeedRequest(method, url, renderedHeaders, renderedBody);
    }

    /**
     * @return whether the content type is JSON, which is the default
     */
    private static boolean isJson(final Map<String, String> headers) {
        return headers.entrySet().stream()
                .filter(header -> header.getKey().equalsIgnoreCase(CONTENT_TYPE))
                .findFirst()
                .map(header -> header.getValue().toLowerCase(Locale.ROOT).contains("json"))
                .orElse(true);
    }
}
