package com.cycrilabs.vuestra.feed.core.scenario;

import java.util.Map;

import net.datafaker.Faker;

/**
 * Everything a scenario needs to generate one record.
 *
 * @param runTag
 *         short random tag of the run; combined with the sequence it makes values unique across
 *         runs, e.g. for emails or identifier patterns
 * @param sequence
 *         zero-based number of the record within the run
 * @param parameters
 *         resolved by {@link Scenario#resolveParameters(Map)}
 */
public record ScenarioContext(
        Faker faker,
        String runTag,
        long sequence,
        Map<String, String> parameters
) {
    /**
     * @return a token unique to this record, e.g. {@code k3f912}
     */
    public String uniqueSuffix() {
        return runTag + sequence;
    }

    public String parameter(final String name) {
        return parameters.get(name);
    }
}
