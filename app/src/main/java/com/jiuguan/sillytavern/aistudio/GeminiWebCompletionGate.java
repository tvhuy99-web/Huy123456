package com.jiuguan.sillytavern.aistudio;

final class GeminiWebCompletionGate {
    private static final int CONFIRMED_SAMPLES = 4;
    private static final int FALLBACK_IDLE_SAMPLES = 60;
    private String previous = "";
    private int stable;
    private int fallbackStable;

    boolean accept(String text, boolean busy, boolean done) {
        String value = text == null ? "" : text.trim();
        if (busy || value.isEmpty()) {
            previous = "";
            stable = 0;
            fallbackStable = 0;
            return false;
        }
        if (value.equals(previous)) {
            fallbackStable++;
            if (done) stable++;
            else stable = 0;
        } else {
            previous = value;
            fallbackStable = 1;
            stable = done ? 1 : 0;
        }
        return (done && stable >= CONFIRMED_SAMPLES) || fallbackStable >= FALLBACK_IDLE_SAMPLES;
    }
}
