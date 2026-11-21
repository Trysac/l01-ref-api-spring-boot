package dev.aforo.application.port;

import com.fasterxml.jackson.databind.JsonNode;
import dev.aforo.application.FieldError;
import java.util.List;

/** Validates request bodies against the component schemas of the OpenAPI contract. */
public interface SchemaValidator {

    /**
     * @param schema component schema name, e.g. {@code EventCreate}
     * @param body   parsed body
     * @return field errors; empty when the body is valid
     */
    List<FieldError> validate(String schema, JsonNode body);
}
