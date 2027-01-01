package com.jiuguan.sillytavern.aistudio;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.net.Uri;
import android.util.Log;

import org.json.JSONObject;
import org.json.JSONTokener;

final class AiStudioDiagnostics {
    static final String LOG_TAG = "CardStudioAIStudio";

    interface EventEmitter {
        void emit(String eventName, JSObject data);
    }

    private final EventEmitter emitter;
    private String requestId = "";
    private boolean previousExitReported;

    static void mainRendererLost(boolean crashed, int priority) {
        Log.e(LOG_TAG, "MAIN_RENDERER_GONE crash=" + crashed + " priority=" + priority);
    }

    AiStudioDiagnostics(EventEmitter emitter) {
        this.emitter = emitter;
    }

    String getRequestId() {
        return requestId;
    }

    void setRequestId(String requestId) {
        this.requestId = requestId == null ? "" : requestId;
    }

    void emitEvent(String eventName, JSObject data) {
        emitter.emit(eventName, data);
    }

    String safePath(String value) {
        try {
            Uri uri = Uri.parse(value);
            return (uri.getHost() == null ? "unknown" : uri.getHost()) +
                (uri.getPath() == null ? "" : uri.getPath()).substring(0,
                    Math.min(130, uri.getPath() == null ? 0 : uri.getPath().length()));
        } catch (Exception e) {
            return "unknown";
        }
    }

    void trace(String level, String stage, String message, JSObject details) {
        JSObject event = new JSObject();
        event.put("level", level);
        event.put("stage", stage);
        event.put("requestId", requestId);
        event.put("message", message);
        event.put("details", details == null ? new JSObject() : details);
        emitter.emit("diagnostic", event);

        Log.i(LOG_TAG, "[" + stage + "] #" + requestId + " " + message);
    }

    JSObject details(Object... parts) {
        JSObject d = new JSObject();
        for (int i = 0; i + 1 < parts.length; i += 2) {
            d.put(String.valueOf(parts[i]), parts[i + 1]);
        }
        return d;
    }

    // Read only Android's own exit metadata, never log a crash dump or user text.
    void reportPreviousExit(Context context) {
        if (previousExitReported || context == null || Build.VERSION.SDK_INT < 30) return;
        previousExitReported = true;
        try {
            ActivityManager manager = context.getSystemService(ActivityManager.class);
            if (manager == null) return;
            for (ApplicationExitInfo info : manager.getHistoricalProcessExitReasons(null, 0, 5)) {
                if (!context.getPackageName().equals(info.getProcessName())) continue;
                trace("state", "PREVIOUS_PROCESS_EXIT", "Android recorded the previous application process exit", details(
                    "reasonCode", info.getReason(), "status", info.getStatus(),
                    "timestamp", info.getTimestamp(), "pssKb", info.getPss(), "rssKb", info.getRss(),
                    "lowMemoryReportingSupported", ActivityManager.isLowMemoryKillReportSupported()));
                break;
            }
        } catch (RuntimeException unavailable) {
            trace("warn", "PREVIOUS_PROCESS_EXIT_UNAVAILABLE", "Android exit metadata unavailable", null);
        }
    }

    void snapshotTrace(String stage, JSONObject o) {
        Runtime runtime = Runtime.getRuntime();
        trace("state", stage, "Browser UI diagnostic snapshot", details(
            "path", o.optString("path", ""), "ready", o.optString("ready", ""),
            "editors", o.optInt("editors", -1), "visibleEditors", o.optInt("visibleEditors", -1),
            "buttons", o.optInt("buttons", -1), "responseNodes", o.optInt("responseNodes", -1),
            "outputChars", o.optInt("outputChars", -1),
            "modelTurns", o.optInt("modelTurns", -1), "cmarkNodes", o.optInt("cmarkNodes", -1),
            "rawModelNodes", o.optInt("rawModelNodes", -1),
            "responseMethod", o.optString("responseMethod", "none"),
            "scanMode", o.optString("scanMode", "none"), "readMs", o.optInt("readMs", -1),
            "candidateNodes", o.optInt("candidateNodes", 0), "textUnchanged", o.optBoolean("textUnchanged", false),
            "javaHeapUsedKb", (runtime.totalMemory() - runtime.freeMemory()) / 1024L,
            "javaHeapMaxKb", runtime.maxMemory() / 1024L,
            "finalSource", o.optString("finalSource", "none"), "finalStatus", o.optString("finalStatus", ""),
            "collapsedBlocks", o.optInt("collapsedBlocks", 0), "openedBlocks", o.optInt("openedBlocks", 0),
            "unresolvedBlocks", o.optInt("unresolvedBlocks", 0), "copyReason", o.optString("copyReason", ""),
            "responseIframes", o.optInt("responseIframes", -1),
            "responseShadows", o.optInt("responseShadows", -1),
            "inaccessibleFrames", o.optInt("inaccessibleFrames", -1),
            "shadows", o.optInt("shadows", -1), "frames", o.optInt("frames", -1),
            "scanned", o.optInt("scanned", -1), "busy", o.optBoolean("busy", false),
            "authGate", o.optBoolean("authGate", false),
            "clicked", o.optBoolean("clicked", false),
            "stopVisible", o.optBoolean("stopVisible", false),
            "loadingIndicators", o.optInt("loadingIndicators", 0),
            "elapsedClickMs", o.optLong("elapsedSinceClickMs", -1L)
        ));
    }

    String guardJs(String expression) {
        return "JSON.stringify((function(){try{" +
            "var v=(" + expression + ");" +
            "return {ok:true,value:v};" +
            "}catch(e){return {ok:false,errorCode:'JS_EXCEPTION'," +
            "errorName:String(e&&e.name||'Error').slice(0,60)};}})())";
    }

    JSONObject parse(String raw) throws Exception {
        Object first = new JSONTokener(raw == null ? "null" : raw).nextValue();
        if (first instanceof JSONObject) return (JSONObject) first;
        return new JSONObject(first instanceof String ? (String) first : String.valueOf(first));
    }

    JSONObject unwrapJs(String raw, String stage, String currentUrl) throws Exception {
        if (raw == null || raw.isBlank() || "null".equals(raw)) {
            trace("error", stage + "_NO_RESULT", "WebView returned null (navigation or JavaScript exception)", details(
                "rawNull", raw == null, "rawChars", raw == null ? 0 : raw.length(),
                "hostPath", safePath(currentUrl)));
            throw new IllegalStateException("JS_NULL_RESULT");
        }
        JSONObject envelope;
        try {
            envelope = parse(raw);
        } catch (Exception e) {
            trace("error", stage + "_PARSE", "WebView returned non-JSON value", details(
                "exception", e.getClass().getSimpleName(), "rawChars", raw.length(),
                "firstCharacter", raw.isEmpty() ? "empty" : String.valueOf(raw.charAt(0))));
            throw new IllegalStateException("JS_NON_JSON_RESULT");
        }
        if (!envelope.optBoolean("ok", false)) {
            trace("error", stage + "_EXCEPTION", "JavaScript evaluation threw", details(
                "errorCode", envelope.optString("errorCode", "UNKNOWN"),
                "errorName", envelope.optString("errorName", "Error")));
            throw new IllegalStateException("JS_EXCEPTION_" + envelope.optString("errorName", "Error"));
        }
        JSONObject value = envelope.optJSONObject("value");
        if (value == null) {
            trace("error", stage + "_INVALID", "JavaScript returned no response object",
                details("valueType", envelope.isNull("value") ? "null" : "nonObject"));
            throw new IllegalStateException("JS_INVALID_RESPONSE");
        }
        return value;
    }
}
