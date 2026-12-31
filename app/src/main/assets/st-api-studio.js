(() => {
    'use strict';
    if (window.__stApiStudio) return;

    const ROOT_ID = 'st-api-studio';
    const MODEL_SELECT_CANDIDATES = [
        '#model_openai_select',
        '#model_claude_select',
        '#model_openrouter_select',
        '#model_google_select',
        '#model_vertexai_select',
        '#model_deepseek_select',
        '#model_mistralai_select',
        '#model_groq_select',
        '#model_cohere_select',
        '#model_perplexity_select',
        '#model_xai_select',
        '#model_ai21_select',
        '#model_aimlapi_select',
        '#model_nanogpt_select',
        '#model_moonshot_select',
        '#model_fireworks_select',
        '#model_cometapi_select',
        '#model_azure_openai_select',
        '#model_electronhub_select',
        '#model_chutes_select',
        '#model_siliconflow_select',
        '#model_zai_select',
        '#model_pollinations_select',
        '#model_custom_select',
    ];

    const CONNECT_BUTTON_CANDIDATES = [
        '#api_button_openai',
        '#api_button_textgenerationwebui',
        '#api_button_novel',
        '#api_button_horde',
        '#api_button',
    ];

    const LABEL_MAP = {
        '#main_api': 'Loại API chính',
        '#chat_completion_source': 'Nhà cung cấp Chat Completion',
        '#textgenerationwebui_api_type': 'Loại máy chủ Text Completion',
        '#api_key_openai': 'Khóa API OpenAI',
        '#api_key_claude': 'Khóa API Claude',
        '#api_key_makersuite': 'Khóa API Google AI Studio',
        '#api_key_openrouter': 'Khóa API OpenRouter',
        '#api_key_deepseek': 'Khóa API DeepSeek',
        '#api_key_mistralai': 'Khóa API Mistral',
        '#api_key_groq': 'Khóa API Groq',
        '#api_key_xai': 'Khóa API xAI',
        '#api_key_custom': 'Khóa API tùy chỉnh',
        '#custom_api_url': 'Địa chỉ URL API tùy chỉnh',
        '#custom_model_id': 'Mã mô hình tùy chỉnh',
        '#api_button_openai': 'Kết nối Chat Completion',
        '#api_button_textgenerationwebui': 'Kết nối Text Completion',
        '#api_button_novel': 'Kết nối NovelAI',
        '#api_button': 'Kết nối API',
        '#test_api_button': 'Kiểm tra kết nối API',
        '#connection_profiles': 'Hồ sơ kết nối',
    };

    let rootEl = null;
    let badgeEl = null;
    let metaEl = null;
    let testResultEl = null;
    let connectBtn = null;
    let testBtn = null;
    let modelPickerBtn = null;
    let profilesBtn = null;
    let refreshTimer = null;
    let testingNow = false;

    function isVisible(el) {
        if (!el || !el.isConnected) return false;
        const style = window.getComputedStyle(el);
        if (style.display === 'none' || style.visibility === 'hidden') return false;
        const rect = el.getBoundingClientRect();
        return rect.width > 0 || rect.height > 0 || el.offsetParent !== null;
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

    function findActiveModelControl() {
        const block = document.getElementById('rm_api_block');
        if (!block) return null;

        const source = document.getElementById('chat_completion_source')?.value || '';
        if (source === 'custom') {
            const customSelect = document.getElementById('model_custom_select');
            if (customSelect && isVisible(customSelect) && customSelect.options && customSelect.options.length > 0) {
                return { kind: 'select', el: customSelect, customInput: document.getElementById('custom_model_id') };
            }
            const customInput = document.getElementById('custom_model_id');
            if (customInput) {
                return { kind: 'input', el: customInput, customInput };
            }
        }

        const directMap = {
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
            azure_openai: '#model_azure_openai_select',
            electronhub: '#model_electronhub_select',
            chutes: '#model_chutes_select',
            siliconflow: '#model_siliconflow_select',
            zai: '#model_zai_select',
            pollinations: '#model_pollinations_select',
        };

        const mappedSelector = directMap[source];
        if (mappedSelector) {
            const el = document.querySelector(mappedSelector);
            if (el && isVisible(el)) return { kind: 'select', el };
        }

        for (const sel of MODEL_SELECT_CANDIDATES) {
            const el = document.querySelector(sel);
            if (el && isVisible(el)) return { kind: 'select', el };
        }

        const anyVisible = Array.from(block.querySelectorAll('select[id*="model"]'))
            .find(el => isVisible(el) && el.id !== 'main_api');
        if (anyVisible) return { kind: 'select', el: anyVisible };

        const customInput = document.getElementById('custom_model_id');
        if (customInput && isVisible(customInput)) return { kind: 'input', el: customInput, customInput };
        return null;
    }

    function findActiveConnectButton() {
        for (const sel of CONNECT_BUTTON_CANDIDATES) {
            const el = document.querySelector(sel);
            if (el && isVisible(el)) return el;
        }
        const block = document.getElementById('rm_api_block');
        if (!block) return null;
        return Array.from(block.querySelectorAll('input[type="button"], button, .menu_button'))
            .find(el => isVisible(el) && /connect|kết nối/i.test(el.textContent || el.value || '')) || null;
    }

    function getConnectionState() {
        const indicator = document.getElementById('online_status_indicator')
            || document.querySelector('.online_status_indicator');
        const statusTextEl = document.getElementById('online_status_text')
            || document.getElementById('api_status_text');
        const rawText = (statusTextEl?.textContent || '').trim();
        const lower = rawText.toLowerCase();

        let state = 'disconnected';
        let label = 'Chưa kết nối';
        if (indicator?.classList.contains('online') || (rawText && !/not connected|no connection|chưa kết nối|disconnected|offline/i.test(lower))) {
            state = 'connected';
            label = rawText ? ('Đã kết nối: ' + rawText) : 'Đã kết nối';
        } else if (/connecting|đang kết nối/i.test(lower)) {
            state = 'connecting';
            label = 'Đang kết nối...';
        }
        return { state, label, rawText };
    }

    function enhanceNativeAccessibility(block) {
        for (const [selector, ariaLabel] of Object.entries(LABEL_MAP)) {
            const el = block.querySelector(selector);
            if (el && !el.getAttribute('aria-label')) {
                el.setAttribute('aria-label', ariaLabel);
            }
        }

        block.querySelectorAll('h3, h4, .title_restorable, .inline-drawer-header b, .inline-drawer-header strong').forEach(el => {
            if (el.closest('#' + ROOT_ID)) return;
            const text = (el.textContent || '').trim();
            if (!text) return;
            if (!el.getAttribute('role') && !/^H[1-6]$/.test(el.tagName)) {
                el.setAttribute('role', 'heading');
                el.setAttribute('aria-level', '3');
            }
        });
    }

    function refreshSummary() {
        if (!rootEl || !badgeEl || !metaEl) return;
        const block = document.getElementById('rm_api_block');
        if (block) enhanceNativeAccessibility(block);

        const mainApi = document.getElementById('main_api');
        const apiLabel = selectedOptionText(mainApi) || 'Chưa chọn';
        const isChatCompletion = mainApi?.value === 'openai';
        const sourceSelect = document.getElementById('chat_completion_source');
        const providerLabel = isChatCompletion
            ? (selectedOptionText(sourceSelect) || 'Chưa chọn')
            : apiLabel;

        const modelCtrl = findActiveModelControl();
        let modelLabel = 'Chưa chọn';
        if (modelCtrl?.kind === 'select') {
            modelLabel = selectedOptionText(modelCtrl.el) || modelCtrl.el.value || 'Chưa chọn';
        } else if (modelCtrl?.kind === 'input') {
            modelLabel = (modelCtrl.el.value || '').trim() || 'Chưa nhập mã mô hình';
        }

        const conn = getConnectionState();
        badgeEl.dataset.state = conn.state;
        badgeEl.textContent = conn.label;

        const profileSelect = document.getElementById('connection_profiles');
        const profileName = profileSelect ? selectedOptionText(profileSelect) : '';

        metaEl.textContent = '';
        const lines = [
            ['Loại API: ', apiLabel],
            ...(isChatCompletion ? [['Nhà cung cấp: ', providerLabel]] : []),
            ['Mô hình: ', modelLabel],
            ...(profileName ? [['Hồ sơ kết nối: ', profileName]] : []),
        ];
        lines.forEach(([k, v], idx) => {
            if (idx > 0) metaEl.appendChild(document.createElement('br'));
            const strong = document.createElement('strong');
            strong.textContent = k;
            metaEl.appendChild(strong);
            metaEl.appendChild(document.createTextNode(v));
        });

        if (profilesBtn) {
            profilesBtn.disabled = !profileSelect;
            profilesBtn.textContent = profileSelect ? 'Hồ sơ kết nối' : 'Hồ sơ (chưa bật)';
        }
    }

    function scheduleRefresh() {
        if (refreshTimer) clearTimeout(refreshTimer);
        refreshTimer = setTimeout(() => {
            refreshTimer = null;
            refreshSummary();
        }, 120);
    }

    function setTestMessage(kind, text) {
        if (!testResultEl) return;
        testResultEl.dataset.kind = kind || '';
        testResultEl.textContent = redactSecrets(text || '');
    }

    function readLatestToast() {
        const toasts = Array.from(document.querySelectorAll('#toast-container .toast'));
        if (!toasts.length) return null;
        const last = toasts[toasts.length - 1];
        const title = (last.querySelector('.toast-title')?.textContent || '').trim();
        const msg = (last.querySelector('.toast-message')?.textContent || '').trim();
        const isError = last.classList.contains('toast-error') || last.classList.contains('toast-warning');
        const isSuccess = last.classList.contains('toast-success');
        return {
            text: [title, msg].filter(Boolean).join(': '),
            isError,
            isSuccess,
        };
    }

    function triggerNativeClick(el) {
        if (!el) return false;
        try { el.click(); } catch (_) {}
        if (window.jQuery) {
            try { window.jQuery(el).trigger('click'); } catch (_) {}
        }
        return true;
    }

    function handleConnect() {
        const btn = findActiveConnectButton();
        if (!btn) {
            setTestMessage('err', 'Không tìm thấy nút Kết nối cho loại API hiện tại. Hãy kiểm tra phần cấu hình bên dưới.');
            return;
        }
        badgeEl.dataset.state = 'connecting';
        badgeEl.textContent = 'Đang kết nối...';
        setTestMessage('', 'Đang kết nối tới máy chủ API...');
        triggerNativeClick(btn);
        setTimeout(refreshSummary, 800);
        setTimeout(refreshSummary, 2200);
    }

    async function handleTestModel() {
        if (testingNow) return;
        const nativeTestBtn = document.getElementById('test_api_button');
        const fallbackConnect = findActiveConnectButton();
        const targetBtn = (nativeTestBtn && isVisible(nativeTestBtn)) ? nativeTestBtn : fallbackConnect;
        if (!targetBtn) {
            setTestMessage('err', 'Không tìm thấy nút kiểm tra hoặc kết nối API khả dụng.');
            return;
        }

        testingNow = true;
        if (testBtn) testBtn.disabled = true;
        const startedAt = performance.now();
        const beforeToast = readLatestToast()?.text || '';
        setTestMessage('', 'Đang gửi yêu cầu kiểm tra mô hình...');

        triggerNativeClick(targetBtn);

        let settled = false;
        const finish = (kind, msg) => {
            if (settled) return;
            settled = true;
            testingNow = false;
            if (testBtn) testBtn.disabled = false;
            const elapsed = Math.max(1, Math.round(performance.now() - startedAt));
            setTestMessage(kind, msg + ' (' + elapsed + ' ms)');
            refreshSummary();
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
                if (conn.state === 'connected') {
                    finish('ok', 'Đã kết nối: ' + (conn.rawText || 'API sẵn sàng'));
                } else {
                    finish('err', 'Hết thời gian chờ phản hồi kiểm tra. Hãy xem bảng gỡ lỗi (Console/Network) để biết chi tiết.');
                }
                return;
            }
            setTimeout(poll, 250);
        };
        setTimeout(poll, 350);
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

    function applySelectValue(selectEl, value) {
        selectEl.value = value;
        selectEl.dispatchEvent(new Event('input', { bubbles: true }));
        selectEl.dispatchEvent(new Event('change', { bubbles: true }));
        if (window.jQuery) {
            try { window.jQuery(selectEl).val(value).trigger('change'); } catch (_) {}
        }
    }

    function openModelPicker() {
        const ctrl = findActiveModelControl();
        if (!ctrl) {
            setTestMessage('err', 'Chưa tìm thấy danh sách mô hình cho nhà cung cấp hiện tại. Hãy bấm Kết nối trước để tải danh sách.');
            return;
        }

        openDialog((dialog, close) => {
            const title = document.createElement('h3');
            title.textContent = 'Tìm và chọn mô hình';
            dialog.appendChild(title);

            if (ctrl.kind === 'input' || ctrl.customInput) {
                const customInputEl = ctrl.customInput || ctrl.el;
                const manualLabel = document.createElement('div');
                manualLabel.className = 'st-as-count';
                manualLabel.textContent = 'Nhập trực tiếp mã mô hình tùy chỉnh:';
                dialog.appendChild(manualLabel);

                const manualBox = document.createElement('input');
                manualBox.type = 'text';
                manualBox.className = 'st-as-input';
                manualBox.value = customInputEl.value || '';
                manualBox.placeholder = 'Ví dụ: gemini-2.5-pro hoặc gpt-4o';
                manualBox.setAttribute('aria-label', 'Mã mô hình tùy chỉnh');
                dialog.appendChild(manualBox);

                const applyManualBtn = document.createElement('button');
                applyManualBtn.type = 'button';
                applyManualBtn.className = 'st-as-primary';
                applyManualBtn.textContent = 'Áp dụng mã mô hình này';
                applyManualBtn.style.width = '100%';
                applyManualBtn.style.marginBottom = '12px';
                applyManualBtn.addEventListener('click', () => {
                    customInputEl.value = manualBox.value.trim();
                    customInputEl.dispatchEvent(new Event('input', { bubbles: true }));
                    customInputEl.dispatchEvent(new Event('change', { bubbles: true }));
                    setTestMessage('ok', 'Đã đặt mô hình tùy chỉnh: ' + (customInputEl.value || '(trống)'));
                    refreshSummary();
                    close();
                });
                dialog.appendChild(applyManualBtn);
            }

            if (ctrl.kind === 'select') {
                const allOptions = Array.from(ctrl.el.options || []).map(opt => ({
                    value: opt.value,
                    label: (opt.textContent || opt.value || '').trim(),
                }));

                const searchInput = document.createElement('input');
                searchInput.type = 'search';
                searchInput.className = 'st-as-input';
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
                        ? ('Hiển thị 80 / ' + matches.length + ' mô hình phù hợp. Gõ thêm từ khóa để thu hẹp.')
                        : ('Tìm thấy ' + matches.length + ' mô hình.');

                    listEl.textContent = '';
                    visible.forEach(item => {
                        const btn = document.createElement('button');
                        btn.type = 'button';
                        btn.textContent = item.label || item.value;
                        if (item.value === ctrl.el.value) {
                            btn.setAttribute('aria-current', 'true');
                        }
                        btn.addEventListener('click', () => {
                            applySelectValue(ctrl.el, item.value);
                            setTestMessage('ok', 'Đã chọn mô hình: ' + (item.label || item.value));
                            refreshSummary();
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
            closeBtn.textContent = 'Đóng';
            closeBtn.style.width = '100%';
            closeBtn.addEventListener('click', close);
            dialog.appendChild(closeBtn);
        });
    }

    function openProfilesDialog() {
        const profileSelect = document.getElementById('connection_profiles');
        if (!profileSelect) {
            setTestMessage('', 'Tiện ích Hồ sơ kết nối (Connection Manager) hiện chưa được bật trong SillyTavern.');
            return;
        }

        openDialog((dialog, close) => {
            const title = document.createElement('h3');
            title.textContent = 'Hồ sơ kết nối';
            dialog.appendChild(title);

            const options = Array.from(profileSelect.options || []);
            const countEl = document.createElement('div');
            countEl.className = 'st-as-count';
            countEl.textContent = 'Đang chọn: ' + (selectedOptionText(profileSelect) || 'Chưa chọn');
            dialog.appendChild(countEl);

            const listEl = document.createElement('div');
            listEl.className = 'st-as-list';
            options.forEach(opt => {
                const btn = document.createElement('button');
                btn.type = 'button';
                btn.textContent = (opt.textContent || opt.value || '(Không tên)').trim();
                if (opt.value === profileSelect.value) {
                    btn.setAttribute('aria-current', 'true');
                }
                btn.addEventListener('click', () => {
                    applySelectValue(profileSelect, opt.value);
                    setTestMessage('ok', 'Đã chuyển hồ sơ kết nối: ' + btn.textContent);
                    refreshSummary();
                    close();
                });
                listEl.appendChild(btn);
            });
            dialog.appendChild(listEl);

            const actionRow = document.createElement('div');
            actionRow.className = 'st-as-row';

            const createNative = document.getElementById('connection_profile_create');
            const updateNative = document.getElementById('connection_profile_update');
            const deleteNative = document.getElementById('connection_profile_delete');

            if (createNative) {
                const b = document.createElement('button');
                b.type = 'button';
                b.className = 'st-as-primary';
                b.textContent = 'Tạo mới';
                b.addEventListener('click', () => {
                    close();
                    triggerNativeClick(createNative);
                });
                actionRow.appendChild(b);
            }
            if (updateNative) {
                const b = document.createElement('button');
                b.type = 'button';
                b.textContent = 'Cập nhật';
                b.addEventListener('click', () => {
                    close();
                    triggerNativeClick(updateNative);
                });
                actionRow.appendChild(b);
            }
            if (deleteNative) {
                const b = document.createElement('button');
                b.type = 'button';
                b.textContent = 'Xóa';
                b.addEventListener('click', () => {
                    close();
                    triggerNativeClick(deleteNative);
                });
                actionRow.appendChild(b);
            }
            if (actionRow.childElementCount > 0) {
                dialog.appendChild(actionRow);
            }

            const closeBtn = document.createElement('button');
            closeBtn.type = 'button';
            closeBtn.textContent = 'Đóng';
            closeBtn.style.width = '100%';
            closeBtn.style.marginTop = '10px';
            closeBtn.addEventListener('click', close);
            dialog.appendChild(closeBtn);
        });
    }

    function mount() {
        const block = document.getElementById('rm_api_block');
        if (!block) return false;
        if (document.getElementById(ROOT_ID)) {
            refreshSummary();
            return true;
        }

        rootEl = document.createElement('section');
        rootEl.id = ROOT_ID;
        rootEl.setAttribute('aria-label', 'Thiết lập API nhanh');

        const heading = document.createElement('h2');
        heading.textContent = 'Thiết lập API';
        rootEl.appendChild(heading);

        const card = document.createElement('div');
        card.className = 'st-as-card';

        const statusRow = document.createElement('div');
        statusRow.className = 'st-as-status-row';
        badgeEl = document.createElement('span');
        badgeEl.className = 'st-as-badge';
        badgeEl.setAttribute('aria-live', 'polite');
        badgeEl.textContent = 'Chưa kết nối';
        statusRow.appendChild(badgeEl);
        card.appendChild(statusRow);

        metaEl = document.createElement('div');
        metaEl.className = 'st-as-meta';
        card.appendChild(metaEl);

        const actions = document.createElement('div');
        actions.className = 'st-as-actions';

        connectBtn = document.createElement('button');
        connectBtn.type = 'button';
        connectBtn.className = 'st-as-primary';
        connectBtn.textContent = 'Kết nối';
        connectBtn.addEventListener('click', handleConnect);

        testBtn = document.createElement('button');
        testBtn.type = 'button';
        testBtn.textContent = 'Kiểm tra mô hình';
        testBtn.addEventListener('click', handleTestModel);

        modelPickerBtn = document.createElement('button');
        modelPickerBtn.type = 'button';
        modelPickerBtn.textContent = 'Tìm mô hình';
        modelPickerBtn.addEventListener('click', openModelPicker);

        profilesBtn = document.createElement('button');
        profilesBtn.type = 'button';
        profilesBtn.textContent = 'Hồ sơ kết nối';
        profilesBtn.addEventListener('click', openProfilesDialog);

        actions.appendChild(connectBtn);
        actions.appendChild(testBtn);
        actions.appendChild(modelPickerBtn);
        actions.appendChild(profilesBtn);
        card.appendChild(actions);

        testResultEl = document.createElement('div');
        testResultEl.className = 'st-as-test-result';
        testResultEl.setAttribute('role', 'status');
        testResultEl.setAttribute('aria-live', 'polite');
        card.appendChild(testResultEl);

        rootEl.appendChild(card);

        const nativeHeading = document.createElement('h3');
        nativeHeading.className = 'st-as-section-heading';
        nativeHeading.textContent = 'Cấu hình chi tiết SillyTavern';
        rootEl.appendChild(nativeHeading);

        block.insertBefore(rootEl, block.firstChild);

        block.addEventListener('change', scheduleRefresh, true);
        block.addEventListener('input', scheduleRefresh, true);

        const statusObserver = new MutationObserver(scheduleRefresh);
        const statusTarget = document.getElementById('online_status_text')
            || document.getElementById('online_status_indicator')
            || block;
        statusObserver.observe(statusTarget, {
            childList: true,
            subtree: true,
            characterData: true,
            attributes: true,
            attributeFilter: ['class', 'style'],
        });

        refreshSummary();
        return true;
    }

    function boot(attempt = 0) {
        if (mount()) return;
        if (attempt < 40) {
            setTimeout(() => boot(attempt + 1), 250);
        }
    }

    window.__stApiStudio = {
        refresh: refreshSummary,
        openModelPicker,
        openProfilesDialog,
        testModel: handleTestModel,
    };

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', () => boot(0), { once: true });
    } else {
        boot(0);
    }
})();
