package com.cycrilabs.vuestra.feed.core.auth;

import java.net.http.HttpClient;

import com.cycrilabs.vuestra.feed.core.config.Environment;

/**
 * Provides the bearer token for API requests.
 */
public interface TokenProvider {
    /**
     * @return a valid access token, fetching a new one if none is cached or it is about to expire
     * @throws AuthenticationException
     *         if the login fails
     */
    String accessToken();

    /**
     * Discards the cached token, e.g. after the API rejected it.
     */
    void invalidate();

    /**
     * @param environment
     *         the environment; for the password login with its password, see
     *         {@link Environment#withPassword}
     * @param browser
     *         opens the login page for the browser login
     * @return the token provider of the environment's login method
     */
    static TokenProvider of(final HttpClient httpClient, final Environment environment,
            final BrowserLoginTokenProvider.Browser browser) {
        return switch (environment.authMethod()) {
            case PASSWORD -> new KeycloakTokenProvider(httpClient, environment);
            case BROWSER -> new BrowserLoginTokenProvider(httpClient, environment, browser);
        };
    }
}
