import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import { compatibilityThemes, loadThemeLibrary } from './theme-library.mjs';

test('shared common CSS contains no AIPP or Host implementation identities', () => {
  const cssRoot = path.resolve(import.meta.dirname, '../css');
  const commonFiles = [
    'aipp-tokens.css', 'aipp-primitives.css', 'aipp-sys-widgets.css',
    'aipp-atmosphere.css', 'aipp-backgrounds.css', 'aipp-shell.css',
  ];
  const forbidden = /(?:world[-_ ]?(?:one|detail|list|designer)|memory[-_ ]?(?:one|manager)|sting|note[-_ ]?one|wiki|decision[-_ ]?(?:reactor|chain|list)|anna|ones[-_ ]?finder|once[-_ ]?helper|chat[-_ ]?one|user[-_ ]?one|user[-_ ]?(?:login|profile)|theme[-_ ]?one|entity[-_ ]?graph|ontology|invitation)/i;
  for (const file of commonFiles) {
    const css = fs.readFileSync(path.join(cssRoot, file), 'utf8');
    assert.doesNotMatch(css, forbidden, `${file} must remain provider-neutral`);
  }
});

test('all built-in themes are discovered from self-contained directories', () => {
  const library = loadThemeLibrary();
  const ids = library.themes.map((theme) => theme.id);
  assert.deepEqual(ids, [
    'arc-grid', 'bamboo-night', 'catppuccin-mocha', 'celadon-tea', 'crimson-sage', 'dark', 'default', 'default-dark',
    'dunhuang-silk', 'gilded-confluence', 'hatsune-miku', 'jiangnan-rain', 'light', 'midnight-study', 'panda',
    'rose-pine-dawn', 'sakura-pop',
  ]);
  for (const theme of library.themes) {
    assert.equal(theme.manifest.id, theme.id);
    assert.ok(fs.existsSync(path.join(theme.directory, 'theme.css')));
    assert.ok(fs.existsSync(path.join(theme.directory, theme.manifest.animation.program)));
    assert.ok(fs.existsSync(path.join(theme.directory, theme.manifest.animation.fallback)));
    if (theme.manifest.resources?.background) {
      const runtimeBackground = path.join(theme.directory, theme.manifest.resources.background);
      assert.match(theme.manifest.resources.background, /\/background\.jpg$/);
      assert.ok(fs.statSync(runtimeBackground).size <= 500 * 1024,
        `${theme.id} runtime background must not exceed 500 KiB`);
      assert.ok(fs.existsSync(path.join(theme.directory, theme.manifest.resources.preview)));
      assert.ok(fs.existsSync(path.join(theme.directory, theme.manifest.animation.preview_asset)));
      assert.ok(fs.statSync(path.join(theme.directory, theme.manifest.resources.preview)).size < 300_000);
      assert.ok(fs.statSync(path.join(theme.directory, theme.manifest.animation.preview_asset)).size < 300_000);
    }
  }
  assert.deepEqual(
    JSON.parse(fs.readFileSync(new URL('./aipp-themes.json', import.meta.url), 'utf8')),
    compatibilityThemes(library),
  );
});

test('all ten standard themes own the same complete package contract', () => {
  const library = loadThemeLibrary();
  const requiredComponents = [
    'animation', 'animation_fallback', 'background', 'icon', 'shell', 'style', 'tokens',
  ];
  let tokenKeys = null;
  for (const theme of library.themes) {
    assert.ok(theme.style?.trim(), `${theme.id} must own Host style CSS`);
    const packageDirectory = path.join(
      path.dirname(new URL(import.meta.url).pathname),
      'packages', `ones.standard.${theme.id}`,
    );
    const manifest = JSON.parse(fs.readFileSync(
      path.join(packageDirectory, 'manifest.json'), 'utf8',
    ));
    assert.deepEqual(
      requiredComponents.filter((key) => !manifest.components[key]),
      [],
      `${theme.id} must own every required component`,
    );
    const keys = Object.keys(JSON.parse(fs.readFileSync(
      path.join(packageDirectory, 'theme/tokens.json'), 'utf8',
    ))).sort();
    tokenKeys ??= keys;
    assert.deepEqual(keys, tokenKeys, `${theme.id} must expose the same token contract`);
  }
});

test('the Host fallback is one locked neutral CSS set, outside every named theme', () => {
  const css = fs.readFileSync(new URL('../css/aipp-tokens.css', import.meta.url), 'utf8');
  assert.match(css, /LOCKED NEUTRAL HOST FALLBACK/);
  assert.doesNotMatch(css, /data-aipp-(?:palette|theme|background)/);
});

test('theme packages cannot create extra Host background or animation surfaces', () => {
  const library = loadThemeLibrary();
  for (const theme of library.themes) {
    assert.doesNotMatch(theme.style, /\.aipp-shell-bg(?:\b|[-_])/,
      `${theme.id} must project through the Host's three fixed background surfaces`);
    assert.doesNotMatch(theme.style, /@keyframes\b/,
      `${theme.id} animation must stay inside its single declarative Canvas program`);
  }
});

test('theme catalog is ordered light, dark, then featured', () => {
  const ids = JSON.parse(fs.readFileSync(
    new URL('../css/theme-presets.json', import.meta.url), 'utf8')).presets.map((item) => item.id);
  assert.deepEqual(ids, [
    'default', 'light', 'rose-pine-dawn', 'sakura-pop', 'panda', 'celadon-tea',
    'default-dark', 'dark', 'catppuccin-mocha', 'arc-grid', 'bamboo-night', 'midnight-study',
    'dunhuang-silk', 'hatsune-miku', 'jiangnan-rain', 'gilded-confluence', 'crimson-sage',
  ]);
});

test('advanced catalogs expose every theme background and animation', () => {
  const library = loadThemeLibrary();
  const backgrounds = JSON.parse(fs.readFileSync(
    new URL('../css/background-presets.json', import.meta.url), 'utf8')).backgrounds;
  const animations = JSON.parse(fs.readFileSync(
    new URL('../css/bg-animation-presets.json', import.meta.url), 'utf8')).animations;
  const backgroundsById = new Map(backgrounds.map((item) => [item.id, item]));
  const animationsById = new Map(animations.map((item) => [item.id, item]));

  for (const theme of library.themes) {
    if (theme.manifest.resources?.background) {
      assert.equal(
        backgroundsById.get(theme.id)?.runtime?.asset,
        `css/themes/${theme.id}/${theme.manifest.resources.background}`,
        `${theme.id} background must be selectable from Advanced`,
      );
      assert.equal(
        backgroundsById.get(theme.id)?.runtime?.preview_asset,
        `css/themes/${theme.id}/resources/preview.png`,
      );
    }
    const animation = theme.manifest.animation;
    if (animation?.id && animation.id !== 'none') {
      const catalogEntry = animationsById.get(animation.id);
      assert.ok(catalogEntry?.program, `${animation.id} program must be selectable from Advanced`);
      assert.ok(catalogEntry?.fallback, `${animation.id} fallback must be selectable from Advanced`);
      assert.equal(typeof catalogEntry?.preview, 'object',
        `${animation.id} color preview metadata must survive alongside its poster`);
      assert.equal(catalogEntry?.previewAsset,
        `css/themes/${theme.id}/animation/preview.png`);
    }
  }
});

test('a new directory is discovered without editing a central registry', () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'ones-theme-library-'));
  fs.writeFileSync(path.join(root, 'theme-base.json'), JSON.stringify({
    version: 2, tokens: {}, hostLayout: {},
  }));
  for (const id of ['dark', 'light', 'new-theme']) {
    const directory = path.join(root, 'themes', id);
    fs.mkdirSync(path.join(directory, 'animation'), { recursive: true });
    if (id === 'new-theme') {
      fs.mkdirSync(path.join(directory, 'resources'), { recursive: true });
      fs.writeFileSync(path.join(directory, 'resources/heroes-overlay.png'), 'fixture');
    }
    fs.writeFileSync(path.join(directory, 'theme.json'), JSON.stringify({
      schema_version: 1,
      id,
      package_id: `ones.standard.${id}`,
      preset: { standard: true },
      resources: id === 'new-theme' ? { heroes: 'resources/heroes-overlay.png' } : {},
      animation: {
        id: 'none', program: 'animation/program.json', fallback: 'animation/fallback.json',
      },
    }));
    fs.writeFileSync(path.join(directory, 'theme.css'),
      `html[data-aipp-palette="${id}"] { --example: 1; }\n`);
    fs.writeFileSync(path.join(directory, 'animation/program.json'), '{}\n');
    fs.writeFileSync(path.join(directory, 'animation/fallback.json'), '{}\n');
  }
  assert.deepEqual(loadThemeLibrary(root).themes.map((theme) => theme.id),
    ['dark', 'light', 'new-theme']);
});

test('theme CSS cannot escape its local resource directory', () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'ones-theme-library-'));
  fs.writeFileSync(path.join(root, 'theme-base.json'), JSON.stringify({
    version: 2, tokens: {}, hostLayout: {},
  }));
  for (const id of ['dark', 'light']) {
    const directory = path.join(root, 'themes', id);
    fs.mkdirSync(path.join(directory, 'animation'), { recursive: true });
    fs.writeFileSync(path.join(directory, 'theme.json'), JSON.stringify({
      schema_version: 1, id, package_id: `ones.standard.${id}`,
      preset: { standard: true }, resources: {},
      animation: { id: 'none', program: 'animation/program.json', fallback: 'animation/fallback.json' },
    }));
    fs.writeFileSync(path.join(directory, 'theme.css'), id === 'dark'
      ? 'html[data-aipp-palette="dark"]{background:url("https://evil.invalid/x")}\n'
      : 'html[data-aipp-palette="light"]{}\n');
    fs.writeFileSync(path.join(directory, 'animation/program.json'), '{}\n');
    fs.writeFileSync(path.join(directory, 'animation/fallback.json'), '{}\n');
  }
  assert.throws(() => loadThemeLibrary(root), /URLs must stay/);
});
