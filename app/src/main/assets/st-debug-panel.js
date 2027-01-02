(() => {
    'use strict';
    if (window.__stDebugPanelReady) return;
    window.__stDebugPanelReady = true;

    const MAX_TURNS = 18;
    const MAX_NETWORK = 30;
    const MAX_PROMPT = 480000;
    const MAX_RAW = 400000;
    const NORMAL_BUDGET = 159900;
    const IMPORTANT_BUDGET = 39900;
    const COALESCE_WINDOW_MS = 300000;

    const hasNativeStore = () => typeof window.STAndroidDiagnostics?.recordClientEvent === 'function';

    const state = {
        logs: [],
        turns: [],
        networkLogs: [],
        counter: 0,
        filter: 'all',
        search: '',
        logLimit: 5,
        turnLimit: 3,
        rawLimit: 3,
        netLimit: 5,
        openGroups: {
            console: true,
            prompts: false,
            raw: false,
            network: false,
        },
        pendingWorldInfo: [],
        lastWorldInfo: [],
        lastWorldInfoAt: 0,
        pendingPromptMeta: null,
        lastPromptMeta: null,
        lastPromptMetaAt: 0,
        showStateBox: false,
        latestTurnStartedAt: 0,
        turnSequence: 0,
    };

    let root = null;
    let bodyContainer = null;
    let statusEl = null;
    let liveNotice = null;
    let repaintTimer = null;
    let scriptModulePromise = null;
    let extensionsModulePromise = null;
    let worldInfoModulePromise = null;
    let diagTimer = null;

    function safeUrl(input, base) {
        try {
            return new URL(input, base).href;
        } catch (_) {
            return '';
        }
    }

    function getScriptModule() {
        if (!scriptModulePromise) {
            const href = safeUrl('script.js', document.baseURI);
            scriptModulePromise = href ? import(href) : Promise.reject(new Error('no-base-uri'));
        }
        return scriptModulePromise;
    }

    function getExtensionsModule() {
        if (!extensionsModulePromise) {
            const href = safeUrl('scripts/extensions.js', document.baseURI);
            extensionsModulePromise = href ? import(href) : Promise.reject(new Error('no-base-uri'));
        }
        return extensionsModulePromise;
    }

    function getWorldInfoModule() {
        if (!worldInfoModulePromise) {
            const href = safeUrl('scripts/world-info.js', document.baseURI);
            worldInfoModulePromise = href ? import(href) : Promise.reject(new Error('no-base-uri'));
        }
        return worldInfoModulePromise;
    }

    const node = (tag, title, className) => {
        const item = document.createElement(tag);
        if (title !== undefined) item.textContent = title;
        if (className) item.className = className;
        return item;
    };

    const button = (title, fn, className) => {
        const item = node('button', title, className);
        item.type = 'button';
        item.addEventListener('click', fn);
        return item;
    };

    const cut = (value, length = 2000) => String(value ?? '').slice(0, length);

    const safeLog = value => cut(value, 12000)
        .replace(/(authorization\s*[:=]\s*bearer\s+)[^\s,"'}]+/gi, '$1[ĐÃ ẨN]')
        .replace(/([?&](?:api_key|apikey|token|key|secret|password)=)[^&#\s]+/gi, '$1[ĐÃ ẨN]')
        .replace(/((?:api[_-]?key|access[_-]?token|refresh[_-]?token|password|secret|x-csrf-token)\s*[:=]\s*['"]?)[^\s,"'}]+/gi, '$1[ĐÃ ẨN]')
        .replace(/\b(?:sk|rk|sess)-[A-Za-z0-9_-]{12,}\b/gi, '[ĐÃ ẨN]');

    const stamp = time => new Date(time).toLocaleTimeString('vi-VN');

    const simplifySource = url => {
        try {
            const parsed = new URL(url, location.href);
            return parsed.pathname;
        } catch (_) {
            return cut(url, 160);
        }
    };

    const limitText = (text, limit) => {
        const value = String(text || '');
        return value.length > limit ? value.slice(0, limit) + '\n[Đã giới hạn nội dung để tránh đầy bộ nhớ]' : value;
    };

    const roleName = {
        system: 'Hệ thống',
        developer: 'Nhà phát triển',
        user: 'Người dùng',
        assistant: 'Trợ lý',
        tool: 'Công cụ',
    };

    const identifierName = {
        main: 'Main Prompt (Lời nhắc chính)',
        nsfw: 'Auxiliary / NSFW Prompt',
        jailbreak: 'Post-History Instructions (Jailbreak)',
        personaDescription: 'Mô tả Hồ sơ nhân vật (Persona)',
        charDescription: 'Mô tả nhân vật',
        charPersonality: 'Tính cách nhân vật',
        scenario: 'Kịch bản (Scenario)',
        dialogueExamples: 'Ví dụ hội thoại',
        worldInfoBefore: 'Sổ tay Thế giới (Trước nhân vật)',
        worldInfoAfter: 'Sổ tay Thế giới (Sau nhân vật)',
        chatHistory: 'Lịch sử trò chuyện',
        enhanceDefinitions: 'Enhance Definitions',
        authorsNote: 'Ghi chú tác giả (Author\'s Note)',
        card_studio_memory_context: 'Card Studio Memory',
        card_studio_memory_turn_rule: 'Card Studio Memory — Quy tắc tóm tắt theo lượt',
    };

    const entrySize = item => JSON.stringify(item).length + 1;

    function trimBrowserLogs() {
        for (const [critical, budget] of [[false, NORMAL_BUDGET], [true, IMPORTANT_BUDGET]]) {
            const selected = state.logs.filter(e => (e.level === 'warn' || e.level === 'error') === critical);
            let size = selected.reduce((sum, e) => sum + entrySize(e), 0);
            const removed = new Set();
            for (const item of selected) {
                if (size <= budget) break;
                removed.add(item);
                size -= entrySize(item);
            }
            if (removed.size) state.logs = state.logs.filter(e => !removed.has(e));
        }
    }

    function log(level, source, message, locationInfo = '', details = {}) {
        const now = Date.now();
        const item = {
            timestamp: now,
            firstTimestamp: now,
            lastTimestamp: now,
            repeatCount: 1,
            level,
            source,
            message: safeLog(message),
            location: locationInfo ? safeLog(locationInfo) : '',
        };
        for (const key of ['url', 'originalUrl', 'resourceType', 'element', 'method', 'httpStatus', 'errorCode', 'mainFrame', 'stack']) {
            if (details[key] != null) {
                item[key] = typeof details[key] === 'string' ? safeLog(details[key]) : details[key];
            }
        }
        if (hasNativeStore()) {
            try {
                window.STAndroidDiagnostics.recordClientEvent(
                    level,
                    source,
                    item.message,
                    item.location,
                    JSON.stringify(details)
                );
            } catch (_) {}
            if (root?.open && state.openGroups.console) scheduleRender();
            updateStatus();
            return;
        }
        const sig = x => [
            x.level, x.source, x.message, x.location, x.url, x.originalUrl,
            x.resourceType, x.element, x.method, x.httpStatus, x.errorCode, x.mainFrame,
        ].join('\u001f');
        const repeated = state.logs.slice().reverse().find(x => sig(x) === sig(item) && now - (x.lastTimestamp || x.timestamp) <= COALESCE_WINDOW_MS);
        if (repeated) {
            repeated.repeatCount = (repeated.repeatCount || 1) + 1;
            repeated.timestamp = now;
            repeated.lastTimestamp = now;
        } else {
            state.logs.push(item);
        }
        trimBrowserLogs();
        if (root?.open && state.openGroups.console) scheduleRender();
        updateStatus();
    }

    window.addEventListener('error', event => {
        const element = event.target;
        if (element && element !== window && (element.hasAttribute?.('src') || element.hasAttribute?.('href') || element.currentSrc || element.src || element.href)) {
            const attr = element.hasAttribute?.('src') ? 'src' : 'href';
            const originalUrl = element.getAttribute?.(attr) ?? '';
            const url = element.currentSrc || element.src || element.href || originalUrl || '(không có URL)';
            const type = element.tagName?.toLowerCase() || 'tài nguyên';
            const identifier = type + (element.id ? '#' + element.id : '') +
                (typeof element.className === 'string' && element.className.trim()
                    ? '.' + element.className.trim().split(/\s+/).slice(0, 2).join('.')
                    : '');
            log(
                'error',
                'tài nguyên',
                'Không tải được ' + type + ': ' + url + (originalUrl !== url ? ' (thuộc tính ' + attr + '=' + JSON.stringify(originalUrl) + ')' : ''),
                url,
                { url, originalUrl, resourceType: type, element: identifier }
            );
            return;
        }
        const url = event.filename || '';
        log(
            'error',
            'javascript',
            event.message || event.error?.message || 'Lỗi JavaScript',
            url ? simplifySource(url) + ':' + (event.lineno || '?') + ':' + (event.colno || '?') : '',
            { url, resourceType: 'javascript', stack: event.error?.stack || '' }
        );
    }, true);

    window.addEventListener('unhandledrejection', event => {
        const reason = event.reason;
        log(
            'error',
            'promise',
            reason?.message || String(reason || 'Lỗi bất đồng bộ'),
            '',
            { resourceType: 'promise', stack: reason?.stack || '' }
        );
    });

    for (const method of ['error', 'warn']) {
        const original = console[method];
        if (typeof original !== 'function') continue;
        console[method] = function (...args) {
            if (!hasNativeStore()) {
                try {
                    const message = args.map(arg => {
                        if (arg instanceof Error) return arg.message + (arg.stack ? '\n' + arg.stack : '');
                        if (typeof arg === 'string') return arg;
                        try { return JSON.stringify(arg); } catch (_) { return String(arg); }
                    }).join(' ');
                    log(method === 'error' ? 'error' : 'warn', 'console', message);
                } catch (_) {}
            }
            return original.apply(this, args);
        };
    }

    window.__stDebugLog = log;

    function nativeLogs() {
        try {
            const data = JSON.parse(window.STAndroidDiagnostics?.getLogs() || '[]');
            return Array.isArray(data) ? data.filter(x => x && typeof x.message === 'string') : [];
        } catch (_) {
            return [];
        }
    }

    function markLatestTurn(atMs, minGapMs = 1500) {
        const now = Number(atMs) || Date.now();
        if (state.latestTurnStartedAt && (now - state.latestTurnStartedAt) < minGapMs) return;
        state.latestTurnStartedAt = Math.max(1, now - 250);
        state.turnSequence += 1;
        updateStatus();
        if (root?.open && state.openGroups.console) scheduleRender();
    }

    function combinedLogs() {
        const cutoff = state.latestTurnStartedAt || 0;
        const all = nativeLogs().concat(state.logs);
        const signatures = new Set();
        return all.filter(item => {
            if (cutoff > 0) {
                const ts = Number(item.lastTimestamp || item.timestamp || 0);
                if (ts > 0 && ts < cutoff) return false;
            }
            const sig = item.level + '|' + item.source + '|' + item.message + '|' + Math.floor(Number(item.timestamp) / 1000);
            if (signatures.has(sig)) return false;
            signatures.add(sig);
            return true;
        }).sort((a, b) => Number(b.lastTimestamp || b.timestamp) - Number(a.lastTimestamp || a.timestamp));
    }

    function updateStatus() {
        if (!statusEl) return;
        const errors = combinedLogs()
            .filter(x => x.level === 'error')
            .reduce((n, e) => n + (Number(e.repeatCount) || 1), 0);
        statusEl.textContent = errors > 0 ? String(errors) + ' Lỗi' : '';
        statusEl.hidden = errors === 0;
    }

    function notice(message) {
        if (!liveNotice) return;
        liveNotice.textContent = message;
    }

    async function copy(text, success) {
        try {
            if (navigator.clipboard?.writeText) {
                await navigator.clipboard.writeText(text);
            } else {
                const input = node('textarea');
                input.value = text;
                input.style.position = 'fixed';
                input.style.opacity = '0';
                document.body.append(input);
                input.focus();
                input.select();
                const ok = document.execCommand('copy');
                input.remove();
                if (!ok) throw new Error('Không sao chép được');
            }
            notice(success || 'Đã sao chép.');
        } catch (error) {
            log('warn', 'clipboard', 'Không sao chép được: ' + error.message);
            notice('Không thể sao chép.');
        }
    }

    function contentParts(content) {
        if (typeof content === 'string') {
            return { text: limitText(content, 180000), parts: [] };
        }
        if (Array.isArray(content)) {
            const parts = [];
            for (const item of content.slice(0, 100)) {
                if (typeof item === 'string') parts.push(limitText(item, 20000));
                else if (item?.type === 'text' && typeof item.text === 'string') parts.push(limitText(item.text, 20000));
                else if (item?.type?.includes('image')) parts.push('[Hình ảnh]');
                else if (item?.type?.includes('audio')) parts.push('[Âm thanh]');
                else if (item?.type?.includes('video')) parts.push('[Video]');
                else parts.push('[Nội dung đa phương thức]');
            }
            return { text: limitText(parts.join('\n'), 180000), parts };
        }
        if (content == null) return { text: '', parts: [] };
        if (typeof content === 'object' && typeof content.text === 'string') {
            return { text: limitText(content.text, 180000), parts: [] };
        }
        return { text: '[Nội dung đa phương thức]', parts: [] };
    }

    function matchWorldInfoSubSections(text, activatedEntries) {
        if (!text || !Array.isArray(activatedEntries) || !activatedEntries.length) return [];
        const matched = [];
        for (const entry of activatedEntries) {
            const body = String(entry?.content || '').trim();
            if (!body || body.length < 4) continue;
            if (text.includes(body) || text.includes(body.slice(0, 80))) {
                const keys = Array.isArray(entry.key) ? entry.key.filter(Boolean).join(', ') : '';
                const label = String(entry.comment || keys || ('UID ' + (entry.uid ?? '?'))).trim();
                const book = entry.world ? ('[' + entry.world + '] ') : '';
                const mode = entry.constant ? 'Hằng số' : ('Từ khóa: ' + (keys || '—'));
                matched.push(book + label + ' (' + mode + ')\n' + body);
            }
        }
        return matched;
    }

    function inferPromptTitle(text) {
        const trimmed = String(text || '').trim();
        if (!trimmed) return '';
        const xmlMatch = trimmed.match(/^<([A-Za-z0-9_.\u00C0-\u024F\u1E00-\u1EFF\u4E00-\u9FFF -]{2,48})>/);
        if (xmlMatch) return xmlMatch[1].trim();
        return '';
    }

    function splitDepthSubSections(text, activatedEntries) {
        if (!text) return [];
        const parts = [];
        let residual = text;
        if (Array.isArray(activatedEntries) && activatedEntries.length) {
            for (const entry of activatedEntries) {
                const body = String(entry?.content || '').trim();
                if (!body || body.length < 4) continue;
                const head = body.slice(0, 80);
                const fullIdx = residual.indexOf(body);
                const hitIdx = fullIdx >= 0 ? fullIdx : residual.indexOf(head);
                if (hitIdx >= 0) {
                    const before = residual.slice(0, hitIdx).trim();
                    if (before) parts.push(before);
                    const keys = Array.isArray(entry.key) ? entry.key.filter(Boolean).join(', ') : '';
                    const label = String(entry.comment || keys || ('UID ' + (entry.uid ?? '?'))).trim();
                    const book = entry.world ? ('[' + entry.world + '] ') : '';
                    const mode = entry.constant ? 'Hằng số' : ('Từ khóa: ' + (keys || '—'));
                    const sliceLen = fullIdx >= 0 ? body.length : (residual.length - hitIdx);
                    const actualBody = residual.slice(hitIdx, hitIdx + sliceLen).trim();
                    parts.push(book + label + ' (' + mode + ')\n' + actualBody);
                    residual = residual.slice(hitIdx + sliceLen).trim();
                }
            }
        }
        if (residual.trim()) parts.push(residual.trim());
        return parts.length ? parts : [text];
    }

    function normalizeSnippet(text) {
        return String(text || '').replace(/\s+/g, ' ').trim();
    }

    function alignPromptMeta(sliced, rawMeta) {
        const metaItems = Array.isArray(rawMeta)
            ? rawMeta
            : (Array.isArray(rawMeta?.items) ? rawMeta.items : []);
        const presetPrompts = Array.isArray(rawMeta?.presetPrompts) ? rawMeta.presetPrompts : [];
        if (!sliced.length) return [];

        const matched = new Array(sliced.length).fill(null);
        if (metaItems.length === sliced.length) {
            for (let i = 0; i < sliced.length; i++) matched[i] = metaItems[i] || null;
        } else if (metaItems.length > 0) {
            const used = new Set();
            const findInMeta = (text, role) => {
                const norm = normalizeSnippet(text);
                if (!norm) return null;
                const head = norm.slice(0, 120);
                for (let j = 0; j < metaItems.length; j++) {
                    if (used.has(j)) continue;
                    const m = metaItems[j];
                    if (!m || !m.contentNorm) continue;
                    if (m.role && role && m.role !== role) continue;
                    if (m.contentNorm === norm || (head.length >= 24 && (m.contentNorm.startsWith(head) || norm.startsWith(m.contentNorm.slice(0, 120))))) {
                        used.add(j);
                        return m;
                    }
                }
                return null;
            };
            sliced.forEach((msg, i) => {
                const text = contentParts(msg?.content).text;
                matched[i] = findInMeta(text, msg?.role || '');
            });
        }

        if (presetPrompts.length > 0) {
            sliced.forEach((msg, i) => {
                const cur = matched[i];
                if (cur?.name || cur?.isChatHistory) return;
                const norm = normalizeSnippet(contentParts(msg?.content).text);
                if (!norm || norm.length < 12) return;
                const head = norm.slice(0, 100);
                for (const pr of presetPrompts) {
                    if (!pr.contentNorm || pr.contentNorm.length < 12) continue;
                    if (pr.contentNorm === norm
                        || (head.length >= 24 && (pr.contentNorm.startsWith(head) || norm.startsWith(pr.contentNorm.slice(0, 100))))) {
                        matched[i] = {
                            ...(cur || {}),
                            identifier: cur?.identifier || pr.identifier || '',
                            name: pr.name || '',
                            role: cur?.role || pr.role || msg?.role || '',
                            isChatHistory: false,
                            injected: Boolean(cur?.injected || pr.injectionPosition === 1),
                            injectionDepth: cur?.injectionDepth ?? (pr.injectionPosition === 1 ? pr.injectionDepth : null),
                        };
                        break;
                    }
                }
            });
        }
        return matched;
    }

    function normalizeRequest(detail) {
        const messages = Array.isArray(detail.messages) ? detail.messages : [];
        const activatedWI = Array.isArray(detail.worldInfo) ? detail.worldInfo : [];
        const sliced = messages.slice(0, 300);
        const promptMeta = alignPromptMeta(sliced, detail.promptMeta);
        const sections = [];
        let remaining = MAX_PROMPT;
        const roles = {};

        if (typeof detail.prompt === 'string' && detail.prompt.trim() && messages.length === 0) {
            const text = limitText(detail.prompt, Math.min(remaining, 180000));
            const wiSubs = matchWorldInfoSubSections(text, activatedWI);
            sections.push({
                id: 'text-prompt',
                name: 'Lời nhắc văn bản (Text Completion)',
                role: 'system',
                content: text,
                subSections: wiSubs,
                listMode: false,
            });
        }

        const hasMetaChatFlag = promptMeta.length === sliced.length && promptMeta.some(m => m && m.isChatHistory);
        let firstFallbackChat = -1;
        let lastFallbackChat = -1;
        if (!hasMetaChatFlag) {
            const unnamedTurns = [];
            sliced.forEach((m, i) => {
                const r = String(m?.role || '');
                const hasExplicitName = typeof m?.name === 'string' && m.name.trim().length > 0;
                if ((r === 'user' || r === 'assistant') && !hasExplicitName) {
                    unnamedTurns.push(i);
                }
            });
            if (unnamedTurns.length >= 2) {
                firstFallbackChat = unnamedTurns[0];
                lastFallbackChat = unnamedTurns[unnamedTurns.length - 1];
            }
        }

        const prepared = [];
        sliced.forEach((message, idx) => {
            if (remaining <= 0) return;
            const role = cut(message?.role || 'unknown', 30);
            const parsed = contentParts(message?.content);
            const text = limitText(parsed.text, Math.min(remaining, 180000));
            remaining -= text.length;
            const metaItem = promptMeta[idx] || null;
            const inChat = hasMetaChatFlag
                ? Boolean(metaItem?.isChatHistory || metaItem?.injected)
                : (firstFallbackChat >= 0 && idx >= firstFallbackChat && (idx <= lastFallbackChat || Boolean(metaItem?.injected)));
            prepared.push({ message, idx, role, parsed, text, metaItem, inChat });
        });

        const pushPresetSection = (item) => {
            roles[item.role] = (roles[item.role] || 0) + 1;
            const metaId = item.metaItem?.identifier || item.message?.identifier || '';
            const explicitName = (typeof item.message?.name === 'string' && item.message.name.trim())
                ? cut(item.message.name, 80)
                : (item.metaItem?.name || identifierName[metaId] || inferPromptTitle(item.text) || '');
            const displayName = explicitName
                ? explicitName
                : ((roleName[item.role] || item.role) + ' #' + roles[item.role]);
            const wiSubs = matchWorldInfoSubSections(item.text, activatedWI);
            const subSections = wiSubs.length > 0
                ? wiSubs
                : (item.parsed.parts.length > 1 ? item.parsed.parts : []);
            sections.push({
                id: 'msg-' + sections.length,
                name: displayName,
                role: item.role,
                content: item.text,
                subSections,
                listMode: false,
            });
        };

        let chatGroupEmitted = false;
        const chatItems = prepared.filter(p => p.inChat);
        const emitChatAndDepthSections = () => {
            if (chatGroupEmitted || !chatItems.length) return;
            chatGroupEmitted = true;
            const isRealTurn = (p) => !p.metaItem?.injected && (p.role === 'user' || p.role === 'assistant');
            const totalTurns = chatItems.filter(isRealTurn).length;
            let seenTurns = 0;
            const chatRoleCounts = {};
            const chatSubSections = [];
            const depthMap = new Map();

            for (const p of chatItems) {
                if (isRealTurn(p)) {
                    seenTurns += 1;
                    chatRoleCounts[p.role] = (chatRoleCounts[p.role] || 0) + 1;
                    const turnLabel = (roleName[p.role] || p.role) + ' #' + chatRoleCounts[p.role];
                    chatSubSections.push(turnLabel + '\n' + p.text);
                } else {
                    const depth = (typeof p.metaItem?.injectionDepth === 'number' && p.metaItem.injectionDepth >= 0)
                        ? p.metaItem.injectionDepth
                        : Math.max(0, totalTurns - seenTurns);
                    if (!depthMap.has(depth)) depthMap.set(depth, []);
                    const pieces = splitDepthSubSections(p.text, activatedWI);
                    const depthTitle = p.metaItem?.name || inferPromptTitle(p.text);
                    if (pieces.length === 1 && depthTitle && !pieces[0].startsWith(depthTitle)) {
                        depthMap.get(depth).push(depthTitle + '\n' + pieces[0]);
                    } else {
                        depthMap.get(depth).push(...pieces);
                    }
                }
            }

            if (chatSubSections.length > 0) {
                sections.push({
                    id: 'chat-history-group',
                    name: 'Lịch sử trò chuyện',
                    role: 'chat_history',
                    content: chatSubSections.join('\n\n'),
                    subSections: chatSubSections,
                    listMode: false,
                });
            }

            const depths = Array.from(depthMap.keys()).sort((a, b) => b - a);
            for (const depth of depths) {
                const depthSubs = depthMap.get(depth) || [];
                if (!depthSubs.length) continue;
                sections.push({
                    id: 'depth-' + depth,
                    name: 'Độ sâu ' + depth,
                    role: 'system',
                    content: depthSubs.join('\n\n'),
                    subSections: depthSubs.length > 1 ? depthSubs : [],
                    listMode: false,
                });
            }
        };

        for (const item of prepared) {
            if (item.inChat) {
                emitChatAndDepthSections();
            } else {
                pushPresetSection(item);
            }
        }

        if (activatedWI.length > 0) {
            const allWiSubs = activatedWI.map(entry => {
                const keys = Array.isArray(entry.key) ? entry.key.filter(Boolean).join(', ') : '';
                const label = String(entry.comment || keys || ('UID ' + (entry.uid ?? '?'))).trim();
                const book = entry.world ? ('[' + entry.world + '] ') : '';
                const mode = entry.constant ? 'Hằng số' : ('Từ khóa: ' + (keys || '—'));
                const body = limitText(String(entry.content || '').trim(), 20000);
                return book + label + ' (' + mode + ')\n' + body;
            });
            sections.unshift({
                id: 'world-info-activated',
                name: 'Sổ tay Thế giới đã kích hoạt (World Info)',
                role: 'world_info',
                content: allWiSubs.join('\n\n'),
                subSections: allWiSubs,
                listMode: false,
            });
        }

        const paramLines = [];
        if (detail.temperature != null) paramLines.push('Temperature: ' + detail.temperature);
        if (detail.max_tokens != null) paramLines.push('Max Tokens: ' + detail.max_tokens);
        if (detail.top_p != null) paramLines.push('Top P: ' + detail.top_p);
        if (paramLines.length > 0) {
            sections.push({
                id: 'params',
                name: 'Tham số sinh văn bản',
                role: 'parameter',
                content: paramLines.join('\n'),
                subSections: paramLines,
                listMode: true,
            });
        }

        if (Array.isArray(detail.stop) && detail.stop.length) {
            const parts = detail.stop.slice(0, 100).map(item => cut(item, 500));
            sections.push({
                id: 'stop',
                name: 'Stop Strings (Chuỗi dừng)',
                role: 'parameter',
                content: parts.join('\n'),
                subSections: parts,
                listMode: true,
            });
        }
        return sections;
    }

    function capture(kind, detail) {
        if (!detail || typeof detail.id !== 'string') return;
        let turn = state.turns.find(entry => entry.id === detail.id);
        if (kind === 'request') {
            if (turn) return;
            const nowTs = Date.now();
            const recentTurn = state.turns[0];
            if (detail.id.startsWith('req-') && recentTurn && !recentTurn.id.startsWith('req-')
                && (nowTs - recentTurn.timestamp) < 2500
                && recentTurn._msgCount === (Array.isArray(detail.messages) ? detail.messages.length : 0)) {
                return;
            }
            let wiSnapshot = state.pendingWorldInfo.slice();
            state.pendingWorldInfo = [];
            if (!wiSnapshot.length && state.lastWorldInfo.length && (nowTs - state.lastWorldInfoAt) < 60000) {
                wiSnapshot = state.lastWorldInfo.slice();
            }
            let metaSnapshot = state.pendingPromptMeta;
            state.pendingPromptMeta = null;
            if (!metaSnapshot && openaiModule?.promptManager) {
                metaSnapshot = buildPromptMetaFromManager(openaiModule.promptManager, detail.messages);
            }
            if (!metaSnapshot && state.lastPromptMeta && (nowTs - state.lastPromptMetaAt) < 60000) {
                metaSnapshot = state.lastPromptMeta;
            }
            turn = {
                id: detail.id,
                sequence: ++state.counter,
                timestamp: nowTs,
                _msgCount: Array.isArray(detail.messages) ? detail.messages.length : 0,
                status: 'Đang gửi',
                model: cut(detail.model, 80),
                source: cut(detail.source, 70),
                sections: normalizeRequest({
                    ...detail,
                    worldInfo: detail.worldInfo || wiSnapshot,
                    promptMeta: detail.promptMeta || metaSnapshot,
                }),
                raw: '',
                stream: !!detail.stream,
                truncatedRaw: false,
                http: null,
                durationMs: null,
            };
            state.turns.unshift(turn);
            state.turns.length = Math.min(state.turns.length, MAX_TURNS);
            if (root?.open && (state.openGroups.prompts || state.openGroups.raw)) scheduleRender();
            return;
        }
        if (!turn) return;
        if (kind === 'chunk' || kind === 'response' || kind === 'failure') {
            if (detail.status) turn.http = Number(detail.status);
            if (detail.durationMs != null) turn.durationMs = Number(detail.durationMs);
            if (detail.raw != null && turn.raw.length < MAX_RAW) {
                const fragment = String(detail.raw);
                const space = MAX_RAW - turn.raw.length;
                const fragmentText = fragment.slice(0, space);
                turn.raw += (turn.raw ? '\n' : '') + fragmentText;
                if (fragment.length > space) turn.truncatedRaw = true;
            } else if (detail.raw != null) {
                turn.truncatedRaw = true;
            }
            if (kind === 'response') turn.status = 'Hoàn tất';
            if (kind === 'failure') {
                turn.status = 'Lỗi';
                turn.error = cut(detail.message || 'Lỗi phản hồi API', 300);
                log('error', 'api', turn.error + (turn.http ? ' (HTTP ' + turn.http + ')' : ''));
            }
        }
        if (kind === 'complete') {
            turn.status = 'Hoàn tất';
            if (detail.status) turn.http = Number(detail.status);
            if (detail.durationMs != null) turn.durationMs = Number(detail.durationMs);
        }
        updateRawNode(turn);
        if (root?.open && state.openGroups.raw && kind !== 'chunk') scheduleRender();
    }

    window.__stDebugCapture = capture;
    window.__stDebugPanelState = state;

    function redactHeaders(headersInput) {
        const out = {};
        if (!headersInput) return out;
        const add = (k, v) => {
            const key = String(k || '');
            const lower = key.toLowerCase();
            if (/(authorization|cookie|csrf|api[-_]?key|token|secret|password)/i.test(lower)) {
                out[key] = '[ĐÃ ẨN]';
            } else {
                out[key] = safeLog(String(v ?? ''));
            }
        };
        if (headersInput instanceof Headers) {
            headersInput.forEach((v, k) => add(k, v));
        } else if (Array.isArray(headersInput)) {
            headersInput.forEach(([k, v]) => add(k, v));
        } else if (typeof headersInput === 'object') {
            Object.entries(headersInput).forEach(([k, v]) => add(k, v));
        }
        return out;
    }

    function redactBodyForCurl(rawBody) {
        if (rawBody == null) return null;
        if (typeof rawBody !== 'string') return '[Dữ liệu nhị phân / FormData]';
        try {
            const parsed = JSON.parse(rawBody);
            const clean = obj => {
                if (Array.isArray(obj)) return obj.map(clean);
                if (!obj || typeof obj !== 'object') return obj;
                const copy = {};
                for (const [k, v] of Object.entries(obj)) {
                    if (/(api[_-]?key|secret|password|token|authorization)/i.test(k)) {
                        copy[k] = '[ĐÃ ẨN]';
                    } else {
                        copy[k] = clean(v);
                    }
                }
                return copy;
            };
            return JSON.stringify(clean(parsed), null, 2);
        } catch (_) {
            return safeLog(rawBody);
        }
    }

    function buildCurlCommand(entry) {
        let cmd = `curl -X ${entry.method || 'POST'} "${entry.url || ''}" \\\n`;
        const headers = entry.headers || {};
        for (const [k, v] of Object.entries(headers)) {
            cmd += `  -H "${k}: ${v}" \\\n`;
        }
        if (entry.body) {
            const escaped = String(entry.body).replace(/'/g, "'\\''");
            cmd += `  -d '${escaped}'`;
        } else {
            cmd = cmd.replace(/ \\\n$/, '');
        }
        return cmd;
    }

    function recordNetworkEntry(entry) {
        state.networkLogs.unshift(entry);
        state.networkLogs.length = Math.min(state.networkLogs.length, MAX_NETWORK);
        if (root?.open && state.openGroups.network) scheduleRender();
    }

    function isGenerationUrl(urlStr) {
        return /\/api\/backends\/(chat-completions|text-completions)\/generate|\/api\/(openai|anthropic|google|openrouter|kobold|novelai)\/generate|\/api\/generate/i.test(urlStr);
    }

    function installFetchInterceptor() {
        if (window.__stDebugFetchHooked || typeof window.fetch !== 'function') return;
        window.__stDebugFetchHooked = true;
        const originalFetch = window.fetch.bind(window);

        window.fetch = async function (input, init) {
            const urlStr = typeof input === 'string'
                ? input
                : (input && typeof input.url === 'string' ? input.url : String(input || ''));
            const method = String(init?.method || (input && input.method) || 'GET').toUpperCase();
            const isGen = isGenerationUrl(urlStr);
            const isApi = urlStr.includes('/api/');
            const resolvedUrl = safeUrl(urlStr, location.href);
            const isExternal = Boolean(resolvedUrl && /^https?:\/\//i.test(resolvedUrl) && !resolvedUrl.startsWith(location.origin));
            const startedAt = Date.now();
            const reqId = 'req-' + startedAt + '-' + Math.random().toString(36).slice(2, 7);

            let bodyText = null;
            let parsedJson = null;
            if (isGen || isApi) {
                const rawBody = init?.body;
                if (typeof rawBody === 'string') {
                    bodyText = rawBody;
                    try { parsedJson = JSON.parse(rawBody); } catch (_) {}
                }
            }

            let netEntry = null;
            if (isGen) {
                markLatestTurn(startedAt, 5000);
                const source = parsedJson?.chat_completion_source || parsedJson?.api || 'api';
                const model = parsedJson?.model || parsedJson?.model_name || '';
                capture('request', {
                    id: reqId,
                    source,
                    model,
                    stream: Boolean(parsedJson?.stream),
                    messages: Array.isArray(parsedJson?.messages) ? parsedJson.messages : [],
                    prompt: typeof parsedJson?.prompt === 'string' ? parsedJson.prompt : '',
                    stop: Array.isArray(parsedJson?.stop) ? parsedJson.stop : [],
                    temperature: parsedJson?.temperature,
                    max_tokens: parsedJson?.max_tokens,
                    top_p: parsedJson?.top_p,
                });
                netEntry = {
                    id: reqId,
                    timestamp: startedAt,
                    source: cut(source, 30),
                    method,
                    url: safeUrl(urlStr, location.href) || urlStr,
                    headers: redactHeaders(init?.headers),
                    body: limitText(redactBodyForCurl(bodyText) || '', 120000),
                    status: null,
                    durationMs: null,
                };
                recordNetworkEntry(netEntry);
            }

            try {
                const response = await originalFetch(input, init);
                const durationMs = Date.now() - startedAt;

                if (netEntry) {
                    netEntry.status = response.status;
                    netEntry.durationMs = durationMs;
                    if (root?.open && state.openGroups.network) scheduleRender();
                } else if (isApi && response.status >= 400) {
                    recordNetworkEntry({
                        id: reqId,
                        timestamp: startedAt,
                        source: 'api',
                        method,
                        url: safeUrl(urlStr, location.href) || urlStr,
                        headers: redactHeaders(init?.headers),
                        body: limitText(redactBodyForCurl(bodyText) || '', 40000),
                        status: response.status,
                        durationMs,
                    });
                }

                if ((isApi || isExternal) && response.status >= 400) {
                    const targetLabel = isExternal ? resolvedUrl : simplifySource(urlStr);
                    try {
                        const errClone = response.clone();
                        const errText = await errClone.text();
                        log(
                            'error',
                            'api',
                            `${method} ${targetLabel} thất bại (HTTP ${response.status}): ${cut(errText, 400)}`,
                            targetLabel,
                            { url: resolvedUrl || urlStr, method, httpStatus: response.status }
                        );
                    } catch (_) {
                        log('error', 'api', `${method} ${targetLabel} thất bại (HTTP ${response.status})`, targetLabel, { url: resolvedUrl || urlStr, method, httpStatus: response.status });
                    }
                }

                if (isGen) {
                    try {
                        const clone = response.clone();
                        if (!response.ok) {
                            clone.text().then(txt => {
                                capture('failure', {
                                    id: reqId,
                                    status: response.status,
                                    durationMs,
                                    raw: txt,
                                    message: `HTTP ${response.status}: ${cut(txt, 240)}`,
                                });
                            }).catch(() => {});
                        } else if (clone.body && typeof clone.body.getReader === 'function') {
                            const reader = clone.body.getReader();
                            const decoder = new TextDecoder();
                            (async () => {
                                try {
                                    while (true) {
                                        const { done, value } = await reader.read();
                                        if (done) break;
                                        const chunk = decoder.decode(value, { stream: true });
                                        if (chunk) {
                                            capture('chunk', { id: reqId, status: response.status, raw: chunk });
                                        }
                                    }
                                    capture('complete', { id: reqId, status: response.status, durationMs: Date.now() - startedAt });
                                } catch (_) {
                                    capture('complete', { id: reqId, status: response.status, durationMs: Date.now() - startedAt });
                                }
                            })();
                        } else {
                            clone.text().then(txt => {
                                capture('response', { id: reqId, status: response.status, durationMs, raw: txt });
                            }).catch(() => {});
                        }
                    } catch (_) {}
                }

                return response;
            } catch (error) {
                const durationMs = Date.now() - startedAt;
                if (netEntry) {
                    netEntry.status = 'ERR';
                    netEntry.durationMs = durationMs;
                    if (root?.open && state.openGroups.network) scheduleRender();
                }
                if (isGen) {
                    capture('failure', {
                        id: reqId,
                        durationMs,
                        message: error?.message || String(error || 'Lỗi mạng'),
                    });
                } else if (isApi || isExternal) {
                    const targetLabel = isExternal ? resolvedUrl : simplifySource(urlStr);
                    log('error', 'api', `${method} ${targetLabel} lỗi kết nối: ${error?.message || error}`, targetLabel, { url: resolvedUrl || urlStr, method });
                }
                throw error;
            }
        };
    }

    function withTimeout(promise, ms = 2000) {
        return Promise.race([
            promise,
            new Promise((_, reject) => setTimeout(() => reject(new Error('Quá thời gian ' + ms + 'ms')), ms)),
        ]);
    }

    function summarizeJson(value, maxLen = 420) {
        try {
            return cut(JSON.stringify(value), maxLen);
        } catch (_) {
            return cut(String(value), maxLen);
        }
    }

    function inspectStatData(container) {
        if (!container || typeof container !== 'object') return 'không có';
        const keys = Object.keys(container);
        if (!keys.length) return 'rỗng ({})';
        const sd = container.stat_data;
        if (sd && typeof sd === 'object') {
            return 'có stat_data (keys=' + Object.keys(sd).slice(0, 12).join(', ') + '; tổng ' + keys.length + ' biến)';
        }
        return 'không có stat_data (keys=' + keys.slice(0, 12).join(', ') + ')';
    }

    async function collectCardDiagnostics(options = {}) {
        const lines = [];
        const runProbe = Boolean(options.runProbe);
        let mod = null;
        let extMod = null;
        let wiMod = null;
        try { mod = await getScriptModule(); } catch (_) {}
        try { extMod = await getExtensionsModule(); } catch (_) {}
        try { wiMod = await getWorldInfoModule(); } catch (_) {}

        const chid = mod?.this_chid;
        const active = (chid != null && mod?.characters) ? mod.characters[chid] : null;
        const cardExt = active?.data?.extensions || {};
        const linkedWorld = String(cardExt.world || '');
        const globalWorlds = Array.isArray(wiMod?.selected_world_info) ? wiMod.selected_world_info : [];

        lines.push('--- CHẨN ĐOÁN THẺ NHÂN VẬT & SỔ TAY ---');
        lines.push('Sổ tay gắn với thẻ (extensions.world): ' + (linkedWorld || '(Không có)'));
        lines.push('Sổ tay đang bật toàn cục (selected_world_info): ' + (globalWorlds.length ? globalWorlds.join(', ') : '(Không có)'));

        const thScripts = Array.isArray(cardExt.TavernHelper_scripts)
            ? cardExt.TavernHelper_scripts
            : (Array.isArray(cardExt.tavern_helper) ? cardExt.tavern_helper : []);
        if (thScripts.length) {
            const summary = thScripts.map((s, idx) => {
                if (Array.isArray(s)) return '#' + idx + ':' + cut(s[0], 40);
                const name = s?.name || s?.id || ('#' + idx);
                const en = s?.enabled === false ? 'TẮT' : 'BẬT';
                return `${name}[${en}]`;
            }).join(', ');
            lines.push(`Script TavernHelper trong thẻ (${thScripts.length}): ${summary}`);
        } else {
            lines.push('Script TavernHelper trong thẻ: (Không có)');
        }
        const regexCount = Array.isArray(cardExt.regex_scripts) ? cardExt.regex_scripts.length : 0;
        lines.push('Regex scripts trong thẻ: ' + regexCount);

        let sampleDisabledEntry = '';
        let linkedBookLoaded = null;
        if (linkedWorld && wiMod) {
            const knownWorlds = Array.isArray(wiMod.world_names) ? wiMod.world_names : [];
            const existsInList = knownWorlds.includes(linkedWorld);
            lines.push(`Sổ tay "${linkedWorld}" có trong world_names: ${existsInList ? 'CÓ' : 'KHÔNG'} (tổng ${knownWorlds.length} sổ)`);
            if (typeof wiMod.loadWorldInfo === 'function') {
                try {
                    const book = await wiMod.loadWorldInfo(linkedWorld);
                    linkedBookLoaded = book;
                    const entries = book && book.entries ? Object.values(book.entries) : [];
                    const enabledEntries = entries.filter(e => !e?.disable);
                    const constEntries = enabledEntries.filter(e => e?.constant);
                    lines.push(`Mục trong "${linkedWorld}": tổng=${entries.length}, đang bật=${enabledEntries.length}, luôn bật(const)=${constEntries.length}`);
                    const keyEntries = entries.filter(e => {
                        const c = String(e?.comment || '');
                        const body = String(e?.content || '');
                        return /initvar/i.test(c) || /@@generate_|<%/.test(body);
                    });
                    if (keyEntries.length) {
                        for (const ke of keyEntries.slice(0, 10)) {
                            const c = ke?.comment || ('uid=' + ke?.uid);
                            const st = ke?.disable ? 'TẮT' : 'BẬT';
                            const co = ke?.constant ? 'const' : 'key';
                            const hasEjs = /<%/.test(String(ke?.content || '')) ? 'EJS' : 'plain';
                            lines.push(`  • Mục [${c}]: ${st}, ${co}, pos=${ke?.position ?? '?'}, depth=${ke?.depth ?? '?'}, order=${ke?.order ?? '?'}, ${hasEjs}, len=${String(ke?.content || '').length}`);
                        }
                    } else {
                        lines.push('  • Không tìm thấy mục [InitVar] hoặc mục chứa @@generate_ / <% trong sổ tay.');
                    }
                    const disabledSample = entries.find(e => e?.disable && e?.comment && !/initvar/i.test(e.comment));
                    if (disabledSample) sampleDisabledEntry = String(disabledSample.comment);
                } catch (err) {
                    lines.push('Lỗi đọc nội dung sổ tay: ' + cut(err?.message || err, 200));
                }
            }
        }

        lines.push('--- TIỆN ÍCH MỞ RỘNG (EXTENSIONS) ---');
        const extSettings = extMod?.extension_settings || window.SillyTavern?.getContext?.()?.extensionSettings || {};
        const disabledExt = Array.isArray(extSettings.disabledExtensions)
            ? extSettings.disabledExtensions
            : (Array.isArray(extMod?.disabled_extensions) ? extMod.disabled_extensions : []);
        const allExtNames = Array.isArray(extMod?.extensionNames) ? extMod.extensionNames : [];
        const focusRe = /slash|helper|prompt|template|ejs|world|memory|mvu|guided|tavern/i;
        const matchedExt = allExtNames.filter(n => focusRe.test(String(n)));
        lines.push(`Tiện ích liên quan đã nạp (${matchedExt.length}/${allExtNames.length}): ${matchedExt.length ? matchedExt.join(', ') : '(Không thấy trong extensionNames)'}`);
        const matchedDisabled = disabledExt.filter(n => focusRe.test(String(n)));
        lines.push(`Tiện ích liên quan đang bị tắt: ${matchedDisabled.length ? matchedDisabled.join(', ') : '(Không có)'}`);

        lines.push('--- ST-PROMPT-TEMPLATE (EJS) ---');
        const ejsGlobal = window.EjsTemplate;
        lines.push('window.EjsTemplate: ' + (ejsGlobal ? 'ĐÃ NẠP (' + Object.keys(ejsGlobal).slice(0, 12).join(', ') + ')' : 'CHƯA NẠP (undefined)'));
        if (ejsGlobal && typeof ejsGlobal.getFeatures === 'function') {
            try {
                lines.push('EjsTemplate.getFeatures(): ' + summarizeJson(ejsGlobal.getFeatures(), 600));
            } catch (err) {
                lines.push('Lỗi EjsTemplate.getFeatures(): ' + cut(err?.message || err, 160));
            }
        }
        const ejsSettingKeys = Object.keys(extSettings).filter(k => /ejs|prompt.?template/i.test(k));
        if (ejsSettingKeys.length) {
            for (const k of ejsSettingKeys) {
                lines.push(`extension_settings.${k}: ${summarizeJson(extSettings[k], 500)}`);
            }
        } else {
            lines.push('extension_settings (ejs/prompt_template): (Không tìm thấy khóa cài đặt)');
        }
        if (runProbe && ejsGlobal && typeof ejsGlobal.evalTemplate === 'function') {
            try {
                const probe1 = await withTimeout(ejsGlobal.evalTemplate('<%- typeof getwi %>|<%- typeof getvar %>'), 2000);
                lines.push('Kiểm thử trực tiếp evalTemplate(getwi|getvar): ' + cut(probe1, 120));
            } catch (err) {
                lines.push('Lỗi kiểm thử evalTemplate(getwi|getvar): ' + cut(err?.message || err, 260));
            }
            if (sampleDisabledEntry) {
                const safeEntry = JSON.stringify(sampleDisabledEntry);
                try {
                    const probe2 = await withTimeout(ejsGlobal.evalTemplate(`<%- (await getwi(null, ${safeEntry}))?.length ?? "null" %>`), 2000);
                    lines.push(`Kiểm thử getwi(null, ${safeEntry}): len=${cut(probe2, 80)}`);
                } catch (err) {
                    lines.push(`Lỗi kiểm thử getwi(null, ${safeEntry}): ${cut(err?.message || err, 260)}`);
                }
                if (linkedWorld) {
                    const safeBook = JSON.stringify(linkedWorld);
                    try {
                        const probe3 = await withTimeout(ejsGlobal.evalTemplate(`<%- (await getwi(${safeBook}, ${safeEntry}))?.length ?? "null" %>`), 2000);
                        lines.push(`Kiểm thử getwi(${safeBook}, ${safeEntry}): len=${cut(probe3, 80)}`);
                    } catch (err) {
                        lines.push(`Lỗi kiểm thử getwi(${safeBook}, ${safeEntry}): ${cut(err?.message || err, 260)}`);
                    }
                }
            }
        }

        lines.push('--- TAVERNHELPER / JS-SLASH-RUNNER / MVU & BIẾN SỐ ---');
        const thGlobal = window.TavernHelper;
        const thVersion = typeof thGlobal?.getTavernHelperVersion === 'function' ? thGlobal.getTavernHelperVersion() : '';
        lines.push('window.TavernHelper: ' + (thGlobal ? ('ĐÃ NẠP' + (thVersion ? ' v' + thVersion : '')) : 'CHƯA NẠP (undefined)'));
        lines.push('window.Mvu / window.MVU: ' + (window.Mvu ? 'Mvu=ĐÃ NẠP' : 'Mvu=chưa') + ' | ' + (window.MVU ? 'MVU=ĐÃ NẠP' : 'MVU=chưa'));
        const thSettingKeys = Object.keys(extSettings).filter(k => /tavern.?helper|slash|mvu/i.test(k));
        for (const k of thSettingKeys) {
            lines.push(`extension_settings.${k}: ${summarizeJson(extSettings[k], 420)}`);
        }
        const iframes = Array.from(document.querySelectorAll('iframe'));
        if (iframes.length) {
            const iframeDesc = iframes.slice(0, 8).map((f, i) => '#' + i + '(' + (f.id || f.name || f.className || 'no-id') + ', src=' + cut(f.getAttribute('src') || 'inline', 60) + ')').join('; ');
            lines.push(`Iframe hiện có (${iframes.length}): ${iframeDesc}`);
        } else {
            lines.push('Iframe hiện có: 0 (chưa có sandbox script chạy)');
        }
        const chatMetaVars = mod?.chat_metadata?.variables;
        lines.push('Biến cấp phiên (chat_metadata.variables): ' + inspectStatData(chatMetaVars));
        const chatList = Array.isArray(mod?.chat) ? mod.chat : [];
        if (chatList.length) {
            const firstMsg = chatList[0];
            const firstSwipe = Number(firstMsg?.swipe_id ?? 0);
            const firstVars = Array.isArray(firstMsg?.variables) ? firstMsg.variables[firstSwipe] : firstMsg?.variables;
            lines.push(`Biến tin nhắn #0 (swipe=${firstSwipe}): ${inspectStatData(firstVars)}`);
            if (chatList.length > 1) {
                const lastIdx = chatList.length - 1;
                const lastMsg = chatList[lastIdx];
                const lastSwipe = Number(lastMsg?.swipe_id ?? 0);
                const lastVars = Array.isArray(lastMsg?.variables) ? lastMsg.variables[lastSwipe] : lastMsg?.variables;
                lines.push(`Biến tin nhắn cuối #${lastIdx} (swipe=${lastSwipe}): ${inspectStatData(lastVars)}`);
            }
        } else {
            lines.push('Biến tin nhắn: (Chưa có tin nhắn trong phiên)');
        }

        if (state.pendingWorldInfo.length) {
            const wiNames = state.pendingWorldInfo.map(e => `[${e.world || '?'}] ${e.comment || ('uid=' + e.uid)} (pos=${e.position ?? '?'}, len=${e.content.length})`).join('; ');
            lines.push(`Sổ tay kích hoạt gần nhất (${state.pendingWorldInfo.length}): ${cut(wiNames, 700)}`);
        }

        return lines;
    }

    function logCardDiagnostics(trigger, runProbe = false) {
        collectCardDiagnostics({ runProbe }).then(lines => {
            if (!lines.length) return;
            const hasWarning = lines.some(l => /CHƯA NẠP|KHÔNG|Lỗi |không có stat_data|Iframe hiện có: 0/.test(l));
            log(
                hasWarning ? 'warn' : 'info',
                'world_info',
                `[Chẩn đoán ${trigger}]\n` + lines.join('\n')
            );
        }).catch(() => {});
    }

    let openaiModule = null;
    function buildPromptMetaFromManager(pm, chatArray) {
        if (!pm) return null;
        const flat = [];
        const resolvePromptObj = (id) => {
            if (!id) return null;
            try {
                if (typeof pm.getPromptById === 'function') return pm.getPromptById(id);
            } catch (_) {}
            const list = pm.serviceSettings?.prompts;
            if (Array.isArray(list)) return list.find(x => x && x.identifier === id) || null;
            return null;
        };
        const resolveName = (id) => {
            if (!id) return '';
            const p = resolvePromptObj(id);
            if (p?.name && String(p.name).trim()) return String(p.name).trim();
            return identifierName[id] || '';
        };
        const walkItem = (msg, parentId) => {
            if (!msg) return;
            if (Array.isArray(msg.collection)) {
                const cid = msg.identifier || parentId || '';
                for (const child of msg.collection) walkItem(child, cid);
                return;
            }
            if (!msg.content && !msg.tool_calls) return;
            const id = msg.identifier || '';
            const isChatHistory = parentId === 'chatHistory' || /^chatHistory-\d+$/i.test(id);
            const promptObj = resolvePromptObj(id) || (parentId && parentId !== 'chatHistory' ? resolvePromptObj(parentId) : null);
            const name = isChatHistory
                ? ''
                : (resolveName(id) || (parentId && parentId !== 'chatHistory' ? resolveName(parentId) : ''));
            const contentText = contentParts(msg.content).text;
            const isInjected = Boolean(msg.injected || promptObj?.injection_position === 1);
            const injectionDepth = (typeof msg.injection_depth === 'number')
                ? msg.injection_depth
                : (promptObj?.injection_position === 1 && typeof promptObj?.injection_depth === 'number'
                    ? promptObj.injection_depth
                    : null);
            flat.push({
                identifier: id,
                parentId: parentId || '',
                name,
                role: msg.role || '',
                isChatHistory,
                injected: isInjected,
                injectionDepth,
                contentNorm: normalizeSnippet(contentText),
            });
        };
        if (Array.isArray(pm.messages?.collection)) {
            for (const item of pm.messages.collection) {
                walkItem(item, '');
            }
        }
        const presetPrompts = Array.isArray(pm.serviceSettings?.prompts)
            ? pm.serviceSettings.prompts
                .filter(x => x && x.name && typeof x.content === 'string' && x.content.trim().length >= 8)
                .map(x => ({
                    identifier: x.identifier || '',
                    name: String(x.name).trim(),
                    role: x.role || 'system',
                    injectionPosition: Number(x.injection_position || 0),
                    injectionDepth: typeof x.injection_depth === 'number' ? x.injection_depth : null,
                    contentNorm: normalizeSnippet(x.content),
                }))
            : [];
        if (!flat.length && !presetPrompts.length) return null;
        return { items: flat, presetPrompts };
    }

    function attachSillyTavernHooks() {
        const openaiHref = safeUrl('scripts/openai.js', document.baseURI);
        if (openaiHref) {
            import(openaiHref)
                .then(m => { openaiModule = m; })
                .catch(() => {});
        }

        getScriptModule().then(mod => {
            const events = mod.eventSource;
            const types = mod.event_types;
            if (!events || !types) return;

            if (types.GENERATION_STARTED) {
                events.on(types.GENERATION_STARTED, () => {
                    markLatestTurn(Date.now(), 1500);
                    logCardDiagnostics('BẮT ĐẦU TẠO PHẢN HỒI', true);
                });
            }

            if (types.WORLD_INFO_ACTIVATED) {
                events.on(types.WORLD_INFO_ACTIVATED, entryList => {
                    if (Array.isArray(entryList)) {
                        const mapped = entryList.slice(0, 120).map(e => ({
                            uid: e?.uid,
                            world: e?.world || '',
                            comment: e?.comment || '',
                            key: Array.isArray(e?.key) ? e.key : [],
                            constant: Boolean(e?.constant),
                            position: e?.position,
                            depth: e?.depth,
                            order: e?.order,
                            content: String(e?.content || ''),
                        }));
                        if (mapped.length > 0) {
                            state.pendingWorldInfo = mapped;
                            state.lastWorldInfo = mapped;
                            state.lastWorldInfoAt = Date.now();
                            const detail = mapped.map(e =>
                                `[${e.world || '?'}] ${e.comment || ('uid=' + e.uid)} (pos=${e.position ?? '?'}, depth=${e.depth ?? '?'}, ${e.constant ? 'const' : 'key'}, ${e.content.length}c)`
                            ).join('; ');
                            log('info', 'world_info', `Kích hoạt ${mapped.length} mục Sổ tay Thế giới: ${cut(detail, 1400)}`);
                        } else {
                            if (Date.now() - state.lastWorldInfoAt > 3000) {
                                state.pendingWorldInfo = [];
                            }
                            log('warn', 'world_info', 'WORLD_INFO_ACTIVATED trả về 0 mục.');
                        }
                    }
                });
            }

            if (types.CHAT_COMPLETION_PROMPT_READY) {
                events.on(types.CHAT_COMPLETION_PROMPT_READY, eventData => {
                    if (eventData && Array.isArray(eventData.chat)) {
                        const fromManager = buildPromptMetaFromManager(openaiModule?.promptManager, eventData.chat);
                        const meta = fromManager || eventData.chat.map(item => ({
                            identifier: item?.identifier || '',
                            name: item?.name || '',
                            role: item?.role || '',
                            isChatHistory: false,
                            injected: false,
                            contentNorm: normalizeSnippet(contentParts(item?.content).text),
                        }));
                        state.pendingPromptMeta = meta;
                        state.lastPromptMeta = meta;
                        state.lastPromptMetaAt = Date.now();
                    }
                });
            }

            if (types.CHAT_CHANGED) {
                events.on(types.CHAT_CHANGED, () => {
                    clearTimeout(diagTimer);
                    diagTimer = setTimeout(() => logCardDiagnostics('ĐỔI PHIÊN CHAT', false), 600);
                });
            }
        }).catch(() => {});
    }

    function formatAll(sections) {
        return sections.map(x => x.name + '\n' + x.content).join('\n\n');
    }

    function makeSection(section) {
        const block = node('section', undefined, 'st-db-section');
        const header = node('div', undefined, 'st-db-section-header');
        const title = node('h4', section.name);
        header.append(title);
        if (section.subSections?.length) {
            header.append(node('span', '(' + section.subSections.length + ' mục)', 'st-db-badge'));
        }
        const copyItem = button('Sao chép', () => copy(section.content, 'Đã sao chép ' + section.name));
        copyItem.setAttribute('aria-label', 'Sao chép ' + section.name);
        header.append(copyItem);
        block.append(header);

        const list = node('div', undefined, 'st-db-content');
        if (section.subSections?.length) {
            section.subSections.forEach((part, index) => {
                const row = node('div', undefined, 'st-db-part');
                row.tabIndex = 0;
                row.append(node('span', '#' + (index + 1) + ' ', 'st-db-index'));
                row.append(node('span', part));
                row.addEventListener('keydown', event => {
                    if (!['ArrowUp', 'ArrowDown'].includes(event.key)) return;
                    event.preventDefault();
                    const siblings = Array.from(list.querySelectorAll('.st-db-part'));
                    const next = siblings[index + (event.key === 'ArrowDown' ? 1 : -1)];
                    next?.focus();
                });
                list.append(row);
            });
        } else {
            const pre = node('pre', section.content || '(Nội dung trống)');
            pre.tabIndex = 0;
            list.append(pre);
        }
        block.append(list);
        return block;
    }

    function lengthButton(turn) {
        const number = turn.sections.reduce((sum, x) => sum + (x.content?.length || 0), 0);
        const btn = button('Đếm độ dài', event => {
            event.preventDefault();
            event.stopPropagation();
            const detailsShown = btn.dataset.shown === '1';
            btn.dataset.shown = detailsShown ? '0' : '1';
            btn.textContent = detailsShown
                ? 'Đếm độ dài'
                : number.toLocaleString('vi-VN') + ' ký tự | ~' + Math.ceil(number / 3.5).toLocaleString('vi-VN') + ' token';
        }, 'st-db-count');
        btn.title = 'Ước lượng token từ số ký tự';
        return btn;
    }

    function turnSummary(turn, showCount) {
        const left = node('span', undefined, 'st-db-turn-title');
        left.append(node('strong', 'Lượt #' + turn.sequence));
        left.append(node('time', stamp(turn.timestamp)));
        if (turn.model) left.append(node('span', turn.model, 'st-db-model-tag'));
        const right = node('span', undefined, 'st-db-turn-stats');
        if (showCount) {
            right.append(lengthButton(turn));
            right.append(node('span', String(turn.sections.length) + ' mục'));
        } else {
            const statusText = turn.status + (turn.http ? ' · HTTP ' + turn.http : '') + (turn.durationMs ? ' · ' + turn.durationMs + 'ms' : '');
            right.append(node('span', statusText, 'st-db-turn-status'));
        }
        return [left, right];
    }

    function turnCard(turn, isRaw, expanded) {
        const item = node('details', undefined, 'st-db-turn');
        item.dataset.turnId = turn.id;
        item.open = expanded;
        const summary = node('summary');
        for (const piece of turnSummary(turn, !isRaw)) summary.append(piece);
        item.append(summary);
        const body = node('div', undefined, 'st-db-turn-body');
        if (isRaw) {
            const toolbar = node('div', undefined, 'st-db-tools');
            toolbar.append(button('Sao chép', () => copy(turn.raw, 'Đã sao chép phản hồi thô')));
            body.append(toolbar);
            const pre = node('pre', turn.raw || '(Chưa có phản hồi)');
            pre.className = 'st-db-raw';
            pre.dataset.rawId = turn.id;
            pre.tabIndex = 0;
            body.append(pre);
            if (turn.truncatedRaw) body.append(node('p', 'Phản hồi được giới hạn dung lượng trong bộ nhớ.'));
        } else {
            const toolbar = node('div', undefined, 'st-db-tools');
            toolbar.append(button('Sao chép tất cả', () => copy(formatAll(turn.sections), 'Đã sao chép tất cả lời nhắc')));
            body.append(toolbar);
            if (!turn.sections.length) body.append(node('p', 'Không có thông điệp để hiển thị.'));
            for (const section of turn.sections) body.append(makeSection(section));
        }
        item.append(body);
        return item;
    }

    function updateRawNode(turn) {
        if (!root?.open || !state.openGroups.raw) return;
        if (repaintTimer) return;
        repaintTimer = setTimeout(() => {
            repaintTimer = null;
            if (!root?.open || !state.openGroups.raw) return;
            const rawHost = document.getElementById('st-db-group-body-raw');
            if (!rawHost) return;
            for (const block of rawHost.querySelectorAll('.st-db-turn[data-turn-id]')) {
                const current = state.turns.find(x => x.id === block.dataset.turnId);
                if (!current) continue;
                const pre = block.querySelector('.st-db-raw');
                if (pre) pre.textContent = current.raw || '(Chưa có phản hồi)';
                const status = block.querySelector('.st-db-turn-status');
                if (status) {
                    status.textContent = current.status + (current.http ? ' · HTTP ' + current.http : '') + (current.durationMs ? ' · ' + current.durationMs + 'ms' : '');
                }
            }
        }, 180);
    }

    function logsMatch(entry) {
        const kind = state.filter;
        if (kind === 'errors' && entry.level !== 'error') return false;
        if (kind === 'warn' && entry.level !== 'warn') return false;
        if (kind === 'webview' && !['webview', 'javascript', 'console', 'promise', 'tài nguyên'].includes(entry.source)) return false;
        if (kind === 'node' && entry.source !== 'node') return false;
        if (kind === 'api' && !['api', 'http', 'network'].includes(entry.source)) return false;
        if (kind === 'aistudio' && entry.source !== 'aistudio') return false;
        if (kind === 'gemini-web' && entry.source !== 'gemini-web') return false;
        if (kind === 'world_info' && entry.source !== 'world_info') return false;
        if (state.search && !(String(entry.message).toLowerCase().includes(state.search) || String(entry.source).toLowerCase().includes(state.search))) return false;
        return true;
    }

    function describeLog(e) {
        const pairs = [
            ['Lần đầu', e.firstTimestamp ? stamp(e.firstTimestamp) : ''],
            ['Lần gần nhất', e.lastTimestamp ? stamp(e.lastTimestamp) : ''],
            ['Số lần xảy ra', Number(e.repeatCount || 1) > 1 ? e.repeatCount : ''],
            ['Loại tài nguyên', e.resourceType],
            ['Phần tử', e.element],
            ['URL yêu cầu', e.url],
            ['URL gốc', e.originalUrl === '' ? '(để trống)' : e.originalUrl],
            ['Phương thức', e.method],
            ['HTTP', e.httpStatus],
            ['Mã lỗi', e.errorCode],
            ['Khung chính', e.mainFrame == null ? '' : (e.mainFrame ? 'Có' : 'Không')],
            ['Vị trí', e.location],
            ['Stack trace', e.stack],
        ];
        return pairs
            .filter(([, v]) => v !== undefined && v !== null && v !== '')
            .map(([k, v]) => k + ': ' + v)
            .join('\n');
    }

    function formatLog(e) {
        return '[' + stamp(e.lastTimestamp || e.timestamp) + '] [' + e.source + '] [' + e.level + '] ' +
            safeLog(e.message) +
            (Number(e.repeatCount || 1) > 1 ? ' (lặp ' + e.repeatCount + ' lần)' : '') +
            (describeLog(e) ? '\n' + describeLog(e) : '');
    }

    async function buildSystemStateSnapshot() {
        const lines = [];
        try {
            const mod = await getScriptModule();
            const chid = mod.this_chid;
            const active = (chid != null && mod.characters) ? mod.characters[chid] : null;
            lines.push('Nhân vật đang mở: ' + (active ? (active.name || active.avatar) : '(Chưa chọn)'));
            lines.push('Tệp lịch sử chat: ' + (mod.getCurrentChatId?.() || active?.chat || '(Chưa có)'));
            lines.push('Số tin nhắn trong phiên: ' + (Array.isArray(mod.chat) ? mod.chat.length : 0));
            lines.push('Người dùng (Persona): ' + (mod.name1 || '(Mặc định)'));
        } catch (_) {}
        const providerEl = document.getElementById('chat_completion_source') || document.getElementById('main_api');
        if (providerEl) {
            const label = providerEl.options?.[providerEl.selectedIndex]?.textContent?.trim() || providerEl.value;
            lines.push('Nhà cung cấp API: ' + label);
        }
        const presetEl = document.getElementById('settings_preset_openai');
        if (presetEl) {
            const label = presetEl.options?.[presetEl.selectedIndex]?.textContent?.trim() || presetEl.value;
            lines.push('Preset hiện hành: ' + label);
        }
        lines.push('Số lượt AI đã ghi nhận: ' + state.turns.length);
        lines.push('Số yêu cầu mạng đã ghi nhận: ' + state.networkLogs.length);
        lines.push('Tổng số lỗi Console: ' + combinedLogs().filter(x => x.level === 'error').length);
        try {
            const diagLines = await collectCardDiagnostics({ runProbe: true });
            if (diagLines.length) {
                lines.push('');
                lines.push(...diagLines);
            }
        } catch (_) {}
        return lines.join('\n');
    }

    function renderConsole(host) {
        const controls = node('div', undefined, 'st-db-console-controls');
        const filters = node('div', undefined, 'st-db-filters');
        filters.setAttribute('role', 'group');
        filters.setAttribute('aria-label', 'Lọc nhật ký');
        const choices = [
            ['all', 'Tất cả'],
            ['errors', 'Lỗi'],
            ['warn', 'Cảnh báo'],
            ['webview', 'WebView'],
            ['node', 'Máy chủ'],
            ['api', 'API / Mạng'],
            ['aistudio', 'AI Studio'],
            ['gemini-web', 'Gemini Web'],
            ['world_info', 'Sổ tay'],
        ];
        for (const [key, label] of choices) {
            const control = button(label, () => {
                state.filter = key;
                state.logLimit = 5;
                renderGroup('console');
            });
            control.setAttribute('aria-pressed', String(state.filter === key));
            filters.append(control);
        }
        controls.append(filters);

        const search = node('input');
        search.type = 'search';
        search.placeholder = 'Tìm kiếm nhật ký...';
        search.setAttribute('aria-label', 'Tìm kiếm nhật ký');
        search.value = state.search;
        search.addEventListener('input', () => {
            state.search = search.value.toLowerCase().trim();
            drawLogs();
        });
        controls.append(search);

        const actions = node('div', undefined, 'st-db-tools');
        actions.append(button(state.showStateBox ? 'Ẩn trạng thái' : 'Trạng thái (State)', () => {
            state.showStateBox = !state.showStateBox;
            renderGroup('console');
        }));
        actions.append(button('Sao chép log', () => {
            const list = combinedLogs().filter(logsMatch);
            if (!list.length) {
                notice('Không có nhật ký phù hợp ở lượt gần nhất.');
                return;
            }
            return copy(list.map(formatLog).join('\n\n'), 'Đã sao chép nhật ký lượt gần nhất');
        }));
        actions.append(button('Xuất báo cáo lỗi', async () => {
            const snap = await buildSystemStateSnapshot();
            const lines = [
                'BÁO CÁO GỠ LỖI SILLYTAVERN',
                'Phiên bản: ' + cut(window.STAndroidDiagnostics?.getVersion?.() || '1.19.0', 80),
                'Thời gian: ' + new Date().toLocaleString('vi-VN'),
                '',
                '--- TRẠNG THÁI HỆ THỐNG ---',
                snap,
                '',
                state.turnSequence > 0 ? '--- NHẬT KÝ CONSOLE (LƯỢT GẦN NHẤT) ---' : '--- NHẬT KÝ CONSOLE ---',
                ...combinedLogs().map(formatLog),
            ];
            return copy(lines.join('\n'), 'Đã sao chép báo cáo lỗi lượt gần nhất');
        }));
        actions.append(button('Xóa log', () => {
            try { window.STAndroidDiagnostics?.clearLogs?.(); } catch (_) {}
            state.logs = [];
            state.latestTurnStartedAt = 0;
            state.turnSequence = 0;
            drawLogs();
            updateStatus();
            notice('Đã xóa nhật ký.');
        }));
        controls.append(actions);
        host.append(controls);

        if (state.showStateBox) {
            const stateBox = node('div', undefined, 'st-db-state-box');
            const pre = node('pre', 'Đang đọc trạng thái hệ thống...');
            pre.tabIndex = 0;
            stateBox.append(pre);
            buildSystemStateSnapshot().then(txt => {
                pre.textContent = txt;
                stateBox.append(button('Sao chép trạng thái', () => copy(txt, 'Đã sao chép trạng thái hệ thống')));
            });
            host.append(stateBox);
        }

        const logList = node('div', undefined, 'st-db-log-list');
        logList.id = 'st-db-log-list';
        host.append(logList);
        drawLogs();
    }

    function drawLogs() {
        const target = document.getElementById('st-db-log-list');
        if (!target || !root?.open || !state.openGroups.console) return;
        const filtered = combinedLogs().filter(logsMatch);
        target.replaceChildren();
        if (!filtered.length) {
            target.append(node('p', 'Không có nhật ký phù hợp.'));
            return;
        }
        for (const entry of filtered.slice(0, state.logLimit)) {
            const row = node('div', undefined, 'st-db-log-row st-db-' + cut(entry.level, 10));
            row.append(node('time', stamp(entry.lastTimestamp || entry.timestamp)));
            row.append(node('strong', cut(entry.source, 30)));
            const count = Number(entry.repeatCount || 1);
            const shortMessage = cut(entry.message, 260);
            const msg = shortMessage + (entry.message.length > 260 ? '…' : '') + (count > 1 ? ' (lặp ' + count + ' lần)' : '');
            const message = node('span', msg);
            message.setAttribute('aria-label', entry.level + ': ' + msg);
            row.append(message);
            if (entry.location) row.append(node('small', entry.location));
            const detailText = describeLog(entry);
            if (detailText) {
                const disclosure = node('details', undefined, 'st-db-log-details');
                disclosure.append(node('summary', 'Chi tiết lỗi'));
                const detail = node('pre', detailText);
                detail.tabIndex = 0;
                disclosure.append(detail);
                row.append(disclosure);
            }
            target.append(row);
        }
        if (filtered.length > state.logLimit) {
            target.append(button('Xem thêm (' + (filtered.length - state.logLimit) + ' dòng)', () => {
                state.logLimit += 15;
                drawLogs();
            }));
        }
    }

    function renderTurns(host, isRaw) {
        const limit = isRaw ? state.rawLimit : state.turnLimit;
        const items = state.turns.slice(0, limit);
        const opened = new Set(Array.from(host.querySelectorAll('.st-db-turn[open]')).map(x => x.dataset.turnId));
        if (!items.length) {
            host.append(node('p', isRaw ? 'Chưa có dữ liệu phản hồi AI.' : 'Chưa có dữ liệu lời nhắc gửi đi.'));
            return;
        }
        items.forEach((turn, index) => host.append(turnCard(turn, isRaw, opened.has(turn.id) || index === 0)));
        if (items.length < state.turns.length) {
            host.append(button('Xem thêm lượt', () => {
                if (isRaw) state.rawLimit += 3;
                else state.turnLimit += 3;
                renderGroup(isRaw ? 'raw' : 'prompts');
            }));
        }
    }

    function renderNetwork(host) {
        if (!state.networkLogs.length) {
            host.append(node('p', 'Chưa có nhật ký mạng nào.'));
            return;
        }
        const visible = state.networkLogs.slice(0, state.netLimit);
        visible.forEach(entry => {
            const card = node('details', undefined, 'st-db-turn');
            const summary = node('summary');
            const left = node('span', undefined, 'st-db-turn-title');
            left.append(node('strong', `[${entry.source || 'API'}] ${entry.method}`));
            const shortUrl = entry.url.length > 48 ? '...' + entry.url.slice(-48) : entry.url;
            left.append(node('span', shortUrl, 'st-db-url'));
            const right = node('span', undefined, 'st-db-turn-stats');
            const statusStr = entry.status != null ? String(entry.status) : '...';
            right.append(node('span', statusStr + (entry.durationMs != null ? ' · ' + entry.durationMs + 'ms' : ''), 'st-db-turn-status'));
            right.append(node('time', stamp(entry.timestamp)));
            summary.append(left);
            summary.append(right);
            card.append(summary);

            const body = node('div', undefined, 'st-db-turn-body');
            card.addEventListener('toggle', () => {
                if (!card.open) {
                    body.replaceChildren();
                    return;
                }
                body.replaceChildren();
                const curlCmd = buildCurlCommand(entry);
                const toolbar = node('div', undefined, 'st-db-tools');
                toolbar.append(button('Copy CURL', () => copy(curlCmd, 'Đã sao chép lệnh CURL')));
                body.append(toolbar);
                const pre = node('pre', curlCmd);
                pre.className = 'st-db-raw';
                pre.tabIndex = 0;
                body.append(pre);
            });
            card.append(body);
            host.append(card);
        });

        if (state.networkLogs.length > state.netLimit) {
            host.append(button('Xem thêm yêu cầu mạng', () => {
                state.netLimit += 5;
                renderGroup('network');
            }));
        }
    }

    function renderGroup(key) {
        if (!root?.open || !state.openGroups[key]) return;
        const host = document.getElementById('st-db-group-body-' + key);
        if (!host) return;
        host.replaceChildren();
        if (key === 'console') renderConsole(host);
        else if (key === 'prompts') renderTurns(host, false);
        else if (key === 'raw') renderTurns(host, true);
        else if (key === 'network') renderNetwork(host);
    }

    function renderAllOpenGroups() {
        if (!root?.open) return;
        for (const key of Object.keys(state.openGroups)) {
            if (state.openGroups[key]) renderGroup(key);
        }
        updateStatus();
    }

    function scheduleRender() {
        if (repaintTimer) return;
        repaintTimer = setTimeout(() => {
            repaintTimer = null;
            renderAllOpenGroups();
        }, 220);
    }

    function installUI() {
        if (root) return true;
        const sheld = document.getElementById('sheld');
        const form = document.getElementById('form_sheld');
        if (!sheld || !form) return false;

        root = node('details', undefined, 'st-db-panel');
        root.id = 'st-debug-panel';
        const summary = node('summary', undefined, 'st-db-heading');
        summary.append(node('strong', 'Bảng Gỡ Lỗi & Dữ Liệu Hệ Thống'));
        statusEl = node('span', '', 'st-db-error-count');
        statusEl.hidden = true;
        summary.append(statusEl);
        root.append(summary);

        const body = node('div', undefined, 'st-db-body');
        bodyContainer = node('div', undefined, 'st-db-view');
        bodyContainer.id = 'st-db-view';

        const groups = [
            ['console', '1. BẢNG ĐIỀU KHIỂN HỆ THỐNG (CONSOLE)'],
            ['prompts', '2. LỜI NHẮC GỬI ĐI (PROMPTS)'],
            ['raw', '3. PHẢN HỒI AI (RAW RESPONSE)'],
            ['network', '4. NETWORK INSPECTOR (CURL)'],
        ];

        const groupEls = new Map();
        for (const [key, titleText] of groups) {
            const groupEl = node('details', undefined, 'st-db-group');
            groupEl.dataset.group = key;
            groupEl.open = Boolean(state.openGroups[key]);
            const groupSummary = node('summary', undefined, 'st-db-group-summary');
            groupSummary.id = 'st-db-tab-' + key;
            const heading = node('h3', titleText, 'st-db-group-title');
            groupSummary.append(heading);
            groupEl.append(groupSummary);
            const groupBody = node('div', undefined, 'st-db-group-body');
            groupBody.id = 'st-db-group-body-' + key;
            groupEl.append(groupBody);
            const syncGroupOpen = (nextOpen) => {
                groupEl.open = nextOpen;
                state.openGroups[key] = nextOpen;
                if (nextOpen) {
                    for (const [otherKey, otherEl] of groupEls.entries()) {
                        if (otherKey !== key && otherEl.open) {
                            otherEl.open = false;
                            state.openGroups[otherKey] = false;
                            const otherHost = document.getElementById('st-db-group-body-' + otherKey);
                            if (otherHost) otherHost.replaceChildren();
                        }
                    }
                    renderGroup(key);
                } else {
                    groupBody.replaceChildren();
                }
            };
            groupSummary.addEventListener('click', event => {
                event.preventDefault();
                syncGroupOpen(!groupEl.open);
            });
            groupEls.set(key, groupEl);
            bodyContainer.append(groupEl);
        }

        body.append(bodyContainer);
        liveNotice = node('div', '', 'st-db-live');
        liveNotice.setAttribute('aria-live', 'polite');
        body.append(liveNotice);
        root.append(body);

        sheld.append(root);
        root.addEventListener('toggle', () => {
            if (root.open) {
                renderAllOpenGroups();
            } else {
                for (const key of Object.keys(state.openGroups)) {
                    const host = document.getElementById('st-db-group-body-' + key);
                    if (host) host.replaceChildren();
                }
            }
        });
        updateStatus();
        return true;
    }

    document.addEventListener('click', event => {
        if (event.target && event.target.closest && event.target.closest('#send_but')) {
            markLatestTurn(Date.now(), 1500);
        }
    }, true);
    installFetchInterceptor();
    attachSillyTavernHooks();

    if (!installUI()) {
        let tries = 0;
        const interval = setInterval(() => {
            if (installUI() || ++tries >= 40) clearInterval(interval);
        }, 500);
    }

    setInterval(() => {
        if (root?.open && state.openGroups.console) {
            drawLogs();
            updateStatus();
        }
    }, 2500);
})();