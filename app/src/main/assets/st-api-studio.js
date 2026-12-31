(() => {
    'use strict';
    if (window.__stApiStudio) return;

    const ROOT_ID = 'st-api-studio';

    const MODEL_SELECT_MAP = {
        openai: '#model_openai_select',
        claude: '#model_claude_select',
        openrouter: '#model_openrouter_select',
        makersuite: '#model_google_select',
        vertexai: '#model_vertexai_select',
        deepseek: '#model_deepseek_select',
        mistralai: '#model_mistralai_select',
        groq: '#model_groq_select',
        cohere: '#model_cohere_select',
        perplexity: '#model_perplexity_select',
        xai: '#model_xai_select',
        ai21: '#model_ai21_select',
        aimlapi: '#model_aimlapi_select',
        nanogpt: '#model_nanogpt_select',
        moonshot: '#model_moonshot_select',
        fireworks: '#model_fireworks_select',
        cometapi: '#model_cometapi_select',
        azure_openai: '#azure_openai_model',
        electronhub: '#model_electronhub_select',
        chutes: '#model_chutes_select',
        siliconflow: '#model_siliconflow_select',
        minimax: '#model_minimax_select',
        workers_ai: '#model_workers_ai_select',
        zai: '#model_zai_select',
        pollinations: '#model_pollinations_select',
        custom: '#model_custom_select',
    };

    const PROVIDER_EXTRA_FIELDS = {
        custom: [
            { id: 'custom_api_url_text', label: 'URL API tùy chỉnh', type: 'url', placeholder: 'https://your-proxy.example/v1' },
            { id: 'api_key_custom', label: 'API Key / Mật khẩu', type: 'password', placeholder: 'Nhập API Key hoặc mật khẩu Proxy...' },
            { id: 'custom_model_id', label: 'Mã mô hình tùy chỉnh', type: 'text', placeholder: 'Ví dụ: gemini-2.5-pro hoặc gpt-4o' },
        ],
        azure_openai: [
            { id: 'azure_base_url', label: 'Azure Base URL', type: 'url', placeholder: 'https://your-resource.openai.azure.com' },
            { id: 'azure_deployment_name', label: 'Tên Deployment', type: 'text', placeholder: 'deployment-name' },
            { id: 'azure_api_version', label: 'Phiên bản API Azure', type: 'select' },
            { id: 'api_key_azure_openai', label: 'Azure API Key', type: 'password', placeholder: 'Nhập Azure API Key...' },
        ],
        vertexai: [
            { id: 'vertexai_auth_mode', label: 'Chế độ xác thực Vertex AI', type: 'select' },
            { id: 'api_key_vertexai', label: 'Vertex AI API Key', type: 'password', placeholder: 'Nhập API Key...' },
            { id: 'vertexai_express_project_id', label: 'Project ID', type: 'text', placeholder: 'my-gcp-project' },
            { id: 'vertexai_region', label: 'Khu vực (Region)', type: 'text', placeholder: 'us-central1' },
        ],
        workers_ai: [
            { id: 'workers_ai_account_id', label: 'Cloudflare Account ID', type: 'text', placeholder: 'Nhập Account ID...' },
            { id: 'api_key_workers_ai', label: 'Cloudflare API Token', type: 'password', placeholder: 'Nhập API Token...' },
        ],
        siliconflow: [
            { id: 'siliconflow_endpoint', label: 'Endpoint SiliconFlow', type: 'select' },
            { id: 'api_key_siliconflow', label: 'SiliconFlow API Key', type: 'password', placeholder: 'Nhập API Key...' },
        ],
        minimax: [
            { id: 'minimax_endpoint', label: 'Endpoint MiniMax', type: 'select' },
            { id: 'api_key_minimax', label: 'MiniMax API Key', type: 'password', placeholder: 'Nhập API Key...' },
        ],
        pollinations: [
            { id: 'pollinations_endpoint', label: 'Endpoint Pollinations', type: 'select' },
            { id: 'api_key_pollinations', label: 'Pollinations API Key', type: 'password', placeholder: 'Nhập API Key...' },
        ],
        zai: [
            { id: 'zai_endpoint', label: 'Endpoint Z.AI', type: 'select' },
            { id: 'api_key_zai', label: 'Z.AI API Key', type: 'password', placeholder: 'Nhập API Key...' },
        ],
    };

    let rootEl = null;
    let providerSelectEl = null;
    let profileSelectEl = null;
    let importFileInputEl = null;
    let fieldsCardEl = null;
    let loadModelsBtn = null;
    let modelFieldWrap = null;
    let modelSelectEl = null;
    let findModelBtn = null;
    let testModelBtn = null;
    let statusEl = null;
    let applyBtn = null;

    let testingNow = false;
    let refreshTimer = null;
    let statusOverride = null;
    let lastRenderedKey = '';

    function getEl(id) {
        return document.getElementById(id);
    }

    function setHidden(el, shouldHide) {
        if (el && el.hidden !== shouldHide) {
            el.hidden = shouldHide;
        }
    }

    function redactSecrets(text) {
        return String(text || '')
            .replace(/Bearer\s+[A-Za-z0-9._\-+/=]{8,}/gi, 'Bearer [ĐÃ ẨN]')
            .replace(/\b(sk-[A-Za-z0-9_\-]{10,}|AIza[0-9A-Za-z_\-]{15,}|gsk_[A-Za-z0-9_\-]{10,}|xai-[A-Za-z0-9_\-]{10,})\b/g, '[KHÓA ĐÃ ẨN]');
    }

    function selectedOptionText(selectEl) {
        if (!selectEl) return '';
        const opt = selectEl.options && selectEl.selectedIndex >= 0
            ? selectEl.options[selectEl.selectedIndex]
            : null;
        return opt ? (opt.textContent || opt.value || '').trim() : (selectEl.value || '').trim();
    }

    function applyNativeValue(el, value) {
        if (!el) return;
        el.value = value;
        el.dispatchEvent(new Event('input', { bubbles: true }));
        el.dispatchEvent(new Event('change', { bubbles: true }));
        if (window.jQuery) {
            try { window.jQuery(el).val(value).trigger('change'); } catch (_) {}
        }
    }

    function triggerNativeClick(el) {
        if (!el) return false;
        try { el.click(); } catch (_) {}
        return true;
    }

    function computeOptionsSignature(source, emptyLabel) {
        const parts = [];
        const hasEmpty = Array.from(source.options || []).some(o => o.value === '');
        if (emptyLabel && !hasEmpty) {
            parts.push('::' + emptyLabel + '::0');
        }
        Array.from(source.options || []).forEach(o => {
            parts.push(o.value + '::' + (o.textContent || o.value || '').trim() + '::' + (o.disabled ? '1' : '0'));
        });
        return parts.join('\n');
    }

    function syncSelectOptions(target, source, emptyLabel) {
        if (!target || !source) return;
        const currentVal = source.value;
        const nextSig = computeOptionsSignature(source, emptyLabel);
        if (target.dataset.stAsOptSig !== nextSig) {
            const frag = document.createDocumentFragment();
            if (emptyLabel && !Array.from(source.options || []).some(o => o.value === '')) {
                const opt = document.createElement('option');
                opt.value = '';
                opt.textContent = emptyLabel;
                frag.appendChild(opt);
            }
            Array.from(source.options || []).forEach(srcOpt => {
                const opt = document.createElement('option');
                opt.value = srcOpt.value;
                opt.textContent = (srcOpt.textContent || srcOpt.value || '').trim();
                opt.disabled = srcOpt.disabled;
                frag.appendChild(opt);
            });
            target.replaceChildren(frag);
            target.dataset.stAsOptSig = nextSig;
        }
        if (target.value !== currentVal) {
            target.value = currentVal;
        }
    }

    function getActiveChatSource() {
        return getEl('chat_completion_source')?.value || 'openai';
    }

    function findActiveNativeModelSelect() {
        const src = getActiveChatSource();
        const sel = MODEL_SELECT_MAP[src];
        if (sel) {
            const el = document.querySelector(sel);
            if (el) return el;
        }
        return getEl('model_openai_select') || null;
    }

    function findActiveConnectButton() {
        return getEl('api_button_openai') || getEl('api_button');
    }

    function getConnectionState() {
        const indicator = getEl('online_status_indicator') || document.querySelector('.online_status_indicator');
        const statusTextEl = getEl('online_status_text') || getEl('api_status_text');
        const rawText = (statusTextEl?.textContent || '').trim();
        const lower = rawText.toLowerCase();
        if (indicator?.classList.contains('online') || (rawText && !/not connected|no connection|chưa kết nối|disconnected|offline/i.test(lower))) {
            return { kind: 'ok', text: rawText ? ('Đã kết nối: ' + rawText) : 'Đã kết nối' };
        }
        if (/connecting|đang kết nối/i.test(lower)) {
            return { kind: '', text: 'Đang kết nối...' };
        }
        return { kind: '', text: 'Chưa kết nối' };
    }

    function setStatus(kind, text, temporary = false) {
        if (!statusEl) return;
        statusOverride = temporary ? { kind, text } : null;
        const clean = redactSecrets(text || '');
        if ((statusEl.dataset.kind || '') !== (kind || '')) {
            statusEl.dataset.kind = kind || '';
        }
        if (statusEl.textContent !== clean) {
            statusEl.textContent = clean;
        }
    }

    function updateStatusOnly() {
        if (statusOverride || !statusEl) return;
        const conn = getConnectionState();
        if ((statusEl.dataset.kind || '') !== (conn.kind || '')) {
            statusEl.dataset.kind = conn.kind || '';
        }
        if (statusEl.textContent !== conn.text) {
            statusEl.textContent = conn.text;
        }
    }

    function buildBoundField(spec) {
        const nativeEl = getEl(spec.id);
        if (!nativeEl) return null;

        const wrap = document.createElement('div');
        wrap.className = 'st-as-field';

        const label = document.createElement('label');
        label.className = 'st-as-label';
        label.setAttribute('aria-hidden', 'true');
        label.textContent = spec.label;
        wrap.appendChild(label);

        if (spec.type === 'select' || nativeEl.tagName === 'SELECT') {
            const sel = document.createElement('select');
            sel.setAttribute('aria-label', spec.label);
            syncSelectOptions(sel, nativeEl);
            sel.addEventListener('change', () => {
                applyNativeValue(nativeEl, sel.value);
                scheduleRefresh();
            });
            wrap.appendChild(sel);
        } else {
            const inp = document.createElement('input');
            inp.type = spec.type || 'text';
            inp.setAttribute('aria-label', spec.label);
            inp.value = nativeEl.value || '';
            const nativePh = (nativeEl.getAttribute('placeholder') || '').trim();
            if (spec.type === 'password' && /saved|stored|đã lưu/i.test(nativePh)) {
                inp.placeholder = 'Đã lưu khóa (nhập mới để thay đổi)';
            } else {
                inp.placeholder = spec.placeholder || nativePh || '';
            }
            if (spec.type === 'password') {
                inp.autocomplete = 'off';
            }
            inp.addEventListener('input', () => {
                nativeEl.value = inp.value;
                nativeEl.dispatchEvent(new Event('input', { bubbles: true }));
            });
            inp.addEventListener('change', () => {
                applyNativeValue(nativeEl, inp.value);
            });
            wrap.appendChild(inp);
        }
        return wrap;
    }

    function renderProviderFields() {
        if (!fieldsCardEl) return;
        fieldsCardEl.textContent = '';

        const source = getActiveChatSource();
        const specs = PROVIDER_EXTRA_FIELDS[source];
        if (specs) {
            specs.forEach(spec => {
                const node = buildBoundField(spec);
                if (node) fieldsCardEl.appendChild(node);
            });
        } else {
            const providerName = selectedOptionText(getEl('chat_completion_source')) || source;
            const keyField = buildBoundField({
                id: 'api_key_' + source,
                label: 'API Key (' + providerName + ')',
                type: 'password',
                placeholder: 'Nhập API Key...',
            });
            if (keyField) fieldsCardEl.appendChild(keyField);
        }

        setHidden(fieldsCardEl, fieldsCardEl.childElementCount === 0);
    }

    function syncModelSelect() {
        const nativeModel = findActiveNativeModelSelect();
        if (!modelFieldWrap || !modelSelectEl) return;
        if (!nativeModel) {
            setHidden(modelFieldWrap, true);
            return;
        }
        setHidden(modelFieldWrap, false);
        syncSelectOptions(modelSelectEl, nativeModel);
        if (findModelBtn) {
            setHidden(findModelBtn, (nativeModel.options?.length || 0) < 2 && getActiveChatSource() !== 'custom');
        }
    }

    function hideNativeDocLinks(block) {
        if (!block) return;
        block.querySelectorAll('a[href^="http"], a.notes-link, a.topRightInset').forEach(a => {
            if (a.closest('#' + ROOT_ID)) return;
            if (!a.hidden) a.hidden = true;
            if (a.getAttribute('aria-hidden') !== 'true') a.setAttribute('aria-hidden', 'true');
            if (a.tabIndex !== -1) a.tabIndex = -1;
        });
    }

    function refreshAll(forceRebuild = false) {
        const block = getEl('rm_api_block');
        if (!block || !rootEl) return;

        if (!block.classList.contains('st-as-active')) {
            block.classList.add('st-as-active');
        }

        const sourceSelect = getEl('chat_completion_source');
        if (providerSelectEl && sourceSelect) {
            syncSelectOptions(providerSelectEl, sourceSelect);
        }

        const profileNative = getEl('connection_profiles');
        if (profileSelectEl) {
            if (profileNative && profileNative.options && profileNative.options.length > 0) {
                setHidden(profileSelectEl, false);
                syncSelectOptions(profileSelectEl, profileNative, '-- Chọn cấu hình đã lưu --');
            } else {
                setHidden(profileSelectEl, true);
            }
        }

        const renderKey = getActiveChatSource();
        if (forceRebuild || renderKey !== lastRenderedKey) {
            lastRenderedKey = renderKey;
            renderProviderFields();
        }

        syncModelSelect();
        updateStatusOnly();
    }

    function scheduleRefresh(forceRebuild = false) {
        if (refreshTimer) clearTimeout(refreshTimer);
        refreshTimer = setTimeout(() => {
            refreshTimer = null;
            refreshAll(forceRebuild);
        }, 120);
    }

    function readLatestToast() {
        const toasts = Array.from(document.querySelectorAll('#toast-container .toast'));
        if (!toasts.length) return null;
        const last = toasts[toasts.length - 1];
        const title = (last.querySelector('.toast-title')?.textContent || '').trim();
        const msg = (last.querySelector('.toast-message')?.textContent || '').trim();
        return {
            text: [title, msg].filter(Boolean).join(': '),
            isError: last.classList.contains('toast-error') || last.classList.contains('toast-warning'),
            isSuccess: last.classList.contains('toast-success'),
        };
    }

    function handleConnectAndLoadModels() {
        const btn = findActiveConnectButton();
        if (!btn) {
            setStatus('err', 'Không tìm thấy nút kết nối API.', true);
            return;
        }
        setStatus('', 'Đang kết nối và tải danh sách mô hình...', true);
        triggerNativeClick(btn);
        setTimeout(() => { statusOverride = null; refreshAll(false); }, 900);
        setTimeout(() => { statusOverride = null; refreshAll(false); }, 2500);
    }

    function handleTestModel() {
        if (testingNow) return;
        const targetBtn = getEl('test_api_button') || findActiveConnectButton();
        if (!targetBtn) {
            setStatus('err', 'Không tìm thấy nút kiểm tra mô hình.', true);
            return;
        }
        testingNow = true;
        if (testModelBtn) testModelBtn.disabled = true;
        const startedAt = performance.now();
        const beforeToast = readLatestToast()?.text || '';
        setStatus('', 'Đang gửi yêu cầu kiểm tra mô hình...', true);
        triggerNativeClick(targetBtn);

        let settled = false;
        const finish = (kind, msg) => {
            if (settled) return;
            settled = true;
            testingNow = false;
            if (testModelBtn) testModelBtn.disabled = false;
            const elapsed = Math.max(1, Math.round(performance.now() - startedAt));
            setStatus(kind, msg + ' (' + elapsed + ' ms)', true);
            syncModelSelect();
        };

        const startedWall = Date.now();
        const poll = () => {
            if (settled) return;
            const toast = readLatestToast();
            if (toast && toast.text && toast.text !== beforeToast) {
                if (toast.isError) {
                    finish('err', 'Kiểm tra thất bại: ' + toast.text);
                    return;
                }
                if (toast.isSuccess) {
                    finish('ok', 'Kiểm tra thành công: ' + toast.text);
                    return;
                }
            }
            if (Date.now() - startedWall > 15000) {
                const conn = getConnectionState();
                if (conn.kind === 'ok') {
                    finish('ok', conn.text);
                } else {
                    finish('err', 'Hết thời gian chờ phản hồi kiểm tra. Hãy kiểm tra khóa API hoặc bảng gỡ lỗi.');
                }
                return;
            }
            setTimeout(poll, 250);
        };
        setTimeout(poll, 350);
    }

    function getStContext() {
        try {
            return window.SillyTavern?.getContext?.() || null;
        } catch (_) {
            return null;
        }
    }

    function getConnectionProfilesList() {
        const ctx = getStContext();
        const list = ctx?.extensionSettings?.connectionManager?.profiles;
        return Array.isArray(list) ? list : [];
    }

    function exportProfilesJson() {
        const profiles = getConnectionProfilesList();
        if (!profiles.length) {
            setStatus('err', 'Chưa có cấu hình kết nối nào để xuất.', true);
            return;
        }
        const payload = JSON.stringify({ version: 1, profiles }, null, 2);
        try {
            const blob = new Blob([payload], { type: 'application/json' });
            const url = URL.createObjectURL(blob);
            const a = document.createElement('a');
            a.href = url;
            a.download = 'sillytavern-connection-profiles.json';
            document.body.appendChild(a);
            a.click();
            a.remove();
            setTimeout(() => URL.revokeObjectURL(url), 2000);
            setStatus('ok', 'Đã xuất ' + profiles.length + ' cấu hình kết nối ra tệp JSON.', true);
        } catch (err) {
            setStatus('err', 'Không thể xuất cấu hình: ' + (err?.message || String(err)), true);
        }
    }

    function handleImportProfilesFile(event) {
        const file = event?.target?.files?.[0];
        if (!file) return;
        event.target.value = '';
        const reader = new FileReader();
        reader.onload = () => {
            try {
                const parsed = JSON.parse(String(reader.result || ''));
                const incoming = Array.isArray(parsed)
                    ? parsed
                    : (Array.isArray(parsed?.profiles) ? parsed.profiles : (parsed && typeof parsed === 'object' && parsed.name ? [parsed] : []));
                if (!incoming.length) {
                    setStatus('err', 'Tệp JSON không chứa danh sách cấu hình kết nối hợp lệ.', true);
                    return;
                }
                const ctx = getStContext();
                if (!ctx?.extensionSettings) {
                    setStatus('err', 'Chưa tải xong SillyTavern để nhập cấu hình.', true);
                    return;
                }
                if (!ctx.extensionSettings.connectionManager) {
                    ctx.extensionSettings.connectionManager = { profiles: [], selectedProfile: null };
                }
                if (!Array.isArray(ctx.extensionSettings.connectionManager.profiles)) {
                    ctx.extensionSettings.connectionManager.profiles = [];
                }
                const target = ctx.extensionSettings.connectionManager.profiles;
                let count = 0;
                incoming.forEach(item => {
                    if (!item || typeof item !== 'object' || !item.name) return;
                    const clone = Object.assign({}, item);
                    if (!clone.id) {
                        clone.id = (window.crypto?.randomUUID?.() || ('prof-' + Date.now() + '-' + Math.random().toString(36).slice(2, 8)));
                    }
                    const idx = target.findIndex(p => p.id === clone.id || p.name === clone.name);
                    if (idx >= 0) target[idx] = clone;
                    else target.push(clone);
                    count++;
                });
                if (!count) {
                    setStatus('err', 'Không có cấu hình hợp lệ nào trong tệp JSON.', true);
                    return;
                }
                if (typeof ctx.saveSettingsDebounced === 'function') {
                    ctx.saveSettingsDebounced();
                }
                const nativeProf = getEl('connection_profiles');
                if (nativeProf) {
                    const currentVal = nativeProf.value;
                    nativeProf.innerHTML = '';
                    const noneOpt = document.createElement('option');
                    noneOpt.value = '';
                    noneOpt.textContent = '<None>';
                    nativeProf.appendChild(noneOpt);
                    target.slice().sort((a, b) => String(a.name).localeCompare(String(b.name))).forEach(p => {
                        const opt = document.createElement('option');
                        opt.value = p.id;
                        opt.textContent = p.name;
                        nativeProf.appendChild(opt);
                    });
                    nativeProf.value = currentVal;
                }
                refreshAll(false);
                setStatus('ok', 'Đã nhập ' + count + ' cấu hình kết nối từ JSON.', true);
            } catch (err) {
                setStatus('err', 'Lỗi đọc tệp JSON: ' + (err?.message || String(err)), true);
            }
        };
        reader.readAsText(file);
    }

    function openDialog(buildFn) {
        const existing = document.querySelector('.st-as-dialog');
        if (existing) existing.remove();
        const dialog = document.createElement('dialog');
        dialog.className = 'st-as-dialog';
        const close = () => {
            try { dialog.close(); } catch (_) {}
            dialog.remove();
        };
        dialog.addEventListener('cancel', close);
        buildFn(dialog, close);
        document.body.appendChild(dialog);
        if (typeof dialog.showModal === 'function') {
            dialog.showModal();
        } else {
            dialog.setAttribute('open', '');
        }
        return dialog;
    }

    function openModelPicker() {
        const nativeModel = findActiveNativeModelSelect();
        const customInput = getActiveChatSource() === 'custom' ? getEl('custom_model_id') : null;
        if (!nativeModel && !customInput) {
            setStatus('err', 'Chưa có danh sách mô hình. Hãy bấm Kết nối & Tải mô hình trước.', true);
            return;
        }

        openDialog((dialog, close) => {
            const title = document.createElement('h3');
            title.textContent = 'Tìm và chọn mô hình';
            dialog.appendChild(title);

            if (nativeModel) {
                const allOptions = Array.from(nativeModel.options || []).map(opt => ({
                    value: opt.value,
                    label: (opt.textContent || opt.value || '').trim(),
                }));

                const searchInput = document.createElement('input');
                searchInput.type = 'search';
                searchInput.placeholder = 'Lọc theo tên hoặc mã mô hình...';
                searchInput.setAttribute('aria-label', 'Tìm kiếm mô hình');
                dialog.appendChild(searchInput);

                const countEl = document.createElement('div');
                countEl.className = 'st-as-count';
                dialog.appendChild(countEl);

                const listEl = document.createElement('div');
                listEl.className = 'st-as-list';
                dialog.appendChild(listEl);

                const renderList = (query) => {
                    const q = (query || '').trim().toLowerCase();
                    const matches = q
                        ? allOptions.filter(o => o.label.toLowerCase().includes(q) || o.value.toLowerCase().includes(q))
                        : allOptions;
                    const visible = matches.slice(0, 80);
                    countEl.textContent = matches.length > 80
                        ? ('Hiển thị 80 / ' + matches.length + ' mô hình phù hợp.')
                        : ('Tìm thấy ' + matches.length + ' mô hình.');

                    listEl.textContent = '';
                    visible.forEach(item => {
                        const btn = document.createElement('button');
                        btn.type = 'button';
                        btn.textContent = item.label || item.value;
                        if (item.value === nativeModel.value) {
                            btn.setAttribute('aria-current', 'true');
                        }
                        btn.addEventListener('click', () => {
                            applyNativeValue(nativeModel, item.value);
                            setStatus('ok', 'Đã chọn mô hình: ' + (item.label || item.value), true);
                            syncModelSelect();
                            close();
                        });
                        listEl.appendChild(btn);
                    });
                };

                searchInput.addEventListener('input', () => renderList(searchInput.value));
                renderList('');
                setTimeout(() => searchInput.focus(), 50);
            }

            const closeBtn = document.createElement('button');
            closeBtn.type = 'button';
            closeBtn.className = 'st-as-full';
            closeBtn.textContent = 'Đóng';
            closeBtn.addEventListener('click', close);
            dialog.appendChild(closeBtn);
        });
    }

    function openPostProcessingDialog() {
        const selectEl = getEl('custom_prompt_post_processing');
        if (!selectEl) {
            setStatus('err', 'Không tìm thấy mục Hậu xử lý lời nhắc.', true);
            return;
        }
        openDialog((dialog, close) => {
            const title = document.createElement('h3');
            title.textContent = 'Hậu xử lý lời nhắc (Prompt Post-Processing)';
            dialog.appendChild(title);

            const list = document.createElement('div');
            list.className = 'st-as-list';
            Array.from(selectEl.options || []).forEach(opt => {
                const btn = document.createElement('button');
                btn.type = 'button';
                btn.textContent = (opt.textContent || opt.value || 'Mặc định').trim();
                if (opt.value === selectEl.value) {
                    btn.setAttribute('aria-current', 'true');
                }
                btn.addEventListener('click', () => {
                    applyNativeValue(selectEl, opt.value);
                    setStatus('ok', 'Đã đặt hậu xử lý lời nhắc: ' + btn.textContent, true);
                    close();
                });
                list.appendChild(btn);
            });
            dialog.appendChild(list);

            const closeBtn = document.createElement('button');
            closeBtn.type = 'button';
            closeBtn.className = 'st-as-full';
            closeBtn.textContent = 'Đóng';
            closeBtn.addEventListener('click', close);
            dialog.appendChild(closeBtn);
        });
    }

    function openOptionsMenu() {
        openDialog((dialog, close) => {
            const title = document.createElement('h3');
            title.textContent = 'Tùy chọn khác';
            dialog.appendChild(title);

            const list = document.createElement('div');
            list.className = 'st-as-list';

            const addItem = (label, handler, disabled = false) => {
                const btn = document.createElement('button');
                btn.type = 'button';
                btn.textContent = label;
                btn.disabled = disabled;
                btn.addEventListener('click', () => {
                    close();
                    handler();
                });
                list.appendChild(btn);
            };

            const profileNative = getEl('connection_profiles');
            const hasSelectedProfile = Boolean(profileNative && profileNative.value);

            const createProfile = getEl('create_connection_profile');
            const updateProfile = getEl('update_connection_profile');
            const editProfile = getEl('edit_connection_profile');
            const reloadProfile = getEl('reload_connection_profile');
            const deleteProfile = getEl('delete_connection_profile');

            if (createProfile) {
                addItem('Lưu thành cấu hình mới', () => {
                    triggerNativeClick(createProfile);
                    setTimeout(() => refreshAll(false), 600);
                });
            }
            if (updateProfile) {
                addItem('Cập nhật cấu hình đang chọn', () => {
                    triggerNativeClick(updateProfile);
                    setTimeout(() => refreshAll(false), 600);
                }, !hasSelectedProfile);
            }
            if (editProfile) {
                addItem('Sửa / Đổi tên cấu hình', () => {
                    triggerNativeClick(editProfile);
                    setTimeout(() => refreshAll(false), 600);
                }, !hasSelectedProfile);
            }
            if (reloadProfile) {
                addItem('Tải lại cấu hình', () => {
                    triggerNativeClick(reloadProfile);
                    setTimeout(() => refreshAll(true), 600);
                }, !hasSelectedProfile);
            }

            addItem('Nhập cấu hình (JSON)', () => importFileInputEl?.click());
            addItem('Xuất cấu hình (JSON)', exportProfilesJson, getConnectionProfilesList().length === 0);

            if (deleteProfile) {
                addItem('Xóa cấu hình đang chọn', () => {
                    triggerNativeClick(deleteProfile);
                    setTimeout(() => refreshAll(false), 600);
                }, !hasSelectedProfile);
            }

            const postProc = getEl('custom_prompt_post_processing');
            if (postProc) {
                const currentPostProc = selectedOptionText(postProc) || 'None';
                addItem('Hậu xử lý lời nhắc: ' + currentPostProc, openPostProcessingDialog);
            }

            dialog.appendChild(list);

            const closeBtn = document.createElement('button');
            closeBtn.type = 'button';
            closeBtn.className = 'st-as-full';
            closeBtn.textContent = 'Đóng';
            closeBtn.addEventListener('click', close);
            dialog.appendChild(closeBtn);
        });
    }

    function ensureChatCompletionDefault() {
        const mainApi = getEl('main_api');
        if (mainApi && mainApi.value !== 'openai') {
            applyNativeValue(mainApi, 'openai');
        }
    }

    function mount() {
        const block = getEl('rm_api_block');
        if (!block) return false;
        if (getEl(ROOT_ID)) {
            refreshAll(false);
            return true;
        }

        ensureChatCompletionDefault();
        hideNativeDocLinks(block);

        rootEl = document.createElement('section');
        rootEl.id = ROOT_ID;
        rootEl.setAttribute('aria-label', 'Thiết lập API');

        const heading = document.createElement('h2');
        heading.textContent = 'Thiết lập API';
        rootEl.appendChild(heading);

        const toolbar = document.createElement('div');
        toolbar.className = 'st-as-toolbar';

        providerSelectEl = document.createElement('select');
        providerSelectEl.id = 'st-as-provider';
        providerSelectEl.setAttribute('aria-label', 'Nhà cung cấp API');
        providerSelectEl.addEventListener('change', () => {
            ensureChatCompletionDefault();
            const src = getEl('chat_completion_source');
            if (src) applyNativeValue(src, providerSelectEl.value);
            statusOverride = null;
            refreshAll(true);
        });

        const optionsBtn = document.createElement('button');
        optionsBtn.id = 'st-as-options';
        optionsBtn.type = 'button';
        optionsBtn.textContent = 'Tùy chọn khác';
        optionsBtn.addEventListener('click', openOptionsMenu);

        toolbar.append(providerSelectEl, optionsBtn);
        rootEl.appendChild(toolbar);

        profileSelectEl = document.createElement('select');
        profileSelectEl.id = 'st-as-profile';
        profileSelectEl.setAttribute('aria-label', 'Chọn cấu hình đã lưu');
        profileSelectEl.hidden = true;
        profileSelectEl.addEventListener('change', () => {
            const nativeProf = getEl('connection_profiles');
            if (nativeProf) applyNativeValue(nativeProf, profileSelectEl.value);
            statusOverride = null;
            scheduleRefresh(true);
        });
        rootEl.appendChild(profileSelectEl);

        importFileInputEl = document.createElement('input');
        importFileInputEl.type = 'file';
        importFileInputEl.accept = '.json,application/json';
        importFileInputEl.hidden = true;
        importFileInputEl.setAttribute('aria-label', 'Nhập tệp cấu hình API JSON');
        importFileInputEl.addEventListener('change', handleImportProfilesFile);
        rootEl.appendChild(importFileInputEl);

        fieldsCardEl = document.createElement('div');
        fieldsCardEl.className = 'st-as-card';
        rootEl.appendChild(fieldsCardEl);

        loadModelsBtn = document.createElement('button');
        loadModelsBtn.id = 'st-as-load-models';
        loadModelsBtn.type = 'button';
        loadModelsBtn.className = 'st-as-full';
        loadModelsBtn.textContent = 'Kết nối & Tải mô hình';
        loadModelsBtn.addEventListener('click', handleConnectAndLoadModels);
        rootEl.appendChild(loadModelsBtn);

        modelFieldWrap = document.createElement('div');
        modelFieldWrap.className = 'st-as-card';

        const modelLabel = document.createElement('label');
        modelLabel.className = 'st-as-label';
        modelLabel.setAttribute('aria-hidden', 'true');
        modelLabel.textContent = 'Chọn mô hình';
        modelFieldWrap.appendChild(modelLabel);

        modelSelectEl = document.createElement('select');
        modelSelectEl.id = 'st-as-model';
        modelSelectEl.setAttribute('aria-label', 'Chọn mô hình');
        modelSelectEl.addEventListener('change', () => {
            const nativeModel = findActiveNativeModelSelect();
            if (nativeModel) applyNativeValue(nativeModel, modelSelectEl.value);
            setStatus('ok', 'Đã chọn mô hình: ' + selectedOptionText(modelSelectEl), true);
        });
        modelFieldWrap.appendChild(modelSelectEl);

        const modelActions = document.createElement('div');
        modelActions.className = 'st-as-model-actions';

        findModelBtn = document.createElement('button');
        findModelBtn.type = 'button';
        findModelBtn.textContent = 'Tìm mô hình';
        findModelBtn.addEventListener('click', openModelPicker);

        testModelBtn = document.createElement('button');
        testModelBtn.type = 'button';
        testModelBtn.textContent = 'Kiểm tra mô hình';
        testModelBtn.addEventListener('click', handleTestModel);

        modelActions.append(findModelBtn, testModelBtn);
        modelFieldWrap.appendChild(modelActions);
        rootEl.appendChild(modelFieldWrap);

        statusEl = document.createElement('div');
        statusEl.className = 'st-as-status';
        statusEl.setAttribute('role', 'status');
        statusEl.setAttribute('aria-live', 'polite');
        statusEl.textContent = 'Chưa kết nối';
        rootEl.appendChild(statusEl);

        const footer = document.createElement('div');
        footer.className = 'st-as-footer';
        applyBtn = document.createElement('button');
        applyBtn.type = 'button';
        applyBtn.className = 'st-as-primary';
        applyBtn.textContent = 'Áp dụng';
        applyBtn.addEventListener('click', () => {
            handleConnectAndLoadModels();
        });
        footer.appendChild(applyBtn);
        rootEl.appendChild(footer);

        block.insertBefore(rootEl, block.firstChild);
        block.classList.add('st-as-active');

        block.addEventListener('change', e => {
            if (e.target && e.target.closest('#' + ROOT_ID)) return;
            scheduleRefresh(false);
        }, true);

        const statusTarget = getEl('online_status_text') || getEl('online_status_indicator');
        if (statusTarget && statusTarget !== block && !statusTarget.contains(rootEl)) {
            const statusObserver = new MutationObserver(() => updateStatusOnly());
            statusObserver.observe(statusTarget, {
                childList: true,
                subtree: true,
                characterData: true,
                attributes: true,
                attributeFilter: ['class'],
            });
        }

        refreshAll(true);
        setTimeout(() => refreshAll(false), 1200);
        return true;
    }

    function boot(attempt = 0) {
        if (mount()) return;
        if (attempt < 40) {
            setTimeout(() => boot(attempt + 1), 250);
        }
    }

    window.__stApiStudio = {
        refresh: () => refreshAll(true),
        openModelPicker,
        testModel: handleTestModel,
    };

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', () => boot(0), { once: true });
    } else {
        boot(0);
    }
})();
