# Answer snapshots v1

An AIPP may offer a durable undo for a committed edit. World-One groups receipts by the originating assistant turn, binds them to the displayed answer and owns user interaction. The provider owns the data, retention, permission checks and inverse operation.

## Register

Declare both tools in the same tools manifest. The restore tool takes one required string argument `snapshot_id`. Keep it out of model, widget and skill tool lists.

```json
[
  {"name":"edit_page","side_effect":"mutating","snapshot_restore_tool":"restore_page"},
  {"name":"restore_page","visibility":["host"],"side_effect":"idempotent",
   "parameters":{"type":"object","properties":{"snapshot_id":{"type":"string"}},"required":["snapshot_id"]}}
]
```

When the trusted Host sends `_context.snapshotVersion: 1` on a write, bind the pre-change state or inverse and resulting version to the authenticated user, organization, uiSessionId, turnId and resource. Persist the inverse with the write where possible. Return an opaque random ID for the checkpoint on a successful change. A retry of the same committed action must reuse its receipt. Omit the field on reads, no-ops, failures, unsupported edits and legacy calls.

```json
{"ok":true,"_snapshot":{"id":"08e76f96-98ea-4ed2-b5b7-5477b49fe728","resource_id":"graph-42","label":"Edit cover"}}
```

IDs are nonempty strings up to 200 characters. The optional display label has the same limit. Never include secrets, document bytes, inverse arguments or callback URLs. The Host consumes the top-level field before model delivery. Only accept receipts from the registered provider over authenticated tool transport. Persist the original app and tool binding. Never derive a destination from a result.

## One checkpoint per answer and resource

When the provider owns a complete saved document, capture its state before the first edit. Keep that original state immutable and return the same receipt for later edits to the same resource within the same authenticated user, organization, chat and turn. Update the expected final state on every successful edit in the same transaction. The Host deduplicates the receipt. A new turn or a different resource gets a new checkpoint. Never extend a checkpoint across an intervening external edit.

Revert restores that original state in one transaction at a fresh revision. Check the content and access rights before writing. Exclude database-maintained update timestamps from content comparison. Preserve the full original data for restoration. On a conflict leave the drawing and its checkpoint untouched. Users choose the answer once, regardless of how many tool calls edited a document.

Providers with separate live transactions may use guarded inverses. Older groups of receipts can be restored together when the provider verifies the entire chain under the same lock. Subsequent delivery of any consumed receipt must be idempotent.

## Restore

The answer action and a direct user request to undo use the same Host operation. The Host resolves the answer within the current user's organization and chat. Hide Revert when no receipts exist. Recheck access and current manifest binding. Send each remaining receipt in reverse order through normal authenticated invocation with the original turn and session, a new callId and a trusted identity.

```json
{"args":{"snapshot_id":"08e76f96-98ea-4ed2-b5b7-5477b49fe728"},"_context":{"snapshotVersion":1,"userId":"u","orgId":"o","uiSessionId":"s","turnId":"t","callId":"new-id"}}
```

Check ownership, edit permission and the expected post-change state under a lock or compare-and-swap. Return `{"ok":false,"error":"snapshot_conflict"}` on intervening incompatible edits. Never force overwrite. Reject unavailable, expired or foreign receipts. On success commit a new revision, synchronize live views, mark the receipt consumed and return `{"ok":true}`. Repeat delivery for the same authorized receipt returns success without another write. Restore never generates a snapshot.

A group spanning providers has no distributed transaction. Stop on first failure, persist each success and let retries resume. Preserve the conversation. Publish `type: answer_revert` with message_id, status (available, partial or reverted) and restored resources (app_id, resource_id) for preview invalidation, including partial success. A reverted answer cannot be applied twice.
