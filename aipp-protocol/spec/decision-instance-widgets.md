# Stateful Decision Instances, Outline `parameter_validate` & Standard Widgets

> **Discovery:** [`INDEX.md`](INDEX.md) → this file.  
> **Contract:** `org.twelve.aipp.decision.DecisionTaskContract`, `org.twelve.aipp.AippSystemWidget`.  
> **Standard Widgets:** [`widgets.md`](widgets.md), [`system-widgets.md`](system-widgets.md).

---

## 1. Decision Activation & Widget Rules

A `DecisionTemplate` in Entitir may declare:
- `parameter_validate` — an **Outline** expression evaluated over accumulated submissions + triggering entity context.
- `assignees` — static `users[]` / `roles[]` and/or dynamic Outline scope/user expressions.
- `widgets[]` — 0..N standard widget bindings (each binding a subset of parameter names and a subset of the decision's assignees).

| Case | Behavior on Trigger |
|---|---|
| `widgets` empty (**dynamic mode**) | Run `parameter_validate` immediately. If `READY` → execute decision (no widget, no Sting todo). If `PENDING` → generate dynamic `sys.parameter-missing` widget and dispatch Sting `todo[decision]` to assignees. |
| `widgets` non-empty (**designed mode**) | Always create durable `DecisionInstance` in `WAITING_INPUT` and dispatch Sting `todo[decision]` for every enabled widget (parallel fan-out). |

## 2. `parameter_validate` Contract (Outline)

- **Submissions**: Persisted uniquely per `(instance_id, widget_id, actor_user_id)`.
- **Inputs exposed to Outline**:
  - Every declared parameter `<name>` bound as an array of submitted values (`name.size()` works directly).
  - `submissions`: list of `{ widget_id, actor_id, roles, verdict, values, submitted_at }`.
  - Read-only triggering entity/world context.
- **Tri-state return value**:
  - `"READY"` (or `true`) → atomically transition `WAITING_INPUT -> DECIDED`, execute decision body, expire all remaining open tasks.
  - `"PENDING"` (or `false`) → persist submission, keep `WAITING_INPUT`, mark only the submitting actor's task `SUBMITTED`.
  - `"REJECTED"` → atomically transition `WAITING_INPUT -> REJECTED`, expire/cancel all sibling tasks, emit `DecisionLifecycleEvent(REJECTED)`.

## 3. Standard Widget Rendering (`sys.decision-widget` & Custom ESM)

All decision widgets use the standard Ones ESM widget stack (never Anna-based):
- **Dynamic**: `sys.parameter-missing`
- **Designed (declarative)**: `sys.decision-widget` (sections, read-only entity context, bound parameter fields, `submit_only` or `approve_reject` actions)
- **Designed (custom)**: Any AIPP-registered ESM widget (`app_id::widget_type`) exporting `mount(targetEl, hostApi, data)`

All modes submit via `hostApi.callTool("decision_widget_submit", { world_id, instance_id, task_id, verdict, values, comment, idempotency_key })`.

## 4. Concurrency & Sting Synchronization

- Submissions acquire a row lock (`SELECT ... FOR UPDATE`) on `world_entitir.decision_instances`.
- If another approver already resolved the instance, concurrent submissions return HTTP `409 Conflict` (`DECISION_ALREADY_RESOLVED`).
- Sting-One projects each `DecisionWidgetTask` onto the assignee's personal wall as `kind = "todo"` with `tags = ["decision"]` via `sting_decision_task_dispatch` and updates terminal states (`DONE`, `EXPIRED`, `REJECTED`, `CANCELLED`) via `sting_decision_task_sync`.
