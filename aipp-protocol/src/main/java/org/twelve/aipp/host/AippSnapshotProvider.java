package org.twelve.aipp.host;

/**
 * Provider-owned state for one authorized resource. The host only sees a receipt.
 * Resource identifies the scope to read or replace. State must be independent of
 * the live resource and must include absence when creation is reversible.
 *
 * <p>Capture before the first write in a turn. Keep that snapshot immutable.
 * Validate the expected current version and permissions under the same lock as
 * revert. Never derive a replacement from the list of changes.</p>
 */
public interface AippSnapshotProvider<Resource, State> {
    State snapshot(Resource resource);
    void revert(Resource resource, State snapshot);
}
