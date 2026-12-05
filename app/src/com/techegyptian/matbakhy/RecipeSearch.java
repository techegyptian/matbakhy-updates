package com.techegyptian.matbakhy;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;

/**
 * Recipe video search for the app: he wants "طريقة عمل الأكلة" from YouTube/TikTok style
 * videos, not an encyclopedia article.
 *
 * Keyless sources, tried in order:
 *   1. Piped public API instances  (/search?q=...&filter=videos)
 *   2. Invidious public API instances (/api/v1/search?q=...&type=video)
 *
 * Two queries: "طريقة عمل <الأكلة> المصري" first, and if the results are thin or clearly not
 * Egyptian, a second "طريقة عمل <الأكلة>" whose results are merged after the first ones.
 *
 * Failures are classified exactly like the online search (offline / timeout / dns / tls /
 * blocked / http / parse) with a short Arabic "detail" the UI shows under the message.
 * Pure Java so it compiles and runs on a desktop JDK for tests.
 */
public final class RecipeSearch {

    static final String UA =
            "MatbakhyApp/1.7 (https://github.com/techegyptian/matbakhy-updates; "
                    + "techegyptian@users.noreply.github.com) Android offline-cookbook";
    private static final int CONNECT_MS = 8000;
    private static final int READ_MS = 10000;
    private static final int MAX_BYTES = 500000;

    static final String[] PIPED = {
            "https://api.piped.private.coffee",
            "https://pipedapi.ducks.party"
    };
    static final String[] INVIDIOUS = {
            "https://invidious.materialio.us"
    };

    public static final class Video {
        public final String id;
        public final String title;
        public final String channel;
        public final int duration;
        public final String thumb;
        public final String source;
        public final String when;
        public final long views;

        Video(String id, String title, String channel, int duration, String thumb,
              String source, String when, long views) {
            this.id = id;
            this.title = title;
            this.channel = channel;
            this.duration = duration;
            this.thumb = thumb;
            this.source = source;
            this.when = when;
            this.views = views;
        }
    }

    public static final class Result {
        /** ok | empty | offline | timeout | dns | tls | blocked | http | parse */
        public final String status;
        public final String source;
        public final String detail;
        public final List<Video> items;

        Result(String status, String source, String detail, List<Video> items) {
            this.status = status;
            this.source = source == null ? "" : source;
            this.detail = detail == null ? "" : detail;
            this.items = items;
        }
    }

    private RecipeSearch() {
    }

    // ---------------------------------------------------------------- search

    public static Result search(String rawQuery) {
        String q = rawQuery == null ? "" : rawQuery.trim();
        if (q.length() < 2) return new Result("empty", "", "", new ArrayList<Video>());

        String egyptian = "طريقة عمل " + q + " المصري";
        Attempt first = attempt(egyptian);
        List<Video> items = new ArrayList<Video>(first.items);

        boolean wantSecond = items.size() < 3 || !looksEgyptian(items);
        if (wantSecond) {
            Attempt second = attempt("طريقة عمل " + q);
            merge(items, second.items);
            if (first.source.length() == 0 && second.source.length() > 0) first.source = second.source;
            if (first.detail.length() == 0 && second.detail.length() > 0) first.detail = second.detail;
            if (items.isEmpty() && second.failure != null && first.failure == null) first.failure = second.failure;
        }

        if (!items.isEmpty()) {
            return new Result("ok", first.source, "", trim(items));
        }
        if (first.failure == null) {
            return new Result("empty", first.source, "", new ArrayList<Video>());
        }
        boolean hasNetwork = OnlineSearch.probe();
        String status = hasNetwork ? first.failure.kind : "offline";
        return new Result(status, "", first.failure.detail, new ArrayList<Video>());
    }

    private static List<Video> trim(List<Video> items) {
        return items.size() > 12 ? new ArrayList<Video>(items.subList(0, 12)) : items;
    }

    private static void merge(List<Video> into, List<Video> more) {
        Map<String, Boolean> seen = new LinkedHashMap<String, Boolean>();
        for (int k = 0; k < into.size(); k++) seen.put(into.get(k).id, Boolean.TRUE);
        for (int k = 0; k < more.size(); k++) {
            Video v = more.get(k);
            if (v.id.length() == 0 || seen.containsKey(v.id)) continue;
            seen.put(v.id, Boolean.TRUE);
            into.add(v);
        }
    }

    /** Do the first few results look Egyptian? Used to decide whether to widen the query. */
    static boolean looksEgyptian(List<Video> items) {
        int n = Math.min(3, items.size());
        for (int k = 0; k < n; k++) {
            Video v = items.get(k);
            String s = v.title + " " + v.channel;
            if (s.indexOf("مصر") >= 0 || s.indexOf("بلدي") >= 0 || s.indexOf("بالبيت") >= 0
                    || s.indexOf("بيتي") >= 0 || s.indexOf("أكل بيتي") >= 0) {
                return true;
            }
        }
        return false;
    }

    private static final class Attempt {
        List<Video> items = new ArrayList<Video>();
        String source = "";
        String detail = "";
        OnlineSearch.Failure failure;
    }

    private static Attempt attempt(String query) {
        Attempt a = new Attempt();
        String enc = enc(query);
        for (int k = 0; k < PIPED.length; k++) {
            try {
                a.items = piped(PIPED[k], enc);
                a.source = "piped:" + hostOf(PIPED[k]);
                return a;
            } catch (Throwable t) {
                if (a.failure == null) a.failure = OnlineSearch.classify(t, hostOf(PIPED[k]));
                if (isFatal(a.failure)) return a;
            }
        }
        for (int k = 0; k < INVIDIOUS.length; k++) {
            try {
                a.items = invidious(INVIDIOUS[k], enc);
                a.source = "invidious:" + hostOf(INVIDIOUS[k]);
                return a;
            } catch (Throwable t) {
                if (a.failure == null) a.failure = OnlineSearch.classify(t, hostOf(INVIDIOUS[k]));
                if (isFatal(a.failure)) return a;
            }
        }
        a.detail = a.failure == null ? "" : a.failure.detail;
        return a;
    }

    private static boolean isFatal(OnlineSearch.Failure f) {
        return f != null && ("blocked".equals(f.kind) || "parse".equals(f.kind));
    }

    private static String hostOf(String base) {
        String s = base.replace("https://", "").replace("http://", "");
        int slash = s.indexOf('/');
        return slash > 0 ? s.substring(0, slash) : s;
    }

    /** Piped: /search?q=...&filter=videos */
    static List<Video> piped(String base, String encQuery) throws Exception {
        String url = base + "/search?q=" + encQuery + "&filter=videos";
        Map<String, Object> root = MiniJson.asObj(OnlineSearch.parse(get(url)));
        List<Object> arr = root == null ? null : MiniJson.asList(root.get("items"));
        List<Video> out = new ArrayList<Video>();
        if (arr == null) return out;
        for (int k = 0; k < arr.size() && out.size() < 20; k++) {
            Map<String, Object> p = MiniJson.asObj(arr.get(k));
            if (p == null) continue;
            String type = MiniJson.str(p, "type");
            if (type != null && !"stream".equals(type)) continue;
            String watchUrl = MiniJson.str(p, "url");
            String id = videoId(watchUrl, MiniJson.str(p, "thumbnail"));
            String title = MiniJson.str(p, "title");
            if (id.length() == 0 || title == null || title.length() == 0) continue;
            int dur = (int) num(p, "duration");
            out.add(new Video(id, title, nn(MiniJson.str(p, "uploaderName")), dur, thumb(id),
                    "يوتيوب", nn(MiniJson.str(p, "uploadedDate")), (long) num(p, "views")));
        }
        return out;
    }

    /** Invidious: /api/v1/search?q=...&type=video */
    static List<Video> invidious(String base, String encQuery) throws Exception {
        String url = base + "/api/v1/search?q=" + encQuery + "&type=video";
        List<Object> arr = MiniJson.asList(OnlineSearch.parse(get(url)));
        List<Video> out = new ArrayList<Video>();
        if (arr == null) return out;
        for (int k = 0; k < arr.size() && out.size() < 20; k++) {
            Map<String, Object> p = MiniJson.asObj(arr.get(k));
            if (p == null) continue;
            String id = nn(MiniJson.str(p, "videoId"));
            String title = MiniJson.str(p, "title");
            if (id.length() == 0 || title == null || title.length() == 0) continue;
            out.add(new Video(id, title, nn(MiniJson.str(p, "author")), (int) num(p, "lengthSeconds"),
                    thumb(id), "يوتيوب", nn(MiniJson.str(p, "publishedText")), (long) num(p, "viewCount")));
        }
        return out;
    }

    // --------------------------------------------------------------- helpers

    /** Video id from a "/watch?v=ID" url or from a thumbnail path "/vi/ID/...". */
    static String videoId(String watchUrl, String thumbnail) {
        String u = nn(watchUrl);
        int v = u.indexOf("v=");
        if (v >= 0) {
            String id = u.substring(v + 2);
            int amp = id.indexOf('&');
            if (amp > 0) id = id.substring(0, amp);
            if (id.length() >= 6) return id;
        }
        String t = nn(thumbnail);
        int vi = t.indexOf("/vi/");
        if (vi >= 0) {
            String rest = t.substring(vi + 4);
            int slash = rest.indexOf('/');
            if (slash > 6) return rest.substring(0, slash);
        }
        return "";
    }

    /** Direct YouTube thumbnail: independent of which instance answered. */
    static String thumb(String id) {
        return "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg";
    }

    private static double num(Map<String, Object> p, String key) {
        if (p == null) return 0;
        Object o = p.get(key);
        if (o instanceof Number) return ((Number) o).doubleValue();
        if (o instanceof String) {
            try {
                return Double.parseDouble((String) o);
            } catch (Exception e) {
                return 0;
            }
        }
        return 0;
    }

    private static String nn(String s) {
        return s == null ? "" : s;
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    // ------------------------------------------------------------ json output

    public static String searchJson(String query) {
        Result r = search(query);
        StringBuilder b = new StringBuilder(1024);
        b.append("{\"status\":").append(MiniJson.quote(r.status));
        b.append(",\"source\":").append(MiniJson.quote(r.source));
        b.append(",\"detail\":").append(MiniJson.quote(r.detail));
        b.append(",\"results\":[");
        for (int k = 0; k < r.items.size(); k++) {
            Video v = r.items.get(k);
            if (k > 0) b.append(',');
            b.append("{\"id\":").append(MiniJson.quote(v.id));
            b.append(",\"t\":").append(MiniJson.quote(v.title));
            b.append(",\"ch\":").append(MiniJson.quote(v.channel));
            b.append(",\"dur\":").append(v.duration);
            b.append(",\"th\":").append(MiniJson.quote(v.thumb));
            b.append(",\"w\":").append(MiniJson.quote(v.when));
            b.append(",\"v\":").append(v.views);
            b.append(",\"src\":").append(MiniJson.quote(v.source)).append('}');
        }
        b.append("]}");
        return b.toString();
    }

    // ------------------------------------------------------------------ http

    static String get(String urlStr) throws Exception {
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
            c.setRequestProperty("Accept-Encoding", "gzip");
            if (c instanceof HttpsURLConnection) {
                SSLSocketFactory f = OnlineSearch.tlsFactory();
                if (f != null) ((HttpsURLConnection) c).setSSLSocketFactory(f);
            }
            int rc = c.getResponseCode();
            if (rc != 200) throw new OnlineSearch.HttpError(rc);
            String enc = c.getContentEncoding();
            in = c.getInputStream();
            if (enc != null && enc.toLowerCase().indexOf("gzip") >= 0) in = new GZIPInputStream(in);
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
