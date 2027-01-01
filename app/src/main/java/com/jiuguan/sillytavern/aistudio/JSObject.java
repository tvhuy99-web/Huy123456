package com.jiuguan.sillytavern.aistudio;

import org.json.JSONException;
import org.json.JSONObject;

public class JSObject extends JSONObject {
    public JSObject() {
        super();
    }

    public JSObject(String json) throws JSONException {
        super(json);
    }

    @Override
    public JSObject put(String key, boolean value) {
        try { super.put(key, value); } catch (JSONException ignored) {}
        return this;
    }

    @Override
    public JSObject put(String key, int value) {
        try { super.put(key, value); } catch (JSONException ignored) {}
        return this;
    }

    @Override
    public JSObject put(String key, long value) {
        try { super.put(key, value); } catch (JSONException ignored) {}
        return this;
    }

    @Override
    public JSObject put(String key, double value) {
        try { super.put(key, value); } catch (JSONException ignored) {}
        return this;
    }

    @Override
    public JSObject put(String key, Object value) {
        try { super.put(key, value); } catch (JSONException ignored) {}
        return this;
    }

    public String getString(String key, String defaultValue) {
        if (isNull(key)) return defaultValue;
        return optString(key, defaultValue);
    }

    public Boolean getBoolean(String key, Boolean defaultValue) {
        if (isNull(key)) return defaultValue;
        return optBoolean(key, Boolean.TRUE.equals(defaultValue));
    }
}
