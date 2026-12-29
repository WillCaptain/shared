# EAI-One Integration — Catalog REST, Lifecycle Push & Decision Web

> Status: v3 (2026-12) · evolves and supersedes [`decision-reactor-integration.md`](decision-reactor-integration.md)  
> Related: [`decision-instance-widgets.md`](decision-instance-widgets.md), [`org-roles-assignees.md`](org-roles-assignees.md)

`eai-one` replaces `decision-reactor` as the Enterprise Application Integration & Decision Web runtime beside `world-entitir`.

## 1. Channels (Direct Consumer ↔ Provider, No Host Proxy)

| Channel | Transport | Notes |
|---|---|---|
| **Catalog** (worlds, entry templates, decision schemas, entity outlines) | `eai-one` → `world-entitir` REST | Backward-compatible `/api/decision-reactor-invoke/*` routes remain valid during cutover |
| **Session & Decision Lifecycle Push** | `world-entitir` → `eai-one` callback | Delivers both `OntologySessionChangeEvent` and `DecisionLifecycleEvent` with shared `process_instance_id` |

## 2. `DecisionLifecycleEvent` Payload

```json
{
  "source_type": "DecisionLifecycleEvent",
  "id": "evt_...",
  "world_id": "world-finance",
  "env": "production",
  "process_instance_id": "proc_2026_088",
  "payload": {
    "instance_id": "di_9f2a",
    "template_id": "approve_expense_claim",
    "stage": "EXECUTED",
    "status": "EXECUTED",
    "verdict": "approve",
    "outcome": {},
    "rejection_reason": ""
  }
}
```

- `eai-one` subscribes per `{world_id, template_id}` and filters by `listen_stages` (`EXECUTED`, `REJECTED`, `EXPIRED`, `WAITING_INPUT`, `FAILED`).
- Reactions may invoke Host-registered MCP tools, AI Agents, external app connectors, or write back to the Ontology World (preserving `process_instance_id`), advancing the Decision Web.
- Human-in-the-loop checkpoints live exclusively in Entitir `DecisionInstance` + Sting `todo[decision]`; `eai-one` does not maintain a separate in-memory pending-reaction store.
