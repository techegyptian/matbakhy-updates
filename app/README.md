# مطبخي app sources (v1.1 in progress)

WebView app: `assets/` is the whole UI (index.html, style.css, app.js, data.js). `build.sh` builds and signs the APK with the Android SDK build-tools (aapt2 + d8 + apksigner). The signing keystore is NOT in this repo; every release must be signed with the same key as v1.0 or updates will not install over it.

`assets/data.js` is generated from `../batches` by `../gen.js`.
