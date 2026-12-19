package com.cycrilabs.vuestra.feed.gui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.prefs.Preferences;

/**
 * Remembers the workspace opened last, to open it again at the next start. A workspace that is
 * configured, with {@code feed.workspace} or {@code FEED_WORKSPACE}, takes precedence.
 */
final class Workspaces {
    private static final String LAST = "last-workspace";

    private final Preferences preferences;

    Workspaces(final Preferences preferences) {
        this.preferences = preferences;
    }

    /**
     * @param configured
     *         {@code feed.workspace}
     * @param explicit
     *         whether {@code feed.workspace} was set, rather than being the default
     * @return the workspace to open at the start
     */
    Path initial(final Path configured, final boolean explicit) {
        if (explicit) {
            return configured;
        }
        return last().orElse(configured);
    }

    /**
     * @return the workspace opened last, if it still exists
     */
    Optional<Path> last() {
        return Optional.ofNullable(preferences.get(LAST, null))
                .map(Path::of)
                .filter(Files::isDirectory);
    }

    void opened(final Path workspace) {
        preferences.put(LAST, workspace.toAbsolutePath().normalize().toString());
    }
}
