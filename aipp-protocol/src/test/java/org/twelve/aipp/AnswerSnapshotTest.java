package org.twelve.aipp;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.twelve.aipp.host.AippSnapshotContract;
import org.twelve.aipp.host.AippSnapshotProvider;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class AnswerSnapshotTest {
    @Test void settingsRestoreTheValuesAndAbsencesFromBeforeTheAnswer() {
        var values = new HashMap<>(Map.of("theme", "dark", "language", "en"));
        var settings = new AippSnapshotProvider<Set<String>, Map<String,String>>() {
            public Map<String,String> snapshot(Set<String> keys) {
                var original = new HashMap<>(values);
                original.keySet().retainAll(keys);
                return Map.copyOf(original);
            }
            public void revert(Set<String> keys, Map<String,String> original) {
                values.keySet().removeAll(keys);
                values.putAll(original);
            }
        };
        var keys = Set.of("theme", "zoom");
        var original = settings.snapshot(keys);
        values.put("theme","light");
        values.put("zoom","125%");
        values.put("theme","blue");
        values.put("language","zh");
        settings.revert(keys, original);
        assertEquals(Map.of("theme","dark","language","zh"), values);
        settings.revert(keys, original);
        assertEquals(Map.of("theme","dark","language","zh"), values);
    }

    @Test void onlyPrivateRestoreHandlersAndOpaqueReceipts() throws Exception {
        var json = new ObjectMapper();
        var tools = json.readTree("""
            [{"name":"edit","side_effect":"mutating","snapshot_restore_tool":"undo"},
             {"name":"undo","side_effect":"idempotent","visibility":["host"],
              "parameters":{"properties":{"snapshot_id":{"type":"string"}},"required":["snapshot_id"]}}]
            """);
        AippSnapshotContract.validate(tools);
        ((com.fasterxml.jackson.databind.node.ArrayNode)tools.at("/1/visibility")).add("llm");
        assertThrows(IllegalArgumentException.class, () -> AippSnapshotContract.validate(tools));
        assertTrue(AippSnapshotContract.parse(json.readTree("{\"id\":\"1\",\"resource_id\":\"r\"}")).isPresent());
        assertTrue(AippSnapshotContract.parse(json.readTree("{\"id\":\"1\"}")).isEmpty());
    }
}
