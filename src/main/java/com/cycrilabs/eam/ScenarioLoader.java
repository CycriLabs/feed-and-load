package com.cycrilabs.eam;

import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

import org.jspecify.annotations.NonNull;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.gatling.javaapi.core.CoreDsl;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Session;
import io.gatling.javaapi.http.HttpDsl;

public class ScenarioLoader {
    public static ScenarioDefinition loadScenario(final String fileName) {
        final ObjectMapper mapper = new ObjectMapper();
        final String resourcePath = "scenarios/" + fileName;
        try (final InputStream is = ScenarioLoader.class.getClassLoader()
                .getResourceAsStream(resourcePath)) {
            if (is == null) {
                throw new IllegalArgumentException("Scenario file not found: " + resourcePath);
            }
            return mapper.readValue(is, ScenarioDefinition.class);
        } catch (final IOException e) {
            throw new RuntimeException("Failed to load scenario: " + resourcePath, e);
        }
    }

    public static ScenarioBuilder createScenarioBuilder(
            final String filename,
            final Supplier<Iterator<Map<String, Object>>> feed,
            final @NonNull Function<Session, String> bodyCreator) {
        final ScenarioDefinition scenarioDefinition = loadScenario(filename);
        return CoreDsl.scenario(scenarioDefinition.scenarioName())
                .feed(feed)
                .exec(
                        HttpDsl.http(scenarioDefinition.httpName())
                                .post(scenarioDefinition.endpoint())
                                .body(CoreDsl.StringBody(bodyCreator))
                                .check(HttpDsl.status().is(Integer.valueOf(200)))
                );
    }
}
