package com.jiuguan.sillytavern.aistudio;

final class AiStudioPageScripts {
    static final String INSTALL_JS = """
        (function() {
          if (window.__STS_AI_TEXT_V2__?.version === 7) return "ready";
          const S = {
            version: 7, submitted: false, clicked: false, lastSubmitAt: 0,
            walk() {
              const out=[], todo=[document.documentElement], seen=new Set();
              let shadows=0, frames=0;
              while (todo.length && out.length < 3500) {
                const root=todo.shift();
                if (!root || seen.has(root)) continue;
                seen.add(root);
                if (root.nodeType===1) out.push(root);
                if (root.shadowRoot) {shadows++;todo.push(root.shadowRoot);}
                if (root.tagName==="IFRAME") {
                  try {if(root.contentDocument?.documentElement) {frames++;todo.push(root.contentDocument.documentElement);}} catch(e) {}
                }
                if (root.children) for(const ch of root.children) todo.push(ch);
              }
              return {elements:out, shadows, frames};
            },
            info(e) {
              return [
                e.getAttribute?.("aria-label")||"",
                e.getAttribute?.("title")||"",
                e.getAttribute?.("data-testid")||"",
                e.getAttribute?.("data-tooltip")||"",
                e.getAttribute?.("name")||"",
                e.querySelector?.("mat-icon")?.textContent||"",
                e.querySelector?.("[class*='icon']")?.textContent||"",
                (e.textContent||"").slice(0,55)
              ].join(" ").toLowerCase();
            },
            visible(e) {
              try {const r=e.getBoundingClientRect();return r.width>0&&r.height>0;} catch(e) {return false;}
            },
            editors(els) {
              return els.filter(e=>e.matches?.("textarea,input[type='text'],[contenteditable='true'],[role='textbox'],.ProseMirror,[data-placeholder]"));
            },
            buttons(els) {
              return els.filter(e=>e.matches?.("button,[role='button'],input[type='submit']"));
            },
            // Read only the answer of the current model turn. Never open thought,
            // tool, citation, or account panels. Use the official copy-Markdown
            // action at completion; it can preserve tags lost in rendered HTML.
            answerExclusions: 'ms-thought-chunk,ms-thinking-content,.thought-container,.thought-panel,.thinking-summary,.thought-summary,[data-testid*="thinking-summary"],[data-testid*="thought-summary"],ms-agent-activity-steps,ms-function-call-chunk,ms-function-response-chunk,ms-grounding-sources,ms-chat-turn-options,.actions-container,.turn-footer,pre,code',
            isAnswerNode(node) {
              return !node.closest?.(this.answerExclusions);
            },
            cleanFallbackText(container) {
              if(!container)return '';
              const scope=container.querySelector?.('.turn-content')||container;
              const copy=scope.cloneNode(true);
              const junk='ms-thought-chunk,ms-thinking-content,.thought-container,.thought-panel,.thinking-summary,.thought-summary,[data-testid*="thinking"],[data-testid*="thought"],ms-agent-activity-steps,ms-function-call-chunk,ms-function-response-chunk,ms-grounding-sources,ms-chat-turn-options,.actions-container,.turn-footer,.turn-header,[class*="turn-options"],[class*="turn-meta"],[class*="timestamp"],[class*="duration"],button,mat-icon,svg,[aria-hidden="true"],script,style,template';
              copy.querySelectorAll(junk).forEach(el=>el.remove());
              const value=String(copy.textContent||'').trim();
              if(!value)return '';
              if(/^(?:model|thinking[….]*|thought(?:\\s+for\\s+[\\d.]+s)?|đang suy nghĩ[….]*|more_vert|\\d{1,2}:\\d{2}\\s*(?:am|pm)?|\\d+(?:\\.\\d+)?s|·|\\s)+$/i.test(value))return '';
              return value;
            },
            panels(container) {
              if(!container?.querySelectorAll||!container.ownerDocument)return [];
              const scope=container.querySelector?.('.turn-content')||container;
              return Array.from(scope.querySelectorAll('details,mat-expansion-panel,ms-xml-tag,ms-cmark-xml-tag,[data-tag-name],[aria-expanded][aria-controls]')).filter(node=>{
                if(!this.isAnswerNode(node))return false;
                // Only expandable content inside Markdown / text chunks, not toolbar buttons.
                return !!node.closest?.('ms-cmark-node,.cmark-node,ms-text-chunk,.markdown,.response-content,markdown-renderer') ||
                  node.matches?.('ms-xml-tag,ms-cmark-xml-tag,[data-tag-name],details');
              }).filter(node=>!node.matches?.('[aria-expanded][aria-controls]')||!node.closest?.('details,mat-expansion-panel,ms-xml-tag,ms-cmark-xml-tag,[data-tag-name]'));
            },
            panelInfo(node) {
              const header=node.querySelector?.('summary,mat-expansion-panel-header,[data-tag-header],[aria-expanded]');
              const control=node.matches?.('[aria-expanded]')?node:header;
              const label=String(header?.querySelector?.('mat-panel-title,.mat-expansion-panel-header-title,[data-tag-name]')?.textContent||header?.textContent||node.getAttribute?.('aria-label')||'').trim();
              const explicit=label.match(/^<([\\p{L}_][\\p{L}\\p{N}_.: -]{0,100})>$/u)?.[1]||'';
              const declared=node.getAttribute?.('data-tag-name');
              const summary=node.tagName==='DETAILS'&&!declared&&!explicit
                ? String(node.querySelector(':scope > summary')?.textContent||'').trim() : '';
              const name=String(declared||explicit||(summary?'details':''));
              const valid=/^[\\p{L}_][\\p{L}\\p{N}_.: -]{0,100}$/u.test(name);
              const closed=node.tagName==='DETAILS'?!node.open:control?.getAttribute?.('aria-expanded')==='false';
              let body=node.tagName==='DETAILS'?node:node.querySelector?.('[data-tag-body],.mat-expansion-panel-body,.mat-expansion-panel-content,.xml-tag-content,[data-testid="tag-content"]');
              if(!body&&node.tagName==='DETAILS')body=node;
              if(!body&&control?.getAttribute?.('aria-controls')) {
                const candidate=node.ownerDocument?.getElementById(control.getAttribute('aria-controls'));
                if(candidate&&node.contains(candidate))body=candidate;
              }
              return {node,header,control,body,name:valid?name:'',closed,summary};
            },
            structuredText(container, panels) {
              const byNode=new Map(panels.map(panel=>[panel.node,panel]));
              // One iterative pass over existing nodes, including hidden text.
              // Do not expand widgets or rebuild a string at every ancestor.
              const parts=[],stack=[{node:container}];
              let seen=0,nonempty=0;
              while(stack.length){
                const {node,end,mark}=stack.pop();
                if(end){
                  if(mark!==undefined&&nonempty===mark)return '';
                  parts.push(end);
                  continue;
                }
                if(node.nodeType===3){if(node.nodeValue){parts.push(node.nodeValue);if(node.nodeValue.trim())nonempty++;}continue;}
                if(node.nodeType!==1)continue;
                if(node.matches('pre,code')){parts.push(node.textContent||'');if(node.textContent?.trim())nonempty++;continue;}
                if(node.matches(this.answerExclusions)||node.matches('button,mat-icon,svg,summary,mat-expansion-panel-header,script,style,template,[data-tag-header]'))continue;
                if(node.tagName==='BR'){parts.push('\\n');continue;}
                if(node.tagName==='TABLE'&&!node.querySelector('details,table,ms-xml-tag,mat-expansion-panel,[data-tag-name]')){
                  const rows=Array.from(node.rows||[]);
                  if(rows.length){
                    parts.push('\\n\\n');
                    for(const row of rows){
                      const cells=Array.from(row.cells,cell=>cell.textContent.trim().replaceAll('|','\\\\|').replace(/[\\r\\n]+/g,' '));
                      parts.push('| '+cells.join(' | ')+' |\\n');
                      if(row===rows[0])parts.push('| '+cells.map(()=>'---').join(' | ')+' |\\n');
                    }
                    parts.push('\\n');nonempty++;continue;
                  }
                }
                const panel=byNode.get(node);
                if(panel){
                  if(!panel.name||!panel.body)return '';
                  seen++;
                  parts.push('\\n<'+panel.name+'>\\n');
                  if(panel.summary){
                    const title=panel.summary.replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;');
                    parts.push('<summary>'+title+'</summary>\\n\\n');
                  }
                  stack.push({end:'\\n</'+panel.name+'>\\n',mark:nonempty});
                }else if(/^(P|DIV|SECTION|ARTICLE|LI|H[1-6]|MS-CMARK-NODE|MS-TEXT-CHUNK)$/.test(node.tagName)){
                  parts.push('\\n');stack.push({end:'\\n'});
                }
                const parent=panel?panel.body:node;
                for(let child=parent.lastChild;child;child=child.previousSibling)stack.push({node:child});
              }
              return seen===panels.length?parts.join('').trim():'';
            },
            markdownMenuItem(node) {
              const label=[node.getAttribute?.('aria-label'),node.getAttribute?.('title'),node.innerText||node.textContent].filter(Boolean).join(' ').toLowerCase();
              return !!node.querySelector?.('.copy-markdown-button,[data-icon="markdown_copy"],[fonticon="markdown_copy"]') ||
                /(?:copy(?: as)? markdown|sao chép (?:dưới dạng )?markdown)/i.test(label);
            },
            // Intercept only the explicit copy action, never read or overwrite
            // the device clipboard. Restore both methods before returning.
            copyMarkdownAction(button,doc) {
              const restore=[], existing=new Set(doc.querySelectorAll('textarea'));
              let captured='', pending=null;
              const accept=value=>{if(typeof value==='string'&&value.trim())captured=value;};
              const patch=(target,key,value)=>{
                if(!target||typeof target[key]!=='function')return;
                const descriptor=Object.getOwnPropertyDescriptor(target,key);
                Object.defineProperty(target,key,{configurable:true,writable:true,value});
                restore.push(()=>{if(descriptor)Object.defineProperty(target,key,descriptor);else delete target[key];});
              };
              try{
                const clipboard=doc.defaultView?.navigator?.clipboard;
                patch(clipboard,'writeText',value=>{accept(value);return Promise.resolve();});
                patch(clipboard,'write',items=>{
                  pending=Promise.all(Array.from(items||[],async item=>item.types?.includes('text/plain')?await (await item.getType('text/plain')).text():'')).then(values=>{accept(values.find(Boolean)||'');return captured;});
                  return pending.then(()=>{});
                });
                const original=doc.execCommand;
                patch(doc,'execCommand',(command,...args)=>{
                  if(String(command).toLowerCase()!=='copy')return original.call(doc,command,...args);
                  const candidates=Array.from(doc.querySelectorAll('textarea')).filter(field=>!existing.has(field)&&field.selectionStart===0&&field.selectionEnd===field.value.length&&field.value.length);
                  if(candidates.length===1){accept(candidates[0].value);return true;}
                  return false;
                });
                if(!restore.length)return {text:'',reason:'copy-hook-unavailable'};
                button.click();
                return {text:captured,pending,reason:captured?'copied':pending?'pending-copy':'copy-did-not-return-text'};
              }catch(error){return {text:'',reason:'copy-action-failed'};}
              finally{for(const undo of restore.reverse()){try{undo();}catch(error){}}}
            },
            finalResponse(output) {
              const container=this.responseRoot;
              const turn=container?.closest?.('ms-chat-turn')||container;
              if(!turn?.ownerDocument)return {finalStatus:'ready',finalSource:'dom',text:output.text};
              const doc=turn.ownerDocument, now=Date.now();
              if(this.finalState?.turn!==turn)this.finalState={turn,stage:'start',since:now,openedCount:0,reason:'not-attempted'};
              const state=this.finalState;
              const ready=(text,source)=>({finalStatus:'ready',finalSource:source,text,copyReason:state.reason,openedBlocks:state.openedCount});
              const waiting=()=>({finalStatus:'pending',finalSource:'dom',copyReason:state.reason,openedBlocks:state.openedCount});
              const fallback=reason=>{state.stage='fallback';state.since=now;state.reason=reason;};
              const capture=button=>{
                const result=this.copyMarkdownAction(button,doc);
                state.reason=result.reason;
                if(result.text){state.stage='raw';state.raw=result.text;}
                else if(result.pending){state.stage='async';state.since=now;result.pending.then(text=>{if(text&&this.finalState===state){state.raw=text;state.stage='raw';}},()=>{});}
                else fallback(result.reason);
              };
              const menus=()=>Array.from(doc.querySelectorAll('[role="menu"],.mat-mdc-menu-panel')).filter(node=>this.visible(node));
              if(state.stage==='start'){
                const direct=Array.from(turn.querySelectorAll('ms-chat-turn-options button,[data-testid="copy-markdown"]')).filter(node=>this.markdownMenuItem(node));
                if(direct.length===1)capture(direct[0]);
                else {
                  const triggers=Array.from(turn.querySelectorAll('ms-chat-turn-options button.mat-mdc-menu-trigger,ms-chat-turn-options button[aria-haspopup="menu"],button[aria-label="Open options"],button[aria-label="Mở tùy chọn"]'));
                  if(triggers.length!==1||menus().length)fallback('copy-menu-missing-or-ambiguous');
                  else {state.trigger=triggers[0];state.trigger.click();state.stage='menu';state.since=now;state.reason='menu-open';return waiting();}
                }
              }
              if(state.stage==='menu'){
                const controlled=doc.getElementById(state.trigger.getAttribute('aria-controls')||'');
                const available=menus().filter(menu=>!controlled||menu===controlled||controlled.contains(menu));
                const items=[...new Set(available.flatMap(menu=>Array.from(menu.querySelectorAll('[role="menuitem"],button')).filter(node=>this.visible(node)&&this.markdownMenuItem(node))))];
                const targets=items.filter(node=>!items.some(other=>other!==node&&node.contains(other)));
                if(targets.length===1)capture(targets[0]);
                else if(now-state.since<2400)return waiting();
                else {if(state.trigger.getAttribute('aria-expanded')==='true')state.trigger.click();fallback('copy-markdown-menu-not-found');}
              }
              if(state.stage==='async'){if(now-state.since<2400)return waiting();fallback('copy-markdown-timeout');}
              if(state.stage==='raw')return ready(state.raw,'copy-markdown');
              const panels=this.panels(container).map(node=>this.panelInfo(node));
              if(!panels.length)return ready(output.text,'dom');
              const scope=container.querySelector?.('.turn-content')||container;
              const text=this.structuredText(scope,panels);
              if(text)return ready(text,'collapsed-dom');
              // A lazy widget may not have populated its body yet. Never click
              // or change the live page while verifying a response.
              const unresolved=panels.length;
              if(now-state.since<6500)return waiting();
              return {finalStatus:'failed',finalSource:'dom',copyReason:state.reason,openedBlocks:state.openedCount,unresolvedBlocks:Math.max(1,unresolved)};
            },
            // The normal document is the fast path. Discover open shadow/iframe
            // roots only when necessary, and never scan the full page on every poll.
            discoverResponseRoots() {
              const now=Date.now();
              if(this.extraRoots&&now-this.extraRootsAt<4000)return this.extraRoots.filter(root=>root.host?.isConnected||(!root.host&&root.defaultView));
              const roots=[document],seen=new Set(roots);
              let scanned=0,shadows=0,frames=0,crossOriginFrames=0;
              const add=root=>{if(root&&!seen.has(root)&&roots.length<60){seen.add(root);roots.push(root);}};
              for(let pos=0;pos<roots.length&&scanned<18000;pos++){
                const root=roots[pos];
                try{
                  for(const frame of root.querySelectorAll('iframe')){try{if(frame.contentDocument){add(frame.contentDocument);frames++;}else crossOriginFrames++;}catch(error){crossOriginFrames++;}}
                  for(const host of root.querySelectorAll('*')){if(host.shadowRoot){add(host.shadowRoot);shadows++;}if(++scanned>=18000)break;}
                }catch(error){}
              }
              this.extraRoots=roots.slice(1);this.extraRootsAt=now;
              this.rootStats={shadows,frames,crossOriginFrames};
              return this.extraRoots;
            },
            output(includePanels=true) {
              const selectors=['ms-chat-turn .chat-turn-container.model','ms-chat-turn .chat-turn-container[class*="model"]','.chat-turn-container.model','ms-chat-turn .model-response','[data-role="model"]','[data-message-role="model"]','[data-testid*="model-output"]','[data-testid*="response"]'];
              const textSelector='ms-cmark-node.cmark-node,ms-cmark-node,[class*="cmark-node"],markdown-renderer,.markdown,.response-content';
              let modelTurns=0,cmarkNodes=0,rawNodes=0,count=0,candidateNodes=0,answer='',method='none',sourceRoot=document;
              this.responseRoot=null;
              const inspect=root=>{
                const checked=new Set();
                modelTurns+=root.querySelectorAll('ms-chat-turn').length;
                cmarkNodes+=root.querySelectorAll('ms-cmark-node').length;
                rawNodes+=root.querySelectorAll('.chat-turn-container.model').length;
                for(const selector of selectors){
                  const containers=root.querySelectorAll(selector);
                  const container=containers[containers.length-1];
                  if(!container||checked.has(container))continue;
                  checked.add(container);
                  const candidates=Array.from(container.querySelectorAll(textSelector)).filter(node=>this.isAnswerNode(node));
                  const membership=new Set(candidates);
                  candidateNodes+=candidates.length;
                  const output=candidates.filter(node=>{
                    // A parent-chain lookup replaces the quadratic all-pairs contains().
                    for(let ancestor=node.parentElement;ancestor&&ancestor!==container;ancestor=ancestor.parentElement)if(membership.has(ancestor))return false;
                    return true;
                  }).map(node=>String(node.innerText||node.textContent||'').trim()).filter(Boolean);
                  const value=(output.length?output.join('\\n'):this.cleanFallbackText(container)).trim();
                  if(value){answer=value;method=selector;count=containers.length;this.responseRoot=container;sourceRoot=root;return;}
                }
                const nodes=root.querySelectorAll('ms-cmark-node');
                for(let pos=nodes.length-1;pos>=0;pos--){
                  const node=nodes[pos],turn=node.closest?.('ms-chat-turn');
                  if(!turn||!this.isAnswerNode(node))continue;
                  const container=turn.querySelector('.chat-turn-container')||turn;
                  if(!/model/i.test(String(turn.className||'')+' '+String(container.className||'')))continue;
                  const value=this.cleanFallbackText(container);
                  if(value){answer=value;method='ms-cmark-node/model-turn';count=1;this.responseRoot=container;sourceRoot=root;return;}
                }
              };
              try{inspect(document);}catch(error){}
              const usedFallback=!answer;
              if(!answer)for(const root of this.discoverResponseRoots()){try{inspect(root);}catch(error){}if(answer)break;}
              const scope=this.responseRoot?.closest?.('ms-chat-turn')||this.responseRoot||sourceRoot;
              const thinkingSelectors='ms-thinking-content,[data-testid*="thinking-summary"],[data-testid*="thought-summary"],[aria-label*="Thinking summary"],[class*="thinking-summary"],[class*="thought-summary"],details[open][class*="think"],details[open][class*="thought"]';
              let thinkingSummary='';
              try{for(const node of scope.querySelectorAll(thinkingSelectors)){
                if(!node.getClientRects().length)continue;
                const turn=node.closest('ms-chat-turn');
                if(turn&&!/model/i.test(String(turn.className||'')+' '+String(turn.querySelector('.chat-turn-container')?.className||'')))continue;
                const value=String(node.innerText||'').trim();
                if(value.length>=40&&value!==answer&&!answer.includes(value))thinkingSummary=value.slice(0,18000);
              }}catch(error){}
              const stats=usedFallback?(this.rootStats||{}):{};
              this.readRoots=sourceRoot===document?[document]:[document,sourceRoot];
              return {text:answer,thinkingSummary,count,method,modelTurns,cmarkNodes,rawNodes,
                shadowRoots:stats.shadows||0,iframeRoots:stats.frames||0,crossOriginFrames:stats.crossOriginFrames||0,
                scanMode:usedFallback?'fallback':'direct',candidateNodes,collapsedBlocks:includePanels?this.panels(this.responseRoot).length:0};
            },
            stopGeneration() {
              if(!this.clicked)return {ok:false,reason:"not-submitted"};
              const controls=this.buttons(this.walk().elements).filter(e=>{
                if(!this.visible(e)||e.disabled||e.getAttribute?.("aria-disabled")==="true")return false;
                const labels=[e.getAttribute?.("aria-label"),e.getAttribute?.("title"),e.getAttribute?.("data-tooltip"),(e.textContent||"")];
                return labels.some(value=>/^(stop|stop generating|stop response|stop generation|dừng tạo phản hồi|dừng)$/i.test(String(value||"").trim()));
              });
              if(controls.length!==1)return {ok:false,reason:"ambiguous-or-missing-stop"};
              try{controls[0].click();return {ok:true};}catch(e){return {ok:false,reason:"click-failed"};}
            },
            snapshot(prefetched,light=false) {
              const out=prefetched||this.output();
              const selector='textarea,input[type="text"],[contenteditable="true"],[role="textbox"],.ProseMirror,[data-placeholder],button,[role="button"],input[type="submit"],[role="progressbar"],[aria-busy="true"],mat-spinner,.mat-mdc-progress-spinner';
              const a=light?{elements:[...new Set((this.readRoots||[document]).flatMap(root=>Array.from(root.querySelectorAll(selector))))],shadows:out.shadowRoots,frames:out.iframeRoots}:this.walk();
              const ed=this.editors(a.elements),btn=this.buttons(a.elements);
              const stop=btn.some(e=>{
                if(!this.visible(e)||e.disabled||e.getAttribute?.("aria-disabled")==="true")return false;
                if(e.closest?.('ms-run-settings,ms-right-side-panel,[class*="run-settings"],[class*="stop-sequence"]'))return false;
                const labels=[e.getAttribute?.("aria-label"),e.getAttribute?.("title"),e.getAttribute?.("data-tooltip"),(e.textContent||"")];
                return labels.some(value=>{
                  const v=String(value||"").replace(/\\s+/g," ").trim();
                  if(!v||/stop\\s+sequence/i.test(v))return false;
                  return /^(stop|stop_circle|stop\\s+stop|stop generating|stop response|stop generation|cancel|dừng tạo phản hồi|dừng)$/i.test(v);
                });
              });
              const loading=a.elements.filter(e=>e.matches?.('[role="progressbar"],[aria-busy="true"],mat-spinner,.mat-mdc-progress-spinner')&&this.visible(e)).length;
              const isGenerating=stop||loading>0;
              const login=/(accounts.google.com|signin|login)/i.test(location.hostname+location.pathname);
              return {
                path:location.pathname.slice(0,150), ready:document.readyState,
                editors:ed.length, visibleEditors:ed.filter(e=>this.visible(e)).length,
                buttons:btn.length, responseNodes:out.count, outputChars:out.text.length,
                modelTurns:out.modelTurns, cmarkNodes:out.cmarkNodes,
                rawModelNodes:out.rawNodes, responseMethod:out.method,
                responseIframes:out.iframeRoots, responseShadows:out.shadowRoots,
                collapsedBlocks:out.collapsedBlocks||0, scanMode:out.scanMode, candidateNodes:out.candidateNodes||0,
                inaccessibleFrames:out.crossOriginFrames,
                shadows:a.shadows, frames:a.frames, scanned:a.elements.length,
                busy:isGenerating, stopVisible:stop, loadingIndicators:loading,
                authGate:login, clicked:this.clicked,
                elapsedSinceClickMs:this.lastSubmitAt?Date.now()-this.lastSubmitAt:-1
              };
            },
            prepare(text) {
              const a=this.walk();
              const ed=this.editors(a.elements).filter(e=>this.visible(e)&&!e.disabled);
              const ranked=ed.map(e=>{
                const name=this.info(e);
                const score=/(prompt|message|type|chat|enter|nhập)/i.test(name)?12:0;
                return {e,score:score+(e.tagName==="TEXTAREA"?6:0)+(e.isContentEditable?4:0)};
              }).sort((x,y)=>y.score-x.score);
              if(!ranked.length)return {ok:false,error:"EDITOR_NOT_FOUND",snapshot:this.snapshot()};
              const el=ranked[0].e;
              const previous=this.output(a).text;
              try{
                el.focus();
                if(el.tagName==="TEXTAREA"||el.tagName==="INPUT"){
                  const proto=el.tagName==="TEXTAREA"?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;
                  const setter=Object.getOwnPropertyDescriptor(proto,"value")?.set;
                  if(setter)setter.call(el,text);else el.value=text;
                } else {
                  if(el.isContentEditable) {el.textContent=text;}
                  else {el.setAttribute("data-unsupported-editor","true");return {ok:false,error:"EDITOR_TYPE_UNSUPPORTED",snapshot:this.snapshot()};}
                }
                el.dispatchEvent(new InputEvent("input",{bubbles:true,inputType:"insertText",data:null}));
                el.dispatchEvent(new Event("change",{bubbles:true}));
                this.submitted=false;this.clicked=false;this.lastSubmitAt=0;this.finalState=null;this.lastReadText=undefined;this.lastReadThinking=undefined;this.extraRoots=null;this.readRoots=null;
                return {ok:true,before:previous,editorTag:el.tagName,editorEditable:el.isContentEditable,snapshot:this.snapshot()};
              }catch(e){return{ok:false,error:"EDITOR_INPUT_ERROR",errorName:String(e.name||"Error"),snapshot:this.snapshot()};}
            },
            submit() {
              const a=this.walk(), all=this.buttons(a.elements).filter(e=>this.visible(e)&&!e.disabled);
              const scored=all.map(e=>{
                const s=this.info(e);
                let score=0;
                if(/(^|[^a-z])(run|send|generate|submit|gửi|chạy)([^a-z]|$)/i.test(s))score+=20;
                if(/play_arrow|arrow_upward|send|run_prompt|sparkle/i.test(s))score+=15;
                if(/chat|prompt|model/i.test(s))score+=2;
                if(/stop|cancel|share|copy|save|delete|edit|settings|history/i.test(s))score-=50;
                return {e,score};
              }).filter(x=>x.score>=15).sort((x,y)=>y.score-x.score);
              if(!scored.length)return {ok:false,error:"SEND_BUTTON_NOT_FOUND",snapshot:this.snapshot()};
              try{
                const button=scored[0].e;
                button.click();
                this.submitted=true;this.clicked=true;this.lastSubmitAt=Date.now();
                return {ok:true,score:scored[0].score,candidates:scored.length,snapshot:this.snapshot()};
              }catch(e){return {ok:false,error:"SEND_CLICK_FAILED",snapshot:this.snapshot()};}
            },
            read(finalize=false,ack=this.readId) {
              const started=Date.now(),output=this.output(false),snap=this.snapshot(output,true);
              if(snap.busy)this.finalState=null;
              const final=finalize&&!snap.busy?this.finalResponse(output):{};
              const pending=final.finalStatus==='pending';
              const text=pending?(this.lastReadText??output.text):(final.text??output.text);
              const thought=pending?(this.lastReadThinking??""):(output.thinkingSummary||"");
              const synced=ack===(this.readId||0);
              const textUnchanged=synced&&text===this.lastReadText;
              const thinkingUnchanged=synced&&thought===this.lastReadThinking;
              this.readId=(this.readId||0)+1;
              this.lastReadText=text;this.lastReadThinking=thought;
              const {text:verifiedText,...finalMeta}=final;
              return {...snap,...finalMeta,readId:this.readId,textUnchanged,thinkingUnchanged,
                ...(textUnchanged?{}:{text}),...(thinkingUnchanged?{}:{thinkingSummary:thought}),
                readMs:Date.now()-started};
            }
          };
          window.__STS_AI_TEXT_V2__=S;
          return "installed";
        })()
        """;

    static final String THINKING_OPEN_JS = AiStudioThinkingPageScripts.THINKING_OPEN_JS;
    static final String THINKING_OPTIONS_JS = AiStudioThinkingPageScripts.THINKING_OPTIONS_JS;
    static final String THINKING_SELECT_JS = AiStudioThinkingPageScripts.THINKING_SELECT_JS;
    static final String THINKING_VERIFY_JS = AiStudioThinkingPageScripts.THINKING_VERIFY_JS;
    static final String THINKING_DISMISS_JS = AiStudioThinkingPageScripts.THINKING_DISMISS_JS;
    static final String THINKING_MODEL_READY_JS = AiStudioThinkingPageScripts.THINKING_MODEL_READY_JS;

    static final String NEW_CHAT_READINESS_JS = """
        JSON.stringify((function(){
          try{
            var h=location.hostname;
            var p=location.pathname;
            var n=document.querySelectorAll('textarea,[contenteditable="true"],[role="textbox"]');
            var turns=document.querySelectorAll('ms-chat-turn .chat-turn-container.model,.chat-turn-container.model').length;
            return {
              ok:h==='aistudio.google.com'&&(p.indexOf('/prompts/new_chat')===0||/^\\/u\\/\\d+\\/prompts\\/new_chat/.test(p))&&n.length>0&&turns===0,
              host:h,path:p,editors:n.length,oldModelTurns:turns,ready:document.readyState
            };
          }catch(e){return {ok:false,errorName:String(e.name)}}
        })())
        """;

    static final String RUN_SETTINGS_EXPAND_JS = """
        JSON.stringify((function(){
          for(const b of document.querySelectorAll('button,[role=button],[aria-expanded]')){
            const s=((b.getAttribute('aria-label')||'')+' '+(b.textContent||'')).toLowerCase();
            if(/run settings|advanced settings|generation settings/.test(s)&&b.getClientRects().length&&b.getAttribute('aria-expanded')!=='true'){
              b.click();return {ok:true};
            }
          }
          return {ok:false};
        })())
        """;
}
