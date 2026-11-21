package dev.aforo.infrastructure.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.ExecutionContext;
import com.networknt.schema.Format;
import com.networknt.schema.JsonMetaSchema;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.PathType;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import dev.aforo.application.FieldError;
import dev.aforo.application.port.SchemaValidator;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Validates bodies against {@code components.schemas} of the contract with JSON Schema 2020-12
 * (OpenAPI 3.1), format assertions on. Unknown properties are rejected because every request
 * schema declares {@code additionalProperties: false}. Messages are produced in en and es.
 */
@Component
public class ContractSchemaValidator implements SchemaValidator {

    private final JsonNode components;
    /**
     * The built-in {@code email} format rejects reserved TLDs such as {@code .example}, which the
     * seed and the conformance suite use; this one checks the RFC 5321 shape only.
     */
    private static final Format EMAIL = new Format() {
        private final Pattern shape = Pattern.compile(
                "^[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+(\\.[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+)*"
                        + "@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+$");

        @Override
        public String getName() {
            return "email";
        }

        @Override
        public boolean matches(ExecutionContext context, String value) {
            return value.length() <= 254 && shape.matcher(value).matches();
        }
    };

    private final JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012,
            builder -> builder.metaSchema(JsonMetaSchema.builder(JsonMetaSchema.getV202012()).format(EMAIL).build()));
    private final SchemaValidatorsConfig config = SchemaValidatorsConfig.builder()
            .formatAssertionsEnabled(true)
            .pathType(PathType.JSON_POINTER)
            .build();
    private final Map<String, JsonSchema> cache = new ConcurrentHashMap<>();

    /** @param contract the contract */
    public ContractSchemaValidator(ContractDocument contract) {
        ObjectNode schemas = JsonNodeFactory.instance.objectNode();
        schemas.set("schemas", contract.schemas());
        this.components = schemas;
    }

    @Override
    public List<FieldError> validate(String schema, JsonNode body) {
        Set<ValidationMessage> messages = cache.computeIfAbsent(schema, this::compile).validate(body);
        return messages.stream()
                .map(ContractSchemaValidator::toFieldError)
                .sorted(Comparator.comparing(FieldError::field).thenComparing(FieldError::en))
                .distinct()
                .toList();
    }

    private JsonSchema compile(String name) {
        if (!components.path("schemas").has(name)) {
            throw new IllegalArgumentException("unknown component schema " + name);
        }
        ObjectNode root = JsonNodeFactory.instance.objectNode();
        root.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        root.put("$ref", "#/components/schemas/" + name);
        root.set("components", components);
        return factory.getSchema(root, config);
    }

    private static FieldError toFieldError(ValidationMessage message) {
        String location = message.getInstanceLocation() == null ? "" : message.getInstanceLocation().toString();
        if (location.equals("/")) {
            location = "";
        }
        String type = message.getType() == null ? "" : message.getType();
        String property = message.getProperty();
        String field = (type.equals("required") || type.equals("additionalProperties")) && property != null
                ? location + "/" + property : location;
        Object[] args = message.getArguments() == null ? new Object[0] : message.getArguments();
        String arg = args.length > 0 && args[args.length - 1] != null ? String.valueOf(args[args.length - 1]) : "";
        return switch (type) {
            case "required" -> new FieldError(field, "Required property", "Propiedad obligatoria");
            case "additionalProperties" -> new FieldError(field, "Unknown property", "Propiedad desconocida");
            case "type" -> new FieldError(field, "Wrong type, expected " + arg, "Tipo incorrecto, se esperaba " + arg);
            case "minimum" -> new FieldError(field, "Must be at least " + arg, "Debe ser como mínimo " + arg);
            case "maximum" -> new FieldError(field, "Must be at most " + arg, "Debe ser como máximo " + arg);
            case "minLength" -> new FieldError(field, "Must have at least " + arg + " characters",
                    "Debe tener al menos " + arg + " caracteres");
            case "maxLength" -> new FieldError(field, "Must have at most " + arg + " characters",
                    "Debe tener como máximo " + arg + " caracteres");
            case "pattern" -> new FieldError(field, "Does not match the expected pattern",
                    "No cumple el patrón esperado");
            case "format" -> new FieldError(field, "Invalid format", "Formato no válido");
            case "enum", "const" -> new FieldError(field, "Value not allowed: " + Arrays.toString(args),
                    "Valor no permitido: " + Arrays.toString(args));
            case "minProperties" -> new FieldError(field, "At least one property is required",
                    "Se requiere al menos una propiedad");
            case "minItems" -> new FieldError(field, "Too few items", "Muy pocos elementos");
            case "maxItems" -> new FieldError(field, "Too many items", "Demasiados elementos");
            case "uniqueItems" -> new FieldError(field, "Items must be unique", "Los elementos deben ser únicos");
            default -> new FieldError(field, message.getMessage(), "Valor no válido");
        };
    }
}
