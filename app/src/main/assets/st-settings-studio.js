(() => {
    'use strict';
    if (window.__stSettingsStudio) return;

    const byId = id => document.getElementById(id);
    const clean = v => String(v ?? '').trim();
    const make = (tag, text, cls) => {
        const el = document.createElement(tag);
        if (text !== undefined) el.textContent = text;
        if (cls) el.className = cls;
        return el;
    };
    const btn = (label, onClick, cls) => {
        const el = make('button', label, cls);
        el.type = 'button';
        el.addEventListener('click', onClick);
        return el;
    };
    const setText = (el, val) => {
        if (el && el.textContent !== val) el.textContent = val;
    };
    const setHidden = (el, hidden) => {
        if (el && el.hidden !== hidden) el.hidden = hidden;
    };
    const normalized = v => clean(v).toLowerCase().normalize('NFD')
        .replace(/[\u0300-\u036f]/g, '');

    function emitNative(el, eventName) {
        if (!el) return;
        el.dispatchEvent(new Event(eventName, { bubbles: true }));
        if (window.jQuery) {
            try { window.jQuery(el).trigger(eventName); } catch (_) {}
        }
    }

    function clickNative(el) {
        if (!el) return;
        el.click();
    }

    function hideDocLinks(root) {
        if (!root) return;
        for (const a of root.querySelectorAll('a[href^="http"], a.notes-link, a.topRightInset')) {
            if (!a.hidden) a.hidden = true;
            if (a.getAttribute('aria-hidden') !== 'true') a.setAttribute('aria-hidden', 'true');
            if (a.tabIndex !== -1) a.tabIndex = -1;
        }
    }

    function popup(title, items, returnFocus) {
        const dialog = make('dialog', undefined, 'st-ss-popup');
        dialog.setAttribute('aria-label', title);
        const h = make('h3', title);
        h.setAttribute('aria-hidden', 'true');
        dialog.append(h);
        let chosen = false;
        for (const item of items) {
            const choice = btn(item.label, () => {
                chosen = true;
                dialog.close();
                item.run();
            }, item.danger ? 'st-ss-danger' : undefined);
            dialog.append(choice);
        }
        dialog.append(btn('Đóng', () => dialog.close(), 'st-ss-close'));
        dialog.addEventListener('close', () => {
            dialog.remove();
            if (!chosen && returnFocus?.isConnected) {
                returnFocus.focus({ preventScroll: true });
            }
        });
        document.body.append(dialog);
        dialog.showModal();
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
            if (document.querySelector('.st-ss-popup[open]')) return;
            target.dataset.longPressed = '1';
            clearTimeout(clearTimer);
            clearTimer = setTimeout(() => {
                target.dataset.longPressed = '0';
            }, 1100);
            onTrigger();
        };
        target.addEventListener('pointerdown', e => {
            if (e.button !== 0) return;
            startX = e.clientX;
            startY = e.clientY;
            cancel();
            longTimer = setTimeout(fire, 550);
        });
        target.addEventListener('pointermove', e => {
            if (!longTimer) return;
            if (Math.hypot(e.clientX - startX, e.clientY - startY) > 10) cancel();
        });
        for (const ev of ['pointerup', 'pointerleave', 'pointercancel']) {
            target.addEventListener(ev, cancel);
        }
        target.addEventListener('contextmenu', e => {
            e.preventDefault();
            cancel();
            fire();
        });
        target.addEventListener('keydown', e => {
            if (e.key === 'ContextMenu' || (e.shiftKey && e.key === 'F10')) {
                e.preventDefault();
                cancel();
                fire();
            }
        });
    }

    function syncSelectOptions(mirror, nativeSel) {
        if (!mirror || !nativeSel) return;
        const opts = Array.from(nativeSel.options || []);
        const sig = JSON.stringify(opts.map(o => [o.value, o.textContent, o.disabled]));
        if (mirror.dataset.stSsOptSig !== sig) {
            mirror.dataset.stSsOptSig = sig;
            const frag = document.createDocumentFragment();
            for (const o of opts) {
                const opt = document.createElement('option');
                opt.value = o.value;
                opt.textContent = o.textContent;
                opt.disabled = o.disabled;
                frag.append(opt);
            }
            mirror.replaceChildren(frag);
        }
        if (mirror.value !== nativeSel.value) mirror.value = nativeSel.value;
    }

    function createSwitchRow(label, nativeId) {
        const row = make('label', undefined, 'st-ss-switch-row');
        const text = make('span', label);
        const input = make('input');
        input.type = 'checkbox';
        input.setAttribute('role', 'switch');
        input.addEventListener('change', () => {
            const native = byId(nativeId);
            if (!native) return;
            if (native.checked !== input.checked) {
                native.checked = input.checked;
                emitNative(native, 'change');
                emitNative(native, 'input');
            }
        });
        row.append(text, input);
        return {
            row,
            sync() {
                const native = byId(nativeId);
                setHidden(row, !native);
                if (!native) return;
                if (input.checked !== Boolean(native.checked)) input.checked = Boolean(native.checked);
            },
        };
    }

    function createSelectField(label, nativeId) {
        const wrap = make('div', undefined, 'st-ss-field');
        const lbl = make('label', label, 'st-ss-label');
        const select = make('select');
        const id = 'st-ss-sel-' + nativeId;
        select.id = id;
        lbl.htmlFor = id;
        select.addEventListener('change', () => {
            const native = byId(nativeId);
            if (!native) return;
            if (native.value !== select.value) {
                native.value = select.value;
                emitNative(native, 'change');
            }
        });
        wrap.append(lbl, select);
        return {
            wrap,
            select,
            sync() {
                const native = byId(nativeId);
                setHidden(wrap, !native);
                if (native) syncSelectOptions(select, native);
            },
        };
    }

    function createInputField(label, nativeId, type = 'text') {
        const wrap = make('div', undefined, 'st-ss-field');
        const lbl = make('label', label, 'st-ss-label');
        const input = make(type === 'textarea' ? 'textarea' : 'input');
        if (type !== 'textarea') input.type = type;
        const id = 'st-ss-inp-' + nativeId;
        input.id = id;
        lbl.htmlFor = id;
        input.addEventListener('input', () => {
            const native = byId(nativeId);
            if (!native) return;
            if (native.value !== input.value) {
                native.value = input.value;
                emitNative(native, 'input');
            }
        });
        input.addEventListener('change', () => {
            const native = byId(nativeId);
            if (!native) return;
            if (native.value !== input.value) {
                native.value = input.value;
            }
            emitNative(native, 'change');
        });
        wrap.append(lbl, input);
        return {
            wrap,
            input,
            sync() {
                const native = byId(nativeId);
                setHidden(wrap, !native);
                if (!native) return;
                if (document.activeElement !== input && input.value !== native.value) {
                    input.value = native.value;
                }
            },
        };
    }

    let personasModulePromise = null;
    const getPersonasModule = () => personasModulePromise ||= import(
        new URL('scripts/personas.js', document.baseURI).href
    ).catch(() => null);

    function initPersonaStudio() {
        const panel = byId('PersonaManagement');
        if (!panel || byId('st-persona-studio')) return null;

        const root = make('section', undefined, 'st-ss-root');
        root.id = 'st-persona-studio';

        const heading = make('h2', 'Hồ sơ Người dùng');
        const search = make('input');
        search.id = 'st-ps-search';
        search.type = 'search';
        search.placeholder = 'Tìm hồ sơ';
        search.setAttribute('aria-label', 'Tìm hồ sơ');

        const optionsBtn = btn('Tùy chọn khác', () => showPersonaGlobalMenu(), 'st-ss-menu-btn');
        optionsBtn.id = 'st-ps-options';

        const toolbar = make('div', undefined, 'st-ss-toolbar');
        toolbar.append(search, optionsBtn);

        const list = make('div', undefined, 'st-ss-list');
        list.id = 'st-ps-list';

        const backBtn = btn('Quay lại', () => setPersonaView('list'));
        backBtn.id = 'st-ps-back';
        const detailTitle = make('h3', '', 'st-ss-detail-title');
        const detailMenuBtn = btn('Tùy chọn', () => {
            if (activePersonaId) showPersonaEntryMenu(activePersonaId, detailMenuBtn);
        });
        const detailBar = make('div', undefined, 'st-ss-detail-bar');
        detailBar.hidden = true;
        detailBar.append(backBtn, detailTitle, detailMenuBtn);

        const descField = createInputField('Mô tả hồ sơ', 'persona_description', 'textarea');
        const posField = createSelectField('Vị trí chèn', 'persona_description_position');
        const depthField = createInputField('Độ sâu (Depth)', 'persona_depth_value', 'number');
        const roleField = createSelectField('Vai trò (Role)', 'persona_depth_role');

        const defaultLockBtn = btn('Đặt làm mặc định', () => {
            clickNative(byId('lock_persona_default'));
            setTimeout(syncPersona, 160);
        });
        const charLockBtn = btn('Khóa cho nhân vật này', () => {
            clickNative(byId('lock_persona_to_char'));
            setTimeout(syncPersona, 160);
        });
        const chatLockBtn = btn('Khóa cho cuộc trò chuyện này', () => {
            clickNative(byId('lock_user_name'));
            setTimeout(syncPersona, 160);
        });
        const lockRow = make('div', undefined, 'st-ss-actions-row');
        lockRow.append(defaultLockBtn, charLockBtn, chatLockBtn);

        const detailCard = make('div', undefined, 'st-ss-card');
        detailCard.hidden = true;
        detailCard.append(descField.wrap, posField.wrap, depthField.wrap, roleField.wrap, lockRow);

        root.append(heading, toolbar, list, detailBar, detailCard);
        panel.prepend(root);
        panel.classList.add('st-ss-active');

        let viewMode = 'list';
        let query = '';
        let activePersonaId = '';
        let lastListSig = '';

        function getPersonaRecords() {
            const ctx = window.SillyTavern?.getContext?.();
            const pu = ctx?.powerUserSettings;
            const records = [];
            const domCards = new Map();
            for (const el of panel.querySelectorAll('#user_avatar_block [data-avatar-id]')) {
                domCards.set(el.getAttribute('data-avatar-id'), el);
            }
            const selectedEl = panel.querySelector('#user_avatar_block .avatar-container.selected');
            const selectedId = selectedEl?.getAttribute('data-avatar-id') || '';
            const defaultId = pu?.default_persona || '';

            if (pu?.personas && typeof pu.personas === 'object') {
                for (const [id, name] of Object.entries(pu.personas)) {
                    const dom = domCards.get(id);
                    const isSelected = id === selectedId || Boolean(dom?.classList.contains('selected'));
                    const isDefault = id === defaultId || Boolean(dom?.classList.contains('default_persona'));
                    records.push({
                        id,
                        name: clean(name) || id,
                        isSelected,
                        isDefault,
                    });
                }
            } else {
                for (const [id, dom] of domCards.entries()) {
                    const name = clean(dom.querySelector('.ch_name')?.textContent) || id;
                    records.push({
                        id,
                        name,
                        isSelected: dom.classList.contains('selected'),
                        isDefault: dom.classList.contains('default_persona'),
                    });
                }
            }
            records.sort((a, b) => {
                if (a.isSelected !== b.isSelected) return a.isSelected ? -1 : 1;
                if (a.isDefault !== b.isDefault) return a.isDefault ? -1 : 1;
                return a.name.localeCompare(b.name, 'vi');
            });
            return records;
        }

        async function selectPersonaById(id) {
            if (!id) return;
            const mod = await getPersonasModule();
            if (typeof mod?.setUserAvatar === 'function') {
                await mod.setUserAvatar(id, { toastPersonaNameChange: false, navigateToCurrent: false });
            } else {
                const dom = panel.querySelector(`#user_avatar_block [data-avatar-id="${CSS.escape(id)}"]`);
                if (dom) dom.click();
            }
            activePersonaId = id;
            setTimeout(() => syncPersona(true), 120);
        }

        function setPersonaView(mode) {
            viewMode = mode;
            const isList = mode === 'list';
            setHidden(toolbar, !isList);
            setHidden(list, !isList);
            setHidden(detailBar, isList);
            setHidden(detailCard, isList);
            if (isList) {
                syncPersona(true);
                optionsBtn.focus({ preventScroll: true });
            } else {
                syncPersonaDetail();
                backBtn.focus({ preventScroll: true });
            }
        }

        function showPersonaGlobalMenu() {
            const notif = byId('persona_show_notifications');
            const autoLock = byId('persona_auto_lock');
            const items = [
                {
                    label: 'Tạo hồ sơ mới',
                    run: () => {
                        clickNative(byId('create_dummy_persona'));
                        setTimeout(() => syncPersona(true), 300);
                    },
                },
                { label: 'Sao lưu hồ sơ (JSON)', run: () => clickNative(byId('personas_backup')) },
                { label: 'Khôi phục hồ sơ từ tệp', run: () => clickNative(byId('personas_restore')) },
            ];
            if (notif) {
                items.push({
                    label: notif.checked ? 'Tắt thông báo đổi hồ sơ' : 'Bật thông báo đổi hồ sơ',
                    run: () => clickNative(notif),
                });
            }
            if (autoLock) {
                items.push({
                    label: autoLock.checked ? 'Tắt tự động khóa hồ sơ' : 'Bật tự động khóa hồ sơ',
                    run: () => clickNative(autoLock),
                });
            }
            popup('Tùy chọn hồ sơ', items, optionsBtn);
        }

        function showPersonaEntryMenu(id, focusTarget) {
            const rec = getPersonaRecords().find(r => r.id === id);
            const title = rec?.name || id;
            const items = [
                {
                    label: 'Chọn dùng ngay',
                    run: () => void selectPersonaById(id),
                },
            ];
            if (viewMode !== 'detail' || activePersonaId !== id) {
                items.push({
                    label: 'Chỉnh sửa hồ sơ',
                    run: async () => {
                        await selectPersonaById(id);
                        setPersonaView('detail');
                    },
                });
            }
            items.push(
                {
                    label: 'Đặt / Bỏ mặc định',
                    run: async () => {
                        await selectPersonaById(id);
                        clickNative(byId('lock_persona_default'));
                        setTimeout(() => syncPersona(true), 180);
                    },
                },
                {
                    label: 'Khóa / Mở khóa cho nhân vật hiện tại',
                    run: async () => {
                        await selectPersonaById(id);
                        clickNative(byId('lock_persona_to_char'));
                        setTimeout(() => syncPersona(true), 180);
                    },
                },
                {
                    label: 'Khóa / Mở khóa cho cuộc trò chuyện hiện tại',
                    run: async () => {
                        await selectPersonaById(id);
                        clickNative(byId('lock_user_name'));
                        setTimeout(() => syncPersona(true), 180);
                    },
                },
                {
                    label: 'Đổi tên hồ sơ',
                    run: async () => {
                        await selectPersonaById(id);
                        clickNative(byId('persona_rename_button'));
                    },
                },
                {
                    label: 'Liên kết Sổ tay Thế giới',
                    run: async () => {
                        await selectPersonaById(id);
                        clickNative(byId('persona_lore_button'));
                    },
                },
                {
                    label: 'Đổi ảnh đại diện',
                    run: async () => {
                        await selectPersonaById(id);
                        clickNative(byId('persona_set_image_button'));
                    },
                },
                {
                    label: 'Nhân bản hồ sơ',
                    run: async () => {
                        await selectPersonaById(id);
                        clickNative(byId('persona_duplicate_button'));
                        setTimeout(() => syncPersona(true), 250);
                    },
                },
                {
                    label: 'Xóa hồ sơ',
                    danger: true,
                    run: async () => {
                        await selectPersonaById(id);
                        clickNative(byId('persona_delete_button'));
                        setTimeout(() => syncPersona(true), 300);
                    },
                }
            );
            popup(title, items, focusTarget);
        }

        function syncPersonaDetail() {
            const recs = getPersonaRecords();
            const current = recs.find(r => r.id === activePersonaId) || recs.find(r => r.isSelected) || recs[0];
            if (current) {
                activePersonaId = current.id;
                setText(detailTitle, current.name);
            }
            descField.sync();
            posField.sync();
            depthField.sync();
            roleField.sync();
            const depthBlock = byId('persona_depth_position_settings');
            const showDepth = depthBlock ? window.getComputedStyle(depthBlock).display !== 'none' : true;
            setHidden(depthField.wrap, !showDepth);
            setHidden(roleField.wrap, !showDepth);

            const defNative = byId('lock_persona_default');
            const charNative = byId('lock_persona_to_char');
            const chatNative = byId('lock_user_name');
            defaultLockBtn.classList.toggle('st-ss-primary', Boolean(defNative?.classList.contains('selected') || current?.isDefault));
            charLockBtn.classList.toggle('st-ss-primary', Boolean(charNative?.classList.contains('selected')));
            chatLockBtn.classList.toggle('st-ss-primary', Boolean(chatNative?.classList.contains('selected')));
        }

        function syncPersona(force = false) {
            hideDocLinks(panel);
            if (viewMode === 'detail') {
                syncPersonaDetail();
                return;
            }
            const recs = getPersonaRecords();
            const q = normalized(query);
            const filtered = q ? recs.filter(r => normalized(r.name + ' ' + r.id).includes(q)) : recs;
            const sig = JSON.stringify(filtered);
            if (!force && sig === lastListSig) return;
            lastListSig = sig;

            const frag = document.createDocumentFragment();
            if (!filtered.length) {
                frag.append(make('p', 'Không tìm thấy hồ sơ nào.', 'st-ss-empty'));
            } else {
                for (const rec of filtered) {
                    const card = make('article', undefined, rec.isSelected ? 'st-ss-entry st-ss-entry-current' : 'st-ss-entry');
                    const h4 = make('h4');
                    const statusParts = [
                        rec.isSelected ? 'đang dùng' : '',
                        rec.isDefault ? 'mặc định' : '',
                    ].filter(Boolean);
                    const titleBtn = btn(rec.name, async () => {
                        if (titleBtn.dataset.longPressed === '1') {
                            titleBtn.dataset.longPressed = '0';
                            return;
                        }
                        await selectPersonaById(rec.id);
                        setPersonaView('detail');
                    }, 'st-ss-entry-title');
                    titleBtn.setAttribute('aria-label', statusParts.length ? `${rec.name}, ${statusParts.join(', ')}` : rec.name);
                    titleBtn.setAttribute('aria-haspopup', 'menu');
                    bindLongPress(titleBtn, () => showPersonaEntryMenu(rec.id, titleBtn));
                    h4.append(titleBtn);

                    const meta = make('span', statusParts.map(s => s[0].toUpperCase() + s.slice(1)).join(' · '), 'st-ss-meta');
                    meta.setAttribute('aria-hidden', 'true');
                    card.append(h4, meta);
                    frag.append(card);
                }
            }
            list.replaceChildren(frag);
        }

        search.addEventListener('input', () => {
            query = search.value;
            syncPersona();
        });

        posField.select.addEventListener('change', () => setTimeout(syncPersonaDetail, 80));

        return { refresh: () => syncPersona(true) };
    }

    function initFormattingStudio() {
        const panel = byId('AdvancedFormatting');
        if (!panel || byId('st-formatting-studio')) return null;

        const root = make('section', undefined, 'st-ss-root');
        root.id = 'st-formatting-studio';

        const heading = make('h2', 'Định dạng & Suy luận');
        const rawBanner = make('div', undefined, 'st-ss-raw-banner');
        rawBanner.hidden = true;
        rawBanner.append(
            make('span', 'Đang xem cấu hình gốc (Context / Instruct)'),
            btn('Quay lại chế độ gọn', () => {
                panel.classList.remove('st-ss-raw');
                setHidden(rawBanner, true);
                setHidden(compactBody, false);
                reasoningOptBtn.focus({ preventScroll: true });
            })
        );

        const reasoningSel = createSelectField('Mẫu suy luận (Reasoning)', 'reasoning_select');
        const reasoningOptBtn = btn('Tùy chọn khác', () => showFormattingMenu());
        const reasoningBar = make('div', undefined, 'st-ss-toolbar');
        reasoningBar.append(reasoningSel.select, reasoningOptBtn);

        const autoParse = createSwitchRow('Tự động phân tích suy luận', 'reasoning_auto_parse');
        const autoExpand = createSwitchRow('Tự động mở rộng khung suy nghĩ', 'reasoning_auto_expand');
        const showHidden = createSwitchRow('Hiển thị suy luận ẩn', 'reasoning_show_hidden');
        const addToPrompts = createSwitchRow('Đưa suy luận vào lời nhắc', 'reasoning_add_to_prompts');
        const maxAdditions = createInputField('Số khối suy luận tối đa', 'reasoning_max_additions', 'number');
        const prefixField = createInputField('Thẻ mở suy luận (Prefix)', 'reasoning_prefix', 'text');
        const suffixField = createInputField('Thẻ đóng suy luận (Suffix)', 'reasoning_suffix', 'text');
        const sepField = createInputField('Ký tự phân cách (Separator)', 'reasoning_separator', 'text');

        const reasoningCard = make('div', undefined, 'st-ss-card');
        reasoningCard.append(
            make('h3', 'Suy luận ẩn (Reasoning / Thinking)'),
            reasoningBar,
            autoParse.row,
            autoExpand.row,
            showHidden.row,
            addToPrompts.row,
            maxAdditions.wrap,
            prefixField.wrap,
            suffixField.wrap,
            sepField.wrap
        );

        const tokenizerField = createSelectField('Bộ đếm Token (Tokenizer)', 'tokenizer');
        const tokenPadding = createInputField('Bù trừ Token (Token Padding)', 'token_padding', 'number');
        const trimSentences = createSwitchRow('Cắt câu chưa hoàn chỉnh', 'trim_sentences_checkbox');
        const trimSpaces = createSwitchRow('Cắt khoảng trắng thừa', 'trim_spaces');
        const startReply = createInputField('Bắt đầu phản hồi bằng (Start Reply With)', 'start_reply_with', 'text');

        const tokenCard = make('div', undefined, 'st-ss-card');
        tokenCard.append(
            make('h3', 'Bộ đếm Token & Xử lý phản hồi'),
            tokenizerField.wrap,
            tokenPadding.wrap,
            trimSentences.row,
            trimSpaces.row,
            startReply.wrap
        );

        const compactBody = make('div', undefined, 'st-ss-list');
        compactBody.append(reasoningCard, tokenCard);

        root.append(heading, rawBanner, compactBody);
        panel.prepend(root);
        panel.classList.add('st-ss-active');

        function showFormattingMenu() {
            const pm = action => panel.querySelector(`[data-preset-manager-${action}="reasoning"]`);
            const items = [];
            if (pm('update')) items.push({ label: 'Cập nhật mẫu suy luận', run: () => clickNative(pm('update')) });
            if (pm('new')) items.push({ label: 'Lưu thành mẫu suy luận mới', run: () => clickNative(pm('new')) });
            if (pm('rename')) items.push({ label: 'Đổi tên mẫu suy luận', run: () => clickNative(pm('rename')) });
            if (pm('import')) items.push({ label: 'Nhập mẫu suy luận', run: () => clickNative(pm('import')) });
            if (pm('export')) items.push({ label: 'Xuất mẫu suy luận', run: () => clickNative(pm('export')) });
            if (pm('delete')) items.push({ label: 'Xóa mẫu suy luận', danger: true, run: () => clickNative(pm('delete')) });
            if (byId('af_master_import')) {
                items.push({ label: 'Nhập toàn bộ Định dạng (JSON)', run: () => clickNative(byId('af_master_import')) });
            }
            if (byId('af_master_export')) {
                items.push({ label: 'Xuất toàn bộ Định dạng (JSON)', run: () => clickNative(byId('af_master_export')) });
            }
            items.push({
                label: 'Mở Mẫu ngữ cảnh & Instruct Mode (Text Completion)',
                run: () => {
                    panel.classList.add('st-ss-raw');
                    setHidden(rawBanner, false);
                    setHidden(compactBody, true);
                    hideDocLinks(panel);
                },
            });
            popup('Tùy chọn Định dạng & Suy luận', items, reasoningOptBtn);
        }

        function syncFormatting() {
            hideDocLinks(panel);
            reasoningSel.sync();
            autoParse.sync();
            autoExpand.sync();
            showHidden.sync();
            addToPrompts.sync();
            maxAdditions.sync();
            prefixField.sync();
            suffixField.sync();
            sepField.sync();
            tokenizerField.sync();
            tokenPadding.sync();
            trimSentences.sync();
            trimSpaces.sync();
            startReply.sync();
        }

        reasoningSel.select.addEventListener('change', () => setTimeout(syncFormatting, 120));

        return { refresh: syncFormatting };
    }

    function initUserSettingsStudio() {
        const panel = byId('user-settings-block');
        if (!panel || byId('st-user-studio')) return null;

        const root = make('section', undefined, 'st-ss-root');
        root.id = 'st-user-studio';

        const heading = make('h2', 'Cài đặt chung');

        const langField = createSelectField('Ngôn ngữ giao diện SillyTavern', 'ui_language_select');
        const soundMsg = createSwitchRow('Âm thanh báo khi AI trả lời xong', 'play_message_sound');
        const soundBg = createSwitchRow('Phát âm thanh kể cả khi chạy nền', 'play_sound_unfocused');

        const cardGeneral = make('div', undefined, 'st-ss-card');
        cardGeneral.append(
            make('h3', 'Ngôn ngữ & Thông báo'),
            langField.wrap,
            soundMsg.row,
            soundBg.row
        );

        const autoLoad = createSwitchRow('Tự động mở cuộc trò chuyện gần nhất', 'auto-load-chat-checkbox');
        const autoScroll = createSwitchRow('Tự động cuộn xuống cuối khi có tin mới', 'auto_scroll_chat_to_bottom');
        const sendOnEnter = createSelectField('Hành vi phím Enter khi gửi', 'send_on_enter');
        const smoothStream = createSwitchRow('Phát trực tiếp mượt (Smooth Streaming)', 'smooth_streaming');
        const autoContinue = createSwitchRow('Tự động tiếp tục khi câu bị cắt (Auto-continue)', 'auto_continue_enabled');
        const autoContinueChat = createSwitchRow('Bật Auto-continue cho Chat Completion', 'auto_continue_allow_chat_completions');
        const autoContinueLen = createInputField('Độ dài mục tiêu Auto-continue', 'auto_continue_target_length', 'number');
        const confirmDel = createSwitchRow('Xác nhận trước khi xóa tin nhắn', 'confirm_message_delete');
        const autoSaveEdit = createSwitchRow('Tự động lưu khi sửa tin nhắn', 'auto_save_msg_edits');
        const showTokens = createSwitchRow('Hiển thị số token trên tin nhắn', 'messageTokensEnabled');
        const showTime = createSwitchRow('Hiển thị thời gian tin nhắn', 'messageTimestampsEnabled');

        const cardBehavior = make('div', undefined, 'st-ss-card');
        cardBehavior.append(
            make('h3', 'Hành vi trò chuyện'),
            autoLoad.row,
            autoScroll.row,
            sendOnEnter.wrap,
            smoothStream.row,
            autoContinue.row,
            autoContinueChat.row,
            autoContinueLen.wrap,
            confirmDel.row,
            autoSaveEdit.row,
            showTokens.row,
            showTime.row
        );

        root.append(heading, cardGeneral, cardBehavior);
        panel.prepend(root);
        panel.classList.add('st-ss-active');

        function syncUser() {
            hideDocLinks(panel);
            langField.sync();
            soundMsg.sync();
            soundBg.sync();
            autoLoad.sync();
            autoScroll.sync();
            sendOnEnter.sync();
            smoothStream.sync();
            autoContinue.sync();
            autoContinueChat.sync();
            autoContinueLen.sync();
            confirmDel.sync();
            autoSaveEdit.sync();
            showTokens.sync();
            showTime.sync();
        }

        return { refresh: syncUser };
    }

    let personaApi = null;
    let formattingApi = null;
    let userApi = null;

    function ensureInstalled() {
        if (!personaApi) personaApi = initPersonaStudio();
        if (!formattingApi) formattingApi = initFormattingStudio();
        if (!userApi) userApi = initUserSettingsStudio();
    }

    function refresh(mode) {
        ensureInstalled();
        if (!mode || mode === 'persona') personaApi?.refresh();
        if (!mode || mode === 'formatting') formattingApi?.refresh();
        if (!mode || mode === 'user') userApi?.refresh();
    }

    ensureInstalled();
    refresh();
    setTimeout(() => refresh(), 1200);

    window.__stSettingsStudio = { refresh };
})();
