package com.oneuibook.prism;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.view.MotionEvent;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * The drawn cards of a story, played by the page in assets/recap inside the app. Everything the page asks for is
 * answered here from the app itself; nothing goes out to the network. {@link RecapStory} keeps the order, the time, the
 * header and the finger, and shows its own painted cards instead when there is no working web view.
 */
final class RecapWeb {
    /** Off: stories use the painted cards (tests). */
    static boolean enabled = true;
    private static final String HOST = "recap.invalid";
    static final String SAMPLE_ALTAR = "img/altar.webp";
    /** How long the page may wait for covers before the drawn sleeves stand in for them. */
    private static final long COVERS_MS = 3000;

    interface Host {
        /** The page can show cards. */
        void loaded();
        /** Card {@code i} is on; it lasts {@code ms} (0: until {@link #done}). */
        void ready(int i, int ink, long ms, String spoken);
        /** Where a card that waits for the listener stands, 0..1. */
        void at(int i, float u);
        void done(int i);
        /** This card could not be drawn. */
        void failed(int i);
        /** The page is gone; it will not come back. */
        void lost();
    }

    final WebView view;
    private final Context app;
    private final Host host;
    private final RecapStats.Report rep;
    private final Set<String> has;
    private final List<RecapDeck.Card> cards;
    private final File altar;
    private final boolean sample;
    private final float safeTop;
    private final Map<String, Bitmap> art = new ConcurrentHashMap<>();
    private final Map<String, String> artAt = new HashMap<>();
    private final CountDownLatch covers;
    private boolean closed;

    /** Null when the phone has no working web view. */
    static RecapWeb create(Context c, RecapStats.Report rep, Set<String> has, List<RecapDeck.Card> cards, File altar, boolean sample, float safeTopDp, Host host) {
        if (!enabled) return null;
        try {
            return new RecapWeb(c, rep, has, cards, altar, sample, safeTopDp, host);
        } catch (Throwable t) {   // no web view installed, or it is being updated
            android.util.Log.w("RecapWeb", t);
            return null;
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private RecapWeb(Context c, RecapStats.Report rep, Set<String> has, List<RecapDeck.Card> cards, File altar, boolean sample, float safeTopDp, Host host) {
        app = c.getApplicationContext();
        this.host = host; this.rep = rep; this.has = has; this.cards = cards; this.altar = altar; this.sample = sample;
        safeTop = safeTopDp;
        Set<String> urls = RecapData.covers(rep);
        covers = new CountDownLatch(urls.size());
        int n = 0;
        for (String u : urls) {
            String at = "art/" + n++ + ".jpg";
            artAt.put(u, at);
            Img.load(u, 640, b -> { if (b != null) art.put(at, b); covers.countDown(); });
        }
        view = new WebView(c) {
            // the story decides what a finger means
            @Override public boolean dispatchTouchEvent(MotionEvent e) { return false; }
        };
        view.setBackgroundColor(Color.TRANSPARENT);
        view.setVerticalScrollBarEnabled(false);
        view.setHorizontalScrollBarEnabled(false);
        view.setOverScrollMode(android.view.View.OVER_SCROLL_NEVER);
        view.setFocusable(false);
        view.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        android.webkit.WebSettings w = view.getSettings();
        w.setJavaScriptEnabled(true);
        w.setTextZoom(100);
        w.setAllowFileAccess(false);
        w.setAllowContentAccess(false);
        view.addJavascriptInterface(new Calls(), "App");
        view.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(ConsoleMessage m) {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) android.util.Log.w("RecapWeb", m.sourceId() + ":" + m.lineNumber() + " " + m.message());
                return true;
            }
        });
        view.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest q) { return true; }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest q) { return answer(q.getUrl()); }
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) { if (!closed) host.lost(); return true; }
        });
        view.loadUrl("https://" + HOST + "/index.html");
    }

    /** What the page calls; every call is handed to the main thread. */
    private final class Calls {
        private void post(Runnable r) { Spotify.MAIN.post(() -> { if (!closed) r.run(); }); }
        @JavascriptInterface public void loaded() { post(host::loaded); }
        @JavascriptInterface public void ready(int i, String ink, double seconds, String spoken) { post(() -> host.ready(i, colour(ink), Math.round(seconds * 1000), spoken)); }
        @JavascriptInterface public void at(int i, double u) { post(() -> host.at(i, (float) u)); }
        @JavascriptInterface public void done(int i) { post(() -> host.done(i)); }
        @JavascriptInterface public void failed(int i) { post(() -> host.failed(i)); }
    }

    static int colour(String css) {
        try {
            if (css.length() == 4) css = "#" + css.charAt(1) + css.charAt(1) + css.charAt(2) + css.charAt(2) + css.charAt(3) + css.charAt(3);
            return Color.parseColor(css);
        } catch (RuntimeException e) { return 0xFFFFFFFF; }
    }

    // ------------------------------------------------------------------ what the page is told

    void go(int i, int next) { run("go(" + i + "," + next + ")"); }
    /** Draws a card ahead of its turn, while one of the story's own pages is on. */
    void ahead(int i) { run("ahead(" + i + ")"); }
    void hold(boolean hold) { run(hold ? "hold()" : "resume()"); }
    /** The story shows one of its own pages. */
    void away() { run("away()"); }

    /** A finger on a card that can be played with; {@code used} hears whether the card took it. */
    void touch(int kind, float x, float y, Consumer<Boolean> used) {
        float d = view.getResources().getDisplayMetrics().density;
        String js = "touch(" + kind + "," + (x - view.getLeft()) / d + "," + (y - view.getTop()) / d + ")";
        if (closed) return;
        view.evaluateJavascript(js, used == null ? null : v -> { if (!closed) used.accept("true".equals(v)); });
    }

    private void run(String js) { if (!closed) view.evaluateJavascript(js, null); }

    void close() {
        if (closed) return;
        closed = true;
        android.view.ViewParent p = view.getParent();
        if (p instanceof android.view.ViewGroup) ((android.view.ViewGroup) p).removeView(view);
        view.destroy();
    }

    // ------------------------------------------------------------------ what the page asks for

    private WebResourceResponse answer(android.net.Uri u) {
        try {
            String path = u.getPath();
            if (HOST.equals(u.getHost()) && path != null && !path.contains("..")) {
                InputStream in = open(path.substring(1));
                if (in != null) {
                    String type = type(path);
                    WebResourceResponse r = new WebResourceResponse(type, type.startsWith("text/") ? "utf-8" : null, in);
                    // the same address holds another story's covers and figures next time
                    r.setResponseHeaders(java.util.Collections.singletonMap("Cache-Control", "no-store"));
                    return r;
                }
            }
        } catch (Exception e) { android.util.Log.w("RecapWeb", String.valueOf(u.getPath()), e); }
        // never out to the network, not even for a mistake
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, new ByteArrayInputStream(new byte[0]));
    }

    InputStream open(String path) throws Exception {
        switch (path) {
            case "data.js": return new ByteArrayInputStream(data().getBytes(StandardCharsets.UTF_8));
            case "font/recap_heavy.ttf": return app.getResources().openRawResource(R.font.recap_heavy);
            case "font/recap_round.ttf": return app.getResources().openRawResource(R.font.recap_round);
            case "altar.jpg": return altar == null ? null : new FileInputStream(altar);
            default:
        }
        Bitmap b = art.get(path);
        if (b != null) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 90, o);
            return new ByteArrayInputStream(o.toByteArray());
        }
        if (path.startsWith("art/") || path.equals("favicon.ico")) return null;
        return app.getAssets().open("recap/" + path);
    }

    /** The listener's own figures and the cards of this story, as a script. */
    String data() throws Exception {
        covers.await(COVERS_MS, TimeUnit.MILLISECONDS);
        Map<String, String> at = new HashMap<>();
        for (Map.Entry<String, String> e : artAt.entrySet()) if (art.containsKey(e.getValue())) at.put(e.getKey(), e.getValue());
        JSONObject d = RecapData.json(app, rep, has, at, sample ? SAMPLE_ALTAR : altar == null ? null : "altar.jpg", sample);
        JSONArray play = RecapData.play(cards);
        return ("window.DATA=" + d + ";window.PLAY=" + play + ";window.SAFE=" + Math.round(safeTop) + ";").replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
    }

    private static String type(String path) {
        String e = path.substring(path.lastIndexOf('.') + 1);
        switch (e) {
            case "html": return "text/html";
            case "js": return "text/javascript";
            case "png": return "image/png";
            case "jpg": return "image/jpeg";
            case "webp": return "image/webp";
            case "woff2": return "font/woff2";
            case "ttf": return "font/ttf";
            default: return "application/octet-stream";
        }
    }
}
