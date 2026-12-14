package org.twelve.aipp.authz;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

/**
 * Resolution mode for expanded org-tree nodes in a {@link DataScopeContext}.
 */
public enum NodeResolutionMode {
    IDS("ids"),
    PATH_PREFIX("path_prefix");

    private final String wire;

    NodeResolutionMode(String wire) {
        this.wire = wire;
    }

    @JsonValue
    public String wire() {
        return wire;
    }

    @JsonCreator
    public static NodeResolutionMode fromWire(String raw) {
        if (raw == null || raw.isBlank()) {
            return IDS;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        for (NodeResolutionMode value : values()) {
            if (value.wire.equals(normalized)) {
                return value;
            }
        }
        throw new IllegalArgumentException("unsupported node_resolution_mode: " + raw);
    }
}
