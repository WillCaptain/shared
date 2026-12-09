# shared/css

This directory owns all shared Host/AIPP CSS and theme generator outputs.
See [../CSS_DESIGN.md](../CSS_DESIGN.md) for the full architecture, generic-first styling rules, and zero-restart static deployment workflow.

## Contents

- `aipp-tokens.css`, `aipp-primitives.css` — shared theme tokens (`--aipp-*`) and generic reusable primitives (**prefer composing from these**)
- `aipp-sys-widgets.css`, `aipp-shell.css`, `aipp-atmosphere.css`, `aipp-backgrounds.css` — Host/system chrome and minimal specialized rules
- `themes/` — palette overlays (`bundle.css`, per-theme trees)
- `*-presets.json` — catalog metadata

## Rules

1. **Reuse generic primitives first** — do not add per-widget CSS families for every new widget.
2. **No private CSS in AIPPs** — all widgets follow shared theme tokens (`var(--aipp-*)`).
3. **Static deploy (zero restart)** — sync directly to `/ones/shared-css/` on the server:
   ```bash
   rsync -az --delete shared/css/ root@47.86.56.16:/ones/shared-css/
   ```

## Regenerate theme bundles

```bash
node shared/theme/generate-aipp-css.mjs
```
