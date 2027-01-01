package com.jiuguan.sillytavern.aistudio;

/** Model-specific thinking controls for the AI Studio WebView. */
final class AiStudioThinkingPageScripts {
    private static final String THINKING_HELPERS_JS = """
          const visible=el=>!!el&&el.getClientRects().length>0;
          const normalize=value=>String(value||'').normalize('NFKC').toLowerCase().replace(/[-_]+/g,' ').replace(/\\s+/g,' ').trim();
          const semantic=/thinking\\s*(?:level|mode|budget)|reasoning\\s*effort|mức suy nghĩ/i;
          const controls='button,[role="combobox"],mat-select,[role="button"],select';
          const optionSelector='mat-option,[role="option"],[role="menuitemradio"],[role="radio"],[role="menuitem"]';
          const popupSelector='[role="listbox"],[role="menu"],.cdk-overlay-pane,.mat-mdc-select-panel,.mat-select-panel';
          const description=el=>[el.getAttribute('aria-label'),el.getAttribute('title'),el.getAttribute('data-testid'),(el.textContent||'').trim().slice(0,120)].filter(Boolean).join(' ');
          const findControl=()=>{
            const nodes=Array.from(document.querySelectorAll(controls)).filter(visible);
            return nodes.find(el=>semantic.test(description(el)))||
              nodes.find(el=>{const id=el.getAttribute('aria-labelledby');
                return id&&id.split(/\\s+/).some(key=>semantic.test(document.getElementById(key)?.textContent||''));})||
              Array.from(document.querySelectorAll('label,[aria-label]')).filter(visible).filter(el=>semantic.test(description(el)))
                .map(el=>document.getElementById(el.getAttribute('for')||'')||el.querySelector(controls)||el.parentElement?.querySelector(controls))
                .find(el=>visible(el)&&el.matches(controls));
          };
          const label=el=>{
            const inner=el.querySelector?.('.mat-mdc-option-text,.mat-option-text,.mdc-list-item__primary-text,[data-label]');
            return String(inner?.innerText||inner?.textContent||el.innerText||el.textContent||el.getAttribute('aria-label')||'')
              .trim().split(/\\r?\\n/)[0].trim().slice(0,100);
          };
          const disabled=el=>el.disabled||el.getAttribute('aria-disabled')==='true'||el.hasAttribute('disabled');
          const getOptions=()=>{
            const state=window.__STS_THINKING_CONTROL__;
            const trigger=state?.trigger;
            if(!trigger||!trigger.isConnected)return [];
            if(trigger.tagName==='SELECT')return Array.from(trigger.options).filter(el=>!disabled(el));
            const ids=[trigger.getAttribute('aria-controls'),trigger.getAttribute('aria-owns')].filter(Boolean).join(' ').split(/\\s+/);
            const panels=ids.map(id=>document.getElementById(id)).filter(visible);
            if(!panels.length)panels.push(...Array.from(document.querySelectorAll(popupSelector))
              .filter(el=>visible(el)&&!state.beforePanels.has(el)));
            let found=panels.flatMap(panel=>Array.from(panel.querySelectorAll(optionSelector)));
            if(!found.length&&panels.length)found=panels.flatMap(panel=>Array.from(panel.querySelectorAll('button')));
            if(!found.length&&!panels.length)found=Array.from(document.querySelectorAll(optionSelector))
              .filter(el=>!state.before.has(el));
            return found.filter(el=>visible(el)&&!disabled(el)&&label(el));
          };
          const optionValue=el=>normalize(label(el));
        """;

    static final String THINKING_OPEN_JS = """
        JSON.stringify((function(){

        """ + THINKING_HELPERS_JS + """

          try{

            const trigger=findControl();
            if(!trigger||disabled(trigger))return {ok:false,reason:'thinking-control-not-visible'};
            const before=new Set(Array.from(document.querySelectorAll(optionSelector)).filter(visible));
            const expanded=trigger.getAttribute('aria-expanded')==='true';
            const beforePanels=new Set(Array.from(document.querySelectorAll(popupSelector)).filter(visible));
            window.__STS_THINKING_CONTROL__={trigger,before:expanded?new Set():before,beforePanels:expanded?new Set():beforePanels};
            if(trigger.tagName!=='SELECT'&&trigger.getAttribute('aria-expanded')!=='true')trigger.click();
            return {ok:true,label:description(trigger).slice(0,90)};
          }catch(e){return {ok:false,reason:String(e.name||"exception")};}
        })())
        """;

    static final String THINKING_OPTIONS_JS = """
        JSON.stringify((function(){

        """ + THINKING_HELPERS_JS + """

          try{

            const options=Array.from(new Map(getOptions().map(el=>[optionValue(el),{value:optionValue(el),label:label(el)}])).values())
              .filter(option=>option.value&&option.value!=='default');
            return {ok:options.length>0,options};
          }catch(e){return {ok:false,reason:String(e.name||"exception")};}
        })())
        """;

    static final String THINKING_SELECT_JS = """
        JSON.stringify((function(level){

        """ + THINKING_HELPERS_JS + """

          try{

            const options=getOptions();
            const requested=normalize(level);
            const option=options.find(el=>optionValue(el)===requested);
            if(!option)return {ok:false,reason:options.length?'not-supported':'options-unreadable'};
            const trigger=window.__STS_THINKING_CONTROL__.trigger;
            if(trigger.tagName==='SELECT'){
              trigger.value=option.value;
              trigger.dispatchEvent(new Event('input',{bubbles:true}));
              trigger.dispatchEvent(new Event('change',{bubbles:true}));
            }else option.click();
            return {ok:true,choice:label(option)};
          }catch(e){return {ok:false,reason:String(e.name||"exception")};}
        })(__STS_LEVEL__))
        """;

    static final String THINKING_VERIFY_JS = """
        JSON.stringify((function(level){

        """ + THINKING_HELPERS_JS + """

          try{

            const saved=window.__STS_THINKING_CONTROL__?.trigger;
            const trigger=saved?.isConnected?saved:findControl();
            const requested=normalize(level);
            if(!trigger)return {ok:false,reason:'control-missing'};
            if(trigger.tagName==='SELECT'){
              const selected=trigger.selectedOptions[0];
              return {ok:!!selected&&optionValue(selected)===requested,evidence:'selected-control'};
            }
            // Match a complete selected label, never a substring (High != Extra High).
            const strip=value=>normalize(String(value||'').replace(/^\\s*(?:thinking\\s*(?:level|mode|budget)|reasoning\\s*effort|mức suy nghĩ)\\s*[:：-]?\\s*/i,''));
            const currentValue=trigger.querySelector?.('.mat-mdc-select-value-text,.mat-select-value-text,[data-selected-value]');
            const values=[currentValue?.innerText,currentValue?.textContent,trigger.getAttribute('aria-valuetext'),trigger.innerText,trigger.textContent,trigger.getAttribute('aria-label')];
            const actual=values.map(strip).find(Boolean);
            if(actual===requested)return {ok:true,evidence:'thinking-summary'};
            for(const option of getOptions()){
              if(optionValue(option)===requested&&(option.getAttribute('aria-selected')==='true'||option.getAttribute('aria-checked')==='true'||option.getAttribute('data-state')==='checked'))
                return {ok:true,evidence:'selected-control'};
            }
            return {ok:false,reason:'no-selected-state'};
          }catch(e){return {ok:false,reason:String(e.name||"exception")};}
        })(__STS_LEVEL__))
        """;

    static final String THINKING_DISMISS_JS = """
        JSON.stringify((function(){
          const trigger=window.__STS_THINKING_CONTROL__?.trigger;
          if(trigger?.isConnected&&trigger.getAttribute('aria-expanded')==='true')trigger.click();
          else if(trigger?.isConnected)trigger.dispatchEvent(new KeyboardEvent('keydown',{key:'Escape',code:'Escape',bubbles:true}));
          return {ok:true};
        })())
        """;

    static final String THINKING_MODEL_READY_JS = """
        JSON.stringify((function(model){
          const p=location.pathname;
          if(!(/^(?:\\/u\\/\\d+)?\\/prompts\\/new_chat/.test(p))||!document.querySelector('textarea,[contenteditable="true"],[role="textbox"]'))return {ok:false};
          const id=new URLSearchParams(location.search).get('model')||'';
          // The separate catalog page must be the requested model's new chat, not an older result.
          const selected=Array.from(document.querySelectorAll('mat-select,[role="combobox"],button,[data-model-id]'))
            .filter(el=>el.getClientRects().length)
            .some(el=>[el.getAttribute('data-model-id'),el.getAttribute('value'),el.getAttribute('title'),el.getAttribute('aria-label'),(el.innerText||'').trim()]
              .some(text=>String(text||'').trim().replace(/^models[/]/,'')===model));
          return {ok:!model||id===model||selected};
        })(__STS_MODEL__))
        """;

}
