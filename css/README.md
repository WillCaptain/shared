# shared/css

This directory owns all shared Host/AIPP CSS and theme generator outputs.
See [../CSS_DESIGN.md](../CSS_DESIGN.md) for the full architecture, generic-first styling rules, and zero-restart static deployment workflow.

## Contents

- `aipp-tokens.css`, `aipp-primitives.css` — shared theme tokens (`--aipp-*`) and generic reusable primitives (**prefer composing from these**)
- `aipp-sys-widgets.css`, `aipp-shell.css`, `aipp-atmosphere.css`, `aipp-backgrounds.css` — Host/system chrome and minimal specialized rules
- `themes/` — palette overlays (`bundle.css`, per-theme trees)
- `*-presets.json` — catalog metadata

## Rules

1. **Reuse generic primitives first** — do not duplicate shared controls or add per-widget CSS families for common UI patterns.
2. **Only app-specific extra CSS in AIPPs** — common CSS belongs in `shared/css/aipp-primitives.css`; any app-specific extra stylesheet declared in `render.styles` must strictly use `var(--aipp-*)` tokens (no literal colors, no inline `<style>`).
3. **Static deploy (zero restart)** — sync directly to `/ones/shared-css/` on the server:
   ```bash
   rsync -az --delete shared/css/ root@47.86.56.16:/ones/shared-css/
   ```

## Regenerate theme bundles

```bash
node shared/theme/generate-aipp-css.mjs
```
