package com.cycrilabs.vuestra.feed.core.config;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import com.cycrilabs.vuestra.feed.core.scenario.ScenarioRepository;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Configuration shared by the CLI and the GUI. The defaults for the {@code local} environment are
 * in {@code META-INF/microprofile-config.properties}; further environments are added with
 * {@code feed.environments.<name>.*} properties, or as files, see {@link EnvironmentRepository}.
 */
@ConfigMapping(prefix = "feed")
public interface FeedConfig {
    @WithDefault("local")
    String defaultEnvironment();

    Map<String, EnvironmentConfig> environments();

    /**
     * @return the directory that holds the {@code scenarios} and {@code environments} directories,
     *         unless {@link #scenariosDir()} or {@link #environmentsDir()} point elsewhere
     */
    String workspace();

    /**
     * @return the directory of the {@code .http} scenario files, see {@link ScenarioRepository};
     *         {@code scenarios} in the workspace by default
     */
    Optional<String> scenariosDir();

    /**
     * @return the directory of the environment files, see {@link EnvironmentRepository};
     *         {@code environments} in the workspace by default
     */
    Optional<String> environmentsDir();

    interface EnvironmentConfig {
        URI apiUrl();

        URI authUrl();

        String realm();

        String clientId();

        /**
         * @return {@code password} or {@code browser}, see {@link AuthMethod}
         */
        @WithDefault("password")
        String auth();

        Optional<String> username();

        /**
         * @return the password of the password login; without one, it is asked for
         */
        Optional<String> password();

        @WithDefault("0")
        int redirectPort();
    }

    default List<String> environmentNames() {
        return environmentRepository().load().names();
    }

    default ScenarioRepository scenarioRepository() {
        return scenarioRepository(Path.of(workspace()));
    }

    /**
     * @param workspace
     *        the workspace to use instead of {@link #workspace()}, e.g. given on the command line
     */
    default ScenarioRepository scenarioRepository(final Path workspace) {
        return new ScenarioRepository(scenariosDir().map(Path::of)
                .orElseGet(() -> workspace.resolve("scenarios")));
    }

    default EnvironmentRepository environmentRepository() {
        return environmentRepository(Path.of(workspace()));
    }

    /**
     * @param workspace
     *        the workspace to use instead of {@link #workspace()}, e.g. given on the command line
     */
    default EnvironmentRepository environmentRepository(final Path workspace) {
        final Map<String, Environment> configured = new TreeMap<>();
        environments().forEach((name, config) -> {
            try {
                configured.put(name, new Environment(name, config.apiUrl(), config.authUrl(),
                        config.realm(), config.clientId(), AuthMethod.of(config.auth()),
                        config.username().orElse(null), config.password().orElse(null),
                        config.redirectPort()));
            } catch (final IllegalArgumentException e) {
                throw new IllegalArgumentException("Invalid configuration of environment '%s': %s"
                        .formatted(name, e.getMessage()), e);
            }
        });
        return new EnvironmentRepository(environmentsDir().map(Path::of)
                .orElseGet(() -> workspace.resolve("environments")), configured);
    }

    /**
     * @throws IllegalArgumentException
     *         if there is no such environment or it is invalid
     */
    default Environment environment(final String name) {
        return environmentRepository().get(name);
    }
}
