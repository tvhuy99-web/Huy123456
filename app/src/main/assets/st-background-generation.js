/*
 * Android-only generation lifecycle bridge.
 * The WebView still owns the native SillyTavern chat/network request; the
 * Android foreground service holds a bounded CPU wake lock while it runs.
 */
(() => {
    'use strict';
    if (window.__stBackgroundGenerationInstalled) return;
    window.__stBackgroundGenerationInstalled = true;
    if (!window.STAndroidGeneration?.setActive) return;

    let generating = false;
    let lastHeartbeat = 0;
    let lastTokenAt = 0;
    let idleChecks = 0;
    let watchdogTimer = null;

    const isStopButtonVisible = () => {
        const btn = document.getElementById('mes_stop');
        if (!btn) return false;
        if (btn.offsetParent === null) return false;
        try {
            return window.getComputedStyle(btn).display !== 'none';
        } catch {
            return false;
        }
    };

    const stopWatchdog = () => {
        if (watchdogTimer !== null) {
            clearInterval(watchdogTimer);
            watchdogTimer = null;
        }
        idleChecks = 0;
    };

    const startWatchdog = () => {
        stopWatchdog();
        watchdogTimer = setInterval(() => {
            if (!generating) {
                stopWatchdog();
                return;
            }
            const now = Date.now();
            if (isStopButtonVisible() || now - lastTokenAt < 5000) {
                idleChecks = 0;
                return;
            }
            idleChecks += 1;
            if (idleChecks >= 2) {
                notify(false);
            }
        }, 3000);
    };

    const notify = (active, force = false) => {
        const now = Date.now();
        if (generating === active && !(active && force && now - lastHeartbeat >= 45000)) {
            return;
        }
        generating = active;
        if (active) {
            lastHeartbeat = now;
            if (!force) {
                lastTokenAt = now;
                startWatchdog();
            }
        } else {
            stopWatchdog();
        }
        try {
            window.STAndroidGeneration.setActive(active);
        } catch (error) {
            console.warn('[Background generation] Native bridge unavailable', error);
        }
    };

    import(new URL('script.js', document.baseURI).href).then(api => {
        const source = api.eventSource;
        const events = api.event_types;
        if (!source?.on || !events) return;
        source.on(events.GENERATION_STARTED, () => notify(true));
        source.on(events.GENERATION_ENDED, () => notify(false));
        source.on(events.GENERATION_STOPPED, () => notify(false));
        if (events.STREAM_TOKEN_RECEIVED) {
            source.on(events.STREAM_TOKEN_RECEIVED, () => {
                if (!generating) return;
                lastTokenAt = Date.now();
                idleChecks = 0;
                notify(true, true);
            });
        }
        window.addEventListener('pagehide', () => notify(false));
    }).catch(error => console.error(
        '[Background generation] SillyTavern events unavailable', error
    ));
})();
