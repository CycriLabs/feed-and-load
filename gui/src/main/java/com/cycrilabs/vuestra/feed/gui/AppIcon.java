package com.cycrilabs.vuestra.feed.gui;

import java.awt.Image;
import java.awt.Taskbar;
import java.awt.Window;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

/**
 * The CycriLabs logo as the icon of the windows, the taskbar and the macOS dock. The images are
 * exported from {@code gui/src/icon}, see the README there.
 */
final class AppIcon {
    static final List<Integer> SIZES = List.of(16, 32, 48, 64, 128, 256);

    private AppIcon() {
    }

    /**
     * Sets the icon on the window, whose dialogs take it over, and on the dock where the desktop
     * supports that, i.e. on macOS.
     */
    static void apply(final Window window) {
        final List<Image> images = images();
        window.setIconImages(images);
        if (Taskbar.isTaskbarSupported()
                && Taskbar.getTaskbar().isSupported(Taskbar.Feature.ICON_IMAGE)) {
            Taskbar.getTaskbar().setIconImage(images.getLast());
        }
    }

    /**
     * @return the icon in all sizes, the smallest first, so the desktop can pick the one it needs
     */
    static List<Image> images() {
        final List<Image> images = new ArrayList<>();
        for (final int size : SIZES) {
            final String name = "/icons/feed-and-load-%d.png".formatted(size);
            try (InputStream in = AppIcon.class.getResourceAsStream(name)) {
                if (in == null) {
                    throw new IllegalStateException("Missing icon " + name);
                }
                images.add(ImageIO.read(in));
            } catch (final IOException e) {
                throw new UncheckedIOException("Cannot read icon " + name, e);
            }
        }
        return images;
    }
}
