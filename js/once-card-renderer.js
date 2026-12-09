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

export function renderOnceCardHtml(card, { lang = 'en', compact = false, interactive = true } = {}) {
  const c = card && typeof card === 'object' ? card : {};
  const isZh = String(lang || 'en').toLowerCase().startsWith('zh');
  const kind = String(c.kind || 'notice').toLowerCase();
  const km = KIND_META[kind] || KIND_META.notice;
  const kindText = isZh ? km.zh : km.en;
  const providerName = String(c.source?.provider_name || '').trim();
  const badgeText = providerName && providerName.toLowerCase() !== kindText.toLowerCase()
    ? `${kindText} · ${providerName}`
    : kindText;
  const accent = String(c.accent || 'accent').toLowerCase();

  const metaRows = Array.isArray(c.meta) ? c.meta.slice(0, compact ? 3 : 6) : [];
  const atts = Array.isArray(c.attachments) ? c.attachments.slice(0, 6) : [];
  const channels = Array.isArray(c.delivery_channels) ? c.delivery_channels : [];
  const summary = String(c.summary || '').trim();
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
  if (interactive && hasFull && !compact && String(c.body_preview || '').trim()) {
    footerActions.push(`<button type="button" class="aipp-btn aipp-btn--secondary aipp-scard__act-btn" data-scard-action="preview">${esc(viewLabel)}</button>`);
  }
  if (interactive && safeUrl && !actions.some((a) => a?.kind === 'url')) {
    footerActions.push(`<a class="aipp-btn aipp-btn--secondary aipp-scard__act-btn" href="${esc(safeUrl)}" target="_blank" rel="noopener noreferrer">${esc(openLabel)} ↗</a>`);
  }
  if (interactive && !compact) {
    footerActions.push(`<button type="button" class="aipp-btn aipp-btn--secondary aipp-scard__act-btn" data-scard-action="reshare">↗ ${esc(shareLabel)}</button>`);
  }

  return `<article class="aipp-scard aipp-scard--${esc(accent)}${compact ? ' aipp-scard--compact' : ''}" data-once-card>
    <div class="aipp-scard__head">
      <span class="aipp-scard__kind"><span aria-hidden="true">${km.icon}</span><span>${esc(badgeText)}</span></span>
      ${channelsHtml}
    </div>
    <h4 class="aipp-scard__title">${esc(c.title || 'Once Card')}</h4>
    ${c.subtitle ? `<div class="aipp-scard__subtitle">${esc(c.subtitle)}</div>` : ''}
    ${metaHtml}
    ${summary ? `<div class="aipp-scard__summary">${esc(summary)}</div>` : ''}
    ${attHtml}
    ${footerActions.length ? `<div class="aipp-scard__foot">${footerActions.join('')}</div>` : ''}
  </article>`;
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
  const metaRows = Array.isArray(c.meta) ? c.meta : [];
  const bodyText = String(c.body_preview || c.summary || '').trim();
  const atts = Array.isArray(c.attachments) ? c.attachments : [];

  overlay.innerHTML = `<div class="aipp-share-dialog" role="dialog" aria-modal="true">
    <div class="aipp-share-head">
      <h3>${esc(c.title || 'Once Card')}</h3>
      <button type="button" class="aipp-btn aipp-btn--secondary" data-scard-close>${esc(isZh ? '关闭' : 'Close')}</button>
    </div>
    <div class="aipp-share-body">
      ${c.subtitle ? `<div class="aipp-scard__subtitle" style="margin-bottom:8px">${esc(c.subtitle)}</div>` : ''}
      ${metaRows.length ? `<div class="aipp-scard__meta" style="margin-bottom:12px">${metaRows.map((m) => (
        `<div class="aipp-scard__meta-row"><span class="aipp-scard__meta-label">${esc(m.label)}</span><span class="aipp-scard__meta-val">${esc(m.value)}</span></div>`
      )).join('')}</div>` : ''}
      <div class="aipp-scard__full-body">${esc(bodyText || (isZh ? '(无正文内容)' : '(No body content)'))}</div>
      ${atts.length ? `<div class="aipp-scard__atts" style="margin-top:12px">${atts.map((a) => (
        `<span class="aipp-scard__att-chip">📎 ${esc(a.filename || 'file')}${formatSize(a.size) ? ` (${esc(formatSize(a.size))})` : ''}</span>`
      )).join('')}</div>` : ''}
    </div>
  </div>`;

  const close = () => overlay.remove();
  overlay.addEventListener('click', (ev) => {
    if (ev.target === overlay || ev.target.closest('[data-scard-close]')) close();
  });
  document.body.appendChild(overlay);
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

  containerEl.querySelectorAll('[data-scard-action="reshare"]').forEach((btn) => {
    if (typeof hostApi?.openShareCardModal !== 'function') {
      btn.remove();
      return;
    }
    btn.addEventListener('click', (ev) => {
      ev.preventDefault();
      ev.stopPropagation();
      void hostApi.openShareCardModal(card, { lang: opts.lang });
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
