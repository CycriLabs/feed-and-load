package com.cycrilabs.eam.scenarios;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.stream.Stream;

import com.cycrilabs.eam.Connector;
import com.cycrilabs.eam.JsonUtil;
import com.cycrilabs.eam.RandomFaker;
import com.cycrilabs.eam.ScenarioLoader;
import com.cycrilabs.eam.api.composition.client.business.command.projects.entity.CreateProjectPayloadDTO;
import com.cycrilabs.eam.bpm.api.processes.entity.ProcessRequestDTO;
import com.cycrilabs.eam.bpm.api.processes.entity.ProcessRequestMetadataDTO;
import com.cycrilabs.eam.business.identifiers.client.definitions.entity.CreateBusinessIdentifierDefinitionDTO;
import com.cycrilabs.eam.projects.client.projects.entity.CreateProjectDTO;
import com.cycrilabs.eam.projects.client.projects.entity.ProjectState;
import com.cycrilabs.eam.projects.client.projects.entity.ProjectType;

import io.gatling.javaapi.core.CoreDsl;
import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Session;
import io.gatling.javaapi.core.Simulation;
import net.datafaker.Faker;

public class CreateProjectsFeedScenario extends Simulation {
    private static Iterator<Map<String, Object>> feed() {
        final Faker faker = new Faker();
        return Stream.generate(() -> {
                    final Map<String, Object> fakeData = new HashMap<>();
                    fakeData.put("projectTitle", faker.company().name());
                    fakeData.put("projectState", RandomFaker.randomEnum(ProjectState.class));
                    fakeData.put("projectType", RandomFaker.randomEnum(ProjectType.class));
                    return fakeData;
                })
                .iterator();
    }

    private static String bodyCreator(final Session session) {
        final CreateProjectDTO project = new CreateProjectDTO();
        project.setTitle(session.getString("projectTitle"));
        project.setState(
                RandomFaker.stringToEnum(session.getString("projectState"), ProjectState.class));
        project.setType(
                RandomFaker.stringToEnum(session.getString("projectType"), ProjectType.class));

        final CreateBusinessIdentifierDefinitionDTO identifierDefinition =
                new CreateBusinessIdentifierDefinitionDTO();
        identifierDefinition.setPatternId(RandomFaker.randomPattern(project.getTitle(), 3));
        identifierDefinition.setPattern(identifierDefinition.getPatternId());

        final CreateProjectPayloadDTO payload = new CreateProjectPayloadDTO();
        payload.setProject(project);
        payload.setIdentifierDefinition(identifierDefinition);

        final ProcessRequestDTO<CreateProjectPayloadDTO> request = new ProcessRequestDTO<>();
        request.setData(payload);
        request.setMetadata(new ProcessRequestMetadataDTO());
        return JsonUtil.toJson(request);
    }

    // Scenario Definition
    private final ScenarioBuilder scn = ScenarioLoader.createScenarioBuilder("create-project.json",
            CreateProjectsFeedScenario::feed,
            CreateProjectsFeedScenario::bodyCreator);

    {
        setUp(
                scn.injectOpen(
                        CoreDsl.rampUsers(40).during(10),
                        CoreDsl.constantUsersPerSec(15).during(30)
                )
        ).protocols(Connector.HTTP_PROTOCOL_BUILDER);
    }
}
