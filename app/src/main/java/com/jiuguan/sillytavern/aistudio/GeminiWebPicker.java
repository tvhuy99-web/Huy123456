package com.jiuguan.sillytavern.aistudio;

import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;
import com.jiuguan.sillytavern.aistudio.GeminiWebTextPlugin.Job;

/** Catalog discovery and verified selection in the existing WebView request. */
final class GeminiWebPicker {
    private final GeminiWebTextPlugin owner;
    GeminiWebPicker(GeminiWebTextPlugin owner) { this.owner = owner; }

    void temporary(Job j, long deadline) {
        if (SystemClock.elapsedRealtime() >= deadline) {
            owner.presentation(true);
            owner.fail(j, "GEMINI_WEB_TEMPORARY_UNAVAILABLE: Không xác nhận được cuộc trò chuyện tạm thời. Chưa gửi nội dung.");
            return;
        }
        owner.eval(j, "probe()", probe -> {
            owner.trace(j, "TEMPORARY_CHECK", probe);
            if (probe.optBoolean("fresh") && probe.optBoolean("temporary") && probe.optBoolean("ready")) {
                if ("chat".equals(j.mode)) {
                    if (j.catalog) catalog(j, SystemClock.elapsedRealtime() + GeminiWebTextPlugin.PICKER_MS);
                    else select(j, "model", j.model, () -> select(j, "thinking", j.thinking, () -> owner.transferPromptChunk(j, 0)));
                } else {
                    mode(j, SystemClock.elapsedRealtime() + GeminiWebTextPlugin.PICKER_MS * 2);
                }
                return;
            }
            if (!j.temporaryClicked && probe.optBoolean("fresh") && probe.optBoolean("ready")) {
                owner.eval(j, "startTemporary()", clicked -> {
                    owner.trace(j, "TEMPORARY_OPEN", clicked);
                    j.temporaryClicked = clicked.optBoolean("clicked");
                    owner.later(j, 500, () -> temporary(j, deadline));
                });
            } else owner.later(j, 400, () -> temporary(j, deadline));
        });
    }

    void mode(Job j, long deadline) {
        if (SystemClock.elapsedRealtime() >= deadline) {
            owner.presentation(true);
            owner.fail(j, "GEMINI_WEB_MODE_UNAVAILABLE: Không xác nhận được chế độ " + j.mode + ". Chưa gửi nội dung.");
            return;
        }
        owner.eval(j, "probe()", probe -> {
            owner.trace(j, "WEB_MODE_CHECK", probe);
            boolean tempOk = !j.requiresTemporary() || probe.optBoolean("temporary");
            if (tempOk && probe.optBoolean("fresh") && j.mode.equals(probe.optString("mode")) && probe.optBoolean("ready")) {
                if (j.catalog) catalog(j, SystemClock.elapsedRealtime() + GeminiWebTextPlugin.PICKER_MS);
                else select(j, "model", j.model, () -> select(j, "thinking", j.thinking, () -> owner.transferPromptChunk(j, 0)));
                return;
            }
            if (!j.modeClicked && tempOk && probe.optBoolean("fresh")) {
                owner.eval(j, "chooseMode(" + owner.quote(j.mode) + ")", clicked -> {
                    owner.trace(j, "WEB_MODE_SWITCH", clicked);
                    j.modeClicked = clicked.optBoolean("clicked");
                    owner.later(j, 500, () -> mode(j, deadline));
                });
            } else owner.later(j, 400, () -> mode(j, deadline));
        });
    }

    private void catalog(Job j, long deadline) {
        if (SystemClock.elapsedRealtime() >= deadline) { owner.fail(j, "GEMINI_WEB_MODEL_MENU_UNAVAILABLE"); return; }
        owner.eval(j, "open('model')", opened -> {
            owner.trace(j, "CATALOG_OPEN", opened);
            if (!opened.optBoolean("ok")) { owner.later(j, 350, () -> catalog(j, deadline)); return; }
            catalogPoll(j, SystemClock.elapsedRealtime() + GeminiWebTextPlugin.PICKER_MS, "", 0);
        });
    }

    private void catalogPoll(Job j, long deadline, String previous, int stable) {
        if (SystemClock.elapsedRealtime() >= deadline) { owner.fail(j, "GEMINI_WEB_MODEL_EMPTY"); return; }
        owner.evaluate("options('model')", raw -> {
            if (!owner.owns(j)) return;
            JSONArray models = owner.array(raw);
            String signature = models.toString();
            JSONObject details = new JSONObject();
            try { details.put("options", models); details.put("count", models.length()); } catch (Exception ignored) {}
            owner.trace(j, "CATALOG_OPTIONS", details);
            int next = models.length() > 0 && signature.equals(previous) ? stable + 1 : 0;
            if (next >= 2) {
                catalogThinking(j, models);
            } else owner.later(j, 250, () -> catalogPoll(j, deadline, signature, next));
        });
    }

    private void catalogThinking(Job j, JSONArray models) {
        owner.evaluate("hasThinkingControl()", raw -> {
            if (!owner.owns(j)) return;
            if (!"true".equals(raw)) {
                finishCatalog(j, models, new JSONArray());
                return;
            }
            owner.eval(j, "open('thinking')", opened -> {
                if (!opened.optBoolean("ok")) {
                    finishCatalog(j, models, new JSONArray());
                    return;
                }
                catalogThinkingPoll(j, models, SystemClock.elapsedRealtime() + 2_500L);
            });
        });
    }

    private void catalogThinkingPoll(Job j, JSONArray models, long deadline) {
        if (SystemClock.elapsedRealtime() >= deadline) {
            finishCatalog(j, models, new JSONArray());
            return;
        }
        owner.evaluate("options('thinking')", raw -> {
            if (!owner.owns(j)) return;
            JSONArray levels = owner.array(raw);
            if (levels.length() > 0) finishCatalog(j, models, levels);
            else owner.later(j, 250, () -> catalogThinkingPoll(j, models, deadline));
        });
    }

    private void finishCatalog(Job j, JSONArray models, JSONArray thinkingLevels) {
        owner.eval(j, "close()", ignored -> owner.later(j, 300, () -> owner.eval(j, "probe()", probe -> {
            owner.trace(j, "CATALOG_MODE_CONFIRM", probe);
            boolean tempOk = !j.requiresTemporary() || probe.optBoolean("temporary");
            boolean modeOk = "chat".equals(j.mode) ? probe.optBoolean("temporary") : j.mode.equals(probe.optString("mode"));
            if (!tempOk || !modeOk) { owner.fail(j, "GEMINI_WEB_MODE_CHANGED"); return; }
            JSObject result = new JSObject();
            result.put("models", models);
            result.put("thinkingLevels", thinkingLevels);
            result.put("webMode", j.mode);
            result.put("temporary", probe.optBoolean("temporary"));
            owner.success(j, result);
        })));
    }

    private void select(Job j, String kind, String key, Runnable next) {
        if ("default".equals(key) || "auto".equals(key)) {
            owner.trace(j, kind.toUpperCase() + "_PAGE_DEFAULT", owner.detail("requested", key));
            next.run();
            return;
        }
        if ("thinking".equals(kind) && "task".equals(j.mode)) {
            owner.evaluate("hasThinkingControl()", raw -> {
                if (!owner.owns(j)) return;
                if (!"true".equals(raw)) {
                    owner.trace(j, "THINKING_UNSUPPORTED_SKIPPED", owner.detail("mode", j.mode));
                    next.run();
                    return;
                }
                selectControl(j, kind, key, next);
            });
            return;
        }
        selectControl(j, kind, key, next);
    }

    private void selectControl(Job j, String kind, String key, Runnable next) {
        String args = owner.quote(kind) + "," + owner.quote(key);
        owner.eval(j, "verify(" + args + ")", current -> {
            owner.trace(j, kind.toUpperCase() + "_INITIAL", current);
            if (current.optBoolean("ok")) { owner.eval(j, "close()", ignored -> next.run()); return; }
            openForSelect(j, kind, key, SystemClock.elapsedRealtime() + GeminiWebTextPlugin.PICKER_MS, next);
        });
    }

    private void openForSelect(Job j, String kind, String key, long deadline, Runnable next) {
        if (SystemClock.elapsedRealtime() >= deadline) {
            if ("thinking".equals(kind)) {
                owner.trace(j, "THINKING_UNSUPPORTED_SKIPPED", owner.detail("reason", "OPEN_TIMEOUT"));
                owner.eval(j, "close()", ignored -> next.run());
                return;
            }
            selectionFailure(j, kind);
            return;
        }
        owner.eval(j, "open(" + owner.quote(kind) + ")", opened -> {
            owner.trace(j, kind.toUpperCase() + "_OPEN", opened);
            if (!opened.optBoolean("ok")) { owner.later(j, 350, () -> openForSelect(j, kind, key, deadline, next)); return; }
            chooseWhenReady(j, kind, key, SystemClock.elapsedRealtime() + GeminiWebTextPlugin.PICKER_MS, next);
        });
    }

    private void chooseWhenReady(Job j, String kind, String key, long deadline, Runnable next) {
        if (SystemClock.elapsedRealtime() >= deadline) {
            if ("thinking".equals(kind)) {
                owner.trace(j, "THINKING_UNSUPPORTED_SKIPPED", owner.detail("reason", "OPTIONS_EMPTY"));
                owner.eval(j, "close()", ignored -> next.run());
                return;
            }
            selectionFailure(j, kind);
            return;
        }
        owner.evaluate("options(" + owner.quote(kind) + ")", raw -> {
            if (!owner.owns(j)) return;
            JSONArray options = owner.array(raw);
            int matches = 0;
            for (int i = 0; i < options.length(); i++) {
                JSONObject row = options.optJSONObject(i);
                if (row == null) continue;
                boolean match = key.equals(row.optString("id"));
                JSONArray aliases = row.optJSONArray("aliases");
                if (aliases != null) for (int n = 0; n < aliases.length(); n++) match = match || key.equals(aliases.optString(n));
                if (match) matches++;
            }
            JSONObject details = new JSONObject();
            try { details.put("options", options); details.put("matches", matches); details.put("requested", key); } catch (Exception ignored) {}
            owner.trace(j, kind.toUpperCase() + "_OPTIONS", details);
            if (matches == 1) owner.eval(j, "choose(" + owner.quote(kind) + "," + owner.quote(key) + ")", chosen -> {
                owner.trace(j, kind.toUpperCase() + "_CLICK", chosen);
                if (!chosen.optBoolean("ok")) { selectionFailure(j, kind); return; }
                owner.later(j, 500, () -> verify(j, kind, key, SystemClock.elapsedRealtime() + GeminiWebTextPlugin.PICKER_MS, false, next));
            });
            else owner.later(j, 250, () -> chooseWhenReady(j, kind, key, deadline, next));
        });
    }

    private void verify(Job j, String kind, String key, long deadline, boolean reopened, Runnable next) {
        if (SystemClock.elapsedRealtime() >= deadline) { selectionFailure(j, kind); return; }
        owner.eval(j, "verify(" + owner.quote(kind) + "," + owner.quote(key) + ")", checked -> {
            owner.trace(j, kind.toUpperCase() + "_VERIFY", checked);
            if (checked.optBoolean("ok")) owner.eval(j, "close()", ignored -> next.run());
            else if (!reopened && !checked.optBoolean("menuOpen")) {
                owner.eval(j, "open(" + owner.quote(kind) + ")", opened -> {
                    owner.trace(j, kind.toUpperCase() + "_REOPEN", opened);
                    owner.later(j, 400, () -> verify(j, kind, key, deadline, true, next));
                });
            } else owner.later(j, 350, () -> verify(j, kind, key, deadline, reopened, next));
        });
    }

    private void selectionFailure(Job j, String kind) {
        owner.presentation(true);
        owner.fail(j, "GEMINI_WEB_" + ("model".equals(kind) ? "MODEL" : "THINKING") + "_UNAVAILABLE: Không xác nhận được lựa chọn trên trang Gemini. Xem nhật ký Gemini Web.");
    }

}
