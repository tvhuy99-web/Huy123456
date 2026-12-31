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
            body.st-cs-mode-extensions * {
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
            body.st-cs-mode-extensions #top-bar {
                display: none !important;
            }
            body.st-cs-mode-preset #top-settings-holder .drawer-icon,
            body.st-cs-mode-api #top-settings-holder .drawer-icon,
            body.st-cs-mode-persona #top-settings-holder .drawer-icon,
            body.st-cs-mode-extensions #top-settings-holder .drawer-icon {
                display: none !important;
            }
            body.st-cs-mode-preset .drawer-content.openDrawer,
            body.st-cs-mode-api .drawer-content.openDrawer,
            body.st-cs-mode-persona .drawer-content.openDrawer,
            body.st-cs-mode-extensions .drawer-content.openDrawer {
                top: 0 !important;
                height: 100dvh !important;
                max-height: 100dvh !important;
            }
        `;
        document.head.appendChild(style);
    }

    function closeAllDrawers() {
        document.querySelectorAll('#top-settings-holder .drawer-icon.openIcon').forEach(icon => {
            try { icon.click(); } catch (_) {}
        });
    }

    function openDrawerByIcon(selector) {
        const target = document.querySelector(selector);
        if (!target) return false;
        const alreadyOpen = target.classList.contains('openIcon');
        document.querySelectorAll('#top-settings-holder .drawer-icon.openIcon').forEach(icon => {
            if (icon !== target) {
                try { icon.click(); } catch (_) {}
            }
        });
        if (!alreadyOpen) {
            target.click();
        }
        return true;
    }

    function setMode(mode) {
        ensureStyle();
        const normalized = mode || 'chat';
        for (const cls of MODE_CLASSES) {
            document.body.classList.remove(cls);
        }
        document.body.classList.add('st-cs-mode-' + normalized);

        if (normalized === 'chat') {
            closeAllDrawers();
        } else if (normalized === 'preset') {
            openDrawerByIcon('#ai-config-button .drawer-icon');
        } else if (normalized === 'api') {
            openDrawerByIcon('#sys-settings-button .drawer-icon');
        } else if (normalized === 'persona') {
            openDrawerByIcon('#persona-management-button .drawer-icon');
        } else if (normalized === 'extensions') {
            openDrawerByIcon('#extensions-settings-button .drawer-icon');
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

    async function openCharacterChat(avatarFileName) {
        try {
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
            setMode('chat');
            await reportActiveCharacter();
            window.STCardStudioHost?.onBridgeResult('openChat', true, list[chid]?.name || avatarFileName);
            return true;
        } catch (err) {
            window.STCardStudioHost?.onBridgeResult('openChat', false, String(err?.message || err));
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

    function attachEventListeners() {
        getScriptModule().then(mod => {
            const events = mod.eventSource;
            const types = mod.event_types;
            if (events && types) {
                if (types.CHARACTER_SELECTED) {
                    events.on(types.CHARACTER_SELECTED, () => reportActiveCharacter());
                }
                if (types.CHAT_CHANGED) {
                    events.on(types.CHAT_CHANGED, () => reportActiveCharacter());
                }
                if (types.APP_READY) {
                    events.on(types.APP_READY, () => {
                        reportActiveCharacter();
                        window.STCardStudioHost?.onWebViewReady();
                    });
                }
            }
            reportActiveCharacter();
            window.STCardStudioHost?.onWebViewReady();
        }).catch(() => {});
    }

    window.__stCardStudioBridge = {
        setMode,
        openCharacterChat,
        syncCharacters,
        syncLorebooks,
        startNewChat,
        openChatHistory,
        reportActiveCharacter,
    };

    ensureStyle();
    attachEventListeners();
})();
