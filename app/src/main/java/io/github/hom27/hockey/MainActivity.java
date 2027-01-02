package io.github.hom27.hockey;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ServiceWorkerClient;
import android.webkit.ServiceWorkerController;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

/** One screen: the game on the whole display, in landscape, without any browser. */
public class MainActivity extends Activity {
    /** older ones do not know some of the layout that the game uses */
    private static final int OLDEST_WEBVIEW = 111;

    private static final String GATE = "app-start";
    private static final String GATE_PAGE = "<!doctype html><meta charset=utf-8><style>html{background:#050d1c}</style>"
            + "<script>try{sessionStorage.setItem('hom-app','1')}catch(e){}location.replace('/')</script>";

    private FrameLayout root;
    private View splash;
    private View offline;
    private WebView web;
    private GameFiles files;
    private volatile boolean noPage;
    private boolean shown;
    private static int falls;
    private final StringBuilder notes = new StringBuilder();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Trouble.watch(getApplicationContext());
        String before = Trouble.last(this);
        if (before != null) {
            trouble(before);
            return;
        }
        try {
            build();
        } catch (Throwable e) {
            trouble(Trouble.text(e));
        }
    }

    private void build() {
        files = new GameFiles(getApplicationContext());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams p = getWindow().getAttributes();
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(p);
        }
        root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.ground));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            place(insets);
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ? WindowInsets.CONSUMED : insets.consumeSystemWindowInsets();
        });
        setContentView(root);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        FrameLayout cover = new FrameLayout(this);
        cover.setBackgroundColor(getColor(R.color.ground));
        cover.addView(logo, new FrameLayout.LayoutParams(dp(120), dp(120), Gravity.CENTER));
        splash = cover;
        open();
        root.addView(splash, full());
        whole();
        // the game did not appear in time: say why instead of an endless opening screen
        root.postDelayed(() -> {
            if (!shown && !isFinishing() && !(offline != null && offline.getVisibility() == View.VISIBLE)) trouble("The game did not open in 40 seconds\n" + notes);
        }, 40000);
        PackageInfo view = WebView.getCurrentWebViewPackage();
        int version = view == null ? 0 : major(view.versionName);
        if (version > 0 && version < OLDEST_WEBVIEW)
            new AlertDialog.Builder(this).setTitle(R.string.old_title).setMessage(getString(R.string.old_text) + "\n(" + view.versionName + ")")
                    .setPositiveButton(R.string.go_on, null).show();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void open() {
        web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.ground));
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setVerticalScrollBarEnabled(false);
        web.setHorizontalScrollBarEnabled(false);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportZoom(false);
        s.setTextZoom(100);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        // the app has its own page for «no internet», the helper of the site is not needed here
        try {
            ServiceWorkerController.getInstance().setServiceWorkerClient(new ServiceWorkerClient() {
                @Override
                public WebResourceResponse shouldInterceptRequest(WebResourceRequest r) {
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, new ByteArrayInputStream(new byte[0]));
                }
            });
        } catch (RuntimeException | LinkageError e) {
            note("no service worker control: " + e);
        }
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) note(m.message() + " @" + m.lineNumber());
                return true;
            }
        });
        web.setWebViewClient(new Client());
        root.addView(web, 0, full());
        start();
    }

    private void start() {
        noPage = false;
        // a tiny page of the app itself leaves the sign by which the game knows that it runs in its app, and opens the game
        web.loadUrl(GameFiles.HOME + GATE);
    }

    private final class Client extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (!r.isForMainFrame() || !GameFiles.HOST.equals(u.getHost()) || !"GET".equals(r.getMethod())) return null;
            String path = u.getPath();
            if (("/" + GATE).equals(path)) return new WebResourceResponse("text/html", "utf-8", new ByteArrayInputStream(GATE_PAGE.getBytes(StandardCharsets.UTF_8)));
            if (path != null && !path.isEmpty() && !path.equals("/") && !path.equals("/index.html")) return null;
            WebResourceResponse page = files.page();
            if (page != null) return page;
            noPage = true;
            runOnUiThread(MainActivity.this::showOffline);
            return new WebResourceResponse("text/html", "utf-8", new ByteArrayInputStream(new byte[0]));
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if ("https".equals(u.getScheme()) && GameFiles.HOST.equals(u.getHost())) return false;
            if ("https".equals(u.getScheme()) || "mailto".equals(u.getScheme())) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (ActivityNotFoundException | SecurityException ignored) {
                    // no such app on the phone
                }
            }
            return true;
        }

        @Override
        public void onPageCommitVisible(WebView v, String url) {
            if (!noPage && !url.endsWith("/" + GATE)) shown = true;
            if (shown) splash.animate().alpha(0f).setDuration(250).withEndAction(() -> splash.setVisibility(View.GONE));
        }

        @Override
        public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
            if (r.isForMainFrame()) {
                note("page: " + e.getErrorCode() + " " + e.getDescription());
                noPage = true;
                showOffline();
            }
        }

        @Override
        public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            // the phone took the memory away: open the game again instead of closing the app, but not for ever
            root.removeView(v);
            v.destroy();
            web = null;
            falls++;
            if (isFinishing()) return true;
            if (falls > 2) trouble("The part of the phone that draws the game stopped " + falls + " times, crash: " + d.didCrash() + "\n" + notes);
            else recreate();
            return true;
        }
    }

    private void note(String text) {
        if (notes.length() < 1500) notes.append(text, 0, Math.min(300, text.length())).append('\n');
    }

    /** What went wrong, in words that can be sent as a photo. */
    private void trouble(String why) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(28), dp(20), dp(28), dp(20));
        box.setBackgroundColor(getColor(R.color.ground));
        TextView t = new TextView(this);
        t.setTextColor(Color.WHITE);
        t.setTextSize(13);
        t.setText(getString(R.string.trouble) + "\n\n" + Trouble.phone() + "\n" + why);
        Button b = new Button(this);
        b.setText(R.string.retry);
        b.setOnClickListener(v -> {
            falls = 0;
            recreate();
        });
        box.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(t);
        box.addView(scroll);
        setContentView(box);
    }

    private void showOffline() {
        if (offline == null) {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            box.setClickable(true);
            box.setBackgroundColor(getColor(R.color.ground));
            TextView t = new TextView(this);
            t.setText(R.string.offline);
            t.setTextColor(Color.WHITE);
            t.setTextSize(20);
            t.setPadding(0, 0, 0, dp(18));
            Button b = new Button(this);
            b.setText(R.string.retry);
            b.setOnClickListener(v -> {
                offline.setVisibility(View.GONE);
                splash.animate().cancel();
                splash.setAlpha(1f);
                splash.setVisibility(View.VISIBLE);
                start();
            });
            LinearLayout.LayoutParams wrap = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            box.addView(t, wrap);
            box.addView(b, new LinearLayout.LayoutParams(wrap));
            offline = box;
            root.addView(offline, full());
        }
        offline.setVisibility(View.VISIBLE);
        offline.bringToFront();
    }

    /** Away from the camera in the screen; the field in which the player types is lifted over the keyboard, the game keeps its size. */
    private void place(WindowInsets insets) {
        int l = 0, r = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && insets.getDisplayCutout() != null) {
            l = insets.getDisplayCutout().getSafeInsetLeft();
            r = insets.getDisplayCutout().getSafeInsetRight();
        }
        root.setPadding(l, 0, r, 0);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || web == null) return;
        Insets ime = insets.getInsets(WindowInsets.Type.ime());
        if (!insets.isVisible(WindowInsets.Type.ime()) || ime.bottom == 0) {
            web.setTranslationY(0);
            return;
        }
        final WebView w = web;
        final int keyboard = ime.bottom;
        w.evaluateJavascript("(function(){var e=document.activeElement;return e&&/^(INPUT|TEXTAREA)$/.test(e.tagName)?e.getBoundingClientRect().bottom/innerHeight:0})()", value -> {
            try {
                float bottom = Float.parseFloat(value) * w.getHeight() + dp(10);
                w.setTranslationY(-Math.max(0f, Math.min(keyboard, bottom - (root.getHeight() - keyboard))));
            } catch (NumberFormatException ignored) {
                // nothing to lift
            }
        });
    }

    @SuppressWarnings("deprecation")
    private void whole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
            WindowInsetsController c = getWindow().getDecorView().getWindowInsetsController();
            if (c != null) {
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                c.hide(WindowInsets.Type.systemBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (has && root != null) whole();
    }

    /** The game itself puts its steps into the history: each press goes one screen back, from the main menu the app closes. */
    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        boolean hidden = offline != null && offline.getVisibility() == View.VISIBLE;
        if (web != null && !hidden && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (web != null) web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            root.removeView(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    private static int major(String version) {
        try {
            return Integer.parseInt(version.split("\\.")[0]);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static FrameLayout.LayoutParams full() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }
}
