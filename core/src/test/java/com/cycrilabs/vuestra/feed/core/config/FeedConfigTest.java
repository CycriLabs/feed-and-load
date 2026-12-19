package com.cycrilabs.vuestra.feed.core.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;

class FeedConfigTest {
    @Test
    void keepsTheFilesInTheHomeDirectoryByDefault() {
        final FeedConfig config = config(Map.of());

        final Path workspace = Path.of(System.getProperty("user.home"), ".feed-and-load");
        assertThat(config.workspace()).isEqualTo(workspace.toString());
        assertThat(config.scenarioRepository().directory())
                .isEqualTo(workspace.resolve("scenarios"));
        assertThat(config.environmentRepository().directory())
                .isEqualTo(workspace.resolve("environments"));
    }

    @Test
    void keepsTheFilesInTheConfiguredWorkspace() {
        final FeedConfig config = config(Map.of("feed.workspace", "/data/feed"));

        assertThat(config.scenarioRepository().directory())
                .isEqualTo(Path.of("/data/feed/scenarios"));
        assertThat(config.environmentRepository().directory())
                .isEqualTo(Path.of("/data/feed/environments"));
    }

    @Test
    void keepsTheFilesInAGivenWorkspace() {
        final FeedConfig config = config(Map.of("feed.workspace", "/data/feed"));

        assertThat(config.scenarioRepository(Path.of("/other")).directory())
                .isEqualTo(Path.of("/other/scenarios"));
        assertThat(config.environmentRepository(Path.of("/other")).directory())
                .isEqualTo(Path.of("/other/environments"));
    }

    @Test
    void prefersConfiguredDirectoriesToTheWorkspace() {
        final FeedConfig config = config(Map.of("feed.workspace", "/data/feed",
                "feed.scenarios-dir", "/repo/scenarios"));

        assertThat(config.scenarioRepository().directory()).isEqualTo(Path.of("/repo/scenarios"));
        assertThat(config.scenarioRepository(Path.of("/other")).directory())
                .isEqualTo(Path.of("/repo/scenarios"));
        assertThat(config.environmentRepository().directory())
                .isEqualTo(Path.of("/data/feed/environments"));
    }

    // With the defaults of META-INF/microprofile-config.properties
    private static FeedConfig config(final Map<String, String> properties) {
        final SmallRyeConfig config = new SmallRyeConfigBuilder()
                .addDefaultInterceptors()
                .addDefaultSources()
                .withSources(new PropertiesConfigSource(properties, "test", 500))
                .withMapping(FeedConfig.class)
                .build();
        return config.getConfigMapping(FeedConfig.class);
    }
}
