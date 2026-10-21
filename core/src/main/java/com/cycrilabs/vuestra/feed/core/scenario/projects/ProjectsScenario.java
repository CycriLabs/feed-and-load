package com.cycrilabs.vuestra.feed.core.scenario.projects;

import java.util.Locale;

import com.cycrilabs.vuestra.bpm.api.processes.entity.ProcessRequestDTO;
import com.cycrilabs.vuestra.bpm.api.processes.entity.ProcessRequestMetadataDTO;
import com.cycrilabs.vuestra.business.identifiers.api.definitions.entity.CreateBusinessIdentifierDefinitionDTO;
import com.cycrilabs.vuestra.feed.core.scenario.FeedRequest;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioContext;
import com.cycrilabs.vuestra.feed.core.scenario.Slugs;
import com.cycrilabs.vuestra.orchestrator.api.business.command.projects.entity.CreateProjectPayloadDTO;
import com.cycrilabs.vuestra.projects.api.projects.entity.CreateProjectDTO;
import com.cycrilabs.vuestra.projects.api.projects.entity.ProjectState;
import com.cycrilabs.vuestra.projects.api.projects.entity.ProjectType;

public class ProjectsScenario implements Scenario {
    @Override
    public String id() {
        return "projects";
    }

    @Override
    public String description() {
        return "Creates projects of random state and type, each with its own identifier pattern";
    }

    @Override
    public FeedRequest next(final ScenarioContext context) {
        final CreateProjectDTO project = new CreateProjectDTO();
        project.setTitle(context.faker().company().name());
        project.setDescription(context.faker().company().catchPhrase());
        project.setState(context.faker().options().option(ProjectState.class));
        project.setType(context.faker().options().option(ProjectType.class));

        // Pattern IDs are unique, so the title letters alone would collide quickly
        final CreateBusinessIdentifierDefinitionDTO identifierDefinition =
                new CreateBusinessIdentifierDefinitionDTO();
        identifierDefinition.setPatternId(Slugs.letterPrefix(project.getTitle(), 3, "PRJ")
                + context.uniqueSuffix().toUpperCase(Locale.ROOT));
        identifierDefinition.setPattern(identifierDefinition.getPatternId());

        final CreateProjectPayloadDTO payload = new CreateProjectPayloadDTO();
        payload.setProject(project);
        payload.setIdentifierDefinition(identifierDefinition);

        final ProcessRequestDTO<CreateProjectPayloadDTO> request = new ProcessRequestDTO<>();
        request.setData(payload);
        request.setMetadata(new ProcessRequestMetadataDTO());
        return new FeedRequest("/business/command/projects", request);
    }
}
