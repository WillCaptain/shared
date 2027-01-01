package org.twelve.aipp.authz;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

/**
 * Standard data-visibility scope relative to an organization's node hierarchy.
 */
public enum DataScope {
    NONE("none"),
    OWN("own"),
    DIRECT_REPORTS("direct_reports"),
    SELF_NODE("self_node"),
    NODE("node"),
    ORG("org"),
    CUSTOM_NODES("custom_nodes");

    private final String wire;

    DataScope(String wire) {
        this.wire = wire;
    }

    @JsonValue
    public String wire() {
        return wire;
    }

    @JsonCreator
    public static DataScope fromWire(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("data_scope is required");
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (DataScope value : values()) {
            if (value.wire.equals(normalized)) {
                return value;
            }
        }
        throw new IllegalArgumentException("unsupported data_scope: " + raw);
    }

    public static DataScope fromWireOrDefault(String raw, DataScope fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return fromWire(raw);
    }
}
