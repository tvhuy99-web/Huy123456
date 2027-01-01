package com.jiuguan.sillytavern.aistudio;

import com.jiuguan.sillytavern.MainActivity;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;
import java.util.LinkedHashMap;
import java.util.Map;

public class AiStudioGenerationService extends Service {
    public static final String ACTION_BEGIN = "com.jiuguan.sillytavern.aistudio.AISTUDIO_BEGIN";
    private static final String CHANNEL_WORK = "ai_studio_generation";
    private static final String CHANNEL_DONE = "ai_studio_finished";
    private static final int NOTIFICATION_RUNNING = 40932;
    private static final int NOTIFICATION_FINISHED = 40933;
    private static final String TAG = "CardStudioAIStudioBg";
    private static final Map<String, String> ACTIVE_TOKENS = new LinkedHashMap<>();
    private static final String EXTRA_TOKEN = "generationToken";
    private static final String EXTRA_LABEL = "generationLabel";
    private static AiStudioGenerationService instance;
    private String activeLabel = "AI Studio";
    private PowerManager.WakeLock wakeLock;

    public static Intent startIntent(Context context, String token) {
        return startIntent(context, token, "AI Studio");
    }

    public static Intent startIntent(Context context, String token, String label) {
        String resolved = (label == null || label.isBlank()) ? "AI Studio" : label;
        synchronized (ACTIVE_TOKENS) {
            if (token != null && !token.isBlank()) ACTIVE_TOKENS.put(token, resolved);
        }
        return new Intent(context, AiStudioGenerationService.class).setAction(ACTION_BEGIN)
            .putExtra(EXTRA_TOKEN, token)
            .putExtra(EXTRA_LABEL, resolved);
    }

    public static void finish(Context context, String token, boolean successful) {
        boolean stillActive;
        String nextLabel;
        synchronized (ACTIVE_TOKENS) {
            if (token == null || ACTIVE_TOKENS.remove(token) == null) return;
            stillActive = !ACTIVE_TOKENS.isEmpty();
            nextLabel = stillActive ? ACTIVE_TOKENS.values().iterator().next() : null;
        }
        AiStudioGenerationService current = instance;
        if (current == null) return;
        if (stillActive) current.updateRunningNotification(nextLabel);
        else current.finishRequest(successful);
    }

    public static boolean isActive(String token) {
        synchronized (ACTIVE_TOKENS) {
            return instance != null && token != null && ACTIVE_TOKENS.containsKey(token);
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        NotificationManager manager = (NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel(
                CHANNEL_WORK, "AI Studio đang trả lời", NotificationManager.IMPORTANCE_LOW));
            manager.createNotificationChannel(new NotificationChannel(
                CHANNEL_DONE, "AI Studio hoàn thành", NotificationManager.IMPORTANCE_DEFAULT));
        }
    }

    private PendingIntent openCardStudio() {
        Intent intent = new Intent(this, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(this, 0, intent, flags);
    }

    private Notification buildNotification(boolean active, boolean success) {
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, active ? CHANNEL_WORK : CHANNEL_DONE)
            : new Notification.Builder(this);
        String label = (activeLabel == null || activeLabel.isBlank()) ? "AI Studio" : activeLabel;
        String title = active
            ? ("AI Studio".equals(label) ? "AI Studio đang trả lời" : label + " đang trả lời")
            : (success
                ? ("AI Studio".equals(label) ? "AI Studio đã trả lời xong" : label + " đã trả lời xong")
                : ("AI Studio".equals(label) ? "AI Studio đã dừng" : label + " đã dừng"));
        return builder
            .setSmallIcon(active ? android.R.drawable.stat_sys_upload : android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(active ? "Bạn có thể dùng ứng dụng khác. Chạm để quay về Card Studio." :
                "Chạm để quay lại Card Studio.")
            .setContentIntent(openCardStudio())
            .setOngoing(active)
            .setOnlyAlertOnce(true)
            .setAutoCancel(!active)
            .build();
    }

    private void updateRunningNotification(String label) {
        activeLabel = (label == null || label.isBlank()) ? "AI Studio" : label;
        try {
            NotificationManager manager = (NotificationManager)getSystemService(NOTIFICATION_SERVICE);
            if (manager != null) manager.notify(NOTIFICATION_RUNNING, buildNotification(true, false));
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to update running notification: " + e.getClass().getSimpleName());
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || !ACTION_BEGIN.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String token = intent.getStringExtra(EXTRA_TOKEN);
        boolean hasAny;
        int count;
        synchronized (ACTIVE_TOKENS) {
            hasAny = !ACTIVE_TOKENS.isEmpty();
            count = ACTIVE_TOKENS.size();
        }
        String label = intent.getStringExtra(EXTRA_LABEL);
        activeLabel = count > 1 ? "AI Studio & Gemini Web" : ((label == null || label.isBlank()) ? "AI Studio" : label);
        try {
            Notification notification = buildNotification(true, false);
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_RUNNING, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_RUNNING, notification);
            }
            if (!hasAny) {
                if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
                else stopForeground(true);
                stopSelf(startId);
                return START_NOT_STICKY;
            }
            PowerManager pm = (PowerManager)getSystemService(POWER_SERVICE);
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CardStudio:AiStudioReply");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire(10 * 60 * 1000L);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to start background generation mode: " + e.getClass().getSimpleName());
            synchronized (ACTIVE_TOKENS) {
                if (token != null) ACTIVE_TOKENS.remove(token);
                if (!ACTIVE_TOKENS.isEmpty()) return START_NOT_STICKY;
            }
            stopSelf(startId);
        }
        return START_NOT_STICKY;
    }

    private void finishRequest(boolean successful) {
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
        try {
            NotificationManager manager = (NotificationManager)getSystemService(NOTIFICATION_SERVICE);
            if (manager != null) manager.notify(NOTIFICATION_FINISHED,
                buildNotification(false, successful));
        } catch (RuntimeException e) {
            Log.w(TAG, "Completion notification unavailable: " + e.getClass().getSimpleName());
        }
        stopSelf();
    }

    @Override public void onDestroy() {
        synchronized (ACTIVE_TOKENS) {
            ACTIVE_TOKENS.clear();
        }
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override public void onTimeout(int startId) {
        onTimeout(startId, 0);
    }

    public void onTimeout(int startId, int fgsType) {
        synchronized (ACTIVE_TOKENS) {
            ACTIVE_TOKENS.clear();
        }
        finishRequest(false);
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
