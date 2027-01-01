package com.jiuguan.sillytavern.aistudio;

import android.os.Handler;
import android.os.SystemClock;
import android.webkit.WebView;

import org.json.JSONObject;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

final class AiStudioResponsePoller {
    static final long POLL_MS = 1000L;
    private static final long HEAVY_POLL_MS = 1800L;

    interface CompletionCallback {
        void onComplete(long confirmedIdleMs, long stableMs, int consecutiveIdlePolls);
    }

    private final Handler handler;
    private final AiStudioDiagnostics diagnostics;
    private final AiStudioWebViewController webViewController;

    private String baseline = "";
    private String latest = "";
    private String lastStreamSnapshot = "";
    private String latestThinkingSummary = "";
    private String lastStreamedThinkingSummary = "";
    private long lastChanged;
    private long lastCheckpoint;
    private long observedIdleSince;
    private int consecutiveIdlePolls;
    private int polls;
    private int acknowledgedRead;
    private int responseNodes;
    private boolean everSawResponse;
    private boolean everSawBusy;
    private boolean finalizing;
    private String lastObservedResponse = "";
    private long nextPollDelay = POLL_MS;

    AiStudioResponsePoller(
        Handler handler,
        AiStudioDiagnostics diagnostics,
        AiStudioWebViewController webViewController
    ) {
        this.handler = handler;
        this.diagnostics = diagnostics;
        this.webViewController = webViewController;
    }

    void reset(long now) {
        baseline = "";
        latest = "";
        lastStreamSnapshot = "";
        latestThinkingSummary = "";
        lastStreamedThinkingSummary = "";
        polls = 0;
        acknowledgedRead = 0;
        responseNodes = 0;
        observedIdleSince = 0L;
        consecutiveIdlePolls = 0;
        everSawResponse = false;
        everSawBusy = false;
        finalizing = false;
        lastObservedResponse = "";
        nextPollDelay = POLL_MS;
        lastChanged = now;
        lastCheckpoint = now;
    }

    void releaseText() {
        baseline = latest = lastObservedResponse = lastStreamSnapshot = "";
        latestThinkingSummary = lastStreamedThinkingSummary = "";
    }

    void setBaseline(String baseline) {
        this.baseline = baseline == null ? "" : baseline;
    }

    String getLatest() {
        return latest;
    }

    String getLatestThinkingSummary() {
        return latestThinkingSummary;
    }

    int getResponseChars() {
        return latest.length();
    }

    int getPolls() {
        return polls;
    }

    int getResponseNodes() {
        return responseNodes;
    }

    boolean hasEverSawResponse() {
        return everSawResponse;
    }

    boolean hasEverSawBusy() {
        return everSawBusy;
    }

    void schedulePoll(
        PluginCall call,
        long timeoutMs,
        LongSupplier requestStartSupplier,
        Predicate<PluginCall> isActiveCall,
        BooleanSupplier submitClickedSupplier,
        CompletionCallback onComplete,
        Consumer<String> onFail
    ) {
        handler.postDelayed(
            () -> pollResponse(call, timeoutMs, requestStartSupplier, isActiveCall,
                submitClickedSupplier, onComplete, onFail),
            nextPollDelay
        );
    }

    private void pollResponse(
        PluginCall call,
        long timeoutMs,
        LongSupplier requestStartSupplier,
        Predicate<PluginCall> isActiveCall,
        BooleanSupplier submitClickedSupplier,
        CompletionCallback onComplete,
        Consumer<String> onFail
    ) {
        WebView sessionWebView = webViewController.getWebView();
        if (!isActiveCall.test(call) || sessionWebView == null) return;
        long now = SystemClock.elapsedRealtime();
        long requestStart = requestStartSupplier.getAsLong();
        if (now - requestStart > timeoutMs) {
            webViewController.inspect("TIMEOUT_SNAPSHOT");
            String reason = !submitClickedSupplier.getAsBoolean() ? "SUBMIT_NOT_CONFIRMED" :
                !everSawResponse ? "RESPONSE_NODE_NOT_FOUND" : "RESPONSE_NOT_COMPLETED";
            onFail.accept("AI_STUDIO_TIMEOUT_" + reason
                + ": xem bộ lọc AI Studio trong Bảng điều khiển hệ thống.");
            return;
        }
        AiStudioWebViewPolicy.evaluate(sessionWebView,
            "window.__STS_AI_TEXT_V2__?.read(" + finalizing + "," + acknowledgedRead + ")||{error:'SCRIPT_LOST'}",
            raw -> {
                if (!isActiveCall.test(call)) return;
                polls++;
                try {
                    JSONObject obj = diagnostics.parse(raw);
                    if (obj.has("error")) {
                        diagnostics.trace("warn", "POLL_SCRIPT_ERROR", "Page script unavailable",
                            diagnostics.details("error", obj.optString("error")));
                        schedulePoll(call, timeoutMs, requestStartSupplier, isActiveCall,
                            submitClickedSupplier, onComplete, onFail);
                        return;
                    }
                    responseNodes = Math.max(responseNodes, obj.optInt("responseNodes", 0));
                    nextPollDelay = obj.optInt("readMs", 0) >= 180 || obj.optInt("outputChars", 0) >= 64_000
                        ? HEAVY_POLL_MS : POLL_MS;
                    boolean busy = obj.optBoolean("busy", false);
                    everSawBusy |= busy;

                    String finalStatus = obj.optString("finalStatus", "");
                    if ("failed".equals(finalStatus)) {
                        diagnostics.snapshotTrace("RESPONSE_CONTENT_INCOMPLETE", obj);
                        onFail.accept("AI_STUDIO_RESPONSE_CONTENT_INCOMPLETE: Không xác nhận được nội dung thẻ thu gọn. Xem nhật ký AI Studio.");
                        return;
                    }
                    if (busy) {
                        finalizing = false;
                        observedIdleSince = 0L;
                        consecutiveIdlePolls = 0;
                    } else {
                        if (observedIdleSince == 0L) observedIdleSince = SystemClock.elapsedRealtime();
                        consecutiveIdlePolls++;
                    }
                    String thought = obj.optBoolean("thinkingUnchanged", false) ? latestThinkingSummary : obj.optString("thinkingSummary", "");
                    boolean thoughtChanged = !thought.equals(latestThinkingSummary);
                    if (thoughtChanged) latestThinkingSummary = thought;
                    String response = obj.optBoolean("textUnchanged", false) ? lastObservedResponse : obj.optString("text", "");
                    lastObservedResponse = response;
                    acknowledgedRead = obj.optInt("readId", 0);
                    if (!response.isBlank() && !response.equals(baseline)) {
                        everSawResponse = true;
                        if (!response.equals(latest)) {
                            latest = response;
                            lastChanged = SystemClock.elapsedRealtime();
                            diagnostics.trace("state", "RESPONSE_PROGRESS", "AI Studio response text changed",
                                diagnostics.details("responseChars", latest.length(),
                                    "responseNodes", obj.optInt("responseNodes", 0),
                                    "busy", busy, "poll", polls));
                            if (!"ready".equals(finalStatus)) emitSnapshot(latest);
                        }
                        long stable = SystemClock.elapsedRealtime() - lastChanged;
                        long confirmedIdle = observedIdleSince == 0L ? 0L :
                            SystemClock.elapsedRealtime() - observedIdleSince;

                        boolean terminal = AiStudioCompletionPolicy.isTerminal(busy, everSawBusy,
                            confirmedIdle, stable, consecutiveIdlePolls);
                        if (finalizing && !busy && "ready".equals(finalStatus)) {
                            diagnostics.snapshotTrace("RESPONSE_CONTENT_VERIFIED", obj);
                            onComplete.onComplete(confirmedIdle, stable, consecutiveIdlePolls);
                            return;
                        }
                        if (terminal && !finalizing) {
                            finalizing = true;
                            diagnostics.trace("state", "RESPONSE_FINALIZING", "Verifying complete model answer",
                                diagnostics.details("collapsedBlocks", obj.optInt("collapsedBlocks", 0)));
                        }
                    }
                    if (thoughtChanged && !latest.isEmpty()) emitSnapshot(latest);
                    long t = SystemClock.elapsedRealtime();
                    if (t - lastCheckpoint >= 5000L) {
                        lastCheckpoint = t;
                        diagnostics.snapshotTrace("POLL_HEARTBEAT", obj);
                        diagnostics.trace("state", "WAITING", "Waiting for AI Studio response",
                            diagnostics.details("elapsedMs", t - requestStartSupplier.getAsLong(),
                                "polls", polls, "maxResponseNodes", responseNodes,
                                "seenResponse", everSawResponse, "seenBusy", everSawBusy,
                                "busy", busy, "stopVisible", obj.optBoolean("stopVisible", false),
                                "loadingIndicators", obj.optInt("loadingIndicators", 0),
                                "idleMs", observedIdleSince == 0L ? 0L : t - observedIdleSince));
                    }
                } catch (Exception e) {
                    diagnostics.trace("warn", "POLL_PARSE_ERROR", "Cannot parse AI Studio page state",
                        diagnostics.details("exception", e.getClass().getSimpleName()));
                }
                schedulePoll(call, timeoutMs, requestStartSupplier, isActiveCall,
                    submitClickedSupplier, onComplete, onFail);
            }
        );
    }

    private void emitSnapshot(String text) {

        if (text.equals(lastStreamSnapshot) && latestThinkingSummary.equals(lastStreamedThinkingSummary)) return;
        boolean revision = !text.startsWith(lastStreamSnapshot);
        if (revision && !lastStreamSnapshot.isEmpty()) {
            diagnostics.trace("state", "STREAM_REVISION",
                "AI Studio revised previously rendered text; replacing preview",
                diagnostics.details("previousChars", lastStreamSnapshot.length(), "newChars", text.length()));
        }
        lastStreamSnapshot = text;
        lastStreamedThinkingSummary = latestThinkingSummary;
        JSObject event = new JSObject();
        event.put("requestId", diagnostics.getRequestId());
        event.put("text", text);
        event.put("replace", true);
        event.put("reasoning", latestThinkingSummary);
        event.put("replaceReasoning", true);
        event.put("totalChars", text.length());
        diagnostics.emitEvent("textProgress", event);
    }
}
