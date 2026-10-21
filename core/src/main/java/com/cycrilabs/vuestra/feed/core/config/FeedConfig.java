package com.cycrilabs.vuestra.feed.core.config;

import java.net.URI;
import java.util.List;
import java.util.Map;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Configuration shared by the CLI and the GUI. The defaults for the {@code local} environment are
 * in {@code META-INF/microprofile-config.properties}; further environments are added with
 * {@code feed.environments.<name>.*} properties.
 */
@ConfigMapping(prefix = "feed")
public interface FeedConfig {
    @WithDefault("local")
    String defaultEnvironment();

    Map<String, EnvironmentConfig> environments();

    interface EnvironmentConfig {
        URI apiUrl();

        URI authUrl();

        String realm();

        String clientId();

        String username();

        String password();
    }

    default List<String> environmentNames() {
        return environments().keySet().stream().sorted().toList();
    }

    default Environment environment(final String name) {
        final EnvironmentConfig config = environments().get(name);
        if (config == null) {
            throw new IllegalArgumentException(
                    "Unknown environment '%s', known environments: %s".formatted(name,
                            environmentNames()));
        }
        return new Environment(name, config.apiUrl(), config.authUrl(), config.realm(),
                config.clientId(), config.username(), config.password());
    }
}
