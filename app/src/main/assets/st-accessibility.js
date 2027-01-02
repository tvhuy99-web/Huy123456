/*
 * SillyTavern 1.19.0 Android-only TalkBack accessibility bridge.
 * Does not alter SillyTavern's repository, visible styling or interactions.
 * Must run after each page load; dynamic controls are handled by MutationObserver.
 */
(() => {
  'use strict';
  if (window.__stAndroidAccessibilityInstalled) return;
  window.__stAndroidAccessibilityInstalled = true;

  const LABELS = {
    'leftNavDrawerIcon': 'Mở cài đặt phản hồi AI',
    'rightNavDrawerIcon': 'Mở quản lý nhân vật',
    'WIDrawerIcon': 'Mở Lorebook',
    'options_button': 'Mở tùy chọn trò chuyện',
    'extensionsMenuButton': 'Mở tiện ích mở rộng',
    'send_but': 'Gửi tin nhắn',
    'send_textarea': 'Nhập tin nhắn',
    'swipe_left': 'Xem phản hồi trước',
    'swipe_right': 'Xem phản hồi tiếp theo',
    'rm_button_characters': 'Danh sách nhân vật',
    'rm_button_back': 'Quay lại danh sách nhân vật',
    'rm_button_back_from_group': 'Quay lại nhóm',
    'rm_button_create': 'Tạo nhân vật mới',
    'character_import_button': 'Nhập thẻ nhân vật',
    'external_import_button': 'Nhập nhân vật từ URL',
    'rm_button_group_chats': 'Tạo nhóm chat mới',
    'rm_button_search': 'Tìm kiếm nhân vật',
    'charListGridToggle': 'Đổi kiểu xem danh sách nhân vật',
    'bulkEditButton': 'Chỉnh sửa nhiều nhân vật',
    'bulkSelectAllButton': 'Chọn tất cả nhân vật',
    'bulkDeleteButton': 'Xóa các nhân vật đã chọn',
    'renameCharButton': 'Đổi tên nhân vật',
    'favorite_button': 'Đánh dấu nhân vật yêu thích',
    'world_button': 'Mở Lorebook của nhân vật',
    'export_button': 'Xuất thẻ nhân vật',
    'dupe_button': 'Nhân bản nhân vật',
    'delete_button': 'Xóa nhân vật',
    'newChatFromManageScreenButton': 'Tạo cuộc trò chuyện mới',
    'chat_import_button': 'Nhập lịch sử trò chuyện',
    'closeZoom': 'Đóng ảnh phóng to',
    'ANClose': 'Đóng ghi chú tác giả',
    'CFGClose': 'Đóng hướng dẫn CFG',
    'logprobsViewerClose': 'Đóng bảng xác suất token',
    'world_create_button': 'Tạo Lorebook mới',
    'world_import_button': 'Nhập Lorebook',
    'world_popup_export': 'Xuất Lorebook',
    'world_popup_name_button': 'Đổi tên Lorebook',
    'world_popup_delete': 'Xóa Lorebook',
    'world_popup_new': 'Thêm mục Lorebook',
    'CloseAllWIEntries': 'Thu gọn tất cả mục Lorebook',
    'api_button': 'Kết nối dịch vụ AI',
    'api_button_novel': 'Kết nối NovelAI',
    'api_button_textgenerationwebui': 'Kết nối máy chủ tạo văn bản',
    'api_button_openai': 'Kết nối dịch vụ chat AI',
    'test_api_button': 'Kiểm tra kết nối API',
    'character_context_menu_delete': 'Xóa nhân vật',
    'import_oai_preset': 'Nhập preset AI',
    'export_oai_preset': 'Xuất preset AI',
    'delete_oai_preset': 'Xóa preset AI',
    'new_oai_preset': 'Lưu preset AI mới',
    'newchat_prompt_restore': 'Khôi phục prompt mở đầu',
    'context_delete_preset': 'Xóa mẫu ngữ cảnh',
    'account_button': 'Tài khoản người dùng',
    'admin_button': 'Quản trị người dùng',
    'logout_button': 'Đăng xuất',
    'ui_preset_import_button': 'Nhập chủ đề giao diện',
    'ui_preset_export_button': 'Xuất chủ đề giao diện',
    'ui-preset-delete-button': 'Xóa chủ đề giao diện',
    'ui-preset-update-button': 'Cập nhật chủ đề giao diện',
    'ui-preset-save-button': 'Lưu chủ đề giao diện',
    'bg_add_folder_button': 'Tạo thư mục hình nền',
    'backgrounds-drawer-toggle': 'Mở cài đặt hình nền',
    'third_party_extension_button': 'Cài extension từ kho Git',
    'persona_rename_button': 'Đổi tên persona',
    'persona_set_image_button': 'Đổi ảnh persona',
    'persona_duplicate_button': 'Nhân bản persona',
    'persona_delete_button': 'Xóa persona'
  };

  const ICONS = {
    'fa-paper-plane': 'Gửi tin nhắn',
    'fa-bars': 'Mở menu',
    'fa-xmark': 'Đóng',
    'fa-circle-xmark': 'Đóng',
    'fa-times': 'Đóng',
    'fa-arrow-left': 'Quay lại',
    'fa-left-long': 'Quay lại',
    'fa-arrow-right': 'Tiếp theo',
    'fa-rotate': 'Tạo lại phản hồi',
    'fa-arrows-rotate': 'Tải lại',
    'fa-refresh': 'Làm mới',
    'fa-trash': 'Xóa',
    'fa-trash-can': 'Xóa',
    'fa-pencil': 'Chỉnh sửa',
    'fa-pen': 'Chỉnh sửa',
    'fa-copy': 'Sao chép',
    'fa-clone': 'Nhân bản',
    'fa-plus': 'Thêm mới',
    'fa-minus': 'Giảm',
    'fa-search': 'Tìm kiếm',
    'fa-magnifying-glass': 'Tìm kiếm',
    'fa-gear': 'Cài đặt',
    'fa-cog': 'Cài đặt',
    'fa-book-atlas': 'Mở Lorebook',
    'fa-address-card': 'Quản lý nhân vật',
    'fa-download': 'Tải xuống',
    'fa-upload': 'Tải lên',
    'fa-file-export': 'Xuất dữ liệu',
    'fa-file-import': 'Nhập dữ liệu',
    'fa-save': 'Lưu',
    'fa-floppy-disk': 'Lưu',
    'fa-eye': 'Hiển thị',
    'fa-eye-slash': 'Ẩn',
    'fa-play': 'Bắt đầu',
    'fa-stop': 'Dừng tạo phản hồi',
    'fa-pause': 'Tạm dừng',
    'fa-chevron-left': 'Trước',
    'fa-chevron-right': 'Sau',
    'fa-ellipsis': 'Thêm tùy chọn',
    'fa-ellipsis-vertical': 'Thêm tùy chọn',
    'fa-ellipsis-h': 'Thêm tùy chọn',
    'fa-check': 'Xác nhận',
    'fa-check-double': 'Chọn tất cả',
    'fa-sliders': 'Cấu hình phản hồi AI'
  };

  const TITLE_LABELS = {
    'Message Actions': 'Thao tác với tin nhắn',
    'Copy': 'Sao chép tin nhắn',
    'Copy this message': 'Sao chép tin nhắn',
    'Edit': 'Chỉnh sửa tin nhắn',
    'Confirm': 'Xác nhận chỉnh sửa',
    'Cancel': 'Hủy',
    'Delete': 'Xóa',
    'Swipe left': 'Xem phản hồi trước',
    'Swipe right': 'Xem phản hồi tiếp theo',
    'Translate message': 'Dịch tin nhắn',
    'Regenerate': 'Tạo lại phản hồi',
    'Create New Chat': 'Tạo cuộc trò chuyện mới',
    'Rename chat file': 'Đổi tên cuộc trò chuyện',
  };

  const INTERACTIVE = [
    'button', '[role="button"]',
    'input:not([type="hidden"])', 'textarea', 'select',
    '.menu_button', '.menu_button_icon', '.drawer-icon', '.right_menu_button',
    '.interactable', '.floating_panel_close', '.dragClose',
    '.mes_button', '.mes_edit', '.mes_copy', '.mes_delete', '.mes_swipe_left', '.mes_swipe_right',
    '.mes_regenerate', '.swipe_left', '.swipe_right', '.mes_img_swipe_left', '.mes_img_swipe_right',
    '.character_select', '.group_select', '.bogus_folder_select', '.select_chat_block',
    '.tag_remove',
    '.renameChatButton', '.deleteChatButton', '.mes_edit_done', '.mes_edit_cancel',
    '#extensionsMenu .list-group-item', '#options a',
    '[tabindex][onclick]'
  ].join(',');

  const clean = value => String(value || '').replace(/\s+/g, ' ').trim();
  const textName = el => {
    // Avoid reading decorative glyphs as the action's name.
    const name = Array.from(el.childNodes || [])
      .filter(n => n.nodeType === 3)
      .map(n => n.textContent || '').join(' ');
    if (clean(name)) return clean(name);
    return clean(el.textContent);
  };
  const referencedName = el => {
    const ids = clean(el.getAttribute('aria-labelledby')).split(' ').filter(Boolean);
    return clean(ids.map(id => document.getElementById(id)?.textContent || '').join(' '));
  };
  const iconName = el => {
    const icons = [el, ...el.querySelectorAll('.fa-solid,.fa-regular,.fas,.far,.fa')];
    for (const icon of icons) {
      for (const cls of Array.from(icon.classList || [])) {
        if (ICONS[cls]) return ICONS[cls];
      }
    }
    return '';
  };
  const fromIdentifier = id => {
    if (!id) return '';
    const tokens = id.replace(/([a-z])([A-Z])/g, '$1 $2')
      .replace(/[_-]+/g, ' ').trim().toLowerCase();
    const words = [
      [/\bdelete\b|\bremove\b|\btrash\b/, 'Xóa'],
      [/\bclose\b|\bdismiss\b/, 'Đóng'],
      [/\bcopy\b/, 'Sao chép'],
      [/\bduplicate\b|\bclone\b|\bdupe\b/, 'Nhân bản'],
      [/\bimport\b/, 'Nhập'],
      [/\bexport\b|\bdownload\b/, 'Xuất'],
      [/\brename\b/, 'Đổi tên'],
      [/\bsearch\b/, 'Tìm kiếm'],
      [/\bcreate\b|\bnew\b|\badd\b/, 'Tạo mới'],
      [/\bedit\b/, 'Chỉnh sửa'],
      [/\bsend\b/, 'Gửi tin nhắn'],
      [/\bback\b/, 'Quay lại'],
      [/\brefresh\b|\breload\b/, 'Tải lại'],
      [/\bsave\b/, 'Lưu'],
      [/\bsettings?\b/, 'Cài đặt'],
      [/\bnext\b/, 'Tiếp theo'],
      [/\bprevious\b|\bprev\b/, 'Trước']
    ];
    const action = words.find(([re]) => re.test(tokens))?.[1];
    if (!action) return '';
    const context = /\bworld\b|\bwi\b|\blore\b/.test(tokens) ? ' Lorebook' :
      /\bcharacter\b|\bchara\b|\bchar\b/.test(tokens) ? ' nhân vật' :
      /\bchat\b/.test(tokens) ? ' cuộc trò chuyện' :
      /\bpreset\b/.test(tokens) ? ' preset' :
      /\bgroup\b/.test(tokens) ? ' nhóm' : '';
    return action + context;
  };
  function available(el) {
    if (el.closest('[inert],template,[aria-hidden="true"],.template_element,[hidden]')) return false;
    // Off-screen/closed drawers should not acquire new keyboard stops.
    // CSS display:none already removes them from the accessibility tree.
    if (typeof el.getClientRects === 'function' && !el.getClientRects().length) return false;
    return true;
  }
  function isNativeAction(el) {
    const tag = el.tagName.toLowerCase();
    return tag === 'button' || tag === 'input' || tag === 'textarea' ||
      tag === 'select' || tag === 'summary' || (tag === 'a' && el.hasAttribute('href'));
  }
  function labelFromNativeControl(el) {
    if (!['input','textarea','select'].includes(el.tagName.toLowerCase())) return false;
    return Boolean(el.labels?.length);
  }
  function withinNamedCard(el) {
    const card = el.closest('.character_select[data-chid],.group_select,.select_chat_block');
    if (!card || card === el || !card.hasAttribute('aria-label')) return false;
    // Preserve distinct tag, menu and form actions inside a card.
    if (isNativeAction(el) || el.matches('.menu_button,.menu_button_icon,[role="button"],[role="link"],.tag_remove,.tag')) return false;
    return el.matches('.ch_name,.character_name_block,.avatar,.select_chat_block_filename,.ch_additional_info,.ch_description');
  }
  function setAttr(el, attr, value) {
    if (el.getAttribute(attr) !== value) el.setAttribute(attr, value);
  }
  function contextLabel(el) {
    if (el.matches('.tag_remove')) {
      const tag=el.closest('.tag');
      const tagName=clean(tag?.querySelector('.tag_name')?.textContent) ||
        clean(tag?.getAttribute('title'));
      const filter=Boolean(el.closest('.rm_tag_controls'));
      return (filter?'Bỏ lọc':'Xóa thẻ')+(tagName?' '+tagName:'');
    }
    if (el.matches('.dragClose,.floating_panel_close')) {
      const named = LABELS[el.id];
      if (named) return named;
      const owner=el.closest('.draggable,.drawer-content,[role="dialog"],.popup');
      const title=clean(owner?.querySelector('h2,h3,[role="heading"],.dragTitle')?.textContent);
      return title?'Đóng '+title:'Đóng bảng';
    }
    if (el.matches('.swipe_left,.mes_img_swipe_left')) return 'Xem phản hồi trước';
    if (el.matches('.swipe_right,.mes_img_swipe_right')) return 'Xem phản hồi tiếp theo';
    if (el.matches('.character_select')) {
      const name = clean(el.querySelector('.ch_name')?.textContent);
      if (name) return 'Mở trò chuyện với ' + name;
    }
    if (el.matches('.group_select')) {
      const name = clean(el.querySelector('.ch_name')?.textContent);
      if (name) return 'Mở nhóm chat ' + name;
    }
    if (el.matches('.select_chat_block')) {
      const name = clean(el.querySelector('.select_chat_block_filename')?.textContent);
      if (name) return 'Mở cuộc trò chuyện: ' + name;
    }
    return '';
  }
  function internationalizedTitle(el) {
    const i18n = clean(el.getAttribute('data-i18n'));
    const match = i18n.match(/\[title\]([^;]+)/);
    if (match) return clean(match[1]);
    if (i18n && !i18n.includes('[') && !i18n.includes(';')) return i18n;
    return '';
  }
  function ensureAction(el) {
    if (!available(el) || withinNamedCard(el)) return;
    const tag = el.tagName.toLowerCase();
    const native = isNativeAction(el);
    // Avoid inventing a second focus target for the label of a card.
    // Never strip a focus target deliberately owned by SillyTavern.
    if (!native && !el.hasAttribute('role')) setAttr(el, 'role', 'button');
    if (!native && !el.hasAttribute('tabindex')) setAttr(el, 'tabindex', '0');

    // Labels created by this bridge can update when a dynamic character or
    // chat item changes. Respect labels created by SillyTavern/extensions.
    const autoGenerated = el.getAttribute('data-st-a11y-generated') === 'true';
    const currentLabel = clean(el.getAttribute('aria-label'));
    const previousGenerated = clean(el.getAttribute('data-st-a11y-value'));
    // Native scripts may replace a label after our first pass. Do not
    // overwrite a new explicit label just because we generated an old one.
    const generatedUnchanged = autoGenerated &&
      (!previousGenerated || currentLabel === previousGenerated);
    const existingLabel = generatedUnchanged ? '' : currentLabel;
    const existingReference = referencedName(el);
    // Form fields get their accessible names from their associated label,
    // placeholder or ID. Their current values/options are not action names.
    const isFormField = tag === 'input' || tag === 'textarea' || tag === 'select';
    const readableText = isFormField ? '' : textName(el);
    const placeholder = isFormField ? clean(el.getAttribute('placeholder')) : '';
    const namedByLabel = labelFromNativeControl(el);
    const explicit = existingLabel || existingReference || readableText;
    const title = clean(el.getAttribute('title'));
    const tooltip = clean(el.getAttribute('data-tooltip-content'));
    const translatedTitle = TITLE_LABELS[title] || title;
    const i18nTitle = internationalizedTitle(el);
    const imageName = clean(el.querySelector('img[alt]:not([alt=""])')?.getAttribute('alt'));
    const label = existingLabel || existingReference || LABELS[el.id] ||
      contextLabel(el) || readableText || translatedTitle || tooltip ||
      TITLE_LABELS[i18nTitle] || i18nTitle || placeholder || imageName ||
      iconName(el) || fromIdentifier(el.id);
    // Placeholder names are already exposed by the browser.
    const nameIsPlaceholder = isFormField && placeholder && label === placeholder;
    if (nameIsPlaceholder && generatedUnchanged && el.hasAttribute('aria-label') &&
        typeof el.removeAttribute === 'function') {
      el.removeAttribute('aria-label');
      el.removeAttribute('data-st-a11y-generated');
      el.removeAttribute('data-st-a11y-value');
    }
    if (!existingLabel && !existingReference && !namedByLabel && label &&
        !nameIsPlaceholder && !(native && !isFormField && readableText === label)) {
      setAttr(el, 'aria-label', label);
      setAttr(el, 'data-st-a11y-generated', 'true');
      setAttr(el, 'data-st-a11y-value', label);
    }

    // Mark icon-only children as decorative only if the parent has a name.
    if (label || explicit || namedByLabel) {
      if (el.matches('.select_chat_block')) {
        const filename = el.querySelector('.select_chat_block_filename');
        if (filename && !filename.matches('a,button,[role="button"]')) {
          setAttr(filename,'aria-hidden','true');
        }
      }
      for (const icon of el.querySelectorAll('i.fa,.fa-solid,.fa-regular,.fas,.far,svg:not([role="img"])')) {
        if (!icon.hasAttribute('aria-label') && !icon.hasAttribute('aria-labelledby')) {
          setAttr(icon, 'aria-hidden', 'true');
          setAttr(icon, 'focusable', 'false');
        }
      }
      for (const image of el.querySelectorAll('img')) {
        if (image.getAttribute('alt') && clean(image.getAttribute('alt')) === clean(label)) {
          setAttr(image, 'alt', '');
          setAttr(image, 'aria-hidden', 'true');
        }
      }
    }
  }
  function hideDecoration(el) {
    if (!available(el)) return;
    if (el.matches('img')) {
      const alt = clean(el.getAttribute('alt'));
      if (!alt && !el.closest(INTERACTIVE)) {
        setAttr(el, 'alt', '');
        setAttr(el, 'aria-hidden', 'true');
      }
      return;
    }
    // Decorative Font Awesome glyphs must not become independent TalkBack
    // nodes. Interactive icons are handled as buttons above.
    if (el.matches('i.fa,i.fas,i.far,i.fa-solid,i.fa-regular') &&
        !el.matches(INTERACTIVE) && !el.closest(INTERACTIVE) &&
        !el.hasAttribute('role') && !el.hasAttribute('aria-label') &&
        !el.hasAttribute('aria-labelledby')) {
      setAttr(el, 'aria-hidden', 'true');
    }
  }
  function synchronizeClosedDrawers() {
    // SillyTavern animates its drawers and may leave controls geometrically
    // present even after the panel is closed. The inert attribute prevents
    // those controls from becoming TalkBack stops while preserving the nodes
    // and all click handlers for reopening.
    for (const drawer of document.querySelectorAll('.drawer-content')) {
      const forcedEditor=drawer.id==='right-nav-panel' &&
        document.body.classList.contains('st-cs-editing');
      const closed=drawer.classList.contains('closedDrawer') &&
        !drawer.classList.contains('openDrawer') && !forcedEditor;
      if (closed && !drawer.hasAttribute('inert')) {
        drawer.setAttribute('inert','');
        drawer.dataset.stA11yDrawerInert='1';
      } else if (!closed && drawer.dataset.stA11yDrawerInert==='1') {
        drawer.removeAttribute('inert');
        delete drawer.dataset.stA11yDrawerInert;
      }
    }
  }
  function markChatMessageHeadings() {
    for (const nameEl of document.querySelectorAll('#chat .mes .name_text')) {
      if (!nameEl.hasAttribute('role')) {
        setAttr(nameEl, 'role', 'heading');
      }
      if (!nameEl.hasAttribute('aria-level')) {
        setAttr(nameEl, 'aria-level', '3');
      }
    }
    for (const reasoning of document.querySelectorAll('#chat .mes_reasoning_header')) {
      if (!reasoning.hasAttribute('role')) {
        setAttr(reasoning, 'role', 'button');
      }
      if (!reasoning.hasAttribute('aria-label')) {
        setAttr(reasoning, 'aria-label', 'Quá trình suy nghĩ');
      }
    }
  }
  function scan() {
    if (!document.body) return;
    synchronizeClosedDrawers();
    markChatMessageHeadings();
    for (const el of document.querySelectorAll(INTERACTIVE)) ensureAction(el);
    for (const el of document.querySelectorAll('img,i.fa,i.fas,i.far,i.fa-solid,i.fa-regular')) {
      hideDecoration(el);
    }
  }
  // Keyboard and switch-access users should also be able to activate the
  // newly exposed non-native buttons using Enter or Space.
  document.addEventListener('keydown', event => {
    if (event.key !== 'Enter' && event.key !== ' ') return;
    const target = event.target;
    if (!(target instanceof Element) ||
        !target.matches(INTERACTIVE) || !available(target) || withinNamedCard(target)) return;
    // Character Studio provides its own keyboard handler for card entries.
    // Running both handlers would open the same character twice.
    if (target.matches('.character_select,.group_select') &&
        target.dataset?.stCsReady === '1') return;
    if (target.matches('button,input,textarea,select,a,[contenteditable="true"]')) return;
    if (!target.hasAttribute('data-st-a11y-key-handler')) return;
    event.preventDefault();
    target.click();
  }, true);
  function markKeyboardActions() {
    for (const el of document.querySelectorAll(INTERACTIVE)) {
      if (!isNativeAction(el) && available(el) && !withinNamedCard(el) &&
          !el.hasAttribute('data-st-a11y-key-handler')) {
        setAttr(el, 'data-st-a11y-key-handler', 'true');
      }
    }
  }
  let scheduled = false;

  const CHOICE_RE = /\[CHOICE\s*:\s*(?:["“”]([^\n]+?)["“”]|([^\]\n]+?))\s*\]/gi;
  let choiceStyleInjected = false;

  function ensureChoiceStyles() {
    if (choiceStyleInjected || document.getElementById('st-choice-styles')) return;
    choiceStyleInjected = true;
    const style = document.createElement('style');
    style.id = 'st-choice-styles';
    style.textContent = `
      .st-choice-box {
        margin-top: 12px;
        padding-top: 10px;
        border-top: 1px solid rgba(148, 163, 184, 0.25);
        display: flex;
        flex-direction: column;
        gap: 8px;
      }
      .st-choice-heading {
        margin: 0 0 2px 0;
        font-size: 0.92em;
        font-weight: 700;
        opacity: 0.85;
      }
      .st-choice-btn {
        display: block;
        width: 100%;
        min-height: 44px;
        padding: 10px 12px;
        border-radius: 10px;
        border: 1px solid rgba(56, 189, 248, 0.45);
        background: rgba(15, 23, 42, 0.72);
        color: #f8fafc;
        text-align: left;
        font: inherit;
        line-height: 1.4;
        cursor: pointer;
        white-space: normal;
        word-break: break-word;
      }
      .st-choice-btn:active, .st-choice-btn:focus-visible {
        background: rgba(14, 116, 144, 0.55);
        outline: 2px solid #38bdf8;
        outline-offset: 1px;
      }
      .st-choice-btn:disabled {
        opacity: 0.55;
      }
    `;
    (document.head || document.documentElement).appendChild(style);
  }

  function extractChoicesFromText(raw) {
    const out = [];
    if (!raw || !/\[CHOICE\s*:/i.test(raw)) return out;
    CHOICE_RE.lastIndex = 0;
    let m;
    while ((m = CHOICE_RE.exec(raw)) !== null) {
      const value = clean((m[1] || m[2] || '').replace(/^["“”]+|["“”]+$/g, ''));
      if (value && !out.includes(value)) out.push(value);
    }
    return out;
  }

  function sendChoiceMessage(choiceText, container) {
    const stopBtn = document.getElementById('mes_stop');
    if (stopBtn) {
      const style = window.getComputedStyle(stopBtn);
      if (style.display !== 'none' && style.visibility !== 'hidden') return;
    }
    const textarea = document.getElementById('send_textarea');
    const sendBtn = document.getElementById('send_but');
    if (!textarea || !sendBtn) return;
    if (container) {
      for (const b of container.querySelectorAll('.st-choice-btn')) b.disabled = true;
      setTimeout(() => {
        for (const b of container.querySelectorAll('.st-choice-btn')) b.disabled = false;
      }, 1500);
    }
    textarea.value = choiceText;
    textarea.dispatchEvent(new Event('input', { bubbles: true }));
    textarea.dispatchEvent(new Event('change', { bubbles: true }));
    setTimeout(() => {
      if (textarea.value === choiceText) sendBtn.click();
    }, 35);
  }

  function stripChoiceTextNodes(rootEl) {
    const blocks = Array.from(rootEl.querySelectorAll('p, li'));
    for (const block of blocks) {
      if (block.closest('.st-choice-box')) continue;
      const text = block.textContent || '';
      if (!/\[CHOICE\s*:/i.test(text)) continue;
      const remainder = text.replace(CHOICE_RE, '').replace(/\s+/g, '').trim();
      if (!remainder) {
        block.style.display = 'none';
        setAttr(block, 'aria-hidden', 'true');
        block.dataset.stChoiceHidden = '1';
      } else {
        const walker = document.createTreeWalker(block, NodeFilter.SHOW_TEXT);
        const nodes = [];
        let n;
        while ((n = walker.nextNode())) nodes.push(n);
        for (const tn of nodes) {
          if (/\[CHOICE\s*:/i.test(tn.nodeValue || '')) {
            tn.nodeValue = (tn.nodeValue || '').replace(CHOICE_RE, '').replace(/\n{2,}/g, '\n');
          }
        }
      }
    }
    const directWalker = document.createTreeWalker(rootEl, NodeFilter.SHOW_TEXT);
    const directNodes = [];
    let dn;
    while ((dn = directWalker.nextNode())) {
      if (dn.parentElement && (dn.parentElement.closest('.st-choice-box') || dn.parentElement.closest('[data-st-choice-hidden="1"]'))) continue;
      if (/\[CHOICE\s*:/i.test(dn.nodeValue || '')) directNodes.push(dn);
    }
    for (const tn of directNodes) {
      tn.nodeValue = (tn.nodeValue || '').replace(CHOICE_RE, '').trim();
    }
  }

  function enhanceChoiceButtons() {
    const chat = document.getElementById('chat');
    if (!chat) return;
    const aiMessages = chat.querySelectorAll('.mes[is_user="false"] .mes_text');
    for (const mesText of aiMessages) {
      if (mesText.querySelector('.edit_textarea')) continue;
      const existingBox = mesText.querySelector(':scope > .st-choice-box');
      const existingChoices = existingBox?.dataset?.stChoices
        ? existingBox.dataset.stChoices.split('\u001f').filter(Boolean)
        : [];
      const found = extractChoicesFromText(mesText.textContent || '');
      const merged = existingChoices.slice();
      for (const item of found) {
        if (!merged.includes(item)) merged.push(item);
      }
      if (!merged.length) continue;

      ensureChoiceStyles();
      if (found.length) stripChoiceTextNodes(mesText);

      const sig = merged.join('\u001f');
      if (existingBox && existingBox.dataset.stChoices === sig) continue;

      const box = existingBox || document.createElement('div');
      box.className = 'st-choice-box';
      box.setAttribute('role', 'region');
      box.setAttribute('aria-label', 'Gợi ý hành động');
      box.dataset.stChoices = sig;
      box.replaceChildren();

      const heading = document.createElement('h4');
      heading.className = 'st-choice-heading';
      heading.textContent = 'Gợi ý hành động';
      box.appendChild(heading);

      merged.forEach((choiceText) => {
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = 'st-choice-btn';
        btn.textContent = choiceText;
        btn.addEventListener('click', () => sendChoiceMessage(choiceText, box));
        box.appendChild(btn);
      });

      if (!existingBox) mesText.appendChild(box);
    }
  }

  function schedule() {
    if (scheduled) return;
    scheduled = true;
    setTimeout(() => {
      scheduled = false;
      scan();
      markKeyboardActions();
      enhanceChoiceButtons();
    }, 120);
  }
  schedule();
  const observer = new MutationObserver(schedule);
  observer.observe(document.documentElement, {
    subtree: true,
    childList: true,
    attributes: true,
    attributeFilter: ['title', 'class', 'aria-label', 'aria-labelledby', 'role',
      'alt', 'data-i18n', 'hidden', 'style', 'inert']
  });
  console.info('[SillyTavern Android] TalkBack labels and decorative icon filtering enabled');
})();
