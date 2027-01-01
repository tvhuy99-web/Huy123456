package com.jiuguan.sillytavern.aistudio;

import android.app.Activity;
import android.content.Context;
import java.util.function.BiConsumer;

public abstract class Plugin {
    private Activity activity;
    private Context context;
    private BiConsumer<String, JSObject> eventListener;

    public void attach(Activity activity, Context context, BiConsumer<String, JSObject> listener) {
        this.activity = activity;
        this.context = context != null ? context : (activity != null ? activity.getApplicationContext() : null);
        this.eventListener = listener;
        load();
    }

    public void updateActivity(Activity activity) {
        this.activity = activity;
        if (activity != null && this.context == null) {
            this.context = activity.getApplicationContext();
        }
    }

    public void load() {
    }

    public Activity getActivity() {
        return activity;
    }

    public Context getContext() {
        return context != null ? context : (activity != null ? activity.getApplicationContext() : null);
    }

    protected void notifyListeners(String eventName, JSObject data) {
        BiConsumer<String, JSObject> listener = this.eventListener;
        if (listener != null) {
            listener.accept(eventName, data != null ? data : new JSObject());
        }
    }

    public void dispatchPause() {
        handleOnPause();
    }

    public void dispatchResume() {
        handleOnResume();
    }

    public void dispatchDestroy() {
        handleOnDestroy();
    }

    protected void handleOnPause() {
    }

    protected void handleOnResume() {
    }

    protected void handleOnDestroy() {
    }
}
