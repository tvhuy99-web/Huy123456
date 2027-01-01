package com.jiuguan.sillytavern.aistudio;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewDatabase;
import android.webkit.ValueCallback;
import android.view.ViewGroup;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

final class AiStudioWebViewPolicy {
    static final String ORIGIN = AiStudioOrigin.ORIGIN;
    private static final String CLEAR_STORAGE_JS = "(() => {"
        + "try { sessionStorage.clear(); } catch {}"
        + "try { localStorage.clear(); } catch {}"
        + "try { if (self.caches && caches.keys) caches.keys().then(keys => keys.forEach(k => caches.delete(k))); } catch {}"
        + "try { if (navigator.serviceWorker && navigator.serviceWorker.getRegistrations) navigator.serviceWorker.getRegistrations().then(regs => regs.forEach(r => r.unregister())); } catch {}"
        + "})()";

    private AiStudioWebViewPolicy() {}
    @SuppressLint("SetJavaScriptEnabled")
    static void configure(WebView view, boolean catalog) {
        WebSettings settings = view.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(true);
        if (catalog) {
            settings.setDatabaseEnabled(true);
            settings.setLoadsImagesAutomatically(false);
            settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        }
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true);
    }
    static void evaluate(WebView view, String expression, ValueCallback<String> callback) {
        if (!isStudioView(view)) {
            callback.onReceiveValue(null);
            return;
        }

        String guarded = "(location.origin === '" + ORIGIN + "' ? (" + expression + ") : null)";
        try {
            view.evaluateJavascript(guarded, result -> callback.onReceiveValue(
                isStudioView(view) ? result : null));
        } catch (IllegalStateException gone) { callback.onReceiveValue(null); }
    }
    private static boolean isStudioView(WebView view) {
        try { return view != null && AiStudioOrigin.isStudioUrl(view.getUrl()); }
        catch (RuntimeException gone) { return false; }
    }
    static void clearWebViewInstance(WebView view) {
        if (view == null) return;
        try { view.stopLoading(); } catch (RuntimeException ignored) {}
        try {
            if (AiStudioOrigin.isClearableGoogleOrigin(view.getUrl())) {
                view.evaluateJavascript(CLEAR_STORAGE_JS, null);
            }
        } catch (RuntimeException ignored) {}
        try { view.clearCache(true); } catch (RuntimeException ignored) {}
        try { view.clearHistory(); } catch (RuntimeException ignored) {}
        try { view.clearFormData(); } catch (RuntimeException ignored) {}
        try { view.clearMatches(); } catch (RuntimeException ignored) {}
        try { view.clearSslPreferences(); } catch (RuntimeException ignored) {}
    }
    static void clearGoogleSiteData(Activity activity, Context context, boolean cacheAlreadyCleared, Runnable onComplete) {
        if (!cacheAlreadyCleared && activity != null) {
            WebView temp = null;
            try {
                temp = new WebView(activity);
                temp.clearCache(true);
                temp.clearHistory();
                temp.clearFormData();
                temp.clearSslPreferences();
            } catch (RuntimeException ignored) {
            } finally {
                destroy(temp);
            }
        }
        if (context != null) {
            try {
                WebViewDatabase db = WebViewDatabase.getInstance(context);
                if (db != null) {
                    db.clearFormData();
                    db.clearHttpAuthUsernamePassword();
                }
            } catch (RuntimeException ignored) {}
        }
        Handler mainHandler = new Handler(Looper.getMainLooper());
        AtomicBoolean completed = new AtomicBoolean(false);
        AtomicInteger remaining = new AtomicInteger(2);
        Runnable finish = () -> {
            if (completed.compareAndSet(false, true) && onComplete != null) {
                mainHandler.post(onComplete);
            }
        };
        Runnable stepDone = () -> {
            if (remaining.decrementAndGet() <= 0) finish.run();
        };
        mainHandler.postDelayed(finish, 5_000L);
        try {
            WebStorage storage = WebStorage.getInstance();
            for (String origin : AiStudioOrigin.GOOGLE_SITE_ORIGINS) {
                storage.deleteOrigin(origin);
            }
            storage.getOrigins(origins -> {
                try {
                    if (origins != null) {
                        for (Object key : origins.keySet()) {
                            String origin = key == null ? null : String.valueOf(key);
                            if (AiStudioOrigin.isClearableGoogleOrigin(origin)) {
                                storage.deleteOrigin(origin);
                            }
                        }
                    }
                } catch (RuntimeException ignored) {
                } finally {
                    stepDone.run();
                }
            });
        } catch (RuntimeException ignored) {
            stepDone.run();
        }
        try {
            CookieManager cookies = CookieManager.getInstance();
            cookies.removeSessionCookies(null);
            cookies.removeAllCookies(ignored -> {
                try { cookies.flush(); } catch (RuntimeException ignoredFlush) {}
                stepDone.run();
            });
        } catch (RuntimeException ignored) {
            stepDone.run();
        }
    }
    static void destroy(WebView view) {
        if (view == null) return;
        if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
        try { view.stopLoading(); } catch (RuntimeException ignored) {}
        view.destroy();
    }
}
