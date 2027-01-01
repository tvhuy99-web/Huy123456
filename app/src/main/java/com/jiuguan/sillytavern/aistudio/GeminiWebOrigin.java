package com.jiuguan.sillytavern.aistudio;

import java.net.URI;

final class GeminiWebOrigin {
    static final String ORIGIN = "https://gemini.google.com";
    static final String HOME = ORIGIN + "/app";

    private static URI parseHttps(String url) {
        if (url == null) return null;
        try {
            URI uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme())) return null;
            if (uri.getUserInfo() != null) return null;
            if (uri.getPort() != -1 && uri.getPort() != 443) return null;
            if (uri.getHost() == null) return null;
            return uri;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static boolean matches(String url, String host) {
        URI uri = parseHttps(url);
        return uri != null && host.equalsIgnoreCase(uri.getHost());
    }

    static boolean isGemini(String url) {
        return matches(url, "gemini.google.com");
    }

    static boolean isLogin(String url) {
        return matches(url, "accounts.google.com")
            || matches(url, "myaccount.google.com")
            || matches(url, "consent.google.com")
            || matches(url, "accounts.youtube.com");
    }

    static boolean allowed(String url) {
        if (isGemini(url) || isLogin(url)) return true;
        URI uri = parseHttps(url);
        if (uri == null) return false;
        String host = uri.getHost().toLowerCase(java.util.Locale.ROOT);
        return host.equals("google.com")
            || host.equals("www.google.com")
            || host.equals("ogs.google.com")
            || host.equals("gds.google.com")
            || host.equals("workspace.google.com");
    }
}
