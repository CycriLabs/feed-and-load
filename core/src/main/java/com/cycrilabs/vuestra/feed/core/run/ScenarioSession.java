package com.cycrilabs.vuestra.feed.core.run;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import com.cycrilabs.vuestra.feed.core.http.ApiClient;
import com.cycrilabs.vuestra.feed.core.http.Json;
import com.cycrilabs.vuestra.feed.core.scenario.FeedRequest;
import com.cycrilabs.vuestra.feed.core.scenario.RequestTemplate;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioCall;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioParameter;
import com.cycrilabs.vuestra.feed.core.scenario.Step;
import com.cycrilabs.vuestra.feed.core.scenario.template.Scope;
import com.cycrilabs.vuestra.feed.core.scenario.template.Unavailable;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.NullNode;

import net.datafaker.Faker;

/**
 * A scenario ready to create the requests of one run: the setup requests have been sent, the
 * other scenarios called, and their responses are available to the record requests. Not
 * thread-safe; the requests are created sequentially.
 */
public final class ScenarioSession {
    private static final String RUN_TAG_CHARACTERS = "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final int RUN_TAG_LENGTH = 4;
    private static final int MAX_ERROR_LENGTH = 300;

    private final Scenario scenario;
    private final Faker faker = new Faker();
    private final String runTag = newRunTag();
    private final Map<String, Object> variables = new LinkedHashMap<>();
    private final List<ScenarioCall> skippedCalls = new ArrayList<>();
    private Object lastValue;

    private ScenarioSession(final Scenario scenario) {
        this.scenario = scenario;
    }

    /**
     * Sends the setup requests of the scenario, runs its calls, in the order of the file, and
     * creates a first request to check that the placeholders can be filled in. Logs in only if
     * there are setup requests or calls that send requests.
     *
     * @param parameters
     *         resolved by {@link Scenario#resolveParameters(Map)}
     * @param calls
     *         runs the calls, or {@link Calls#SKIP}s them
     * @throws IllegalStateException
     *         if a setup request or call fails or no request can be created
     */
    public static ScenarioSession open(final Scenario scenario,
            final Map<String, String> parameters, final ApiClient apiClient, final Calls calls)
            throws IOException, InterruptedException {
        final ScenarioSession session = new ScenarioSession(scenario);
        session.variables.put("apiUrl", apiClient.resolve("").toString().replaceAll("/$", ""));
        for (final ScenarioParameter parameter : scenario.parameters()) {
            session.variables.put(parameter.name(), parameters.get(parameter.name()));
        }
        for (final Step step : scenario.setups()) {
            final Object value = switch (step) {
                case final RequestTemplate setup -> session.setUp(setup, apiClient);
                case final ScenarioCall call -> session.call(call, calls);
            };
            if (step.setupName() != null) {
                session.variables.put(step.setupName(), value);
            }
            session.lastValue = value;
        }
        if (scenario.isPlaybook()) {
            return session;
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
     * @return the calls {@link Calls#SKIP} left out, in order
     */
    public List<ScenarioCall> skippedCalls() {
        return List.copyOf(skippedCalls);
    }

    /**
     * @return the value of the last setup request or call, which is the value of a playbook when
     * it is called; {@code null} if there is none
     */
    Object lastValue() {
        return lastValue;
    }

    /**
     * Creates the request of the record.
     *
     * @throws IllegalArgumentException
     *         if a placeholder cannot be filled in
     * @throws IllegalStateException
     *         if the scenario is a playbook
     */
    public FeedRequest next(final long sequence) {
        return scenario.next(new Scope(faker, runTag, sequence, variables));
    }

    private Object setUp(final RequestTemplate setup, final ApiClient apiClient)
            throws IOException, InterruptedException {
        final FeedRequest request;
        try {
            request = setup.render(new Scope(faker, runTag, 0, variables));
        } catch (final RuntimeException e) {
            throw new IllegalStateException("Setup request '%s' cannot be created: %s".formatted(
                    setup.setupName(), e.getMessage()), e);
        }
        if (!request.complete()) {
            return new Unavailable("the setup request '%s' uses a call that is not run here"
                    .formatted(setup.setupName()));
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

    private Object call(final ScenarioCall call, final Calls calls)
            throws IOException, InterruptedException {
        final Map<String, String> arguments;
        try {
            arguments = call.render(new Scope(faker, runTag, 0, variables));
        } catch (final RuntimeException e) {
            throw new IllegalStateException("The call of '%s' in line %d cannot be created: %s"
                    .formatted(call.scenario(), call.line(), e.getMessage()), e);
        }
        final Object value = calls.run(call, arguments);
        if (value instanceof Unavailable) {
            skippedCalls.add(call);
        }
        return value;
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
