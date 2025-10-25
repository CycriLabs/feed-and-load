package com.cycrilabs.eam;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

public class JsonUtil {
    private static final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true)
            .configure(SerializationFeature.FAIL_ON_EMPTY_BEANS, false);

    public static String toJson(final Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (final Exception e) {
            throw new RuntimeException(e);
        }
    }
}
