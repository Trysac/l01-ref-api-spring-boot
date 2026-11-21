package dev.aforo.application;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import dev.aforo.application.port.SchemaValidator;
import java.io.IOException;
import java.util.List;

/**
 * A raw request body that is parsed and validated only when the use case asks for it, after the
 * membership and role checks (error precedence, spec §3.1: 404 and 403 come before 400 and 422).
 */
public final class Payload {

    private static final ObjectMapper STRICT = JsonMapper.builder()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private final byte[] raw;
    private final SchemaValidator validator;

    private Payload(byte[] raw, SchemaValidator validator) {
        this.raw = raw == null ? new byte[0] : raw.clone();
        this.validator = validator;
    }

    /**
     * @param raw       request body bytes (may be null or empty)
     * @param validator contract schema validator
     * @return the payload
     */
    public static Payload of(byte[] raw, SchemaValidator validator) {
        return new Payload(raw, validator);
    }

    /**
     * Parses the body ({@code 400 malformed-request} when it is not JSON) and validates it
     * against a component schema ({@code 422 validation-failed}, unknown properties included).
     *
     * @param schema component schema name
     * @return the valid JSON body
     */
    public JsonNode read(String schema) {
        JsonNode node = parse();
        List<FieldError> errors = validator.validate(schema, node);
        if (!errors.isEmpty()) {
            throw new ApiException(ProblemCode.VALIDATION_FAILED, null, errors);
        }
        return node;
    }

    /**
     * Parses the body without schema validation.
     *
     * @return the JSON value
     */
    public JsonNode parse() {
        if (raw.length == 0) {
            throw new ApiException(ProblemCode.MALFORMED_REQUEST, "A JSON body is required", List.of());
        }
        try {
            JsonNode node = STRICT.readTree(raw);
            if (node == null || node.isMissingNode()) {
                throw new ApiException(ProblemCode.MALFORMED_REQUEST, "Malformed JSON body", List.of());
            }
            return node;
        } catch (IOException e) {
            throw new ApiException(ProblemCode.MALFORMED_REQUEST, "Malformed JSON body", List.of());
        }
    }

    /** @return a copy of the raw bytes (idempotency hashing) */
    public byte[] raw() {
        return raw.clone();
    }
}
