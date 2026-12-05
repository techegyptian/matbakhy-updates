package com.techegyptian.matbakhy;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.security.cert.CertificateException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocketFactory;

/**
 * Online lookup for things the local library does not have (for example نبق).
 *
 * Free, keyless sources tried in order, each on more than one host:
 *   1. Wikipedia full-text search   (ar.wikipedia.org, ar.m.wikipedia.org, www.wikipedia.org)
 *   2. Wikipedia title suggestions  (opensearch, same hosts)
 *   3. Wikidata entity search      (www.wikidata.org)
 *   4. Wikipedia REST summary for one result
 *
 * Every failure is classified instead of being reported as "no internet":
 *   offline  no connectivity at all (the probe to www.wikipedia.org also failed)
 *   timeout  connected but nothing came back in time
 *   dns      the host name did not resolve
 *   tls      the secure connection could not be set up
 *   blocked  the server refused us (403 / 429) or asked us to slow down
 *   http     some other HTTP status
 *   parse    the server answered with something that is not the JSON we expect
 *
 * Pure Java (no Android APIs) so it compiles and runs on a desktop JDK for testing.
 */
public final class OnlineSearch {

    /* Wikimedia asks for a descriptive UA with a real contact URL or email. */
    private static final String UA =
            "MatbakhyApp/1.6 (https://github.com/techegyptian/matbakhy-updates; "
                    + "techegyptian@users.noreply.github.com) Android offline-cookbook";
    private static final int CONNECT_MS = 8000;
    private static final int READ_MS = 10000;
    private static final int PROBE_MS = 5000;
    private static final int MAX_BYTES = 400000;

    /* Hosts tried in order for the MediaWiki API. ar.m.wikipedia.org and www.wikipedia.org
       answer with a 301 to the canonical host, which HttpURLConnection follows. */
    private static final String[] API_HOSTS = { "ar.wikipedia.org", "ar.m.wikipedia.org", "www.wikipedia.org" };
    private static final String[] EN_API_HOSTS = { "en.wikipedia.org", "www.wikipedia.org" };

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
        /** ok | empty | offline | timeout | dns | tls | blocked | http | parse */
        public final String status;
        public final String source;
        public final List<Item> items;
        /** short technical detail for the "تفاصيل" line, never null */
        public final String detail;

        Result(String status, String source, List<Item> items, String detail) {
            this.status = status;
            this.source = source;
            this.items = items;
            this.detail = detail == null ? "" : detail;
        }
    }

    static final class HttpError extends Exception {
        final int code;

        HttpError(int code) {
            super("http " + code);
            this.code = code;
        }
    }

    static final class ParseError extends Exception {
        ParseError(String m) {
            super(m);
        }
    }

    private OnlineSearch() {
    }

    // ---------------------------------------------------------------- search

    public static Result search(String rawQuery) {
        String q = rawQuery == null ? "" : rawQuery.trim();
        if (q.length() < 2) return new Result("empty", "", new ArrayList<Item>(), "");
        boolean arabic = hasArabic(q);
        String lang = arabic ? "ar" : "en";
        String[] hosts = arabic ? API_HOSTS : EN_API_HOSTS;

        Failure first = null;      // the first real failure, kept for the message
        boolean answered = false;  // at least one endpoint answered properly

        String[] steps = { "wiki-search", "opensearch", "wikidata" };
        for (int s = 0; s < steps.length; s++) {
            Outcome o = run(steps[s], q, lang, hosts);
            if (o.items != null && !o.items.isEmpty()) {
                return new Result("ok", o.source, o.items, "");
            }
            if (o.items != null) answered = true;      // answered, just no results
            if (o.failure != null && first == null) first = o.failure;
        }

        if (answered) return new Result("empty", "", new ArrayList<Item>(), "");

        Failure f = first == null ? new Failure("io", "no endpoint answered", "") : first;
        /* Nothing worked. Before blaming the phone, check whether the phone has data at all. */
        boolean hasNetwork = probe();
        String status;
        if (!hasNetwork) {
            status = "offline";
        } else {
            status = f.kind;
        }
        return new Result(status, "", new ArrayList<Item>(), f.detail);
    }

    static final class Failure {
        final String kind;
        final String detail;

        Failure(String kind, String detail, String ignored) {
            this.kind = kind;
            this.detail = detail;
        }
    }

    private static final class Outcome {
        List<Item> items;   // null when the endpoint failed
        String source;
        Failure failure;
    }

    private static Outcome run(String step, String q, String lang, String[] hosts) {
        Outcome out = new Outcome();
        Failure first = null;
        for (int h = 0; h < hosts.length; h++) {
            String host = hosts[h];
            try {
                if ("wiki-search".equals(step)) {
                    out.items = wikiSearch(q, lang, host);
                    out.source = host;
                } else if ("opensearch".equals(step)) {
                    out.items = openSearch(q, lang, host);
                    out.source = host;
                } else {
                    if (h > 0) break;  // wikidata has a single host
                    out.items = wikidata(q);
                    out.source = "www.wikidata.org";
                }
                return out;
            } catch (Throwable t) {
                Failure f = classify(t, host);
                if (first == null) first = f;
                /* A blocked or malformed answer will repeat on every host: stop early. */
                if ("blocked".equals(f.kind) || "parse".equals(f.kind)) break;
            }
        }
        out.items = null;
        out.failure = first;
        return out;
    }

    /** Turns an exception into a user-explainable kind plus a short technical detail. */
    static Failure classify(Throwable t, String host) {
        if (t instanceof HttpError) {
            int c = ((HttpError) t).code;
            String kind = (c == 403 || c == 429 || c == 401) ? "blocked" : "http";
            return new Failure(kind, "HTTP " + c + " من " + host, null);
        }
        if (t instanceof ParseError) {
            return new Failure("parse", "رد غير متوقع من " + host, null);
        }
        if (t instanceof UnknownHostException) {
            return new Failure("dns", "اسم الموقع مش بيتحل (" + host + ")", null);
        }
        if (t instanceof SocketTimeoutException) {
            return new Failure("timeout", "السيرفر ماردّش في الوقت (" + host + ")", null);
        }
        if (t instanceof SSLException || t instanceof CertificateException) {
            return new Failure("tls", "اتصال مشفر فشل (" + t.getClass().getSimpleName() + ")", null);
        }
        String name = t.getClass().getSimpleName();
        String msg = t.getMessage() == null ? "" : t.getMessage();
        if (msg.length() > 60) msg = msg.substring(0, 60);
        return new Failure("http", name + (msg.length() > 0 ? ": " + msg : "") + " (" + host + ")", null);
    }

    /** Small, cheap request to a reliable host: does this phone have working data right now? */
    static boolean probe() {
        HttpURLConnection c = null;
        try {
            c = open("https://www.wikipedia.org/", PROBE_MS, PROBE_MS);
            c.setRequestMethod("HEAD");
            int rc = c.getResponseCode();
            return rc > 0 && rc < 500;
        } catch (Throwable t) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Source 1: Wikipedia full-text search on one host. */
    private static List<Item> wikiSearch(String q, String lang, String host) throws Exception {
        String url = "https://" + host + "/w/api.php?action=query&list=search&srsearch="
                + enc(q) + "&srlimit=6&srprop=snippet&format=json&formatversion=2";
        Map<String, Object> root = MiniJson.asObj(parse(get(url)));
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
        return out;
    }

    /** Source 2: Wikipedia opensearch title suggestions on one host. */
    private static List<Item> openSearch(String q, String lang, String host) throws Exception {
        String url = "https://" + host + "/w/api.php?action=opensearch&search=" + enc(q)
                + "&limit=6&namespace=0&format=json";
        List<Object> root = MiniJson.asList(parse(get(url)));
        List<Item> out = new ArrayList<Item>();
        if (root == null || root.size() < 4) return out;
        List<Object> titles = MiniJson.asList(root.get(1));
        List<Object> descs = MiniJson.asList(root.get(2));
        List<Object> urls = MiniJson.asList(root.get(3));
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
        return out;
    }

    /** Source 3: Wikidata labels and descriptions. */
    private static List<Item> wikidata(String q) throws Exception {
        String url = "https://www.wikidata.org/w/api.php?action=wbsearchentities&search=" + enc(q)
                + "&language=ar&uselang=ar&limit=6&format=json";
        Map<String, Object> root = MiniJson.asObj(parse(get(url)));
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
        return out;
    }

    // --------------------------------------------------------------- summary

    /** {title, extract} for one result, or null when it cannot be fetched. */
    public static String[] summary(String title) {
        if (title == null || title.length() == 0) return null;
        String lang = hasArabic(title) ? "ar" : "en";
        String[] hosts = lang.equals("ar") ? API_HOSTS : EN_API_HOSTS;
        for (int h = 0; h < hosts.length; h++) {
            try {
                String url = "https://" + hosts[h] + "/api/rest_v1/page/summary/"
                        + enc(title.replace(' ', '_'));
                Map<String, Object> root = MiniJson.asObj(parse(get(url)));
                String extract = MiniJson.str(root, "extract");
                String t = MiniJson.str(root, "title");
                if (extract == null || extract.length() == 0) continue;
                return new String[] { t == null ? title : t, extract };
            } catch (Throwable ignored) {
                /* try the next host */
            }
        }
        return null;
    }

    // ------------------------------------------------------------ json output

    public static String searchJson(String query) {
        Result r = search(query);
        StringBuilder b = new StringBuilder(512);
        b.append("{\"status\":").append(MiniJson.quote(r.status));
        b.append(",\"source\":").append(MiniJson.quote(r.source));
        b.append(",\"detail\":").append(MiniJson.quote(r.detail));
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
        if (s == null) return "{\"status\":\"none\",\"why\":\"التفاصيل مش متاحة دلوقتي\"}";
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

    /** Parses JSON, turning anything unexpected into a ParseError we can explain. */
    static Object parse(String body) throws Exception {
        if (body == null || body.length() == 0) throw new ParseError("empty body");
        char c = body.charAt(0);
        if (c != '{' && c != '[') throw new ParseError("not json");
        try {
            return MiniJson.parse(body);
        } catch (Throwable t) {
            throw new ParseError("bad json");
        }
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

    /** TLS 1.2+ socket factory: some Android builds still offer 1.0/1.1 first and Wikimedia refuses. */
    static SSLSocketFactory tlsFactory() {
        String[] protocols = { "TLSv1.3", "TLSv1.2" };
        for (int i = 0; i < protocols.length; i++) {
            try {
                SSLContext ctx = SSLContext.getInstance(protocols[i]);
                ctx.init(null, null, null);
                return ctx.getSocketFactory();
            } catch (Throwable ignored) {
                /* try the next protocol */
            }
        }
        try {
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, null, null);
            return ctx.getSocketFactory();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static HttpURLConnection open(String urlStr, int connectMs, int readMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        c.setInstanceFollowRedirects(true);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Accept-Encoding", "gzip");
        if (c instanceof HttpsURLConnection) {
            SSLSocketFactory f = tlsFactory();
            if (f != null) ((HttpsURLConnection) c).setSSLSocketFactory(f);
        }
        return c;
    }

    public static String get(String urlStr) throws Exception {
        HttpURLConnection c = null;
        InputStream in = null;
        try {
            c = open(urlStr, CONNECT_MS, READ_MS);
            int rc = c.getResponseCode();
            if (rc != 200) throw new HttpError(rc);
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
