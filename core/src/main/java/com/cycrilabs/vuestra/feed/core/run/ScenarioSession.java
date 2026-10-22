package com.cycrilabs.vuestra.feed.core.run;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import com.cycrilabs.vuestra.feed.core.http.ApiClient;
import com.cycrilabs.vuestra.feed.core.http.Json;
import com.cycrilabs.vuestra.feed.core.scenario.FeedRequest;
import com.cycrilabs.vuestra.feed.core.scenario.RequestTemplate;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioParameter;
import com.cycrilabs.vuestra.feed.core.scenario.template.Scope;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.NullNode;

import net.datafaker.Faker;

/**
 * A scenario ready to create the requests of one run: the setup requests have been sent and their
 * responses are available to the record requests. Not thread-safe; the requests are created
 * sequentially.
 */
public final class ScenarioSession {
    private static final String RUN_TAG_CHARACTERS = "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final int RUN_TAG_LENGTH = 4;
    private static final int MAX_ERROR_LENGTH = 300;

    private final Scenario scenario;
    private final Faker faker = new Faker();
    private final String runTag = newRunTag();
    private final Map<String, Object> variables = new LinkedHashMap<>();

    private ScenarioSession(final Scenario scenario) {
        this.scenario = scenario;
    }

    /**
     * Sends the setup requests of the scenario and creates a first request to check that the
     * placeholders can be filled in. Logs in only if there are setup requests.
     *
     * @param parameters
     *         resolved by {@link Scenario#resolveParameters(Map)}
     * @throws IllegalStateException
     *         if a setup request fails or no request can be created
     */
    public static ScenarioSession open(final Scenario scenario,
            final Map<String, String> parameters, final ApiClient apiClient) throws IOException, InterruptedException {
        final ScenarioSession session = new ScenarioSession(scenario);
        session.variables.put("apiUrl", apiClient.resolve("").toString().replaceAll("/$", ""));
        for (final ScenarioParameter parameter : scenario.parameters()) {
            session.variables.put(parameter.name(), parameters.get(parameter.name()));
        }
        for (final RequestTemplate setup : scenario.setups()) {
            session.variables.put(setup.setupName(), session.setUp(setup, apiClient));
        }

        // Fail before the first request if, e.g., a setup response has nothing to pick from
        try {
            session.next(0);
        } catch (final RuntimeException e) {
            throw new IllegalStateException("Scenario '%s' cannot create its requests: %s"
                    .formatted(scenario.id(), e.getMessage()), e);
        }
        return session;
    }

    public Scenario scenario() {
        return scenario;
    }

    /**
     * @return the short random tag of the run, see {@link Scope#uniqueSuffix()}
     */
    public String runTag() {
        return runTag;
    }

    /**
     * Creates the request of the record.
     *
     * @throws IllegalArgumentException
     *         if a placeholder cannot be filled in
     */
    public FeedRequest next(final long sequence) {
        return scenario.next(new Scope(faker, runTag, sequence, variables));
    }

    private JsonNode setUp(final RequestTemplate setup, final ApiClient apiClient)
            throws IOException, InterruptedException {
        final FeedRequest request;
        try {
            request = setup.render(new Scope(faker, runTag, 0, variables));
        } catch (final RuntimeException e) {
            throw new IllegalStateException("Setup request '%s' cannot be created: %s".formatted(
                    setup.setupName(), e.getMessage()), e);
        }
        final HttpResponse<String> response = apiClient.send(request);
        final String description = "Setup request '%s' (%s %s)".formatted(setup.setupName(),
                request.method(), request.url());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("%s failed with HTTP %d: %s".formatted(description,
                    response.statusCode(), abbreviate(response.body())));
        }
        if (response.body().isBlank()) {
            return NullNode.getInstance();
        }
        try {
            return Json.MAPPER.readTree(response.body());
        } catch (final JsonProcessingException e) {
            throw new IllegalStateException("%s did not return JSON: %s".formatted(description,
                    abbreviate(response.body())), e);
        }
    }

    private static String abbreviate(final String value) {
        return value.length() <= MAX_ERROR_LENGTH ? value
                : value.substring(0, MAX_ERROR_LENGTH) + "…";
    }

    private static String newRunTag() {
        final StringBuilder tag = new StringBuilder(RUN_TAG_LENGTH);
        for (int i = 0; i < RUN_TAG_LENGTH; i++) {
            tag.append(RUN_TAG_CHARACTERS.charAt(
                    ThreadLocalRandom.current().nextInt(RUN_TAG_CHARACTERS.length())));
        }
        return tag.toString();
    }
}
