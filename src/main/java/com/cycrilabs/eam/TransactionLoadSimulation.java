package com.cycrilabs.eam;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.gatling.javaapi.core.CoreDsl;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Session;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpDsl;
import io.gatling.javaapi.http.HttpProtocolBuilder;
import net.datafaker.Faker;

public class TransactionLoadSimulation extends Simulation {
    // Keycloak Configuration
    private static final String AUTH_SERVER_URL = "http://localhost:8080";
    private static final String REALM = "eam";
    private static final String CLIENT_ID = "eam-js";
    private static final String USERNAME = "alice@maildrop.cc";
    private static final String PASSWORD = "alice";

    // API Configuration
    private static final String BASE_URL = "http://localhost:51961";
    private static final String ACCOUNT_ID = "dc8214da-60ec-4278-a8b2-07b6355662a6";
    private static final String CATEGORY_ID = "4d6df94c-a19a-4482-b0a0-15c2d87f6d4b";

    // Get access token
    private static final String ACCESS_TOKEN = KeycloakAuthenticator.getAccessToken(
            AUTH_SERVER_URL, REALM, CLIENT_ID, USERNAME, PASSWORD
    );

    // HTTP Protocol Configuration
    private final HttpProtocolBuilder httpProtocol = HttpDsl.http
            .baseUrl(BASE_URL)
            .header("Authorization", "Bearer " + ACCESS_TOKEN)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json");

    private static Iterator<Map<String, Object>> feedData() {
        final Faker faker = new Faker();
        return Stream.generate(() -> {
                    final Map<String, Object> fakeData = new HashMap<>();
                    fakeData.put("description", faker.commerce().vendor());
                    fakeData.put("amount", faker.commerce().price(30, 130));
                    fakeData.put("issueDate", faker.timeAndDate()
                            .between(
                                    LocalDate.of(2025, 1, 1).atStartOfDay().toInstant(ZoneOffset.UTC),
                                    LocalDate.of(2025, 3, 31).atTime(LocalTime.MAX)
                                            .toInstant(ZoneOffset.UTC),
                                    "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"));
                    return fakeData;
                })
                .iterator();
    }

    // Scenario Definition
    private final ScenarioBuilder scn = CoreDsl.scenario("Create Transaction Scenario")
            .feed(feedData())
            .exec(
                    HttpDsl.http("create_transaction")
                            .post(String.format("/accounts/%s/transactions", ACCOUNT_ID))
                            .body(CoreDsl.StringBody(
                                    session -> toJson(createTransactionPayload(session))))
                            .check(HttpDsl.status().is(Integer.valueOf(200)))
            );

    private String toJson(final Object value) {
        try {
            return new ObjectMapper().writeValueAsString(value);
        } catch (final Exception e) {
            throw new RuntimeException(e);
        }
    }

    // Transaction Payload Creator
    private Map<String, Object> createTransactionPayload(final Session session) {
        return Map.of(
                "issueDate", Objects.requireNonNull(session.getString("issueDate")),
                "amount", Double.valueOf(session.getDouble("amount")),
                "type", "PURCHASE",
                "status", "FINAL",
                "description", Objects.requireNonNull(session.getString("description")),
                "items", new Object[] {
                        Map.of(
                                "name", Objects.requireNonNull(session.getString("description")),
                                "amount", Double.valueOf(session.getDouble("amount"))
                        )
                }
        );
    }

    {
        setUp(
                scn.injectOpen(
                        CoreDsl.rampUsers(40).during(10),
                        CoreDsl.constantUsersPerSec(15).during(30)
                )
        ).protocols(httpProtocol);
    }
}