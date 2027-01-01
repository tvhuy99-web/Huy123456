package com.jiuguan.sillytavern.aistudio;

final class GeminiWebPageScripts {
    private GeminiWebPageScripts() {}
    static final String INSTALL = """
        (() => {
          "use strict";
          if (location.origin !== "https://gemini.google.com" || window.__stsGeminiWeb?.version === 12) return;
          const all=(selector,root=document)=>Array.from(root.querySelectorAll(selector));
          const visible=el=>!!(el&&el.isConnected&&el.getClientRects().length&&getComputedStyle(el).visibility!=="hidden");
          const first=selectors=>selectors.map(s=>all(s).find(visible)).find(Boolean)||null;
          const text=el=>String(el?.innerText||el?.textContent||el?.getAttribute("aria-label")||"").trim();
          const fold=s=>String(s||"").normalize("NFD").replace(/[\\u0300-\\u036f]/g,"").replace(/đ/g,"d").toLowerCase().replace(/\\s+/g," ").trim();
          const slug=s=>{const key=fold(s).replace(/^gemini[-\\s]+/,"").replace(/[^a-z0-9._-]+/g,"-").replace(/^-+|-+$/g,"").slice(0,110);return key?"gemini-"+key:"";};
          const effort=s=>({"thap nhanh chong va hieu qua":"low","trung binh do sau can bang":"medium","cao cuc ky ky luong":"high",low:"low",thap:"low",medium:"medium","trung binh":"medium",high:"high",cao:"high",standard:"standard","tieu chuan":"standard",extended:"extended","mo rong":"extended","extended thinking":"extended","suy nghi mo rong":"extended"})[fold(s)]||"";
          const interactive="button,[role='button'],[role='menuitem'],[role='menuitemradio'],[role='menuitemcheckbox'],[role='option'],[role='radio'],gem-menu-item,mat-expansion-panel-header";
          const icons="mat-icon,svg,.google-symbols,.material-symbols-outlined";
          const iconName=el=>{
            if(!el)return "";
            const ic=all(icons,el)[0];
            if(!ic)return "";
            return fold(ic.getAttribute("fonticon")||ic.getAttribute("data-mat-icon-name")||text(ic)).slice(0,40);
          };
          const humanClick=el=>{
            if(!el)return false;
            try{
              el.focus?.();
              const opts={bubbles:true,cancelable:true,composed:true,view:window};
              for(const t of ["pointerdown","mousedown","pointerup","mouseup"]){
                const Ctor=t.startsWith("pointer")&&typeof PointerEvent==="function"?PointerEvent:MouseEvent;
                el.dispatchEvent(new Ctor(t,opts));
              }
              el.click();
              return true;
            }catch{try{el.click();return true;}catch{return false;}}
          };
          const legacyLabel=el=>{
            if(!el)return "";
            const copy=el.cloneNode(true);
            all("mat-icon,svg,[aria-hidden='true'],.picker-secondary-text,.mode-desc,.google-symbols,.material-symbols-outlined",copy).forEach(n=>n.remove());
            return text(copy).split("\\n").find(s=>s.trim())?.trim()||el.getAttribute("aria-label")||"";
          };
          const label=el=>{
            if(!el)return "";
            const primary=all(".picker-primary-text,[data-test-id='primary-text'],.mode-title,.item-label,.label,.gds-label-l,.title",el).find(node=>!all(interactive,el).some(child=>child!==node&&child.contains(node)));
            if(primary&&text(primary))return text(primary).split("\\n").map(s=>s.trim()).find(Boolean)||"";
            let rendered=text(el);
            for(const icon of all(icons,el)){const decoration=text(icon);if(decoration)rendered=rendered.split(decoration).join("");}
            return rendered.split("\\n").map(s=>s.trim()).find(Boolean)||el.getAttribute("aria-label")||"";
          };
          const canonicalLabel=el=>label(el).replace(/(?:\\s+|^)(arrow_drop_down|arrow_drop_up|expand_more|expand_less|check_small|check|done|close|cancel)\\s*$/i,"").trim();
          const optionTestSlug=el=>{const tid=el?.getAttribute?.("data-test-id")||"";const m=tid.match(/^bard-mode-option-(.+)$/i);return m?slug(m[1]):"";};
          const ariaCurrentModel=el=>{const a=fold(el?.getAttribute?.("aria-label")||"");const m=a.match(/(?:hien tai la|currently(?: set to)?|selected:? )\\s*(.+)$/);return m?slug(m[1]):"";};
          const aliases=el=>[slug(legacyLabel(el)),slug(canonicalLabel(el)),slug(el?.getAttribute("aria-label")),optionTestSlug(el),ariaCurrentModel(el)].filter(Boolean);
          const marker=el=>!!(el&&(el.checked===true||el.classList?.contains("temp-chat-on")||["aria-selected","aria-checked","aria-pressed","data-selected","data-active"].some(name=>el.getAttribute(name)==="true")||["true","page"].includes(el.getAttribute("aria-current"))||el.getAttribute("data-state")==="active"||el.classList.contains("selected")||el.classList.contains("active")||el.classList.contains("mat-button-toggle-checked")||el.querySelector("[aria-checked='true'],[aria-selected='true'],[data-mat-icon-name='check'],mat-icon[fonticon='check'],[aria-label='Selected'],[aria-label='Đã chọn']")||all(icons,el).some(icon=>["check","check_small","done"].includes(fold(text(icon))))));
          const taskDeselectRe=/(?:bo chon|xoa|tat|thoat|huy|dong|remove|deselect|exit|leave|turn off|close|clear)\\s+(?:che do\\s+)?(?:nhiem vu|cong viec|tasks?|task mode|work mode)/;
          const modeOf=el=>{
            const values=[el?.getAttribute("data-mode"),el?.getAttribute("value"),el?.getAttribute("aria-label"),canonicalLabel(el)].map(fold).map(v=>v.replace(/[,;:]?\\s+(selected|active|da chon|dang chon)$/,''));
            if(values.some(v=>/^(tasks?|task mode|work|work mode|nhiem vu|che do nhiem vu|cong viec|che do cong viec)$/.test(v)||taskDeselectRe.test(v)))return "task";
            if(values.some(v=>/^(chat|chat mode|tro chuyen|che do tro chuyen)$/.test(v)))return "chat";
            return "";
          };
          const modeControls=()=>all("button,[role='tab'],[role='radio'],[role='switch'],[role='button'],mat-button-toggle,mat-chip,[data-mode]").filter(el=>visible(el)&&modeOf(el)&&!el.closest("nav,aside,[role='navigation'],[role='menu'],.cdk-overlay-pane"));
          let modeControlsSeen=false;
          let taskClicked=false;
          const isTaskDeselectControl=el=>{
            const vals=[el?.getAttribute("aria-label"),el?.getAttribute("title"),el?.getAttribute("mattooltip"),label(el)].map(fold).filter(Boolean);
            if(vals.some(v=>taskDeselectRe.test(v)))return true;
            const hasClose=all(icons,el).some(ic=>["close","cancel"].includes(fold(ic.getAttribute("fonticon")||ic.getAttribute("data-mat-icon-name")||text(ic))));
            return hasClose&&modeOf(el)==="task";
          };
          const currentMode=()=>{
            const controls=modeControls();
            if(controls.length)modeControlsSeen=true;
            if(controls.some(isTaskDeselectControl))return "task";
            const marked=[...new Set(controls.filter(marker).map(modeOf))];
            if(marked.length===1)return marked[0];
            if(/\\/(?:tasks?|work)(?:\\/|$)/i.test(location.pathname))return "task";
            const taskHeading=all("h1,h2,[role='heading'],[data-test-id*='task-mode'],[data-test-id*='work-mode']").filter(visible);
            if(taskHeading.some(el=>!el.closest("button,[role='button'],nav,aside,[role='menu']")&&/^(nhiem vu|che do nhiem vu|cong viec|tasks?|task mode)$/.test(fold(canonicalLabel(el)))))return "task";
            if(taskClicked&&!controls.length&&editor())return "task";
            const unselectedTaskOnly=controls.length>0&&controls.every(el=>modeOf(el)==="task"&&!marker(el));
            if(!marked.length&&unselectedTaskOnly)return "chat";
            const indicator=first(["[data-current-mode]","[data-active-mode]","[data-test-id='current-mode']"]);
            const value=fold(indicator?.getAttribute("data-current-mode")||indicator?.getAttribute("data-active-mode")||label(indicator));
            if(/^(task|tasks|work|nhiem vu|cong viec)$/.test(value))return "task";
            if(/^(chat|tro chuyen)$/.test(value))return "chat";
            if(temporaryActive()&&!controls.length&&editor())return "chat";
            if(!modeControlsSeen&&!controls.length&&editor()&&!first(["[data-test-id*='task-mode']","[data-test-id*='work-mode']"]))return "chat";
            return "";
          };
          const tempNames=/(?:temporary chat|cuoc tro chuyen tam thoi|tro chuyen tam thoi)/;
          const tempExit=/^(exit|leave|turn off|end|close) temporary chat$|^(thoat|roi|tat|ket thuc|dong) (cuoc )?tro chuyen tam thoi$/;
          const tempButtons=()=>all("button,[role='button'],a").filter(el=>{
            if(!visible(el))return false;
            const tid=el.getAttribute("data-test-id")||"";
            if(/^(temporary-chat-button|temp-chat-button|temporary-chat-toggle|temp-chat-toggle)$/.test(tid))return true;
            const ic=iconName(el);
            if(ic==="chat_dashed"||ic==="incognito"||ic==="gemini_chat_temp")return true;
            const vals=[el.getAttribute("aria-label"),el.getAttribute("title"),el.getAttribute("mattooltip"),el.getAttribute("data-tooltip"),canonicalLabel(el)].map(fold).filter(Boolean);
            return vals.some(v=>tempNames.test(v)&&!tempExit.test(v));
          });
          const sidebarMenuButton=()=>{
            const direct=first(["button[data-test-id='side-nav-menu-button']","button[data-test-id='menu-button']"]);
            if(direct)return direct;
            const byAria=all("button,[role='button']").find(el=>{
              if(!visible(el))return false;
              const v=fold([el.getAttribute("aria-label"),el.getAttribute("title"),el.getAttribute("mattooltip")].filter(Boolean).join(" "));
              return /(main menu|open menu|open sidebar|navigation menu|toggle navigation|trinh don chinh|mo trinh don|menu chinh|mo menu|mo thanh ben|dieu huong|^trinh don$|^menu$)/.test(v);
            });
            if(byAria)return byAria;
            return all("button,[role='button']").find(el=>{
              if(!visible(el))return false;
              const r=el.getBoundingClientRect();
              if(r.top>120||r.left>140)return false;
              return iconName(el)==="menu"||all(icons,el).some(ic=>fold(text(ic))==="menu"||ic.getAttribute("fonticon")==="menu"||ic.getAttribute("data-mat-icon-name")==="menu");
            })||null;
          };
          function temporaryActive(){
            if(all("button[data-test-id='temp-chat-button'],button[data-test-id='temporary-chat-button']").some(el=>el.classList.contains("temp-chat-on")||["aria-selected","aria-checked","aria-pressed","data-selected","data-active"].some(name=>el.getAttribute(name)==="true")||el.getAttribute("data-state")==="active"))return true;
            if(tempButtons().some(el=>el.classList.contains("temp-chat-on")||["aria-selected","aria-checked","aria-pressed","data-selected","data-active"].some(name=>el.getAttribute(name)==="true")||el.getAttribute("data-state")==="active"))return true;
            const indicators=all("h1,h2,[role='heading'],[data-test-id='temporary-chat-indicator'],[data-test-id='temporary-chat-banner'],[data-test-id='temporary-chat-header'],[data-test-id='temporary-chat-status'],[class*='temp-chat-header'],[class*='temporary-chat-banner']").filter(visible);
            if(indicators.some(el=>!el.closest("button,[role='button'],[role='tooltip'],[role='dialog']")&&tempNames.test(fold(label(el)))))return true;
            return all("button,[role='button']").some(el=>visible(el)&&[el.getAttribute("aria-label"),el.getAttribute("title"),el.getAttribute("mattooltip")].some(v=>tempExit.test(fold(v))));
          }
          const fresh=()=>!busy()&&!responses().length&&!all("user-query,[data-message-author-role='user']").some(visible);
          const selectorInfo=el=>el?{tag:el.tagName,role:el.getAttribute("role")||"",testId:(el.getAttribute("data-test-id")||"").slice(0,90),label:canonicalLabel(el).slice(0,120),aria:(el.getAttribute("aria-label")||"").slice(0,120),icon:iconName(el),expanded:el.getAttribute("aria-expanded"),selected:marker(el)}:null;
          const safePage=()=>{
            const mode=currentMode();
            const base={path:location.pathname.slice(0,60),ready:!!editor(),busy:busy(),responses:responses().length,fresh:fresh(),temporary:temporaryActive(),mode,modeControls:modeControls().slice(0,8).map(el=>({...selectorInfo(el),mode:modeOf(el)})),temporaryControls:tempButtons().slice(0,5).map(selectorInfo),modelControl:selectorInfo(switcher("model")),thinkingControl:selectorInfo(switcher("thinking"))};
            if(!mode){
              base.visibleButtons=all("button,[role='button'],mat-chip").filter(el=>visible(el)&&!el.closest("nav,aside,[role='navigation']")).slice(0,12).map(el=>({label:canonicalLabel(el).slice(0,40),aria:(el.getAttribute("aria-label")||"").slice(0,60),icon:iconName(el),testId:(el.getAttribute("data-test-id")||"").slice(0,40)}));
            }
            return base;
          };
          const enabled=el=>visible(el)&&!el.closest("[disabled],[aria-disabled='true']")&&!el.querySelector("[data-mat-icon-name='lock'],mat-icon[fonticon='lock']")&&!all("mat-icon,.google-symbols",el).some(n=>fold(text(n))==="lock")&&!/^(upgrade|nang cap)\\b/.test(fold(label(el)));
          const editor=()=>first(["rich-textarea .ql-editor[contenteditable='true']",".ql-editor[contenteditable='true']","[contenteditable='true'][role='textbox']","textarea"]);
          const sendButton=()=>first(["button[data-test-id='send-button']","button.send-button",".send-button-container button","button[aria-label='Send message']","button[aria-label='Send']","button[aria-label='Gửi tin nhắn']","button[aria-label='Gửi']"]);
          const stop=()=>first(["button[data-test-id='stop-button']","button.send-button.stop","button[aria-label*='Stop']","button[aria-label*='stop']","button[aria-label*='Dừng']","button[aria-label*='dừng']"]);
          const isThoughtNode=el=>!!el?.closest?.("model-thoughts,.thoughts-container,[data-test-id='thoughts']");
          const responses=()=>{
            for(const selector of ["model-response","[data-message-author-role='model']",".model-response-text",".response-container-content .markdown"]){
              const items=all(selector).filter(el=>visible(el)&&!isThoughtNode(el));if(items.length)return items;
            }return [];
          };
          const busy=()=>!!(stop()||responses().some(n=>n.getAttribute("aria-busy")==="true"||n.querySelector("[aria-busy='true']"))||first(["[role='progressbar']","mat-spinner",".mat-mdc-progress-spinner",".avatar_spinner_animation","model-response[class*='streaming']"]));
          const switcher=kind=>{
            const known=kind==="model"?["button[data-test-id='bard-mode-menu-button']","bard-mode-switcher button","button.input-area-switch","button[aria-label*='model']","button[aria-label*='mô hình']","button[aria-label*='chọn chế độ']"]:["[value='thinking_level']","[data-test-id='thinking-level']","button[data-test-id*='thinking']","button[aria-label*='Thinking level']","button[aria-label*='Mức độ suy nghĩ']"];
            return first(known)||all("button,[role='combobox'],[role='button'],mat-expansion-panel-header,gem-menu-item").find(el=>visible(el)&&(kind==="model"?/^(select|choose|change|switch|chon|doi|mo cong cu chon).*(model|mo hinh|che do)|^(model selector|bo chon mo hinh|trinh chon mo hinh)/.test(fold(el.getAttribute("aria-label"))):/^(thinking level|muc do suy nghi|muc suy nghi|cap do tu duy|cap do suy nghi|muc tu duy)/.test(fold(label(el)))))||null;
          };
          const activeKey=kind=>{
            if(kind==="model"){
              const ctrl=switcher("model");
              return ariaCurrentModel(ctrl)||slug(canonicalLabel(ctrl));
            }
            const control=switcher("thinking");
            const secondary=switcher("model")?.querySelector(".picker-secondary-text,[data-test-id='secondary-text']");
            const modelText=text(switcher("model")).replace(/(?:arrow_drop_down|arrow_drop_up|expand_more|expand_less)/g,"").trim();
            const suffix=modelText.match(/(?:^|\\s)(Trung bình|Thấp|Cao|Medium|Low|High|Standard|Extended)\\s*$/i);
            return effort(control?.getAttribute("value"))||effort(label(control).replace(/^(Thinking level|Mức độ suy nghĩ|Mức suy nghĩ|Cấp độ tư duy|Cấp độ suy nghĩ|Mức tư duy)\\s*:?\\s*/i,""))||effort(text(secondary))||effort(suffix?.[1]);
          };
          let picker=null;
          let promptBuffer="";
          const proof={};
          const fingerprint=kind=>{const info=selectorInfo(switcher(kind));return JSON.stringify(info?[info.tag,info.testId,info.label,info.aria]:[]);};
          const verified=(kind,key)=>key==='auto'||key==='default'||activeKey(kind)===key||(kind==='model'&&aliases(switcher(kind)).includes(key))||(proof[kind]?.key===key&&proof[kind]?.mode===currentMode()&&proof[kind]?.fingerprint===fingerprint(kind));
          const menuNodes=()=>{
            const panels=all("gem-menu,.cdk-overlay-pane,.mat-mdc-menu-panel,.mdc-menu-surface,[role='menu'],[role='listbox']").filter(visible);
            const control=picker?.control?.getAttribute("aria-controls"),controlled=control&&document.getElementById(control);
            if(visible(controlled))panels.push(controlled);
            const selector="gem-menu-item,button.bard-mode-list-button,[data-test-id^='bard-mode-option-'],button.mat-mdc-menu-item,button,[role='menuitem'],[role='menuitemradio'],[role='menuitemcheckbox'],[role='option'],[role='radio'],mat-expansion-panel-header";
            return [...new Set(panels.length?panels.flatMap(p=>all(selector,p)):all("gem-menu-item,button.bard-mode-list-button,[data-test-id^='bard-mode-option-'],[role='menuitem'],[role='menuitemradio'],[role='option']"))].filter(visible);
          };
          const isThinkingHeader=el=>el.getAttribute("value")==="thinking_level"||/^(thinking level|muc do suy nghi|muc suy nghi|cap do tu duy)/.test(fold(label(el)));
          const keyOf=(el,kind)=>kind==="thinking"?(effort(el.getAttribute("value"))||effort(label(el))):slug(canonicalLabel(el));
          const selected=marker;
          const matches=(el,kind,key)=>keyOf(el,kind)===key||(kind==="model"&&aliases(el).includes(key));
          const pickerRows=kind=>items(kind).map(el=>({id:keyOf(el,kind),name:canonicalLabel(el).slice(0,120),selected:selected(el),aliases:kind==="model"?[...new Set(aliases(el))]:[]}));
          const items=kind=>{
            const nodes=menuNodes().filter(el=>{
              if(!enabled(el))return false;
              const key=keyOf(el,kind),title=fold(label(el));
              if(kind==='model'&&(!canonicalLabel(el)||modeOf(el)||tempNames.test(title)||tempExit.test(title)))return false;
              if(kind==='model'&&el.matches('button')&&!el.matches('[role=menuitem],[role=menuitemradio],[role=option],.bard-mode-list-button,.mat-mdc-menu-item,[data-test-id^="bard-mode-option-"]')&&!el.closest('gem-menu-item')&&!el.querySelector('.picker-primary-text,[data-test-id=primary-text],.mode-title,.item-label,.label,.gds-label-l,.title')&&!selected(el))return false;
              return !!key&&(kind==="thinking"||(!effort(label(el))&&!isThinkingHeader(el)&&!/^(auto model selection|tu dong chon|chon mo hinh thong minh|close|dong|back|quay lai)$/.test(title)));
            });
            return nodes.filter(el=>!nodes.some(other=>other!==el&&other.contains(el)&&keyOf(other,kind)===keyOf(el,kind)));
          };
          const close=()=>{
            document.dispatchEvent(new KeyboardEvent("keydown",{key:"Escape",code:"Escape",bubbles:true}));
            if(picker)first([".cdk-overlay-backdrop"])?.click();picker=null;
          };
          // Do not use innerText/textContent on a detached response: block and BR
          // boundaries disappear. Convert the cleaned response DOM to Markdown instead.
          const responseBlocks=new Set(["P","DIV","SECTION","ARTICLE","MAIN","ASIDE","HEADER","FOOTER","FIGURE","FIGCAPTION","ADDRESS","DL","DT","DD"]);
          const tick=String.fromCharCode(96);
          const fenceFor=(value,min)=>tick.repeat(Math.max(min,1+Math.max(0,...Array.from(value.matchAll(/\\x60+/g),match=>match[0].length))));
          const preText=node=>node.nodeType===3?node.nodeValue:node.nodeType!==1?"":node.tagName==="BR"?"\\n":Array.from(node.childNodes,preText).join("");
          const serializeResponse=parent=>{
            let output="",gap=0;
            const separate=(size=2)=>{gap=Math.max(gap,size);};
            const append=value=>{
              if(!value||(gap&&!value.trim()))return;
              if(gap){
                output=output.replace(/[ \\t\\r\\n]+$/,"");
                if(output)output+="\\n".repeat(gap);
                value=value.replace(/^[ \\t\\r\\n]+/,"");gap=0;
              }
              output+=value;
            };
            const block=value=>{separate();append(value);separate();};
            const visit=node=>{
              if(node.nodeType===3){append(node.nodeValue.replace(/\\r\\n?/g,"\\n"));return;}
              if(node.nodeType!==1)return;
              const tag=node.tagName;
              if(tag==="BR"){gap=Math.max(1,gap+1);return;}
              if(tag==="HR"){block("---");return;}
              if(tag==="PRE"){
                const code=node.querySelector("code")||node;
                const value=preText(code).replace(/\\r\\n?/g,"\\n"),fence=fenceFor(value,3);
                const language=String(code.getAttribute("class")||"").match(/(?:^|\\s)language-([a-zA-Z0-9_+.-]{1,32})(?:\\s|$)/)?.[1]||"";
                block(fence+language+"\\n"+value+(value.endsWith("\\n")?"":"\\n")+fence);return;
              }
              if(tag==="UL"||tag==="OL"){
                let index=Number(node.getAttribute("start")||1);
                const rows=Array.from(node.children).filter(child=>child.tagName==="LI").map(child=>{
                  if(child.hasAttribute("value"))index=Number(child.getAttribute("value"));
                  const prefix=tag==="OL"?String(Number.isFinite(index)?index++:1)+". ":"- ";
                  const indent=" ".repeat(prefix.length);
                  return prefix+serializeResponse(child).trim().replace(/\\n/g,"\\n"+indent);
                });
                if(rows.length)block(rows.join("\\n"));return;
              }
              if(tag==="TABLE"){
                const rows=all("tr",node).filter(row=>row.closest("table")===node);
                const cells=rows.map(row=>Array.from(row.cells,cell=>serializeResponse(cell).trim().replace(/\\n+/g," ").replace(/\\|/g,"\\\\|")));
                const lines=cells.map(row=>"| "+row.join(" | ")+" |");
                if(cells[0]?.length&&rows[0].querySelector("th"))lines.splice(1,0,"| "+cells[0].map(()=>"---").join(" | ")+" |");
                if(lines.length)block(lines.join("\\n"));return;
              }
              if(/^H[1-6]$/.test(tag)){const value=serializeResponse(node).trim();if(value)block("#".repeat(Number(tag[1]))+" "+value);return;}
              if(tag==="BLOCKQUOTE"){const value=serializeResponse(node).trim();if(value)block(value.split("\\n").map(line=>line?"> "+line:">").join("\\n"));return;}
              if(tag==="CODE"){
                const value=preText(node),fence=fenceFor(value,1),pad=/^(?:\\x60| )|(?:\\x60| )$/.test(value)?" ":"";
                if(value)append(fence+pad+value+pad+fence);return;
              }
              const marker=({STRONG:"**",B:"**",EM:"*",I:"*",DEL:"~~",S:"~~"})[tag];
              if(marker){
                const value=serializeResponse(node);
                append(value.replace(/^(\\s*)([\\s\\S]*?\\S)(\\s*)$/,(_,before,body,after)=>before+marker+body+marker+after));return;
              }
              const isBlock=responseBlocks.has(tag)||tag==="LI";
              if(isBlock)separate();
              Array.from(node.childNodes).forEach(visit);
              if(isBlock)separate();
            };
            Array.from(parent.childNodes).forEach(visit);
            return output;
          };
          const extractResponse=node=>{
            const copy=node.cloneNode(true);
            all("button,mat-icon,svg,.response-footer,source-footnote,.thoughts-container,model-thoughts,[data-test-id='thoughts'],.code-block-header,script,style,template,[hidden],[aria-hidden='true']",copy).forEach(el=>el.remove());
            return serializeResponse(copy).trim();
          };
          const extractThoughts=node=>{
            if(!node)return "";
            const thoughtNodes=all("model-thoughts .markdown,model-thoughts,.thoughts-container .markdown,[data-test-id='thoughts']",node).filter(visible);
            if(!thoughtNodes.length)return "";
            const lastThought=thoughtNodes[thoughtNodes.length-1];
            return text(lastThought).slice(0,18000);
          };
          const modeSatisfied=mode=>currentMode()===mode&&(mode!=="chat"||temporaryActive());
          const api={
            version:12,state:null,
            probe(){return safePage();},
            hasThinkingControl(){return enabled(switcher("thinking"))||menuNodes().some(el=>enabled(el)&&isThinkingHeader(el));},
            startTemporary(){
              if(!fresh())return {ok:false,reason:"NOT_FRESH"};
              if(temporaryActive()){
                const menu=sidebarMenuButton();
                if(enabled(menu)&&menu.getAttribute("aria-expanded")==="true")humanClick(menu);
                return {ok:true,active:true};
              }
              const candidates=tempButtons().filter(enabled);
              if(candidates.length===1){
                taskClicked=false;
                humanClick(candidates[0]);
                const menu=sidebarMenuButton();
                if(enabled(menu)&&menu.getAttribute("aria-expanded")==="true")setTimeout(()=>humanClick(menu),150);
                return {ok:true,clicked:true};
              }
              const menu=sidebarMenuButton();
              if(!candidates.length&&enabled(menu)&&menu.getAttribute("aria-expanded")!=="true"){humanClick(menu);return {ok:true,sidebar:true,menu:selectorInfo(menu)};}
              const visibleButtons=all("button,[role='button'],a").filter(visible).slice(0,14).map(el=>({label:canonicalLabel(el).slice(0,40),aria:(el.getAttribute("aria-label")||"").slice(0,60),icon:iconName(el),testId:(el.getAttribute("data-test-id")||"").slice(0,40)}));
              return {ok:false,reason:candidates.length?"AMBIGUOUS_TEMPORARY_BUTTON":"TEMPORARY_BUTTON_MISSING",menu:selectorInfo(menu),visibleButtons};
            },
            chooseMode(mode){
              if(!fresh())return {ok:false,reason:"FRESH_REQUIRED"};
              if(mode==="chat"&&!temporaryActive())return {ok:false,reason:"TEMPORARY_REQUIRED"};
              if(currentMode()===mode)return {ok:true,active:true};
              const candidates=modeControls().filter(el=>enabled(el)&&modeOf(el)===mode);
              const targets=candidates.filter(el=>!candidates.some(other=>other!==el&&other.contains(el)));
              if(targets.length!==1)return {ok:false,reason:targets.length?"AMBIGUOUS_MODE":"MODE_CONTROL_MISSING"};
              if(mode==="task")taskClicked=true;
              else taskClicked=false;
              humanClick(targets[0]);return {ok:true,clicked:true};
            },
            selectionState(kind,key){
              const current=activeKey(kind),control=switcher(kind);
              const matching=picker?.kind===kind?items(kind).filter(el=>matches(el,kind,key)):[];
              const checked=matching.length===1&&selected(matching[0]);
              const ok=current===key||(kind==="model"&&aliases(control).includes(key))||checked;
              if(ok)proof[kind]={key,mode:currentMode(),fingerprint:fingerprint(kind)};
              return {ok,active:current,control:selectorInfo(control),matches:matching.length,checked,menuOpen:picker?.kind===kind&&menuNodes().length>0,options:picker?.kind===kind?pickerRows(kind).slice(0,30):[]};
            },
            open(kind){
              if(busy())return {ok:false,reason:"BUSY"};
              if(picker)close();
              let control=switcher(kind);
              if(!control&&kind==="thinking")control=switcher("model");
              if(!enabled(control))return {ok:false};
              picker={kind,control};
              if(control.getAttribute("aria-expanded")!=="true")humanClick(control);
              return {ok:true};
            },
            options(kind){
              if(picker?.kind!==kind)return [];
              if(kind==="thinking"&&!items(kind).length){
                const nested=menuNodes().find(el=>enabled(el)&&isThinkingHeader(el));
                if(nested&&nested!==picker.control){picker.control=nested;if(nested.getAttribute("aria-expanded")!=="true")humanClick(nested);}
              }
              return pickerRows(kind);
            },
            verify(kind,key){return api.selectionState(kind,key);},
            choose(kind,key){
              if(busy()||picker?.kind!==kind)return {ok:false};
              delete proof[kind];
              const found=items(kind).filter(el=>matches(el,kind,key));
              if(found.length!==1)return {ok:false,reason:"AMBIGUOUS_OR_MISSING",matches:found.length};
              const clicked=!selected(found[0]),target=keyOf(found[0],kind);
              if(clicked)humanClick(found[0]);
              return {ok:true,clicked,target};
            },
            close,
            appendPromptChunk(chunk,reset){
              if(reset)promptBuffer="";
              promptBuffer+=String(chunk??"");
              return {ok:true,length:promptBuffer.length};
            },
            prepareBuffered(id,mode,model,thinking){
              const textValue=promptBuffer;
              promptBuffer="";
              return api.prepare(id,textValue,mode,model,thinking);
            },
            prepare(id,prompt,mode,model,thinking){
              if(!fresh()||!modeSatisfied(mode))return {ok:false,reason:"TEMPORARY_OR_MODE_NOT_VERIFIED"};
              if(!verified("model",model)||!verified("thinking",thinking))return {ok:false,reason:"SELECTION_CHANGED"};
              const input=editor();if(!input)return {ok:false,reason:"NO_EDITOR"};
              api.state={id,mode,model,thinking,submitted:false,cancelled:false,complete:false,raw:"",networkDone:false,error:"",claimed:false,sawBusy:false};
              input.focus();
              if(input.tagName==="TEXTAREA"||input.tagName==="INPUT"){
                const proto=input.tagName==="TEXTAREA"?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;
                Object.getOwnPropertyDescriptor(proto,"value").set.call(input,prompt);
              }else{
                input.replaceChildren(...String(prompt).split(/\\r?\\n/).map(line=>{const p=document.createElement("p");p.textContent=line;if(!line)p.appendChild(document.createElement("br"));return p;}));
                input.classList?.remove("ql-blank");
              }
              input.dispatchEvent(new InputEvent("input",{bubbles:true,inputType:"insertText",data:null}));
              input.dispatchEvent(new Event("change",{bubbles:true}));
              return {ok:true};
            },
            send(id){
              const s=api.state;if(!s||s.id!==id||s.submitted||s.cancelled||!fresh()||!modeSatisfied(s.mode))return {ok:false,reason:"TEMPORARY_OR_MODE_CHANGED"};
              if(!verified("model",s.model)||!verified("thinking",s.thinking))return {ok:false,reason:"SELECTION_CHANGED"};
              const button=sendButton();
              if(!enabled(button))return {ok:false};
              s.submitted=true;humanClick(button);return {ok:true};
            },
            poll(id){
              const s=api.state;if(!s||s.id!==id)return {id:"",error:"REQUEST_LOST"};
              const list=responses(),last=list.at(-1),generating=busy();
              s.sawBusy=s.sawBusy||generating;
              let rendered="";
              let reasoning="";
              if(last){
                const scope=last.closest("response-container,.conversation-container")||last;
                reasoning=extractThoughts(scope);
                const node=all("message-content,.model-response-text,.markdown",last).find(el=>visible(el)&&!isThoughtNode(el))||(isThoughtNode(last)?null:last);
                if(node){
                  rendered=extractResponse(node);
                }
                if(reasoning&&(reasoning===rendered||rendered.includes(reasoning)))reasoning="";
              }
              const actionRoot=last?(last.closest("response-container,.conversation-container")||last):null;
              const actions=!!actionRoot&&all("button[data-test-id*='copy'],button[aria-label*='Copy'],button[aria-label*='Sao chép'],button[data-test-id='thumb-up-button'],button[aria-label*='Good response'],button[aria-label*='Câu trả lời hay']",actionRoot).some(visible);
              const networkComplete=s.networkDone&&!!s.raw;
              const preferNetwork=!!s.raw&&(networkComplete||!rendered||s.raw.length>=rendered.length*0.7);
              const best=preferNetwork?s.raw:rendered;
              const domComplete=!!(best&&s.sawBusy&&actions&&!generating);
              const responseSource=best?(preferNetwork?"network":"dom"):"none";
              return {id,text:best,reasoning,responseSource,lineBreaks:(best.match(/\\n/g)||[]).length,paragraphBreaks:(best.match(/\\n[ \\t]*\\n/g)||[]).length,busy:generating,done:networkComplete||domComplete,networkDone:s.networkDone,domDone:domComplete,error:s.error,cancelled:s.cancelled};
            },
            complete(id){if(api.state?.id===id)api.state.complete=true;},
            cancel(id){const s=api.state;if(s?.id!==id)return false;s.cancelled=true;stop()?.click();try{s.xhr?.abort();}catch{}return true;}
          };
          const claim=url=>{
            const s=api.state;if(!s||!s.submitted||s.claimed||s.cancelled||s.complete)return null;
            try{const parsed=new URL(String(url),location.href);if(parsed.origin!==location.origin||!parsed.pathname.endsWith("/StreamGenerate"))return null;}catch{return null;}
            s.claimed=true;return s;
          };
          const parse=raw=>{
            let answer="";
            for(const line of String(raw||"").split("\\n")){
              if(!line.trim().startsWith("[["))continue;
              try{
                const frames=JSON.parse(line);
                for(const frame of frames){
                  if(frame?.[0]!=="wrb.fr"||typeof frame[2]!=="string")continue;
                  const candidate=JSON.parse(frame[2])?.[4]?.[0]?.[1]?.[0];
                  if(typeof candidate==="string"&&candidate.trim())answer=candidate;
                }
              }catch{}
            }return answer;
          };
          const update=(s,raw)=>{if(s&&!s.cancelled&&!s.complete){const answer=parse(raw);if(answer){s.raw=answer;return true;}}return false;};
          const xhrOpen=XMLHttpRequest.prototype.open,xhrSend=XMLHttpRequest.prototype.send;
          const urls=new WeakMap();
          XMLHttpRequest.prototype.open=function(method,url){urls.set(this,url);return xhrOpen.apply(this,arguments);};
          XMLHttpRequest.prototype.send=function(){
            const xhr=this,s=claim(urls.get(xhr));
            if(s){
              s.xhr=xhr;
              xhr.addEventListener("progress",()=>{try{update(s,xhr.responseText);}catch{}});
              xhr.addEventListener("load",()=>{if(s.cancelled||s.complete)return;if(xhr.status>=200&&xhr.status<300){try{s.networkDone=update(s,xhr.responseText);}catch{}}else s.error="HTTP "+xhr.status;});
              for(const event of ["error","abort","timeout"])xhr.addEventListener(event,()=>{if(!s.cancelled&&!s.complete)s.error=event.toUpperCase();});
            }
            return xhrSend.apply(this,arguments);
          };
          if(typeof window.fetch==="function"){
            const original=window.fetch;
            window.fetch=function(input,init){
              const s=claim(typeof input==="string"||input instanceof URL?input:input?.url),result=original.apply(this,arguments);
              if(s)result.then(response=>{
                if(!response.ok){s.error="HTTP "+response.status;return;}
                const reader=response.clone().body?.getReader?.();if(reader){const dec=new TextDecoder();let buf="";const pump=()=>reader.read().then(({done,value})=>{if(s.cancelled||s.complete){try{reader.cancel();}catch{}return;}if(value){buf+=dec.decode(value,{stream:true});update(s,buf);}if(done){buf+=dec.decode();s.networkDone=update(s,buf)||!!s.raw;return;}return pump();});return pump();}return response.clone().text().then(raw=>{s.networkDone=update(s,raw);});
              }).catch(()=>{if(!s.cancelled&&!s.complete)s.error="FETCH_ERROR";});
              return result;
            };
          }
          window.__stsGeminiWeb=api;
        })();
        """;
}
