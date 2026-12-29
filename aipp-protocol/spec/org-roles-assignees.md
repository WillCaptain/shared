# Organization Roles & Assignee Resolution (`resolve_assignees`)

> **Discovery:** [`INDEX.md`](INDEX.md) → this file.  
> **Contract:** `org.twelve.aipp.userprofile.OrgAssigneeCapabilitySpec`.  
> **Cross-app rule:** Call capability tools by **name** (`user_roles_list`, `resolve_assignees`); never hardcode `user-one` URLs.

---

## 1. Motivation

Decisions, approvals, and EAI processes assign human tasks to **roles**, **scoped department roles**, **reporting-line relations** (e.g. `direct_manager`), or explicit **users**. `user-one` owns organization identity and resolves targets into canonical user IDs.

## 2. Capability Tools

| Tool | Visibility | Side Effect | Purpose |
|---|---|---|---|
| `user_roles_list` | `["host", "llm", "ui"]` | `none` | List org roles (and optional member counts) for assignee pickers |
| `user_role_upsert` | `["llm", "ui"]` | `idempotent` | Admin-only: create or update an org role |
| `user_role_assign` | `["llm", "ui"]` | `mutating` | Admin-only: assign or remove a user ↔ role binding (optionally scoped to `department_id` and `manager_user_id`) |
| `resolve_assignees` | `["host", "llm", "ui"]` | `none` | Resolve users, roles, department-scoped roles, and `direct_manager` into deduplicated canonical users |

## 3. `resolve_assignees` Contract

### Request
```json
{
  "org_id": "12th",
  "user_ids": ["u-1"],
  "role_ids": ["dept_manager"],
  "department_id": "dept-eng",
  "relation": "direct_manager",
  "subject_user_id": "u-emp-42"
}
```

### Response
```json
{
  "ok": true,
  "org_id": "12th",
  "assignees": [
    {
      "user_id": "u-mgr-1",
      "display_name": "Alice",
      "matched_roles": ["dept_manager"]
    }
  ]
}
```

- Results are deduplicated by `user_id`.
- When `department_id` is supplied alongside `role_ids`, users bound to that role for `department_id` (or globally with empty `department_id`) match.
- Empty result is valid (`assignees: []`); callers (e.g. Entitir) apply fallback escalation policies.
