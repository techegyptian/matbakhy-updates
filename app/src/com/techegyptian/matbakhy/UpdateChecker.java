package com.techegyptian.matbakhy;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Looks for a newer published release by reading version.json from the public
 * updates repo. Pure Java (no Android APIs) so it can be compiled and tested on
 * a desktop JDK.
 *
 * Every failure path returns null and stays silent: no network, DNS failure,
 * timeout, bad JSON, or a missing field must never block or warn the user.
 */
public final class UpdateChecker {

    /** Tried in order. The first one that answers decides. */
    public static final String[] SOURCES = new String[] {
        "https://raw.githubusercontent.com/techegyptian/matbakhy-updates/main/version.json",
        "https://cdn.jsdelivr.net/gh/techegyptian/matbakhy-updates@main/version.json"
    };

    /** Used only when version.json has no usable url field. */
    public static final String FALLBACK_URL =
        "https://github.com/techegyptian/matbakhy-updates/releases/latest";

    private static final Pattern P_CODE = Pattern.compile("\"versionCode\"\\s*:\\s*\"?(\\d{1,9})\"?");
    private static final Pattern P_NAME = Pattern.compile("\"version\"\\s*:\\s*\"([^\"\\\\]{1,20})\"");
    private static final Pattern P_URL  = Pattern.compile("\"url\"\\s*:\\s*\"([^\"]{1,300})\"");

    private static final int MAX_BYTES = 20000;

    /** True when the last check() actually got an answer from a source. */
    public static volatile boolean serverAnswered = false;

    public static final class Info {
        public final int code;
        public final String name;
        public final String url;

        Info(int code, String name, String url) {
            this.code = code;
            this.name = name;
            this.url = url;
        }

        public String toString() {
            return "Info(" + code + ", " + name + ", " + url + ")";
        }
    }

    private UpdateChecker() {
    }

    /** Parses version.json text. Returns null when there is nothing newer to offer. */
    public static Info parse(String json, int installedCode) {
        if (json == null || json.length() > MAX_BYTES) return null;
        Matcher mc = P_CODE.matcher(json);
        if (!mc.find()) return null;
        int code;
        try {
            code = Integer.parseInt(mc.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
        if (code <= installedCode) return null;

        String name = null;
        Matcher mn = P_NAME.matcher(json);
        if (mn.find()) name = mn.group(1).trim();
        if (name == null || name.length() == 0) name = Integer.toString(code);

        String url = null;
        Matcher mu = P_URL.matcher(json);
        if (mu.find()) {
            String u = mu.group(1).trim();
            if (u.startsWith("https://")) url = u;
        }
        if (url == null) url = FALLBACK_URL;

        return new Info(code, name, url);
    }

    /** GETs a small text file. Throws on any problem. */
    public static String fetch(String urlStr) throws Exception {
        HttpURLConnection c = null;
        InputStream in = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(4000);
            c.setReadTimeout(4000);
            c.setInstanceFollowRedirects(true);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", "matbakhy-app");
            c.setRequestProperty("Accept", "application/json");
            if (c.getResponseCode() != 200) throw new IllegalStateException("http " + c.getResponseCode());
            in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_BYTES) throw new IllegalStateException("too big");
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            if (in != null) {
                try { in.close(); } catch (Exception e) { }
            }
            if (c != null) c.disconnect();
        }
    }

    /**
     * Asks each source in turn. Returns the newer release, or null when nothing
     * newer exists or nothing could be reached.
     */
    public static Info check(int installedCode) {
        serverAnswered = false;
        for (int i = 0; i < SOURCES.length; i++) {
            String json;
            try {
                json = fetch(SOURCES[i]);
            } catch (Throwable t) {
                continue;
            }
            if (!P_CODE.matcher(json).find()) continue;
            serverAnswered = true;
            return parse(json, installedCode);
        }
        return null;
    }
}
