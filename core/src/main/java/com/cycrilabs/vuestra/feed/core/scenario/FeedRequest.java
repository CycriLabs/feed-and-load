package com.cycrilabs.vuestra.feed.core.scenario;

/**
 * A request to post to the API.
 *
 * @param path
 *         the API path, starting with a slash
 * @param body
 *         serialized as JSON
 */
public record FeedRequest(String path, Object body) {
}
