# Ingredient catalog expansion — build notes

Goal (owner's request): "ضيف كل مكونات العالم" — several thousand ingredients with Arabic
names, aliases/spelling variants and a type tag, seeded from a public open taxonomy, kept
as a compact text asset. نبق، سدر، عنبر and similar regional items must resolve.

Current state: 362 curated ingredients in `catalog.js`. Shipped v1.4 does not change them.

## Sources tried, and what they actually give

1. **Open Food Facts ingredients taxonomy** (public, JSON, ~3.8 MB)
   `https://static.openfoodfacts.org/data/taxonomies/ingredients.json`
   - 6,899 entries, but only **910 have an Arabic name** (`name.ar`).
   - Coverage check failed the owner's own test: نبق 0, سدر 0, عناب 0, ملوخية 0, بامية 0.
   - Useful as a *supplement* (it has good parent/child structure for type tags), not as the seed.

2. **Wikidata SPARQL** `https://query.wikidata.org/sparql`
   - Deep subclass walks (`wdt:P31/wdt:P279*` from food/vegetable/fruit/spice roots) time out (HTTP 504).
   - Direct `wdt:P31` with a VALUES list of ~14 food classes returns 3,000 rows but only **408 with an
     Arabic label**, and they mix in dishes (كفتة إسلامة) and species names rather than ingredients.
   - Verdict: usable only for enriching specific items (نبق، سدر، عنبر have good ar labels + aliases),
     not for bulk seeding in one request.

3. **Arabic Wikipedia category trees** (best Arabic coverage)
   `action=query&list=categorymembers` over تصنيف:خضروات/فواكه/توابل/أعشاب/بقوليات/لحوم/أسماك/أجبان/مكسرات…
   - Needs a **paced crawl**: 0.12 s between calls got HTTP 429 within ~40 requests. Use ≥1 s per
     request, save progress incrementally, and expect to run it over several minutes.
   - Category trees include non-ingredients that must be filtered out: e.g.
     `تصنيف:أمراض الخضراوات` (plant diseases), قوائم, dishes, companies, cultivars.
   - Aliases come from `prop=redirects` (e.g. نبق → النبق, Rhamnus), 50 titles per call.

## Plan for the catalog version (v1.5)

1. Paced crawl of ~30 Arabic Wikipedia food categories, depth ≤2, writing partial results every
   category so a killed run can resume (`tools/catalog/crawl.py` is the starting point).
2. Filter: drop titles matching أمراض|قائمة|شركة|مطعم|حرب|محمية|متحف|نادي|سنوات|قرن, keep nouns.
3. Map each root category to the app's type tags: veg / protein / dairy / carb / spice / pantry.
4. Enrich aliases from Wikipedia redirects, plus the Arabic label + altLabels of the matching
   Wikidata item where one exists (needed for نبق/سدر/عنبر).
5. Emit a compact asset, one line per ingredient: `name|emoji|type|alias,alias` (~60 bytes each;
   3,000 entries ≈ 180 KB raw, far less after APK compression).
6. UI: a wall of 3,000 chips is unusable, so the home grid must become search-first —
   show the curated 362 (the ones dishes actually use) plus a hint, and search across everything.
   Dishes keep matching only on real dish ingredients, so nothing in the offline flow changes.
7. Validate: every dish ingredient still resolves; نبق/سدر/عنبر searchable; jsdom + online tests green.

## Useful commands

- `node validate.js` — dish library validation (must stay 0 errors, 3,003 dishes).
- `node test.js` and `node test-online.js` in `app/` — UI smoke tests (expect 0 errors / FAILS 0).

## 2026-12-05 02:40 — crawl attempt result (important)

`crawl2.py` (paced 1.1 s, resumable, budget-bounded) was run for 95 s from the build machine:
**every `categorymembers` call returned HTTP 429**, even at 1.1 s pacing, after the seed search calls
had succeeded. The earlier 0.12 s burst in `crawl.py` appears to have put this egress IP into a longer
throttle, so pacing alone no longer clears it. State file `/tmp/ing_crawl.json` holds the 22 seed
categories so a resumed run does not re-search.

Next routes, in order of preference:
1. Run the crawl from a **different egress** — the agent tools box reaches the network through
   `tools web_fetch` (up to 5 URLs per call). Fetch `https://ar.wikipedia.org/w/api.php?...&format=json`
   directly, ~5 categories per call, and merge into `/tmp/ing_crawl.json`. Same params as `members()`.
2. Wait out the throttle (tens of minutes to hours) and resume `crawl2.py` with PACE >= 2 s.
3. Supplement with Wikidata SPARQL per-item enrichment for the regional items that must resolve
   (نبق، سدر، عناب، عنبر، ملوخية، بامية) — those have good ar labels + aliases even though the bulk
   query only yields ~408 Arabic labels.

Nothing here changes the app: catalog.js is untouched, version.json stays 1.4 / versionCode 5.

## 2026-12-05 04:08 — v1.5 shipped

Release https://github.com/techegyptian/matbakhy-updates/releases/tag/v1.5
APK matbakhy-v1.5.apk, 292,328 bytes, sha256 9dbd3f267180f3d32e2c466621273702531237903e27cd85a32990a9a358a4ea
versionCode 6 / versionName 1.5, same signing cert as v1.4 (e2399793…).
version.json updated at commit 1cfe0d9; live check: installed 5 -> 1.5 offered, installed 6 -> null.

Catalog at release: 1,007 ingredients, 2,233 searchable names (aliases), 362 marked core for the
browse grid; 3,003 dishes unchanged. Data lives in tools/catalog/data/extra_1..7.json and is merged by
merge.js (which marks the original curated 362 as core from /tmp/lib/catalog.orig.js).
Tests: validate.js 0 errors, test.js 0 errors, test-online.js 0 fails, test-catalog.js 0 fails
(test-catalog.js covers نبق/سدر/عناب separation and the Wikipedia attribution links).

Attribution: online results and the summary sheet link the source article and name CC BY-SA 4.0;
links open in the phone browser (MainActivity.openOutside). Offline catalog carries names only — no prose.

Next, if the owner wants more breadth: keep adding verified entries to extra_*.json (spice blends,
regional fish/cheese names, dried/pickled pantry items give the best yield) and re-run the pipeline.

## 2026-12-05 04:25 — v1.6 shipped (online search failure classification)

Release https://github.com/techegyptian/matbakhy-updates/releases/tag/v1.6
APK matbakhy-v1.6.apk, 292,328 bytes, sha256 b94e692a740f0f2eaaf066c7ac13c2f0d717a9050c356565d54ed10ee127ac0b
versionCode 7 / 1.6, same key. version.json at commit 45ad1d2.

OnlineSearch.java rewritten: statuses offline/timeout/dns/tls/blocked/http/parse with Arabic messages,
descriptive UA (URL + contact email), gzip, host fallbacks (ar.wikipedia.org -> ar.m.wikipedia.org ->
www.wikipedia.org, then Wikidata), HEAD probe to www.wikipedia.org to separate "no data" from
"endpoint failed", explicit TLSv1.2/1.3 socket factory, 8s connect / 10s read, and a "تفاصيل" line
carrying the HTTP code / exception / host.

Tests: /tmp/mbtest3 NetTest (16 checks, live endpoints, package com.techegyptian.matbakhy so it can
reach package-private classify()) and /tmp/kitchen/test-errors.js (all seven statuses render their own
message + detail). Facts worth remembering: Wikimedia returns 403 for a generic "Java/…" UA and for an
empty UA; the v1.4 UA passed from this network, so a phone-only failure is more likely TLS or timeout.

## 2026-12-05 04:40 — v1.7 built (recipe video search)

RecipeSearch.java (new): Piped api.piped.private.coffee + pipedapi.ducks.party, Invidious
invidious.materialio.us, tried in order. Query 1 "طريقة عمل <q> المصري", then query 2
"طريقة عمل <q>" when the first gives fewer than 3 results or none look Egyptian; merged and
deduped by video id, capped at 12. Thumbnails from i.ytimg.com/vi/<id>/mqdefault.jpg.
hq720 is not usable as the primary: for videos without HD thumbs YouTube answers 200 with a
120px grey placeholder image, so an onerror fallback never fires. mqdefault exists for every
public video; the <img> falls back to default.jpg.

MainActivity: OnlineBridge.recipes(query, reqId) on a background thread, OnlineBridge.openVideo(id)
opens vnd.youtube:<id> and falls back to the https watch URL. app.js: recipe tab is the main
answer, Wikipedia moved to a lazy "معلومات عن المكوّن" tab, 5-minute caches, silent failure with
the تفاصيل line. Failures reuse OnlineSearch.classify.

Instance sweep 2026-12-05: 200/20 items from api.piped.private.coffee, pipedapi.ducks.party,
invidious.materialio.us. Dead or blocked: kavin.rocks 521, adminforge 410, reallyaweso.me 502,
drgns.space 000, leptons.xyz 502, inv.nadeko.net 403, nerdvpn 401, yewtu.be returns a captcha
page, f5.si 530, melmac 000, jing.rocks / tux.pizza / privacyredirect / artemislena / datura 000.

Tests: RecipeTest 14/14 live (كبسة لحمة ~1.7s), NetTest 16/16, test.js 0 errors,
test-online.js 0 fails, test-catalog.js 0 fails.

## 2026-12-05 04:45 — v1.8: layered sources (the phone failure explained)

His v1.7 install showed "الموقع رد بشكل غير متوقع" on the recipe tab. That message is the
`parse` kind, and in v1.7 `parse` was treated as fatal: the first instance that answered 200 with
something that was not the expected JSON (a Cloudflare / captcha page is the usual one) ended the
whole search, so the two instances behind it were never tried. Fixed: no kind is fatal any more.
Every source that fails is recorded and the next one is tried.

Layers, in order (each skipped once there are 3 results):
  1. Piped instances from Instances.java
  2. Invidious instances from Instances.java
  3. YouTube's own results page — keyless; the page carries its data in `var ytInitialData = '...'`,
     a \x-escaped JSON literal that is unescaped and parsed. Handles both videoRenderer (desktop)
     and videoWithContextRenderer (mobile). This is the layer that answers when the API instances
     are blocked, and it carries titles, channels, durations and the localized view/age line.
  4. Bing: the RSS form of the results page, then the page itself for plain watch links.
  5. DuckDuckGo's no-JS page, following its uddg redirect to the watch url.
  Plus an always-available button "دوّر في يوتيوب" that fires an intent to the YouTube app's own
  search, so a total server outage still gets him to the recipe in one tap.

Instances.java is generated at build time by tools/instances.py, which runs the real query against
every candidate and keeps only the ones that answer with usable JSON; a 200 with the wrong shape
counts as a failure there too. Build keeps the committed list when the sweep finds nothing.

Live, from this network (2026-12-05): piped api.piped.private.coffee + pipedapi.ducks.party and
invidious invidious.materialio.us answer; the other 19 candidates are dead (502/521/410/530/403/000
or a captcha page). YouTube's results page answers (17 videos, first = the Omar's Cooking كبسة at
3:30). Bing returned no YouTube links for Arabic queries. DuckDuckGo's html endpoint times out from
here, so that parser is covered by a fixture test only.

Tests: LayerTest 23/23 (including "both API layers dead -> the web layer still answers, 12 videos,
9.8s"), RecipeTest 14/14, NetTest 16/16, test.js 0 errors, test-online.js 0 fails,
test-catalog.js 0 fails. Screenshots inspected for the ok state and the failure state.

## 2026-12-05 05:15 — v1.9: YouTube intent first (no API key, no waiting)

He said no to an API key, so the recipe path stopped depending on any server to be useful.

- Tapping "وصفات فيديو" fires the YouTube search intent immediately with the Egyptian query
  ("طريقة عمل <الأكلة> المصري"), so the failure state cannot appear on the primary path.
- The in-app list is an optional extra: the small link "جرّب تجيب النتايج هنا" under the button
  runs the v1.8 layers and renders the results if they answer.
- The dish sheet button is now "شوفها على يوتيوب" and fires the same intent.
- The recipes path prints no status message any more: on failure it shows a quiet line plus the
  تفاصيل trace naming the sources that failed. The Wikipedia tab keeps its per-status messages.
- The old top bar button was removed: it repeated the same intent a second time above the tabs.

Tests: test-online.js rewritten for the new flow (0 fails: no fetch on open, tab fires the intent
with the Egyptian query, secondary link fetches, cache hit, quiet failure line, no status text in
the recipes path, per-status messages still on the wiki tab). test.js 0 errors, test-catalog.js
0 fails. Screenshots inspected for the default state and the in-app list.

## 2026-12-07 18:10 — v2.0: dish aliases (هوت شوكلت)

Reported on WhatsApp (7 Dec, 6:10 PM): "مطبخي مفيهوش هوت شوكلت". The dish was there all along as
"شوكولاتة ساخنة" (d881, لبن/شوكولاتة/سكر/كاكاو, 3 steps); the dish search only looked at the
catalog name, so the way people actually ask for it found nothing and the app said مفيش.

Fix: dishes can carry an alias list ("al"), and recFiltered() now matches the query against the
name or any alias through the same norm() (so ة/ه and أ/ا and diacritics behave the same).
Aliases added for six drinks: شوكولاتة ساخنة (هوت شوكلت، هوت شوكليت، شوكلت، كاكاو ساخن، شوكولاتة
سخنة)، شوكولاتة ساخنة بالكريمة، ميلك شيك شوكولاتة (ميلك شيك)، موكا، مشروب الكاكاو بالبندق، حليب
بالشوكولاتة البارد. Searching "هوت شوكلت" now returns شوكولاتة ساخنة + بالكريمة + مشروب الكاكاو بالبندق.

Also bumped the UA to MatbakhyApp/2.0 and the in-app version label. APK stayed at 304,616 bytes
(the aliases compress into the existing alignment), so nothing extra to download.
