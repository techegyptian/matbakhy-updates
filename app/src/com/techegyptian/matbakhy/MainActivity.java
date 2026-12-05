package com.techegyptian.matbakhy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

public class MainActivity extends Activity {

    /* نطمّن على النت مرة كل نص يوم بالكتير — حفاظاً على باقة المستخدم */
    private static final long CHECK_EVERY_MS = 12L * 60L * 60L * 1000L;
    /* لو قال "بعدين" منظهرش نفس النسخة تاني غير بعد يوم */
    private static final long NAG_AGAIN_MS = 24L * 60L * 60L * 1000L;

    private WebView web;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 21) {
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(Color.parseColor("#FFF7EF"));
            w.setNavigationBarColor(Color.parseColor("#FFF7EF"));
        }
        if (Build.VERSION.SDK_INT >= 23) {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setUseWideViewPort(false);
        s.setLoadWithOverviewMode(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setTextZoom(100);
        web.setBackgroundColor(Color.parseColor("#FFF7EF"));
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        /* الروابط في نتايج البحث تتفتح في المتصفح، مش جوه التطبيق */
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return openOutside(v, url);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest req) {
                return openOutside(v, req.getUrl() == null ? null : req.getUrl().toString());
            }
        });
        /* البحث في النت: الشبكة في جافا، والواجهة بتستلم النتيجة بالعربي */
        web.addJavascriptInterface(new OnlineBridge(), "MatbakhyOnline");
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
        checkForUpdate();
    }

    /* ---------- البحث في النت ---------- */

    private boolean openOutside(WebView v, String url) {
        if (url == null) return false;
        if (url.startsWith("http://") || url.startsWith("https://")) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception e) {
                Toast.makeText(MainActivity.this, "مفيش متصفح يفتح الرابط", Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        return false;
    }

    public class OnlineBridge {

        @JavascriptInterface
        public void search(final String query, final String reqId) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    String json;
                    try {
                        json = OnlineSearch.searchJson(query);
                    } catch (Throwable t) {
                        json = "{\"status\":\"offline\",\"source\":\"\",\"results\":[]}";
                    }
                    callJs("window.__mbOnline", reqId, json);
                }
            }).start();
        }

        @JavascriptInterface
        public void summary(final String title, final String reqId) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    String json;
                    try {
                        json = OnlineSearch.summaryJson(title);
                    } catch (Throwable t) {
                        json = "{\"status\":\"none\"}";
                    }
                    callJs("window.__mbSummary", reqId, json);
                }
            }).start();
        }

        /* وصفات فيديو: المصدر الأساسي للبحث */
        @JavascriptInterface
        public void recipes(final String query, final String reqId) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    String json;
                    try {
                        json = RecipeSearch.searchJson(query);
                    } catch (Throwable t) {
                        json = "{\"status\":\"offline\",\"source\":\"\",\"detail\":\"\",\"results\":[]}";
                    }
                    callJs("window.__mbRecipes", reqId, json);
                }
            }).start();
        }

        /* فتح الفيديو في تطبيق يوتيوب، ولو مش موجود في المتصفح */
        @JavascriptInterface
        public void openVideo(final String id) {
            if (id == null || id.length() == 0) return;
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Intent yt = new Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:" + id));
                        startActivity(yt);
                    } catch (Exception e) {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW,
                                    Uri.parse("https://www.youtube.com/watch?v=" + id)));
                        } catch (Exception e2) {
                            Toast.makeText(MainActivity.this, "مفيش تطبيق يوتيوب على الموبايل", Toast.LENGTH_SHORT).show();
                        }
                    }
                }
            });
        }

        /* آخر طريق: بحث يوتيوب نفسه جوه تطبيق يوتيوب، مش محتاج أي سيرفر */
        @JavascriptInterface
        public void youtubeSearch(final String query) {
            final String q = query == null ? "" : query.trim();
            if (q.length() == 0) return;
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    String url = "https://www.youtube.com/results?search_query=" + Uri.encode(q);
                    try {
                        Intent yt = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                        yt.setPackage("com.google.android.youtube");
                        startActivity(yt);
                    } catch (Exception e) {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                        } catch (Exception e2) {
                            Toast.makeText(MainActivity.this,
                                    "مفيش تطبيق يوتيوب ولا متصفح على الموبايل", Toast.LENGTH_SHORT).show();
                        }
                    }
                }
            });
        }
    }

    private void callJs(final String fn, final String reqId, final String json) {
        final String js = fn + "(" + MiniJson.quote(reqId) + "," + json + ");";
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (web != null) web.evaluateJavascript(js, null);
                } catch (Throwable t) {
                    /* الواجهة مش موجودة — مفيش حاجة نعملها */
                }
            }
        });
    }

    /* ---------- التحديث ---------- */

    private void checkForUpdate() {
        final SharedPreferences sp = getSharedPreferences("matbakhy", MODE_PRIVATE);
        final long now = System.currentTimeMillis();
        if (now - sp.getLong("lastCheckAt", 0L) < CHECK_EVERY_MS) return;

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                int installed;
                try {
                    installed = getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
                } catch (Throwable e) {
                    return;
                }
                final UpdateChecker.Info info = UpdateChecker.check(installed);
                if (UpdateChecker.serverAnswered) {
                    sp.edit().putLong("lastCheckAt", now).apply();
                }
                if (info == null) return;
                if (info.code == sp.getInt("skipCode", 0)
                        && now - sp.getLong("skipAt", 0L) < NAG_AGAIN_MS) {
                    return;
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        showUpdateDialog(info);
                    }
                });
            }
        });
        t.setDaemon(true);
        t.start();
    }

    private void showUpdateDialog(final UpdateChecker.Info info) {
        if (isFinishing()) return;
        try {
            AlertDialog.Builder b = new AlertDialog.Builder(this);
            b.setTitle(getString(R.string.update_title));
            b.setMessage(getString(R.string.update_msg, info.name));
            b.setPositiveButton(R.string.update_now, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int which) {
                    openRelease(info.url);
                }
            });
            b.setNegativeButton(R.string.update_later, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int which) {
                    getSharedPreferences("matbakhy", MODE_PRIVATE).edit()
                            .putInt("skipCode", info.code)
                            .putLong("skipAt", System.currentTimeMillis())
                            .apply();
                }
            });
            b.show();
        } catch (Throwable t) {
            /* أي مشكلة في العرض متوقفش التطبيق */
        }
    }

    private void openRelease(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            try {
                Toast.makeText(this, R.string.update_no_browser, Toast.LENGTH_LONG).show();
            } catch (Throwable t2) {
                /* مفيش متصفح ومفيش توست — نسكت */
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (web == null) { finish(); return; }
        web.evaluateJavascript("(window.appBack && window.appBack()) ? '1' : '0'", new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String value) {
                boolean handled = value != null && value.indexOf('1') >= 0;
                if (!handled) finish();
            }
        });
    }
}
