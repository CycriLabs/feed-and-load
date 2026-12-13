package com.cycrilabs.vuestra.feed.core.auth;

import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Locale;

/**
 * Opens URLs in the default browser of the desktop.
 */
public final class SystemBrowser {
    private SystemBrowser() {
    }

    /**
     * @return whether the browser was started; if not, the user has to open the URL
     */
    public static boolean open(final URI url) {
        if (!GraphicsEnvironment.isHeadless() && Desktop.isDesktopSupported()
                && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            try {
                Desktop.getDesktop().browse(url);
                return true;
            } catch (final IOException | RuntimeException e) {
                // Try the command of the platform
            }
        }
        final String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        final List<String> command = os.contains("mac") ? List.of("open", url.toString())
                : os.contains("win") ? List.of("rundll32", "url.dll,FileProtocolHandler",
                url.toString())
                : List.of("xdg-open", url.toString());
        try {
            new ProcessBuilder(command).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            return true;
        } catch (final IOException e) {
            return false;
        }
    }
}
