(() => {
    'use strict';
    if (window.__stExtensionStudioInstalled || window.__stExtensionStudioBooting) return;
    window.__stExtensionStudioBooting = true;
    const byId = id => document.getElementById(id);

    function findHeader(panel, nativeManager) {
        return panel.querySelector('.extensions_block > .alignitemscenter.flex-container.wide100p')
            || nativeManager.closest('.flex-container')
            || panel.querySelector('.extensions_block > div')
            || panel.firstElementChild;
    }

    function tryInstall() {
        if (window.__stExtensionStudioInstalled) return true;
        const panel = byId('rm_extensions_block');
        const nativeManager = byId('extensions_details');
        const nativeInstall = byId('third_party_extension_button');
        const columns = [byId('extensions_settings'), byId('extensions_settings2')];
        if (!panel || !nativeManager || !nativeInstall || columns.some(x => !x)) return false;
        const header = findHeader(panel, nativeManager);
        if (!header) return false;
        window.__stExtensionStudioInstalled = true;
        window.__stExtensionStudioBooting = false;
        mountExtensionStudio(panel, nativeManager, nativeInstall, columns, header);
        return true;
    }

    function mountExtensionStudio(panel, nativeManager, nativeInstall, columns, header) {

    const make = (tag, value, cls) => {
        const node = document.createElement(tag);
        if (value !== undefined) node.textContent = value;
        if (cls) node.className = cls;
        return node;
    };
    const button = (name, callback, cls) => {
        const node = make('button', name, cls);
        node.type = 'button';
        node.addEventListener('click', callback);
        return node;
    };
    const clean = value => String(value ?? '').trim();
    const setText = (node, value) => {
        if (node && node.textContent !== value) node.textContent = value;
    };
    const setHidden = (node, hidden) => {
        if (node && node.hidden !== hidden) node.hidden = hidden;
    };

    let apiPromise;
    let extensionApi = null;
    const api = () => apiPromise ||= import(
        new URL('scripts/extensions.js', document.baseURI).href
    );

    const hub = make('section', undefined, 'st-ex-hub');
    hub.id = 'st-extension-studio';

    const filterSelect = make('select', undefined, 'st-ex-filter');
    filterSelect.id = 'st-ex-filter';
    filterSelect.setAttribute('aria-label', 'Lọc tiện ích');
    const filterOptions = {
        settings: make('option', 'Cài đặt tiện ích'),
        all: make('option', 'Quản lý: Tất cả'),
        enabled: make('option', 'Quản lý: Đang bật'),
        disabled: make('option', 'Quản lý: Đang tắt'),
        thirdParty: make('option', 'Quản lý: Cài thêm'),
    };
    filterOptions.settings.value = 'settings';
    filterOptions.all.value = 'all';
    filterOptions.enabled.value = 'enabled';
    filterOptions.disabled.value = 'disabled';
    filterOptions.thirdParty.value = 'third-party';
    filterSelect.append(
        filterOptions.settings,
        filterOptions.all,
        filterOptions.enabled,
        filterOptions.disabled,
        filterOptions.thirdParty
    );

    const optionsButton = button('Tùy chọn khác', showOptions, 'st-ex-menu-button');
    optionsButton.id = 'st-ex-options';

    const toolbar = make('div', undefined, 'st-ex-toolbar');
    toolbar.id = 'st-ex-toolbar';
    toolbar.append(filterSelect, optionsButton);

    const backButton = button('Quay lại', showList, 'st-ex-back');
    backButton.id = 'st-ex-back';
    const detailTitle = make('h3', '', 'st-ex-detail-title');
    detailTitle.id = 'st-ex-detail-title';
    const detailMenuButton = button('Tùy chọn', () => {
        if (!currentEntry) return;
        showEntryMenu(currentEntry.name, currentEntry.manifest, detailMenuButton);
    }, 'st-ex-menu-button');
    detailMenuButton.id = 'st-ex-detail-menu';
    const detailBar = make('div', undefined, 'st-ex-detail-bar');
    detailBar.id = 'st-ex-detail-bar';
    detailBar.hidden = true;
    detailBar.append(backButton, detailTitle, detailMenuButton);

    const search = make('input', undefined, 'st-ex-search');
    search.id = 'st-ex-search';
    search.type = 'search';
    search.placeholder = 'Tìm tiện ích';
    search.setAttribute('aria-label', 'Tìm tiện ích');

    const list = make('div', undefined, 'st-ex-list');
    list.id = 'st-ex-list';

    hub.append(toolbar, detailBar, search, list);
    header.after(hub);

    const nativeTitle = header.querySelector('h3');
    if (nativeTitle) {
        nativeTitle.textContent = 'Tiện ích mở rộng';
        nativeTitle.removeAttribute('data-i18n');
    }

    const extrasRows = [
        panel.querySelector('.extensions_block > .alignitemscenter.flex-container.justifyCenter.wide100p'),
        panel.querySelector('.extensions_block > .alignitemsflexstart.flex-container.wide100p'),
        byId('extensions_url')?.closest('.flex-container'),
        byId('extensions_autoconnect')?.closest('.flex-container'),
    ].filter((row, idx, arr) => row && row !== header && arr.indexOf(row) === idx);
    for (const row of extrasRows) row.classList.add('st-ex-native-extras');
    panel.classList.add('st-ex-ready');

    let currentMode = 'list';
    let currentConfig = null;
    let currentEntry = null;
    let dataSignature = '';
    let filterText = '';
    let filterMode = 'settings';

    function hideDocLinks(root) {
        if (!root) return;
        for (const link of root.querySelectorAll('a[href^="http"], a.notes-link, a.topRightInset')) {
            if (!link.hidden) link.hidden = true;
            if (link.getAttribute('aria-hidden') !== 'true') link.setAttribute('aria-hidden', 'true');
            if (link.tabIndex !== -1) link.tabIndex = -1;
        }
    }

    function expandPrimaryDrawer(container) {
        if (!container) return;
        const drawer = container.classList.contains('inline-drawer')
            ? container
            : container.querySelector('.inline-drawer');
        if (!drawer) return;
        const content = drawer.querySelector(':scope > .inline-drawer-content');
        const toggle = drawer.querySelector(':scope > .inline-drawer-toggle');
        if (!content || !toggle) return;
        const style = window.getComputedStyle(content);
        if (style.display === 'none') toggle.click();
    }

    function mode(modeName, config = null, entry = null, customTitle = '') {
        currentMode = modeName;
        panel.classList.remove('st-ex-detail', 'st-ex-all', 'st-ex-extras');
        for (const column of columns) column.classList.remove('st-ex-visible-column');
        for (const node of panel.querySelectorAll('.st-ex-selected')) {
            node.classList.remove('st-ex-selected');
        }
        currentConfig = config;
        currentEntry = entry;
        if (modeName === 'detail' && config) {
            panel.classList.add('st-ex-detail');
            config.classList.add('st-ex-selected');
            for (const column of columns) {
                if (column.contains(config)) column.classList.add('st-ex-visible-column');
            }
            hideDocLinks(config);
            expandPrimaryDrawer(config);
            setText(detailTitle, customTitle || (entry ? displayName(entry.name, entry.manifest) : 'Cài đặt tiện ích'));
            setHidden(detailMenuButton, !entry);
        } else if (modeName === 'all') {
            panel.classList.add('st-ex-all');
            for (const column of columns) hideDocLinks(column);
            setText(detailTitle, 'Mọi cấu hình gốc');
            setHidden(detailMenuButton, true);
        } else if (modeName === 'extras') {
            panel.classList.add('st-ex-extras');
            setText(detailTitle, 'Cài đặt kết nối');
            setHidden(detailMenuButton, true);
        }
        const isList = modeName === 'list';
        setHidden(toolbar, !isList);
        setHidden(detailBar, isList);
        setHidden(list, !isList);
        setHidden(search, !isList);
        if (isList) optionsButton.focus({ preventScroll: true });
        else backButton.focus({ preventScroll: true });
    }

    function showList() {
        mode('list');
    }

    function popup(title, items, returnFocus) {
        const dialog = make('dialog', undefined, 'st-ex-popup');
        dialog.setAttribute('aria-label', title);
        const heading = make('h3', title);
        heading.setAttribute('aria-hidden', 'true');
        dialog.append(heading);
        let chosen = false;
        for (const item of items) {
            const choice = button(item.label, () => {
                chosen = true;
                dialog.close();
                item.run();
            }, item.danger ? 'st-ex-danger' : undefined);
            dialog.append(choice);
        }
        dialog.append(button('Đóng', () => dialog.close(), 'st-ex-close'));
        dialog.addEventListener('close', () => {
            dialog.remove();
            if (!chosen && returnFocus?.isConnected) {
                returnFocus.focus({ preventScroll: true });
            }
        });
        document.body.append(dialog);
        dialog.showModal();
    }

    function displayName(name, manifest) {
        return clean(manifest?.display_name) || clean(name.replace(/^third-party\/?/, ''));
    }

    function normalized(value) {
        return clean(value).toLowerCase().normalize('NFKD')
            .replace(/[\u0300-\u036f]/g, '').replace(/[^\p{L}\p{N}]/gu, '');
    }

    function extractPanelTitle(node, fallbackIndex) {
        const headingEl = node.querySelector(
            ':scope > .inline-drawer > .inline-drawer-toggle .inline-drawer-header, '
            + ':scope > .inline-drawer-toggle .inline-drawer-header, '
            + '.inline-drawer-header, h2, h3, h4, summary, .standoutHeader, b, strong'
        );
        if (headingEl) {
            const clone = headingEl.cloneNode(true);
            clone.querySelectorAll('i, svg, button, input, .inline-drawer-icon, .fa, .fa-solid, .fa-regular, .fa-brands').forEach(el => el.remove());
            const text = clean(clone.textContent).replace(/\s+/g, ' ');
            if (text) return text;
        }
        const rawId = clean(node.id).replace(/(_container|_settings|_block|_drawer|_panel)$/i, '').replace(/[_-]+/g, ' ');
        return rawId || ('Cấu hình tiện ích #' + (fallbackIndex + 1));
    }

    function scanDomSettingsPanels() {
        const panels = [];
        columns.forEach((column, colIdx) => {
            Array.from(column.children).forEach((child, childIdx) => {
                if (!child.children.length && !clean(child.textContent)) return;
                const title = extractPanelTitle(child, panels.length);
                const panelKey = clean(child.id) || ('dom-' + colIdx + '-' + childIdx + '-' + normalized(title).slice(0, 24));
                panels.push({ node: child, title, panelKey });
            });
        });
        return panels;
    }

    function findSettings(name, manifest) {
        const pieces = name.split('/');
        const short = pieces[pieces.length - 1];
        const keys = new Set([
            normalized(name),
            normalized(short),
            normalized('third-party' + short),
            normalized(displayName(name, manifest)),
        ].filter(k => k.length >= 2));

        const panels = scanDomSettingsPanels();
        const extractMeta = item => {
            const node = item.node;
            const rawId = clean(node.id).replace(/(_container|_settings|_block|_drawer|_panel)$/i, '');
            return {
                idNorm: normalized(rawId),
                fullIdNorm: normalized(node.id),
                dataExt: normalized(node.dataset?.extension || node.dataset?.name || ''),
                headingNorm: normalized(item.title),
            };
        };

        for (const item of panels) {
            const { idNorm, fullIdNorm, dataExt, headingNorm } = extractMeta(item);
            if ((idNorm && keys.has(idNorm)) || (fullIdNorm && keys.has(fullIdNorm))
                || (dataExt && keys.has(dataExt)) || (headingNorm && keys.has(headingNorm))) {
                return item.node;
            }
        }
        for (const item of panels) {
            const { idNorm, fullIdNorm, headingNorm } = extractMeta(item);
            for (const key of keys) {
                if (key.length < 3) continue;
                if ((idNorm && (idNorm.includes(key) || key.includes(idNorm)))
                    || (fullIdNorm && fullIdNorm.includes(key))
                    || (headingNorm && (headingNorm.includes(key) || key.includes(headingNorm)))) {
                    return item.node;
                }
            }
        }
        return null;
    }

    async function nativeManage(name, actionClass = '') {
        const externalId = name.replace(/^third-party/, '');
        nativeManager.click();
        if (!name) return;
        const getTarget = () => {
            const root = document.querySelector('.extensions_info');
            return Array.from(root?.querySelectorAll('.extension_block') || [])
                .find(el => el.dataset.name === externalId) || null;
        };
        let row = getTarget();
        if (!row) {
            row = await new Promise(resolve => {
                const timer = setTimeout(() => {
                    observer.disconnect();
                    resolve(null);
                }, 3500);
                const observer = new MutationObserver(() => {
                    const found = getTarget();
                    if (!found) return;
                    clearTimeout(timer);
                    observer.disconnect();
                    resolve(found);
                });
                observer.observe(document.body, { childList: true, subtree: true });
            });
        }
        if (!row) return;
        const target = actionClass && row.querySelector('.' + actionClass);
        if (target) target.click();
        else {
            row.tabIndex = -1;
            row.focus({ preventScroll: true });
            row.scrollIntoView({ block: 'nearest', behavior: 'auto' });
        }
    }

    async function updateAll(selector) {
        nativeManager.click();
        let tries = 0;
        const attempt = () => {
            const el = document.querySelector(selector);
            if (el) el.click();
            else if (++tries < 30) setTimeout(attempt, 100);
        };
        setTimeout(attempt, 80);
    }

    async function exportList() {
        const module = await api();
        const data = module.extensionNames.map(name => {
            const manifest = module.getExtensionManifest(name) || {};
            return {
                name,
                display_name: displayName(name, manifest),
                type: module.extensionTypes[name] || '',
                version: clean(manifest.version),
                repository: clean(
                    typeof manifest.homepage === 'string' ? manifest.homepage :
                    typeof manifest.repository === 'string' ? manifest.repository : ''
                ),
            };
        });
        const payload = { format: 'sillytavern-extension-inventory-v1', extensions: data };
        const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json;charset=utf-8' });
        const url = URL.createObjectURL(blob);
        const anchor = document.createElement('a');
        anchor.href = url;
        anchor.download = 'sillytavern-extensions-list.json';
        document.body.append(anchor);
        anchor.click();
        anchor.remove();
        setTimeout(() => URL.revokeObjectURL(url), 60000);
    }

    function showOptions() {
        popup('Tùy chọn tiện ích', [
            { label: 'Cài tiện ích từ Git', run: () => nativeInstall.click() },
            {
                label: 'Cập nhật tất cả',
                run: () => updateAll('.extensions_info .extensions_toolbar button:first-child'),
            },
            {
                label: 'Cập nhật các tiện ích đang bật',
                run: () => updateAll('.extensions_info .extensions_toolbar button:nth-child(2)'),
            },
            { label: 'Quản lý tiện ích', run: () => nativeManage('') },
            {
                label: byId('extensions_notify_updates')?.checked
                    ? 'Tắt thông báo cập nhật'
                    : 'Bật thông báo cập nhật',
                run: () => byId('extensions_notify_updates')?.click(),
            },
            { label: 'Xuất danh sách tiện ích', run: () => void exportList() },
            { label: 'Hiển thị mọi cấu hình gốc', run: () => mode('all') },
        ], optionsButton);
    }

    async function toggleExtension(name, disabled) {
        const module = await api();
        if (disabled) await module.enableExtension(name);
        else await module.disableExtension(name);
        render(true);
    }

    function showEntryMenu(name, manifest, focusTarget) {
        const external = name.startsWith('third-party');
        const disabled = Boolean(extensionApi?.extension_settings?.disabledExtensions?.includes(name));
        const matchedConfig = !disabled ? findSettings(name, manifest) : null;
        const items = [];
        if (matchedConfig && !(currentMode === 'detail' && currentEntry?.name === name)) {
            items.push({ label: 'Mở cài đặt tiện ích', run: () => mode('detail', matchedConfig, { name, manifest }) });
        }
        items.push({
            label: disabled ? 'Bật tiện ích' : 'Tắt tiện ích',
            run: () => void toggleExtension(name, disabled),
        });
        if (external) {
            items.push({ label: 'Cập nhật', run: () => void nativeManage(name, 'btn_update') });
            if (manifest?.hooks?.clean) {
                items.push({ label: 'Dọn dữ liệu', run: () => void nativeManage(name, 'btn_clean') });
            }
            items.push(
                { label: 'Chuyển nhánh', run: () => void nativeManage(name, 'btn_branch') },
                { label: 'Chuyển vị trí', run: () => void nativeManage(name, 'btn_move') },
                { label: 'Xóa tiện ích', danger: true, run: () => void nativeManage(name, 'btn_delete') }
            );
        }
        items.push({ label: 'Quản lý nâng cao', run: () => void nativeManage(name) });
        popup(displayName(name, manifest), items, focusTarget);
    }

    async function enterExtension(name, manifest, focusTarget = null) {
        const disabled = Boolean(extensionApi?.extension_settings?.disabledExtensions?.includes(name));
        const config = !disabled ? findSettings(name, manifest) : null;
        if (config) {
            mode('detail', config, { name, manifest });
        } else {
            showEntryMenu(name, manifest, focusTarget);
        }
    }

    function updateFilterCounts(names, disabledList, domCount) {
        const disabledSet = new Set(disabledList);
        let enabledCount = 0;
        let disabledCount = 0;
        let thirdPartyCount = 0;
        for (const name of names) {
            if (disabledSet.has(name)) disabledCount++;
            else enabledCount++;
            if (name.startsWith('third-party')) thirdPartyCount++;
        }
        setText(filterOptions.settings, `Cài đặt tiện ích (${domCount})`);
        setText(filterOptions.all, `Quản lý: Tất cả (${names.length})`);
        setText(filterOptions.enabled, `Quản lý: Đang bật (${enabledCount})`);
        setText(filterOptions.disabled, `Quản lý: Đang tắt (${disabledCount})`);
        setText(filterOptions.thirdParty, `Quản lý: Cài thêm (${thirdPartyCount})`);
    }

    function bindLongPress(target, onTrigger) {
        let longTimer = 0;
        let clearTimer = 0;
        let startX = 0;
        let startY = 0;
        const cancel = () => {
            if (longTimer) {
                clearTimeout(longTimer);
                longTimer = 0;
            }
        };
        const fire = () => {
            if (document.querySelector('.st-ex-popup[open]')) return;
            target.dataset.longPressed = '1';
            clearTimeout(clearTimer);
            clearTimer = setTimeout(() => {
                target.dataset.longPressed = '0';
            }, 1100);
            onTrigger();
        };
        target.addEventListener('pointerdown', event => {
            if (event.button !== 0) return;
            startX = event.clientX;
            startY = event.clientY;
            cancel();
            longTimer = setTimeout(fire, 550);
        });
        target.addEventListener('pointermove', event => {
            if (!longTimer) return;
            if (Math.hypot(event.clientX - startX, event.clientY - startY) > 10) cancel();
        });
        for (const ev of ['pointerup', 'pointerleave', 'pointercancel']) {
            target.addEventListener(ev, cancel);
        }
        target.addEventListener('contextmenu', event => {
            event.preventDefault();
            cancel();
            fire();
        });
        target.addEventListener('keydown', event => {
            if (event.key === 'ContextMenu' || (event.shiftKey && event.key === 'F10')) {
                event.preventDefault();
                cancel();
                fire();
            }
        });
    }

    function render(force = false) {
        const module = extensionApi;
        const names = module?.extensionNames ? module.extensionNames.slice() : [];
        const states = (module?.extension_settings?.disabledExtensions || []).slice();
        const domPanels = scanDomSettingsPanels();
        if (!names.length && !domPanels.length) return;
        updateFilterCounts(names, states, domPanels.length);
        const domSig = domPanels.map(item => item.panelKey + ':' + item.title);
        const signature = JSON.stringify([names, states, domSig, filterMode, filterText]);
        if (!force && dataSignature === signature) return;
        dataSignature = signature;

        const disabledSet = new Set(states);
        const fragment = document.createDocumentFragment();
        const words = normalized(filterText);
        let renderedCount = 0;

        const findExtensionForPanel = (panelItem) => {
            if (!module || !names.length) return null;
            const node = panelItem.node;
            const rawId = clean(node.id).replace(/(_container|_settings|_block|_drawer|_panel)$/i, '');
            const panelKeys = new Set([
                normalized(rawId),
                normalized(node.id),
                normalized(node.dataset?.extension || node.dataset?.name || ''),
                normalized(panelItem.title),
            ].filter(k => k.length >= 2));

            const candidates = names.map(extName => {
                const manifest = module.getExtensionManifest(extName) || {};
                const pieces = extName.split('/');
                const short = pieces[pieces.length - 1];
                const extKeys = [
                    normalized(extName),
                    normalized(short),
                    normalized('third-party' + short),
                    normalized(displayName(extName, manifest)),
                ].filter(k => k.length >= 2);
                return { name: extName, manifest, extKeys };
            });

            for (const cand of candidates) {
                if (cand.extKeys.some(k => panelKeys.has(k))) return cand;
            }
            for (const cand of candidates) {
                for (const pk of panelKeys) {
                    if (pk.length < 3) continue;
                    if (cand.extKeys.some(ek => ek.length >= 3 && (ek.includes(pk) || pk.includes(ek)))) {
                        return cand;
                    }
                }
            }
            return null;
        };

        if (filterMode === 'settings') {
            for (const item of domPanels) {
                const matched = findExtensionForPanel(item);
                const extName = matched?.name || '';
                const manifest = matched?.manifest || null;
                if (words && !normalized(item.title + ' ' + item.panelKey + ' ' + extName).includes(words)) continue;
                const disabled = extName ? disabledSet.has(extName) : false;
                const external = extName.startsWith('third-party');

                const card = make('article', undefined, disabled ? 'st-ex-card st-ex-card-disabled' : 'st-ex-card');
                card.dataset.extensionName = extName || item.panelKey;

                if (extName) {
                    const toggle = make('input', undefined, 'st-ex-toggle');
                    toggle.type = 'checkbox';
                    toggle.setAttribute('role', 'switch');
                    toggle.checked = !disabled;
                    toggle.setAttribute('aria-label', `Bật/Tắt ${item.title}`);
                    toggle.addEventListener('change', async () => {
                        toggle.disabled = true;
                        try {
                            await toggleExtension(extName, disabled);
                        } finally {
                            toggle.disabled = false;
                        }
                    });
                    card.append(toggle);
                }

                const heading = make('h4');
                const title = button(item.title, () => {
                    if (title.dataset.longPressed === '1') {
                        title.dataset.longPressed = '0';
                        return;
                    }
                    mode('detail', item.node, matched ? { name: extName, manifest } : null, item.title);
                }, 'st-ex-entry-title');
                title.setAttribute('aria-label', item.title + (disabled ? ', đã tắt' : ''));
                title.setAttribute('aria-haspopup', 'menu');
                heading.append(title);
                card.append(heading);

                if (matched) {
                    const metaParts = [
                        external ? 'Cài thêm' : '',
                        clean(manifest?.version) ? 'v' + clean(manifest.version) : '',
                        disabled ? 'Đã tắt' : '',
                    ].filter(Boolean);
                    if (metaParts.length) {
                        const metadata = make('span', metaParts.join(' · '), 'st-ex-meta');
                        metadata.setAttribute('aria-hidden', 'true');
                        card.append(metadata);
                    }
                    bindLongPress(title, () => showEntryMenu(extName, manifest, title));
                } else {
                    bindLongPress(title, () => popup(item.title, [
                        { label: 'Mở cài đặt tiện ích', run: () => mode('detail', item.node, null, item.title) },
                        { label: 'Quản lý tiện ích', run: () => nativeManage('') },
                    ], title));
                }

                fragment.append(card);
                renderedCount++;
            }
            if (!renderedCount) {
                fragment.append(make('p', 'Không có bảng cài đặt tiện ích nào phù hợp.', 'st-ex-empty'));
            }
            list.replaceChildren(fragment);
            return;
        }

        for (const name of names) {
            const disabled = disabledSet.has(name);
            const external = name.startsWith('third-party');
            if (filterMode === 'enabled' && disabled) continue;
            if (filterMode === 'disabled' && !disabled) continue;
            if (filterMode === 'third-party' && !external) continue;

            const manifest = module.getExtensionManifest(name) || {};
            const label = displayName(name, manifest);
            if (words && !normalized(label + ' ' + name).includes(words)) continue;

            const card = make('article', undefined, disabled ? 'st-ex-card st-ex-card-disabled' : 'st-ex-card');
            card.dataset.extensionName = name;

            const toggle = make('input', undefined, 'st-ex-toggle');
            toggle.type = 'checkbox';
            toggle.setAttribute('role', 'switch');
            toggle.checked = !disabled;
            toggle.setAttribute('aria-label', `Bật/Tắt ${label}`);
            toggle.addEventListener('change', async () => {
                toggle.disabled = true;
                try {
                    await toggleExtension(name, disabled);
                } finally {
                    toggle.disabled = false;
                }
            });

            const heading = make('h4');
            const title = button(label, () => {
                if (title.dataset.longPressed === '1') {
                    title.dataset.longPressed = '0';
                    return;
                }
                void enterExtension(name, manifest, title);
            }, 'st-ex-entry-title');
            title.setAttribute('aria-label', label + (disabled ? ', đã tắt' : ''));
            title.setAttribute('aria-haspopup', 'menu');
            heading.append(title);

            const metaParts = [
                external ? 'Cài thêm' : '',
                clean(manifest.version) ? 'v' + clean(manifest.version) : '',
                disabled ? 'Đã tắt' : '',
            ].filter(Boolean);
            const metadata = make('span', metaParts.join(' · '), 'st-ex-meta');
            metadata.setAttribute('aria-hidden', 'true');

            card.append(toggle, heading, metadata);
            bindLongPress(title, () => showEntryMenu(name, manifest, title));
            fragment.append(card);
            renderedCount++;
        }

        const active = document.activeElement;
        const activeCard = active && list.contains(active) ? active.closest('.st-ex-card') : null;
        const focusName = activeCard?.dataset.extensionName || '';
        const focusRole = active?.classList.contains('st-ex-toggle') ? '.st-ex-toggle'
            : active?.classList.contains('st-ex-entry-title') ? '.st-ex-entry-title' : '';

        if (!renderedCount) {
            fragment.append(make('p', 'Không có tiện ích phù hợp.', 'st-ex-empty'));
        }
        list.replaceChildren(fragment);

        if (focusName && focusRole) {
            const match = Array.from(list.querySelectorAll('.st-ex-card'))
                .find(el => el.dataset.extensionName === focusName);
            match?.querySelector(focusRole)?.focus({ preventScroll: true });
        }
    }

    filterSelect.addEventListener('change', () => {
        filterMode = filterSelect.value || 'all';
        render();
    });

    search.addEventListener('input', () => {
        filterText = search.value;
        render();
    });

    api().then(module => {
        extensionApi = module;
        render();
    }).catch(error => {
        console.error('[Extension Studio] Native extensions unavailable', error);
    });

    let lastSyncKey = '';
    const refresh = () => {
        const module = extensionApi;
        if (!module) return;
        const syncKey = JSON.stringify([
            module.extensionNames?.length || 0,
            module.extension_settings?.disabledExtensions || [],
            columns.map(c => c.children.length),
        ]);
        if (syncKey !== lastSyncKey) {
            lastSyncKey = syncKey;
            render();
        }
    };

    let domRefreshTimer = 0;
    const scheduleDomRefresh = () => {
        clearTimeout(domRefreshTimer);
        domRefreshTimer = setTimeout(() => render(), 150);
    };
    const columnsObserver = new MutationObserver(scheduleDomRefresh);
    for (const column of columns) {
        columnsObserver.observe(column, { childList: true });
    }

    const visibilityObserver = new MutationObserver(refresh);
    visibilityObserver.observe(panel, { attributes: true, attributeFilter: ['class'] });

    let refreshAttempts = 0;
    const refreshTimer = setInterval(() => {
        refresh();
        if (extensionApi?.extensionNames?.length || ++refreshAttempts >= 80) {
            clearInterval(refreshTimer);
        }
    }, 750);
    }

    if (!tryInstall()) {
        let bootTries = 0;
        const bootTimer = setInterval(() => {
            if (tryInstall() || ++bootTries >= 60) {
                clearInterval(bootTimer);
                window.__stExtensionStudioBooting = false;
            }
        }, 300);
    }
})();
