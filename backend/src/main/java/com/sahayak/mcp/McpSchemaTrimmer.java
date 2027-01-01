package com.sahayak.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The diet for tool input forms.
 *
 * Every tool ships an "inputSchema" — a JSON form telling the model which
 * arguments exist. Servers write these for big paid models: long essays per
 * field, examples, titles. Phase 0 measured GitHub's get_me at ~490 tokens —
 * for a tool that takes no arguments at all.
 *
 * The model only needs four things to fill a form correctly:
 *   which fields exist (properties), their types, which are required,
 *   and any fixed choices (enum).
 *
 * So this keeps exactly that, shortens each field's description to one line,
 * and drops everything else. The trimmed form stays valid JSON Schema — just
 * a terse one. Applied at import time (tools/list), never at call time, so it
 * costs nothing per message.
 */
final class McpSchemaTrimmer {

    /** Structure the model genuinely needs; everything else is token padding. */
    private static final java.util.Set<String> KEEP =
            java.util.Set.of("type", "properties", "required", "items", "enum", "format");

    private static final int MAX_DESCRIPTION_CHARS = 120;
    private static final int MAX_ENUM_VALUES = 25;

    private McpSchemaTrimmer() {
    }

    static JsonNode trim(JsonNode schema) {
        if (schema == null || !schema.isObject()) {
            // no form supplied — the model may call with no arguments
            return JsonNodeFactory.instance.objectNode().put("type", "object");
        }
        return copy(schema);
    }

    private static JsonNode copy(JsonNode node) {
        if (node.isObject()) {
            ObjectNode out = JsonNodeFactory.instance.objectNode();
            node.properties().forEach(entry -> {
                String key = entry.getKey();
                JsonNode value = entry.getValue();
                if (key.equals("description")) {
                    out.put("description", oneLine(value.asText()));
                } else if (key.equals("properties")) {
                    // each property is itself a small schema — recurse
                    ObjectNode props = JsonNodeFactory.instance.objectNode();
                    value.properties().forEach(p -> props.set(p.getKey(), copy(p.getValue())));
                    out.set("properties", props);
                } else if (key.equals("enum")) {
                    out.set("enum", cappedEnum(value));
                } else if (KEEP.contains(key)) {
                    out.set(key, key.equals("items") ? copy(value) : value.deepCopy());
                }
                // anything else (title, examples, default, $schema, …) is dropped
            });
            return out;
        }
        return node.deepCopy();
    }

    /** First sentence-ish, capped — a field hint, not an essay. */
    private static String oneLine(String text) {
        String flat = text == null ? "" : text.replaceAll("\\s+", " ").strip();
        return flat.length() <= MAX_DESCRIPTION_CHARS ? flat : flat.substring(0, MAX_DESCRIPTION_CHARS - 1) + "…";
    }

    /** Choices matter for correctness, but a 200-value enum is a token bomb. */
    private static JsonNode cappedEnum(JsonNode values) {
        if (!values.isArray() || values.size() <= MAX_ENUM_VALUES) {
            return values.deepCopy();
        }
        ArrayNode capped = JsonNodeFactory.instance.arrayNode();
        for (int i = 0; i < MAX_ENUM_VALUES; i++) {
            capped.add(values.get(i));
        }
        return capped;
    }
}
