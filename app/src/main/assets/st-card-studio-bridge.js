(() => {
    'use strict';
    if (window.__stCardStudioBridge) return;

    const STYLE_ID = 'st-card-studio-bridge-style';
    const MODE_CLASSES = [
        'st-cs-mode-chat',
        'st-cs-mode-preset',
        'st-cs-mode-api',
        'st-cs-mode-persona',
        'st-cs-mode-extensions',
        'st-cs-mode-formatting',
        'st-cs-mode-user',
        'st-cs-mode-raw',
    ];

    let scriptModulePromise = null;
    let worldModulePromise = null;
    let lastReportedKey = '';

    function getScriptModule() {
        if (!scriptModulePromise) {
            scriptModulePromise = import(new URL('script.js', document.baseURI).href);
        }
        return scriptModulePromise;
    }

    function getWorldModule() {
        if (!worldModulePromise) {
            worldModulePromise = import(new URL('scripts/world-info.js', document.baseURI).href);
        }
        return worldModulePromise;
    }

    function ensureStyle() {
        if (document.getElementById(STYLE_ID)) return;
        const style = document.createElement('style');
        style.id = STYLE_ID;
        style.textContent = `
            body.st-cs-mode-chat *,
            body.st-cs-mode-preset *,
            body.st-cs-mode-api *,
            body.st-cs-mode-persona *,
            body.st-cs-mode-extensions *,
            body.st-cs-mode-formatting *,
            body.st-cs-mode-user * {
                animation: none !important;
                transition: none !important;
                backdrop-filter: none !important;
                -webkit-backdrop-filter: none !important;
            }
            body.st-cs-mode-chat #bg1,
            body.st-cs-mode-chat #bg_custom,
            body.st-cs-mode-chat .mesAvatarWrapper {
                display: none !important;
            }
            body.st-cs-mode-chat #top-bar,
            body.st-cs-mode-chat #top-settings-holder {
                display: none !important;
            }
            body.st-cs-mode-chat #sheld {
                top: 0 !important;
                height: 100dvh !important;
                max-height: 100dvh !important;
            }
            body.st-cs-mode-preset #top-bar,
            body.st-cs-mode-api #top-bar,
            body.st-cs-mode-persona #top-bar,
            body.st-cs-mode-extensions #top-bar,
            body.st-cs-mode-formatting #top-bar,
            body.st-cs-mode-user #top-bar {
                display: none !important;
            }
            body.st-cs-mode-preset #sheld,
            body.st-cs-mode-api #sheld,
            body.st-cs-mode-persona #sheld,
            body.st-cs-mode-extensions #sheld,
            body.st-cs-mode-formatting #sheld,
            body.st-cs-mode-user #sheld,
            body.st-cs-mode-preset #bg1,
            body.st-cs-mode-api #bg1,
            body.st-cs-mode-persona #bg1,
            body.st-cs-mode-extensions #bg1,
            body.st-cs-mode-formatting #bg1,
            body.st-cs-mode-user #bg1,
            body.st-cs-mode-preset #bg_custom,
            body.st-cs-mode-api #bg_custom,
            body.st-cs-mode-persona #bg_custom,
            body.st-cs-mode-extensions #bg_custom,
            body.st-cs-mode-formatting #bg_custom,
            body.st-cs-mode-user #bg_custom {
                display: none !important;
            }
            body.st-cs-mode-preset #top-settings-holder .drawer-toggle,
            body.st-cs-mode-api #top-settings-holder .drawer-toggle,
            body.st-cs-mode-persona #top-settings-holder .drawer-toggle,
            body.st-cs-mode-extensions #top-settings-holder .drawer-toggle,
            body.st-cs-mode-formatting #top-settings-holder .drawer-toggle,
            body.st-cs-mode-user #top-settings-holder .drawer-toggle,
            body.st-cs-mode-preset #top-settings-holder .drawer-icon,
            body.st-cs-mode-api #top-settings-holder .drawer-icon,
            body.st-cs-mode-persona #top-settings-holder .drawer-icon,
            body.st-cs-mode-extensions #top-settings-holder .drawer-icon,
            body.st-cs-mode-formatting #top-settings-holder .drawer-icon,
            body.st-cs-mode-user #top-settings-holder .drawer-icon {
                display: none !important;
            }
            body.st-cs-mode-preset #top-settings-holder .drawer-content,
            body.st-cs-mode-api #top-settings-holder .drawer-content,
            body.st-cs-mode-persona #top-settings-holder .drawer-content,
            body.st-cs-mode-extensions #top-settings-holder .drawer-content,
            body.st-cs-mode-formatting #top-settings-holder .drawer-content,
            body.st-cs-mode-user #top-settings-holder .drawer-content {
                display: none !important;
            }
            body.st-cs-mode-preset #top-settings-holder #left-nav-panel.drawer-content,
            body.st-cs-mode-api #top-settings-holder #rm_api_block.drawer-content,
            body.st-cs-mode-persona #top-settings-holder #PersonaManagement.drawer-content,
            body.st-cs-mode-extensions #top-settings-holder #rm_extensions_block.drawer-content,
            body.st-cs-mode-formatting #top-settings-holder #AdvancedFormatting.drawer-content,
            body.st-cs-mode-user #top-settings-holder #user-settings-block.drawer-content {
                display: flex !important;
                flex-direction: column !important;
                position: fixed !important;
                inset: 0 !important;
                top: 0 !important;
                left: 0 !important;
                right: 0 !important;
                bottom: 0 !important;
                width: 100vw !important;
                max-width: 100vw !important;
                height: 100dvh !important;
                max-height: 100dvh !important;
                margin: 0 !important;
                transform: none !important;
                opacity: 1 !important;
                visibility: visible !important;
                overflow-y: auto !important;
                background: #020617 !important;
                z-index: 2500 !important;
            }
        `;
        document.head.appendChild(style);
    }

    const DRAWER_MODES = {
        preset: {
            toggle: '#ai-config-button .drawer-toggle',
            icon: '#leftNavDrawerIcon, #ai-config-button .drawer-icon',
            content: '#left-nav-panel, #ai-config-button .drawer-content',
        },
        api: {
            toggle: '#sys-settings-button .drawer-toggle',
            icon: '#API-status-top, #sys-settings-button .drawer-icon',
            content: '#rm_api_block, #sys-settings-button .drawer-content',
        },
        persona: {
            toggle: '#persona-management-button .drawer-toggle',
            icon: '#persona-management-button .drawer-icon',
            content: '#PersonaManagement, #persona-management-button .drawer-content',
        },
        extensions: {
            toggle: '#extensions-settings-button .drawer-toggle',
            icon: '#extensions-settings-button .drawer-icon',
            content: '#rm_extensions_block, #extensions-settings-button .drawer-content',
        },
        formatting: {
            toggle: '#advanced-formatting-button .drawer-toggle',
            icon: '#advanced-formatting-button .drawer-icon',
            content: '#AdvancedFormatting, #advanced-formatting-button .drawer-content',
        },
        user: {
            toggle: '#user-settings-button .drawer-toggle',
            icon: '#user-settings-button .drawer-icon',
            content: '#user-settings-block, #user-settings-button .drawer-content',
        },
    };

    let currentMode = 'chat';
    let drawerRetryTimer = null;
    let drawerGuardObserver = null;
    let drawerGuardedEl = null;

    function closeAllDrawers(exceptContent) {
        document.querySelectorAll('#top-settings-holder .drawer-content.openDrawer').forEach(panel => {
            if (exceptContent && panel === exceptContent) return;
            const holder = panel.closest('.drawer');
            const toggle = holder?.querySelector('.drawer-toggle') || holder?.querySelector('.drawer-icon');
            if (toggle) {
                try { toggle.click(); } catch (_) {}
            }
            if (panel.classList.contains('openDrawer')) {
                panel.classList.remove('openDrawer');
                panel.classList.add('closedDrawer');
                panel.setAttribute('inert', '');
                const icon = holder?.querySelector('.drawer-icon');
                if (icon) {
                    icon.classList.remove('openIcon');
                    icon.classList.add('closedIcon');
                }
            }
        });
    }

    function openDrawerForMode(mode, attempt = 0) {
        if (drawerRetryTimer) {
            clearTimeout(drawerRetryTimer);
            drawerRetryTimer = null;
        }
        const cfg = DRAWER_MODES[mode];
        if (!cfg) return false;

        const content = document.querySelector(cfg.content);
        const toggle = document.querySelector(cfg.toggle);
        const icon = document.querySelector(cfg.icon);
        if (!content) {
            if (attempt < 25) {
                drawerRetryTimer = setTimeout(() => {
                    if (currentMode === mode) openDrawerForMode(mode, attempt + 1);
                }, 250);
            }
            return false;
        }

        closeAllDrawers(content);

        if (!content.classList.contains('openDrawer')) {
            const trigger = toggle || icon;
            if (trigger) {
                try { trigger.click(); } catch (_) {}
                if (!content.classList.contains('openDrawer') && window.jQuery) {
                    try { window.jQuery(trigger).trigger('click'); } catch (_) {}
                }
            }
        }

        content.classList.remove('closedDrawer');
        content.classList.add('openDrawer');
        content.removeAttribute('inert');
        content.style.display = '';
        if (icon) {
            icon.classList.remove('closedIcon');
            icon.classList.add('openIcon');
        }

        if (mode === 'preset') {
            const mainApi = document.getElementById('main_api');
            const onlineInd = document.getElementById('online_status_indicator');
            const connected = Boolean(onlineInd?.classList.contains('online'));
            if (mainApi && mainApi.value === 'textgenerationwebui' && !connected) {
                mainApi.value = 'openai';
                mainApi.dispatchEvent(new Event('change', { bubbles: true }));
                if (window.jQuery) {
                    try { window.jQuery(mainApi).trigger('change'); } catch (_) {}
                }
            }
        }

        attachDrawerGuard(content, icon);
        if (attempt < 6) {
            drawerRetryTimer = setTimeout(() => {
                if (currentMode === mode && !content.classList.contains('openDrawer')) {
                    openDrawerForMode(mode, attempt + 1);
                }
            }, 300);
        }
        return true;
    }

    function restoreActiveDrawer() {
        const cfg = DRAWER_MODES[currentMode];
        if (!cfg) return;
        const content = document.querySelector(cfg.content);
        if (!content) return;
        const icon = document.querySelector(cfg.icon);
        if (content.classList.contains('closedDrawer')) {
            content.classList.remove('closedDrawer');
        }
        if (!content.classList.contains('openDrawer')) {
            content.classList.add('openDrawer');
        }
        if (content.hasAttribute('inert')) {
            content.removeAttribute('inert');
        }
        if (content.getAttribute('aria-hidden') === 'true') {
            content.removeAttribute('aria-hidden');
        }
        if (content.style.display === 'none') {
            content.style.display = '';
        }
        if (icon) {
            if (icon.classList.contains('closedIcon')) icon.classList.remove('closedIcon');
            if (!icon.classList.contains('openIcon')) icon.classList.add('openIcon');
        }
    }

    function detachDrawerGuard() {
        if (drawerGuardObserver) {
            try { drawerGuardObserver.disconnect(); } catch (_) {}
            drawerGuardObserver = null;
        }
        drawerGuardedEl = null;
    }

    function attachDrawerGuard(content, icon) {
        if (!content || drawerGuardedEl === content) return;
        detachDrawerGuard();
        drawerGuardedEl = content;
        drawerGuardObserver = new MutationObserver(() => {
            if (!DRAWER_MODES[currentMode]) return;
            const needsRestore =
                content.classList.contains('closedDrawer') ||
                !content.classList.contains('openDrawer') ||
                content.hasAttribute('inert') ||
                content.getAttribute('aria-hidden') === 'true' ||
                content.style.display === 'none';
            if (needsRestore) {
                restoreActiveDrawer();
            }
        });
        drawerGuardObserver.observe(content, {
            attributes: true,
            attributeFilter: ['class', 'inert', 'aria-hidden', 'style'],
        });
        if (icon && icon.classList.contains('closedIcon')) {
            icon.classList.remove('closedIcon');
            icon.classList.add('openIcon');
        }
    }

    function setMode(mode) {
        ensureStyle();
        const normalized = mode || 'chat';
        currentMode = normalized;
        for (const cls of MODE_CLASSES) {
            document.body.classList.remove(cls);
        }
        document.body.classList.add('st-cs-mode-' + normalized);

        if (normalized === 'chat') {
            detachDrawerGuard();
            if (drawerRetryTimer) {
                clearTimeout(drawerRetryTimer);
                drawerRetryTimer = null;
            }
            closeAllDrawers(null);
        } else if (DRAWER_MODES[normalized]) {
            openDrawerForMode(normalized, 0);
            if (normalized === 'api') {
                setTimeout(() => window.__stApiStudio?.refresh(), 180);
            } else if (normalized === 'persona' || normalized === 'formatting' || normalized === 'user') {
                setTimeout(() => window.__stSettingsStudio?.refresh(normalized), 180);
            }
        }
        return true;
    }

    async function reportActiveCharacter() {
        try {
            const mod = await getScriptModule();
            const chid = mod.this_chid;
            const list = mod.characters || [];
            const active = (chid !== undefined && chid !== null && list[chid]) ? list[chid] : null;
            const name = active ? String(active.name || active.avatar || '') : '';
            const avatar = active ? String(active.avatar || '') : '';
            const key = avatar + '|' + name;
            if (key === lastReportedKey) return;
            lastReportedKey = key;
            window.STCardStudioHost?.onActiveCharacterChanged(name, avatar);
        } catch (_) {}
    }

    async function applyGreetingIndex(mod, greetingIndex) {
        if (typeof greetingIndex !== 'number' || greetingIndex <= 0) return;
        const chatArr = mod.chat;
        if (Array.isArray(chatArr) && chatArr.length === 1 && chatArr[0]) {
            const first = chatArr[0];
            if (Array.isArray(first.swipes) && greetingIndex < first.swipes.length) {
                first.swipe_id = greetingIndex;
                first.mes = first.swipes[greetingIndex];
                if (typeof mod.saveChatConditional === 'function') {
                    await mod.saveChatConditional();
                }
                if (typeof mod.reloadCurrentChat === 'function') {
                    await mod.reloadCurrentChat();
                }
                return;
            }
        }
        const swipeBtn = document.querySelector('#chat .mes[mesid="0"] .swipe_right');
        if (swipeBtn) {
            for (let i = 0; i < greetingIndex; i += 1) {
                swipeBtn.click();
            }
        }
    }

    async function openCharacterChat(avatarFileName, options) {
        try {
            const opts = (options && typeof options === 'object') ? options : {};
            const chatFileName = typeof opts.chatFileName === 'string' ? opts.chatFileName.trim() : '';
            const startNew = Boolean(opts.startNew);
            const greetingIndex = typeof opts.greetingIndex === 'number' ? opts.greetingIndex : -1;

            const mod = await getScriptModule();
            if (typeof mod.getCharacters === 'function') {
                await mod.getCharacters();
            }
            const list = mod.characters || [];
            const chid = list.findIndex(item => item && item.avatar === avatarFileName);
            if (chid < 0) {
                window.STCardStudioHost?.onBridgeResult('openChat', false, 'Không tìm thấy nhân vật trong phiên SillyTavern.');
                return false;
            }
            if (String(mod.this_chid) !== String(chid)) {
                await mod.selectCharacterById(chid);
            }
            if (chatFileName) {
                const fileId = chatFileName.replace(/\.jsonl$/i, '');
                if (typeof mod.openCharacterChat === 'function') {
                    await mod.openCharacterChat(fileId);
                }
            } else if (startNew) {
                if (typeof mod.doNewChat === 'function') {
                    await mod.doNewChat({ deleteCurrentChat: false });
                } else {
                    startNewChat();
                }
                await applyGreetingIndex(mod, greetingIndex);
            } else if (greetingIndex > 0) {
                await applyGreetingIndex(mod, greetingIndex);
            }
            setMode('chat');
            await reportActiveCharacter();
            window.STCardStudioHost?.onBridgeResult('openChat', true, list[chid]?.name || avatarFileName);
            return true;
        } catch (err) {
            window.STCardStudioHost?.onBridgeResult('openChat', false, String(err?.message || err));
            return false;
        }
    }

    async function closeChatIfMatching(avatarFileName, deletedFileName) {
        try {
            const mod = await getScriptModule();
            const chid = mod.this_chid;
            const active = (chid != null && Array.isArray(mod.characters)) ? mod.characters[chid] : null;
            if (!active || active.avatar !== avatarFileName) return false;
            const deletedId = String(deletedFileName || '').trim().replace(/\.jsonl$/i, '');
            const currentId = String(mod.getCurrentChatId?.() || active.chat || '').trim().replace(/\.jsonl$/i, '');
            if (!deletedId || !currentId || deletedId === currentId) {
                if (typeof mod.clearChat === 'function') {
                    await mod.clearChat({ clearData: true });
                }
                if (typeof mod.closeCurrentChat === 'function') {
                    await mod.closeCurrentChat();
                }
                if (deletedId && mod.eventSource && mod.event_types?.CHAT_DELETED) {
                    try { await mod.eventSource.emit(mod.event_types.CHAT_DELETED, deletedId); } catch (_) {}
                }
                if (typeof mod.getCharacters === 'function') {
                    await mod.getCharacters();
                }
                await reportActiveCharacter();
                return true;
            }
            return false;
        } catch (_) {
            return false;
        }
    }

    async function syncCharacters() {
        try {
            const mod = await getScriptModule();
            if (typeof mod.getCharacters === 'function') {
                await mod.getCharacters();
            }
            await reportActiveCharacter();
            return true;
        } catch (_) {
            return false;
        }
    }

    async function syncLorebooks() {
        try {
            const mod = await getWorldModule();
            if (typeof mod.updateWorldInfoList === 'function') {
                await mod.updateWorldInfoList();
            }
            return true;
        } catch (_) {
            return false;
        }
    }

    function startNewChat() {
        const btn = document.getElementById('option_start_new_chat');
        if (btn) {
            btn.click();
            return true;
        }
        return false;
    }

    function openChatHistory() {
        const btn = document.getElementById('option_select_chat');
        if (btn) {
            btn.click();
            return true;
        }
        return false;
    }


    let powerUserModulePromise = null;
    let personasModulePromise = null;
    let lastQuickSummaryKey = '';

    function getPowerUserModule() {
        if (!powerUserModulePromise) {
            powerUserModulePromise = import(new URL('scripts/power-user.js', document.baseURI).href);
        }
        return powerUserModulePromise;
    }

    function getPersonasModule() {
        if (!personasModulePromise) {
            personasModulePromise = import(new URL('scripts/personas.js', document.baseURI).href);
        }
        return personasModulePromise;
    }

    const SOURCE_MODEL_SELECT_MAP = {
        openai: 'model_openai_select',
        claude: 'model_claude_select',
        openrouter: 'model_openrouter_select',
        ai21: 'model_ai21_select',
        makersuite: 'model_google_select',
        vertexai: 'model_vertexai_select',
        mistralai: 'model_mistralai_select',
        custom: 'model_custom_select',
        cohere: 'model_cohere_select',
        perplexity: 'model_perplexity_select',
        groq: 'model_groq_select',
        deepseek: 'model_deepseek_select',
        xai: 'model_xai_select',
        aimlapi: 'model_aimlapi_select',
        nanogpt: 'model_nanogpt_select',
        moonshot: 'model_moonshot_select',
        fireworks: 'model_fireworks_select',
        cometapi: 'model_cometapi_select',
        azure_openai: 'model_azure_openai_select',
        electronhub: 'model_electronhub_select',
        chutes: 'model_chutes_select',
        siliconflow: 'model_siliconflow_select',
        zai: 'model_zai_select',
        pollinations: 'model_pollinations_select',
    };

    function readSelectOptions(selectEl) {
        if (!selectEl || !selectEl.options) return [];
        const out = [];
        for (const opt of Array.from(selectEl.options)) {
            const val = String(opt.value ?? '');
            const label = String(opt.textContent || val).replace(/\s+/g, ' ').trim();
            if (!label && !val) continue;
            out.push({ value: val, label: label || val });
        }
        return out;
    }

    function getSelectedLabel(selectEl) {
        if (!selectEl) return '';
        const idx = selectEl.selectedIndex;
        if (idx >= 0 && selectEl.options && selectEl.options[idx]) {
            return String(selectEl.options[idx].textContent || selectEl.options[idx].value || '').replace(/\s+/g, ' ').trim();
        }
        return String(selectEl.value || '').trim();
    }

    function findActiveModelControl() {
        const sourceSelect = document.getElementById('chat_completion_source');
        const sourceVal = sourceSelect ? String(sourceSelect.value || '') : '';
        if (sourceVal === 'custom') {
            const customInput = document.getElementById('custom_model_id');
            if (customInput) {
                return { kind: 'input', el: customInput };
            }
        }
        const mappedId = SOURCE_MODEL_SELECT_MAP[sourceVal];
        if (mappedId) {
            const mappedEl = document.getElementById(mappedId);
            if (mappedEl && mappedEl.tagName === 'SELECT') {
                return { kind: 'select', el: mappedEl };
            }
        }
        const allModelSelects = Array.from(document.querySelectorAll('#openai_api select[id^="model_"], select[id^="model_"]'));
        for (const sel of allModelSelects) {
            const container = sel.closest('[data-source]');
            if (container && sourceVal && container.getAttribute('data-source') === sourceVal) {
                return { kind: 'select', el: sel };
            }
        }
        for (const sel of allModelSelects) {
            const style = window.getComputedStyle(sel);
            if (style.display !== 'none' && style.visibility !== 'hidden') {
                return { kind: 'select', el: sel };
            }
        }
        return { kind: 'none', el: null };
    }

    function findActivePresetSelect() {
        const mainApi = document.getElementById('main_api')?.value || 'openai';
        const byApi = {
            openai: 'settings_preset_openai',
            textgenerationwebui: 'settings_preset_textgenerationwebui',
            kobold: 'settings_preset_kobold',
            novel: 'settings_preset_novel',
        };
        const candidateId = byApi[mainApi] || 'settings_preset_openai';
        return document.getElementById(candidateId) || document.getElementById('settings_preset_openai');
    }

    async function readPersonasList() {
        try {
            const puMod = await getPowerUserModule();
            const scriptMod = await getScriptModule();
            const powerUser = puMod.power_user || {};
            const personasMap = powerUser.personas || {};
            const currentAvatar = String(scriptMod.user_avatar || '');
            const items = Object.entries(personasMap).map(([avatarId, name]) => ({
                value: String(avatarId),
                label: String(name || avatarId).trim() || String(avatarId),
            }));
            items.sort((a, b) => a.label.localeCompare(b.label));
            const currentItem = items.find(i => i.value === currentAvatar);
            return {
                currentValue: currentAvatar,
                currentLabel: currentItem ? currentItem.label : (String(scriptMod.name1 || '') || 'Mặc định'),
                options: items,
            };
        } catch (_) {
            return { currentValue: '', currentLabel: '', options: [] };
        }
    }

    async function buildQuickSwitchState() {
        const providerSelect = document.getElementById('chat_completion_source') || document.getElementById('main_api');
        const modelControl = findActiveModelControl();
        const presetSelect = findActivePresetSelect();
        const personaData = await readPersonasList();

        const customUrl = String(document.getElementById('custom_api_url_text')?.value || '').trim();
        let providerValue = providerSelect ? String(providerSelect.value || '') : '';
        let providerLabel = getSelectedLabel(providerSelect);
        const baseProviderOptions = readSelectOptions(providerSelect);
        const providerOptions = [
            { value: '__aistudio', label: 'AI Studio (Web)' },
            { value: '__gemini_web', label: 'Gemini Web' },
            ...baseProviderOptions,
        ];
        if (providerValue === 'custom') {
            if (customUrl.startsWith('http://127.0.0.1:8009/aistudio')) {
                providerValue = '__aistudio';
                providerLabel = 'AI Studio (Web)';
            } else if (customUrl.startsWith('http://127.0.0.1:8009/gemini-web')) {
                providerValue = '__gemini_web';
                providerLabel = 'Gemini Web';
            }
        }

        let modelValue = '';
        let modelLabel = '';
        let modelOptions = [];
        let modelIsInput = false;
        if (providerValue === '__aistudio' || providerValue === '__gemini_web') {
            modelValue = String(document.getElementById('custom_model_id')?.value || '').trim();
            if (!modelValue) modelValue = providerValue === '__aistudio' ? 'default' : 'auto';
            modelLabel = modelValue;
            try {
                const modelsUrl = providerValue === '__aistudio'
                    ? 'http://127.0.0.1:8009/aistudio/v1/models'
                    : 'http://127.0.0.1:8009/gemini-web/v1/models';
                const resp = await fetch(modelsUrl);
                if (resp.ok) {
                    const data = await resp.json();
                    const list = Array.isArray(data?.data) ? data.data : [];
                    modelOptions = list.map(m => ({
                        value: String(m.id || ''),
                        label: String(m.name || m.id || ''),
                    })).filter(m => m.value);
                    const matched = modelOptions.find(m => m.value === modelValue);
                    if (matched) modelLabel = matched.label;
                }
            } catch (_) {}
            if (!modelOptions.length) {
                modelIsInput = true;
            }
        } else if (modelControl.kind === 'select' && modelControl.el) {
            modelValue = String(modelControl.el.value || '');
            modelLabel = getSelectedLabel(modelControl.el) || modelValue;
            modelOptions = readSelectOptions(modelControl.el);
        } else if (modelControl.kind === 'input' && modelControl.el) {
            modelIsInput = true;
            modelValue = String(modelControl.el.value || '').trim();
            modelLabel = modelValue || '(Chưa nhập mô hình)';
        }

        const presetValue = presetSelect ? String(presetSelect.value || '') : '';
        const presetLabel = getSelectedLabel(presetSelect);
        const presetOptions = readSelectOptions(presetSelect);

        return {
            provider: { value: providerValue, label: providerLabel, options: providerOptions },
            model: { value: modelValue, label: modelLabel, options: modelOptions, isInput: modelIsInput },
            preset: { value: presetValue, label: presetLabel, options: presetOptions },
            persona: personaData,
        };
    }

    async function reportQuickSwitchSummary() {
        try {
            const state = await buildQuickSwitchState();
            const parts = [];
            if (state.model.label) parts.push(state.model.label);
            else if (state.provider.label) parts.push(state.provider.label);
            if (state.preset.label) parts.push(state.preset.label);
            if (state.persona.currentLabel) parts.push(state.persona.currentLabel);
            const summary = parts.join(' · ');
            if (summary === lastQuickSummaryKey) return;
            lastQuickSummaryKey = summary;
            window.STCardStudioHost?.onQuickSwitchSummaryChanged(summary);
        } catch (_) {}
    }

    async function requestQuickSwitchState() {
        try {
            const state = await buildQuickSwitchState();
            window.STCardStudioHost?.onQuickSwitchState(JSON.stringify(state));
            return true;
        } catch (err) {
            window.STCardStudioHost?.onBridgeResult('quickSwitch', false, String(err?.message || err));
            return false;
        }
    }

    function dispatchChange(el) {
        if (!el) return;
        el.dispatchEvent(new Event('input', { bubbles: true }));
        el.dispatchEvent(new Event('change', { bubbles: true }));
        if (window.jQuery) {
            try { window.jQuery(el).trigger('change'); } catch (_) {}
        }
    }

    async function setQuickProvider(value) {
        try {
            const mainApi = document.getElementById('main_api');
            const providerSelect = document.getElementById('chat_completion_source');
            if (providerSelect) {
                if (mainApi && mainApi.value !== 'openai') {
                    mainApi.value = 'openai';
                    dispatchChange(mainApi);
                }
                const strVal = String(value);
                if (strVal === '__aistudio' || strVal === '__gemini_web') {
                    providerSelect.value = 'custom';
                    dispatchChange(providerSelect);
                    const urlEl = document.getElementById('custom_api_url_text');
                    const keyEl = document.getElementById('api_key_custom');
                    const modelEl = document.getElementById('custom_model_id');
                    const isAiStudio = strVal === '__aistudio';
                    const targetUrl = isAiStudio
                        ? 'http://127.0.0.1:8009/aistudio/v1'
                        : 'http://127.0.0.1:8009/gemini-web/v1';
                    if (urlEl) {
                        urlEl.value = targetUrl;
                        dispatchChange(urlEl);
                    }
                    if (keyEl && !String(keyEl.value || '').trim()) {
                        keyEl.value = isAiStudio ? 'aistudio-local' : 'gemini-web-local';
                        dispatchChange(keyEl);
                    }
                    if (modelEl) {
                        const cur = String(modelEl.value || '').trim();
                        if (!cur || cur === 'default' || cur === 'auto') {
                            modelEl.value = isAiStudio ? 'default' : 'auto';
                            dispatchChange(modelEl);
                        }
                    }
                    setTimeout(() => {
                        const connectBtn = document.getElementById('api_button_openai') || document.getElementById('api_button');
                        if (connectBtn) {
                            try { connectBtn.click(); } catch (_) {}
                        }
                    }, 120);
                } else {
                    providerSelect.value = strVal;
                    dispatchChange(providerSelect);
                }
            } else if (mainApi) {
                mainApi.value = String(value);
                dispatchChange(mainApi);
            }
            setTimeout(() => {
                reportQuickSwitchSummary();
                requestQuickSwitchState();
            }, 250);
            return true;
        } catch (err) {
            window.STCardStudioHost?.onBridgeResult('setQuickProvider', false, String(err?.message || err));
            return false;
        }
    }

    async function setQuickModel(value) {
        try {
            const control = findActiveModelControl();
            if (!control.el) {
                window.STCardStudioHost?.onBridgeResult('setQuickModel', false, 'Không tìm thấy danh sách mô hình cho nhà cung cấp hiện tại.');
                return false;
            }
            if (control.kind === 'select') {
                const strVal = String(value);
                let exists = Array.from(control.el.options).some(o => o.value === strVal);
                if (!exists && strVal) {
                    const opt = document.createElement('option');
                    opt.value = strVal;
                    opt.textContent = strVal;
                    control.el.appendChild(opt);
                }
                control.el.value = strVal;
                dispatchChange(control.el);
            } else if (control.kind === 'input') {
                control.el.value = String(value);
                dispatchChange(control.el);
            }
            setTimeout(() => {
                reportQuickSwitchSummary();
                requestQuickSwitchState();
            }, 200);
            return true;
        } catch (err) {
            window.STCardStudioHost?.onBridgeResult('setQuickModel', false, String(err?.message || err));
            return false;
        }
    }

    async function setQuickPreset(value) {
        try {
            const presetSelect = findActivePresetSelect();
            if (!presetSelect) {
                window.STCardStudioHost?.onBridgeResult('setQuickPreset', false, 'Không tìm thấy danh sách Preset.');
                return false;
            }
            presetSelect.value = String(value);
            dispatchChange(presetSelect);
            setTimeout(() => {
                reportQuickSwitchSummary();
                requestQuickSwitchState();
            }, 250);
            return true;
        } catch (err) {
            window.STCardStudioHost?.onBridgeResult('setQuickPreset', false, String(err?.message || err));
            return false;
        }
    }

    async function setQuickPersona(avatarId) {
        try {
            const personasMod = await getPersonasModule();
            if (typeof personasMod.setUserAvatar === 'function') {
                await personasMod.setUserAvatar(String(avatarId));
            } else {
                const tile = document.querySelector(`.avatar-container[data-avatar-id="${CSS.escape(String(avatarId))}"]`);
                if (tile) tile.click();
            }
            setTimeout(() => {
                reportQuickSwitchSummary();
                requestQuickSwitchState();
            }, 250);
            return true;
        } catch (err) {
            window.STCardStudioHost?.onBridgeResult('setQuickPersona', false, String(err?.message || err));
            return false;
        }
    }


    let firstRunHandled = false;

    function findFirstRunPersonaPopup() {
        const candidates = Array.from(document.querySelectorAll('dialog.popup, .popup, #dialogue_popup'));
        for (const el of candidates) {
            const style = window.getComputedStyle(el);
            if (style.display === 'none' || style.visibility === 'hidden') continue;
            const text = String(el.textContent || '');
            const isPersonaPrompt = /nhân cách của bạn|your persona|chọn một cái tên nhân vật|choose a persona name/i.test(text);
            if (!isPersonaPrompt) continue;
            const input = el.querySelector('input.popup-input, #dialogue_popup_input, input[type="text"], textarea');
            const okBtn = el.querySelector('.popup-button-ok, #dialogue_popup_ok, button.menu_button');
            if (input && okBtn) {
                return { popup: el, input, okBtn };
            }
        }
        return null;
    }

    async function handleSmartFirstRunPersonaPopup() {
        if (firstRunHandled) return;
        const found = findFirstRunPersonaPopup();
        if (!found) return;

        try {
            const puMod = await getPowerUserModule();
            const powerUser = puMod.power_user || {};
            const personasMap = powerUser.personas || {};
            const entries = Object.entries(personasMap)
                .map(([avatarId, name]) => ({ avatarId: String(avatarId), name: String(name || '').trim() }))
                .filter(item => item.name.length > 0);

            const defaultId = String(powerUser.default_persona || '').trim();
            let chosen = defaultId ? entries.find(e => e.avatarId === defaultId) : null;
            if (!chosen) {
                chosen = entries.find(e => e.name.toLowerCase() !== 'user') || null;
            }

            if (chosen) {
                firstRunHandled = true;
                found.input.value = chosen.name;
                dispatchChange(found.input);
                try {
                    const personasMod = await getPersonasModule();
                    if (typeof personasMod.setUserAvatar === 'function') {
                        await personasMod.setUserAvatar(chosen.avatarId);
                    }
                } catch (_) {}
                found.okBtn.click();
                setTimeout(() => {
                    if (DRAWER_MODES[currentMode]) {
                        openDrawerForMode(currentMode, 0);
                    }
                    reportQuickSwitchSummary();
                }, 350);
                return;
            }

            if (!found.okBtn.dataset.stCsReopenBound) {
                found.okBtn.dataset.stCsReopenBound = '1';
                found.okBtn.addEventListener('click', () => {
                    const enteredName = String(found.input.value || '').trim();
                    firstRunHandled = true;
                    setTimeout(async () => {
                        try {
                            if (enteredName) {
                                const scriptMod = await getScriptModule();
                                const puMod = await getPowerUserModule();
                                const personasMod = await getPersonasModule();
                                const powerUser = puMod.power_user;
                                if (powerUser) {
                                    if (!powerUser.personas || typeof powerUser.personas !== 'object') {
                                        powerUser.personas = {};
                                    }
                                    const avatarId = String(scriptMod.user_avatar || 'user-default.png').trim() || 'user-default.png';
                                    powerUser.personas[avatarId] = enteredName;
                                    if (!powerUser.default_persona) {
                                        powerUser.default_persona = avatarId;
                                    }
                                    if (typeof personasMod.initPersonas === 'function') {
                                        personasMod.initPersonas();
                                    }
                                    if (typeof scriptMod.saveSettingsDebounced === 'function') {
                                        scriptMod.saveSettingsDebounced();
                                    }
                                }
                            }
                        } catch (_) {}
                        if (DRAWER_MODES[currentMode]) {
                            openDrawerForMode(currentMode, 0);
                        }
                        reportQuickSwitchSummary();
                    }, 350);
                }, { once: true });
            }
        } catch (_) {}
    }

    function watchFirstRunPersonaPopup() {
        let ticks = 0;
        const timer = setInterval(() => {
            ticks += 1;
            handleSmartFirstRunPersonaPopup();
            if (firstRunHandled || ticks >= 40) {
                clearInterval(timer);
            }
        }, 400);
    }

    function attachEventListeners() {
        getScriptModule().then(mod => {
            const events = mod.eventSource;
            const types = mod.event_types;
            if (events && types) {
                if (types.CHARACTER_SELECTED) {
                    events.on(types.CHARACTER_SELECTED, () => reportActiveCharacter());
                }
                if (types.CHAT_CHANGED) {
                    events.on(types.CHAT_CHANGED, () => {
                        reportActiveCharacter();
                        reportQuickSwitchSummary();
                    });
                }
                if (types.SETTINGS_UPDATED) {
                    events.on(types.SETTINGS_UPDATED, () => reportQuickSwitchSummary());
                }
                if (types.OAI_PRESET_CHANGED_AFTER) {
                    events.on(types.OAI_PRESET_CHANGED_AFTER, () => reportQuickSwitchSummary());
                }
                if (types.APP_READY) {
                    events.on(types.APP_READY, () => {
                        reportActiveCharacter();
                        reportQuickSwitchSummary();
                        if (DRAWER_MODES[currentMode]) {
                            openDrawerForMode(currentMode, 0);
                        }
                        window.STCardStudioHost?.onWebViewReady();
                    });
                }
            }
            reportActiveCharacter();
            reportQuickSwitchSummary();
            window.STCardStudioHost?.onWebViewReady();
        }).catch(() => {});
    }

    window.__stCardStudioBridge = {
        setMode,
        openCharacterChat,
        closeChatIfMatching,
        syncCharacters,
        syncLorebooks,
        startNewChat,
        openChatHistory,
        reportActiveCharacter,
        requestQuickSwitchState,
        reportQuickSwitchSummary,
        setQuickProvider,
        setQuickModel,
        setQuickPreset,
        setQuickPersona,
    };

    window.addEventListener('focus', () => {
        if (DRAWER_MODES[currentMode]) setTimeout(restoreActiveDrawer, 80);
    });
    document.addEventListener('visibilitychange', () => {
        if (!document.hidden && DRAWER_MODES[currentMode]) setTimeout(restoreActiveDrawer, 80);
    });
    document.addEventListener('close', () => {
        if (DRAWER_MODES[currentMode]) setTimeout(restoreActiveDrawer, 60);
    }, true);

    ensureStyle();
    window.STCardStudioHost?.onWebViewReady();
    attachEventListeners();
    watchFirstRunPersonaPopup();
})();
