package com.cycrilabs.vuestra.feed.gui;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.prefs.AbstractPreferences;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkspacesTest {
    @TempDir
    Path directory;

    private final Workspaces workspaces = new Workspaces(new MemoryPreferences());

    @Test
    void opensTheConfiguredWorkspaceAtFirst() {
        final Path configured = directory.resolve("configured");

        assertThat(workspaces.initial(configured, false)).isEqualTo(configured);
        assertThat(workspaces.last()).isEmpty();
    }

    @Test
    void opensTheLastWorkspaceInsteadOfTheDefault() throws Exception {
        final Path last = Files.createDirectory(directory.resolve("last"));

        workspaces.opened(last);

        assertThat(workspaces.initial(directory.resolve("default"), false)).isEqualTo(last);
    }

    @Test
    void prefersAnExplicitlyConfiguredWorkspace() throws Exception {
        final Path configured = directory.resolve("configured");
        workspaces.opened(Files.createDirectory(directory.resolve("last")));

        assertThat(workspaces.initial(configured, true)).isEqualTo(configured);
    }

    @Test
    void forgetsALastWorkspaceThatNoLongerExists() throws Exception {
        final Path last = Files.createDirectory(directory.resolve("last"));
        workspaces.opened(last);
        Files.delete(last);

        final Path configured = directory.resolve("default");
        assertThat(workspaces.initial(configured, false)).isEqualTo(configured);
    }

    /**
     * Keeps the preferences in memory, so the tests do not touch those of the user.
     */
    private static final class MemoryPreferences extends AbstractPreferences {
        private final Map<String, String> values = new HashMap<>();

        MemoryPreferences() {
            super(null, "");
        }

        @Override
        protected void putSpi(final String key, final String value) {
            values.put(key, value);
        }

        @Override
        protected String getSpi(final String key) {
            return values.get(key);
        }

        @Override
        protected void removeSpi(final String key) {
            values.remove(key);
        }

        @Override
        protected void removeNodeSpi() {
            values.clear();
        }

        @Override
        protected String[] keysSpi() {
            return values.keySet().toArray(String[]::new);
        }

        @Override
        protected String[] childrenNamesSpi() {
            return new String[0];
        }

        @Override
        protected AbstractPreferences childSpi(final String name) {
            throw new UnsupportedOperationException();
        }

        @Override
        protected void syncSpi() {
        }

        @Override
        protected void flushSpi() {
        }
    }
}
