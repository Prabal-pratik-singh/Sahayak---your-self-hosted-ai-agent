package com.sahayak.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The trimmer shrinks a tool's argument form. The model must still know
 * which fields exist, their types, which are required, and fixed choices.
 * Everything else (titles, examples, essays) is token padding and must go.
 */
class McpSchemaTrimmerTest {

    private final ObjectMapper json = new ObjectMapper();

    private JsonNode parse(String s) throws Exception {
        return json.readTree(s);
    }

    @Test
    void keepsStructureAndDropsPadding() throws Exception {
        JsonNode in = parse("""
            {"type":"object","title":"Search repos","$schema":"x",
             "properties":{"query":{"type":"string","description":"Search query",
                           "examples":["spring boot"],"default":""}},
             "required":["query"]}
            """);
        JsonNode out = McpSchemaTrimmer.trim(in);

        // kept: the parts the model needs to fill the form
        assertEquals("object", out.get("type").asText());
        assertEquals("string", out.get("properties").get("query").get("type").asText());
        assertEquals("query", out.get("required").get(0).asText());
        assertEquals("Search query", out.get("properties").get("query").get("description").asText());

        // dropped: padding that costs tokens and changes nothing
        assertFalse(out.has("title"));
        assertFalse(out.has("$schema"));
        assertFalse(out.get("properties").get("query").has("examples"));
        assertFalse(out.get("properties").get("query").has("default"));
    }

    @Test
    void longDescriptionsBecomeOneShortLine() {
        // A 300-character essay with line breaks -> flattened, cut to 120, ends with an ellipsis.
        String essay = "word\nword ".repeat(30);
        ObjectNode in = json.createObjectNode().put("type", "string").put("description", essay);
        String desc = McpSchemaTrimmer.trim(in).get("description").asText();

        assertTrue(desc.length() <= 120, "should be capped");
        assertTrue(desc.endsWith("…"), "should show it was cut");
        assertFalse(desc.contains("\n"), "should be one line");
    }

    @Test
    void missingSchemaBecomesAnEmptyObjectForm() {
        // Some tools take no arguments and send no form at all.
        assertEquals("{\"type\":\"object\"}", McpSchemaTrimmer.trim(null).toString());
    }

    @Test
    void enumChoicesAreKeptButCapped() throws Exception {
        // Choices matter for correctness, but a 100-value list is a token bomb.
        StringBuilder values = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            values.append(i > 0 ? "," : "").append("\"v").append(i).append("\"");
        }
        JsonNode in = parse("{\"type\":\"string\",\"enum\":[" + values + "]}");
        assertEquals(25, McpSchemaTrimmer.trim(in).get("enum").size());
    }

    @Test
    void nestedArrayItemsAreTrimmedToo() throws Exception {
        // A list of objects: the inner object's form gets the same diet.
        JsonNode in = parse("""
            {"type":"array","items":{"type":"object","title":"drop me",
             "properties":{"name":{"type":"string"}}}}
            """);
        JsonNode items = McpSchemaTrimmer.trim(in).get("items");
        assertFalse(items.has("title"));
        assertEquals("string", items.get("properties").get("name").get("type").asText());
    }
}
