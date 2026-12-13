package com.cycrilabs.vuestra.feed.core.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EnvironmentRepositoryTest {
    private static final Environment LOCAL = new Environment("local",
            URI.create("http://localhost:3333"), URI.create("http://localhost:8080"), "eam",
            "eam-js", "alice@maildrop.cc", "alice");
    private static final Environment STAGING = new Environment("staging",
            URI.create("https://api.staging.example.com"),
            URI.create("https://login.staging.example.com"), "eam", "eam-js",
            AuthMethod.BROWSER, null, null, 0);

    @TempDir
    Path directory;

    @Test
    void savesAndLoadsEnvironments() throws Exception {
        final EnvironmentRepository repository = repository();

        repository.save(STAGING, false);

        assertThat(repository.load().names()).containsExactly("local", "staging");
        assertThat(repository.get("staging")).isEqualTo(STAGING);
        assertThat(repository.exists("staging")).isTrue();
        assertThat(repository.isConfigured("staging")).isFalse();
        assertThat(Files.readString(directory.resolve("staging.properties")))
                .contains("api-url=https://api.staging.example.com")
                .contains("auth=browser")
                .doesNotContain("username", "password", "redirect-port");
    }

    @Test
    void storesThePasswordOnlyWhenRemembered() throws Exception {
        final EnvironmentRepository repository = repository();
        final Environment qa = LOCAL.withPassword(" sécret\\with = special:chars\n").withName("qa");

        repository.save(qa, true);
        assertThat(repository.get("qa")).isEqualTo(qa);

        repository.save(qa, false);
        assertThat(repository.get("qa")).isEqualTo(qa.withPassword(null));
        assertThat(Files.readString(directory.resolve("qa.properties")))
                .contains("auth=password")
                .doesNotContain("\npassword=");
    }

    @Test
    void writesFilesReadableByTheOwnerOnly() throws Exception {
        if (!FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            return;
        }
        repository().save(LOCAL.withName("qa"), true);

        assertThat(PosixFilePermissions.toString(
                Files.getPosixFilePermissions(directory.resolve("qa.properties"))))
                .isEqualTo("rw-------");
        try (var files = Files.list(directory)) {
            assertThat(files).hasSize(1);
        }
    }

    @Test
    void filesReplaceConfiguredEnvironmentsUntilDeleted() throws Exception {
        final EnvironmentRepository repository = repository();
        final Environment replacement = new Environment("local",
                URI.create("http://localhost:4444"), URI.create("http://localhost:8080"), "eam",
                "eam-js", AuthMethod.BROWSER, "bob@maildrop.cc", null, 4200);

        repository.save(replacement, true);
        assertThat(repository.get("local")).isEqualTo(replacement);
        assertThat(repository.load().names()).containsExactly("local");

        repository.delete("local");
        assertThat(repository.get("local")).isEqualTo(LOCAL);
        assertThatThrownBy(() -> repository.delete("local"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is in the configuration");
    }

    @Test
    void reportsInvalidFiles() throws Exception {
        Files.writeString(directory.resolve("broken.properties"), """
                api-url=https://api.example.com
                auth-url=https://login.example.com
                realm=eam
                client-id=eam-js
                pasword=secret
                """);
        Files.writeString(directory.resolve("nouser.properties"), """
                api-url=https://api.example.com
                auth-url=https://login.example.com
                realm=eam
                client-id=eam-js
                """);

        final EnvironmentRepository.Listing listing = repository().load();

        assertThat(listing.names()).containsExactly("local");
        assertThat(listing.problems()).extracting(EnvironmentRepository.Problem::message)
                .containsExactly(
                        "Unknown key 'pasword', expected [api-url, auth, auth-url, client-id, "
                                + "password, realm, redirect-port, username]",
                        "The password login needs a username");
        assertThatThrownBy(() -> repository().get("nouser"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nouser.properties is invalid: The password login needs");
    }

    @Test
    void rejectsUnknownEnvironmentsAndInvalidNames() {
        assertThatThrownBy(() -> repository().get("prod"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown environment 'prod', known environments: [local]");
        assertThatThrownBy(() -> repository().save(LOCAL.withName("../etc"), false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Invalid environment name '../etc'");
    }

    @Test
    void validatesEnvironments() {
        assertThatThrownBy(() -> new Environment("x", URI.create("localhost:3333"),
                LOCAL.authUrl(), "eam", "eam-js", "alice", null))
                .hasMessageStartingWith("The API URL must be an http or https URL");
        assertThatThrownBy(() -> new Environment("x", LOCAL.apiUrl(), LOCAL.authUrl(), " ",
                "eam-js", "alice", null))
                .hasMessage("The realm is missing");
        assertThat(new Environment("x", LOCAL.apiUrl(), LOCAL.authUrl(), "eam", "eam-js",
                AuthMethod.BROWSER, " ", "", 0))
                .satisfies(environment -> {
                    assertThat(environment.username()).isNull();
                    assertThat(environment.hasPassword()).isFalse();
                    assertThat(environment.describe())
                            .isEqualTo("http://localhost:3333 with browser login");
                });
    }

    private EnvironmentRepository repository() {
        return new EnvironmentRepository(directory, Map.of("local", LOCAL));
    }
}
