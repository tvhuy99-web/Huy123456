package com.jiuguan.sillytavern.aistudio;

import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayDeque;
import com.jiuguan.sillytavern.aistudio.GeminiWebTextPlugin.Job;

/** Bounded per-request diagnostic history. */
final class GeminiWebJournal {
    private final ArrayDeque<JSONObject> journal = new ArrayDeque<>();
    void trace(Job j, String stage, JSONObject details) {
        j.stage = stage;
        try {
            JSONObject entry = new JSONObject();
            entry.put("time", System.currentTimeMillis());
            entry.put("elapsedMs", SystemClock.elapsedRealtime() - j.started);
            entry.put("requestId", j.id);
            entry.put("operation", j.catalog ? "catalog" : "generate");
            entry.put("webMode", j.mode);
            entry.put("model", j.model);
            entry.put("thinking", j.thinking);
            entry.put("stage", stage);
            if (details != null) entry.put("detail", details);
            String signature = stage + "|" + (details == null ? "" : details.toString());
            if (signature.equals(j.lastDetail)) return;
            j.lastDetail = signature;
            while (journal.size() >= 180) journal.removeFirst();
            journal.addLast(entry);
        } catch (Exception ignored) {}
    }

    JSONArray entries(String id) {
        JSONArray entries = new JSONArray();
        for (JSONObject row : journal) if (id.isEmpty() || id.equals(row.optString("requestId"))) entries.put(row);
        return entries;
    }
    void clear() { journal.clear(); }
}
