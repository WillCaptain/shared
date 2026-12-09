# Shared CSS & Static Asset Design

This document defines the styling architecture and static delivery model for the Host (`world-one`) and all AIPP widgets (`sting-one`, `builder-one`, `note-one`, `anna-one`, etc.).

---

## 1. Core Principles

### 1.1 Single Shared Layer (`shared/css/`)
- All reusable widget styles, layout primitives, and theme tokens live in `shared/css/`.
- AIPPs **must not** ship private CSS files or reference `world-one` directly.
- Every color, surface, border, radius, shadow, and font must come from `var(--aipp-*)` theme tokens in `aipp-tokens.css` and `themes/`.

### 1.2 Generic-First — Reuse Over Enumeration
- **Do not enumerate per-widget CSS for every new widget.** Adding a new class family (`.aipp-<widget>-*`) for each feature causes unbounded CSS bloat and visual drift.
- **Compose from generic primitives first** (`aipp-primitives.css`):
  - **Surfaces & Layout**: split panes, scrollable lists, flex-column detail panes, headers, toolbars, empty states.
  - **Controls**: `.aipp-btn` (primary / secondary / ghost), `.aipp-input`, segmented toggles, filter chips, pills, badges, status dots.
  - **Feedback**: info / success / warning / error banners, loading states, tooltips.
- **When special CSS is allowed**:
  - Only when a layout, visualization, or interaction genuinely cannot be expressed with existing generic primitives (for example, canvas/graph surfaces or specialized media viewers).
  - Even then, keep specialized selectors minimal and strictly token-driven (`var(--aipp-*)`).
- **Rule of Two (Promotion)**:
  - If a layout or UI pattern appears in two or more widgets (e.g., master-detail split pane, toolbar + chip filter bar, segmented toggle), promote it into a generic primitive in `aipp-primitives.css` instead of duplicating widget-specific rules in `aipp-sys-widgets.css`.

### 1.3 Theme Alignment for Sandboxed Content
- Widgets that render external HTML inside a sandboxed `<iframe>` (such as the Mail Wall HTML reader) must read the active theme's computed `var(--aipp-*)` tokens (`--aipp-surface`, `--aipp-surface2`, `--aipp-text`, `--aipp-text-dim`, `--aipp-accent`, `--aipp-border`, `--aipp-font`) and inject theme-aligned styles into the iframe document, re-syncing automatically on theme change.

---

## 2. Static Asset Delivery Architecture

CSS and theme presets are **static resources** and must not require rebuilding or restarting `world-one` (or any AIPP backend) when updated.

### Production Routing (`47.86.56.16` — `/etc/nginx/conf.d/elsa.conf`)
```nginx
location ^~ /ones/css/ {
    alias /ones/shared-css/;
    add_header Cache-Control "no-cache" always;
    add_header X-Static-Source "shared-css" always;
    error_page 404 = @world_one_css;
}

location @world_one_css {
    rewrite ^/ones(/.*)$ $1 break;
    proxy_pass http://127.0.0.1:8090;
    ...
}
```

- **Shared CSS & Themes** (`/ones/css/aipp-*.css`, `/ones/css/themes/*`, `/ones/css/*-presets.json`): served directly from disk at `/ones/shared-css/` by Nginx with `Cache-Control: no-cache` (browsers revalidate immediately via `ETag` / `Last-Modified`).
- **Host-specific CSS** (`world-one.css`, `admin-billing.css`): not present in `/ones/shared-css/`, so Nginx transparently falls back to `world-one` (`127.0.0.1:8090`).
- **Local Development**: `world-one/pom.xml` still copies `../../shared/css` into `target/classes/static/css` during build so `http://localhost:8090` works standalone without Nginx.

### Deploying CSS Updates (Zero Restart)
```bash
rsync -az --delete shared/css/ root@47.86.56.16:/ones/shared-css/
```
No Maven build, no `world-one` restart, and no Nginx reload required.

---

## 3. File Map

| Path | Ownership & Role |
|---|---|
| `shared/css/aipp-tokens.css` | Core CSS custom properties (`--aipp-*`) |
| `shared/css/aipp-primitives.css` | Generic, reusable layout & component primitives (prefer extending here) |
| `shared/css/aipp-sys-widgets.css` | Shared system chrome & minimal specialized widget rules |
| `shared/css/aipp-shell.css`, `aipp-atmosphere.css`, `aipp-backgrounds.css` | Shell frame, atmosphere, and background layers |
| `shared/css/themes/` & `*-presets.json` | Theme overlays and preset catalogs |
| `world-one/src/main/resources/static/css/` | Host-only CSS (`world-one.css`, `admin-billing.css`) |

---

## 4. Checklist Before Adding CSS

1. Can this widget be built using existing generic primitives in `aipp-primitives.css`?
2. If a new layout/control is needed, can it be written as a **generic** `.aipp-*` primitive so future widgets can reuse it?
3. Are all colors, surfaces, borders, and typography using `var(--aipp-*)` tokens (no hardcoded light/dark colors)?
4. After committing `shared/css/`, deploy with `rsync` to `/ones/shared-css/` — do not restart `world-one`.
