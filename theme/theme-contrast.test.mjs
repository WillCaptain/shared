import assert from 'node:assert/strict';
import fs from 'node:fs';
import test from 'node:test';
import { loadThemeLibrary } from './theme-library.mjs';

function parseHex(hex) {
  const m = String(hex || '').trim().match(/^#([0-9a-f]{3}|[0-9a-f]{6})$/i);
  if (!m) return null;
  const h = m[1];
  if (h.length === 3) {
    return [parseInt(h[0] + h[0], 16), parseInt(h[1] + h[1], 16), parseInt(h[2] + h[2], 16)];
  }
  return [parseInt(h.slice(0, 2), 16), parseInt(h.slice(2, 4), 16), parseInt(h.slice(4, 6), 16)];
}

function relativeLuminance(rgb) {
  const linear = rgb.map((v) => {
    const s = v / 255;
    return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
  });
  return 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2];
}

function contrastRatio(hexA, hexB) {
  const a = parseHex(hexA);
  const b = parseHex(hexB);
  assert.ok(a && b, `expected valid hex pair, got ${hexA} vs ${hexB}`);
  const l1 = relativeLuminance(a);
  const l2 = relativeLuminance(b);
  return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
}

function contrastTextOn(bgHex) {
  const dark = '#0f111a';
  const light = '#ffffff';
  return contrastRatio(light, bgHex) >= contrastRatio(dark, bgHex) ? light : dark;
}

test('all built-in themes meet WCAG AA contrast and surface separation budgets', () => {
  const library = loadThemeLibrary();
  assert.ok(library.themes.length >= 10, 'expected all built-in themes');

  for (const theme of library.themes) {
    const t = { ...library.base.tokens, ...(theme.manifest.preset || {}) };
    const id = theme.id;

    assert.ok(
      contrastRatio(t.text, t.surface) >= 7.0,
      `${id}: text (${t.text}) on surface (${t.surface}) must be >= 7.0`,
    );
    assert.ok(
      contrastRatio(t.textDim, t.surface) >= 4.5,
      `${id}: textDim (${t.textDim}) on surface (${t.surface}) must be >= 4.5`,
    );
    assert.ok(
      contrastRatio(t.textMuted, t.surface) >= 4.0,
      `${id}: textMuted (${t.textMuted}) on surface (${t.surface}) must be >= 4.0`,
    );
    for (const key of ['accent', 'danger', 'success', 'warning', 'info']) {
      assert.ok(
        contrastRatio(t[key], t.surface) >= 4.5,
        `${id}: ${key} (${t[key]}) on surface (${t.surface}) must be >= 4.5`,
      );
    }

    const onAccent = contrastTextOn(t.accent);
    const onDanger = contrastTextOn(t.danger);
    assert.ok(
      contrastRatio(onAccent, t.accent) >= 4.5,
      `${id}: onAccent (${onAccent}) on accent (${t.accent}) must be >= 4.5`,
    );
    assert.ok(
      contrastRatio(onDanger, t.danger) >= 4.5,
      `${id}: onDanger (${onDanger}) on danger (${t.danger}) must be >= 4.5`,
    );

    assert.notEqual(
      String(t.border).toLowerCase(),
      String(t.surface2).toLowerCase(),
      `${id}: border must remain visually distinct from surface2`,
    );
  }
});

test('generated aipp-tokens.css and theme overlays expose derived contrast and elevation tokens', () => {
  const requiredTokens = [
    '--aipp-on-accent',
    '--aipp-on-danger',
    '--aipp-shadow-sm',
    '--aipp-shadow-md',
    '--aipp-shadow-lg',
    '--aipp-scrim',
    '--aipp-focus-ring',
  ];
  const fallbackCss = fs.readFileSync(new URL('../css/aipp-tokens.css', import.meta.url), 'utf8');
  const bundleCss = fs.readFileSync(new URL('../css/themes/bundle.css', import.meta.url), 'utf8');
  for (const token of requiredTokens) {
    assert.ok(fallbackCss.includes(`${token}:`), `aipp-tokens.css must define ${token}`);
    assert.ok(bundleCss.includes(`${token}:`), `themes/bundle.css must define ${token}`);
  }
});
