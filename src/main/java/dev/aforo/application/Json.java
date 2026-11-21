package dev.aforo.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.TreeMap;

/**
 * The one JSON mapper of the application: responses, audit representations and recorded
 * idempotent responses are serialized with it, so the same value always gives the same bytes.
 * Wire views are records whose timestamps are already RFC 3339 strings.
 */
public final class Json {

    /** Shared mapper (thread-safe once configured). */
    public static final ObjectMapper MAPPER = JsonMapper.builder()
            .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
            .build();

    private Json() {
    }

    /**
     * @param value any value
     * @return its JSON tree
     */
    public static JsonNode tree(Object value) {
        return MAPPER.valueToTree(value);
    }

    /**
     * @param text JSON text
     * @return its tree
     */
    public static JsonNode parse(String text) {
        try {
            return MAPPER.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Canonical JSON (object members sorted by name, no insignificant whitespace), used to
     * compare idempotent request bodies (RN-05).
     *
     * @param node any JSON value
     * @return canonical text
     */
    public static String canonical(JsonNode node) {
        if (node.isObject()) {
            TreeMap<String, JsonNode> sorted = new TreeMap<>();
            node.properties().forEach(e -> sorted.put(e.getKey(), e.getValue()));
            StringJoiner members = new StringJoiner(",", "{", "}");
            sorted.forEach((k, v) -> members.add(JsonNodeFactory.instance.textNode(k) + ":" + canonical(v)));
            return members.toString();
        }
        if (node.isArray()) {
            StringJoiner items = new StringJoiner(",", "[", "]");
            node.forEach(item -> items.add(canonical(item)));
            return items.toString();
        }
        if (node.isNumber()) {
            return node.decimalValue().stripTrailingZeros().toPlainString();
        }
        return node.toString();
    }

    /**
     * @param value any value
     * @return compact JSON bytes
     */
    public static byte[] bytes(Object value) {
        try {
            return MAPPER.writeValueAsBytes(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * @param value any value
     * @return compact JSON text
     */
    public static String text(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * RFC 6902 patch from {@code before} to {@code after}: objects are compared member by member,
     * any other changed value (arrays included) is replaced. A creation is
     * {@code [{"op":"add","path":"","value":...}]} and a removal {@code [{"op":"remove","path":""}]}.
     *
     * @param before previous representation or null
     * @param after  new representation or null
     * @return the patch
     */
    public static ArrayNode diff(JsonNode before, JsonNode after) {
        ArrayNode ops = JsonNodeFactory.instance.arrayNode();
        if (before == null && after == null) {
            return ops;
        }
        if (before == null) {
            ops.add(op("add", "", after));
        } else if (after == null) {
            ops.add(op("remove", "", null));
        } else {
            diff("", before, after, ops);
        }
        return ops;
    }

    private static void diff(String path, JsonNode before, JsonNode after, ArrayNode ops) {
        if (Objects.equals(before, after)) {
            return;
        }
        if (before.isObject() && after.isObject()) {
            for (Map.Entry<String, JsonNode> entry : before.properties()) {
                String child = path + "/" + escape(entry.getKey());
                if (!after.has(entry.getKey())) {
                    ops.add(op("remove", child, null));
                } else {
                    diff(child, entry.getValue(), after.get(entry.getKey()), ops);
                }
            }
            for (Map.Entry<String, JsonNode> entry : after.properties()) {
                if (!before.has(entry.getKey())) {
                    ops.add(op("add", path + "/" + escape(entry.getKey()), entry.getValue()));
                }
            }
            return;
        }
        ops.add(op("replace", path, after));
    }

    private static ObjectNode op(String op, String path, JsonNode value) {
        ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.put("op", op);
        node.put("path", path);
        if (value != null) {
            node.set("value", value);
        }
        return node;
    }

    private static String escape(String key) {
        return key.replace("~", "~0").replace("/", "~1");
    }
}
