package com.techegyptian.matbakhy;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Online lookup for things the local library does not have (for example نبق).
 *
 * Free, keyless sources, tried in order with short timeouts:
 *   1. Wikipedia full-text search (Arabic for Arabic queries, English otherwise)
 *   2. Wikipedia title suggestions (opensearch)
 *   3. Wikidata entities
 * Opening a result fetches the Wikipedia summary for it.
 *
 * Pure Java (no Android APIs) so it can be compiled and tested on a desktop JDK.
 * Nothing here can block the caller: every path returns within a few seconds and
 * failures come back as a status the UI can explain ("offline" / "busy").
 */
public final class OnlineSearch {

    private static final String UA = "MatbakhyApp/1.4 (Android; offline cookbook; contact: techegyptian)";
    private static final int CONNECT_MS = 3500;
    private static final int READ_MS = 4500;
    private static final int MAX_BYTES = 400000;

    public static final class Item {
        public final String title;
        public final String snippet;
        public final String url;
        public final String source;

        Item(String title, String snippet, String url, String source) {
            this.title = title;
            this.snippet = snippet;
            this.url = url;
            this.source = source;
        }
    }

    public static final class Result {
        /** ok | empty | busy | offline */
        public final String status;
        public final String source;
        public final List<Item> items;

        Result(String status, String source, List<Item> items) {
            this.status = status;
            this.source = source;
            this.items = items;
        }
    }

    static final class HttpError extends Exception {
        final int code;

        HttpError(int code) {
            super("http " + code);
            this.code = code;
        }
    }

    private OnlineSearch() {
    }

    // ---------------------------------------------------------------- search

    public static Result search(String rawQuery) {
        String q = rawQuery == null ? "" : rawQuery.trim();
        if (q.length() < 2) return new Result("empty", "", new ArrayList<Item>());
        String lang = hasArabic(q) ? "ar" : "en";

        boolean answered = false;
        boolean busy = false;

        Result r = tryWikiSearch(q, lang);
        if (r != null) {
            answered = true;
            if (!r.items.isEmpty()) return r;
        } else {
            busy = busy || lastWasBusy;
        }
        r = tryOpenSearch(q, lang);
        if (r != null) {
            answered = true;
            if (!r.items.isEmpty()) return r;
        } else {
            busy = busy || lastWasBusy;
        }
        r = tryWikidata(q);
        if (r != null) {
            answered = true;
            if (!r.items.isEmpty()) return r;
        } else {
            busy = busy || lastWasBusy;
        }

        if (answered) return new Result("empty", "", new ArrayList<Item>());
        return new Result(busy ? "busy" : "offline", "", new ArrayList<Item>());
    }

    /** Set by each try* call: true when the failure was a rate limit rather than no network. */
    private static boolean lastWasBusy;

    private static String markBusy(Throwable t) {
        lastWasBusy = t instanceof HttpError && ((HttpError) t).code == 429;
        return null;
    }

    /** Source 1: Wikipedia full-text search. */
    private static Result tryWikiSearch(String q, String lang) {
        lastWasBusy = false;
        try {
            String url = "https://" + lang + ".wikipedia.org/w/api.php?action=query&list=search&srsearch="
                    + enc(q) + "&srlimit=6&srprop=snippet&format=json&formatversion=2";
            Map<String, Object> root = MiniJson.asObj(MiniJson.parse(get(url)));
            Map<String, Object> query = MiniJson.asObj(root == null ? null : root.get("query"));
            List<Object> arr = query == null ? null : MiniJson.asList(query.get("search"));
            List<Item> out = new ArrayList<Item>();
            if (arr != null) {
                for (int k = 0; k < arr.size() && out.size() < 6; k++) {
                    Map<String, Object> p = MiniJson.asObj(arr.get(k));
                    String title = MiniJson.str(p, "title");
                    if (title == null || title.length() == 0) continue;
                    out.add(new Item(title, clean(MiniJson.str(p, "snippet")), wikiUrl(title, lang), "ويكيبيديا"));
                }
            }
            return new Result(out.isEmpty() ? "empty" : "ok", lang + ".wikipedia", out);
        } catch (Throwable t) {
            markBusy(t);
            return null;
        }
    }

    /** Source 2: Wikipedia opensearch title suggestions. */
    private static Result tryOpenSearch(String q, String lang) {
        lastWasBusy = false;
        try {
            String url = "https://" + lang + ".wikipedia.org/w/api.php?action=opensearch&search=" + enc(q)
                    + "&limit=6&namespace=0&format=json";
            List<Object> root = MiniJson.asList(MiniJson.parse(get(url)));
            if (root == null || root.size() < 4) return new Result("empty", lang + ".wikipedia", new ArrayList<Item>());
            List<Object> titles = MiniJson.asList(root.get(1));
            List<Object> descs = MiniJson.asList(root.get(2));
            List<Object> urls = MiniJson.asList(root.get(3));
            List<Item> out = new ArrayList<Item>();
            if (titles != null) {
                for (int k = 0; k < titles.size() && out.size() < 6; k++) {
                    Object t = titles.get(k);
                    if (!(t instanceof String) || ((String) t).length() == 0) continue;
                    String d = descs != null && k < descs.size() && descs.get(k) instanceof String
                            ? (String) descs.get(k) : "";
                    String u = urls != null && k < urls.size() && urls.get(k) instanceof String
                            ? (String) urls.get(k) : wikiUrl((String) t, lang);
                    out.add(new Item((String) t, d, u, "ويكيبيديا"));
                }
            }
            return new Result(out.isEmpty() ? "empty" : "ok", lang + ".wikipedia", out);
        } catch (Throwable t) {
            markBusy(t);
            return null;
        }
    }

    /** Source 3: Wikidata labels and descriptions. */
    private static Result tryWikidata(String q) {
        lastWasBusy = false;
        try {
            String url = "https://www.wikidata.org/w/api.php?action=wbsearchentities&search=" + enc(q)
                    + "&language=ar&uselang=ar&limit=6&format=json";
            Map<String, Object> root = MiniJson.asObj(MiniJson.parse(get(url)));
            List<Object> arr = root == null ? null : MiniJson.asList(root.get("search"));
            List<Item> out = new ArrayList<Item>();
            if (arr != null) {
                for (int k = 0; k < arr.size() && out.size() < 6; k++) {
                    Map<String, Object> p = MiniJson.asObj(arr.get(k));
                    String label = MiniJson.str(p, "label");
                    String id = MiniJson.str(p, "id");
                    if (label == null || id == null) continue;
                    out.add(new Item(label, MiniJson.str(p, "description"),
                            "https://www.wikidata.org/wiki/" + enc(id), "ويكي بيانات"));
                }
            }
            return new Result(out.isEmpty() ? "empty" : "ok", "wikidata", out);
        } catch (Throwable t) {
            markBusy(t);
            return null;
        }
    }

    // --------------------------------------------------------------- summary

    /** {title, extract} for one result, or null when it cannot be fetched. */
    public static String[] summary(String title) {
        if (title == null || title.length() == 0) return null;
        String lang = hasArabic(title) ? "ar" : "en";
        try {
            String url = "https://" + lang + ".wikipedia.org/api/rest_v1/page/summary/"
                    + enc(title.replace(' ', '_'));
            Map<String, Object> root = MiniJson.asObj(MiniJson.parse(get(url)));
            String extract = MiniJson.str(root, "extract");
            String t = MiniJson.str(root, "title");
            if (extract == null || extract.length() == 0) return null;
            return new String[] { t == null ? title : t, extract };
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------ json output

    public static String searchJson(String query) {
        Result r = search(query);
        StringBuilder b = new StringBuilder(512);
        b.append("{\"status\":").append(MiniJson.quote(r.status));
        b.append(",\"source\":").append(MiniJson.quote(r.source));
        b.append(",\"results\":[");
        for (int k = 0; k < r.items.size(); k++) {
            Item it = r.items.get(k);
            if (k > 0) b.append(',');
            b.append("{\"t\":").append(MiniJson.quote(it.title));
            b.append(",\"s\":").append(MiniJson.quote(it.snippet));
            b.append(",\"u\":").append(MiniJson.quote(it.url));
            b.append(",\"src\":").append(MiniJson.quote(it.source)).append('}');
        }
        b.append("]}");
        return b.toString();
    }

    public static String summaryJson(String title) {
        String[] s = summary(title);
        if (s == null) return "{\"status\":\"none\"}";
        return "{\"status\":\"ok\",\"title\":" + MiniJson.quote(s[0]) + ",\"text\":" + MiniJson.quote(s[1]) + "}";
    }

    // ----------------------------------------------------------------- utils

    static boolean hasArabic(String s) {
        if (s == null) return false;
        for (int k = 0; k < s.length(); k++) {
            char c = s.charAt(k);
            if (c >= 0x0600 && c <= 0x06FF) return true;
        }
        return false;
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private static String wikiUrl(String title, String lang) {
        return "https://" + lang + ".wikipedia.org/wiki/" + enc(title.replace(' ', '_')).replace("+", "%20");
    }

    /** Strips the searchmatch markup and entities from a snippet. */
    static String clean(String s) {
        if (s == null) return "";
        String t = s.replaceAll("<[^>]*>", "");
        t = t.replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
                .replace("&amp;", "&");
        t = t.replaceAll("\\s+", " ").trim();
        if (t.length() > 220) t = t.substring(0, 217) + "…";
        return t;
    }

    public static String get(String urlStr) throws Exception {
        HttpURLConnection c = null;
        InputStream in = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(CONNECT_MS);
            c.setReadTimeout(READ_MS);
            c.setInstanceFollowRedirects(true);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "application/json");
            int rc = c.getResponseCode();
            if (rc == 429) throw new HttpError(429);
            if (rc != 200) throw new HttpError(rc);
            in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_BYTES) throw new IllegalStateException("too big");
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            if (in != null) { try { in.close(); } catch (Exception e) { } }
            if (c != null) c.disconnect();
        }
    }
}
