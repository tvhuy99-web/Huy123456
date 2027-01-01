/* Android Preset Studio enhancements. Never creates an alternate preset store. */
(() => {
    'use strict';
    if (window.__stPresetFeaturesInstalled) return;
    const root = document.getElementById('st-preset-studio');
    const configPanel = document.getElementById('st-ps-config-panel');
    const previewButton = document.getElementById('st-ps-preview');
    const editor = document.getElementById('completion_prompt_manager_popup');
    if (!root || !configPanel || !previewButton) return;
    window.__stPresetFeaturesInstalled = true;

    const byId = id => document.getElementById(id);
    const el = (tag, label, className) => {
        const node = document.createElement(tag);
        if (label !== undefined) node.textContent = label;
        if (className) node.className = className;
        return node;
    };
    const btn = (label, onClick) => {
        const node = el('button', label);
        node.type = 'button';
        node.addEventListener('click', onClick);
        return node;
    };
    const bridgeUrl = new URL('scripts/openai.js', document.baseURI).href;
    let nativeApiPromise;
    const nativeApi = () => nativeApiPromise ||= import(bridgeUrl);
    const presetSelector = byId('settings_preset_openai');

    // Logit Bias presets are independent of Chat Completion presets.
    const logitTitle = byId('logit_bias_openai');
    const advanced = Array.from(byId('openai_settings')?.querySelectorAll(':scope > details.st-ps-group') || [])
        .find(node => node.querySelector('summary')?.textContent?.trim() === 'Cấu hình nâng cao');
    const logitBlock = logitTitle?.closest('.range-block');
    if (advanced && logitBlock) {
        const logitGroup = el('details', undefined, 'st-ps-group');
        logitGroup.id = 'st-ps-logit-bias';
        const logitSummary = el('summary', 'Logit Bias'); logitSummary.setAttribute('role', 'heading'); logitSummary.setAttribute('aria-level', '3'); logitGroup.append(logitSummary);
        advanced.append(logitGroup);
        logitGroup.append(logitBlock);
        const biasActions = {
            openai_logit_bias_new_preset: 'Tạo bộ Logit Bias',
            openai_logit_bias_import_preset: 'Nhập bộ Logit Bias',
            openai_logit_bias_export_preset: 'Xuất bộ Logit Bias',
            openai_logit_bias_delete_preset: 'Xóa bộ Logit Bias',
        };
        for (const [id, label] of Object.entries(biasActions)) {
            const icon = byId(id);
            if (!icon) continue;
            icon.title = label;
            icon.setAttribute('aria-label', label);
            icon.setAttribute('role', 'button');
            icon.tabIndex = 0;
            icon.addEventListener('keydown', event => {
                if (event.key === 'Enter' || event.key === ' ') {
                    event.preventDefault();
                    icon.click();
                }
            });
        }
    }

    // 'extensions' is the native JSON object on the selected preset.
    if (advanced) {
        const jsonGroup = el('details', undefined, 'st-ps-group');
        jsonGroup.id = 'st-ps-extensions';
        const jsonSummary = el('summary', 'Extensions JSON'); jsonSummary.setAttribute('role', 'heading'); jsonSummary.setAttribute('aria-level', '3'); jsonGroup.append(jsonSummary);
        const edit = btn('Chỉnh sửa JSON', async () => {
            edit.disabled = true;
            try {
                const api = await nativeApi();
                if (typeof api.stAndroidGetPresetExtensions !== 'function' ||
                    typeof api.stAndroidSavePresetExtensions !== 'function') {
                    throw new Error('Native Preset extensions adapter unavailable');
                }
                const value = await api.stAndroidGetPresetExtensions();
                const dialog = el('dialog', undefined, 'st-ps-popup st-ps-json-dialog');
                dialog.setAttribute('aria-label', 'Extensions JSON');
                const heading = el('h3', 'Extensions JSON');
                heading.setAttribute('aria-hidden','true');
                dialog.append(heading);
                const input = el('textarea');
                input.setAttribute('aria-label', 'Nội dung JSON');
                input.spellcheck = false;
                input.rows = 12;
                input.value = JSON.stringify(value, null, 2);
                dialog.append(input);
                const notice = el('p', '', 'st-ps-error');
                notice.setAttribute('role', 'alert');
                dialog.append(notice);
                const save = btn('Lưu', async () => {
                    let data;
                    try {
                        data = JSON.parse(input.value);
                        if (data === null || Array.isArray(data) || typeof data !== 'object') {
                            throw new Error('Extensions JSON phải là một đối tượng JSON.');
                        }
                    } catch (error) {
                        notice.textContent = error instanceof SyntaxError ?
                            'JSON không hợp lệ. Hãy kiểm tra cú pháp.' : error.message;
                        return;
                    }
                    save.disabled = true;
                    try {
                        await api.stAndroidSavePresetExtensions(data);
                        dialog.close();
                    } catch (error) {
                        console.error('[Preset Studio] Extensions JSON save error', error);
                        notice.textContent = 'Không thể lưu Extensions JSON.';
                        save.disabled = false;
                    }
                });
                dialog.append(save, btn('Hủy', () => dialog.close()));
                dialog.addEventListener('close', () => { dialog.remove(); edit.focus(); });
                document.body.append(dialog);
                dialog.showModal();
                input.focus();
            } catch (error) {
                console.error('[Preset Studio] Extensions JSON load error', error);
                window.alert('Không thể mở Extensions JSON.');
            } finally {
                edit.disabled = false;
            }
        });
        jsonGroup.append(edit);
        advanced.append(jsonGroup);
    }

    // Render EXACTLY ONE section and one heading for every native outgoing
    // Message, regardless of length. A MessageCollection contains grouped
    // message sources, but it is NOT itself an outgoing prompt. Do not add
    // extra group entries or split one message into fake "part" prompts.
    const sourceTitles = {
        main:'Lời nhắc chính', nsfw:'Lời nhắc NSFW',
        jailbreak:'Lời nhắc bổ sung', enhanceDefinitions:'Hướng dẫn mở rộng',
        worldInfoBefore:'Lorebook trước nhân vật',
        worldInfoAfter:'Lorebook sau nhân vật',
        charDescription:'Mô tả nhân vật', charPersonality:'Tính cách nhân vật',
        scenario:'Kịch bản', personaDescription:'Mô tả người dùng',
        dialogueExamples:'Ví dụ hội thoại', chatHistory:'Lịch sử trò chuyện',
        controlPrompts:'Lời nhắc điều khiển', quietPrompt:'Lời nhắc phụ',
        continueNudge:'Lời nhắc tiếp tục', groupNudge:'Lời nhắc nhóm',
        impersonate:'Nhập vai người dùng', newMainChat:'Bắt đầu cuộc trò chuyện',
        newChat:'Bắt đầu ví dụ hội thoại',
    };
    const roles = {
        system:'Hệ thống', developer:'Nhà phát triển',
        user:'Người dùng', assistant:'Trợ lý', tool:'Công cụ',
    };
    function sourceName(identifier, pm) {
        const id=String(identifier || '').trim();
        if (!id) return '';
        const known=sourceTitles[id] || pm?.getPromptById?.(id)?.name;
        if (known) return String(known).trim();
        // SillyTavern assigns UUIDs to user-defined prompts. They are
        // storage identifiers, not helpful heading labels for TalkBack.
        if (/^[0-9a-f]{8}-[0-9a-f-]{27,}$/i.test(id)) return '';
        return id;
    }
    function collectOutgoingPrompts(node, output = [], context = [], depth = 0) {
        if (!node || depth > 100) return output;
        if (Array.isArray(node)) {
            for (const child of node) collectOutgoingPrompts(child,output,context,depth+1);
            return output;
        }
        const children = typeof node.getCollection === 'function'
            ? node.getCollection()
            : Array.isArray(node.collection) ? node.collection : null;
        if (children) {
            const identifier=String(node.identifier || '').trim();
            const path=identifier && identifier !== 'root'
                ? context.concat(identifier) : context;
            collectOutgoingPrompts(children,output,path,depth+1);
        } else if (typeof node.role === 'string' &&
            (node.content || node.tool_calls?.length || node.reasoning)) {
            output.push({message:node,source:context});
        }
        return output;
    }
    function renderOutgoingPrompts(prompts, container, pm) {
        prompts.forEach(({message:msg,source},index) => {
            const item=el('section',undefined,'st-ps-preview-message');
            item.dataset.outgoingPrompt=String(index+1);
            const role=roles[msg.role] || msg.role;
            const ownSource=sourceName(msg.identifier,pm);
            const ancestorSource=source.slice().reverse()
                .map(name=>sourceName(name,pm)).find(Boolean);
            const name=ownSource || ancestorSource;
            // No extra group headings, so N native outgoing messages have
            // exactly N navigable headings, even if one is thousands of words.
            const heading='Lời nhắc '+(index+1)+(name?' · '+name:'')+' · '+role;
            item.append(el('h4',heading));
            const body=printContent(msg.content);
            if (body) item.append(el('pre',body));
            if (msg.tool_calls?.length) {
                item.append(el('pre',JSON.stringify(msg.tool_calls,null,2)));
            }
            if (typeof msg.reasoning==='string' && msg.reasoning) {
                item.append(el('pre',msg.reasoning));
            }
            container.append(item);
        });
    }
    function printContent(content) {
        if (typeof content === 'string') return content;
        if (!Array.isArray(content)) return content?.text || '';
        return content.map(item => {
            if (typeof item === 'string') return item;
            if (typeof item?.text === 'string') return item.text;
            if (item?.type?.includes('image')) return '[Hình ảnh]';
            if (item?.type?.includes('audio')) return '[Âm thanh]';
            if (item?.type?.includes('video')) return '[Video]';
            return '[Nội dung đa phương thức]';
        }).filter(Boolean).join('\n');
    }
    previewButton.addEventListener('click', async event => {
        event.preventDefault();
        event.stopImmediatePropagation();
        previewButton.disabled = true;
        try {
            const pm = (await nativeApi()).promptManager;
            if (!pm) throw new Error('Prompt Manager unavailable');
            await pm.tryGenerate(); // Original SillyTavern dry-run, never sends to AI.
            const outgoing = collectOutgoingPrompts(pm.messages);
            const dialog = el('dialog', undefined, 'st-ps-popup st-ps-preview-dialog');
            dialog.setAttribute('aria-label', 'Xem trước lời nhắc gửi tới AI');
            const heading = el('h3', 'Xem trước lời nhắc gửi tới AI');
            heading.setAttribute('aria-hidden','true');
            dialog.append(heading);
            const content = el('div', undefined, 'st-ps-assembled-preview');
            if (pm.error) {
                const warning = el('p', String(pm.error), 'st-ps-error');
                warning.setAttribute('role', 'alert');
                content.append(warning);
            }
            if (!outgoing.length) content.append(el('p', 'Không có thông điệp nào để xem trước.'));
            renderOutgoingPrompts(outgoing,content,pm);
            dialog.append(content, btn('Đóng', () => dialog.close()));
            dialog.addEventListener('close', () => { dialog.remove(); previewButton.focus(); });
            document.body.append(dialog);
            dialog.showModal();
        } catch (error) {
            console.error('[Preset Studio] Preview error', error);
            window.alert('Không thể xem trước lời nhắc.');
        } finally {
            previewButton.disabled = false;
        }
    }, { capture: true });

    // Localize interface text only. Never translate the user's prompt text.
    const translations = {
        'Inspect': 'Xem nội dung', 'Edit': 'Chỉnh sửa',
        'Prompt List': 'Danh sách lời nhắc',
        'The list of prompts associated with this marker.': 'Các lời nhắc thuộc mục đánh dấu này.',
        'Name': 'Tên', 'A name for this prompt.': 'Tên của lời nhắc.',
        'Role': 'Vai trò', 'To whom this message will be attributed.': 'Vai trò của thông điệp này.',
        'Triggers': 'Điều kiện kích hoạt',
        'Filter to specific generation types.': 'Chỉ áp dụng cho những kiểu tạo phản hồi được chọn.',
        'Position': 'Vị trí', 'Relative': 'Tương đối', 'In-chat': 'Trong cuộc trò chuyện',
        'Relative (to other prompts in prompt manager) or In-chat @ Depth.':
            'Đặt tương đối so với các lời nhắc khác hoặc chèn vào cuộc trò chuyện tại độ sâu đã chọn.',
        'Depth': 'Độ sâu',
        '0 = after the last message, 1 = before the last message, etc.':
            '0 = sau tin nhắn cuối, 1 = trước tin nhắn cuối, v.v.',
        'Order': 'Thứ tự',
        'Ordered from low/top to high/bottom, and at same order: Assistant, User, System.':
            'Sắp xếp theo thứ tự tăng dần; nếu bằng nhau: Trợ lý, Người dùng, Hệ thống.',
        "Prompt injections from other sources (World Info, Author's Note, etc.) always have a default order of 100.":
            'Lời nhắc từ nguồn khác (World Info, Ghi chú tác giả, v.v.) mặc định có thứ tự 100.',
        'Prompt': 'Nội dung lời nhắc', 'Forbid Overrides': 'Không cho phép ghi đè',
        'This prompt cannot be overridden by character cards, even if overrides are preferred.':
            'Thẻ nhân vật không được phép ghi đè lời nhắc này.',
        'Close': 'Đóng', 'Reset': 'Đặt lại', 'Save': 'Lưu',
        'Normal': 'Bình thường', 'Continue': 'Tiếp tục',
        'Impersonate': 'Nhập vai người dùng', 'Swipe': 'Đổi phản hồi',
        'Regenerate': 'Tạo lại', 'Quiet': 'Không hiển thị',
        'User': 'Người dùng', 'Assistant': 'Trợ lý', 'System': 'Hệ thống',
    };
    function translatePromptEditor() {
        if (!editor) return;
        const selector = 'h3, label span, option, .text_muted, [title]';
        for (const node of editor.querySelectorAll(selector)) {
            if (!node.children.length) {
                const original = node.textContent.trim();
                if (Object.hasOwn(translations, original) && node.textContent !== translations[original]) {
                    node.textContent = translations[original];
                }
            }
            const title = node.getAttribute('title');
            if (title && Object.hasOwn(translations, title)) {
                node.setAttribute('title', translations[title]);
                if (node.matches('button,a,input,select,textarea,.menu_button,.right_menu_button,[role="button"]') &&
                    !node.getAttribute('aria-label')) {
                    node.setAttribute('aria-label', translations[title]);
                }
            }
        }
    }
    translatePromptEditor();
    if (editor) {
        let translationTimer;
        new MutationObserver(() => {
            clearTimeout(translationTimer);
            translationTimer = setTimeout(translatePromptEditor, 25);
        }).observe(editor, { childList: true, subtree: true });
    }

    const MACRO_CATEGORIES = [
        ['all', 'Tất cả'],
        ['identity', 'Nhân vật & Người dùng'],
        ['chat', 'Hội thoại & Tin nhắn'],
        ['variables', 'Biến số (Variables)'],
        ['random', 'Ngẫu nhiên & Xúc xắc'],
        ['time', 'Thời gian & Ngày giờ'],
        ['utility', 'Điều kiện & Tiện ích'],
        ['state', 'Trạng thái & Giới hạn'],
        ['instruct', 'Hệ thống & Instruct'],
        ['extensions', 'Tiện ích mở rộng'],
    ];

    const BUILTIN_MACROS = [
        { cat: 'identity', code: '{{char}}', desc: 'Tên của nhân vật đang hoạt động.' },
        { cat: 'identity', code: '{{user}}', desc: 'Tên của người dùng hiện tại (lấy từ Hồ sơ Người dùng / Persona).' },
        { cat: 'identity', code: '{{group}}', alias: '{{charIfNotGroup}}', desc: 'Danh sách tên thành viên nhóm (kể cả đã tắt tiếng), cách nhau bằng dấu phẩy; ở chat đơn sẽ trả về tên nhân vật.' },
        { cat: 'identity', code: '{{groupNotMuted}}', desc: 'Danh sách tên các thành viên trong nhóm đang không bị tắt tiếng.' },
        { cat: 'identity', code: '{{notChar}}', desc: 'Danh sách tên tất cả người tham gia trừ nhân vật đang phát ngôn hiện tại.' },
        { cat: 'identity', code: '{{description}}', alias: '{{charDescription}}', desc: 'Toàn bộ nội dung trường Mô tả (Description) của thẻ nhân vật.' },
        { cat: 'identity', code: '{{personality}}', alias: '{{charPersonality}}', desc: 'Toàn bộ nội dung trường Tính cách (Personality) của thẻ nhân vật.' },
        { cat: 'identity', code: '{{scenario}}', alias: '{{charScenario}}', desc: 'Toàn bộ nội dung trường Kịch bản (Scenario) của thẻ nhân vật.' },
        { cat: 'identity', code: '{{persona}}', desc: 'Nội dung mô tả từ Hồ sơ Người dùng (Persona) đang bật.' },
        { cat: 'identity', code: '{{mesExamples}}', desc: 'Các ví dụ hội thoại của nhân vật đã được định dạng theo khung chat.' },
        { cat: 'identity', code: '{{mesExamplesRaw}}', desc: 'Các ví dụ hội thoại nguyên bản (chưa định dạng) từ thẻ nhân vật.' },
        { cat: 'identity', code: '{{charPrompt}}', desc: 'Lời nhắc hệ thống chính (System Prompt) ghi đè riêng trong thẻ nhân vật.' },
        { cat: 'identity', code: '{{charInstruction}}', desc: 'Chỉ dẫn sau lịch sử (Post-History Instructions) ghi đè riêng trong thẻ nhân vật.' },
        { cat: 'identity', code: '{{charDepthPrompt}}', desc: 'Ghi chú riêng của nhân vật (Character Note / Depth Prompt).' },
        { cat: 'identity', code: '{{charCreatorNotes}}', alias: '{{creatorNotes}}', desc: 'Ghi chú của tác giả tạo thẻ nhân vật.' },
        { cat: 'identity', code: '{{charFirstMessage}}', alias: '{{greeting}}, {{greeting::1}}', desc: 'Lời chào của nhân vật. Không truyền số hoặc 0 là lời chào chính; từ 1 trở đi là lời chào thay thế.' },
        { cat: 'identity', code: '{{charVersion}}', alias: '{{version}}', desc: 'Phiên bản của thẻ nhân vật.' },
        { cat: 'identity', code: '{{original}}', desc: 'Dùng trong lời nhắc ghi đè của thẻ nhân vật để chèn lại nội dung lời nhắc gốc của Preset thay vì xóa đè.' },

        { cat: 'chat', code: '{{lastMessage}}', desc: 'Nội dung tin nhắn mới nhất trong cuộc trò chuyện.' },
        { cat: 'chat', code: '{{lastUserMessage}}', desc: 'Nội dung tin nhắn gần nhất của người dùng.' },
        { cat: 'chat', code: '{{lastCharMessage}}', desc: 'Nội dung tin nhắn gần nhất của nhân vật (AI).' },
        { cat: 'chat', code: '{{lastMessageId}}', desc: 'Chỉ số (ID) của tin nhắn cuối cùng trong cuộc trò chuyện.' },
        { cat: 'chat', code: '{{firstIncludedMessageId}}', desc: 'Chỉ số (ID) của tin nhắn đầu tiên được đưa vào ngữ cảnh gửi đi.' },
        { cat: 'chat', code: '{{firstDisplayedMessageId}}', desc: 'Chỉ số (ID) của tin nhắn đầu tiên đang hiển thị trên màn hình.' },
        { cat: 'chat', code: '{{currentSwipeId}}', desc: 'Số thứ tự (bắt đầu từ 1) của lượt vuốt (swipe) đang chọn ở tin nhắn cuối.' },
        { cat: 'chat', code: '{{lastSwipeId}}', desc: 'Tổng số lượt vuốt (swipe) của tin nhắn cuối cùng.' },
        { cat: 'chat', code: '{{allChatRange}}', desc: 'Khoảng ID của toàn bộ tin nhắn trong cuộc trò chuyện (ví dụ 0-10); rỗng nếu chưa có tin nhắn.' },

        { cat: 'variables', code: '{{getvar::tên_biến}}', desc: 'Đọc giá trị của một biến cục bộ (chỉ lưu trong cuộc trò chuyện hiện tại).' },
        { cat: 'variables', code: '{{setvar::tên_biến::giá_trị}}', desc: 'Gán giá trị cho biến cục bộ (tạo mới nếu chưa có, không in văn bản ra lời nhắc).' },
        { cat: 'variables', code: '{{addvar::tên_biến::giá_trị}}', desc: 'Cộng thêm số hoặc nối thêm chuỗi vào biến cục bộ.' },
        { cat: 'variables', code: '{{incvar::tên_biến}}', desc: 'Tăng giá trị số của biến cục bộ thêm 1.' },
        { cat: 'variables', code: '{{decvar::tên_biến}}', desc: 'Giảm giá trị số của biến cục bộ đi 1.' },
        { cat: 'variables', code: '{{hasvar::tên_biến}}', alias: '{{varexists::tên_biến}}', desc: 'Kiểm tra biến cục bộ có tồn tại hay không (trả về true hoặc false).' },
        { cat: 'variables', code: '{{deletevar::tên_biến}}', alias: '{{flushvar::tên_biến}}', desc: 'Xóa một biến cục bộ khỏi cuộc trò chuyện.' },
        { cat: 'variables', code: '{{getvarkey::tên_biến::khóa}}', alias: '{{getvarindex::tên_biến::khóa}}', desc: 'Lấy giá trị theo khóa hoặc chỉ số từ biến cục bộ dạng đối tượng (JSON) hoặc mảng.' },
        { cat: 'variables', code: '{{setvarkey::tên_biến::khóa::giá_trị}}', alias: '{{setvarindex::tên_biến::khóa::giá_trị}}', desc: 'Gán giá trị cho khóa hoặc chỉ số trong biến cục bộ dạng đối tượng hoặc mảng.' },
        { cat: 'variables', code: '{{getglobalvar::tên_biến}}', desc: 'Đọc giá trị của biến toàn cục (dùng chung cho mọi cuộc trò chuyện).' },
        { cat: 'variables', code: '{{setglobalvar::tên_biến::giá_trị}}', desc: 'Gán giá trị cho biến toàn cục.' },
        { cat: 'variables', code: '{{addglobalvar::tên_biến::giá_trị}}', desc: 'Cộng thêm số hoặc nối thêm chuỗi vào biến toàn cục.' },
        { cat: 'variables', code: '{{incglobalvar::tên_biến}}', desc: 'Tăng giá trị số của biến toàn cục thêm 1.' },
        { cat: 'variables', code: '{{decglobalvar::tên_biến}}', desc: 'Giảm giá trị số của biến toàn cục đi 1.' },
        { cat: 'variables', code: '{{hasglobalvar::tên_biến}}', alias: '{{globalvarexists::tên_biến}}', desc: 'Kiểm tra biến toàn cục có tồn tại hay không (true hoặc false).' },
        { cat: 'variables', code: '{{deleteglobalvar::tên_biến}}', alias: '{{flushglobalvar::tên_biến}}', desc: 'Xóa một biến toàn cục.' },
        { cat: 'variables', code: '{{getglobalvarkey::tên_biến::khóa}}', alias: '{{getglobalvarindex::tên_biến::khóa}}', desc: 'Lấy giá trị theo khóa hoặc chỉ số từ biến toàn cục dạng đối tượng hoặc mảng.' },
        { cat: 'variables', code: '{{setglobalvarkey::tên_biến::khóa::giá_trị}}', alias: '{{setglobalvarindex::tên_biến::khóa::giá_trị}}', desc: 'Gán giá trị cho khóa hoặc chỉ số trong biến toàn cục dạng đối tượng hoặc mảng.' },

        { cat: 'random', code: '{{random::a::b::c}}', desc: 'Chọn ngẫu nhiên một mục trong danh sách; thay đổi lại mỗi lần hệ thống xử lý lời nhắc.' },
        { cat: 'random', code: '{{pick::a::b::c}}', desc: 'Chọn ngẫu nhiên một mục nhưng giữ cố định kết quả cho cùng vị trí và cuộc trò chuyện (đổi lại bằng lệnh /reroll-pick).' },
        { cat: 'random', code: '{{roll::1d20}}', alias: '{{roll::3d6+4}}', desc: 'Tung xúc xắc theo cú pháp RPG (droll), trả về tổng điểm.' },

        { cat: 'time', code: '{{time}}', desc: 'Giờ địa phương hiện tại.' },
        { cat: 'time', code: '{{time::UTC+7}}', desc: 'Giờ hiện tại theo múi giờ UTC tùy chọn (ví dụ UTC+7, UTC-5).' },
        { cat: 'time', code: '{{date}}', desc: 'Ngày hiện tại theo định dạng ngắn địa phương.' },
        { cat: 'time', code: '{{weekday}}', desc: 'Tên thứ trong tuần hiện tại.' },
        { cat: 'time', code: '{{isotime}}', desc: 'Giờ hiện tại theo chuẩn ISO (HH:mm).' },
        { cat: 'time', code: '{{isodate}}', desc: 'Ngày hiện tại theo chuẩn ISO (YYYY-MM-DD).' },
        { cat: 'time', code: '{{datetimeformat::DD/MM/YYYY HH:mm}}', desc: 'Định dạng ngày giờ hiện tại tùy ý theo chuẩn Moment.js.' },
        { cat: 'time', code: '{{idleDuration}}', alias: '{{idle_duration}}', desc: 'Khoảng thời gian đã trôi qua kể từ tin nhắn gần nhất của người dùng.' },
        { cat: 'time', code: '{{timeDiff::thời_gian_1::thời_gian_2}}', desc: 'Khoảng chênh lệch tuyệt đối (dạng dễ đọc) giữa hai mốc thời gian.' },

        { cat: 'utility', code: '{{if điều_kiện}}nội_dung{{/if}}', desc: 'Khối điều kiện: chỉ xuất nội dung nếu điều kiện đúng (thêm dấu ! trước điều kiện để đảo ngược).' },
        { cat: 'utility', code: '{{else}}', desc: 'Nhánh ngược lại dùng bên trong khối {{if ...}}...{{else}}...{{/if}}.' },
        { cat: 'utility', code: '{{// Ghi chú}}', alias: '{{//}}Nhiều dòng{{///}}', desc: 'Chú thích ẩn cho người viết Preset, bị xóa hoàn toàn trước khi gửi cho AI.' },
        { cat: 'utility', code: '{{newline}}', alias: '{{newline::2}}', desc: 'Chèn một hoặc nhiều ký tự xuống dòng.' },
        { cat: 'utility', code: '{{space}}', alias: '{{space::4}}', desc: 'Chèn một hoặc nhiều dấu cách.' },
        { cat: 'utility', code: '{{trim}}', desc: 'Xóa khoảng trắng hoặc dòng trống thừa xung quanh (cũng hỗ trợ dạng khối {{trim}}...{{/trim}}).' },
        { cat: 'utility', code: '{{noop}}', desc: 'Không làm gì và trả về chuỗi rỗng (dùng làm điểm giữ chỗ).' },
        { cat: 'utility', code: '{{input}}', desc: 'Nội dung văn bản hiện đang gõ trong ô nhập tin nhắn.' },
        { cat: 'utility', code: '{{reverse::chuỗi}}', desc: 'Đảo ngược thứ tự ký tự của chuỗi văn bản.' },
        { cat: 'utility', code: '{{outlet::tên_kênh}}', desc: 'Chèn nội dung các mục World Info / Lorebook được gán vào Outlet trùng tên.' },
        { cat: 'utility', code: '{{banned::từ_cấm}}', desc: 'Cấm một từ cụ thể (dùng cho chế độ Text Completion).' },

        { cat: 'state', code: '{{model}}', desc: 'Tên mô hình AI đang chọn ở kết nối API hiện tại.' },
        { cat: 'state', code: '{{maxContext}}', alias: '{{maxContextTokens}}', desc: 'Giới hạn tổng số token ngữ cảnh tối đa.' },
        { cat: 'state', code: '{{maxPrompt}}', alias: '{{maxPromptTokens}}', desc: 'Số token tối đa cho phần lời nhắc (ngữ cảnh trừ đi phần phản hồi).' },
        { cat: 'state', code: '{{maxResponse}}', alias: '{{maxResponseTokens}}', desc: 'Giới hạn số token phản hồi tối đa của AI.' },
        { cat: 'state', code: '{{lastGenerationType}}', desc: 'Kiểu tạo phản hồi gần nhất (normal, continue, regenerate, swipe, impersonate, quiet).' },
        { cat: 'state', code: '{{hasExtension::tên_tiện_ích}}', desc: 'Kiểm tra xem một tiện ích mở rộng có đang được cài/bật hay không (true/false).' },
        { cat: 'state', code: '{{isMobile}}', desc: 'Trả về true nếu đang chạy trên thiết bị di động, ngược lại false.' },

        { cat: 'instruct', code: '{{systemPrompt}}', desc: 'Nội dung System Prompt đang hoạt động (có tính ghi đè của thẻ nhân vật).' },
        { cat: 'instruct', code: '{{defaultSystemPrompt}}', alias: '{{instructSystem}}, {{instructSystemPrompt}}', desc: 'Nội dung System Prompt mặc định khi bật chế độ System Prompt.' },
        { cat: 'instruct', code: '{{chatStart}}', desc: 'Ký hiệu đánh dấu bắt đầu cuộc trò chuyện (Text Completion).' },
        { cat: 'instruct', code: '{{exampleSeparator}}', alias: '{{chatSeparator}}', desc: 'Ký hiệu ngăn cách giữa các khối ví dụ hội thoại.' },
        { cat: 'instruct', code: '{{instructUserPrefix}}', alias: '{{instructInput}}', desc: 'Tiền tố mở đầu tin nhắn người dùng trong chế độ Instruct.' },
        { cat: 'instruct', code: '{{instructUserSuffix}}', desc: 'Hậu tố kết thúc tin nhắn người dùng trong chế độ Instruct.' },
        { cat: 'instruct', code: '{{instructAssistantPrefix}}', alias: '{{instructOutput}}', desc: 'Tiền tố mở đầu phản hồi AI trong chế độ Instruct.' },
        { cat: 'instruct', code: '{{instructAssistantSuffix}}', alias: '{{instructSeparator}}', desc: 'Hậu tố kết thúc phản hồi AI trong chế độ Instruct.' },
        { cat: 'instruct', code: '{{instructSystemPrefix}}', desc: 'Tiền tố mở đầu thông điệp hệ thống trong chế độ Instruct.' },
        { cat: 'instruct', code: '{{instructSystemSuffix}}', desc: 'Hậu tố kết thúc thông điệp hệ thống trong chế độ Instruct.' },
        { cat: 'instruct', code: '{{instructFirstUserPrefix}}', alias: '{{instructFirstInput}}', desc: 'Tiền tố riêng cho tin nhắn người dùng đầu tiên trong Instruct.' },
        { cat: 'instruct', code: '{{instructLastUserPrefix}}', alias: '{{instructLastInput}}', desc: 'Tiền tố riêng cho tin nhắn người dùng cuối cùng trong Instruct.' },
        { cat: 'instruct', code: '{{instructFirstAssistantPrefix}}', alias: '{{instructFirstOutputPrefix}}', desc: 'Tiền tố riêng cho phản hồi AI đầu tiên trong Instruct.' },
        { cat: 'instruct', code: '{{instructLastAssistantPrefix}}', alias: '{{instructLastOutputPrefix}}', desc: 'Tiền tố riêng cho phản hồi AI cuối cùng trong Instruct.' },
        { cat: 'instruct', code: '{{instructStoryStringPrefix}}', desc: 'Tiền tố mở đầu Story String trong chế độ Instruct.' },
        { cat: 'instruct', code: '{{instructStoryStringSuffix}}', desc: 'Hậu tố kết thúc Story String trong chế độ Instruct.' },
        { cat: 'instruct', code: '{{instructSystemInstructionPrefix}}', desc: 'Tiền tố cho chỉ dẫn hệ thống cuối cùng trong chế độ Instruct.' },
        { cat: 'instruct', code: '{{instructStop}}', desc: 'Chuỗi dừng (Stop sequence) của chế độ Instruct.' },
        { cat: 'instruct', code: '{{instructUserFiller}}', desc: 'Tin nhắn đệm căn chỉnh người dùng trong chế độ Instruct.' },
    ];

    function copyMacroText(text) {
        if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
            return navigator.clipboard.writeText(text).catch(() => fallbackCopyText(text));
        }
        return Promise.resolve(fallbackCopyText(text));
    }

    function fallbackCopyText(text) {
        const ta = document.createElement('textarea');
        ta.value = text;
        ta.setAttribute('readonly', '');
        ta.style.position = 'fixed';
        ta.style.opacity = '0';
        ta.style.pointerEvents = 'none';
        document.body.append(ta);
        ta.select();
        let ok = false;
        try {
            ok = document.execCommand('copy');
        } catch {
            ok = false;
        }
        ta.remove();
        if (!ok) throw new Error('Copy failed');
    }

    async function collectDynamicMacros() {
        const known = new Set();
        for (const item of BUILTIN_MACROS) {
            const m = item.code.match(/^\{\{([^:} ]+)/);
            if (m) known.add(m[1].toLowerCase());
            if (item.alias) {
                for (const a of item.alias.matchAll(/\{\{([^:} ]+)/g)) {
                    known.add(a[1].toLowerCase());
                }
            }
        }
        const extras = [];
        try {
            const regUrl = new URL('scripts/macros/engine/MacroRegistry.js', document.baseURI).href;
            const mod = await import(regUrl);
            const registry = mod?.MacroRegistry;
            const all = typeof registry?.getAllMacros === 'function'
                ? registry.getAllMacros()
                : (registry?.macros instanceof Map ? Array.from(registry.macros.values()) : []);
            for (const entry of all) {
                const name = String(entry?.name || '').trim();
                if (!name || known.has(name.toLowerCase())) continue;
                known.add(name.toLowerCase());
                extras.push({
                    cat: 'extensions',
                    code: `{{${name}}}`,
                    desc: String(entry?.description || 'Biến giữ chỗ do tiện ích mở rộng đăng ký.'),
                });
            }
        } catch {
        }
        return extras;
    }

    async function openMacroReferenceDialog(returnFocus) {
        const extras = await collectDynamicMacros();
        const items = extras.length ? BUILTIN_MACROS.concat(extras) : BUILTIN_MACROS.slice();
        const dialog = document.createElement('dialog');
        dialog.className = 'st-ps-popup st-ps-macro-dialog';
        dialog.setAttribute('aria-label', 'Tham khảo Biến giữ chỗ (Macros)');

        const heading = el('h3', 'Tham khảo Biến giữ chỗ (Macros)');
        heading.setAttribute('aria-hidden', 'true');

        const controls = el('div', undefined, 'st-ps-macro-controls');
        const categorySelect = document.createElement('select');
        categorySelect.setAttribute('aria-label', 'Lọc nhóm biến giữ chỗ');
        for (const [catId, catLabel] of MACRO_CATEGORIES) {
            if (catId === 'extensions' && !extras.length) continue;
            const count = catId === 'all'
                ? items.length
                : items.filter(x => x.cat === catId).length;
            const opt = el('option', `${catLabel} (${count})`);
            opt.value = catId;
            categorySelect.append(opt);
        }

        const searchInput = document.createElement('input');
        searchInput.type = 'search';
        searchInput.placeholder = 'Tìm tên biến hoặc tác dụng...';
        searchInput.setAttribute('aria-label', 'Tìm biến giữ chỗ');
        controls.append(categorySelect, searchInput);

        const status = el('p', '', 'st-ps-macro-status');
        status.setAttribute('aria-live', 'polite');

        const list = el('div', undefined, 'st-ps-macro-list');
        let copiedTimer;

        function renderList() {
            const cat = categorySelect.value;
            const q = searchInput.value.trim().toLowerCase();
            const filtered = items.filter(item => {
                if (cat !== 'all' && item.cat !== cat) return false;
                if (!q) return true;
                return item.code.toLowerCase().includes(q)
                    || (item.alias && item.alias.toLowerCase().includes(q))
                    || item.desc.toLowerCase().includes(q);
            });
            if (!filtered.length) {
                list.replaceChildren(el('p', 'Không tìm thấy biến giữ chỗ phù hợp.', 'st-ps-macro-empty'));
                return;
            }
            const nodes = filtered.map(item => {
                const card = document.createElement('button');
                card.type = 'button';
                card.className = 'st-ps-macro-card';
                const aliasText = item.alias ? ` (hoặc ${item.alias})` : '';
                card.setAttribute('aria-label', `${item.code}${aliasText} — ${item.desc} Nhấn để sao chép.`);
                card.append(el('span', item.code, 'st-ps-macro-code'));
                if (item.alias) {
                    card.append(el('span', `Tên khác: ${item.alias}`, 'st-ps-macro-alias'));
                }
                card.append(el('span', item.desc, 'st-ps-macro-desc'));
                card.addEventListener('click', () => {
                    copyMacroText(item.code).then(() => {
                        status.textContent = `Đã sao chép ${item.code}`;
                        card.classList.add('st-ps-macro-copied');
                        clearTimeout(copiedTimer);
                        copiedTimer = setTimeout(() => {
                            card.classList.remove('st-ps-macro-copied');
                        }, 1200);
                    }).catch(() => {
                        status.textContent = `Không thể sao chép tự động ${item.code}`;
                    });
                });
                return card;
            });
            list.replaceChildren(...nodes);
        }

        categorySelect.addEventListener('change', renderList);
        searchInput.addEventListener('input', renderList);
        renderList();

        const closeBtn = btn('Đóng', () => dialog.close());
        dialog.append(heading, controls, status, list, closeBtn);
        dialog.addEventListener('close', () => {
            clearTimeout(copiedTimer);
            dialog.remove();
            if (returnFocus?.isConnected) returnFocus.focus();
        });
        document.body.append(dialog);
        dialog.showModal();
    }

    window.openMacroReferenceDialog = openMacroReferenceDialog;

    if (!byId('st-ps-macros')) {
        const macroBtn = btn('Tham khảo Biến giữ chỗ (Macros)', event => {
            openMacroReferenceDialog(event.currentTarget);
        });
        macroBtn.id = 'st-ps-macros';
        previewButton.after(macroBtn);
    }

})();