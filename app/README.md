# مطبخي app sources

WebView app. `assets/` is the whole UI (index.html, style.css, app.js, data.js).
`src/` is the Java: `MainActivity` (WebView host, back button, update check) and
`UpdateChecker` (reads version.json from this repo's `main` branch).

`assets/data.js` is generated from `../batches` by `../gen.js`.

Online search: `OnlineSearch` (Java) queries Arabic Wikipedia (fallback: Wikipedia
opensearch, then Wikidata) on a background thread and hands JSON to the WebView
through the `MatbakhyOnline` JavascriptInterface; `MiniJson` parses the replies.
All user-facing text lives in `assets/app.js`. Nothing on the network path can
block the offline library: failures come back as status offline/busy and the UI
explains them in Arabic.

## Building and shipping a new version

1. `VC=<versionCode> VN=<versionName> ./build.sh` (needs JDK 17 at /tmp/jdk and the
   Android SDK at /tmp/sdk with build-tools 34.0.0 + platform android-34).
2. **Signing key:** every release must be signed with the original key
   (`matbakhy.jks`, alias `matbakhy`), kept outside this repo. The script stops if
   it is missing. Never generate a new key: a different key means the APK will not
   install over the previous version. The signer cert SHA-256 must stay
   `e239979302b4cbf1ab842f44b7cfbdbb842de0c4654d10574cc2600fd8a55fad`.
3. `versionCode` must be higher than the published one (v1.0=1, v1.1=2, v1.2=3, v1.3=4).
4. Publish the APK as a release asset on `matbakhy-updates` and update
   `version.json` in the repo root to the new version / versionCode / APK url.
   `version.json` is what the app's in-app update check reads; bump it only after
   the APK asset exists, or users get a dead link.
5. Run `node test.js` (jsdom smoke test, expect 0 errors) and
   `node test-online.js` (online-search UI with a stubbed bridge, expect FAILS 0)
   before publishing. `npm i` first if node_modules is missing.
