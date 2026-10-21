package com.cycrilabs.vuestra.feed.core.auth;

/**
 * Provides the bearer token for API requests.
 */
public interface TokenProvider {
    /**
     * @return a valid access token, fetching a new one if none is cached or it is about to expire
     */
    String accessToken();

    /**
     * Discards the cached token, e.g. after the API rejected it.
     */
    void invalidate();
}
