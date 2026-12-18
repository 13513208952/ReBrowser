package io.rebrowser;

import java.net.URI;
import java.net.URLEncoder;
import java.io.UnsupportedEncodingException;
import java.util.Locale;

public final class BrowserRules {
    private BrowserRules() {}
    public static String wallpaper(boolean tablet, boolean landscape, String chosen) {
        if (!chosen.isEmpty()) return chosen;
        return tablet && landscape ? "classic" : "orb";
    }
    public static boolean verified(String url, String verifiedHost) {
        if (verifiedHost.isEmpty() || !url.regionMatches(true,0,"https://",0,8)) return false;
        return verifiedHost.equalsIgnoreCase(URI.create(url).getHost());
    }
    public static boolean web(String url) {
        if (url == null) return false;
        try {
            URI u = URI.create(url);
            return ("https".equalsIgnoreCase(u.getScheme()) || "http".equalsIgnoreCase(u.getScheme()))
                    && u.getHost() != null && u.getRawUserInfo() == null;
        } catch (IllegalArgumentException badUrl) { return false; }
    }
    public static String address(String input, String engine) {
        String text = input.trim();
        if (text.isEmpty()) return "";
        if (web(text)) return text;
        String url = "https://" + text;
        if (web(url) && (URI.create(url).getHost().contains(".") || URI.create(url).getHost().equals("localhost"))) return url;
        String prefix = switch (engine) {
            case "google" -> "https://www.google.com/search?q=";
            case "duckduckgo" -> "https://duckduckgo.com/?q=";
            case "baidu" -> "https://www.baidu.com/s?wd=";
            default -> "https://www.bing.com/search?q=";
        };
        try { return prefix + URLEncoder.encode(text, "UTF-8"); }
        catch (UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }
    public static boolean within(String url, String domain) {
        if (!web(url)) return false;
        String host = URI.create(url).getHost().toLowerCase(Locale.ROOT);
        return url.regionMatches(true,0,"https://",0,8) && (host.equals(domain) || host.endsWith("."+domain));
    }
}
