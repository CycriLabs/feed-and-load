package com.cycrilabs.eam.scenarios;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.stream.Stream;

import com.cycrilabs.eam.Connector;
import com.cycrilabs.eam.JsonUtil;
import com.cycrilabs.eam.ScenarioLoader;
import com.cycrilabs.eam.bpm.api.processes.entity.ProcessRequestDTO;
import com.cycrilabs.eam.bpm.api.processes.entity.ProcessRequestMetadataDTO;
import com.cycrilabs.eam.persons.api.persons.entity.CreatePersonDTO;
import com.cycrilabs.eam.persons.api.persons.entity.PersonType;

import io.gatling.javaapi.core.CoreDsl;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Session;
import io.gatling.javaapi.core.Simulation;
import net.datafaker.Faker;

public class CreatePersonsFeedScenario extends Simulation {
    private static Iterator<Map<String, Object>> feed() {
        final Faker faker = new Faker();
        return Stream.generate(() -> {
                    final Map<String, Object> fakeData = new HashMap<>();
                    fakeData.put("firstName", faker.name().firstName());
                    fakeData.put("lastName", faker.name().lastName());
                    fakeData.put("email", fakeData.get("firstName") + "." + fakeData.get("lastName")
                            + "@cycrilabs.com".toLowerCase());
                    return fakeData;
                })
                .iterator();
    }

    private static String bodyCreator(final Session session) {
        final CreatePersonDTO person = new CreatePersonDTO();
        person.setPersonType(PersonType.NATURAL);
        person.setFirstName(session.getString("firstName"));
        person.setLastName(session.getString("lastName"));
        person.setEmail(session.getString("email"));

        final ProcessRequestDTO<CreatePersonDTO> request = new ProcessRequestDTO<>();
        request.setData(person);
        request.setMetadata(new ProcessRequestMetadataDTO());
        return JsonUtil.toJson(request);
    }

    // Scenario Definition
    private final ScenarioBuilder scn = ScenarioLoader.createScenarioBuilder("create-person.json",
            CreatePersonsFeedScenario::feed,
            CreatePersonsFeedScenario::bodyCreator);

    {
        setUp(
                scn.injectOpen(
                        CoreDsl.rampUsers(40).during(10),
                        CoreDsl.constantUsersPerSec(15).during(30)
                )
        ).protocols(Connector.HTTP_PROTOCOL_BUILDER);
    }
}

