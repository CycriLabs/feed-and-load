package com.cycrilabs.vuestra.feed.core.scenario.persons;

import java.util.List;

import com.cycrilabs.vuestra.bpm.api.processes.entity.ProcessRequestDTO;
import com.cycrilabs.vuestra.bpm.api.processes.entity.ProcessRequestMetadataDTO;
import com.cycrilabs.vuestra.feed.core.scenario.FeedRequest;
import com.cycrilabs.vuestra.feed.core.scenario.Scenario;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioContext;
import com.cycrilabs.vuestra.feed.core.scenario.ScenarioParameter;
import com.cycrilabs.vuestra.feed.core.scenario.Slugs;
import com.cycrilabs.vuestra.persons.api.persons.entity.CreatePersonDTO;
import com.cycrilabs.vuestra.persons.api.persons.entity.PersonType;

public class PersonsScenario implements Scenario {
    public static final String EMAIL_DOMAIN = "email-domain";

    @Override
    public String id() {
        return "persons";
    }

    @Override
    public String description() {
        return "Creates natural persons with unique email addresses";
    }

    @Override
    public List<ScenarioParameter> parameters() {
        return List.of(ScenarioParameter.optional(EMAIL_DOMAIN, "Domain of the email addresses",
                "cycrilabs.com"));
    }

    @Override
    public FeedRequest next(final ScenarioContext context) {
        final String firstName = context.faker().name().firstName();
        final String lastName = context.faker().name().lastName();

        final CreatePersonDTO person = new CreatePersonDTO();
        person.setPersonType(PersonType.NATURAL);
        person.setFirstName(firstName);
        person.setLastName(lastName);
        person.setEmail(email(firstName, lastName, context));

        final ProcessRequestDTO<CreatePersonDTO> request = new ProcessRequestDTO<>();
        request.setData(person);
        request.setMetadata(new ProcessRequestMetadataDTO());
        return new FeedRequest("/business/command/persons", request);
    }

    private static String email(final String firstName, final String lastName,
            final ScenarioContext context) {
        return "%s.%s.%s@%s".formatted(Slugs.alphanumeric(firstName),
                Slugs.alphanumeric(lastName), context.uniqueSuffix(),
                context.parameter(EMAIL_DOMAIN));
    }
}
