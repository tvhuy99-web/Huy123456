package com.jiuguan.sillytavern.aistudio;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.http.SslError;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.UUID;
import java.util.function.Consumer;

@CapacitorPlugin(name = "GeminiWebText")
public class GeminiWebTextPlugin extends Plugin {
    private static final long GENERATION_MS = 600_000L, PAGE_MS = 45_000L, POLL_MS = 200L;
    static final long PICKER_MS = 12_000L;
    private static final int CHUNK_SIZE = 20_000;
    private static final String PREFS_NAME = "gemini_web_page_preferences";
    private static final String PREFS_SHOW_PAGE = "show_gemini_web_page";
    private final GeminiWebJournal journal = new GeminiWebJournal();
    private final GeminiWebPicker picker = new GeminiWebPicker(this);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WebView view;
    private AiStudioPanel panel;
    private boolean visible, loaded, destroyed;
    private boolean foregroundStarted;
    private String foregroundToken;
    private Job active;
    private final NativeRequestLedger cancelled = new NativeRequestLedger();

    static final class Job {
        final PluginCall call;
        final String id, prompt, model, thinking, mode;
        final long started = SystemClock.elapsedRealtime();
        String stage = "START", lastDetail = "";
        int attempts;
        boolean temporaryClicked, modeClicked;
        final boolean catalog;
        final GeminiWebCompletionGate gate = new GeminiWebCompletionGate();
        boolean submitted;
        String last = "";
        String lastReasoning = "";
        Runnable watchdog;
        Job(PluginCall call, boolean catalog) {
            this.call = call;
            this.catalog = catalog;
            id = call.getString("requestId", "");
            prompt = call.getString("prompt", "");
            model = call.getString("model", "auto");
            thinking = call.getString("thinkingLevel", "default");
            mode = call.getString("webMode", "chat");
        }
        boolean requiresTemporary() {
            return "chat".equals(mode);
        }
    }

    private boolean readSavedVisibility() {
        Context context = getContext();
        if (context == null) return visible;
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREFS_SHOW_PAGE, false);
    }

    private void saveVisibility(boolean show) {
        Context context = getContext();
        if (context == null) return;
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(PREFS_SHOW_PAGE, show).apply();
    }

    private void startForeground(Job j) {
        if (j.catalog) return;
        Context context = getContext();
        if (context == null) return;
        try {
            foregroundToken = UUID.randomUUID().toString();
            Intent intent = AiStudioGenerationService.startIntent(context, foregroundToken, "Gemini Web");
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
            else context.startService(intent);
            foregroundStarted = true;
            Activity activity = getActivity();
            if (activity != null && Build.VERSION.SDK_INT >= 33 &&
                activity.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                if (!prefs.getBoolean("notifications_asked", false)) {
                    prefs.edit().putBoolean("notifications_asked", true).apply();
                    activity.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 4089);
                }
            }
        } catch (Exception ignored) {
            AiStudioGenerationService.finish(context, foregroundToken, false);
            foregroundToken = null;
            foregroundStarted = false;
        }
    }

    private void stopForeground(boolean success) {
        if (!foregroundStarted) return;
        Context context = getContext();
        if (context != null) AiStudioGenerationService.finish(context, foregroundToken, success);
        foregroundToken = null;
        foregroundStarted = false;
    }

    private void ui(PluginCall call, Runnable work) {
        Activity activity = getActivity();
        if (activity == null) { call.reject("GEMINI_WEB_SESSION_CLOSED"); return; }
        activity.runOnUiThread(() -> {
            if (destroyed || activity.isDestroyed()) { call.reject("GEMINI_WEB_SESSION_CLOSED"); return; }
            try { work.run(); } catch (RuntimeException error) {
                if (active != null && active.call == call) fail(active, "GEMINI_WEB_NATIVE_ERROR");
                else call.reject("GEMINI_WEB_NATIVE_ERROR");
            }
        });
    }

    void presentation(boolean show) {
        visible = show;
        saveVisibility(show);
        if (panel != null) panel.present(show);
        JSObject event = new JSObject();
        event.put("visible", show);
        notifyListeners("pageVisibilityChanged", event);
    }

    private void ensureView() {
        if (view != null) return;
        visible = readSavedVisibility();
        view = new WebView(getActivity()) {
            @Override protected void onWindowVisibilityChanged(int visibility) {
                super.onWindowVisibilityChanged(active != null ? View.VISIBLE : visibility);
            }
        };
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        }
        AiStudioWebViewPolicy.configure(view, false);
        view.getSettings().setJavaScriptCanOpenWindowsAutomatically(false);
        view.getSettings().setSupportMultipleWindows(false);
        view.setWebChromeClient(new WebChromeClient());
        view.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest request) {
                return request.isForMainFrame() && !GeminiWebOrigin.allowed(request.getUrl().toString());
            }
            @Override public void onPageStarted(WebView w, String url, Bitmap icon) {
                if (w != view) return;
                loaded = false;
                if (active != null && active.submitted && !GeminiWebOrigin.isGemini(url)) {
                    fail(active, "GEMINI_WEB_PAGE_CHANGED");
                }
            }
            @Override public void onPageFinished(WebView w, String url) {
                if (w != view || !url.equals(w.getUrl())) return;
                loaded = GeminiWebOrigin.isGemini(url);
                CookieManager.getInstance().flush();
                if (loaded) evaluate("probe()", ignored -> {});
            }
            @Override public void onReceivedSslError(WebView w, SslErrorHandler h, SslError e) {
                h.cancel();
                if (active != null) fail(active, "GEMINI_WEB_SSL_ERROR");
            }
            @Override public boolean onRenderProcessGone(WebView w, RenderProcessGoneDetail detail) {
                if (w == view) { if (active != null) fail(active, "GEMINI_WEB_RENDER_PROCESS_GONE"); release(); }
                return true;
            }
        });
        panel = new AiStudioPanel(getActivity(), view, () -> presentation(false), "Ẩn Gemini Web");
        if (!panel.attach()) throw new IllegalStateException("No content root");
        presentation(visible);
        view.onResume();
        view.resumeTimers();
        view.loadUrl(GeminiWebOrigin.HOME);
    }

    void evaluate(String method, ValueCallback<String> result) {
        WebView current = view;
        if (current == null || !GeminiWebOrigin.isGemini(current.getUrl())) { result.onReceiveValue(null); return; }
        String code = "(() => { if(location.origin !== 'https://gemini.google.com') return null; "
            + GeminiWebPageScripts.INSTALL + "; return window.__stsGeminiWeb." + method + "; })()";
        try {
            current.evaluateJavascript(code, raw -> result.onReceiveValue(
                current == view && GeminiWebOrigin.isGemini(current.getUrl()) ? raw : null));
        } catch (RuntimeException gone) {
            result.onReceiveValue(null);
        }
    }

    private JSONObject object(String raw) { try { return new JSONObject(raw); } catch (Exception invalid) { return new JSONObject(); } }
    JSONArray array(String raw) { try { return new JSONArray(raw); } catch (Exception invalid) { return new JSONArray(); } }
    boolean owns(Job j) { return !destroyed && active == j; }
    void eval(Job j, String method, Consumer<JSONObject> callback) {
        if (!owns(j)) return;
        evaluate(method, raw -> { if (owns(j)) callback.accept(object(raw)); });
    }
    void later(Job j, long ms, Runnable task) { handler.postDelayed(() -> { if (owns(j)) task.run(); }, ms); }
    String quote(String value) { return JSONObject.quote(value); }
    private void clear(Job j) {
        if (j.watchdog != null) handler.removeCallbacks(j.watchdog);
        if (active == j) active = null;
    }

    void trace(Job j, String stage, JSONObject details) {
        if (j != null) {
            journal.trace(j, stage, details);
            JSObject ev = new JSObject();
            String st = stage == null ? "TRACE" : stage;
            ev.put("level", (st.contains("FAIL") || st.contains("ERROR") || st.contains("TIMEOUT")) ? "error" : "info");
            ev.put("stage", st);
            ev.put("requestId", j.id == null ? "" : j.id);
            ev.put("message", st);
            if (details != null) ev.put("details", details);
            notifyListeners("diagnostic", ev);
        }
    }

    JSONObject detail(String key, String value) {
        JSONObject obj = new JSONObject();
        try { obj.put(key, value); } catch (Exception ignored) {}
        return obj;
    }

    @PluginMethod public void getDiagnostics(PluginCall call) {
        ui(call, () -> {
            String id = call.getString("requestId", "");
            JSONArray entries = journal.entries(id);
            JSObject result = new JSObject();
            result.put("entries", entries);
            call.resolve(result);
        });
    }

    @PluginMethod public void clearDiagnostics(PluginCall call) {
        ui(call, () -> { journal.clear(); call.resolve(); });
    }

    void fail(Job j, String error) {
        if (active != j) return;
        String failedStage = j.stage;
        trace(j, "FAILED", detail("reason", error + " | stage=" + failedStage));
        clear(j);
        stopForeground(false);
        if (view != null) {
            if (!j.catalog) evaluate("cancel(" + quote(j.id) + ")", ignored -> {});
            evaluate("close()", ignored -> {});
        }
        j.call.reject(error + " [" + failedStage + "; " + j.mode + "; " + j.id + "]");
    }

    void success(Job j, JSObject result) {
        if (!owns(j)) return;
        trace(j, "COMPLETED", detail("result", j.catalog ? "catalog" : "text"));
        clear(j);
        stopForeground(true);
        j.call.resolve(result);
    }

    @PluginMethod public void openSession(PluginCall call) {
        ui(call, () -> {
            ensureView();
            presentation(true);
            JSObject r = new JSObject();
            r.put("opened", true);
            call.resolve(r);
        });
    }

    @PluginMethod public void clearSiteData(PluginCall call) {
        ui(call, () -> {
            if (active != null) {
                call.reject("GEMINI_WEB_BUSY: Một yêu cầu Gemini Web khác đang chạy.");
                return;
            }
            boolean hadView = view != null;
            if (view != null) {
                AiStudioWebViewPolicy.clearWebViewInstance(view);
            }
            release();
            visible = false;
            saveVisibility(false);
            JSObject visibilityEvent = new JSObject();
            visibilityEvent.put("visible", false);
            notifyListeners("pageVisibilityChanged", visibilityEvent);
            journal.clear();
            AiStudioWebViewPolicy.clearGoogleSiteData(getActivity(), getContext(), hadView, () -> {
                if (destroyed) {
                    call.reject("GEMINI_WEB_SESSION_CLOSED");
                    return;
                }
                JSObject r = new JSObject();
                r.put("cleared", true);
                call.resolve(r);
            });
        });
    }

    @PluginMethod public void getVisibility(PluginCall call) {
        ui(call, () -> {
            visible = readSavedVisibility();
            JSObject r = new JSObject();
            r.put("visible", visible);
            call.resolve(r);
        });
    }

    @PluginMethod public void setVisibility(PluginCall call) {
        ui(call, () -> {
            ensureView();
            presentation(Boolean.TRUE.equals(call.getBoolean("visible", false)));
            JSObject r = new JSObject();
            r.put("visible", visible);
            call.resolve(r);
        });
    }

    @PluginMethod public void listModels(PluginCall call) { ui(call, () -> begin(call, true)); }
    @PluginMethod public void generate(PluginCall call) { ui(call, () -> begin(call, false)); }

    private void begin(PluginCall call, boolean catalog) {
        if (active != null) { call.reject("GEMINI_WEB_BUSY: Một yêu cầu Gemini Web khác đang chạy."); return; }
        Job j = new Job(call, catalog);
        if (!NativeRequestLedger.valid(j.id) || !j.mode.matches("chat|task") || (!catalog && (j.prompt.isBlank() || j.prompt.length() > 2_000_000 ||
            !j.model.matches("auto|default|gemini-[a-z0-9._-]{1,120}") ||
            !j.thinking.matches("default|low|medium|high|standard|extended")))) {
            call.reject("GEMINI_WEB_INVALID_REQUEST");
            return;
        }
        if (!catalog && cancelled.isCancelled(j.id)) { call.reject("GEMINI_WEB_CANCELLED"); return; }
        active = j;
        trace(j, "START", detail("temporary", j.requiresTemporary() ? "required" : "not-applicable"));
        startForeground(j);
        j.watchdog = () -> fail(j, "GEMINI_WEB_TIMEOUT: Hết thời gian chờ Gemini Web.");
        handler.postDelayed(j.watchdog, catalog ? 120_000L : GENERATION_MS + PAGE_MS + 9 * PICKER_MS);
        boolean existed = view != null;
        ensureView();
        if (view != null) { view.onResume(); view.resumeTimers(); }
        if (existed) {
            loaded = false;
            view.loadUrl(GeminiWebOrigin.HOME);
        }
        waitPage(j, SystemClock.elapsedRealtime() + PAGE_MS);
    }

    private void waitPage(Job j, long deadline) {
        if (!owns(j)) return;
        if (GeminiWebOrigin.isLogin(view.getUrl())) {
            presentation(true);
            fail(j, "GEMINI_WEB_LOGIN_REQUIRED: Đăng nhập Google trên trang Gemini rồi thử lại.");
            return;
        }
        if (SystemClock.elapsedRealtime() >= deadline) {
            presentation(true);
            fail(j, "GEMINI_WEB_NOT_READY: Mở trang Gemini Web để kiểm tra đăng nhập.");
            return;
        }
        if (!loaded) { later(j, 350, () -> waitPage(j, deadline)); return; }
        eval(j, "probe()", probe -> {
            trace(j, "PAGE_READY", probe);
            if (probe.optBoolean("ready") && probe.optBoolean("fresh")) {
                if (j.requiresTemporary()) picker.temporary(j, SystemClock.elapsedRealtime() + PICKER_MS * 2);
                else picker.mode(j, SystemClock.elapsedRealtime() + PICKER_MS * 2);
            } else later(j, 350, () -> waitPage(j, deadline));
        });
    }

    void transferPromptChunk(Job j, int offset) {
        if (!owns(j)) return;
        if (offset < j.prompt.length()) {
            int end = Math.min(offset + CHUNK_SIZE, j.prompt.length());
            if (end < j.prompt.length() && Character.isHighSurrogate(j.prompt.charAt(end - 1))) end--;
            final int next = end;
            String chunk = j.prompt.substring(offset, end);
            eval(j, "appendPromptChunk(" + quote(chunk) + "," + (offset == 0 ? "true" : "false") + ")", result -> {
                if (!result.optBoolean("ok", false) || result.optInt("length", -1) != next) {
                    trace(j, "INPUT_TRANSFER_FAILED", detail("confirmed", String.valueOf(result.optInt("length", -1))));
                    fail(j, "GEMINI_WEB_INPUT_TRANSFER_FAILED");
                    return;
                }
                transferPromptChunk(j, next);
            });
            return;
        }
        trace(j, "INPUT_TRANSFER_COMPLETE", detail("promptChars", String.valueOf(j.prompt.length())));
        prepare(j);
    }

    private void prepare(Job j) {
        eval(j, "prepareBuffered(" + quote(j.id) + "," + quote(j.mode) + "," + quote(j.model) + "," + quote(j.thinking) + ")", prepared -> {
            trace(j, "PREPARE", prepared);
            if (!prepared.optBoolean("ok")) { fail(j, "GEMINI_WEB_INPUT_NOT_READY"); return; }
            later(j, 350, () -> eval(j, "send(" + quote(j.id) + ")", sent -> {
                trace(j, "SEND", sent);
                if (!sent.optBoolean("ok")) { fail(j, "GEMINI_WEB_SEND_UNCONFIRMED"); return; }
                j.submitted = true;
                later(j, POLL_MS, () -> poll(j, SystemClock.elapsedRealtime() + GENERATION_MS));
            }));
        });
    }

    private void poll(Job j, long deadline) {
        if (!owns(j)) return;
        if (SystemClock.elapsedRealtime() >= deadline) { fail(j, "GEMINI_WEB_TIMEOUT: Gemini chưa hoàn tất phản hồi."); return; }
        eval(j, "poll(" + quote(j.id) + ")", result -> {
            JSONObject status = new JSONObject();
            try {
                status.put("busy", result.optBoolean("busy"));
                status.put("done", result.optBoolean("done"));
                status.put("networkDone", result.optBoolean("networkDone"));
                status.put("domDone", result.optBoolean("domDone"));
                status.put("responseSeen", !result.optString("text", "").isBlank());
                status.put("responseSource", result.optString("responseSource", "none"));
                status.put("lineBreaks", result.optInt("lineBreaks", 0));
                status.put("paragraphBreaks", result.optInt("paragraphBreaks", 0));
                status.put("error", result.optString("error", ""));
            } catch (Exception ignored) {}
            trace(j, "POLL_STATUS", status);
            if (!j.id.equals(result.optString("id")) || result.optBoolean("cancelled") || !result.optString("error").isEmpty()) {
                fail(j, "GEMINI_WEB_RESPONSE_INTERRUPTED");
                return;
            }
            String text = result.optString("text", "");
            String reasoning = result.optString("reasoning", "");
            if (j.last.isBlank() && !text.isBlank()) trace(j, "FIRST_DATA", detail("length", String.valueOf(text.length())));
            boolean textChanged = !text.isBlank() && !text.equals(j.last);
            boolean reasoningChanged = !reasoning.isEmpty() && !reasoning.equals(j.lastReasoning);
            if (textChanged || reasoningChanged) {
                if (!text.isBlank()) j.last = text;
                if (!reasoning.isEmpty()) j.lastReasoning = reasoning;
                JSObject event = new JSObject();
                event.put("requestId", j.id);
                event.put("text", j.last);
                event.put("replace", true);
                if (!j.lastReasoning.isEmpty()) {
                    event.put("reasoning", j.lastReasoning);
                    event.put("replaceReasoning", true);
                }
                notifyListeners("textProgress", event);
            }
            if (j.gate.accept(text, result.optBoolean("busy"), result.optBoolean("done"))) {
                trace(j, "RESPONSE_CONFIRMED", detail("length", String.valueOf(text.length())));
                eval(j, "complete(" + quote(j.id) + ")", ignored -> {
                    JSObject response = new JSObject();
                    response.put("text", text);
                    if (!j.lastReasoning.isEmpty()) response.put("reasoning", j.lastReasoning);
                    success(j, response);
                });
            } else later(j, POLL_MS, () -> poll(j, deadline));
        });
    }

    @PluginMethod public void cancel(PluginCall call) {
        ui(call, () -> {
            String id = call.getString("requestId", "");
            cancelled.cancel(id);
            if (active != null && !id.isBlank() && id.equals(active.id)) fail(active, "GEMINI_WEB_CANCELLED");
            call.resolve();
        });
    }

    private void release() {
        if (panel != null) panel.detach();
        panel = null;
        if (view != null) AiStudioWebViewPolicy.destroy(view);
        view = null;
        loaded = false;
    }

    @Override protected void handleOnPause() {
        if (active != null && view != null) {
            view.onResume();
            view.resumeTimers();
        }
        super.handleOnPause();
    }

    @Override protected void handleOnResume() {
        if (view != null) {
            view.onResume();
            view.resumeTimers();
        }
        super.handleOnResume();
    }

    @Override protected void handleOnDestroy() {
        if (active != null) fail(active, "GEMINI_WEB_SESSION_CLOSED");
        stopForeground(false);
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        release();
        super.handleOnDestroy();
    }
}
