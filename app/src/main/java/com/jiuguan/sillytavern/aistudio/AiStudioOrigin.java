package com.jiuguan.sillytavern.aistudio;

import java.net.URI;
import java.util.Locale;

final class AiStudioOrigin {
    static final String ORIGIN = "https://aistudio.google.com";
    static final String[] GOOGLE_SITE_ORIGINS = {
        "https://aistudio.google.com",
        "https://gemini.google.com",
        "https://accounts.google.com",
        "https://myaccount.google.com",
        "https://consent.google.com",
        "https://accounts.youtube.com",
        "https://google.com",
        "https://www.google.com",
        "https://ogs.google.com",
        "https://gds.google.com",
        "https://workspace.google.com",
        "https://makersuite.google.com",
        "https://clients6.google.com",
        "https://generativelanguage.googleapis.com"
    };

    static boolean isStudioUrl(String url) {
        if (url == null) return false;
        try {
            URI uri = URI.create(url);
            return "https".equalsIgnoreCase(uri.getScheme()) &&
                "aistudio.google.com".equalsIgnoreCase(uri.getHost()) &&
                uri.getUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443);
        } catch (IllegalArgumentException invalid) { return false; }
    }

    static boolean isClearableGoogleOrigin(String url) {
        if (url == null || url.isBlank()) return false;
        try {
            URI uri = URI.create(url.trim());
            String scheme = uri.getScheme();
            if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) return false;
            if (uri.getUserInfo() != null) return false;
            String host = uri.getHost();
            if (host == null || host.isBlank()) return false;
            String lower = host.toLowerCase(Locale.ROOT);
            if (lower.equals("localhost") || lower.equals("127.0.0.1") || lower.equals("::1")) return false;
            return lower.equals("google.com") || lower.endsWith(".google.com")
                || lower.equals("googleapis.com") || lower.endsWith(".googleapis.com")
                || lower.equals("youtube.com") || lower.endsWith(".youtube.com")
                || lower.equals("gstatic.com") || lower.endsWith(".gstatic.com")
                || lower.equals("googleusercontent.com") || lower.endsWith(".googleusercontent.com");
        } catch (IllegalArgumentException invalid) { return false; }
    }
}
