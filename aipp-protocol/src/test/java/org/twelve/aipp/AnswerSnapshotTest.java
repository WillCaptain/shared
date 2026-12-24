package org.twelve.aipp;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.twelve.aipp.host.AippSnapshotContract;
import static org.junit.jupiter.api.Assertions.*;

class AnswerSnapshotTest {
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
