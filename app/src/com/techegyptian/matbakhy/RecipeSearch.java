package com.techegyptian.matbakhy;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;

/**
 * Recipe video search, layered so one dead source never leaves him with nothing.
 *
 *   1. Piped public API instances      (/search?q=...&filter=videos)
 *   2. Invidious public API instances  (/api/v1/search?q=...&type=video)
 *   3. YouTube's own results page      (keyless HTML, the ytInitialData blob)
 *   4. Bing                            (keyless RSS, then the results page)
 *   5. DuckDuckGo HTML                 (keyless, watch links out of the redirects)
 *
 * A source counts as failed when it does not answer, answers with an error, or answers 200 with
 * a body that is not the shape we expect: that last case used to stop the whole search, and it
 * is the reason a phone could show "the site answered unexpectedly" while other sources were
 * fine. Now every failed source is recorded in the "detail" line and the next one is tried.
 *
 * Two queries: "طريقة عمل <الأكلة> المصري" first, and if the results are thin or clearly not
 * Egyptian, a second "طريقة عمل <الأكلة>" merged after the first ones.
 */
public final class RecipeSearch {

    static final String UA =
            "MatbakhyApp/1.8 (https://github.com/techegyptian/matbakhy-updates; "
                    + "techegyptian@users.noreply.github.com) Android offline-cookbook";
    private static final int CONNECT_MS = 6000;
    private static final int READ_MS = 8000;
    private static final int MAX_BYTES = 500000;
    private static final int MAX_PAGE_BYTES = 3000000;
    /** A search stops opening new sources after this long. */
    private static final long BUDGET_MS = 22000;
    /** Enough results to stop asking more sources. */
    private static final int GOOD = 3;

    static final String[] PIPED = Instances.PIPED;
    static final String[] INVIDIOUS = Instances.INVIDIOUS;

    /** Tests only: swap the API layers so the fallback chain can be exercised end to end. */
    static String[] pipedForTest;
    static String[] invidiousForTest;

    public static final class Video {
        public final String id;
        public final String title;
        public final String channel;
        public final int duration;
        public final String thumb;
        public final String source;
        public final String when;
        public final long views;
        /** Ready-made subtitle (localized view count and age) when the source gives text, not numbers. */
        public final String sub;

        Video(String id, String title, String channel, int duration, String thumb,
              String source, String when, long views, String sub) {
            this.id = id;
            this.title = title;
            this.channel = channel;
            this.duration = duration;
            this.thumb = thumb;
            this.source = source;
            this.when = when;
            this.views = views;
            this.sub = sub == null ? "" : sub;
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

        long deadline = System.currentTimeMillis() + BUDGET_MS;
        Attempt first = attempt("طريقة عمل " + q + " المصري", deadline);
        if (first.offline) return new Result("offline", "", first.trace(), new ArrayList<Video>());
        List<Video> items = new ArrayList<Video>(first.items);

        boolean wantSecond = items.size() < GOOD || !looksEgyptian(items);
        if (wantSecond && System.currentTimeMillis() < deadline) {
            Attempt second = attempt("طريقة عمل " + q, deadline);
            if (second.offline) {
                if (items.isEmpty()) return new Result("offline", "", second.trace(), items);
            } else {
                merge(items, second.items);
                if (first.source.length() == 0 && second.source.length() > 0) first.source = second.source;
                if (items.isEmpty()) first.failure = second.failure;
                first.notes.addAll(second.notes);
            }
        }

        if (!items.isEmpty()) {
            return new Result("ok", first.source, "", trim(items));
        }
        if (first.emptyOnly()) {
            return new Result("empty", first.source, first.trace(), new ArrayList<Video>());
        }
        String status = first.failure == null ? "parse" : first.failure.kind;
        return new Result(status, "", first.trace(), new ArrayList<Video>());
    }

    private static List<Video> trim(List<Video> items) {
        return items.size() > 12 ? new ArrayList<Video>(items.subList(0, 12)) : items;
    }

    private static void merge(List<Video> into, List<Video> more) {
        Set<String> seen = new LinkedHashSet<String>();
        for (int k = 0; k < into.size(); k++) seen.add(into.get(k).id);
        for (int k = 0; k < more.size(); k++) {
            Video v = more.get(k);
            if (v.id.length() == 0 || seen.contains(v.id)) continue;
            seen.add(v.id);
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
        final List<Video> items = new ArrayList<Video>();
        final List<String> notes = new ArrayList<String>();
        String source = "";
        boolean offline;
        boolean sawEmpty;
        OnlineSearch.Failure failure;

        void ok(String name) {
            if (source.length() == 0) source = name;
        }

        void note(String name, String what) {
            if (notes.size() < 8) notes.add(name + " " + what);
        }

        boolean emptyOnly() {
            return sawEmpty && failure == null;
        }

        String trace() {
            if (offline) return "مفيش نت";
            StringBuilder b = new StringBuilder();
            for (int k = 0; k < notes.size(); k++) {
                if (k > 0) b.append(" · ");
                b.append(notes.get(k));
            }
            if (b.length() > 220) b.setLength(220);
            return b.toString();
        }
    }

    private static void fail(Attempt a, String name, Throwable t) {
        OnlineSearch.Failure f = OnlineSearch.classify(t, name);
        if (a.failure == null) a.failure = f;
        a.note(name, shortKind(f));
    }

    private static String shortKind(OnlineSearch.Failure f) {
        if (f == null) return "?";
        if ("http".equals(f.kind) || "blocked".equals(f.kind)) {
            String d = f.detail == null ? "" : f.detail;
            int i = d.indexOf("HTTP ");
            if (i >= 0) {
                int j = i + 5;
                int k = j;
                while (k < d.length() && Character.isDigit(d.charAt(k))) k++;
                if (k > j) return f.kind + d.substring(j, k);
            }
            return f.kind;
        }
        return f.kind;
    }

    private static Attempt attempt(String query, long deadline) {
        Attempt a = new Attempt();
        boolean probed = false;

        String[] pipedList = pipedForTest != null ? pipedForTest : PIPED;
        String[] invList = invidiousForTest != null ? invidiousForTest : INVIDIOUS;

        for (int k = 0; k < pipedList.length && a.items.size() < GOOD; k++) {
            if (System.currentTimeMillis() > deadline) break;
            String name = "piped:" + hostOf(pipedList[k]);
            try {
                List<Video> v = piped(pipedList[k], enc(query));
                if (v.isEmpty()) { a.sawEmpty = true; a.note(name, "فاضي"); continue; }
                a.ok(name);
                merge(a.items, v);
            } catch (Throwable t) {
                fail(a, name, t);
                if (!probed) {
                    probed = true;
                    if (!OnlineSearch.probe()) { a.offline = true; return a; }
                }
            }
        }

        for (int k = 0; k < invList.length && a.items.size() < GOOD; k++) {
            if (System.currentTimeMillis() > deadline) break;
            String name = "invidious:" + hostOf(invList[k]);
            try {
                List<Video> v = invidious(invList[k], enc(query));
                if (v.isEmpty()) { a.sawEmpty = true; a.note(name, "فاضي"); continue; }
                a.ok(name);
                merge(a.items, v);
            } catch (Throwable t) {
                fail(a, name, t);
            }
        }

        if (a.items.size() < GOOD && System.currentTimeMillis() < deadline) {
            try {
                List<Video> v = youtube(query);
                if (v.isEmpty()) { a.sawEmpty = true; a.note("يوتيوب", "فاضي"); }
                else { a.ok("يوتيوب"); merge(a.items, v); }
            } catch (Throwable t) {
                fail(a, "يوتيوب", t);
            }
        }

        if (a.items.size() < GOOD && System.currentTimeMillis() < deadline) {
            try {
                List<Video> v = bing(query);
                if (v.isEmpty()) { a.sawEmpty = true; a.note("بينج", "فاضي"); }
                else { a.ok("بينج"); merge(a.items, v); }
            } catch (Throwable t) {
                fail(a, "بينج", t);
            }
        }

        if (a.items.size() < GOOD && System.currentTimeMillis() < deadline) {
            try {
                List<Video> v = duckduckgo(query);
                if (v.isEmpty()) { a.sawEmpty = true; a.note("دك دك جو", "فاضي"); }
                else { a.ok("دك دك جو"); merge(a.items, v); }
            } catch (Throwable t) {
                fail(a, "دك دك جو", t);
            }
        }

        return a;
    }

    private static String hostOf(String base) {
        String s = base.replace("https://", "").replace("http://", "");
        int slash = s.indexOf('/');
        return slash > 0 ? s.substring(0, slash) : s;
    }

    // ------------------------------------------------------------ 1. piped

    /** Piped: /search?q=...&filter=videos */
    static List<Video> piped(String base, String encQuery) throws Exception {
        String url = base + "/search?q=" + encQuery + "&filter=videos";
        Object rootObj = OnlineSearch.parse(get(url, MAX_BYTES));
        Map<String, Object> root = MiniJson.asObj(rootObj);
        List<Object> arr = root == null ? null : MiniJson.asList(root.get("items"));
        if (arr == null) throw new OnlineSearch.ParseError("no items array");
        List<Video> out = new ArrayList<Video>();
        for (int k = 0; k < arr.size() && out.size() < 20; k++) {
            Map<String, Object> p = MiniJson.asObj(arr.get(k));
            if (p == null) continue;
            String type = MiniJson.str(p, "type");
            if (type != null && !"stream".equals(type)) continue;
            String id = videoId(MiniJson.str(p, "url"), MiniJson.str(p, "thumbnail"));
            String title = MiniJson.str(p, "title");
            if (id.length() == 0 || title == null || title.length() == 0) continue;
            out.add(new Video(id, title, nn(MiniJson.str(p, "uploaderName")), (int) num(p, "duration"),
                    thumb(id), "يوتيوب", nn(MiniJson.str(p, "uploadedDate")), (long) num(p, "views"), ""));
        }
        return out;
    }

    // -------------------------------------------------------- 2. invidious

    /** Invidious: /api/v1/search?q=...&type=video */
    static List<Video> invidious(String base, String encQuery) throws Exception {
        String url = base + "/api/v1/search?q=" + encQuery + "&type=video";
        List<Object> arr = MiniJson.asList(OnlineSearch.parse(get(url, MAX_BYTES)));
        if (arr == null) throw new OnlineSearch.ParseError("not a list");
        List<Video> out = new ArrayList<Video>();
        for (int k = 0; k < arr.size() && out.size() < 20; k++) {
            Map<String, Object> p = MiniJson.asObj(arr.get(k));
            if (p == null) continue;
            String id = nn(MiniJson.str(p, "videoId"));
            String title = MiniJson.str(p, "title");
            if (id.length() == 0 || title == null || title.length() == 0) continue;
            out.add(new Video(id, title, nn(MiniJson.str(p, "author")), (int) num(p, "lengthSeconds"),
                    thumb(id), "يوتيوب", nn(MiniJson.str(p, "publishedText")),
                    (long) num(p, "viewCount"), ""));
        }
        return out;
    }

    // --------------------------------------------------------- 3. youtube

    /**
     * YouTube's own results page. No key: the page carries its data in a JS string literal that
     * is \x escaped JSON, so it is unescaped and parsed. Titles, channels, durations and view
     * text all come from here, which is why it is the layer that keeps the app useful when the
     * public API instances are blocked.
     */
    static List<Video> youtube(String query) throws Exception {
        String url = "https://www.youtube.com/results?search_query=" + enc(query) + "&hl=ar&gl=EG";
        String html = get(url, MAX_PAGE_BYTES);
        String marker = "var ytInitialData = '";
        int i = html.indexOf(marker);
        if (i < 0) throw new OnlineSearch.ParseError("no ytInitialData");
        int j = html.indexOf("';</script>", i);
        if (j < 0) throw new OnlineSearch.ParseError("ytInitialData not closed");
        String literal = unescapeJs(html.substring(i + marker.length(), j));
        Object root;
        try {
            root = MiniJson.parse(literal);
        } catch (Throwable t) {
            throw new OnlineSearch.ParseError("ytInitialData is not json");
        }
        List<Video> out = new ArrayList<Video>();
        collect(root, out, 0);
        return out;
    }

    /** Walks the page data for video entries; both the desktop and the mobile shape. */
    private static void collect(Object o, List<Video> out, int depth) {
        if (o == null || depth > 24 || out.size() >= 20) return;
        if (o instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) o;
            Object desk = m.get("videoRenderer");
            if (desk instanceof Map) addVideo((Map<?, ?>) desk, out, false);
            Object mob = m.get("videoWithContextRenderer");
            if (mob instanceof Map) addVideo((Map<?, ?>) mob, out, true);
            for (Object v : m.values()) collect(v, out, depth + 1);
            return;
        }
        if (o instanceof List) {
            List<?> l = (List<?>) o;
            for (int k = 0; k < l.size(); k++) collect(l.get(k), out, depth + 1);
        }
    }

    private static void addVideo(Map<?, ?> v, List<Video> out, boolean mobile) {
        Object idObj = v.get("videoId");
        String id = idObj instanceof String ? (String) idObj : "";
        if (id.length() < 6) return;
        String title = runs(v.get(mobile ? "headline" : "title"));
        if (title.length() == 0) title = runs(v.get(mobile ? "title" : "headline"));
        if (title.length() == 0) return;
        String channel = runs(v.get(mobile ? "shortBylineText" : "ownerText"));
        int dur = parseDur(simple(v.get("lengthText")));
        String views = simple(v.get(mobile ? "shortViewCountText" : "viewCountText"));
        String when = simple(v.get("publishedTimeText"));
        String sub = join(views, when);
        out.add(new Video(id, title, channel, dur, thumb(id), "يوتيوب", when, 0, sub));
    }

    // ------------------------------------------------------------ 4. bing

    /** Bing: the RSS form of the results page, then the page itself for plain watch links. */
    static List<Video> bing(String query) throws Exception {
        String q = enc(query + " يوتيوب");
        List<Video> out = parseBingRss(get("https://www.bing.com/search?q=" + q + "&format=rss&count=30",
                MAX_BYTES));
        if (out.isEmpty()) {
            out = parseBingHtml(get("https://www.bing.com/search?q=" + q + "&count=30", MAX_PAGE_BYTES));
        }
        return out;
    }

    /** Bing's RSS form: one item per result, the youtube link inside the item. */
    static List<Video> parseBingRss(String rss) {
        List<Video> out = new ArrayList<Video>();
        Matcher m = Pattern.compile("<item>(.*?)</item>", Pattern.DOTALL).matcher(rss);
        while (m.find() && out.size() < 20) {
            String item = m.group(1);
            String id = idIn(item);
            if (id.length() == 0) continue;
            String title = text(tag(item, "title"));
            if (title.length() == 0) title = text(tag(item, "description"));
            if (title.length() == 0) continue;
            addUnique(out, new Video(id, title, "", 0, thumb(id), "يوتيوب", "", 0, ""));
        }
        return out;
    }

    /** Bing's results page: plain watch links in the result anchors. */
    static List<Video> parseBingHtml(String html) {
        List<Video> out = new ArrayList<Video>();
        Matcher a = Pattern.compile("<a[^>]+href=\"([^\"]*youtube\\.com/watch[^\"]*)\"[^>]*>(.*?)</a>",
                Pattern.DOTALL).matcher(html);
        while (a.find() && out.size() < 20) {
            String id = idIn(a.group(1));
            if (id.length() == 0) continue;
            String title = text(a.group(2));
            if (title.length() == 0) continue;
            addUnique(out, new Video(id, title, "", 0, thumb(id), "يوتيوب", "", 0, ""));
        }
        return out;
    }

    // ------------------------------------------------------- 5. duckduckgo

    /** DuckDuckGo's no-JS page: results are wrapped in a redirect that carries the real url. */
    static List<Video> duckduckgo(String query) throws Exception {
        String q = enc(query + " site:youtube.com");
        return parseDuckDuckGo(get("https://html.duckduckgo.com/html/?q=" + q, MAX_PAGE_BYTES));
    }

    /** DuckDuckGo's no-JS results page. */
    static List<Video> parseDuckDuckGo(String html) {
        List<Video> out = new ArrayList<Video>();
        Matcher a = Pattern.compile("<a[^>]+href=\"([^\"]*uddg=[^\"]*)\"[^>]*>(.*?)</a>",
                Pattern.DOTALL).matcher(html);
        while (a.find() && out.size() < 20) {
            String url = urlDecode(redirectTarget(a.group(1)));
            String id = idIn(url);
            if (id.length() == 0) continue;
            String title = text(a.group(2));
            if (title.length() == 0) continue;
            addUnique(out, new Video(id, title, "", 0, thumb(id), "يوتيوب", "", 0, ""));
        }
        if (out.isEmpty()) {
            Matcher b = Pattern.compile("(?:youtube\\.com/watch\\?v=|youtu\\.be/)([A-Za-z0-9_-]{11})")
                    .matcher(html);
            while (b.find() && out.size() < 20) {
                String id = b.group(1);
                addUnique(out, new Video(id, "فيديو يوتيوب", "", 0, thumb(id), "يوتيوب", "", 0, ""));
            }
        }
        return out;
    }

    /** The ?uddg= value of a duckduckgo redirect link. */
    static String redirectTarget(String href) {
        int i = href.indexOf("uddg=");
        if (i < 0) return href;
        String s = href.substring(i + 5);
        int amp = s.indexOf('&');
        if (amp >= 0) s = s.substring(0, amp);
        return s;
    }

    private static void addUnique(List<Video> out, Video v) {
        for (int k = 0; k < out.size(); k++) {
            if (out.get(k).id.equals(v.id)) return;
        }
        out.add(v);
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

    /** First youtube video id anywhere in a chunk of html or text. */
    static String idIn(String s) {
        if (s == null) return "";
        Matcher m = Pattern.compile("(?:youtube\\.com/watch\\?v=|youtu\\.be/|youtube\\.com/embed/|v=)([A-Za-z0-9_-]{11})")
                .matcher(s);
        if (m.find()) return m.group(1);
        return "";
    }

    /** Direct YouTube thumbnail: independent of which source answered. */
    static String thumb(String id) {
        return "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg";
    }

    /** "3:30" or "1:02:03" into seconds. */
    static int parseDur(String t) {
        if (t == null) return 0;
        String s = t.trim();
        if (s.length() == 0) return 0;
        int total = 0;
        int part = 0;
        boolean any = false;
        for (int k = 0; k < s.length(); k++) {
            char c = s.charAt(k);
            if (c >= '0' && c <= '9') {
                part = part * 10 + (c - '0');
                any = true;
            } else if (c == ':') {
                total = (total + part) * 60;
                part = 0;
            } else {
                return 0;
            }
        }
        return any ? total + part : 0;
    }

    /** The text of a {"runs":[{"text":...}]} or {"simpleText":...} node. */
    private static String runs(Object node) {
        if (node instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) node;
            Object runs = m.get("runs");
            if (runs instanceof List) {
                StringBuilder b = new StringBuilder();
                List<?> l = (List<?>) runs;
                for (int k = 0; k < l.size(); k++) {
                    Object r = l.get(k);
                    if (r instanceof Map) {
                        Object t = ((Map<?, ?>) r).get("text");
                        if (t instanceof String) b.append((String) t);
                    }
                }
                if (b.length() > 0) return b.toString();
            }
            Object simple = m.get("simpleText");
            if (simple instanceof String) return (String) simple;
        }
        return "";
    }

    private static String simple(Object node) {
        if (node instanceof Map) {
            Object s = ((Map<?, ?>) node).get("simpleText");
            if (s instanceof String) return (String) s;
            return runs(node);
        }
        return "";
    }

    private static String join(String a, String b) {
        if (a.length() == 0) return b;
        if (b.length() == 0) return a;
        return a + " • " + b;
    }

    private static String tag(String xml, String name) {
        Matcher m = Pattern.compile("<" + name + "[^>]*>(.*?)</" + name + ">", Pattern.DOTALL).matcher(xml);
        return m.find() ? m.group(1) : "";
    }

    /** Strip tags, collapse whitespace and decode the entities the search pages use. */
    static String text(String html) {
        if (html == null) return "";
        String s = html.replaceAll("<[^>]*>", " ");
        s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'").replace("&apos;", "'");
        s = s.replaceAll("\\s+", " ").trim();
        return s;
    }

    /** Undo the xNN / uNNNN backslash escaping YouTube uses inside its inline data literal. */
    static String unescapeJs(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int k = 0; k < s.length(); k++) {
            char c = s.charAt(k);
            if (c != '\\' || k + 1 >= s.length()) {
                b.append(c);
                continue;
            }
            char n = s.charAt(k + 1);
            if (n == 'x' && k + 3 < s.length()) {
                int v = hex(s.substring(k + 2, k + 4));
                if (v >= 0) { b.append((char) v); k += 3; continue; }
            }
            if (n == 'u' && k + 5 < s.length()) {
                int v = hex(s.substring(k + 2, k + 6));
                if (v >= 0) { b.append((char) v); k += 5; continue; }
            }
            if (n == 'n') { b.append('\n'); k++; continue; }
            if (n == 't') { b.append('\t'); k++; continue; }
            if (n == 'r') { b.append('\r'); k++; continue; }
            b.append(n);
            k++;
        }
        return b.toString();
    }

    private static int hex(String s) {
        try {
            return Integer.parseInt(s, 16);
        } catch (Exception e) {
            return -1;
        }
    }

    /** Percent decoding for a url that came out of a query string. */
    static String urlDecode(String s) {
        if (s == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream(s.length());
        for (int k = 0; k < s.length(); k++) {
            char c = s.charAt(k);
            if (c == '+') {
                out.write(' ');
            } else if (c == '%' && k + 2 < s.length()) {
                int v = hex(s.substring(k + 1, k + 3));
                if (v >= 0) {
                    out.write(v);
                    k += 2;
                } else {
                    out.write(c);
                }
            } else {
                byte[] bs;
                try {
                    bs = String.valueOf(c).getBytes("UTF-8");
                } catch (Exception e) {
                    bs = new byte[]{(byte) c};
                }
                out.write(bs, 0, bs.length);
            }
        }
        try {
            return new String(out.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return s;
        }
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
            b.append(",\"sub\":").append(MiniJson.quote(v.sub));
            b.append(",\"src\":").append(MiniJson.quote(v.source)).append('}');
        }
        b.append("]}");
        return b.toString();
    }

    // ------------------------------------------------------------------ http

    static String get(String urlStr) throws Exception {
        return get(urlStr, MAX_BYTES);
    }

    static String get(String urlStr, int maxBytes) throws Exception {
        HttpURLConnection c = null;
        InputStream in = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(CONNECT_MS);
            c.setReadTimeout(READ_MS);
            c.setInstanceFollowRedirects(true);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "text/html,application/json,*/*;q=0.8");
            c.setRequestProperty("Accept-Language", "ar-EG,ar;q=0.9,en;q=0.8");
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
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > maxBytes) throw new IllegalStateException("too big");
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            if (in != null) { try { in.close(); } catch (Exception e) { } }
            if (c != null) c.disconnect();
        }
    }
}
