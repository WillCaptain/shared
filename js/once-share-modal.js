/**
 * Shared Universal Share Modal (`once.card/v1` + individual message forwarding + WeChat-style chat history).
 *
 * Lets any AIPP or Host surface (Email, Sting, Anna, Note-One, Together, AI Chat) share:
 *   - A single card (`deliveryMode: 'card'`), including native Anna preview cards (never double-wrapped)
 *   - One or more messages/cards sent one by one (`deliveryMode: 'individual'`)
 *   - Combined messages as a WeChat-style Chat History box (`deliveryMode: 'combined'`)
 *
 * Always renders: Preview (card / messages) + Optional Message + Contacts & Groups
 * (Myself + Together Contacts with live S ∩ R external IM channel pills + Together Groups).
 */

import {
  renderOnceCardHtml,
  channelLabel,
  formatCardAsShareText,
} from './once-card-renderer.js?v=20261215-my-app-share';

function esc(s) {
  return String(s ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

const COPY = {
  en: {
    titleCard: 'Share',
    titleSingleMsg: 'Share Message',
    titleIndividual: 'Share One by One ({n})',
    titleCombined: 'Share Chat History',
    cancel: 'Cancel',
    close: 'Done',
    retry: 'Retry',
    notePh: 'Leave a message (optional)...',
    searchPh: 'Search contacts or groups...',
    myself: 'Myself',
    myselfHint: 'Personal Together chat & bound IMs',
    contacts: 'Contacts',
    groups: 'Groups',
    loading: 'Loading contacts & groups...',
    loadFailed: 'Could not load contacts. Check connection and retry.',
    emptyContacts: 'No matching contacts',
    emptyGroups: 'No matching groups',
    shareBtn: 'Send',
    sharing: 'Sending...',
    selectAtLeastOne: 'Select at least one contact or group.',
    selectedCount: '{n} selected',
    skippedSender: 'Skipped: you have not connected {ch}',
    skippedRecipient: 'Skipped: recipient has not bound {ch}',
    wechatCopyHint: 'WeChat: copy text to paste in WeChat',
    copyCard: 'Copy for WeChat',
    copied: 'Copied!',
    deliveredTitle: 'Delivery Report',
    togetherOnly: 'Together only',
    individualSingleHint: 'Will be sent as a message',
    individualMultiHint: 'Will be sent one by one ({n} messages)',
    kindAnna: 'Anna Preview Card',
    kindCard: 'Card',
    shareModeLegend: 'Permission mode',
    modeEdit: 'Edit',
    modePresent: 'Present',
    modeRuntime: 'Runtime',
    modeEditHint: 'Full access: view, present, and edit',
    modePresentHint: 'Preview & fullscreen presentation (read-only)',
    modeRuntimeHint: 'Live interactive runtime widget with fullscreen',
  },
  zh: {
    titleCard: '分享',
    titleSingleMsg: '转发消息',
    titleIndividual: '逐条转发（{n} 条）',
    titleCombined: '合并转发聊天记录',
    cancel: '取消',
    close: '完成',
    retry: '重试',
    notePh: '给对方留言（可选）...',
    searchPh: '搜索联系人或群组...',
    myself: '我自己',
    myselfHint: 'Together 个人对话及已绑定的外部 IM',
    contacts: '联系人',
    groups: '群组',
    loading: '正在加载联系人与群组...',
    loadFailed: '联系人加载失败，请检查网络后重试。',
    emptyContacts: '没有匹配的联系人',
    emptyGroups: '没有匹配的群组',
    shareBtn: '发送',
    sharing: '正在发送...',
    selectAtLeastOne: '请至少选择一个联系人或群组。',
    selectedCount: '已选 {n} 个',
    skippedSender: '已跳过：你尚未连接 {ch}',
    skippedRecipient: '已跳过：对方尚未绑定 {ch}',
    wechatCopyHint: '微信：复制内容后粘贴到微信发送',
    copyCard: '复制发送到微信',
    copied: '已复制！',
    deliveredTitle: '发送结果',
    togetherOnly: '仅 Together',
    individualSingleHint: '将作为普通消息发送',
    individualMultiHint: '将逐条发送（共 {n} 条）',
    kindAnna: 'Anna 预览卡片',
    kindCard: '卡片',
    shareModeLegend: '分享模式',
    modeEdit: '编辑',
    modePresent: '演示',
    modeRuntime: '运行',
    modeEditHint: '完整权限：可浏览、演示并编辑',
    modePresentHint: '仅预览与全屏演示（不可编辑）',
    modeRuntimeHint: '作为实时交互运行组件展示（支持全屏）',
  },
};

function makeT(lang) {
  const isZh = String(lang || 'en').toLowerCase().startsWith('zh');
  const d = isZh ? COPY.zh : COPY.en;
  return (k, vars) => {
    let s = d[k] || COPY.en[k] || k;
    if (vars) {
      for (const [vk, vv] of Object.entries(vars)) {
        s = s.replace(new RegExp(`\\{${vk}\\}`, 'g'), String(vv));
      }
    }
    return s;
  };
}

async function apiJson(url, opts = {}, retries = 0) {
  let lastErr = null;
  for (let attempt = 0; attempt <= retries; attempt++) {
    try {
      const res = await fetch(url, {
        credentials: 'include',
        headers: { 'Content-Type': 'application/json', ...(opts.headers || {}) },
        ...opts,
      });
      const body = await res.json().catch(() => ({}));
      if (res.ok) return body;
      const err = new Error(body.error || body.message || `HTTP ${res.status}`);
      if (![502, 503, 504].includes(res.status) || attempt === retries) {
        throw err;
      }
      lastErr = err;
    } catch (err) {
      if (attempt === retries) throw err;
      lastErr = err;
    }
    await new Promise((r) => setTimeout(r, 350 * (attempt + 1)));
  }
  throw lastErr || new Error('Request failed');
}

function formatIndividualItemsAsText(items, comment = '') {
  const lines = [];
  for (const item of items) {
    if (!item || typeof item !== 'object') continue;
    if (item.kind === 'text') {
      const txt = String(item.text || '').trim();
      if (txt) lines.push(txt);
    } else if (item.card) {
      lines.push(formatCardAsShareText(item.card, ''));
    } else if (item.anna_graph?.title) {
      lines.push(`[Anna] ${item.anna_graph.title}`);
    }
  }
  if (comment && String(comment).trim()) {
    if (lines.length) lines.push('');
    lines.push(String(comment).trim());
  }
  return lines.join('\n\n').trim();
}

function renderIndividualPreviewHtml(items, T) {
  const count = items.length;
  const shown = items.slice(0, 4);
  const rowsHtml = shown.map((item) => {
    if (item.kind === 'anna_graph') {
      const title = String(item.anna_graph?.title || item.card?.title || 'Anna').trim();
      return `<div class="aipp-share-items-row"><span class="aipp-share-items-badge">🎨 ${esc(T('kindAnna'))}</span><span class="aipp-share-items-text">${esc(title)}</span></div>`;
    }
    if (item.kind === 'once_card' && item.card) {
      const title = String(item.card.title || T('kindCard')).trim();
      return `<div class="aipp-share-items-row"><span class="aipp-share-items-badge">✦ ${esc(T('kindCard'))}</span><span class="aipp-share-items-text">${esc(title)}</span></div>`;
    }
    const raw = String(item.text || '').replace(/\s+/g, ' ').trim();
    const snippet = raw.length > 140 ? `${raw.slice(0, 139)}…` : raw;
    const prefix = count > 1 && item.sender ? `${item.sender}: ` : '';
    return `<div class="aipp-share-items-row"><span class="aipp-share-items-text">${esc(prefix + snippet)}</span></div>`;
  }).join('');
  const more = count > shown.length ? `<div class="aipp-share-items-more">+${count - shown.length}…</div>` : '';
  const hint = count === 1 ? T('individualSingleHint') : T('individualMultiHint', { n: count });
  return `<div class="aipp-share-items-preview">
    <div class="aipp-share-items-list">${rowsHtml}${more}</div>
    <div class="aipp-share-items-hint">${esc(hint)}</div>
  </div>`;
}

const ANNA_ACTION_KINDS = new Set(['poll', 'jielong', 'relay', 'form', 'quiz']);

function normalizeAnnaMode(raw) {
  const clean = String(raw || '').trim().toLowerCase();
  return clean === 'edit' || clean === 'present' || clean === 'runtime' ? clean : '';
}

export async function openOnceShareModal(card, hostApi, opts = {}) {
  if (typeof document === 'undefined') return;
  const rawItems = Array.isArray(opts.items) ? opts.items.filter(Boolean) : [];
  const deliveryMode = String(opts.deliveryMode || (rawItems.length && !card ? 'individual' : 'card')).trim().toLowerCase();
  if (!card && !rawItems.length) return;

  const lang = opts.lang || hostApi?.getLanguage?.() || 'en';
  const T = makeT(lang);
  const resolveUrl = typeof opts.resolveUrl === 'function'
    ? opts.resolveUrl
    : (p) => String(p || '').replace(/^\/+/, '');

  const annaGraph = opts.annaGraph || card?.fields?.anna_graph || null;
  const stingCard = opts.stingCard || card?.fields?.sting_card || null;

  const rawAnnaInteraction = String(annaGraph?.interaction || '').trim().toLowerCase();
  const annaShapeKind = String(annaGraph?.shape_kind || annaGraph?.shapeKind || '').trim().toLowerCase();
  const annaFormPres = String(annaGraph?.form_presentation || annaGraph?.formPresentation || '').trim().toLowerCase();
  const isAnnaActionOrEditWidget = rawAnnaInteraction === 'edit_widget'
    || ANNA_ACTION_KINDS.has(annaShapeKind)
    || ANNA_ACTION_KINDS.has(annaFormPres);
  const annaModeApplicable = Boolean(
    deliveryMode === 'card' && annaGraph && annaGraph.graph_id && !isAnnaActionOrEditWidget,
  );
  const sourceAnnaMode = annaModeApplicable
    ? (normalizeAnnaMode(opts.sourceAccessMode || annaGraph?.source_access_mode || annaGraph?.access_mode) || 'edit')
    : '';
  const allowAnnaModeSelect = annaModeApplicable
    && opts.allowModeSelect !== false
    && sourceAnnaMode === 'edit';
  const initialAnnaMode = annaModeApplicable
    ? (allowAnnaModeSelect ? 'present' : sourceAnnaMode)
    : '';

  const existing = document.getElementById('aipp-once-share-overlay');
  if (existing) existing.remove();

  const overlay = document.createElement('div');
  overlay.id = 'aipp-once-share-overlay';
  overlay.className = 'aipp-share-overlay';
  document.body.appendChild(overlay);

  const state = {
    loading: true,
    sending: false,
    error: '',
    directoryError: false,
    search: '',
    comment: '',
    annaMode: initialAnnaMode,
    selfUser: null,
    contacts: [],
    groups: [],
    selectedContacts: new Set(),
    selectedGroups: new Set(),
    // userId -> { deliverable: string[], skipped_sender: string[], skipped_recipient: string[], wechat_assist: boolean }
    previewByUser: {},
    // userId -> Set<string> of unchecked channels (user overrode)
    disabledChannelsByUser: {},
    senderChannels: [],
    receipt: null,
  };

  const onKeyDown = (ev) => {
    if (ev.key === 'Escape' && !state.sending) {
      ev.preventDefault();
      ev.stopPropagation();
      close();
    }
  };
  document.addEventListener('keydown', onKeyDown, true);

  function close() {
    document.removeEventListener('keydown', onKeyDown, true);
    overlay.remove();
  }

  function dialogTitle() {
    if (deliveryMode === 'individual') {
      return rawItems.length <= 1 ? T('titleSingleMsg') : T('titleIndividual', { n: rawItems.length });
    }
    if (deliveryMode === 'combined') {
      return T('titleCombined');
    }
    return T('titleCard');
  }

  async function refreshPreview() {
    const userIds = Array.from(state.selectedContacts).filter((uid) => {
      if (state.selfUser?.user_id === uid) return true;
      const c = state.contacts.find((x) => x.user_id === uid);
      return c && !c.conversationOnly;
    });
    if (!userIds.length) {
      state.previewByUser = {};
      render();
      return;
    }
    try {
      const resp = await apiJson(resolveUrl('/api/capabilities/slots/share-preview'), {
        method: 'POST',
        body: JSON.stringify({ contact_user_ids: userIds }),
      });
      state.senderChannels = Array.isArray(resp.sender_channels) ? resp.sender_channels : [];
      state.previewByUser = resp.recipients && typeof resp.recipients === 'object' ? resp.recipients : {};
    } catch (_) {
      // Non-fatal: Together delivery still works
    }
    render();
  }

  async function loadDirectory() {
    state.loading = true;
    state.directoryError = false;
    state.error = '';
    render();
    try {
      const [meRes, contactsRes, convRes] = await Promise.allSettled([
        apiJson(resolveUrl('/api/auth/me'), {}, 1),
        apiJson(resolveUrl('/api/proxy/app/chat-one/api/collaboration/contacts'), {}, 1),
        apiJson(resolveUrl('/api/proxy/app/chat-one/api/collaboration/conversations'), {}, 1),
      ]);

      if (meRes.status === 'fulfilled') {
        const u = meRes.value?.user || meRes.value || {};
        const uid = String(u.id || u.user_id || '').trim();
        if (uid) {
          state.selfUser = {
            user_id: uid,
            display_name: String(u.display_name || u.name || u.username || T('myself')).trim(),
            isSelf: true,
          };
        }
      }

      const contactById = new Map();
      const addContact = (uid, name, extra = {}) => {
        const cleanId = String(uid || '').trim();
        if (!cleanId || cleanId === state.selfUser?.user_id) return;
        if (!contactById.has(cleanId)) {
          contactById.set(cleanId, {
            user_id: cleanId,
            display_name: String(name || cleanId).trim() || cleanId,
            isSelf: false,
            ...extra,
          });
        }
      };

      if (contactsRes.status === 'fulfilled') {
        const raw = Array.isArray(contactsRes.value?.contacts) ? contactsRes.value.contacts : [];
        for (const c of raw) {
          addContact(
            c.peer_id || c.user_id || c.id,
            c.peer_name || c.display_name || c.name || c.peer_id || c.id,
          );
        }
      } else if (typeof opts.listContacts === 'function' || typeof hostApi?.listShareContacts === 'function') {
        try {
          const fallback = await (opts.listContacts || hostApi.listShareContacts)();
          for (const c of (Array.isArray(fallback) ? fallback : [])) {
            addContact(c.user_id || c.id || c.peer_id, c.display_name || c.name || c.peer_name);
          }
        } catch (_) { /* handled below */ }
      }

      if (convRes.status === 'fulfilled') {
        const raw = Array.isArray(convRes.value?.conversations) ? convRes.value.conversations : [];
        // Fallback: also include any 1:1 direct conversation peer missing from contacts list.
        for (const cv of raw) {
          if (!cv || cv.archived || cv.is_self) continue;
          const kind = String(cv.kind || '').toLowerCase();
          if (kind === 'chat_one_topic') continue;
          const isGroup = kind === 'group' || Boolean(cv.is_group)
            || cv.direct_pair === false
            || (Array.isArray(cv.members) && cv.members.length > 2);
          if (!isGroup && cv.peer_id && !contactById.has(String(cv.peer_id).trim())) {
            addContact(cv.peer_id, cv.peer_name || cv.display_name || cv.peer_id, {
              conversation_id: String(cv.id || cv.conversation_id || '').trim(),
              conversationOnly: true,
            });
          }
        }
        state.groups = raw
          .filter((cv) => {
            if (!cv || cv.archived || cv.is_self) return false;
            const kind = String(cv.kind || '').toLowerCase();
            if (kind === 'chat_one_topic') return false;
            if (kind === 'group' || Boolean(cv.is_group)) return true;
            if (cv.direct_pair === false) return true;
            return Array.isArray(cv.members) && cv.members.length > 2;
          })
          .map((cv) => ({
            conversation_id: String(cv.id || cv.conversation_id || '').trim(),
            name: String(cv.display_name || cv.title || cv.name || 'Group').trim(),
            member_count: Number(cv.member_count || (Array.isArray(cv.members) ? cv.members.length : 0)),
          }))
          .filter((g) => g.conversation_id);
      }

      state.contacts = Array.from(contactById.values());
      if (contactsRes.status === 'rejected' && convRes.status === 'rejected' && !state.contacts.length && !state.selfUser) {
        state.directoryError = true;
      }
    } catch (err) {
      state.error = err?.message || String(err);
      state.directoryError = !state.contacts.length && !state.groups.length;
    } finally {
      state.loading = false;
      render();
    }
  }

  function renderChannelPills(userId) {
    const info = state.previewByUser[userId];
    const disabledSet = state.disabledChannelsByUser[userId] || new Set();
    const pills = [`<span class="aipp-share-ch-pill is-on">✓ Together</span>`];
    if (info) {
      for (const ch of (info.deliverable || [])) {
        const isOn = !disabledSet.has(ch);
        pills.push(`<button type="button" class="aipp-share-ch-pill${isOn ? ' is-on' : ' is-off'}" data-share-ch-toggle="${esc(userId)}:${esc(ch)}" title="${esc(channelLabel(ch, lang))}">${isOn ? '✓' : '+'} ${esc(channelLabel(ch, lang))}</button>`);
      }
      if (info.wechat_assist) {
        pills.push(`<span class="aipp-share-ch-pill is-assist" title="${esc(T('wechatCopyHint'))}">📋 ${esc(channelLabel('wechat', lang))}</span>`);
      }
      for (const ch of (info.skipped_sender || [])) {
        pills.push(`<span class="aipp-share-ch-pill is-skip" title="${esc(T('skippedSender', { ch: channelLabel(ch, lang) }))}">${esc(channelLabel(ch, lang))}</span>`);
      }
    }
    return `<div class="aipp-share-ch-row">${pills.join('')}</div>`;
  }

  function renderPreviewBlock() {
    if (deliveryMode === 'individual' && rawItems.length) {
      return renderIndividualPreviewHtml(rawItems, T);
    }
    return renderOnceCardHtml(card, { lang, compact: true, interactive: false });
  }

  function render() {
    if (!overlay.isConnected) return;
    const prevListScroll = overlay.querySelector('.aipp-share-lists')?.scrollTop || 0;
    const q = state.search.trim().toLowerCase();
    const matchText = (s) => !q || String(s || '').toLowerCase().includes(q);
    const allContacts = state.selfUser ? [state.selfUser, ...state.contacts] : state.contacts;
    const shownContacts = allContacts.filter((c) => matchText(c.display_name) || (c.isSelf && matchText(T('myself'))));
    const shownGroups = state.groups.filter((g) => matchText(g.name));
    const totalSelected = state.selectedContacts.size + state.selectedGroups.size;

    let bodyHtml = '';
    if (state.receipt) {
      const items = Array.isArray(state.receipt.deliveries) ? state.receipt.deliveries : [];
      const anyWechatAssist = items.some((d) => d.wechat_assist);
      bodyHtml = `<div class="aipp-share-receipt">
        <h4>${esc(T('deliveredTitle'))}</h4>
        <div class="aipp-share-receipt-list">
          ${items.map((d) => {
            const chBadges = (d.channels || []).map((c) => (
              `<span class="aipp-share-ch-pill ${c.ok ? 'is-on' : 'is-err'}" title="${esc(c.error || '')}">${c.ok ? '✓' : '✕'} ${esc(channelLabel(c.channel, lang))}</span>`
            )).join('');
            return `<div class="aipp-share-receipt-row">
              <strong>${esc(d.label || d.target_id)}</strong>
              <div class="aipp-share-ch-row">${chBadges}</div>
            </div>`;
          }).join('')}
        </div>
        ${anyWechatAssist ? `<div class="aipp-share-wechat-box">
          <span>${esc(T('wechatCopyHint'))}</span>
          <button type="button" class="aipp-btn aipp-btn--secondary" data-share-copy-wechat>${esc(T('copyCard'))}</button>
        </div>` : ''}
      </div>`;
    } else {
      const contactsCountSuffix = shownContacts.length ? ` (${shownContacts.length})` : '';
      const groupsCountSuffix = shownGroups.length ? ` (${shownGroups.length})` : '';
      const modeHintKey = state.annaMode === 'edit'
        ? 'modeEditHint'
        : (state.annaMode === 'runtime' ? 'modeRuntimeHint' : 'modePresentHint');
      const modeSelectorHtml = allowAnnaModeSelect
        ? `<fieldset class="aipp-share-mode" ${state.sending ? 'disabled' : ''}>
            <legend class="aipp-share-mode-label">${esc(T('shareModeLegend'))}</legend>
            <div class="aipp-share-mode-group">
              ${[
                ['edit', T('modeEdit')],
                ['present', T('modePresent')],
                ['runtime', T('modeRuntime')],
              ].map(([value, label]) => {
                const inputId = `aipp-share-mode-${value}`;
                const checked = state.annaMode === value;
                return `<span class="aipp-share-mode-opt">
                  <input type="radio" class="aipp-visually-hidden" id="${inputId}" name="aipp-share-anna-mode" value="${value}" data-share-mode="${value}" ${checked ? 'checked' : ''} ${state.sending ? 'disabled' : ''} />
                  <label for="${inputId}" class="aipp-share-mode-pill${checked ? ' is-selected' : ''}">${esc(label)}</label>
                </span>`;
              }).join('')}
            </div>
            <div class="aipp-share-mode-hint">${esc(T(modeHintKey))}</div>
          </fieldset>`
        : '';
      bodyHtml = `<div class="aipp-share-preview">
          ${renderPreviewBlock()}
        </div>
        ${modeSelectorHtml}
        <textarea class="aipp-input aipp-share-note" rows="2" data-share-note placeholder="${esc(T('notePh'))}" ${state.sending ? 'disabled' : ''}>${esc(state.comment)}</textarea>
        <div class="aipp-share-directory">
          <input type="search" class="aipp-input aipp-share-search" data-share-search value="${esc(state.search)}" placeholder="${esc(T('searchPh'))}" ${state.sending ? 'disabled' : ''} />
          ${state.error ? `<div class="aipp-mail-banner is-err">${esc(state.error)}</div>` : ''}
          ${state.loading
            ? `<div class="aipp-share-loading"><span class="aipp-spinner" aria-hidden="true"></span><span>${esc(T('loading'))}</span></div>`
            : state.directoryError
              ? `<div class="aipp-share-error-box">
                  <span>${esc(T('loadFailed'))}</span>
                  <button type="button" class="aipp-btn aipp-btn--secondary" data-share-retry>${esc(T('retry'))}</button>
                </div>`
              : `<div class="aipp-share-lists">
                  <div class="aipp-share-section-label">${esc(T('contacts') + contactsCountSuffix)}</div>
                  ${!shownContacts.length
                    ? `<div class="aipp-share-empty">${esc(T('emptyContacts'))}</div>`
                    : shownContacts.map((c) => {
                      const checked = state.selectedContacts.has(c.user_id);
                      return `<div class="aipp-share-item${checked ? ' is-selected' : ''}" data-share-contact="${esc(c.user_id)}">
                        <div class="aipp-share-item-main">
                          <input type="checkbox" ${checked ? 'checked' : ''} tabindex="-1" aria-hidden="true" />
                          <span class="aipp-share-item-name">${esc(c.isSelf ? `${T('myself')} (${c.display_name})` : c.display_name)}</span>
                          ${c.isSelf ? `<span class="aipp-share-item-hint">${esc(T('myselfHint'))}</span>` : ''}
                        </div>
                        ${checked ? renderChannelPills(c.user_id) : ''}
                      </div>`;
                    }).join('')}
                  <div class="aipp-share-section-label">${esc(T('groups') + groupsCountSuffix)}</div>
                  ${!shownGroups.length
                    ? `<div class="aipp-share-empty">${esc(T('emptyGroups'))}</div>`
                    : shownGroups.map((g) => {
                      const checked = state.selectedGroups.has(g.conversation_id);
                      return `<div class="aipp-share-item${checked ? ' is-selected' : ''}" data-share-group="${esc(g.conversation_id)}">
                        <div class="aipp-share-item-main">
                          <input type="checkbox" ${checked ? 'checked' : ''} tabindex="-1" aria-hidden="true" />
                          <span class="aipp-share-item-name"># ${esc(g.name)}</span>
                          ${g.member_count ? `<span class="aipp-share-item-hint">${g.member_count}</span>` : ''}
                        </div>
                        ${checked ? `<div class="aipp-share-ch-row"><span class="aipp-share-ch-pill is-on">✓ Together</span></div>` : ''}
                      </div>`;
                    }).join('')}
                </div>`}
        </div>`;
    }

    const closeLabel = state.receipt ? T('close') : T('cancel');
    overlay.innerHTML = `<div class="aipp-share-dialog" role="dialog" aria-modal="true">
      <div class="aipp-share-head">
        <h3>${esc(dialogTitle())}</h3>
        <button type="button" class="aipp-overlay-close aipp-overlay-close--inline" data-share-close title="${esc(closeLabel)}" aria-label="${esc(closeLabel)}" ${state.sending ? 'disabled' : ''}>×</button>
      </div>
      <div class="aipp-share-body">${bodyHtml}</div>
      ${state.receipt ? '' : `<div class="aipp-share-foot">
        <span class="aipp-share-count">${totalSelected > 0 ? esc(T('selectedCount', { n: totalSelected })) : ''}</span>
        <button type="button" class="aipp-btn aipp-btn--primary${state.sending ? ' aipp-btn--busy' : ''}" data-share-submit ${state.sending || totalSelected === 0 ? 'disabled' : ''}>
          <span class="aipp-btn__spinner" aria-hidden="true"></span>
          <span>${esc(state.sending ? T('sharing') : T('shareBtn'))}</span>
        </button>
      </div>`}
    </div>`;

    const newListEl = overlay.querySelector('.aipp-share-lists');
    if (newListEl && prevListScroll > 0) newListEl.scrollTop = prevListScroll;

    bind();
  }

  function bind() {
    overlay.onclick = (ev) => {
      if (ev.target === overlay && !state.sending) close();
    };
    overlay.querySelector('[data-share-close]')?.addEventListener('click', () => {
      if (!state.sending) close();
    });
    overlay.querySelector('[data-share-retry]')?.addEventListener('click', () => {
      void loadDirectory();
    });

    const noteEl = overlay.querySelector('[data-share-note]');
    noteEl?.addEventListener('input', () => { state.comment = noteEl.value; });

    overlay.querySelectorAll('[data-share-mode]').forEach((radio) => {
      radio.addEventListener('change', () => {
        const nextMode = normalizeAnnaMode(radio.getAttribute('data-share-mode'));
        if (!nextMode || nextMode === state.annaMode) return;
        state.annaMode = nextMode;
        render();
        const refocused = overlay.querySelector(`#aipp-share-mode-${nextMode}`);
        refocused?.focus?.();
      });
    });

    const searchEl = overlay.querySelector('[data-share-search]');
    searchEl?.addEventListener('input', () => {
      state.search = searchEl.value;
      render();
      const refocused = overlay.querySelector('[data-share-search]');
      if (refocused) {
        refocused.focus();
        refocused.setSelectionRange(refocused.value.length, refocused.value.length);
      }
    });

    overlay.querySelectorAll('[data-share-ch-toggle]').forEach((btn) => {
      btn.addEventListener('click', (ev) => {
        ev.stopPropagation();
        const [uid, ch] = (btn.getAttribute('data-share-ch-toggle') || '').split(':');
        if (!uid || !ch) return;
        if (!state.disabledChannelsByUser[uid]) state.disabledChannelsByUser[uid] = new Set();
        const set = state.disabledChannelsByUser[uid];
        if (set.has(ch)) set.delete(ch);
        else set.add(ch);
        render();
      });
    });

    overlay.querySelectorAll('[data-share-contact]').forEach((row) => {
      row.addEventListener('click', () => {
        const uid = row.getAttribute('data-share-contact') || '';
        if (!uid) return;
        if (state.selectedContacts.has(uid)) state.selectedContacts.delete(uid);
        else state.selectedContacts.add(uid);
        render();
        void refreshPreview();
      });
    });

    overlay.querySelectorAll('[data-share-group]').forEach((row) => {
      row.addEventListener('click', () => {
        const cid = row.getAttribute('data-share-group') || '';
        if (!cid) return;
        if (state.selectedGroups.has(cid)) state.selectedGroups.delete(cid);
        else state.selectedGroups.add(cid);
        render();
      });
    });

    overlay.querySelector('[data-share-copy-wechat]')?.addEventListener('click', async (ev) => {
      const btn = ev.currentTarget;
      try {
        const text = deliveryMode === 'individual' && rawItems.length
          ? formatIndividualItemsAsText(rawItems, state.comment)
          : formatCardAsShareText(card, state.comment);
        await navigator.clipboard.writeText(text);
        btn.textContent = T('copied');
      } catch (_) {}
    });

    overlay.querySelector('[data-share-submit]')?.addEventListener('click', async () => {
      if (!state.selectedContacts.size && !state.selectedGroups.size) {
        state.error = T('selectAtLeastOne');
        render();
        return;
      }
      state.sending = true;
      state.error = '';
      render();
      try {
        const contacts = [];
        const groups = Array.from(state.selectedGroups).map((cid) => {
          const gObj = state.groups.find((x) => x.conversation_id === cid);
          return {
            conversation_id: cid,
            label: gObj?.name || cid,
          };
        });
        for (const uid of state.selectedContacts) {
          const cObj = state.selfUser?.user_id === uid
            ? state.selfUser
            : state.contacts.find((x) => x.user_id === uid);
          if (cObj?.conversationOnly && cObj.conversation_id) {
            groups.push({
              conversation_id: cObj.conversation_id,
              label: cObj.display_name || uid,
            });
            continue;
          }
          const info = state.previewByUser[uid];
          const disabled = state.disabledChannelsByUser[uid] || new Set();
          const channels = (info?.deliverable || []).filter((ch) => !disabled.has(ch));
          contacts.push({
            user_id: uid,
            label: cObj?.isSelf ? T('myself') : (cObj?.display_name || uid),
            channels,
          });
        }
        const reqPayload = {
          delivery_mode: deliveryMode,
          comment: state.comment.trim(),
          self_name: state.selfUser?.display_name || '',
          contacts,
          groups,
          confirmed: true,
        };
        let effectiveAnnaGraph = annaGraph && annaGraph.graph_id ? { ...annaGraph } : null;
        let effectiveCard = card ? { ...card } : null;
        if (effectiveAnnaGraph) {
          delete effectiveAnnaGraph.source_access_mode;
          if (annaModeApplicable && state.annaMode) {
            effectiveAnnaGraph.access_mode = state.annaMode;
            effectiveAnnaGraph.interaction = state.annaMode === 'runtime' ? 'runtime' : 'preview';
          }
        }
        if (effectiveCard && effectiveAnnaGraph) {
          const prevFields = effectiveCard.fields && typeof effectiveCard.fields === 'object'
            ? { ...effectiveCard.fields } : {};
          prevFields.anna_graph = { ...effectiveAnnaGraph };
          effectiveCard.fields = prevFields;
          if (Array.isArray(effectiveCard.actions) && annaModeApplicable && state.annaMode) {
            effectiveCard.actions = effectiveCard.actions.map((act) => {
              if (!act || act.id !== 'open_anna') return act;
              return {
                ...act,
                args: { ...(act.args || {}), access_mode: state.annaMode },
              };
            });
          }
        }
        if (effectiveCard) reqPayload.card = effectiveCard;
        if (deliveryMode === 'individual' && rawItems.length) reqPayload.items = rawItems;
        if (effectiveAnnaGraph && effectiveAnnaGraph.graph_id) reqPayload.anna_graph = effectiveAnnaGraph;
        if (stingCard) reqPayload.sting_card = stingCard;

        const resp = await apiJson(resolveUrl('/api/capabilities/slots/share-card'), {
          method: 'POST',
          body: JSON.stringify(reqPayload),
        });
        state.receipt = resp;
        if (typeof opts.onShared === 'function') opts.onShared(resp);
      } catch (err) {
        state.error = err?.message || String(err);
      } finally {
        state.sending = false;
        render();
      }
    });
  }

  void loadDirectory();
}
