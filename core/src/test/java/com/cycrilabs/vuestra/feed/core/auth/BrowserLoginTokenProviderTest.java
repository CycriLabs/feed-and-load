package com.cycrilabs.vuestra.feed.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.cycrilabs.vuestra.feed.core.FakeVuestra;

class BrowserLoginTokenProviderTest {
    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final MutableClock clock = new MutableClock();
    private final List<URI> opened = new CopyOnWriteArrayList<>();
    private final List<HttpResponse<String>> pages = new CopyOnWriteArrayList<>();
    private FakeVuestra vuestra;

    @BeforeEach
    void startFake() throws Exception {
        vuestra = new FakeVuestra();
    }

    @AfterEach
    void stopFake() {
        vuestra.close();
    }

    @Test
    void logsInWithTheBrowserAndPkce() {
        final BrowserLoginTokenProvider provider = provider(this::logIn);

        assertThat(provider.accessToken()).isEqualTo("token-1");

        assertThat(opened).hasSize(1);
        final Map<String, String> query = query(opened.getFirst());
        assertThat(opened.getFirst().toString())
                .startsWith(vuestra.url() + "/realms/eam/protocol/openid-connect/auth?");
        assertThat(query).containsEntry("response_type", "code")
                .containsEntry("client_id", "eam-js")
                .containsEntry("scope", "openid")
                .containsEntry("code_challenge_method", "S256")
                .containsEntry("login_hint", "alice@maildrop.cc");
        assertThat(query.get("redirect_uri"))
                .matches("http://localhost:\\d+/feed-and-load/callback");

        final Map<String, String> form = vuestra.loginForms().getFirst();
        assertThat(form).containsEntry("grant_type", "authorization_code")
                .containsEntry("client_id", "eam-js")
                .containsEntry("code", "the-code")
                .containsEntry("redirect_uri", query.get("redirect_uri"));
        assertThat(BrowserLoginTokenProvider.challenge(form.get("code_verifier")))
                .isEqualTo(query.get("code_challenge"));

        assertThat(pages.getFirst().statusCode()).isEqualTo(200);
        assertThat(pages.getFirst().body()).contains("You are logged in");
    }

    @Test
    void cachesTheTokenAndRefreshesItWithoutTheBrowser() {
        final BrowserLoginTokenProvider provider = provider(this::logIn);
        assertThat(provider.accessToken()).isEqualTo("token-1");
        assertThat(provider.accessToken()).isEqualTo("token-1");

        clock.advance(Duration.ofMinutes(10));
        assertThat(provider.accessToken()).isEqualTo("token-2");

        assertThat(opened).hasSize(1);
        assertThat(vuestra.loginForms().getLast())
                .containsEntry("grant_type", "refresh_token")
                .containsEntry("refresh_token", "refresh-1");
    }

    @Test
    void refreshesAfterTheApiRejectedTheToken() {
        final BrowserLoginTokenProvider provider = provider(this::logIn);
        provider.accessToken();

        provider.invalidate();

        assertThat(provider.accessToken()).isEqualTo("token-2");
        assertThat(opened).hasSize(1);
    }

    @Test
    void logsInAgainWhenTheSessionEnded() {
        final BrowserLoginTokenProvider provider = provider(this::logIn);
        provider.accessToken();
        vuestra.rejectGrants("refresh_token");

        clock.advance(Duration.ofMinutes(10));
        assertThat(provider.accessToken()).isEqualTo("token-2");

        assertThat(opened).hasSize(2);
        assertThat(vuestra.loginForms().getLast())
                .containsEntry("grant_type", "authorization_code");
    }

    @Test
    void logsInAgainWhenTheRefreshTokenExpired() {
        final BrowserLoginTokenProvider provider = provider(this::logIn);
        provider.accessToken();

        clock.advance(Duration.ofHours(1));
        provider.accessToken();

        assertThat(opened).hasSize(2);
    }

    @Test
    void reportsLoginsRefusedByKeycloak() {
        final BrowserLoginTokenProvider provider = provider(url -> redirect(url,
                "error=access_denied&error_description=" + encode("User denied the consent")
                        + "&state=" + encode(query(url).get("state"))));

        assertThatThrownBy(provider::accessToken)
                .isInstanceOf(AuthenticationException.class)
                .hasMessage("Keycloak refused the browser login: User denied the consent")
                .matches(e -> ((AuthenticationException) e).isRejected());
        assertThat(pages.getFirst().statusCode()).isEqualTo(400);
        assertThat(pages.getFirst().body()).contains("User denied the consent");
    }

    @Test
    void ignoresRedirectsOfOtherLogins() {
        final BrowserLoginTokenProvider provider = provider(url -> redirect(url,
                "code=stolen&state=other"), Duration.ofMillis(500));

        assertThatThrownBy(provider::accessToken)
                .isInstanceOf(AuthenticationException.class)
                .hasMessageStartingWith("No login in the browser within");
        assertThat(pages.getFirst().statusCode()).isEqualTo(400);
        assertThat(vuestra.loginForms()).isEmpty();
    }

    @Test
    void reportsCodesKeycloakDoesNotAccept() {
        vuestra.rejectGrants("authorization_code");
        final BrowserLoginTokenProvider provider = provider(this::logIn);

        assertThatThrownBy(provider::accessToken)
                .isInstanceOf(AuthenticationException.class)
                .hasMessageStartingWith("Keycloak rejected the browser login (HTTP 400)");
    }

    private BrowserLoginTokenProvider provider(final BrowserLoginTokenProvider.Browser browser) {
        return provider(browser, Duration.ofSeconds(10));
    }

    private BrowserLoginTokenProvider provider(final BrowserLoginTokenProvider.Browser browser,
            final Duration timeout) {
        return new BrowserLoginTokenProvider(httpClient, vuestra.browserEnvironment(), url -> {
            opened.add(url);
            browser.open(url);
        }, clock, timeout);
    }

    /**
     * What the browser does after the user logged in: follow Keycloak's redirect.
     */
    private void logIn(final URI loginUrl) {
        redirect(loginUrl, "code=the-code&state=" + encode(query(loginUrl).get("state"))
                + "&session_state=abc");
    }

    private void redirect(final URI loginUrl, final String parameters) {
        final URI redirect = URI.create(query(loginUrl).get("redirect_uri") + "?" + parameters);
        try {
            pages.add(httpClient.send(HttpRequest.newBuilder(redirect).build(),
                    HttpResponse.BodyHandlers.ofString()));
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, String> query(final URI url) {
        final Map<String, String> values = new HashMap<>();
        for (final String pair : url.getRawQuery().split("&")) {
            final String[] parts = pair.split("=", 2);
            values.put(parts[0], URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
        }
        return values;
    }

    private static String encode(final String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static final class MutableClock extends Clock {
        private volatile Instant now = Instant.parse("2026-01-01T10:00:00Z");

        void advance(final Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
