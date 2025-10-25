package com.cycrilabs.eam;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;

public class KeycloakAuthenticator {
    private static final ObjectMapper objectMapper = new ObjectMapper();

    public static String getAccessToken(
            final String authServerUrl,
            final String realm,
            final String clientId,
            final String username,
            final String password
    ) {
        try {
            final HttpClient client = HttpClient.newHttpClient();

            // Prepare form data
            final String formData = String.format(
                    "grant_type=password&client_id=%s&username=%s&password=%s",
                    clientId, username, password
            );

            final HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(String.format("%s/realms/%s/protocol/openid-connect/token",
                            authServerUrl, realm)))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(formData))
                    .build();

            final HttpResponse<String> response =
                    client.send(request, HttpResponse.BodyHandlers.ofString());

            // Parse the JSON response
            final Map<String, Object> responseMap =
                    objectMapper.readValue(response.body(), Map.class);
            return (String) responseMap.get("access_token");

        } catch (final IOException | InterruptedException e) {
            throw new RuntimeException("Failed to obtain access token", e);
        }
    }
}