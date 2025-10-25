package com.cycrilabs.eam;

import io.gatling.javaapi.http.HttpDsl;
import io.gatling.javaapi.http.HttpProtocolBuilder;

public class Connector {
    // Keycloak Configuration
    private static final String AUTH_SERVER_URL = "http://localhost:8080";
    private static final String REALM = "eam";
    private static final String CLIENT_ID = "eam-js";
    private static final String USERNAME = "alice@maildrop.cc";
    private static final String PASSWORD = "alice";

    // API Configuration
    private static final String BASE_URL = "http://localhost:3333";

    // Get access token
    private static final String ACCESS_TOKEN = KeycloakAuthenticator.getAccessToken(
            AUTH_SERVER_URL, REALM, CLIENT_ID, USERNAME, PASSWORD
    );

    // HTTP Protocol Configuration
    public static final HttpProtocolBuilder HTTP_PROTOCOL_BUILDER = HttpDsl.http
            .baseUrl(BASE_URL)
            .header("Authorization", "Bearer " + ACCESS_TOKEN)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json");
}
