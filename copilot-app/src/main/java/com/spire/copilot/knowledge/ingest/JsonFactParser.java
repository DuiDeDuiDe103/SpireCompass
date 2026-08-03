package com.spire.copilot.knowledge.ingest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.spire.copilot.web.ClientRequestException;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Parses JSON fact files: array elements become blocks, objects are flattened to key-value lines. */
public class JsonFactParser implements FactParser {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> ID_FIELDS = Set.of("id", "entityId", "entity_id");
    private static final Set<String> TYPE_FIELDS = Set.of("type", "entityType", "entity_type");

    @Override
    public List<FactBlock> parse(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(text);
        } catch (JsonProcessingException e) {
            throw new ClientRequestException("invalid JSON document: " + e.getOriginalMessage());
        }
        if (root == null || root.isNull() || root.isMissingNode()) {
            throw new ClientRequestException("invalid JSON document: empty");
        }
        List<FactBlock> blocks = new ArrayList<>();
        if (root.isArray()) {
            for (JsonNode element : root) {
                blocks.add(toBlock(element));
            }
        } else if (root.isObject()) {
            blocks.add(toBlock(root));
        } else {
            throw new ClientRequestException("invalid JSON document: expected object or array");
        }
        blocks.removeIf(b -> b.text().isBlank());
        return blocks;
    }

    private FactBlock toBlock(JsonNode node) {
        if (!node.isObject()) {
            return FactBlock.text(List.of(), scalarToString(node));
        }
        String entityId = null;
        String entityType = null;
        StringBuilder lines = new StringBuilder();
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            String key = field.getKey();
            JsonNode value = field.getValue();
            if (entityId == null && ID_FIELDS.contains(key) && value.isValueNode()) {
                entityId = value.asText();
                continue;
            }
            if (entityType == null && TYPE_FIELDS.contains(key) && value.isValueNode()) {
                entityType = value.asText();
                continue;
            }
            lines.append(key).append(": ").append(scalarToString(value)).append('\n');
        }
        return new FactBlock(List.of(), lines.toString().trim(), entityId, entityType);
    }

    private String scalarToString(JsonNode value) {
        if (value.isContainerNode()) {
            try {
                return MAPPER.writeValueAsString(value);
            } catch (JsonProcessingException e) {
                return value.toString();
            }
        }
        return value.isTextual() ? value.asText() : value.toString();
    }
}
