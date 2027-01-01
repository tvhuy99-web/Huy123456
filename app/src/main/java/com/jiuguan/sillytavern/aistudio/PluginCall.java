package com.jiuguan.sillytavern.aistudio;

import org.json.JSONObject;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public class PluginCall {
    private final JSONObject data;
    private final Consumer<JSObject> onResolve;
    private final Consumer<String> onReject;
    private final AtomicBoolean settled = new AtomicBoolean(false);

    public PluginCall(JSONObject data, Consumer<JSObject> onResolve, Consumer<String> onReject) {
        this.data = data != null ? data : new JSONObject();
        this.onResolve = onResolve;
        this.onReject = onReject;
    }

    public String getString(String key, String defaultValue) {
        if (data.isNull(key)) return defaultValue;
        return data.optString(key, defaultValue);
    }

    public String getString(String key) {
        return getString(key, null);
    }

    public Boolean getBoolean(String key, Boolean defaultValue) {
        if (data.isNull(key)) return defaultValue;
        return data.optBoolean(key, Boolean.TRUE.equals(defaultValue));
    }

    public void resolve() {
        resolve(new JSObject());
    }

    public void resolve(JSObject result) {
        if (settled.compareAndSet(false, true) && onResolve != null) {
            onResolve.accept(result != null ? result : new JSObject());
        }
    }

    public void reject(String message) {
        if (settled.compareAndSet(false, true) && onReject != null) {
            onReject.accept(message != null ? message : "UNKNOWN_ERROR");
        }
    }

    public void reject(String message, Exception ex) {
        String detail = ex != null && ex.getMessage() != null ? (message + ": " + ex.getMessage()) : message;
        reject(detail);
    }
}
