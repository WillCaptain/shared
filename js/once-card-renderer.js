/**
 * Shared Universal Share Card renderer (`once.card/v1`).
 *
 * Used by Together (`chat-one`), Share Card Modal (`once-share-modal.js`),
 * Sting Mail Wall, and any AIPP displaying rich Feishu/WeCom/DingTalk-style cards.
 * Uses only generic `.aipp-scard*` primitives from `shared/css/aipp-primitives.css`.
 */

function esc(s) {
  return String(s ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

const KIND_META = {
  mail:        { icon: '✉',  en: 'Email',        zh: '邮件' },
  anna:        { icon: '🎨', en: 'Anna',         zh: 'Anna 图纸' },
  document:    { icon: '📄', en: 'Document',     zh: '文档' },
  schedule:    { icon: '📅', en: 'Schedule',     zh: '日程' },
  work_item:   { icon: '⚡', en: 'Sting',        zh: '工作项' },
  contact:     { icon: '👤', en: 'Contact',      zh: '名片' },
  chat_bundle: { icon: '💬', en: 'Chat Excerpt', zh: '聊天记录' },
  file:        { icon: '📎', en: 'File',         zh: '文件' },
  knowledge:   { icon: '📚', en: 'Knowledge',    zh: '知识库' },
  link:        { icon: '🔗', en: 'Link',         zh: '链接' },
  my_app:      { icon: '🧩', en: 'App',          zh: '应用' },
  notice:      { icon: '✦',  en: 'Card',         zh: '卡片' },
};

const CHANNEL_LABELS = {
  together: { en: 'Together', zh: 'Together' },
  wecom:    { en: 'WeCom',    zh: '企业微信' },
  wechat:   { en: 'WeChat',   zh: '微信' },
  feishu:   { en: 'Feishu',   zh: '飞书' },
  dingtalk: { en: 'DingTalk', zh: '钉钉' },
};

export function channelLabel(channelId, lang = 'en') {
  const isZh = String(lang || 'en').toLowerCase().startsWith('zh');
  const key = String(channelId || '').trim().toLowerCase();
  const entry = CHANNEL_LABELS[key];
  return entry ? (isZh ? entry.zh : entry.en) : key;
}

function formatSize(bytes) {
  const n = Number(bytes) || 0;
  if (!n) return '';
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
  return `${(n / (1024 * 1024)).toFixed(1)} MB`;
}

export function formatCardAsShareText(card, comment = '') {
  const c = card && typeof card === 'object' ? card : {};
  const lines = [];
  if (comment && String(comment).trim()) lines.push(String(comment).trim(), '');
  lines.push(`【${c.title || 'Once Card'}】`);
  if (c.subtitle) lines.push(c.subtitle);
  if (Array.isArray(c.meta)) {
    for (const m of c.meta) {
      if (m?.label && m?.value) lines.push(`${m.label}: ${m.value}`);
    }
  }
  const preview = String(c.summary || c.body_preview || '').trim();
  if (preview) lines.push('', preview.slice(0, 600));
  if (c.source?.url) lines.push('', c.source.url);
  return lines.join('\n');
}

function safeThumbUrl(raw) {
  const s = String(raw || '').trim();
  if (!s) return '';
  if (/^data:image\/(?:png|jpeg|jpg|webp|gif);base64,/i.test(s)) return s;
  if (/^https?:\/\//i.test(s)) return s;
  return '';
}

function parseChatBundleEntries(card) {
  const c = card && typeof card === 'object' ? card : {};
  const rawEntries = Array.isArray(c.fields?.entries) ? c.fields.entries : [];
  if (rawEntries.length) {
    return rawEntries
      .map((e) => ({
        who: String(e?.who || e?.sender || '').trim(),
        content: String(e?.content || e?.text || '').trim(),
        kind: String(e?.kind || 'text').trim(),
      }))
      .filter((e) => e.content || e.who);
  }
  const body = String(c.body_preview || '').replace(/\r\n?/g, '\n').trim();
  if (body) {
    const blocks = body.split(/\n{2,}/);
    const parsed = [];
    for (const block of blocks) {
      const idx = block.indexOf(':\n');
      if (idx > 0 && idx <= 60) {
        parsed.push({
          who: block.slice(0, idx).trim(),
          content: block.slice(idx + 2).trim(),
          kind: 'text',
        });
      } else if (block.trim()) {
        parsed.push({ who: '', content: block.trim(), kind: 'text' });
      }
    }
    if (parsed.length) return parsed;
  }
  const summaryLines = String(c.summary || '')
    .replace(/\r\n?/g, '\n')
    .split('\n')
    .map((l) => l.trim())
    .filter(Boolean);
  return summaryLines.map((line) => ({ who: '', content: line, kind: 'text' }));
}

function renderChatBundleCardHtml(c, { lang = 'en', compact = false, interactive = true } = {}) {
  const isZh = String(lang || 'en').toLowerCase().startsWith('zh');
  const entries = parseChatBundleEntries(c);
  const totalCount = Number(c.fields?.count) || entries.length || 0;
  const maxLines = compact ? 3 : 4;
  const lines = entries.slice(0, maxLines).map((e) => {
    const oneLine = String(e.content || '').replace(/\s+/g, ' ').trim();
    const text = e.who ? `${e.who}: ${oneLine}` : oneLine;
    return text.length > 96 ? `${text.slice(0, 95)}…` : text;
  }).filter(Boolean);

  const channels = Array.isArray(c.delivery_channels) ? c.delivery_channels : [];
  const channelsHtml = channels.length
    ? `<div class="aipp-scard__channels">${channels.map((ch) => (
      `<span class="aipp-scard__ch-pill">${esc(channelLabel(ch, lang))}</span>`
    )).join('')}</div>`
    : '';

  const footerLabel = isZh
    ? `聊天记录${totalCount ? ` · 共 ${totalCount} 条` : ''}`
    : `Chat History${totalCount ? ` · ${totalCount} ${totalCount === 1 ? 'message' : 'messages'}` : ''}`;
  const viewLabel = isZh ? '查看' : 'View';
  const shareLabel = isZh ? '转发' : 'Share';

  const actionsHtml = interactive && !compact
    ? `<div class="aipp-scard__chat-actions">
        <button type="button" class="aipp-btn aipp-btn--secondary aipp-scard__act-btn" data-scard-action="preview">${esc(viewLabel)}</button>
        <button type="button" class="aipp-btn aipp-btn--secondary aipp-scard__act-btn" data-scard-action="reshare">↗ ${esc(shareLabel)}</button>
      </div>`
    : '';

  return `<article class="aipp-scard aipp-scard--info aipp-scard--chat-bundle${compact ? ' aipp-scard--compact' : ''}${interactive && !compact ? ' is-clickable' : ''}" data-once-card data-once-card-kind="chat_bundle">
    <div class="aipp-scard__head">
      <h4 class="aipp-scard__title">${esc(c.title || (isZh ? '聊天记录' : 'Chat History'))}</h4>
      ${channelsHtml}
    </div>
    ${lines.length ? `<div class="aipp-scard__chat-lines">${lines.map((line) => (
      `<div class="aipp-scard__chat-line">${esc(line)}</div>`
    )).join('')}</div>` : ''}
    <div class="aipp-scard__chat-footer">
      <span class="aipp-scard__kind"><span aria-hidden="true">💬</span><span>${esc(footerLabel)}</span></span>
      ${actionsHtml}
    </div>
  </article>`;
}

export function renderOnceCardHtml(card, { lang = 'en', compact = false, interactive = true, headTrailingHtml = '' } = {}) {
  const c = card && typeof card === 'object' ? card : {};
  const isZh = String(lang || 'en').toLowerCase().startsWith('zh');
  const kind = String(c.kind || 'notice').toLowerCase();
  const isMyApp = kind === 'my_app' || String(c.source?.provider || '').toLowerCase() === 'my_app';
  if (kind === 'chat_bundle') {
    return renderChatBundleCardHtml(c, { lang, compact, interactive });
  }
  const effectiveKind = isMyApp ? 'my_app' : kind;
  const km = KIND_META[effectiveKind] || KIND_META.notice;
  const kindText = isZh ? km.zh : km.en;
  const appMode = isMyApp
    ? String(c.fields?.mode || (c.fields?.visibility === 'public' ? 'public' : 'private_copy')).toLowerCase()
    : '';
  const appIcon = isMyApp && c.fields?.icon ? String(c.fields.icon) : km.icon;
  const providerName = String(c.source?.provider_name || '').trim();
  const badgeText = isMyApp
    ? (appMode === 'public'
      ? (isZh ? '组织公开应用' : 'Public · Org App')
      : (isZh ? '个人本地应用（将复制到本机）' : 'Private App · Local Copy'))
    : (providerName && providerName.toLowerCase() !== kindText.toLowerCase()
      ? `${kindText} · ${providerName}`
      : kindText);
  const accent = String(c.accent || 'accent').toLowerCase();

  const metaRows = Array.isArray(c.meta) ? c.meta.slice(0, compact ? 3 : 6) : [];
  const atts = Array.isArray(c.attachments) ? c.attachments.slice(0, 6) : [];
  const channels = Array.isArray(c.delivery_channels) ? c.delivery_channels : [];
  const summary = String(c.summary || '').trim();
  const thumbUrl = safeThumbUrl(c.fields?.thumbnail_ref || c.thumbnail_ref);
  const hasFull = Boolean(String(c.body_preview || '').trim() || String(c.source?.url || '').trim());
  const actions = Array.isArray(c.actions) ? c.actions : [];

  const metaHtml = metaRows.length
    ? `<div class="aipp-scard__meta">${metaRows.map((m) => (
      `<div class="aipp-scard__meta-row"><span class="aipp-scard__meta-label">${esc(m.label)}</span><span class="aipp-scard__meta-val">${esc(m.value)}</span></div>`
    )).join('')}</div>`
    : '';

  const attHtml = atts.length
    ? `<div class="aipp-scard__atts">${atts.map((a) => {
      const sz = formatSize(a.size);
      return `<span class="aipp-scard__att-chip">📎 ${esc(a.filename || 'file')}${sz ? ` (${esc(sz)})` : ''}</span>`;
    }).join('')}</div>`
    : '';

  const channelsHtml = channels.length
    ? `<div class="aipp-scard__channels">${channels.map((ch) => (
      `<span class="aipp-scard__ch-pill">${esc(channelLabel(ch, lang))}</span>`
    )).join('')}</div>`
    : '';

  const url = String(c.source?.url || '').trim();
  const safeUrl = /^https?:\/\//i.test(url) ? url : '';
  const viewLabel = isZh ? '查看详情' : 'View Full';
  const openLabel = isZh ? '打开链接' : 'Open Link';
  const shareLabel = isZh ? '转发' : 'Share';

  const footerActions = [];
  if (interactive && isMyApp) {
    const ctaLabel = appMode === 'public'
      ? (isZh ? '打开应用 ↗' : 'Open App ↗')
      : (isZh ? '打开本地应用' : 'Open Locally');
    footerActions.push(`<button type="button" class="aipp-btn aipp-btn--primary aipp-scard__act-btn" data-scard-action="open-my-app">${esc(ctaLabel)}</button>`);
  }
  if (interactive) {
    actions.slice(0, 3).forEach((act, idx) => {
      if (!act || !act.label) return;
      if (act.kind === 'tool' && act.tool) {
        footerActions.push(`<button type="button" class="aipp-btn aipp-btn--primary aipp-scard__act-btn" data-scard-tool-idx="${idx}">${esc(act.label)}</button>`);
      } else if (act.kind === 'url' && /^https?:\/\//i.test(String(act.url || ''))) {
        footerActions.push(`<a class="aipp-btn aipp-btn--secondary aipp-scard__act-btn" href="${esc(act.url)}" target="_blank" rel="noopener noreferrer">${esc(act.label)} ↗</a>`);
      }
    });
  }
  if (interactive && hasFull && !compact && !isMyApp && String(c.body_preview || '').trim()) {
    footerActions.push(`<button type="button" class="aipp-btn aipp-btn--secondary aipp-scard__act-btn" data-scard-action="preview">${esc(viewLabel)}</button>`);
  }
  if (interactive && safeUrl && !isMyApp && !actions.some((a) => a?.kind === 'url')) {
    footerActions.push(`<a class="aipp-btn aipp-btn--secondary aipp-scard__act-btn" href="${esc(safeUrl)}" target="_blank" rel="noopener noreferrer">${esc(openLabel)} ↗</a>`);
  }
  if (interactive && !compact) {
    footerActions.push(`<button type="button" class="aipp-btn aipp-btn--secondary aipp-scard__act-btn" data-scard-action="reshare">↗ ${esc(shareLabel)}</button>`);
  }

  const headRightHtml = headTrailingHtml && channelsHtml
    ? `<div class="aipp-scard__head-right">${channelsHtml}${headTrailingHtml}</div>`
    : (headTrailingHtml || channelsHtml);

  return `<article class="aipp-scard aipp-scard--${esc(accent)}${compact ? ' aipp-scard--compact' : ''}${isMyApp && interactive && !compact ? ' is-clickable' : ''}" data-once-card data-once-card-kind="${esc(effectiveKind)}">
    <div class="aipp-scard__head">
      <span class="aipp-scard__kind"><span aria-hidden="true">${esc(appIcon)}</span><span>${esc(badgeText)}</span></span>
      ${headRightHtml}
    </div>
    <h4 class="aipp-scard__title">${esc(c.title || 'Once Card')}</h4>
    ${c.subtitle ? `<div class="aipp-scard__subtitle">${esc(c.subtitle)}</div>` : ''}
    ${thumbUrl ? `<div class="aipp-scard__thumb"><img src="${esc(thumbUrl)}" alt="${esc(c.title || 'Preview')}" /></div>` : ''}
    ${metaHtml}
    ${summary ? `<div class="aipp-scard__summary">${esc(summary)}</div>` : ''}
    ${attHtml}
    <div class="aipp-scard__status" data-scard-status style="display:none;margin-top:6px;font-size:12px"></div>
    ${footerActions.length ? `<div class="aipp-scard__foot">${footerActions.join('')}</div>` : ''}
  </article>`;
}

function shortenUrlLabel(rawUrl) {
  try {
    const parsed = new URL(rawUrl);
    const host = parsed.hostname.replace(/^www\./i, '');
    const path = parsed.pathname && parsed.pathname !== '/' ? parsed.pathname : '';
    const combined = host + path;
    if (combined.length <= 44) return combined;
    return `${host}/…`;
  } catch (_) {
    return rawUrl.length <= 44 ? rawUrl : `${rawUrl.slice(0, 41)}…`;
  }
}

function linkifyEscapedText(raw) {
  // Replace angle-bracketed <https://...> or bare https://... URLs with compact clickable links.
  const pattern = /<(https?:\/\/[^\s<>]+)>|(https?:\/\/[^\s<>]+)/gi;
  let out = '';
  let lastIndex = 0;
  let match;
  while ((match = pattern.exec(raw)) !== null) {
    out += esc(raw.slice(lastIndex, match.index));
    const url = (match[1] || match[2] || '').replace(/[.,;:!?)}\]]+$/, '');
    const trailing = (match[1] ? '' : (match[2] || '').slice(url.length));
    if (/^https?:\/\//i.test(url)) {
      out += `<a class="aipp-scard__link" href="${esc(url)}" target="_blank" rel="noopener noreferrer" title="${esc(url)}">${esc(shortenUrlLabel(url))} ↗</a>${esc(trailing)}`;
    } else {
      out += esc(match[0]);
    }
    lastIndex = pattern.lastIndex;
  }
  out += esc(raw.slice(lastIndex));
  return out;
}

function formatCardBodyHtml(rawText) {
  const normalized = String(rawText || '')
    .replace(/\r\n?/g, '\n')
    .split('\n')
    .map((line) => line.replace(/[ \t]+$/g, ''))
    .join('\n')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
  if (!normalized) return '';
  const blocks = normalized.split(/\n{2,}/);
  return blocks.map((block) => {
    const lines = block.split('\n').map((l) => l.trim()).filter(Boolean);
    if (!lines.length) return '';
    // Pattern: short CTA label followed immediately by <https://...> or https://...
    if (lines.length === 2 && lines[0].length <= 64 && !/https?:\/\//i.test(lines[0])) {
      const urlMatch = lines[1].match(/^<?(https?:\/\/[^\s<>]+)>?$/i);
      if (urlMatch) {
        const href = urlMatch[1];
        return `<p class="aipp-scard__p"><a class="aipp-scard__cta-link" href="${esc(href)}" target="_blank" rel="noopener noreferrer" title="${esc(href)}">${esc(lines[0])} ↗</a></p>`;
      }
    }
    const htmlLines = lines.map((line) => linkifyEscapedText(line));
    return `<p class="aipp-scard__p">${htmlLines.join('<br>')}</p>`;
  }).filter(Boolean).join('');
}

export function openOnceCardPreviewModal(card, { lang = 'en' } = {}) {
  if (typeof document === 'undefined') return;
  const c = card && typeof card === 'object' ? card : {};
  const isZh = String(lang || 'en').toLowerCase().startsWith('zh');
  const existing = document.getElementById('aipp-scard-preview-overlay');
  if (existing) existing.remove();

  const overlay = document.createElement('div');
  overlay.id = 'aipp-scard-preview-overlay';
  overlay.className = 'aipp-share-overlay';
  const kind = String(c.kind || 'notice').toLowerCase();
  const metaRows = kind === 'chat_bundle' ? [] : (Array.isArray(c.meta) ? c.meta : []);
  const bodyText = String(c.body_preview || c.summary || '').trim();
  const atts = Array.isArray(c.attachments) ? c.attachments : [];
  const subtitle = String(c.subtitle || '').trim();
  const subtitleRedundant = kind === 'chat_bundle' || (subtitle && metaRows.some((m) => {
    const val = String(m?.value || '').trim();
    return val && subtitle.toLowerCase().includes(val.toLowerCase());
  }));

  let bodyHtml = '';
  if (kind === 'chat_bundle') {
    const entries = parseChatBundleEntries(c);
    bodyHtml = entries.length
      ? `<div class="aipp-scard__chat-list">${entries.map((entry) => (
        `<div class="aipp-scard__chat-entry">
          ${entry.who ? `<div class="aipp-scard__chat-who">${esc(entry.who)}</div>` : ''}
          <div class="aipp-scard__chat-msg">${formatCardBodyHtml(entry.content) || esc(entry.content)}</div>
        </div>`
      )).join('')}</div>`
      : `<p class="aipp-scard__p aipp-scard__p--empty">${esc(isZh ? '(无聊天内容)' : '(No messages)')}</p>`;
  } else {
    bodyHtml = formatCardBodyHtml(bodyText)
      || `<p class="aipp-scard__p aipp-scard__p--empty">${esc(isZh ? '(无正文内容)' : '(No body content)')}</p>`;
  }

  const closeLabel = isZh ? '关闭' : 'Close';
  overlay.innerHTML = `<div class="aipp-share-dialog" role="dialog" aria-modal="true">
    <div class="aipp-share-head">
      <h3>${esc(c.title || (kind === 'chat_bundle' ? (isZh ? '聊天记录' : 'Chat History') : 'Once Card'))}</h3>
      <button type="button" class="aipp-overlay-close aipp-overlay-close--inline" data-scard-close title="${esc(closeLabel)}" aria-label="${esc(closeLabel)}">×</button>
    </div>
    <div class="aipp-share-body">
      ${subtitle && !subtitleRedundant ? `<div class="aipp-scard__subtitle" style="margin-bottom:8px">${esc(subtitle)}</div>` : ''}
      ${metaRows.length ? `<div class="aipp-scard__meta" style="margin-bottom:12px">${metaRows.map((m) => (
        `<div class="aipp-scard__meta-row"><span class="aipp-scard__meta-label">${esc(m.label)}</span><span class="aipp-scard__meta-val">${esc(m.value)}</span></div>`
      )).join('')}</div>` : ''}
      <div class="aipp-scard__full-body">${bodyHtml}</div>
      ${atts.length ? `<div class="aipp-scard__atts" style="margin-top:12px">${atts.map((a) => (
        `<span class="aipp-scard__att-chip">📎 ${esc(a.filename || 'file')}${formatSize(a.size) ? ` (${esc(formatSize(a.size))})` : ''}</span>`
      )).join('')}</div>` : ''}
    </div>
  </div>`;

  const onKeyDown = (ev) => {
    if (ev.key === 'Escape') close();
  };
  const close = () => {
    document.removeEventListener('keydown', onKeyDown);
    overlay.remove();
  };
  overlay.addEventListener('click', (ev) => {
    if (ev.target === overlay || ev.target.closest('[data-scard-close]')) close();
  });
  document.addEventListener('keydown', onKeyDown);
  document.body.appendChild(overlay);
}

function cleanCardForReshare(card) {
  if (!card || typeof card !== 'object') return card;
  const copy = { ...card };
  delete copy.delivery_channels;
  return copy;
}

export function bindOnceCardInteractions(containerEl, card, opts = {}) {
  if (!containerEl) return;
  const hostApi = opts.hostApi || null;
  const actions = Array.isArray(card?.actions) ? card.actions : [];

  containerEl.querySelectorAll('[data-scard-action="preview"]').forEach((btn) => {
    btn.addEventListener('click', (ev) => {
      ev.preventDefault();
      ev.stopPropagation();
      openOnceCardPreviewModal(card, opts);
    });
  });

  containerEl.querySelectorAll('[data-once-card-kind="chat_bundle"].is-clickable').forEach((cardEl) => {
    cardEl.addEventListener('click', (ev) => {
      if (ev.target?.closest?.('a, button')) return;
      ev.preventDefault();
      openOnceCardPreviewModal(card, opts);
    });
  });

  const openSharedMyApp = async (triggerBtn) => {
    const isZh = String(opts.lang || 'en').toLowerCase().startsWith('zh');
    const statusEl = containerEl.querySelector('[data-scard-status]');
    const showStatus = (msg, isErr = false) => {
      if (!statusEl) return;
      statusEl.textContent = msg;
      statusEl.style.display = msg ? '' : 'none';
      statusEl.style.color = isErr ? '#f87171' : '#2dd4bf';
    };
    const fields = card?.fields && typeof card.fields === 'object' ? card.fields : {};
    const mode = String(fields.mode || (fields.visibility === 'public' ? 'public' : 'private_copy')).toLowerCase();
    const shareId = String(fields.share_id || '').trim();
    const directUrl = String(fields.public_url || card?.source?.url || '').trim();

    if (mode === 'public' && /^https?:\/\//i.test(directUrl)) {
      window.open(directUrl, '_blank', 'noopener,noreferrer');
      return;
    }

    const proxy = typeof hostApi?.proxyTool === 'function'
      ? hostApi.proxyTool.bind(hostApi)
      : (typeof hostApi?.callTool === 'function' ? hostApi.callTool.bind(hostApi) : null);

    const origText = triggerBtn?.textContent || '';
    if (triggerBtn) {
      triggerBtn.disabled = true;
      triggerBtn.classList.add('aipp-btn--busy');
    }
    try {
      let accepted = null;
      if (shareId && proxy) {
        const res = await proxy('builder_one_app_accept_share', { share_id: shareId }, {
          busy: false,
          bindSessionResource: false,
          handleEffect: false,
        });
        accepted = res?.result && typeof res.result === 'object' ? res.result : res;
      } else if (fields.my_app_id && proxy) {
        const res = await proxy('builder_one_app_get', { id: String(fields.my_app_id) }, {
          busy: false,
          bindSessionResource: false,
          handleEffect: false,
        });
        accepted = res?.result && typeof res.result === 'object' ? res.result : res;
      }

      if (accepted?.ok === false) {
        showStatus(accepted.error || (isZh ? '打开应用失败' : 'Failed to open app'), true);
        return;
      }

      if (accepted?.mode === 'public' && /^https?:\/\//i.test(String(accepted.public_url || ''))) {
        window.open(String(accepted.public_url), '_blank', 'noopener,noreferrer');
        return;
      }

      const app = accepted?.app;
      if (!app || !app.id) {
        showStatus(isZh ? '应用已保存到「我的应用」' : 'Saved to My Apps', false);
        return;
      }

      const hasDesktopMyApp = typeof window !== 'undefined'
        && window.once && window.once.myApp && typeof window.once.myApp.launch === 'function';
      if (hasDesktopMyApp) {
        const launched = await window.once.myApp.launch({
          appId: String(app.id),
          name: String(app.name || app.id),
          files: app.files || {},
          schemaSql: String(app.schema_sql || app.files?.['schema.sql'] || ''),
        });
        if (launched?.ok) {
          showStatus(isZh
            ? `已在本地启动 (${launched.url || '127.0.0.1'})`
            : `Launched locally at ${launched.url || '127.0.0.1'}`, false);
        } else {
          showStatus(launched?.error || (isZh ? '本地启动失败' : 'Local launch failed'), true);
        }
      } else {
        showStatus(isZh
          ? '已复制到你的「我的应用」— 请在 Once 桌面端 (Mac/Win) 打开运行'
          : 'Copied to your My Apps — open Once PC (Mac/Win) to launch locally at 127.0.0.1', false);
      }
    } catch (err) {
      showStatus(err?.message || String(err), true);
    } finally {
      if (triggerBtn) {
        triggerBtn.disabled = false;
        triggerBtn.classList.remove('aipp-btn--busy');
        triggerBtn.textContent = origText;
      }
    }
  };

  containerEl.querySelectorAll('[data-scard-action="open-my-app"]').forEach((btn) => {
    btn.addEventListener('click', (ev) => {
      ev.preventDefault();
      ev.stopPropagation();
      void openSharedMyApp(btn);
    });
  });

  containerEl.querySelectorAll('[data-once-card-kind="my_app"].is-clickable').forEach((cardEl) => {
    cardEl.addEventListener('click', (ev) => {
      if (ev.target?.closest?.('a, button')) return;
      ev.preventDefault();
      const btn = cardEl.querySelector('[data-scard-action="open-my-app"]');
      void openSharedMyApp(btn);
    });
  });

  containerEl.querySelectorAll('[data-scard-action="reshare"]').forEach((btn) => {
    if (typeof hostApi?.openShareCardModal !== 'function') {
      btn.remove();
      return;
    }
    btn.addEventListener('click', (ev) => {
      ev.preventDefault();
      ev.stopPropagation();
      const reshareCard = cleanCardForReshare(card);
      const reshareOpts = { lang: opts.lang };
      if (reshareCard?.fields?.anna_graph) reshareOpts.annaGraph = reshareCard.fields.anna_graph;
      if (reshareCard?.fields?.sting_card) reshareOpts.stingCard = reshareCard.fields.sting_card;
      void hostApi.openShareCardModal(reshareCard, reshareOpts);
    });
  });

  containerEl.querySelectorAll('[data-scard-tool-idx]').forEach((btn) => {
    btn.addEventListener('click', async (ev) => {
      ev.preventDefault();
      ev.stopPropagation();
      const idx = Number.parseInt(btn.getAttribute('data-scard-tool-idx') || '', 10);
      const act = actions[idx];
      if (!act?.tool) return;
      const proxy = typeof hostApi?.proxyTool === 'function' ? hostApi.proxyTool.bind(hostApi) : null;
      const showPop = typeof hostApi?.showPopWidget === 'function' ? hostApi.showPopWidget.bind(hostApi) : null;
      if (!proxy) {
        if (card?.source?.url && /^https?:\/\//i.test(card.source.url)) {
          window.open(card.source.url, '_blank', 'noopener,noreferrer');
        }
        return;
      }
      const origText = btn.textContent;
      btn.disabled = true;
      btn.classList.add('aipp-btn--busy');
      try {
        const res = await proxy(act.tool, act.args || {}, {
          busy: false,
          bindSessionResource: false,
          handleEffect: true,
        });
        const raw = res?.result && typeof res.result === 'object' ? res.result : res;
        if (raw?.pop_widget && showPop) {
          await showPop(raw.pop_widget);
        }
      } catch (err) {
        console.warn('[once-card] tool action failed', act.tool, err);
        if (card?.source?.url && /^https?:\/\//i.test(card.source.url)) {
          window.open(card.source.url, '_blank', 'noopener,noreferrer');
        }
      } finally {
        btn.disabled = false;
        btn.classList.remove('aipp-btn--busy');
        btn.textContent = origText;
      }
    });
  });
}

export function mountOnceCard(containerEl, card, opts = {}) {
  if (!containerEl) return;
  containerEl.innerHTML = renderOnceCardHtml(card, opts);
  bindOnceCardInteractions(containerEl, card, opts);
}

/** Standard Once system widget entry point (`widget_type: "once-card"`). */
export function mount(targetEl, hostApi = {}, data = {}) {
  if (!targetEl) return;
  const lang = hostApi?.getLanguage?.() || hostApi?.language || data?.lang || 'en';
  const card = data?.schema === 'once.card/v1' ? data : (data?.data || data);
  mountOnceCard(targetEl, card, { lang, compact: false, interactive: true, hostApi });
}

export function unmount(targetEl) {
  if (targetEl) targetEl.innerHTML = '';
}
