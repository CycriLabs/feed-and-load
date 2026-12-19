package com.cycrilabs.vuestra.feed.gui;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Image;
import java.util.List;

import org.junit.jupiter.api.Test;

class AppIconTest {
    @Test
    void hasTheIconInEverySize() {
        final List<Image> images = AppIcon.images();

        assertThat(images).hasSameSizeAs(AppIcon.SIZES);
        for (int i = 0; i < images.size(); i++) {
            final int size = AppIcon.SIZES.get(i);
            assertThat(images.get(i).getWidth(null)).isEqualTo(size);
            assertThat(images.get(i).getHeight(null)).isEqualTo(size);
        }
    }
}
