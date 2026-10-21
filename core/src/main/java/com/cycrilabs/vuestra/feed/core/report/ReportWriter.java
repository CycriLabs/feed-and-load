package com.cycrilabs.vuestra.feed.core.report;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.cycrilabs.vuestra.feed.core.http.Json;

public final class ReportWriter {
    private ReportWriter() {
    }

    /**
     * Writes the report as pretty-printed JSON, creating missing parent directories.
     */
    public static void writeJson(final RunReport report, final Path file) throws IOException {
        final Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Json.MAPPER.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), report);
    }
}
