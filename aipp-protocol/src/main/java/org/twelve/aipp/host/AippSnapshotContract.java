package org.twelve.aipp.host;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

public final class AippSnapshotContract {
    public static final String RESTORE = "snapshot_restore_tool";
    public static final String RECEIPT = "_snapshot";
    public static final String VERSION = "snapshotVersion";
    private AippSnapshotContract() {}

    public static void validate(JsonNode tools) {
        Map<String, JsonNode> index = new HashMap<>();
        tools.forEach(t -> index.put(t.path("name").asText(), t));
        for (JsonNode tool : tools) {
            if (!tool.has(RESTORE)) continue;
            JsonNode restore = index.get(tool.path(RESTORE).textValue());
            if (!Set.of("idempotent","mutating").contains(tool.path("side_effect").asText())
                    || restore == null || restore.has(RESTORE)
                    || !"idempotent".equals(restore.path("side_effect").asText())
                    || !restore.path("visibility").isArray() || restore.path("visibility").size() != 1
                    || !"host".equals(restore.path("visibility").path(0).asText())
                    || !"string".equals(restore.at("/parameters/properties/snapshot_id/type").asText())
                    || !"snapshot_id".equals(restore.at("/parameters/required/0").asText())
                    || restore.at("/parameters/required").size() != 1)
                throw new IllegalArgumentException("Invalid snapshot_restore_tool for " + tool.path("name").asText());
        }
    }

    public record Receipt(String id, String resourceId, String label) {}
    public static Optional<Receipt> parse(JsonNode node) {
        if (node == null || !valid(node.get("id")) || !valid(node.get("resource_id"))) return Optional.empty();
        return Optional.of(new Receipt(node.get("id").textValue(), node.get("resource_id").textValue(),
                valid(node.get("label")) ? node.get("label").textValue() : ""));
    }

    private static boolean valid(JsonNode value) {
        return value != null && value.isTextual() && !value.asText().isBlank() && value.asText().length() <= 200
                && value.asText().chars().noneMatch(Character::isISOControl);
    }
}
