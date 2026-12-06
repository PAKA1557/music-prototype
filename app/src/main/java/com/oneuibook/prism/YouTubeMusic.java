package com.oneuibook.prism;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.MutableContextWrapper;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * YouTube Music integration inspired by Square (https://github.com/Lelonio/Square):
 * - Full third music source ("ytm") alongside Local & Spotify: Home Quick Picks, Charts, Search (songs/videos/albums/artists),
 *   optional Google Sign-In via standard WebView cookies (SAPISIDHASH) for personal playlists/likes/official Recap.
 * - Playback powered by YouTube's official HTML5 mobile web player inside a hidden Android WebView (same proven architecture
 *   as SpotifyWeb), eliminating the ~1 MiB (~60s) HTTP 403 cutoff on unofficial InnerTube stream URLs while sharing the user's
 *   Google/YouTube Premium session cookies natively.
 */
final class YouTubeMusic {
    private YouTubeMusic() {}

    static final String ORIGIN = "https://music.youtube.com";
    static final String API_BASE = "https://music.youtube.com/youtubei/v1/";
    private static final String PREF_COOKIE = "ytm_cookie";
    private static final String PREF_ACCOUNT = "ytm_account";
    static final String PREF_ADBLOCK = "ytm_adblock";

    static boolean adBlockEnabled(Context c) {
        Context ctx = c != null ? c : app;
        return ctx == null || MainActivity.prefs(ctx).getBoolean(PREF_ADBLOCK, true);
    }

    /** Matches standard ad-network hosts & YouTube ad-only endpoints (never blocks actual playback/player endpoints). */
    static boolean isAdUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isEmpty()) return false;
        String u = rawUrl.toLowerCase(Locale.US);
        if (u.contains("googlevideo.com/videoplayback")) return false;
        if (u.contains("/youtubei/v1/player") || u.contains("/youtubei/v1/browse") || u.contains("/youtubei/v1/search")) return false;
        try {
            android.net.Uri uri = android.net.Uri.parse(u);
            String host = uri.getHost();
            if (host != null) {
                if (host.equals("doubleclick.net") || host.endsWith(".doubleclick.net")
                        || host.equals("googlesyndication.com") || host.endsWith(".googlesyndication.com")
                        || host.equals("googleadservices.com") || host.endsWith(".googleadservices.com")
                        || host.equals("adservice.google.com") || host.endsWith(".adservice.google.com")
                        || host.equals("imasdk.googleapis.com")) {
                    return true;
                }
            }
            String path = uri.getPath();
            if (path != null) {
                if (path.startsWith("/pagead/") || path.startsWith("/api/stats/ads")
                        || path.startsWith("/get_midroll_info") || path.startsWith("/ptracking")
                        || path.startsWith("/pcs/activeview")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    static final ExecutorService IO = Executors.newFixedThreadPool(4);
    static Context app;

    /** Test seam for Robolectric UI tests (returns mock shelves/tracks without network). */
    static java.util.function.Function<String, List<Widgets.Item>> testFixtures;

    static final class OfficialRecap {
        boolean fromOfficial;
        String headline = "YouTube Music 리캡";
        String periodLabel = "전체 기간";
        String statSummary = "";
        final List<Widgets.Item> topTracks = new ArrayList<>();
        final List<Widgets.Item> topArtists = new ArrayList<>();
        final List<Widgets.Item> topAlbums = new ArrayList<>();
        final List<Widgets.Item> playlists = new ArrayList<>();
        /** Every Recap YouTube Music offers (seasonal + yearly), newest first where dates are known. */
        final List<RecapEntry> recaps = new ArrayList<>();
        /** Index into {@link #recaps} to show first: the newest one. */
        int defaultIndex;
    }

    /** One official Recap (e.g. "2026 여름 리캡"): a playlist or a Recap page variant (browseId + params). */
    static final class RecapEntry {
        String label = "", sub = "", browseId = "", params = "", image = "";
        int score;          // when the period ends: year * 12 + month (yearly = December); 0 when undated
        boolean fromCarousel;
    }

    /** year*10 + season from a Recap title; 0 if it has no year. */
    static int recapScore(String text) {
        int end = recapEndIndex(text);
        return end <= 0 ? 0 : end;
    }

    /**
     * When a Recap's period ends, as year*12 + month (0 = undated). Reads "2025", "25년", "'25", month ranges
     * ("6~8월", "Jun – Aug") and season words; a yearly Recap ends in December, after that year's fall.
     */
    static int recapEndIndex(String text) {
        int y = recapYear(text);
        if (y == 0) return 0;
        String t = text.toLowerCase(Locale.ROOT);
        int end = 12;   // no season / months: the yearly Recap
        java.util.regex.Matcher mr = java.util.regex.Pattern.compile("(\\d{1,2})\\s*월?\\s*[~\\-–—]\\s*(\\d{1,2})\\s*월").matcher(t);
        if (mr.find()) {
            int from = Integer.parseInt(mr.group(1)), to = Integer.parseInt(mr.group(2));
            if (to >= 1 && to <= 12) {
                end = to;
                if (from > to) y += 1;   // "12~2월": ends in February of the next year
            }
        } else if (t.contains("winter") || t.contains("겨울") || t.contains("冬")) end = 2;
        else if (t.contains("spring") || t.contains("봄") || t.contains("春")) end = 5;
        else if (t.contains("summer") || t.contains("여름") || t.contains("夏")) end = 8;
        else if (t.contains("fall") || t.contains("autumn") || t.contains("가을") || t.contains("秋")) end = 11;
        else {
            String[] mon = {"jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec"};
            int last = -1, lastPos = -1;
            for (int i = 0; i < 12; i++) {
                java.util.regex.Matcher mm = java.util.regex.Pattern.compile("\\b" + mon[i]).matcher(t);
                while (mm.find()) if (mm.start() > lastPos) { lastPos = mm.start(); last = i + 1; }
            }
            if (last > 0) end = last;
        }
        return y * 12 + end;
    }

    /** Whether the newest dated Recap ended more than 4 months before {@code nowIndex} (year*12 + month). */
    static boolean recapsStale(List<RecapEntry> recaps, int nowIndex) {
        if (recaps == null || recaps.isEmpty()) return true;
        int newest = 0;
        for (RecapEntry e : recaps) newest = Math.max(newest, e.score);
        return newest > 0 && nowIndex - newest > 4;
    }

    /** Text from runs / simpleText / element-model {"content": ...} / plain string. */
    private static String textAny(Object node) {
        if (node == null) return "";
        if (node instanceof String) return ((String) node).trim();
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            if (o.opt("content") instanceof String) return o.optString("content", "").trim();
        }
        return extractText(node);
    }

    /** First browseEndpoint inside {@code node}: {browseId, params}, or null. */
    private static String[] firstBrowse(Object node) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            JSONObject be = o.optJSONObject("browseEndpoint");
            if (be != null && !be.optString("browseId", "").isEmpty()) return new String[]{be.optString("browseId"), be.optString("params", "")};
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) { String[] f = firstBrowse(o.opt(it.next())); if (f != null) return f; }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) { String[] f = firstBrowse(a.opt(i)); if (f != null) return f; }
        }
        return null;
    }

    private static String firstUrl(Object node) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            String u = o.optString("url", "");
            if (u.startsWith("http")) return u;
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) { String f = firstUrl(o.opt(it.next())); if (!f.isEmpty()) return f; }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) { String f = firstUrl(a.opt(i)); if (!f.isEmpty()) return f; }
        }
        return "";
    }

    private static void addRecap(List<RecapEntry> list, RecapEntry e) {
        if (e.browseId.isEmpty() || e.label.isEmpty()) return;
        for (RecapEntry x : list) if (x.browseId.equals(e.browseId) && x.params.equals(e.params)) return;
        list.add(e);
    }

    /** Season selector chips / menu items on the Recap page that point at another Recap variant. */
    private static void collectRecapNavs(Object node, List<RecapEntry> out) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            JSONObject nav = o.optJSONObject("navigationEndpoint");
            if (nav == null) nav = o.optJSONObject("onTap");
            JSONObject be = nav == null ? null : nav.optJSONObject("browseEndpoint");
            if (be != null && "FEmusic_listening_review".equals(be.optString("browseId")) && !be.optString("params", "").isEmpty()) {
                RecapEntry e = new RecapEntry();
                e.label = textAny(o.has("text") ? o.opt("text") : o.opt("title"));
                e.browseId = be.optString("browseId");
                e.params = be.optString("params", "");
                e.score = recapScore(e.label);
                addRecap(out, e);
            }
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) collectRecapNavs(o.opt(it.next()), out);
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) collectRecapNavs(a.opt(i), out);
        }
    }

    /**
     * Reads every Recap offered on the Recap page: the header highlights carousel (one panel per Recap),
     * season selector chips, and Recap playlists in the page and in the library.
     */
    static void parseRecapList(JSONObject res, List<Widgets.Item> libraryPlaylists, OfficialRecap out) {
        if (res != null) {
            List<JSONObject> hcs = new ArrayList<>();
            collectByKey(res, "highlightsCarousel", hcs);
            for (JSONObject hc : hcs) {
                JSONArray panels = hc.optJSONArray("panels");
                if (panels == null) continue;
                for (int i = 0; i < panels.length(); i++) {
                    JSONObject p = panels.optJSONObject(i);
                    if (p == null) continue;
                    RecapEntry e = new RecapEntry();
                    e.label = textAny(p.opt("title"));
                    e.sub = textAny(p.opt("strapline"));
                    String desc = textAny(p.opt("description"));
                    String[] b = firstBrowse(p.opt("textOnTap"));
                    if (b == null) b = firstBrowse(p.opt("cta"));
                    if (b == null) b = firstBrowse(p.opt("thumbnail"));
                    if (b != null) { e.browseId = b[0]; e.params = b[1]; }
                    e.image = firstUrl(p.opt("backgroundImage"));
                    if (e.image.isEmpty()) e.image = firstUrl(p.opt("thumbnail"));
                    if (e.label.isEmpty()) e.label = e.sub;
                    e.score = recapScore(e.label + " " + e.sub + " " + desc);
                    e.fromCarousel = true;
                    addRecap(out.recaps, e);
                }
            }
            collectRecapNavs(res, out.recaps);
            for (List<Widgets.Item> shelf : shelvesOf(res).values())
                for (Widgets.Item it : shelf) addRecapPlaylist(out.recaps, it);
        }
        if (libraryPlaylists != null) for (Widgets.Item it : libraryPlaylists) addRecapPlaylist(out.recaps, it);
        // newest first when titles carry dates; otherwise keep YouTube's own order (carousel first)
        int best = -1, bestScore = 0;
        for (int i = 0; i < out.recaps.size(); i++) {
            if (out.recaps.get(i).score > bestScore) { bestScore = out.recaps.get(i).score; best = i; }
        }
        out.defaultIndex = best >= 0 ? best : 0;
    }

    private static Map<String, List<Widgets.Item>> shelvesOf(JSONObject res) {
        Map<String, List<Widgets.Item>> m = new LinkedHashMap<>();
        extractShelvesAny(res, m);
        return m;
    }

    private static void addRecapPlaylist(List<RecapEntry> list, Widgets.Item pl) {
        if (pl == null || !"ytm_playlist".equals(pl.type)) return;
        String tl = pl.title == null ? "" : pl.title.toLowerCase(Locale.ROOT);
        if (!tl.contains("recap") && !tl.contains("리캡") && !tl.contains("まとめ")) return;
        RecapEntry e = new RecapEntry();
        e.label = pl.title;
        e.sub = pl.subtitle == null ? "" : pl.subtitle;
        e.browseId = pl.uri != null && pl.uri.startsWith("ytm:browse:") ? pl.uri.substring(11) : (pl.id == null ? "" : pl.id);
        e.image = pl.image == null ? "" : pl.image;
        e.score = recapScore(e.label + " " + e.sub);
        addRecap(list, e);
    }

    /** Loads one Recap: a playlist (its songs are the top songs) or a Recap page variant (its shelves). */
    static void fetchRecapEntry(RecapEntry e, Consumer<OfficialRecap> cb) {
        IO.execute(() -> {
            OfficialRecap out = new OfficialRecap();
            out.headline = e.label;
            out.periodLabel = e.sub.isEmpty() ? "공식 리캡" : e.sub;
            try {
                JSONObject req = new JSONObject().put("context", webRemixContext()).put("browseId", e.browseId);
                if (!e.params.isEmpty()) req.put("params", e.params);
                JSONObject res = postJson(API_BASE + "browse?prettyPrint=false", req, null, true);
                if (e.browseId.startsWith("FE") && isUpdateNotice(res)) {
                    // a Recap page (e.g. one season) that only the phone apps may open
                    JSONObject r = browseAsOtherClients(e.browseId, e.params);
                    if (r != null) res = r;
                }
                if (res != null) {
                    if (e.browseId.startsWith("FE")) {
                        classifyRecapShelves(shelvesOf(res), out);
                    } else {
                        List<Widgets.Item> all = new ArrayList<>();
                        extractAnyItemsRecursive(res, all, 100);
                        for (Widgets.Item it : all) if (it.track != null && !containsId(out.topTracks, it.id)) out.topTracks.add(it);
                    }
                }
            } catch (Exception ignored) {}
            finishRecap(out);
            Spotify.MAIN.post(() -> cb.accept(out));
        });
    }

    private static void classifyRecapShelves(Map<String, List<Widgets.Item>> shelves, OfficialRecap out) {
        for (Map.Entry<String, List<Widgets.Item>> en : shelves.entrySet()) {
            String k = en.getKey().toLowerCase(Locale.ROOT);
            for (Widgets.Item it : en.getValue()) {
                if ("ytm_playlist".equals(it.type)) {
                    if (!containsId(out.playlists, it.id)) out.playlists.add(it);
                } else if ("ytm_artist".equals(it.type) || k.contains("artist") || k.contains("아티스트")) {
                    if (!containsId(out.topArtists, it.id)) out.topArtists.add(it);
                } else if ("ytm_album".equals(it.type) || k.contains("album") || k.contains("앨범")) {
                    if (!containsId(out.topAlbums, it.id)) out.topAlbums.add(it);
                } else if (it.track != null) {
                    if (!containsId(out.topTracks, it.id)) out.topTracks.add(it);
                }
            }
        }
    }

    /** Top artists from the songs when the Recap has no artist shelf of its own. */
    private static void finishRecap(OfficialRecap out) {
        if (out.topArtists.isEmpty() && !out.topTracks.isEmpty()) {
            Map<String, Widgets.Item> arMap = new LinkedHashMap<>();
            Map<String, Integer> count = new java.util.HashMap<>();
            for (Widgets.Item tr : out.topTracks) {
                if (tr.track == null || tr.track.artist == null || tr.track.artist.isEmpty() || "YouTube Music".equals(tr.track.artist)) continue;
                String an = tr.track.artist;
                count.put(an, count.getOrDefault(an, 0) + 1);
                if (!arMap.containsKey(an)) {
                    Widgets.Item ai = new Widgets.Item();
                    ai.type = "artist";
                    ai.id = "ytm_ar:" + an;
                    ai.title = an;
                    ai.subtitle = "YouTube Music";
                    ai.image = tr.image;
                    arMap.put(an, ai);
                }
            }
            List<Widgets.Item> ars = new ArrayList<>(arMap.values());
            // most songs in the Recap first; stable, so ties keep Recap order
            java.util.Collections.sort(ars, (a, b) -> Integer.compare(count.get(b.title), count.get(a.title)));
            for (int i = 0; i < Math.min(10, ars.size()); i++) out.topArtists.add(ars.get(i));
        }
        out.fromOfficial = !out.topTracks.isEmpty() || !out.topArtists.isEmpty() || !out.playlists.isEmpty();
        if (out.fromOfficial) out.statSummary = out.topTracks.size() + "곡 · 공식 YouTube Music 리캡";
    }

    /** Largest 4-digit year (2000-2099) in a title, or 0. Used to pick the newest official Recap playlist. */
    static int recapYear(String title) {
        int best = 0;
        if (title == null) return 0;
        java.util.regex.Matcher mt = java.util.regex.Pattern.compile("(?<!\\d)(20\\d\\d)(?!\\d)").matcher(title);
        while (mt.find()) best = Math.max(best, Integer.parseInt(mt.group(1)));
        if (best > 0) return best;
        // two-digit years: "25년 6~8월 Recap", "Recap '25"
        java.util.regex.Matcher m2 = java.util.regex.Pattern.compile("(?<![\\d])(?:'|’)?(\\d{2})\\s*년|['’](\\d{2})(?!\\d)").matcher(title);
        while (m2.find()) {
            String g = m2.group(1) != null ? m2.group(1) : m2.group(2);
            best = Math.max(best, 2000 + Integer.parseInt(g));
        }
        return best;
    }

    static final class DetailData {
        String browseId;
        String type; // ytm_album / ytm_playlist / ytm_artist
        String title = "";
        String subtitle = "";
        String meta = "";
        String image = "";
        String artistBrowseId = "";
        /** A YouTube channel (no YouTube Music artist page): its tracks are the channel's own uploads. */
        boolean channel;
        final List<Widgets.Item> tracks = new ArrayList<>();
        final Map<String, List<Widgets.Item>> shelves = new LinkedHashMap<>();
    }

    static final class SearchBundle {
        Widgets.Item topResult;
        final List<Widgets.Item> tracks = new ArrayList<>();
        final List<Widgets.Item> videos = new ArrayList<>();
        final List<Widgets.Item> artists = new ArrayList<>();
        final List<Widgets.Item> albums = new ArrayList<>();
        final List<Widgets.Item> playlists = new ArrayList<>();
        /** YouTube channels named like the query (uploaders, fan / cover channels), from YouTube's channel search. */
        final List<Widgets.Item> channels = new ArrayList<>();
        boolean geoBlocked;
        String geoReason = "";
        /** Continuation token of the Songs-filtered search, for "Show more". Empty when there are no more pages. */
        String songsCont = "";
        boolean isEmpty() {
            return topResult == null && tracks.isEmpty() && videos.isEmpty()
                    && artists.isEmpty() && albums.isEmpty() && playlists.isEmpty() && channels.isEmpty();
        }
    }

    static volatile String lastHomeGeoReason = "";

    static boolean isYtm(Player.Track t) {
        return t != null && t.uri != null && t.uri.startsWith("ytm:");
    }

    static String videoIdOf(String uriOrId) {
        if (uriOrId == null) return "";
        if (uriOrId.startsWith("ytm:track:")) return uriOrId.substring(10);
        if (uriOrId.startsWith("ytm:video:")) return uriOrId.substring(10);
        if (uriOrId.startsWith("ytm:")) return uriOrId.substring(4);
        return uriOrId;
    }

    static boolean signedIn(Context c) {
        String ck = cookie(c);
        return ck != null && (ck.contains("SAPISID=") || ck.contains("__Secure-3PAPISID="));
    }

    static String cookie(Context c) {
        Context ctx = c != null ? c : app;
        if (ctx == null) return "";
        String v = SecureVault.get(MainActivity.prefs(ctx), PREF_COOKIE);
        return v == null ? "" : v;
    }

    static boolean isTrustedGoogleOrYouTubeUrl(String url) {
        if (url == null || !url.startsWith("https://")) return false;
        try {
            android.net.Uri u = android.net.Uri.parse(url);
            String host = u.getHost();
            if (host == null) return false;
            String h = host.toLowerCase(Locale.ROOT);
            return "youtube.com".equals(h) || h.endsWith(".youtube.com")
                    || "google.com".equals(h) || h.endsWith(".google.com")
                    || "gstatic.com".equals(h) || h.endsWith(".gstatic.com")
                    || "googleapis.com".equals(h) || h.endsWith(".googleapis.com");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void hardenWebSettings(WebSettings ws) {
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setAllowFileAccessFromFileURLs(false);
        ws.setAllowUniversalAccessFromFileURLs(false);
        ws.setSaveFormData(false);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
    }

    static String accountLabel(Context c) {
        Context ctx = c != null ? c : app;
        if (ctx == null) return "";
        String lbl = MainActivity.prefs(ctx).getString(PREF_ACCOUNT, "");
        return lbl.isEmpty() ? (signedIn(ctx) ? ctx.getString(R.string.ytm_signed_in) : "") : lbl;
    }

    static void signOut(Context c) {
        Context ctx = c != null ? c : app;
        if (ctx == null) return;
        MainActivity.prefs(ctx).edit().remove(PREF_COOKIE).remove(PREF_ACCOUNT).apply();
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.removeAllCookies(null);
            cm.flush();
        } catch (Throwable ignored) {}
        Spotify.MAIN.post(YouTubeMusic::stopWeb);
    }

    /** Opens a standard user-driven Google sign-in WebView for YouTube Music library sync. */
    static void showSignInDialog(Activity a, Runnable onDone) {
        if (a == null) return;
        app = a.getApplicationContext();
        FrameLayout box = new FrameLayout(a);
        WebView wv = new WebView(a);
        WebSettings ws = wv.getSettings();
        hardenWebSettings(ws);
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true);
        box.addView(wv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(500)));
        final AlertDialog[] dlg = new AlertDialog[1];
        final boolean[] completed = {false};
        wv.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest req) {
                String u = req != null && req.getUrl() != null ? req.getUrl().toString() : null;
                return !isTrustedGoogleOrYouTubeUrl(u);
            }
            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (completed[0]) return;
                try {
                    CookieManager.getInstance().flush();
                    String c1 = CookieManager.getInstance().getCookie("https://music.youtube.com");
                    String c2 = CookieManager.getInstance().getCookie("https://www.youtube.com");
                    String merged = (c1 != null && (c1.contains("SAPISID=") || c1.contains("__Secure-3PAPISID="))) ? c1 : (c2 != null ? c2 : "");
                    if (merged.contains("SAPISID=") || merged.contains("__Secure-3PAPISID=")) {
                        completed[0] = true;
                        SharedPreferences sp = MainActivity.prefs(a);
                        SecureVault.put(sp, PREF_COOKIE, merged);
                        sp.edit().putString(PREF_ACCOUNT, a.getString(R.string.ytm_signed_in)).apply();
                        stopWeb();
                        if (dlg[0] != null && dlg[0].isShowing()) dlg[0].dismiss();
                        Toast.makeText(a, R.string.ytm_signed_in, Toast.LENGTH_SHORT).show();
                        if (onDone != null) a.runOnUiThread(onDone);
                    }
                } catch (Throwable ignored) {}
            }
        });
        wv.setFocusable(true);
        wv.setFocusableInTouchMode(true);
        wv.setOnTouchListener((v, ev) -> {
            if (!v.hasFocus()) v.requestFocus();
            return false;
        });
        wv.loadUrl("https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F");
        dlg[0] = new AlertDialog.Builder(a,
                Ui.dark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle(R.string.ytm_sign_in)
                .setView(box)
                .setNegativeButton(R.string.cancel, null)
                .show();
        // Critical Android fix: AlertDialog sets FLAG_ALT_FOCUSABLE_IM when it has no EditText child,
        // which blocks the soft keyboard (IME) from ever opening inside a WebView input field.
        android.view.Window dw = dlg[0].getWindow();
        if (dw != null) {
            dw.clearFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            dw.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
        wv.requestFocus(android.view.View.FOCUS_DOWN);
    }

    private static String sapisidHash(String cookieStr) {
        if (cookieStr == null || cookieStr.isEmpty()) return null;
        String sid = extractCookie(cookieStr, "SAPISID");
        if (sid == null) sid = extractCookie(cookieStr, "__Secure-3PAPISID");
        if (sid == null || sid.isEmpty()) return null;
        try {
            long ts = System.currentTimeMillis() / 1000L;
            String raw = ts + " " + sid + " " + ORIGIN;
            byte[] dig = MessageDigest.getInstance("SHA-1").digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(40);
            for (byte b : dig) sb.append(String.format(Locale.US, "%02x", b));
            return "SAPISIDHASH " + ts + "_" + sb;
        } catch (Exception e) {
            return null;
        }
    }

    private static String extractCookie(String all, String name) {
        String key = name + "=";
        int idx = all.indexOf(key);
        if (idx < 0) return null;
        int end = all.indexOf(';', idx + key.length());
        return (end < 0 ? all.substring(idx + key.length()) : all.substring(idx + key.length(), end)).trim();
    }

    // ---------------------------------------------------------------- InnerTube requests
    /**
     * The web player's current version. YouTube Music decides which features a client gets by this number, and a
     * build that kept sending a 2025 version stopped receiving newer pages (e.g. this year's Recap). It is read from
     * music.youtube.com itself at most once a day and remembered; the constant is only the first-run fallback.
     */
    private static final String DEFAULT_CLIENT_VERSION = "1.20261124.13.00";
    private static volatile String clientVersion;
    private static volatile boolean versionRefreshing;

    static String clientVersion() {
        String v = clientVersion;
        if (v == null) {
            v = app == null ? null : MainActivity.prefs(app).getString("ytm_client_version", null);
            if (v == null || !v.matches("1\\.\\d{8}\\.\\d{2}\\.\\d{2}") || v.compareTo(DEFAULT_CLIENT_VERSION) < 0) v = DEFAULT_CLIENT_VERSION;
            clientVersion = v;
        }
        refreshClientVersion();
        return v;
    }

    private static void refreshClientVersion() {
        if (app == null || versionRefreshing || testFixtures != null) return;
        long last = MainActivity.prefs(app).getLong("ytm_client_version_at", 0L);
        if (System.currentTimeMillis() - last < 24L * 3600_000L) return;
        versionRefreshing = true;
        IO.execute(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new java.net.URL(ORIGIN + "/").openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Mobile Safari/537.36");
                String html = c.getResponseCode() == 200 ? Spotify.read(c.getInputStream()) : "";
                c.disconnect();
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("\"INNERTUBE_CLIENT_VERSION\":\"(1\\.\\d{8}\\.\\d{2}\\.\\d{2})\"").matcher(html);
                android.content.SharedPreferences.Editor e = MainActivity.prefs(app).edit().putLong("ytm_client_version_at", System.currentTimeMillis());
                if (m.find() && m.group(1).compareTo(clientVersion()) >= 0) {
                    clientVersion = m.group(1);
                    e.putString("ytm_client_version", m.group(1));
                }
                e.apply();
            } catch (Exception ignored) {
            } finally { versionRefreshing = false; }
        });
    }

    private static JSONObject webRemixContext() throws Exception { return webRemixContext(null, null); }

    /** {@code glOverride}: search another market's catalogue ranking (e.g. "US" for Pop) instead of the device's. */
    private static JSONObject webRemixContext(String glOverride) throws Exception { return webRemixContext(glOverride, null); }

    private static JSONObject webRemixContext(String glOverride, String hlOverride) throws Exception {
        String hl = hlOverride != null ? hlOverride : Locale.getDefault().getLanguage();
        String gl = glOverride != null ? glOverride : YtmVpn.effectiveGl(app);
        if (hl == null || hl.isEmpty()) hl = "ko";
        if (gl == null || gl.isEmpty()) gl = "KR";
        return new JSONObject()
                .put("client", new JSONObject()
                        .put("clientName", "WEB_REMIX")
                        .put("clientVersion", clientVersion())
                        .put("hl", hl)
                        .put("gl", gl));
    }

    /**
     * Fetches YouTube Music's own timed lyrics JSON for an exact {@code videoId} via the mobile InnerTube clients
     * ({@code /next} → {@code MPLYt...} tab → {@code /browse} → {@code timedLyricsModel}).
     * Because these timestamps are authored for this exact YouTube audio stream, they avoid master-mismatch sync drift.
     */
    static JSONObject fetchTimedLyricsSync(String rawVideoId) {
        String vid = sanitizeVideoId(rawVideoId);
        if (vid.isEmpty() || testFixtures != null) return null;
        boolean auth = signedIn(app);
        try {
            String hl = Locale.getDefault().getLanguage();
            String gl = YtmVpn.effectiveGl(app);
            if (hl == null || hl.isEmpty()) hl = "ko";
            if (gl == null || gl.isEmpty()) gl = "KR";
            JSONObject[] clients = new JSONObject[]{
                    new JSONObject().put("client", new JSONObject()
                            .put("clientName", "ANDROID_MUSIC").put("clientVersion", ANDROID_MUSIC_VERSIONS[0])
                            .put("androidSdkVersion", 34).put("hl", hl).put("gl", gl)),
                    new JSONObject().put("client", new JSONObject()
                            .put("clientName", "IOS_MUSIC").put("clientVersion", IOS_MUSIC_VERSION)
                            .put("deviceMake", "Apple").put("deviceModel", "iPhone16,2")
                            .put("osName", "iOS").put("osVersion", "18.1.0.22B83").put("hl", hl).put("gl", gl)),
                    webRemixContext()
            };
            String lyricsBrowseId = null;
            JSONObject workingCtx = null;
            for (JSONObject ctx : clients) {
                try {
                    JSONObject nReq = new JSONObject().put("context", ctx).put("videoId", vid);
                    JSONObject nRes = postJsonOnce(API_BASE + "next?prettyPrint=false", nReq, null, auth);
                    if (nRes == null && auth) nRes = postJsonOnce(API_BASE + "next?prettyPrint=false", nReq, null, false);
                    String bid = findBrowseIdPrefix(nRes, "MPLYt");
                    if (bid != null && !bid.isEmpty()) { lyricsBrowseId = bid; workingCtx = ctx; break; }
                } catch (Exception ignored) {}
            }
            if (lyricsBrowseId == null || lyricsBrowseId.isEmpty()) return null;
            // Try the client that returned MPLYt first, then ANDROID_MUSIC (which delivers timedLyricsModel)
            List<JSONObject> browseClients = new ArrayList<>();
            browseClients.add(clients[0]);
            if (workingCtx != clients[0]) browseClients.add(workingCtx);
            browseClients.add(clients[1]);
            JSONObject fallbackPlain = null;
            for (JSONObject ctx : browseClients) {
                try {
                    JSONObject bReq = new JSONObject().put("context", ctx).put("browseId", lyricsBrowseId);
                    JSONObject bRes = postJsonOnce(API_BASE + "browse?prettyPrint=false", bReq, null, auth);
                    if (bRes == null && auth) bRes = postJsonOnce(API_BASE + "browse?prettyPrint=false", bReq, null, false);
                    if (bRes == null) continue;
                    List<JSONObject> models = new ArrayList<>();
                    collectByKey(bRes, "timedLyricsModel", models);
                    if (!models.isEmpty()) return bRes;
                    if (fallbackPlain == null) fallbackPlain = bRes;
                } catch (Exception ignored) {}
            }
            return fallbackPlain;
        } catch (Exception ignored) {}
        return null;
    }

    /** Finds the first {@code browseEndpoint.browseId} starting with {@code prefix} (e.g. "MPLYt" or "MPTRt"). */
    static String findBrowseIdPrefix(Object node, String prefix) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            JSONObject be = o.optJSONObject("browseEndpoint");
            if (be != null) {
                String bid = be.optString("browseId", "");
                if (bid.startsWith(prefix)) return bid;
            }
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String f = findBrowseIdPrefix(o.opt(it.next()), prefix);
                if (f != null) return f;
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                String f = findBrowseIdPrefix(a.opt(i), prefix);
                if (f != null) return f;
            }
        }
        return null;
    }

    /**
     * All InnerTube calls here are idempotent reads (browse / search / suggestions), so transient failures are retried:
     * cold-start network, relay hiccups, 429 and 5xx used to surface straight away as "couldn't load".
     */
    private static JSONObject postJson(String url, JSONObject body, String userAgent, boolean sendAuth) throws Exception {
        final long[] backoff = {0L, 600L, 1500L};
        Exception last = null;
        for (int attempt = 0; attempt < backoff.length; attempt++) {
            if (backoff[attempt] > 0) Thread.sleep(backoff[attempt]);
            try {
                JSONObject r = postJsonOnce(url, body, userAgent, sendAuth);
                if (r != null) return r;
                int code = LAST_HTTP.get()[0];
                if (code > 0 && code < 500 && code != 429 && code != 408) return null;
            } catch (java.io.IOException e) {
                last = e;
            }
        }
        if (last != null) throw last;
        return null;
    }

    /**
     * Signed-in first, anonymous as fallback. In Korea anonymous requests are often refused or come back
     * without content (YouTube Music needs an account there), which left Explore "All" empty.
     */
    static JSONObject postJsonPreferAuth(String url, JSONObject body) throws Exception {
        JSONObject r = null;
        if (signedIn(app)) {
            try { r = postJson(url, body, null, true); } catch (Exception ignored) {}
        }
        if (r == null) r = postJson(url, body, null, false);
        return r;
    }

    // ---------------------------------------------------------------- Like (thumbs up = "Liked music")
    /** Reads whether the signed-in user has liked this song (the "next" endpoint carries likeButtonRenderer). */
    static void fetchLikeStatus(Player.Track t) {
        if (t == null || testFixtures != null || !signedIn(app)) return;
        final String id = t.id;
        final String vid = sanitizeVideoId(videoIdOf(t.uri));
        if (vid.isEmpty()) return;
        IO.execute(() -> {
            try {
                JSONObject req = new JSONObject().put("context", webRemixContext()).put("videoId", vid);
                JSONObject res = postJson(API_BASE + "next?prettyPrint=false", req, null, true);
                if (res == null) return;
                List<JSONObject> btns = new ArrayList<>();
                collectByKey(res, "likeButtonRenderer", btns);
                for (JSONObject b : btns) {
                    JSONObject tg = b.optJSONObject("target");
                    if (tg != null && !vid.equals(tg.optString("videoId", vid))) continue;
                    String st = b.optString("likeStatus", "");
                    if (st.isEmpty()) continue;
                    final boolean val = "LIKE".equals(st);
                    Player.LIKED_CACHE.put(id, val);
                    Spotify.MAIN.post(() -> {
                        if (Player.track != null && id.equals(Player.track.id) && Player.liked != val) {
                            Player.liked = val;
                            Player.notifyAll0();
                        }
                    });
                    return;
                }
            } catch (Exception ignored) {}
        });
    }

    /** Adds to / removes from "Liked music". Returns false (on the IO thread) when YouTube refused it. */
    static void setLiked(Player.Track t, boolean like, Consumer<Boolean> done) {
        final String vid = t == null ? "" : sanitizeVideoId(videoIdOf(t.uri));
        if (vid.isEmpty() || !signedIn(app) || testFixtures != null) {
            Spotify.MAIN.post(() -> done.accept(testFixtures != null));
            return;
        }
        IO.execute(() -> {
            boolean ok = false;
            try {
                JSONObject req = new JSONObject().put("context", webRemixContext())
                        .put("target", new JSONObject().put("videoId", vid));
                ok = postJson(API_BASE + (like ? "like/like" : "like/removelike") + "?prettyPrint=false", req, null, true) != null;
            } catch (Exception ignored) {}
            final boolean r = ok;
            Spotify.MAIN.post(() -> done.accept(r));
        });
    }

    /** Per-thread: parallel searches must not see each other's status codes. */
    private static final ThreadLocal<int[]> LAST_HTTP = ThreadLocal.withInitial(() -> new int[1]);

    /** Diagnostics: the exact status and body YouTube Music returns for a browse/search call. {code, body}. */
    static String[] rawPost(String path, JSONObject body, boolean sendAuth) {
        try {
            HttpURLConnection c = openPost(API_BASE + path, null, sendAuth && signedIn(app), body);
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = c.getOutputStream()) { os.write(bytes); }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String txt = in == null ? "" : Spotify.read(in);
            c.disconnect();
            return new String[]{String.valueOf(code), txt};
        } catch (Exception e) {
            return new String[]{"error", String.valueOf(e)};
        }
    }

    /**
     * The YouTube Music phone app's client. Some pages are only served to it: since 2025 the Recap page answers the
     * web player with just "update YouTube Music to see your Recap". Signed in with the same web login (cookie +
     * SAPISIDHASH), as other open-source players do for the app-only timed lyrics.
     */
    static final String[] ANDROID_MUSIC_VERSIONS = {"8.47.54", "7.21.50"};

    static JSONObject androidContext(String version) throws Exception {
        String hl = Locale.getDefault().getLanguage();
        String gl = YtmVpn.effectiveGl(app);
        if (hl == null || hl.isEmpty()) hl = "ko";
        if (gl == null || gl.isEmpty()) gl = "KR";
        return new JSONObject().put("client", new JSONObject()
                .put("clientName", "ANDROID_MUSIC")
                .put("clientVersion", version)
                .put("androidSdkVersion", Math.max(30, android.os.Build.VERSION.SDK_INT))
                .put("osName", "Android")
                .put("osVersion", android.os.Build.VERSION.RELEASE)
                .put("platform", "MOBILE")
                .put("clientFormFactor", "SMALL_FORM_FACTOR")
                .put("userAgent", "com.google.android.apps.youtube.music/" + version + " (Linux; U; Android "
                        + android.os.Build.VERSION.RELEASE + ") gzip")
                .put("hl", hl)
                .put("gl", gl));
    }

    /** True when a page is only YouTube's "update the app to see this" notice (no shelves, no header). */
    static boolean isUpdateNotice(JSONObject res) {
        if (res == null) return true;
        List<JSONObject> msgs = new ArrayList<>();
        collectByKey(res, "messageRenderer", msgs);
        if (msgs.isEmpty()) return false;
        List<JSONObject> shelves = new ArrayList<>();
        collectByKey(res, "musicCarouselShelfRenderer", shelves);
        collectByKey(res, "musicShelfRenderer", shelves);
        collectByKey(res, "highlightsCarouselModel", shelves);
        collectByKey(res, "musicElementHeaderRenderer", shelves);
        return shelves.isEmpty();
    }

    /** The Recap page: as the web player first, then as the phone app when the web only gets the update notice. */
    static JSONObject fetchRecapPage() {
        JSONObject res = null;
        try {
            JSONObject req = new JSONObject().put("context", webRemixContext()).put("browseId", "FEmusic_listening_review");
            res = postJson(API_BASE + "browse?prettyPrint=false", req, null, true);
        } catch (Exception ignored) {}
        if (!isUpdateNotice(res)) return res;
        JSONObject r = browseAsOtherClients("FEmusic_listening_review", "");
        return r != null ? r : res;
    }

    /**
     * Client identities tried for pages the web player only answers with "update the app" (the Recap). Signed in,
     * the phone-app identity with its full device description came back 400 "invalid argument", so plainer
     * variants and the iPhone app are tried too. Label → context.
     */
    static LinkedHashMap<String, JSONObject> recapClients() throws Exception {
        LinkedHashMap<String, JSONObject> m = new LinkedHashMap<>();
        String hl = Locale.getDefault().getLanguage();
        String gl = YtmVpn.effectiveGl(app);
        if (hl == null || hl.isEmpty()) hl = "ko";
        if (gl == null || gl.isEmpty()) gl = "KR";
        for (String v : ANDROID_MUSIC_VERSIONS) {
            m.put("android_plain_" + v, new JSONObject().put("client", new JSONObject()
                    .put("clientName", "ANDROID_MUSIC").put("clientVersion", v).put("androidSdkVersion", 34).put("hl", hl).put("gl", gl)));
        }
        m.put("ios_" + IOS_MUSIC_VERSION, new JSONObject().put("client", new JSONObject()
                .put("clientName", "IOS_MUSIC").put("clientVersion", IOS_MUSIC_VERSION).put("deviceMake", "Apple")
                .put("deviceModel", "iPhone16,2").put("osName", "iOS").put("osVersion", "18.1.0.22B83").put("hl", hl).put("gl", gl)));
        for (String v : ANDROID_MUSIC_VERSIONS) m.put("android_" + v, androidContext(v));
        m.put("web_en", webRemixContext().put("client", webRemixContext().getJSONObject("client").put("hl", "en")));
        return m;
    }

    static final String IOS_MUSIC_VERSION = "8.47.3";

    /** Results of the last {@link #browseAsOtherClients} run (label → HTTP status / "notice"), for diagnostics. */
    static final Map<String, String> lastRecapAttempts = java.util.Collections.synchronizedMap(new LinkedHashMap<>());

    /** {@code browseId} as each of {@link #recapClients()} until one gets real content; null if none does. */
    static JSONObject browseAsOtherClients(String browseId, String params) {
        lastRecapAttempts.clear();
        try {
            for (Map.Entry<String, JSONObject> c : recapClients().entrySet()) {
                try {
                    JSONObject req = new JSONObject().put("context", c.getValue()).put("browseId", browseId);
                    if (params != null && !params.isEmpty()) req.put("params", params);
                    JSONObject r = postJsonOnce(API_BASE + "browse?prettyPrint=false", req, null, true);
                    lastRecapAttempts.put(c.getKey(), r == null ? String.valueOf(LAST_HTTP.get()[0]) : (isUpdateNotice(r) ? "notice" : "ok"));
                    if (r != null && !isUpdateNotice(r)) return r;
                } catch (Exception ex) {
                    lastRecapAttempts.put(c.getKey(), ex.getClass().getSimpleName());
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    static JSONObject diagContext() throws Exception { return webRemixContext(); }

    /** Diagnostics: what this app's own parsers make of the raw responses (so mismatches are visible). */
    static JSONObject diagSummary(JSONObject recapRes, JSONObject likedRes, JSONObject mgRes, JSONObject chartsRes) {
        JSONObject o = new JSONObject();
        try {
            OfficialRecap r = new OfficialRecap();
            List<Widgets.Item> liked = new ArrayList<>();
            if (likedRes != null) extractAnyItemsRecursive(likedRes, liked, 80);
            parseRecapList(recapRes, liked, r);
            JSONArray recaps = new JSONArray();
            for (RecapEntry e : r.recaps) {
                recaps.put(new JSONObject().put("label", e.label).put("sub", e.sub).put("browseId", e.browseId)
                        .put("params", e.params).put("score", e.score).put("fromCarousel", e.fromCarousel));
            }
            o.put("recaps", recaps).put("recapDefaultIndex", r.defaultIndex);
            List<JSONObject> hcs = new ArrayList<>();
            if (recapRes != null) collectByKey(recapRes, "highlightsCarousel", hcs);
            o.put("recapCarousels", hcs.size());
            JSONArray shelfTitles = new JSONArray();
            if (recapRes != null) for (String k : shelvesOf(recapRes).keySet()) shelfTitles.put(k);
            o.put("recapPageShelves", shelfTitles);

            JSONObject genres = new JSONObject();
            for (String key : new String[]{"k-pop", "pop", "hip hop", "r&b", "j-pop", "rock", "indie", "jazz", "classical", "ballad", "electronic"}) {
                String[] b = mgRes == null ? null : findGenreButton(mgRes, key);
                genres.put(key, b == null ? "(없음)" : b[0] + " / " + b[1]);
            }
            JSONArray labels = new JSONArray();
            if (mgRes != null) {
                List<JSONObject> btns = new ArrayList<>();
                collectByKey(mgRes, "musicNavigationButtonRenderer", btns);
                for (JSONObject b : btns) labels.put(extractText(b.optJSONObject("buttonText")));
            }
            o.put("genreButtons", genres).put("moodsAndGenresLabels", labels);

            int charts = 0;
            if (chartsRes != null) for (List<Widgets.Item> v : shelvesOf(chartsRes).values()) charts += v.size();
            o.put("chartsItems", charts);
            o.put("signedIn", signedIn(app)).put("gl", YtmVpn.effectiveGl(app)).put("hl", Locale.getDefault().getLanguage());
        } catch (Exception e) {
            try { o.put("error", String.valueOf(e)); } catch (Exception ignored) {}
        }
        return o;
    }

    private static HttpURLConnection openPost(String url, String userAgent, boolean sendAuth) throws Exception {
        return openPost(url, userAgent, sendAuth, null);
    }

    /** {@code body}: when its context names the Android app client, the headers say so too (see androidContext). */
    private static HttpURLConnection openPost(String url, String userAgent, boolean sendAuth, JSONObject body) throws Exception {
        JSONObject cl = body == null ? null : body.optJSONObject("context");
        cl = cl == null ? null : cl.optJSONObject("client");
        boolean android = cl != null && "ANDROID_MUSIC".equals(cl.optString("clientName"));
        boolean web = cl != null && "WEB".equals(cl.optString("clientName"));
        boolean ios = cl != null && "IOS_MUSIC".equals(cl.optString("clientName"));
        HttpURLConnection c = YtmVpn.openConnection(url);
        c.setInstanceFollowRedirects(false);
        c.setRequestMethod("POST");
        c.setConnectTimeout(7000);
        c.setReadTimeout(12000);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        c.setRequestProperty("Origin", ORIGIN);
        c.setRequestProperty("X-Origin", ORIGIN);
        c.setRequestProperty("Referer", ORIGIN + "/");
        if (android) {
            c.setRequestProperty("X-YouTube-Client-Name", "21");
            c.setRequestProperty("X-YouTube-Client-Version", cl.optString("clientVersion"));
            c.setRequestProperty("User-Agent", cl.optString("userAgent"));
        } else if (ios) {
            c.setRequestProperty("X-YouTube-Client-Name", "26");
            c.setRequestProperty("X-YouTube-Client-Version", cl.optString("clientVersion"));
            c.setRequestProperty("User-Agent", "com.google.ios.youtubemusic/" + cl.optString("clientVersion") + " (iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X;)");
        } else if (web) {
            c.setRequestProperty("X-YouTube-Client-Name", "1");
            c.setRequestProperty("X-YouTube-Client-Version", cl.optString("clientVersion"));
            if (userAgent != null) c.setRequestProperty("User-Agent", userAgent);
        } else {
            c.setRequestProperty("X-YouTube-Client-Name", "67");
            c.setRequestProperty("X-YouTube-Client-Version", clientVersion());
            if (userAgent != null) c.setRequestProperty("User-Agent", userAgent);
        }
        if (sendAuth && app != null) {
            String ck = cookie(app);
            if (!ck.isEmpty()) {
                c.setRequestProperty("Cookie", ck);
                c.setRequestProperty("X-Goog-AuthUser", "0");
                String auth = sapisidHash(ck);
                if (auth != null) c.setRequestProperty("Authorization", auth);
            }
        }
        return c;
    }

    private static JSONObject postJsonOnce(String url, JSONObject body, String userAgent, boolean sendAuth) throws Exception {
        LAST_HTTP.get()[0] = 0;
        HttpURLConnection c = openPost(url, userAgent, sendAuth, body);
        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = c.getOutputStream()) { os.write(bytes); }
        int code = c.getResponseCode();
        LAST_HTTP.get()[0] = code;
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String txt = in == null ? "" : Spotify.read(in);
        c.disconnect();
        if (code >= 400 || txt.isEmpty()) { if (code < 400) LAST_HTTP.get()[0] = 503; return null; }
        return new JSONObject(txt);
    }

    // ---------------------------------------------------------------- Catalog: Home / Charts / Search
    static void fetchHome(Consumer<Map<String, List<Widgets.Item>>> cb) {
        if (testFixtures != null) {
            Map<String, List<Widgets.Item>> m = new LinkedHashMap<>();
            m.put("quick", testFixtures.apply("home_quick"));
            m.put("charts", testFixtures.apply("home_charts"));
            Spotify.MAIN.post(() -> cb.accept(m));
            return;
        }
        IO.execute(() -> {
            Map<String, List<Widgets.Item>> sections = new LinkedHashMap<>();
            lastHomeGeoReason = "";
            try {
                JSONObject req = new JSONObject()
                        .put("context", webRemixContext())
                        .put("browseId", "FEmusic_home");
                JSONObject res = postJson(API_BASE + "browse?prettyPrint=false", req, null, true);
                if (res != null) {
                    String geo = YtmVpn.extractGeoBlockReason(res);
                    if (!geo.isEmpty()) lastHomeGeoReason = geo;
                    extractShelves(res, sections);
                    // Follow up to 2 Home continuation tokens so YTM Home is rich like Spotify Home
                    String cont = findContinuationToken(res);
                    for (int page = 0; page < 2 && !cont.isEmpty() && sections.size() < 10; page++) {
                        try {
                            JSONObject creq = new JSONObject().put("context", webRemixContext());
                            JSONObject cres = postJson(API_BASE + "browse?ctoken=" + Spotify.enc(cont)
                                    + "&continuation=" + Spotify.enc(cont) + "&type=next&prettyPrint=false", creq, null, true);
                            if (cres == null) break;
                            extractShelves(cres, sections);
                            String next = findContinuationToken(cres);
                            if (next.equals(cont)) break;
                            cont = next;
                        } catch (Exception ignored) { break; }
                    }
                }
            } catch (Exception ignored) {}
            // Supplement with Explore (New releases, Moods, Charts) when Home has few shelves
            if (sections.size() < 5) {
                try {
                    JSONObject req = new JSONObject()
                            .put("context", webRemixContext())
                            .put("browseId", "FEmusic_explore");
                    JSONObject res = postJson(API_BASE + "browse?prettyPrint=false", req, null, true);
                    if (res != null) extractShelves(res, sections);
                } catch (Exception ignored) {}
            }
            if (sections.isEmpty()) {
                try {
                    JSONObject req = new JSONObject()
                            .put("context", webRemixContext())
                            .put("browseId", "FEmusic_charts");
                    JSONObject res = postJson(API_BASE + "browse?prettyPrint=false", req, null, false);
                    if (res != null) extractShelves(res, sections);
                } catch (Exception ignored) {}
            }
            Spotify.MAIN.post(() -> cb.accept(sections));
        });
    }

    private static String findContinuationToken(Object node) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            JSONObject ncd = o.optJSONObject("nextContinuationData");
            if (ncd != null) {
                String c = ncd.optString("continuation", "");
                if (!c.isEmpty()) return c;
            }
            JSONObject cc = o.optJSONObject("continuationCommand");
            if (cc != null) {
                String c = cc.optString("token", "");
                if (!c.isEmpty()) return c;
            }
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                if ("header".equals(k) || "menu".equals(k)) continue;
                String f = findContinuationToken(o.opt(k));
                if (!f.isEmpty()) return f;
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                String f = findContinuationToken(a.opt(i));
                if (!f.isEmpty()) return f;
            }
        }
        return "";
    }

    /** Fetches a YouTube Music browse endpoint (Library playlists/albums/artists/liked songs/history or playlist tracks). */
    static void fetchBrowseList(String browseId, Consumer<List<Widgets.Item>> cb) {
        if (testFixtures != null) {
            List<Widgets.Item> list = testFixtures.apply("browse:" + browseId);
            if (list == null || list.isEmpty()) list = testFixtures.apply("charts");
            final List<Widgets.Item> resList = list != null ? list : Collections.emptyList();
            Spotify.MAIN.post(() -> cb.accept(resList));
            return;
        }
        IO.execute(() -> {
            List<Widgets.Item> out = fetchBrowseListSync(browseId, 50);
            Spotify.MAIN.post(() -> cb.accept(out));
        });
    }

    /**
     * Every song of a playlist (browse "VL…"), following its continuation pages — a single browse stops at 100.
     * Only the playlist's own rows are read, not the "suggestions" shelf that follows them. Worker thread.
     */
    static List<Widgets.Item> fetchPlaylistAllSync(String browseId, int limit) {
        List<Widgets.Item> out = new ArrayList<>();
        if (browseId == null || browseId.isEmpty() || testFixtures != null) return out;
        try {
            JSONObject req = new JSONObject().put("context", webRemixContext()).put("browseId", browseId);
            JSONObject res = postJsonPreferAuth(API_BASE + "browse?prettyPrint=false", req);
            List<JSONObject> shelves = new ArrayList<>();
            if (res != null) {
                collectByKey(res, "musicPlaylistShelfRenderer", shelves);
                collectByKey(res, "musicShelfRenderer", shelves);
            }
            String token = "";
            for (JSONObject sh : shelves) {
                addPlaylistRows(sh.optJSONArray("contents"), out, limit);
                if (token.isEmpty()) token = rowsContinuation(sh.optJSONArray("contents"));
            }
            for (int page = 0; page < 12 && !token.isEmpty() && out.size() < limit; page++) {
                JSONObject creq = new JSONObject().put("context", webRemixContext()).put("continuation", token);
                JSONObject cres = postJsonPreferAuth(API_BASE + "browse?prettyPrint=false", creq);
                if (cres == null) break;
                List<JSONObject> acts = new ArrayList<>();
                collectByKey(cres, "appendContinuationItemsAction", acts);
                String next = "";
                int before = out.size();
                for (JSONObject a : acts) {
                    addPlaylistRows(a.optJSONArray("continuationItems"), out, limit);
                    if (next.isEmpty()) next = rowsContinuation(a.optJSONArray("continuationItems"));
                }
                if (out.size() == before || next.equals(token)) break;
                token = next;
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static void addPlaylistRows(JSONArray rows, List<Widgets.Item> out, int limit) {
        if (rows == null) return;
        List<Widgets.Item> items = new ArrayList<>();
        extractAnyItemsRecursive(rows, items, limit + 20);
        for (Widgets.Item it : items) if (out.size() < limit && it.track != null && !containsId(out, it.id)) out.add(it);
    }

    /** The token of a row list's trailing continuationItemRenderer ("" when the list is complete). */
    private static String rowsContinuation(JSONArray rows) {
        if (rows == null || rows.length() == 0) return "";
        JSONObject last = rows.optJSONObject(rows.length() - 1);
        JSONObject cir = last == null ? null : last.optJSONObject("continuationItemRenderer");
        if (cir == null) return "";
        List<JSONObject> cmds = new ArrayList<>();
        collectByKey(cir, "continuationCommand", cmds);
        return cmds.isEmpty() ? "" : cmds.get(0).optString("token", "");
    }

    static List<Widgets.Item> fetchBrowseListSync(String browseId, int limit) {
        List<Widgets.Item> out = new ArrayList<>();
        if (browseId == null || browseId.isEmpty()) return out;
        try {
            JSONObject req = new JSONObject()
                    .put("context", webRemixContext())
                    .put("browseId", browseId);
            JSONObject res = postJson(API_BASE + "browse?prettyPrint=false", req, null, true);
            if (res != null) extractAnyItemsRecursive(res, out, limit);
        } catch (Exception ignored) {}
        return out;
    }

    /**
     * Fetches official YouTube Music Recap via authenticated InnerTube endpoints:
     * 1) FEmusic_listening_review (official seasonal/yearly Recap page)
     * 2) FEmusic_liked_playlists (official generated Recap playlists)
     * 3) FEmusic_history (official server-side listening history for top songs/artists)
     */
    static void fetchOfficialRecap(Consumer<OfficialRecap> cb) {
        if (testFixtures != null) {
            OfficialRecap r = new OfficialRecap();
            List<Widgets.Item> fix = testFixtures.apply("recap_official");
            if (fix != null && !fix.isEmpty()) {
                r.fromOfficial = true;
                r.headline = "YouTube Music 공식 리캡";
                r.statSummary = fix.size() + "곡 · 공식 기록";
                r.topTracks.addAll(fix);
            }
            Spotify.MAIN.post(() -> cb.accept(r));
            return;
        }
        IO.execute(() -> {
            OfficialRecap out = new OfficialRecap();
            if (!signedIn(app)) {
                Spotify.MAIN.post(() -> cb.accept(out));
                return;
            }
            JSONObject res = fetchRecapPage();
            List<Widgets.Item> lib = fetchBrowseListSync("FEmusic_liked_playlists", 60);
            parseRecapList(res, lib, out);
            if (!out.recaps.isEmpty()) {
                // show the newest Recap, not whatever the page body happens to contain
                RecapEntry first = out.recaps.get(out.defaultIndex);
                final JSONObject page = res;
                fetchRecapEntry(first, one -> {
                    one.recaps.addAll(out.recaps);
                    one.defaultIndex = out.defaultIndex;
                    if (!one.fromOfficial && page != null) {
                        // the entry could not be opened: fall back to the Recap page's own shelves
                        classifyRecapShelves(shelvesOf(page), one);
                        finishRecap(one);
                    }
                    cb.accept(one);
                });
                return;
            }
            if (res != null) classifyRecapShelves(shelvesOf(res), out);
            finishRecap(out);
            if (out.fromOfficial) out.headline = "YouTube Music 공식 리캡";
            Spotify.MAIN.post(() -> cb.accept(out));
        });
    }

    static void fetchExploreCharts(Consumer<List<Widgets.Item>> cb) {
        if (testFixtures != null) {
            List<Widgets.Item> list = testFixtures.apply("charts");
            Spotify.MAIN.post(() -> cb.accept(list));
            return;
        }
        IO.execute(() -> {
            List<Widgets.Item> out = new ArrayList<>();
            try {
                // signed-in first (anonymous charts come back empty in Korea), then anonymous, then New releases
                String[][] tries = signedIn(app)
                        ? new String[][]{{"FEmusic_charts", "auth"}, {"FEmusic_charts", "anon"}, {"FEmusic_new_releases", "auth"}}
                        : new String[][]{{"FEmusic_charts", "anon"}, {"FEmusic_new_releases", "anon"}};
                for (String[] t : tries) {
                    JSONObject req = new JSONObject()
                            .put("context", webRemixContext())
                            .put("browseId", t[0]);
                    JSONObject res = null;
                    try { res = postJson(API_BASE + "browse?prettyPrint=false", req, null, "auth".equals(t[1])); } catch (Exception ignored) {}
                    if (res == null) continue;
                    Map<String, List<Widgets.Item>> map = new LinkedHashMap<>();
                    extractShelves(res, map);
                    for (List<Widgets.Item> v : map.values()) for (Widgets.Item x : v) if (!containsId(out, x.id)) out.add(x);
                    if (!out.isEmpty()) break;
                }
            } catch (Exception ignored) {}
            Spotify.MAIN.post(() -> cb.accept(out));
        });
    }

    static void search(String query, String filterParams, Consumer<List<Widgets.Item>> cb) {
        if (query == null || query.trim().isEmpty()) {
            Spotify.MAIN.post(() -> cb.accept(Collections.emptyList()));
            return;
        }
        if (testFixtures != null) {
            List<Widgets.Item> list = testFixtures.apply("search:" + query.trim());
            Spotify.MAIN.post(() -> cb.accept(list));
            return;
        }
        IO.execute(() -> {
            List<Widgets.Item> out = new ArrayList<>();
            try {
                JSONObject req = new JSONObject()
                        .put("context", webRemixContext())
                        .put("query", query.trim());
                if (filterParams != null && !filterParams.isEmpty()) req.put("params", filterParams);
                JSONObject res = postJsonPreferAuth(API_BASE + "search?prettyPrint=false", req);
                if (res != null) extractAnyItemsRecursive(res, out, 30);
            } catch (Exception ignored) {}
            Spotify.MAIN.post(() -> cb.accept(out));
        });
    }

    /** Next page of the Songs-filtered search. Callback gets (newItems, nextToken); nextToken is empty at the end. */
    static void searchSongsMore(String token, java.util.function.BiConsumer<List<Widgets.Item>, String> cb) {
        if (token == null || token.isEmpty()) { Spotify.MAIN.post(() -> cb.accept(Collections.emptyList(), "")); return; }
        IO.execute(() -> {
            List<Widgets.Item> out = new ArrayList<>();
            String next = "";
            try {
                JSONObject req = new JSONObject().put("context", webRemixContext());
                JSONObject res = postJson(API_BASE + "search?ctoken=" + Spotify.enc(token) + "&continuation=" + Spotify.enc(token)
                        + "&type=next&prettyPrint=false", req, null, signedIn(app));
                if (res != null) {
                    List<Widgets.Item> all = new ArrayList<>();
                    extractAnyItemsRecursive(res, all, 40);
                    for (Widgets.Item it : all) if (it.track != null) out.add(it);
                    String lq = app == null ? "" : MainActivity.prefs(app).getString("diag_last_query", "");
                    if (!lq.isEmpty()) rankSongs(lq, out);
                    next = findContinuationToken(res);
                    if (next.equals(token)) next = "";
                }
            } catch (Exception ignored) {}
            final String fNext = next;
            Spotify.MAIN.post(() -> cb.accept(out, fNext));
        });
    }

    /** Versions people rarely mean unless they type the word: instrumentals, karaoke, sped-up edits, covers, compilations… */
    private static final String[] VARIANT_WORDS = {"instrumental", "inst", "karaoke", "backing track", "minus one",
            "sped up", "speed up", "slowed", "reverb", "nightcore", "8d", "bass boosted", "cover", "remix", "acoustic",
            "piano", "lofi", "lo-fi", "music box", "orchestra", "tribute", "originally performed", "in the style of",
            "made famous", "choreography", "dance practice", "lyric video", "lyrics", "1 hour", "1hr", "2 hour", "3 hour",
            "drum cover", "guitar cover", "vocal cover", "study music", "sleep music", "compilation", "continuous", "bgm",
            "반주", "노래방", "커버", "피아노", "오르골", "남자키", "여자키", "1시간", "2시간", "3시간", "가사",
            "모음", "플레이리스트", "공부할 때", "잠잘 때", "수면", "배경음악", "카페음악", "インスト", "カラオケ"};

    private static boolean hasWord(String low, String w) {
        int i = low.indexOf(w);
        while (i >= 0) {
            boolean asciiA = w.charAt(0) < 128;
            boolean asciiZ = w.charAt(w.length() - 1) < 128;
            boolean a = !asciiA || i == 0 || !Character.isLetterOrDigit(low.charAt(i - 1));
            int e = i + w.length();
            boolean z = !asciiZ || e >= low.length() || !Character.isLetterOrDigit(low.charAt(e));
            if (a && z) return true;
            i = low.indexOf(w, i + 1);
        }
        return false;
    }

    static void rankSongs(String query, List<Widgets.Item> list) {
        rankSongs(query, list, null, null);
    }

    static void rankSongs(String query, List<Widgets.Item> list, Widgets.Item topResult) {
        rankSongs(query, list, topResult, null);
    }

    /**
     * Popularity-, studio-authenticity-, and scene-coherence-aware song reranker:
     * <ul>
     *   <li>Preserves each track's best upstream YouTube Music shelf rank ({@code sourceRank}).</li>
     *   <li>Pins YouTube Music's official non-video Top Result song ({@code topResult}) to #1 (when scene-compatible).</li>
     *   <li>Rewards genuine studio catalog tracks linked to an official album ({@code albumUri}) and high play counts.</li>
     *   <li>Rewards canonical global popularity consensus ({@code canonicalHints}).</li>
     *   <li>Classical queries ({@code classicalQ}): never penalizes "piano"/"orchestra"/"피아노", boosts genuine classical
     *       recordings (-70), and strongly demotes non-classical pop/vocal/K-pop clutter (+160).</li>
     *   <li>Western queries ({@code westernQ}): strongly demotes both Hangul tracks (+140) and English-titled K-pop
     *       artists (+130) so Korean songs never jump into Western search results.</li>
     * </ul>
     */
    static void rankSongs(String query, List<Widgets.Item> list, Widgets.Item topResult, List<RadioDigging.CanonicalHint> canonicalHints) {
        if (query == null || list == null || list.size() < 2) return;
        final String q = query.toLowerCase(Locale.ROOT);
        final String nq = normName(query);
        final boolean classicalQ = RadioDigging.isClassicalQuery(query);
        final String latinCls = classicalQ && RadioDigging.hasHangul(query) ? RadioDigging.classicalLatinQuery(query) : "";
        final String nLatinCls = normName(latinCls);
        final boolean westernQ = !classicalQ && RadioDigging.isWesternQuery(query);
        final boolean topSceneOk = topResult != null && topResult.track != null && !topResult.videoCard && topResult.id != null
                && (!classicalQ || RadioDigging.isClassicalTrack(topResult.track, null))
                && (!westernQ || (!RadioDigging.hasHangul(topResult.track.name) && !RadioDigging.isKoreanArtist(topResult.track.artist, null)));
        final String topTrackId = topSceneOk ? topResult.id : "";
        final List<String> qTokens = new ArrayList<>();
        for (String tok : (q + " " + latinCls.toLowerCase(Locale.ROOT)).split("\\s+")) {
            String nt = normName(tok);
            if (nt.length() >= 2) qTokens.add(nt);
        }

        java.util.Map<Widgets.Item, Integer> score = new java.util.IdentityHashMap<>();
        for (int idx = 0; idx < list.size(); idx++) {
            Widgets.Item it = list.get(idx);
            String title = it.track != null && it.track.name != null ? it.track.name : (it.title == null ? "" : it.title);
            String artist = it.track != null && it.track.artist != null ? it.track.artist : (it.subtitle == null ? "" : it.subtitle);
            String low = (title + " " + artist).toLowerCase(Locale.ROOT);
            int basePos = it.sourceRank >= 0 ? Math.min(idx, it.sourceRank) : idx;
            int sc = Math.min(basePos, 12) * 10 + Math.max(0, basePos - 12) * 4;
            if (!topTrackId.isEmpty() && topTrackId.equals(it.id)) sc -= 200;

            boolean clutter = false;
            if (classicalQ) {
                clutter = RadioDigging.hasClutterWord(low, true) && !RadioDigging.hasClutterWord(q, true);
            } else {
                for (String w : VARIANT_WORDS) {
                    if (hasWord(low, w) && !hasWord(q, w)) { clutter = true; break; }
                }
            }
            if (clutter) sc += 150;

            // Classical coherence: boost real classical repertoire, hard-demote non-classical pop/vocal songs
            if (classicalQ) {
                boolean isCls = it.track != null
                        ? RadioDigging.isClassicalTrack(it.track, null)
                        : RadioDigging.isClassicalText(title + " " + artist, null);
                if (isCls && !clutter) sc -= 70;
                else if (!isCls) sc += 160;
            }

            // Official studio catalog authenticity (albumUri MPREb... separates official ATV studio releases from fan uploads)
            boolean hasAlbum = it.track != null && it.track.albumUri != null && !it.track.albumUri.isEmpty();
            boolean hasArtistLink = it.track != null && it.track.artistUri != null && !it.track.artistUri.isEmpty();
            if (!clutter) {
                if (hasAlbum) sc -= 26;
                if (hasArtistLink) sc -= 8;
            }
            if (it.videoCard) sc += 50;

            // Log-scale play/view popularity signal from YouTube Music's own counter
            if (it.playCount >= 0 && !clutter) {
                if (it.playCount >= 100_000_000L) sc -= 42;
                else if (it.playCount >= 10_000_000L) sc -= 32;
                else if (it.playCount >= 1_000_000L) sc -= 22;
                else if (it.playCount >= 100_000L) sc -= 12;
                else if (it.playCount < 5_000L) sc += 18;
            }

            String cleanT = title.replaceAll("\\([^)]*\\)|\\[[^]]*]", "").trim();
            String nt = normName(cleanT);
            boolean exactTitle = !nt.isEmpty() && (nt.equals(nq) || (!nLatinCls.isEmpty() && nt.equals(nLatinCls)));
            boolean strongTitle = !nt.isEmpty() && (exactTitle || nq.contains(nt) || nt.contains(nq)
                    || (!nLatinCls.isEmpty() && (nLatinCls.contains(nt) || nt.contains(nLatinCls))));
            boolean artistHit = false;
            for (String part : splitArtists(artist)) {
                String np = normName(part);
                if (np.length() < 2) continue;
                if (nq.contains(np) || np.equals(nq)) { artistHit = true; break; }
                for (String qt : qTokens) {
                    if (qt.length() >= 3 && (np.equals(qt) || np.startsWith(qt))) { artistHit = true; break; }
                }
                if (artistHit) break;
            }
            if (!clutter) {
                if (exactTitle) sc -= 24;
                else if (strongTitle) sc -= 12;
                if (artistHit && strongTitle) sc -= 28;
                else if (artistHit) sc -= 14;
            }

            // Canonical global catalog consensus boost (e.g. Deezer top studio track match)
            if (!clutter && canonicalHints != null && !canonicalHints.isEmpty() && !nt.isEmpty()) {
                for (int hi = 0; hi < canonicalHints.size(); hi++) {
                    RadioDigging.CanonicalHint h = canonicalHints.get(hi);
                    boolean tMatch = !h.normTitle.isEmpty() && (nt.equals(h.normTitle) || nt.contains(h.normTitle) || h.normTitle.contains(nt));
                    if (!tMatch) continue;
                    boolean aMatch = false;
                    for (String part : splitArtists(artist)) {
                        String np = normName(part);
                        if (!np.isEmpty() && (np.equals(h.normArtist) || np.contains(h.normArtist) || h.normArtist.contains(np))) {
                            aMatch = true; break;
                        }
                    }
                    if (aMatch) {
                        sc -= (hi == 0 ? 70 : (hi <= 2 ? 42 : 24));
                        break;
                    }
                }
            }

            // On a Western/Latin query, hard-demote Hangul tracks AND English-titled K-pop artists so KR songs never hijack results
            if (westernQ) {
                if (RadioDigging.hasHangul(title) || RadioDigging.hasHangul(artist)) sc += 140;
                else if (RadioDigging.isKoreanArtist(artist, null)) sc += 130;
            }
            score.put(it, sc);
        }
        java.util.List<Widgets.Item> sorted = new ArrayList<>(list);
        sorted.sort((a, c) -> Integer.compare(score.get(a), score.get(c)));
        list.clear();
        list.addAll(sorted);
    }

    /**
     * Removes obvious off-scene Korean/vocal pollution from search results once enough clean matches exist:
     * <ul>
     *   <li>Classical queries: drops non-classical songs (e.g. Korean pop/ballads mixed into "그노시엔느") when &gt;= 3 classical tracks exist.</li>
     *   <li>Western/Latin queries: drops Hangul tracks and English-titled K-pop tracks when &gt;= 4 clean Western tracks exist.</li>
     * </ul>
     */
    static void pruneScenePollution(String query, List<Widgets.Item> list) {
        if (query == null || list == null || list.size() < 4) return;
        boolean classicalQ = RadioDigging.isClassicalQuery(query);
        boolean westernQ = !classicalQ && RadioDigging.isWesternQuery(query);
        if (!classicalQ && !westernQ) return;
        List<Widgets.Item> clean = new ArrayList<>();
        for (Widgets.Item it : list) {
            if (it.track == null) continue;
            if (classicalQ) {
                if (RadioDigging.isClassicalTrack(it.track, null)) clean.add(it);
            } else {
                boolean isKr = RadioDigging.hasHangul(it.track.name) || RadioDigging.hasHangul(it.track.artist)
                        || RadioDigging.isKoreanArtist(it.track.artist, null);
                if (!isKr) clean.add(it);
            }
        }
        int minClean = classicalQ ? 3 : 4;
        if (clean.size() >= minClean) {
            list.clear();
            list.addAll(clean);
        }
    }

    /** Collapses duplicate recordings of the exact same (cleanTitle + primaryArtist) while keeping the best-ranked version. */
    static void dedupSearchTracks(List<Widgets.Item> list) {
        if (list == null || list.size() < 2) return;
        java.util.Set<String> seen = new java.util.HashSet<>();
        List<Widgets.Item> out = new ArrayList<>(list.size());
        for (Widgets.Item it : list) {
            if (it.track == null) { out.add(it); continue; }
            String ct = cleanNormTitle(it.track.name);
            List<String> ps = splitArtists(it.track.artist);
            String pa = ps.isEmpty() ? normName(it.track.artist) : normName(ps.get(0));
            String key = ct + "|" + pa;
            if (!ct.isEmpty() && !pa.isEmpty() && !seen.add(key)) continue;
            out.add(it);
        }
        list.clear();
        list.addAll(out);
    }

    /**
     * Songs by the featured artist go ahead of unrelated uploads ONLY when the query itself is an ARTIST search
     * (Top Result is an artist card, OR the top artist's exact name equals {@code query} and the top track isn't an
     * exact song-title hit by another artist). Never hijacks song-title searches like "Hello" or "Creep"!
     */
    static void preferFeaturedArtists(SearchBundle b, String query) {
        if (b == null || b.tracks.size() < 2) return;
        String nq = normName(query == null ? "" : query);
        if (nq.isEmpty()) return;
        java.util.Set<String> names = new java.util.HashSet<>();
        boolean artistQuery = (b.topResult != null && "ytm_artist".equals(b.topResult.type));
        if (artistQuery) {
            names.add(normName(b.topResult.title));
        } else if (!b.artists.isEmpty()) {
            // Only treat as artist query if the #1 artist matches the query AND #1 track is NOT a higher-priority song title match
            String na0 = normName(b.artists.get(0).title);
            boolean topTrackMatchesTitle = !b.tracks.isEmpty() && b.tracks.get(0).track != null
                    && cleanNormTitle(b.tracks.get(0).track.name).equals(nq)
                    && !normName(b.tracks.get(0).track.artist).contains(na0);
            if (!na0.isEmpty() && na0.equals(nq) && !topTrackMatchesTitle) {
                names.add(na0);
                artistQuery = true;
            }
        }
        if (!artistQuery) return;
        names.remove("");
        if (names.isEmpty()) return;
        List<Widgets.Item> featured = new ArrayList<>(), rest = new ArrayList<>();
        String qLow = query.toLowerCase(Locale.ROOT);
        boolean classicalQ = RadioDigging.isClassicalQuery(query);
        for (Widgets.Item it : b.tracks) {
            boolean hit = false;
            String artist = it.track != null && it.track.artist != null ? it.track.artist : it.subtitle;
            String title = it.track != null && it.track.name != null ? it.track.name : it.title;
            boolean clutter = false;
            String low = ((title == null ? "" : title) + " " + (artist == null ? "" : artist)).toLowerCase(Locale.ROOT);
            if (classicalQ) clutter = RadioDigging.hasClutterWord(low, true) && !RadioDigging.hasClutterWord(qLow, true);
            else for (String w : VARIANT_WORDS) if (hasWord(low, w) && !hasWord(qLow, w)) { clutter = true; break; }
            if (!clutter) {
                for (String part : splitArtists(artist)) if (names.contains(normName(part))) { hit = true; break; }
            }
            (hit ? featured : rest).add(it);
        }
        if (featured.isEmpty()) return;
        b.tracks.clear();
        b.tracks.addAll(featured);
        b.tracks.addAll(rest);
    }

    /** "A, B & C", "A 및 B", "A feat. B" → the names; a "Name(현지 이름)" credit also yields both spellings. */
    static List<String> splitArtists(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        for (String p : s.split("(?i),|&|·|•|/|\\bfeat\\.?|\\bft\\.?|\\bwith\\b|\\band\\b| 및 |그리고|、")) {
            String t = p.trim();
            if (t.isEmpty()) continue;
            out.add(t);
            int i = t.indexOf('(');
            if (i > 0 && t.endsWith(")")) { out.add(t.substring(0, i).trim()); out.add(t.substring(i + 1, t.length() - 1).trim()); }
        }
        return out;
    }

    /** YouTube Music official InnerTube search filter for Songs (ATV audio tracks). */
    static final String SEARCH_PARAMS_SONGS = "EgWKAQIIAWoMEAMQBBAJEAoQBRAV";

    /**
     * Full YouTube Music search with proper YTM ranking:
     * 1) Runs unfiltered search (capturing Top Result musicCardShelfRenderer + Songs / Videos / Artists / Albums / Playlists shelves)
     * 2) Runs dedicated Songs-filtered search in parallel so official songs populate first instead of random YouTube videos
     * 3) Separates Music Videos from official Songs and excludes podcasts/episodes/profiles.
     */
    static void searchAll(String query, Consumer<SearchBundle> cb) {
        if (query == null || query.trim().isEmpty()) {
            Spotify.MAIN.post(() -> cb.accept(new SearchBundle()));
            return;
        }
        final String cleanQ = query.trim();
        if (testFixtures != null) {
            SearchBundle b = new SearchBundle();
            List<Widgets.Item> list = testFixtures.apply("search:" + cleanQ);
            if (list != null) {
                for (Widgets.Item it : list) classifyIntoBundle(it, b, false);
            }
            Spotify.MAIN.post(() -> cb.accept(b));
            return;
        }
        IO.execute(() -> {
            SearchBundle b = searchAllSync(cleanQ, null);
            Spotify.MAIN.post(() -> cb.accept(b));
        });
    }

    /** Blocking search (call off the UI thread). {@code gl}: market override, null for the device's own. */
    static SearchBundle searchAllSync(String cleanQ, String gl) {
        SearchBundle b = new SearchBundle();
        boolean useAuth = signedIn(app);
        final boolean classicalQ = gl == null && RadioDigging.isClassicalQuery(cleanQ);
        final String latinClassical = classicalQ && RadioDigging.hasHangul(cleanQ) ? RadioDigging.classicalLatinQuery(cleanQ) : "";
        final boolean westernQ = gl == null && !classicalQ && RadioDigging.isWesternQuery(cleanQ);
        final boolean useGlobalMarket = westernQ || classicalQ;
        final String songsGl = useGlobalMarket ? "US" : gl;
        final String songsHl = useGlobalMarket ? "en" : null;
        final String songsQuery = !latinClassical.isEmpty() ? latinClassical : cleanQ;
        java.util.concurrent.Future<JSONObject> fAll = IO.submit(() -> {
            try {
                JSONObject req = new JSONObject().put("context", webRemixContext(songsGl, songsHl)).put("query", cleanQ);
                JSONObject r = postJson(API_BASE + "search?prettyPrint=false", req, null, useAuth);
                if (r == null && useAuth) r = postJson(API_BASE + "search?prettyPrint=false", req, null, false);
                return r;
            } catch (Exception e) { return null; }
        });
        if (gl == null && app != null) MainActivity.prefs(app).edit().putString("diag_last_query", cleanQ).apply();
        java.util.concurrent.Future<List<Widgets.Item>> fMine = IO.submit(() -> {
            try { return gl == null ? personalSongs() : new ArrayList<Widgets.Item>(); } catch (Exception e) { return new ArrayList<Widgets.Item>(); }
        });
        java.util.concurrent.Future<JSONObject> fSongs = IO.submit(() -> {
            try {
                JSONObject req = new JSONObject()
                        .put("context", webRemixContext(songsGl, songsHl))
                        .put("query", songsQuery)
                        .put("params", SEARCH_PARAMS_SONGS);
                // Always send auth when signed in (unauthenticated YTM hides the entire ATV Songs catalog on Korea IPs!)
                JSONObject r = postJson(API_BASE + "search?prettyPrint=false", req, null, useAuth);
                if (r == null && useAuth) r = postJson(API_BASE + "search?prettyPrint=false", req, null, false);
                return r;
            } catch (Exception e) { return null; }
        });
        java.util.concurrent.Future<List<RadioDigging.CanonicalHint>> fCanonical = IO.submit(() ->
                gl == null ? RadioDigging.fetchCanonicalHintsSync(cleanQ) : Collections.<RadioDigging.CanonicalHint>emptyList());
        java.util.concurrent.Future<List<Widgets.Item>> fChannels = IO.submit(() -> gl == null ? searchChannelsSync(cleanQ, 12) : new ArrayList<Widgets.Item>());
        JSONObject allRes = null, songsRes = null;
        try { allRes = fAll.get(12, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) {}
        try { songsRes = fSongs.get(12, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) {}

        // 1) Parse Songs-filtered response first (YouTube Music's own ATV audio catalog ranking)
        if (songsRes != null) {
            parseSearchResponse(songsRes, b, true);
            b.songsCont = findContinuationToken(songsRes);
        }
        // If US-gl Songs query yielded 0 songs, retry with device default market
        if (b.tracks.isEmpty() && useGlobalMarket && useAuth) {
            try {
                JSONObject retryReq = new JSONObject()
                        .put("context", webRemixContext(gl, null))
                        .put("query", cleanQ)
                        .put("params", SEARCH_PARAMS_SONGS);
                JSONObject retryRes = postJson(API_BASE + "search?prettyPrint=false", retryReq, null, true);
                if (retryRes != null) {
                    parseSearchResponse(retryRes, b, true);
                    if (b.songsCont.isEmpty()) b.songsCont = findContinuationToken(retryRes);
                }
            } catch (Exception ignored) {}
        }
        // 2) Parse full search response (Top Result card, Artists, Albums, Videos, Playlists, and any extra songs)
        if (allRes != null) {
            String geo = YtmVpn.extractGeoBlockReason(allRes);
            if (!geo.isEmpty()) { b.geoBlocked = true; b.geoReason = geo; }
            parseSearchResponse(allRes, b, false);
        }

        List<RadioDigging.CanonicalHint> hints = Collections.emptyList();
        try { hints = fCanonical.get(1, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) {}

        // 3) Surgical rescue: if canonical #1 hit (high popularity) wasn't returned in b.tracks at all, fetch it directly!
        if (!hints.isEmpty() && hints.get(0).rank >= (classicalQ ? 200_000 : 450_000)) {
            RadioDigging.CanonicalHint topH = hints.get(0);
            boolean foundTop = false;
            for (Widgets.Item it : b.tracks) {
                if (it.track == null) continue;
                String ct = cleanNormTitle(it.track.name);
                if (ct.equals(topH.normTitle) && normName(it.track.artist).contains(topH.normArtist)) {
                    foundTop = true; break;
                }
            }
            if (!foundTop) {
                try {
                    String targeted = (topH.title + " " + topH.artist).trim();
                    JSONObject req = new JSONObject()
                            .put("context", webRemixContext(songsGl, songsHl))
                            .put("query", targeted)
                            .put("params", SEARCH_PARAMS_SONGS);
                    JSONObject rescue = postJson(API_BASE + "search?prettyPrint=false", req, null, useAuth);
                    if (rescue != null) parseSearchResponse(rescue, b, true);
                } catch (Exception ignored) {}
            }
        }

        rankSongs(cleanQ, b.tracks, b.topResult, hints);
        pruneScenePollution(cleanQ, b.tracks);
        dedupSearchTracks(b.tracks);
        preferFeaturedArtists(b, cleanQ);
        // Drop off-scene Top Result card (e.g. Korean song or compilation hijacking a Classical or Western search)
        if (b.topResult != null && b.topResult.track != null && !b.tracks.isEmpty()) {
            boolean badClassicalTop = classicalQ && !RadioDigging.isClassicalTrack(b.topResult.track, null);
            boolean badWesternTop = westernQ && (RadioDigging.hasHangul(b.topResult.track.name)
                    || RadioDigging.hasHangul(b.topResult.track.artist)
                    || RadioDigging.isKoreanArtist(b.topResult.track.artist, null));
            if (badClassicalTop || badWesternTop) {
                b.topResult = b.tracks.get(0);
            }
        }
        // Pin official non-video Top Result song right at index 0 of tracks if present
        if (b.topResult != null && b.topResult.track != null && !b.topResult.videoCard && b.topResult.id != null) {
            for (int i = 1; i < b.tracks.size(); i++) {
                if (b.topResult.id.equals(b.tracks.get(i).id)) {
                    Widgets.Item hit = b.tracks.remove(i);
                    b.tracks.add(0, hit);
                    break;
                }
            }
        }
        // Personal library matches: exact title matches only, placed behind official #1 hit
        try {
            List<Widgets.Item> mine = personalMatches(cleanQ, fMine.get(6, java.util.concurrent.TimeUnit.SECONDS), 2);
            int insertAt = !b.tracks.isEmpty() ? 1 : 0;
            for (int i = mine.size() - 1; i >= 0; i--) {
                Widgets.Item it = mine.get(i);
                if (b.topResult != null && it.id != null && it.id.equals(b.topResult.id)) continue;
                if (!b.tracks.isEmpty() && it.id != null && it.id.equals(b.tracks.get(0).id)) continue;
                b.tracks.removeIf(t -> it.id != null && it.id.equals(t.id));
                b.videos.removeIf(t -> it.id != null && it.id.equals(t.id));
                b.tracks.add(Math.min(insertAt, b.tracks.size()), it);
            }
        } catch (Exception ignored) {}
        try {
            for (Widgets.Item ch : fChannels.get(8, java.util.concurrent.TimeUnit.SECONDS)) {
                if (containsId(b.artists, ch.id) || (b.topResult != null && ch.id.equals(normalizeArtistBrowseId(b.topResult.id)))) continue;
                b.channels.add(ch);
            }
        } catch (Exception ignored) {}
        if (b.tracks.isEmpty() && !b.videos.isEmpty()) {
            b.tracks.addAll(b.videos);
            b.videos.clear();
        }
        if (b.isEmpty() && !b.geoBlocked && YtmVpn.isKoreaIpRestriction(app, "")) {
            b.geoBlocked = true;
        }
        return b;
    }

    // ---------------------------------------------------------------- YouTube channels
    /** YouTube's own web client: YouTube Music's search has no channel filter and barely indexes small channels. */
    static final String WEB_CLIENT_VERSION = "2.20261124.01.00";
    /** YouTube search filter "Type: Channel". */
    static final String SEARCH_PARAMS_CHANNELS = "EgIQAg%3D%3D";

    private static JSONObject webContext() throws Exception {
        String hl = Locale.getDefault().getLanguage();
        String gl = app == null ? "KR" : YtmVpn.effectiveGl(app);
        return new JSONObject().put("client", new JSONObject()
                .put("clientName", "WEB")
                .put("clientVersion", WEB_CLIENT_VERSION)
                .put("hl", hl == null || hl.isEmpty() ? "ko" : hl)
                .put("gl", gl == null || gl.isEmpty() ? "KR" : gl));
    }

    /** Channels matching {@code query}, best match first (blocking; worker thread). Opened as channel pages. */
    static List<Widgets.Item> searchChannelsSync(String query, int max) {
        List<Widgets.Item> out = new ArrayList<>();
        if (query == null || query.trim().isEmpty() || testFixtures != null) return out;
        try {
            JSONObject req = new JSONObject().put("context", webContext()).put("query", query.trim()).put("params", SEARCH_PARAMS_CHANNELS);
            JSONObject res = postJson(API_BASE + "search?prettyPrint=false", req, null, false);
            if (res != null) parseChannelSearch(res, out, max);
        } catch (Exception ignored) {}
        // a channel named exactly like the query goes first, whatever YouTube's ranking
        String q = normName(query);
        List<Widgets.Item> exact = new ArrayList<>();
        for (Widgets.Item it : out) if (!q.isEmpty() && q.equals(normName(it.title))) exact.add(it);
        out.removeAll(exact);
        out.addAll(0, exact);
        return out;
    }

    /** channelRenderer rows of a YouTube (web client) search response. */
    static void parseChannelSearch(JSONObject res, List<Widgets.Item> out, int max) {
        List<JSONObject> rows = new ArrayList<>();
        collectByKey(res, "channelRenderer", rows);
        for (JSONObject r : rows) {
            if (out.size() >= max) break;
            String id = r.optString("channelId", "");
            String title = extractText(r.optJSONObject("title"));
            if (!id.startsWith("UC") || title.isEmpty() || containsId(out, id)) continue;
            // subscriberCountText holds the @handle, videoCountText the subscriber count (YouTube's own labels)
            String handle = extractText(r.optJSONObject("subscriberCountText"));
            String subs = extractText(r.optJSONObject("videoCountText"));
            StringBuilder sub = new StringBuilder();
            for (String x : new String[]{handle, subs}) {
                if (x == null || x.isEmpty()) continue;
                if (sub.length() > 0) sub.append(" · ");
                sub.append(x);
            }
            String img = "";
            JSONObject th = r.optJSONObject("thumbnail");
            JSONArray ts = th == null ? null : th.optJSONArray("thumbnails");
            if (ts != null && ts.length() > 0) img = ts.optJSONObject(ts.length() - 1).optString("url", "");
            if (img.startsWith("//")) img = "https:" + img;
            img = img.replaceAll("=s\\d+-", "=s544-");
            Widgets.Item it = new Widgets.Item();
            it.type = "ytm_artist";
            it.id = id;
            it.uri = "ytm:browse:" + id;
            it.title = title;
            it.subtitle = sub.toString();
            it.image = img;
            out.add(it);
        }
    }

    /**
     * A channel's own uploads, newest first (its "UU…" uploads list played as a queue, which YouTube Music serves
     * for any channel; the page's "Videos" shelf only shows 10). Rows by other channels are dropped. Worker thread.
     */
    static List<Widgets.Item> fetchChannelUploadsSync(String channelId, int limit) {
        List<Widgets.Item> out = new ArrayList<>();
        String cid = normalizeArtistBrowseId(channelId);
        if (!cid.startsWith("UC") || cid.length() < 10 || testFixtures != null) return out;
        String uploads = "UU" + cid.substring(2);
        String cont = "";
        try {
            for (int page = 0; page < 12 && out.size() < limit; page++) {
                JSONObject req = new JSONObject().put("context", webRemixContext()).put("playlistId", uploads)
                        .put("enablePersistentPlaylistPanel", true).put("isAudioOnly", true);
                if (!cont.isEmpty()) req.put("continuation", cont);
                JSONObject res = postJsonPreferAuth(API_BASE + "next?prettyPrint=false", req);
                if (res == null) break;
                int before = out.size();
                addChannelRows(res, cid, out, limit);
                String next = radioContinuation(res);
                if (next.isEmpty() || next.equals(cont) || out.size() == before) break;
                cont = next;
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Queue rows of {@code res} uploaded by {@code channelId} (rows naming another channel are left out). */
    static void addChannelRows(JSONObject res, String channelId, List<Widgets.Item> out, int limit) {
        List<Player.Track> got = new ArrayList<>();
        parseRadio(res, got, null, false);
        for (Player.Track t : got) {
            if (out.size() >= limit) break;
            if (t.artistUri != null && t.artistUri.startsWith("ytm:browse:UC") && !t.artistUri.endsWith(channelId)) continue;
            if (t.artistUri == null || t.artistUri.isEmpty()) t.artistUri = "ytm:browse:" + channelId;
            if (containsId(out, t.id)) continue;
            Widgets.Item it = new Widgets.Item();
            it.type = "ytm_track";
            it.id = t.id;
            it.uri = t.uri;
            it.title = t.name;
            it.subtitle = t.artist;
            it.image = t.art;
            it.track = t;
            out.add(it);
        }
    }

    // ---------------------------------------------------------------- Artist search
    /** The artist a search is about: the top result when it is an artist, or an artist named exactly like the query. */
    static Widgets.Item searchedArtist(SearchBundle b, String query) {
        if (b == null) return null;
        if (b.topResult != null && "ytm_artist".equals(b.topResult.type)) return b.topResult;
        String q = normName(query);
        for (Widgets.Item a : b.artists) if ("ytm_artist".equals(a.type) && !q.isEmpty() && q.equals(normName(a.title))) return a;
        return null;
    }

    /** Lower-case letters and digits only, so "Britney Spears", "britney  spears" and "BRITNEY-SPEARS" compare equal. */
    static String normName(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        String l = s.toLowerCase(Locale.ROOT);
        for (int i = 0; i < l.length(); i++) { char ch = l.charAt(i); if (Character.isLetterOrDigit(ch)) sb.append(ch); }
        return sb.toString();
    }

    /** Whether a song row is by this artist (as main or credited artist), by channel id or by name. */
    static boolean isByArtist(Widgets.Item it, String artistId, String artistName) {
        if (it == null) return false;
        Player.Track t = it.track;
        String id = normalizeArtistBrowseId(artistId == null ? "" : artistId);
        if (t != null && t.artistUri != null && !id.isEmpty() && t.artistUri.endsWith(id)) return true;
        String want = normName(artistName);
        if (want.isEmpty()) return false;
        String names = t != null && t.artist != null && !t.artist.isEmpty() ? t.artist : cleanSubtitleArtist(it.subtitle);
        if (names == null) return false;
        for (String part : names.split("(?i),|&|·|•|/|\\bfeat\\.?|\\bft\\.?|\\bwith\\b|\\band\\b|\\bx\\b|그리고")) {
            if (want.equals(normName(part))) return true;
        }
        return want.equals(normName(names));
    }

    /**
     * The artist page's own "Songs" list (signed-in pages carry it; it links to a playlist of all their songs).
     * Calls back on the main thread with the songs found (possibly empty).
     */
    static void fetchArtistSongs(String artistId, String artistName, Consumer<List<Widgets.Item>> cb) {
        final String bid = normalizeArtistBrowseId(artistId == null ? "" : artistId);
        if (bid.isEmpty() || testFixtures != null) { Spotify.MAIN.post(() -> cb.accept(new ArrayList<>())); return; }
        IO.execute(() -> {
            List<Widgets.Item> out = new ArrayList<>();
            try {
                JSONObject req = new JSONObject().put("context", webRemixContext()).put("browseId", bid);
                JSONObject res = postJsonPreferAuth(API_BASE + "browse?prettyPrint=false", req);
                List<JSONObject> shelves = new ArrayList<>();
                if (res != null) collectByKey(res, "musicShelfRenderer", shelves);
                String allSongs = "";
                for (JSONObject sh : shelves) {
                    List<Widgets.Item> items = new ArrayList<>();
                    extractAnyItemsRecursive(sh.opt("contents"), items, 30);
                    for (Widgets.Item it : items) if (it.track != null && !containsId(out, it.id)) out.add(it);
                    if (allSongs.isEmpty()) {
                        String[] f = firstBrowse(sh.optJSONObject("bottomEndpoint"));
                        if (f == null) f = firstBrowse(sh.optJSONObject("title"));
                        if (f != null && f[0].startsWith("VL")) allSongs = f[0];
                    }
                }
                if (!allSongs.isEmpty()) {
                    // the whole list, page after page (100 per page), not just its first page
                    for (Widgets.Item it : fetchPlaylistAllSync(allSongs, 600)) if (!containsId(out, it.id)) out.add(it);
                }
            } catch (Exception ignored) {}
            // keep only their songs: the page can carry other people's tracks (e.g. "Fans might also like")
            List<Widgets.Item> mine = new ArrayList<>();
            for (Widgets.Item it : out) if (isByArtist(it, bid, artistName)) mine.add(it);
            Spotify.MAIN.post(() -> cb.accept(mine));
        });
    }

    // ---------------------------------------------------------------- Explore genres
    /** Button labels on YouTube Music's "Moods & genres" page that belong to each Explore genre chip. */
    private static String[] genreNames(String key) {
        switch (key) {
            case "k-pop": return new String[]{"k-pop", "케이팝", "k팝"};
            case "pop": return new String[]{"pop", "팝", "ポップ"};
            case "hip hop": return new String[]{"hip-hop", "hip hop", "힙합", "ヒップホップ"};
            case "r&b": return new String[]{"r&b", "알앤비"};
            case "j-pop": return new String[]{"j-pop", "j팝", "제이팝"};
            case "rock": return new String[]{"rock", "록", "락", "ロック"};
            case "indie": return new String[]{"indie", "인디", "インディー"};
            case "jazz": return new String[]{"jazz", "재즈", "ジャズ"};
            case "classical": return new String[]{"classical", "클래식", "クラシック"};
            case "ballad": return new String[]{"k-ballad", "ballad", "발라드"};
            case "electronic": return new String[]{"dance & electronic", "electronic", "일렉트로닉", "edm", "エレクトロ"};
            default: return new String[]{key};
        }
    }

    /** Market whose catalogue ranking fits the genre, so "Pop" isn't flooded with K-pop on a Korean account. */
    private static String genreMarket(String key) {
        switch (key) {
            case "k-pop": case "ballad": return null;   // the device's own (Korea)
            case "j-pop": return "JP";
            default: return "US";
        }
    }

    private static boolean hasHangul(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) { char ch = s.charAt(i); if (ch >= 0xAC00 && ch <= 0xD7A3) return true; }
        return false;
    }

    private static String norm(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT).replace(" ", "").trim(); }

    /** Finds the Moods & genres button for {@code key}: {browseId, params}, or null. */
    private static String[] findGenreButton(JSONObject res, String key) {
        List<JSONObject> btns = new ArrayList<>();
        collectByKey(res, "musicNavigationButtonRenderer", btns);
        String[] names = genreNames(key);
        // exact label first, then "contains" ("R&B 및 소울", "댄스 및 일렉트로닉"), never letting "pop" pick K-pop / J-pop
        for (int pass = 0; pass < 2; pass++) {
            for (JSONObject b : btns) {
                String label = norm(extractText(b.optJSONObject("buttonText")));
                if (label.isEmpty()) continue;
                if ("pop".equals(key) && (label.startsWith("k") || label.startsWith("j") || label.contains("케이") || label.contains("제이")
                        || label.contains("k-") || label.contains("j-") || label.contains("k팝") || label.contains("j팝"))) continue;
                for (String n : names) {
                    String nn = norm(n);
                    boolean hit = pass == 0 ? label.equals(nn) : label.contains(nn);
                    if (!hit) continue;
                    String[] be = firstBrowse(b.opt("clickCommand"));
                    if (be != null) return be;
                }
            }
        }
        return null;
    }

    /**
     * Explore genre chip: YouTube Music's own genre page from "Moods & genres" (official playlists for that
     * genre, plus the songs of its first playlist). Falls back to searching the genre in its home market.
     */
    static void fetchGenre(String key, Consumer<SearchBundle> cb) {
        IO.execute(() -> {
            SearchBundle b = new SearchBundle();
            try {
                // the genre's own market: Korea's "Pop" page is half K-pop, the US one is pop
                final String market = genreMarket(key);
                JSONObject req = new JSONObject().put("context", webRemixContext(market)).put("browseId", "FEmusic_moods_and_genres");
                JSONObject res = postJsonPreferAuth(API_BASE + "browse?prettyPrint=false", req);
                String[] btn = res == null ? null : findGenreButton(res, key);
                if (btn != null) {
                    JSONObject creq = new JSONObject().put("context", webRemixContext(market)).put("browseId", btn[0]);
                    if (!btn[1].isEmpty()) creq.put("params", btn[1]);
                    JSONObject cres = postJsonPreferAuth(API_BASE + "browse?prettyPrint=false", creq);
                    if (cres != null) {
                        for (List<Widgets.Item> shelf : shelvesOf(cres).values())
                            for (Widgets.Item it : shelf) classifyIntoBundle(it, b, false);
                    }
                    // songs: from the genre's first official playlists
                    for (int i = 0; i < b.playlists.size() && b.tracks.size() < 30 && i < 3; i++) {
                        Widgets.Item pl = b.playlists.get(i);
                        String bid = pl.uri != null && pl.uri.startsWith("ytm:browse:") ? pl.uri.substring(11) : pl.id;
                        for (Widgets.Item t : fetchBrowseListSync(bid, 30))
                            if (t.track != null && !containsId(b.tracks, t.id) && b.tracks.size() < 30) b.tracks.add(t);
                    }
                }
            } catch (Exception ignored) {}
            if (b.tracks.isEmpty() && b.playlists.isEmpty()) {
                // fallback: search in the genre's home market
                SearchBundle sb = searchAllSync(key + " music", genreMarket(key));
                b = sb;
            }
            if (genreMarket(key) != null) {
                // not a Korean genre: drop Korean songs / albums that still slip in
                b.tracks.removeIf(t -> hasHangul(t.title) || hasHangul(t.subtitle) || (t.track != null && hasHangul(t.track.artist)));
                b.albums.removeIf(a -> hasHangul(a.title) || hasHangul(a.subtitle));
            }
            final SearchBundle out = b;
            Spotify.MAIN.post(() -> cb.accept(out));
        });
    }

    /** Shelf-aware YouTube Music search parser (handles Top Result card + Songs / Videos / Artists / Albums / Playlists). */
    static void parseSearchResponse(JSONObject res, SearchBundle b, boolean songsOnly) {
        if (res == null || b == null) return;
        if (!songsOnly) {
            // 1) Parse Top Result card (musicCardShelfRenderer)
            List<JSONObject> cards = new ArrayList<>();
            collectByKey(res, "musicCardShelfRenderer", cards);
            for (JSONObject card : cards) {
                Widgets.Item top = parseTopResultCard(card);
                if (top != null) {
                    boolean asVid = top.track != null && top.videoCard;
                    // Never pin a random YouTube video/choreography card as the official Top Result song!
                    if (b.topResult == null && !asVid) b.topResult = top;
                    if (!asVid) top.sourceRank = 0;
                    classifyIntoBundle(top, b, asVid);
                }
                // Top result often embeds 2-3 rows inside card.contents: songs, but also music videos / fan uploads
                JSONArray sub = card.optJSONArray("contents");
                if (sub != null) classifyLabelledRows(sub, b, 6);
            }
        }

        // 2) Walk each musicShelfRenderer using its actual section title AND row labels so Songs never get dumped into Videos!
        List<JSONObject> shelves = new ArrayList<>();
        collectByKey(res, "musicShelfRenderer", shelves);
        if (!shelves.isEmpty()) {
            for (JSONObject shelf : shelves) {
                String stitle = extractText(shelf.optJSONObject("title")).toLowerCase(Locale.ROOT).trim();
                if (!songsOnly && isNonMusicShelf(stitle)) continue;
                boolean isTopShelf = !songsOnly && isTopResultShelfTitle(stitle);
                boolean isVideoShelf = !songsOnly && isVideoShelfTitle(stitle);
                boolean isSongShelf = songsOnly || isSongShelfTitle(stitle);
                if (!songsOnly && (isTopShelf || (!isVideoShelf && !isSongShelf))) {
                    // Top result shelf ("상위 검색결과" / "Top result") or mixed shelf: inspect each row's own label!
                    List<JSONObject> rows = new ArrayList<>();
                    collectByKey(shelf.optJSONArray("contents"), "musicResponsiveListItemRenderer", rows);
                    int max = isTopShelf ? 8 : 15;
                    int n = 0;
                    int songIdx = 0;
                    for (JSONObject r : rows) {
                        if (n++ >= max) break;
                        String kind = searchRowKind(r);
                        if ("skip".equals(kind)) continue;
                        Widgets.Item it = parseListItemAny(r);
                        if (it == null) continue;
                        boolean asVid = it.track != null && "video".equals(kind);
                        if (asVid) it.videoCard = true;
                        else if (it.track != null) it.sourceRank = songIdx++;
                        if (isTopShelf && b.topResult == null && !asVid) b.topResult = it;
                        classifyIntoBundle(it, b, asVid);
                    }
                    continue;
                }
                List<Widgets.Item> shelfItems = new ArrayList<>();
                extractAnyItemsRecursive(shelf.optJSONArray("contents"), shelfItems, songsOnly ? 20 : 15);
                int songIdx = 0;
                for (Widgets.Item it : shelfItems) {
                    if (songsOnly) {
                        if (it.track != null && b.tracks.size() < 24) {
                            it.sourceRank = songIdx++;
                            classifyIntoBundle(it, b, false);
                        }
                    } else if (isVideoShelf) {
                        it.videoCard = true;
                        classifyIntoBundle(it, b, true);
                    } else {
                        if (it.track != null) it.sourceRank = songIdx++;
                        classifyIntoBundle(it, b, false);
                    }
                }
            }
            return;
        }
        // Current layout: every result in its own itemSectionRenderer, no titled shelves — each row says what it is
        if (!songsOnly) {
            classifyLabelledRows(res, b, 40);
            return;
        }
        // Fallback if InnerTube omitted musicShelfRenderer wrappers
        List<Widgets.Item> flat = new ArrayList<>();
        extractAnyItemsRecursive(res, flat, songsOnly ? 20 : 35);
        int songIdx = 0;
        for (Widgets.Item it : flat) {
            if (!songsOnly || it.track != null) {
                if (it.track != null) it.sourceRank = songIdx++;
                classifyIntoBundle(it, b, false);
            }
        }
    }

    /** Search rows classified by their own type label (see {@link #searchRowKind}). */
    private static void classifyLabelledRows(Object node, SearchBundle b, int max) {
        List<JSONObject> rows = new ArrayList<>();
        collectByKey(node, "musicResponsiveListItemRenderer", rows);
        int n = 0;
        int songIdx = 0;
        for (JSONObject r : rows) {
            if (n++ >= max) break;
            String kind = searchRowKind(r);
            if ("skip".equals(kind)) continue;
            Widgets.Item it = parseListItemAny(r);
            if (it == null) continue;
            boolean asVid = it.track != null && "video".equals(kind);
            if (asVid) it.videoCard = true;
            else if (it.track != null) it.sourceRank = songIdx++;
            classifyIntoBundle(it, b, asVid);
        }
    }

    /**
     * What a search row is, from its second column: "song" ("노래 • …", or a catalogue row without view counts),
     * "video" ("동영상 • …" or anything showing views), "skip" (podcasts, episodes, profiles), or "other".
     */
    static String searchRowKind(JSONObject rli) {
        JSONArray cols = rli == null ? null : rli.optJSONArray("flexColumns");
        if (cols == null || cols.length() < 2) return "other";
        JSONObject c1 = cols.optJSONObject(1);
        JSONObject fc = c1 == null ? null : c1.optJSONObject("musicResponsiveListItemFlexColumnRenderer");
        String sub = fc == null ? "" : extractText(fc.optJSONObject("text"));
        String low = sub.toLowerCase(Locale.ROOT).trim();
        String first = low.split("•|·")[0].trim();
        if (first.equals("노래") || first.equals("song") || first.equals("曲")) return "song";
        if (first.equals("동영상") || first.equals("video") || first.equals("動画")) return "video";
        if (first.equals("에피소드") || first.equals("팟캐스트") || first.equals("프로필") || first.equals("episode")
                || first.equals("podcast") || first.equals("profile") || first.equals("エピソード") || first.equals("ポッドキャスト")) return "skip";
        if (low.contains("조회수") || low.contains("views") || low.contains("回視聴")) return "video";
        return "song";
    }

    private static boolean isTopResultShelfTitle(String low) {
        return low.equals("상위 검색결과") || low.equals("상위 검색 결과") || low.equals("top result")
                || low.equals("top results") || low.equals("best match") || low.equals("トップの検索結果");
    }

    private static boolean isSongShelfTitle(String low) {
        return low.equals("노래") || low.equals("곡") || low.equals("songs") || low.equals("tracks")
                || low.contains("인기 곡") || low.contains("top songs");
    }

    private static boolean isVideoShelfTitle(String low) {
        return low.equals("동영상") || low.equals("뮤직비디오") || low.equals("videos") || low.contains("video");
    }

    private static boolean isNonMusicShelf(String low) {
        return low.contains("에피소드") || low.contains("팟캐스트") || low.contains("프로필")
                || low.contains("episodes") || low.contains("podcasts") || low.contains("profiles");
    }

    /** Parses YouTube Music's #1 "Top Result" card (musicCardShelfRenderer). */
    static Widgets.Item parseTopResultCard(JSONObject card) {
        if (card == null) return null;
        String title = extractText(card.optJSONObject("title"));
        String sub = extractText(card.optJSONObject("subtitle"));
        if (title.isEmpty()) return null;
        String thumb = extractBestThumb(card, "");
        boolean isVid = RadioDigging.isVideoSubtitle(sub);
        long plays = RadioDigging.parsePlayCount(sub);
        JSONObject onTap = card.optJSONObject("onTap");
        if (onTap == null) onTap = firstRunNavEndpoint(card.optJSONObject("title"));
        if (onTap != null) {
            JSONObject be = onTap.optJSONObject("browseEndpoint");
            if (be != null) {
                String bid = be.optString("browseId", "");
                String pt = pageTypeOf(be);
                if (!bid.isEmpty() && !bid.startsWith("FE") && !isPodcastOrEpisodePageType(pt, bid)) {
                    return buildBrowseItem(bid, pt, title, sub, thumb);
                }
            }
            JSONObject we = onTap.optJSONObject("watchEndpoint");
            if (we != null) {
                String vid = we.optString("videoId", "");
                if (!vid.isEmpty()) {
                    Widgets.Item it = buildItem(vid, title, cleanSubtitleArtist(sub), "", thumb, parseDurationFromText(sub));
                    it.videoCard = isVid;
                    it.playCount = plays;
                    enrichTrackLinks(card.optJSONObject("subtitle"), it.track);
                    enrichTrackLinks(card.optJSONObject("menu"), it.track);
                    return it;
                }
            }
        }
        // Fallback for 2025/2026 card layouts where the song videoId sits in thumbnailOverlay or buttons[0]
        List<JSONObject> wes = new ArrayList<>();
        collectByKey(card.opt("thumbnailOverlay"), "watchEndpoint", wes);
        if (wes.isEmpty()) collectByKey(card.opt("buttons"), "watchEndpoint", wes);
        for (JSONObject we : wes) {
            String vid = sanitizeVideoId(we.optString("videoId", ""));
            if (!vid.isEmpty()) {
                Widgets.Item it = buildItem(vid, title, cleanSubtitleArtist(sub), "", thumb, parseDurationFromText(sub));
                it.videoCard = isVid;
                it.playCount = plays;
                enrichTrackLinks(card.optJSONObject("subtitle"), it.track);
                enrichTrackLinks(card.optJSONObject("menu"), it.track);
                return it;
            }
        }
        return null;
    }

    private static void classifyIntoBundle(Widgets.Item it, SearchBundle b, boolean asVideo) {
        if (it == null) return;
        if (it.track != null || "ytm_track".equals(it.type)) {
            if (asVideo) {
                if (!containsId(b.tracks, it.id) && !containsId(b.videos, it.id)) b.videos.add(it);
            } else {
                Widgets.Item existing = null;
                if (it.id != null) {
                    for (Widgets.Item x : b.tracks) if (it.id.equals(x.id)) { existing = x; break; }
                }
                if (existing == null) {
                    b.tracks.add(it);
                } else {
                    // Merge best upstream rank + richer studio metadata when the same song appears in both shelves
                    if (it.sourceRank >= 0 && (existing.sourceRank < 0 || it.sourceRank < existing.sourceRank)) {
                        existing.sourceRank = it.sourceRank;
                    }
                    if (it.playCount > existing.playCount) existing.playCount = it.playCount;
                    if (existing.track != null && it.track != null) {
                        if ((existing.track.albumUri == null || existing.track.albumUri.isEmpty()) && it.track.albumUri != null) {
                            existing.track.albumUri = it.track.albumUri;
                            existing.track.album = it.track.album;
                        }
                        if ((existing.track.artistUri == null || existing.track.artistUri.isEmpty()) && it.track.artistUri != null) {
                            existing.track.artistUri = it.track.artistUri;
                        }
                    }
                }
                // Remove duplicate from videos if official song version was added
                b.videos.removeIf(v -> it.id != null && it.id.equals(v.id));
            }
        } else if ("ytm_artist".equals(it.type)) {
            if (!containsId(b.artists, it.id)) b.artists.add(it);
        } else if ("ytm_album".equals(it.type)) {
            if (!containsId(b.albums, it.id)) b.albums.add(it);
        } else if ("ytm_playlist".equals(it.type)) {
            if (!containsId(b.playlists, it.id)) b.playlists.add(it);
        }
    }

    /** Resolves an artist's public YouTube Music channel browseId (UC...) by name when a track lacks artistUri. */
    static void resolveArtistBrowseId(String artistName, Consumer<String> cb) { resolveArtistBrowseId(artistName, null, cb); }

    /**
     * The channel of a song that came without an artist link. The song's own queue row is asked first (it links
     * the uploader); otherwise only an artist or channel named EXACTLY like {@code artistName} is accepted —
     * a name search for a barely known artist otherwise returns someone else entirely. "" when nothing matches.
     */
    static void resolveArtistBrowseId(String artistName, String videoId, Consumer<String> cb) {
        if (artistName == null || artistName.trim().isEmpty()) {
            Spotify.MAIN.post(() -> cb.accept(""));
            return;
        }
        final String clean = artistName.split(",|&|feat\\.|ft\\.")[0].trim();
        if (testFixtures != null) {
            List<Widgets.Item> list = testFixtures.apply("search:" + clean);
            String found = "";
            if (list != null) found = exactArtistId(list, clean);
            final String out = found;
            Spotify.MAIN.post(() -> cb.accept(out));
            return;
        }
        final String vid = sanitizeVideoId(videoId == null ? "" : videoId);
        IO.execute(() -> {
            String found = "";
            try {
                if (!vid.isEmpty()) found = uploaderOf(vid);
                if (found.isEmpty()) {
                    for (String params : new String[]{"EgWKAQIgAWoKEAMQBBAJEAoQBQ==", null}) {
                        JSONObject req = new JSONObject().put("context", webRemixContext()).put("query", clean);
                        if (params != null) req.put("params", params);
                        JSONObject res = postJsonPreferAuth(API_BASE + "search?prettyPrint=false", req);
                        if (res == null) continue;
                        List<Widgets.Item> all = new ArrayList<>();
                        extractAnyItemsRecursive(res, all, 30);
                        found = exactArtistId(all, clean);
                        if (!found.isEmpty()) break;
                    }
                }
                if (found.isEmpty()) found = exactArtistId(searchChannelsSync(clean, 10), clean);
            } catch (Exception ignored) {}
            final String out = found;
            Spotify.MAIN.post(() -> cb.accept(out));
        });
    }

    /** The first artist / channel in {@code items} whose name equals {@code name} (ignoring case, spaces, punctuation). */
    static String exactArtistId(List<Widgets.Item> items, String name) {
        String want = normName(name);
        if (want.isEmpty() || items == null) return "";
        for (Widgets.Item it : items) {
            if (!"ytm_artist".equals(it.type) || it.id == null || it.id.isEmpty()) continue;
            if (want.equals(normName(it.title))) return normalizeArtistBrowseId(it.id);
        }
        return "";
    }

    /** The artist / channel linked from this video's own queue row ("" when the row links none). Worker thread. */
    private static String uploaderOf(String vid) {
        try {
            JSONObject req = new JSONObject().put("context", webRemixContext()).put("videoId", vid).put("isAudioOnly", true);
            JSONObject res = postJsonPreferAuth(API_BASE + "next?prettyPrint=false", req);
            if (res == null) return "";
            List<JSONObject> rows = new ArrayList<>();
            collectRadioRows(res, rows, null);
            for (JSONObject r : rows) {
                if (!vid.equals(r.optString("videoId"))) continue;
                Player.Track t = new Player.Track();
                enrichTrackLinks(r.optJSONObject("longBylineText"), t);
                enrichTrackLinks(r.optJSONObject("menu"), t);
                if (t.artistUri != null && t.artistUri.startsWith("ytm:browse:")) return t.artistUri.substring(11);
                break;
            }
        } catch (Exception ignored) {}
        return "";
    }

    /** Strips library-only MPLA prefix (MPLAUC...) so artist pages load the FULL public channel (albums, singles, related). */
    static String normalizeArtistBrowseId(String bid) {
        if (bid == null) return "";
        if (bid.startsWith("MPLA") && bid.length() > 6) return bid.substring(4);
        return bid;
    }

    /** Fetches structured album / playlist / artist details (header art, artist, tracklist, related shelves). */
    static void fetchDetail(String rawBrowseId, String fallbackTitle, String fallbackSubtitle, String fallbackImage, String fallbackType, Consumer<DetailData> cb) {
        if (rawBrowseId == null || rawBrowseId.isEmpty()) {
            Spotify.MAIN.post(() -> cb.accept(null));
            return;
        }
        final String resolvedType = fallbackType != null ? fallbackType : typeFromBrowseId(rawBrowseId, null);
        final String browseId = "ytm_artist".equals(resolvedType) ? normalizeArtistBrowseId(rawBrowseId) : rawBrowseId;
        if (testFixtures != null) {
            DetailData d = new DetailData();
            d.browseId = browseId;
            d.type = resolvedType;
            d.title = fallbackTitle != null ? fallbackTitle : "";
            d.subtitle = fallbackSubtitle != null ? fallbackSubtitle : "";
            d.image = fallbackImage != null ? fallbackImage : "";
            List<Widgets.Item> list = testFixtures.apply("browse:" + browseId);
            if (list == null || list.isEmpty()) list = testFixtures.apply("charts");
            if (list != null) {
                for (Widgets.Item it : list) {
                    if (it.track != null) d.tracks.add(it);
                    else {
                        List<Widgets.Item> alb = d.shelves.computeIfAbsent("앨범", k -> new ArrayList<>());
                        alb.add(it);
                    }
                }
            }
            Spotify.MAIN.post(() -> cb.accept(d));
            return;
        }
        IO.execute(() -> {
            DetailData d = new DetailData();
            d.browseId = browseId;
            d.type = resolvedType;
            d.title = fallbackTitle != null ? fallbackTitle : "";
            d.subtitle = fallbackSubtitle != null ? fallbackSubtitle : "";
            d.image = fallbackImage != null ? fallbackImage : "";
            try {
                JSONObject req = new JSONObject()
                        .put("context", webRemixContext())
                        .put("browseId", browseId);
                JSONObject res = postJson(API_BASE + "browse?prettyPrint=false", req, null, true);
                if (res != null) {
                    parseDetailResponse(res, d);
                }
                if ("ytm_artist".equals(d.type) && res != null && isChannelPage(res, browseId)) {
                    // a YouTube channel, not a YouTube Music artist: its own uploads, all of them (the page shows 10)
                    d.channel = true;
                    List<Widgets.Item> uploads = fetchChannelUploadsSync(browseId, 200);
                    if (!uploads.isEmpty()) {
                        d.tracks.clear();
                        d.tracks.addAll(uploads);
                    }
                }
                // If artist page came back without albums/singles shelves (e.g. topic channel), supplement via YTM
                // search — only with albums credited to this artist (a name search also finds everyone else's)
                if ("ytm_artist".equals(d.type) && !d.channel && d.shelves.isEmpty() && d.title != null && !d.title.isEmpty()) {
                    try {
                        JSONObject sreq = new JSONObject().put("context", webRemixContext()).put("query", d.title);
                        JSONObject sres = postJsonPreferAuth(API_BASE + "search?prettyPrint=false", sreq);
                        if (sres != null) {
                            List<Widgets.Item> all = new ArrayList<>();
                            extractAnyItemsRecursive(sres, all, 40);
                            List<Widgets.Item> albs = new ArrayList<>();
                            List<Widgets.Item> pls = new ArrayList<>();
                            for (Widgets.Item it : all) {
                                if ("ytm_album".equals(it.type) && !containsId(albs, it.id) && creditsArtist(it.subtitle, d.title)) albs.add(it);
                            }
                            if (!albs.isEmpty()) d.shelves.put("앨범", albs);
                        }
                    } catch (Exception ignored) {}
                }
            } catch (Exception ignored) {}
            Spotify.MAIN.post(() -> cb.accept(d));
        });
    }

    /**
     * Whether an artist-type page is really a plain YouTube channel: YouTube Music marks those pages
     * MUSIC_PAGE_TYPE_USER_CHANNEL and gives them no "Songs" list, only a 10-video shelf.
     */
    static boolean isChannelPage(JSONObject res, String browseId) {
        if (res == null || browseId == null || !normalizeArtistBrowseId(browseId).startsWith("UC")) return false;
        List<JSONObject> songShelves = new ArrayList<>();
        collectByKey(res, "musicShelfRenderer", songShelves);
        if (!songShelves.isEmpty()) return false;
        List<JSONObject> imm = new ArrayList<>();
        collectByKey(res, "musicImmersiveHeaderRenderer", imm);
        return imm.isEmpty();   // artists have the full-bleed immersive header; channels the plain visual one
    }

    /** Whether an album subtitle ("앨범 • Artist • 2001") names {@code artist}. */
    static boolean creditsArtist(String subtitle, String artist) {
        String want = normName(artist);
        if (want.isEmpty() || subtitle == null) return false;
        for (String part : subtitle.split("•|·|,|&")) if (want.equals(normName(part))) return true;
        return false;
    }

    /** Release year of a YouTube Music album page ("Album • 2024" in its header), 0 when it has none. */
    static int albumYearSync(String browseId) {
        if (browseId == null || browseId.isEmpty() || testFixtures != null) return 0;
        try {
            JSONObject req = new JSONObject().put("context", webRemixContext()).put("browseId", browseId);
            JSONObject res = postJson(API_BASE + "browse?prettyPrint=false", req, null, true);
            if (res == null) return -1;
            DetailData d = new DetailData();
            d.browseId = browseId;
            d.type = "ytm_album";
            parseDetailResponse(res, d);
            java.util.regex.Matcher mt = java.util.regex.Pattern.compile("\\b(19[0-9]{2}|20[0-9]{2})\\b").matcher(d.subtitle + " " + d.meta);
            return mt.find() ? Integer.parseInt(mt.group(1)) : 0;
        } catch (Exception e) {
            return -1;
        }
    }

    static void parseDetailResponse(JSONObject res, DetailData d) {
        if (res == null || d == null) return;
        // 1) Header metadata (include musicVisualHeaderRenderer used by YTM Artist pages!)
        List<JSONObject> hdrs = new ArrayList<>();
        collectByKey(res, "musicResponsiveHeaderRenderer", hdrs);
        if (hdrs.isEmpty()) collectByKey(res, "musicDetailHeaderRenderer", hdrs);
        if (hdrs.isEmpty()) collectByKey(res, "musicImmersiveHeaderRenderer", hdrs);
        if (hdrs.isEmpty()) collectByKey(res, "musicVisualHeaderRenderer", hdrs);
        String headerArtist = "";
        if (!hdrs.isEmpty()) {
            JSONObject h = hdrs.get(0);
            String ht = extractText(h.optJSONObject("title"));
            if (!ht.isEmpty()) d.title = ht;
            String hs = extractText(h.optJSONObject("subtitle"));
            String strap = extractText(h.optJSONObject("straplineTextOne"));
            // Extract artist browseId from header strapline/subtitle so album tracks inherit clickable artistUri
            String foundArBid = extractArtistBrowseIdFromRuns(h.optJSONObject("straplineTextOne"));
            if (foundArBid.isEmpty()) foundArBid = extractArtistBrowseIdFromRuns(h.optJSONObject("subtitle"));
            if (!foundArBid.isEmpty()) d.artistBrowseId = normalizeArtistBrowseId(foundArBid);
            if (!strap.isEmpty()) {
                headerArtist = cleanSubtitleArtist(strap);
                d.subtitle = hs.isEmpty() ? strap : (strap + " · " + hs);
            } else if (!hs.isEmpty()) {
                d.subtitle = hs;
                headerArtist = cleanSubtitleArtist(hs);
            }
            String sec = extractText(h.optJSONObject("secondSubtitle"));
            if (sec.isEmpty()) sec = extractText(h.optJSONObject("description"));
            if (!sec.isEmpty()) d.meta = sec;
            // Strictly read the primary header "thumbnail" first so straplineThumbnail (artist avatar) NEVER overwrites album cover!
            String img = extractDirectThumb(h.optJSONObject("thumbnail"));
            if (img.isEmpty() && "ytm_artist".equals(d.type)) {
                img = extractDirectThumb(h.optJSONObject("foregroundThumbnail"));
            }
            if (img.isEmpty()) img = extractBestThumb(h, "");
            if (!img.isEmpty() && !img.endsWith("/hqdefault.jpg")) d.image = img;
        }
        if ("ytm_artist".equals(d.type) && d.artistBrowseId.isEmpty() && d.browseId != null) {
            d.artistBrowseId = normalizeArtistBrowseId(d.browseId);
        }
        if (headerArtist.isEmpty() || "YouTube Music".equals(headerArtist)) {
            if ("ytm_artist".equals(d.type)) headerArtist = d.title;
            else headerArtist = cleanSubtitleArtist(d.subtitle);
        }

        // 2) Extract shelves & tracks
        Map<String, List<Widgets.Item>> rawShelves = new LinkedHashMap<>();
        extractShelvesAny(res, rawShelves);
        boolean isArtist = "ytm_artist".equals(d.type);
        for (Map.Entry<String, List<Widgets.Item>> e : rawShelves.entrySet()) {
            List<Widgets.Item> tracksInShelf = new ArrayList<>();
            List<Widgets.Item> entitiesInShelf = new ArrayList<>();
            for (Widgets.Item it : e.getValue()) {
                if (it.track != null) tracksInShelf.add(it);
                else entitiesInShelf.add(it);
            }
            if (!entitiesInShelf.isEmpty()) {
                List<Widgets.Item> bucket = d.shelves.get(e.getKey());
                if (bucket == null) d.shelves.put(e.getKey(), entitiesInShelf);
                else for (Widgets.Item x : entitiesInShelf) if (!containsId(bucket, x.id)) bucket.add(x);
            }
            if (!tracksInShelf.isEmpty()) {
                if (d.tracks.isEmpty() || !isArtist) {
                    for (Widgets.Item tr : tracksInShelf) {
                        decorateAlbumTrack(tr, d, headerArtist);
                        if (!containsId(d.tracks, tr.id)) d.tracks.add(tr);
                    }
                } else {
                    // Secondary track/video shelves on Artist page (e.g. Videos / Live performances)
                    for (Widgets.Item tr : tracksInShelf) decorateAlbumTrack(tr, d, headerArtist);
                    d.shelves.put(e.getKey(), tracksInShelf);
                }
            }
        }
        // Fallback: album pages sometimes place tracks directly in musicShelfRenderer without shelf headers
        if (d.tracks.isEmpty()) {
            List<Widgets.Item> all = new ArrayList<>();
            extractAnyItemsRecursive(res, all, 100);
            for (Widgets.Item it : all) {
                if (it.track != null) {
                    decorateAlbumTrack(it, d, headerArtist);
                    if (!containsId(d.tracks, it.id)) d.tracks.add(it);
                }
            }
        }
    }

    private static String extractArtistBrowseIdFromRuns(JSONObject textNode) {
        if (textNode == null) return "";
        JSONArray runs = textNode.optJSONArray("runs");
        if (runs == null) return "";
        for (int i = 0; i < runs.length(); i++) {
            JSONObject r = runs.optJSONObject(i);
            if (r == null) continue;
            JSONObject nav = r.optJSONObject("navigationEndpoint");
            JSONObject be = nav == null ? null : nav.optJSONObject("browseEndpoint");
            if (be == null) continue;
            String bid = be.optString("browseId", "");
            String pt = pageTypeOf(be);
            if ("MUSIC_PAGE_TYPE_ARTIST".equals(pt) || bid.startsWith("UC") || bid.startsWith("MPLA")) {
                return bid;
            }
        }
        return "";
    }

    private static void decorateAlbumTrack(Widgets.Item it, DetailData d, String headerArtist) {
        if (it == null || it.track == null) return;
        // a playlist's header names whoever made the playlist, not the artist of its songs
        if (!"ytm_album".equals(d.type) && !"ytm_artist".equals(d.type)) return;
        Player.Track t = it.track;
        if ((t.artist == null || t.artist.isEmpty() || "YouTube Music".equals(t.artist))
                && headerArtist != null && !headerArtist.isEmpty() && !"YouTube Music".equals(headerArtist)) {
            t.artist = headerArtist;
            it.subtitle = headerArtist;
        }
        if ((t.artistUri == null || t.artistUri.isEmpty()) && d.artistBrowseId != null && !d.artistBrowseId.isEmpty()) {
            t.artistUri = "ytm:browse:" + d.artistBrowseId;
        }
        if ("ytm_album".equals(d.type)) {
            if (t.album == null || t.album.isEmpty()) t.album = d.title;
            if (t.albumUri == null || t.albumUri.isEmpty()) t.albumUri = "ytm:browse:" + d.browseId;
            if (d.image != null && !d.image.isEmpty()
                    && (t.art == null || t.art.isEmpty() || t.art.contains("i.ytimg.com/vi/"))) {
                t.art = d.image;
                t.artSmall = d.image;
                it.image = d.image;
            }
        }
    }

    /** Real-time autocomplete suggestions via YouTube Music native InnerTube API (with Google Suggest fallback). */
    static void fetchSuggestions(String query, Consumer<List<String>> cb) {
        if (query == null || query.trim().isEmpty()) {
            Spotify.MAIN.post(() -> cb.accept(Collections.emptyList()));
            return;
        }
        final String q = query.trim();
        IO.execute(() -> {
            List<String> out = new ArrayList<>();
            // 1) Native YouTube Music search suggestions (music-specific, excludes generic YouTube vlogs/shorts)
            try {
                JSONObject req = new JSONObject()
                        .put("context", webRemixContext())
                        .put("input", q);
                JSONObject res = postJson(API_BASE + "music/get_search_suggestions?prettyPrint=false", req, null, signedIn(app));
                if (res != null) {
                    List<JSONObject> srs = new ArrayList<>();
                    collectByKey(res, "searchSuggestionRenderer", srs);
                    collectByKey(res, "historySuggestionRenderer", srs);
                    for (JSONObject sr : srs) {
                        String text = extractText(sr.optJSONObject("suggestion"));
                        if (text.isEmpty()) {
                            JSONObject nav = sr.optJSONObject("navigationEndpoint");
                            JSONObject se = nav == null ? null : nav.optJSONObject("searchEndpoint");
                            if (se != null) text = se.optString("query", "").trim();
                        }
                        if (!text.isEmpty() && !out.contains(text)) out.add(text);
                        if (out.size() >= 8) break;
                    }
                }
            } catch (Exception ignored) {}
            // 2) Fallback: Google/YouTube Suggest API if native YTM returned empty
            if (out.isEmpty()) {
                try {
                    String hl = Locale.getDefault().getLanguage();
                    String url = "https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&hl="
                            + Spotify.enc(hl.isEmpty() ? "ko" : hl) + "&q=" + Spotify.enc(q);
                    HttpURLConnection h = YtmVpn.openConnection(url);
                    h.setConnectTimeout(3500);
                    h.setReadTimeout(4500);
                    try {
                        if (h.getResponseCode() == 200) {
                            String body = Spotify.read(h.getInputStream());
                            JSONArray root = new JSONArray(body);
                            if (root.length() >= 2) {
                                JSONArray arr = root.optJSONArray(1);
                                if (arr != null) {
                                    for (int i = 0; i < Math.min(8, arr.length()); i++) {
                                        String s = arr.optString(i, "").trim();
                                        if (!s.isEmpty() && !out.contains(s)) out.add(s);
                                    }
                                }
                            }
                        }
                    } finally { h.disconnect(); }
                } catch (Exception ignored) {}
            }
            Spotify.MAIN.post(() -> cb.accept(out));
        });
    }

    // ---------------------------------------------------------------- JSON shelf/track extraction
    private static void extractShelves(JSONObject root, Map<String, List<Widgets.Item>> out) {
        extractShelvesAny(root, out);
    }

    /** Extracts ONLY the shelf's clean title (ignoring strapline account name and moreContentButton "더보기"/"모두 재생"). */
    static String extractShelfTitle(JSONObject shelf) {
        if (shelf == null) return "";
        JSONObject hdr = shelf.optJSONObject("header");
        String title = "";
        if (hdr != null) {
            JSONObject basic = hdr.optJSONObject("musicCarouselShelfBasicHeaderRenderer");
            if (basic != null) title = extractText(basic.optJSONObject("title"));
            if (title.isEmpty()) {
                JSONObject gridH = hdr.optJSONObject("gridHeaderRenderer");
                if (gridH != null) title = extractText(gridH.optJSONObject("title"));
            }
            if (title.isEmpty()) title = extractText(hdr.optJSONObject("title"));
        }
        if (title.isEmpty()) title = extractText(shelf.optJSONObject("title"));
        title = title.replaceAll("\\s*(더보기|모두 재생|모두 보기|More|Play all|See all)$", "").trim();
        return title;
    }

    private static void extractShelvesAny(JSONObject root, Map<String, List<Widgets.Item>> out) {
        List<JSONObject> shelves = new ArrayList<>();
        collectByKey(root, "musicCarouselShelfRenderer", shelves);
        collectByKey(root, "musicShelfRenderer", shelves);
        collectByKey(root, "gridRenderer", shelves);
        for (JSONObject shelf : shelves) {
            String title = extractShelfTitle(shelf);
            if (title.isEmpty()) title = "YouTube Music";
            List<Widgets.Item> items = new ArrayList<>();
            extractAnyItemsRecursive(shelf, items, 25);
            if (!items.isEmpty()) {
                List<Widgets.Item> existing = out.get(title);
                if (existing == null) out.put(title, items);
                else for (Widgets.Item x : items) if (!containsId(existing, x.id)) existing.add(x);
            }
        }
    }

    private static void extractAnyItemsRecursive(Object node, List<Widgets.Item> out, int limit) {
        if (out.size() >= limit || node == null) return;
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            JSONObject rli = o.optJSONObject("musicResponsiveListItemRenderer");
            if (rli != null) {
                Widgets.Item it = parseListItemAny(rli);
                if (it != null && !containsId(out, it.id)) out.add(it);
                return;
            }
            JSONObject two = o.optJSONObject("musicTwoRowItemRenderer");
            if (two != null) {
                Widgets.Item it = parseTwoRowItemAny(two);
                if (it != null && !containsId(out, it.id)) out.add(it);
                return;
            }
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext() && out.size() < limit) extractAnyItemsRecursive(o.opt(it.next()), out, limit);
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length() && out.size() < limit; i++) extractAnyItemsRecursive(a.opt(i), out, limit);
        }
    }

    /** Extracts browseEndpoint's pageType (e.g. MUSIC_PAGE_TYPE_ALBUM / ARTIST / PLAYLIST). */
    private static String pageTypeOf(JSONObject browseEndpoint) {
        if (browseEndpoint == null) return "";
        JSONObject cfg = browseEndpoint.optJSONObject("browseEndpointContextSupportedConfigs");
        JSONObject mc = cfg == null ? null : cfg.optJSONObject("browseEndpointContextMusicConfig");
        return mc == null ? "" : mc.optString("pageType", "");
    }

    private static String typeFromBrowseId(String browseId, String pageType) {
        if (pageType != null && !pageType.isEmpty()) {
            if ("MUSIC_PAGE_TYPE_ALBUM".equals(pageType)) return "ytm_album";
            if ("MUSIC_PAGE_TYPE_ARTIST".equals(pageType) || "MUSIC_PAGE_TYPE_USER_CHANNEL".equals(pageType)) return "ytm_artist";
            if ("MUSIC_PAGE_TYPE_PLAYLIST".equals(pageType)) return "ytm_playlist";
        }
        if (browseId == null) return "ytm_playlist";
        if (browseId.startsWith("MPREb_") || browseId.startsWith("OLAK")) return "ytm_album";
        if (browseId.startsWith("UC") || browseId.startsWith("MPLA")) return "ytm_artist";
        return "ytm_playlist";
    }

    private static boolean isPodcastOrEpisodePageType(String pageType, String browseId) {
        if ("MUSIC_PAGE_TYPE_NON_MUSIC_AUDIO_TRACK_PAGE".equals(pageType)
                || "MUSIC_PAGE_TYPE_PODCAST_SHOW_DETAIL_PAGE".equals(pageType)
                || "MUSIC_PAGE_TYPE_USER_CHANNEL".equals(pageType) && browseId != null && browseId.startsWith("MPSP")) {
            return true;
        }
        return browseId != null && (browseId.startsWith("MPED") || browseId.startsWith("MPSP"));
    }

    /**
     * Parses a musicResponsiveListItemRenderer with browseEndpoint checked FIRST so albums, playlists, and artists
     * never get misclassified as tracks when they contain a quick-play overlay or menu videoId.
     */
    static Widgets.Item parseListItemAny(JSONObject rli) {
        if (rli == null) return null;
        JSONObject nav = rli.optJSONObject("navigationEndpoint");
        JSONObject be = nav == null ? null : nav.optJSONObject("browseEndpoint");
        JSONArray cols = rli.optJSONArray("flexColumns");
        if (be == null && cols != null && cols.length() > 0) {
            JSONObject c0Nav = firstRunNavEndpoint(cols.optJSONObject(0));
            if (c0Nav != null) be = c0Nav.optJSONObject("browseEndpoint");
        }
        if (be != null) {
            String bid = be.optString("browseId", "");
            String pt = pageTypeOf(be);
            if (isPodcastOrEpisodePageType(pt, bid)) return null;
            if (!bid.isEmpty() && !bid.startsWith("FE")) {
                String title = cols != null && cols.length() > 0 ? extractText(cols.optJSONObject(0)) : "";
                String sub = cols != null && cols.length() > 1 ? extractText(cols.optJSONObject(1)) : "";
                if (!title.isEmpty()) {
                    return buildBrowseItem(bid, pt, title, sub, extractBestThumb(rli, ""));
                }
            }
        }
        Widgets.Item tr = parseListItem(rli);
        if (tr != null) return tr;
        String bid = findBrowseId(rli);
        if (bid.isEmpty() || isPodcastOrEpisodePageType("", bid)) return null;
        String title = cols != null && cols.length() > 0 ? extractText(cols.optJSONObject(0)) : "";
        String sub = cols != null && cols.length() > 1 ? extractText(cols.optJSONObject(1)) : "";
        if (title.isEmpty()) return null;
        return buildBrowseItem(bid, "", title, sub, extractBestThumb(rli, ""));
    }

    /**
     * Parses a musicTwoRowItemRenderer (Home/Explore/Recap/Library cards) checking its primary navigationEndpoint
     * FIRST so album/playlist/artist cards open their detail screen instead of playing an embedded preview videoId!
     */
    static Widgets.Item parseTwoRowItemAny(JSONObject two) {
        if (two == null) return null;
        JSONObject nav = two.optJSONObject("navigationEndpoint");
        JSONObject be = nav == null ? null : nav.optJSONObject("browseEndpoint");
        if (be == null) {
            JSONObject tNav = firstRunNavEndpoint(two.optJSONObject("title"));
            if (tNav != null) be = tNav.optJSONObject("browseEndpoint");
        }
        if (be != null) {
            String bid = be.optString("browseId", "");
            String pt = pageTypeOf(be);
            if (isPodcastOrEpisodePageType(pt, bid)) return null;
            if (!bid.isEmpty() && !bid.startsWith("FE")) {
                String title = extractText(two.optJSONObject("title"));
                String sub = extractText(two.optJSONObject("subtitle"));
                if (!title.isEmpty()) {
                    return buildBrowseItem(bid, pt, title, sub, extractBestThumb(two, ""));
                }
            }
        }
        Widgets.Item tr = parseTwoRowItem(two);
        if (tr != null) return tr;
        String bid = findBrowseId(two);
        if (bid.isEmpty() || isPodcastOrEpisodePageType("", bid)) return null;
        String title = extractText(two.optJSONObject("title"));
        String sub = extractText(two.optJSONObject("subtitle"));
        if (title.isEmpty()) return null;
        return buildBrowseItem(bid, "", title, sub, extractBestThumb(two, ""));
    }

    private static JSONObject firstRunNavEndpoint(JSONObject node) {
        if (node == null) return null;
        JSONObject textObj = node.optJSONObject("text");
        if (textObj == null) {
            JSONObject fcr = node.optJSONObject("musicResponsiveListItemFlexColumnRenderer");
            if (fcr != null) textObj = fcr.optJSONObject("text");
        }
        if (textObj == null) textObj = node;
        JSONArray runs = textObj.optJSONArray("runs");
        if (runs == null || runs.length() == 0) return null;
        JSONObject r0 = runs.optJSONObject(0);
        return r0 == null ? null : r0.optJSONObject("navigationEndpoint");
    }

    private static Widgets.Item buildBrowseItem(String browseId, String pageType, String title, String subtitle, String thumb) {
        Widgets.Item it = new Widgets.Item();
        it.type = typeFromBrowseId(browseId, pageType);
        it.id = browseId;
        it.uri = "ytm:browse:" + browseId;
        it.title = title;
        it.subtitle = subtitle == null ? "" : subtitle;
        it.image = thumb;
        return it;
    }

    private static String findBrowseId(Object node) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            String b = o.optString("browseId", "");
            if (b.length() >= 4 && !b.startsWith("FE")) return b;
            if (b.equals("VLLM") || b.startsWith("VL")) return b;
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                if ("menu".equals(k)) continue;
                String f = findBrowseId(o.opt(k));
                if (!f.isEmpty()) return f;
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                String f = findBrowseId(a.opt(i));
                if (!f.isEmpty()) return f;
            }
        }
        return "";
    }

    private static void collectByKey(Object node, String key, List<JSONObject> out) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            if (o.has(key) && o.optJSONObject(key) != null) out.add(o.optJSONObject(key));
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) collectByKey(o.opt(it.next()), key, out);
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) collectByKey(a.opt(i), key, out);
        }
    }

    private static boolean containsId(List<Widgets.Item> list, String id) {
        if (id == null) return false;
        for (Widgets.Item x : list) if (id.equals(x.id)) return true;
        return false;
    }

    /** Extracts linked artist & album browseIds/names from track subtitle runs so "Go to album/artist" works on YTM. */
    private static void enrichTrackLinks(Object node, Player.Track tr) {
        if (node == null || tr == null) return;
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            JSONArray runs = o.optJSONArray("runs");
            if (runs != null) {
                for (int i = 0; i < runs.length(); i++) {
                    JSONObject r = runs.optJSONObject(i);
                    if (r == null) continue;
                    JSONObject nav = r.optJSONObject("navigationEndpoint");
                    JSONObject be = nav == null ? null : nav.optJSONObject("browseEndpoint");
                    if (be == null) continue;
                    String bid = be.optString("browseId", "");
                    String pt = pageTypeOf(be);
                    String txt = r.optString("text", "").trim();
                    if (bid.isEmpty() || txt.isEmpty()) continue;
                    if ("MUSIC_PAGE_TYPE_ALBUM".equals(pt) || bid.startsWith("MPREb_")) {
                        if (tr.albumUri == null || tr.albumUri.isEmpty()) {
                            tr.albumUri = "ytm:browse:" + bid;
                            if (tr.album == null || tr.album.isEmpty()) tr.album = txt;
                        }
                    } else if ("MUSIC_PAGE_TYPE_ARTIST".equals(pt) || bid.startsWith("UC") || bid.startsWith("MPLA")) {
                        if (tr.artistUri == null || tr.artistUri.isEmpty()) {
                            tr.artistUri = "ytm:browse:" + normalizeArtistBrowseId(bid);
                        }
                    }
                }
                return;
            }
            // Also check menuNavigationItemRenderer (e.g., "Go to artist" / "Go to album" in YTM track menu)
            JSONObject mni = o.optJSONObject("menuNavigationItemRenderer");
            if (mni != null) {
                JSONObject nav = mni.optJSONObject("navigationEndpoint");
                JSONObject be = nav == null ? null : nav.optJSONObject("browseEndpoint");
                if (be != null) {
                    String bid = be.optString("browseId", "");
                    String pt = pageTypeOf(be);
                    if (("MUSIC_PAGE_TYPE_ALBUM".equals(pt) || bid.startsWith("MPREb_"))
                            && (tr.albumUri == null || tr.albumUri.isEmpty())) {
                        tr.albumUri = "ytm:browse:" + bid;
                    } else if (("MUSIC_PAGE_TYPE_ARTIST".equals(pt) || bid.startsWith("UC") || bid.startsWith("MPLA"))
                            && (tr.artistUri == null || tr.artistUri.isEmpty())) {
                        tr.artistUri = "ytm:browse:" + normalizeArtistBrowseId(bid);
                    }
                }
                return;
            }
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                if ("overlay".equals(k) || "thumbnailOverlay".equals(k)) continue;
                enrichTrackLinks(o.opt(k), tr);
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) enrichTrackLinks(a.opt(i), tr);
        }
    }

    private static Widgets.Item parseListItem(JSONObject rli) {
        String vid = "";
        JSONObject pid = rli.optJSONObject("playlistItemData");
        if (pid != null) vid = pid.optString("videoId", "");
        JSONArray cols = rli.optJSONArray("flexColumns");
        if (vid.isEmpty() && cols != null && cols.length() > 0) {
            JSONObject c0Nav = firstRunNavEndpoint(cols.optJSONObject(0));
            JSONObject we = c0Nav == null ? null : c0Nav.optJSONObject("watchEndpoint");
            if (we != null) vid = we.optString("videoId", "");
        }
        if (vid.isEmpty()) vid = findVideoId(rli);
        if (vid.isEmpty()) return null;
        String title = cols != null && cols.length() > 0 ? extractText(cols.optJSONObject(0)) : "";
        String sub = cols != null && cols.length() > 1 ? extractText(cols.optJSONObject(1)) : "";
        String col2 = cols != null && cols.length() > 2 ? extractText(cols.optJSONObject(2)) : "";
        if (title.isEmpty()) return null;
        String artist = cleanSubtitleArtist(sub);
        long durMs = parseDurationFromText(sub);
        if (durMs <= 0) {
            String fixed = extractText(rli.optJSONArray("fixedColumns"));
            durMs = parseDurationFromText(fixed);
        }
        String thumb = extractBestThumb(rli, vid);
        Widgets.Item it = buildItem(vid, title, artist, "", thumb, durMs);
        long pc = RadioDigging.parsePlayCount(sub);
        if (pc < 0 && !col2.isEmpty()) pc = RadioDigging.parsePlayCount(col2);
        it.playCount = pc;
        enrichTrackLinks(cols, it.track);
        enrichTrackLinks(rli.optJSONObject("menu"), it.track);
        return it;
    }

    private static Widgets.Item parseTwoRowItem(JSONObject two) {
        String vid = "";
        JSONObject nav = two.optJSONObject("navigationEndpoint");
        JSONObject we = nav == null ? null : nav.optJSONObject("watchEndpoint");
        if (we != null) vid = we.optString("videoId", "");
        if (vid.isEmpty()) vid = findVideoId(two);
        if (vid.isEmpty()) return null;
        String title = extractText(two.optJSONObject("title"));
        String sub = extractText(two.optJSONObject("subtitle"));
        if (title.isEmpty()) return null;
        String artist = cleanSubtitleArtist(sub);
        String thumb = extractBestThumb(two, vid);
        Widgets.Item it = buildItem(vid, title, artist, "", thumb, 0);
        enrichTrackLinks(two.optJSONObject("subtitle"), it.track);
        enrichTrackLinks(two.optJSONObject("menu"), it.track);
        return it;
    }

    static Widgets.Item buildItem(String videoId, String title, String artist, String album, String thumb, long durationMs) {
        Player.Track tr = new Player.Track();
        tr.id = "ytm:" + videoId;
        tr.uri = "ytm:track:" + videoId;
        tr.name = title == null ? "" : title;
        tr.artist = (artist == null || artist.isEmpty()) ? "YouTube Music" : artist;
        tr.album = album == null ? "" : album;
        tr.art = (thumb == null || thumb.isEmpty()) ? ("https://i.ytimg.com/vi/" + videoId + "/hqdefault.jpg") : thumb;
        tr.artSmall = tr.art;
        tr.duration = durationMs > 0 ? durationMs : 210_000L;
        tr.durationGuessed = durationMs <= 0;

        Widgets.Item it = new Widgets.Item();
        it.type = "ytm_track";
        it.id = tr.id;
        it.uri = tr.uri;
        it.title = tr.name;
        it.subtitle = tr.artist;
        it.image = tr.art;
        it.track = tr;
        return it;
    }

    private static String findVideoId(Object node) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            String v = o.optString("videoId", "");
            if (v.length() == 11) return v;
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String f = findVideoId(o.opt(it.next()));
                if (!f.isEmpty()) return f;
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                String f = findVideoId(a.opt(i));
                if (!f.isEmpty()) return f;
            }
        }
        return "";
    }

    /** Extracts the highest-resolution thumbnail strictly inside a single thumbnail node (never crossing into straplineThumbnail). */
    private static String extractDirectThumb(JSONObject thumbNode) {
        if (thumbNode == null) return "";
        JSONObject mtr = thumbNode.optJSONObject("musicThumbnailRenderer");
        JSONObject th = mtr != null ? mtr.optJSONObject("thumbnail") : thumbNode.optJSONObject("thumbnail");
        JSONArray arr = th != null ? th.optJSONArray("thumbnails") : thumbNode.optJSONArray("thumbnails");
        if (arr == null) return "";
        String best = "";
        int bestW = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;
            int w = item.optInt("width", 0);
            String u = item.optString("url", "");
            if (!u.isEmpty() && w >= bestW) { bestW = w; best = u; }
        }
        return best.isEmpty() ? "" : best.replaceAll("=w\\d+-h\\d+", "=w544-h544");
    }

    private static void collectThumbRenderersSafe(Object node, List<JSONObject> out) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            if (o.has("musicThumbnailRenderer") && o.optJSONObject("musicThumbnailRenderer") != null) {
                out.add(o.optJSONObject("musicThumbnailRenderer"));
            }
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                // Skip artist strapline avatars / menu / badge thumbnails so album covers are never overwritten!
                if ("straplineThumbnail".equals(k) || "menu".equals(k) || "badges".equals(k) || "thumbnailOverlay".equals(k)) continue;
                collectThumbRenderersSafe(o.opt(k), out);
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) collectThumbRenderersSafe(a.opt(i), out);
        }
    }

    private static String extractBestThumb(JSONObject o, String vid) {
        if (o != null) {
            String direct = extractDirectThumb(o.optJSONObject("thumbnailRenderer"));
            if (direct.isEmpty()) direct = extractDirectThumb(o.optJSONObject("thumbnail"));
            if (!direct.isEmpty()) return direct;
        }
        List<JSONObject> tList = new ArrayList<>();
        collectThumbRenderersSafe(o, tList);
        String best = "";
        int bestW = 0;
        for (JSONObject t : tList) {
            JSONObject th = t.optJSONObject("thumbnail");
            JSONArray arr = th == null ? null : th.optJSONArray("thumbnails");
            if (arr == null) continue;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) continue;
                int w = item.optInt("width", 0);
                String u = item.optString("url", "");
                if (!u.isEmpty() && w >= bestW) { bestW = w; best = u; }
            }
        }
        if (best.isEmpty()) return vid == null || vid.isEmpty() ? "" : ("https://i.ytimg.com/vi/" + vid + "/hqdefault.jpg");
        // Upscale Google LH3 thumbnails for crisp full-screen artwork
        return best.replaceAll("=w\\d+-h\\d+", "=w544-h544");
    }

    private static String extractText(Object node) {
        if (node == null) return "";
        StringBuilder sb = new StringBuilder();
        collectRuns(node, sb);
        return sb.toString().trim();
    }

    private static void collectRuns(Object node, StringBuilder sb) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            JSONArray runs = o.optJSONArray("runs");
            if (runs != null) {
                for (int i = 0; i < runs.length(); i++) {
                    JSONObject r = runs.optJSONObject(i);
                    if (r != null) sb.append(r.optString("text", ""));
                }
                return;
            }
            if (o.has("simpleText")) { sb.append(o.optString("simpleText", "")); return; }
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                if ("accessibility".equals(k) || "navigationEndpoint".equals(k) || "menu".equals(k)) continue;
                collectRuns(o.opt(k), sb);
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) collectRuns(a.opt(i), sb);
        }
    }

    private static String cleanSubtitleArtist(String sub) {
        if (sub == null || sub.isEmpty()) return "YouTube Music";
        String[] parts = sub.split("•|·");
        for (String p : parts) {
            String t = p.trim();
            if (t.isEmpty()) continue;
            if (t.matches("\\d+:\\d+(?::\\d+)?")) continue;
            if (t.equalsIgnoreCase("Song") || t.equalsIgnoreCase("Video") || t.equals("노래") || t.equals("동영상")) continue;
            if (t.contains("views") || t.contains("조회") || t.contains("plays") || t.contains("재생")) continue;
            return t;
        }
        return sub.trim();
    }

    private static long parseDurationFromText(String sub) {
        if (sub == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+):(\\d{2})(?::(\\d{2}))?").matcher(sub);
        if (!m.find()) return 0;
        try {
            if (m.group(3) != null) {
                return (Long.parseLong(m.group(1)) * 3600 + Long.parseLong(m.group(2)) * 60 + Long.parseLong(m.group(3))) * 1000L;
            }
            return (Long.parseLong(m.group(1)) * 60 + Long.parseLong(m.group(2))) * 1000L;
        } catch (Exception e) { return 0; }
    }

    // ---------------------------------------------------------------- Official YouTube HTML5 WebView Audio Engine
    static YtmWebView web;
    private static MutableContextWrapper webCtx;
    private static boolean webPageReady;
    static final List<Player.Track> queue = new ArrayList<>();
    static final List<Player.Track> original = new ArrayList<>();
    static int index;
    static int playGen;
    private static volatile boolean wantPlaying;
    private static volatile String activeVideoId = "";
    private static volatile double pendingSeekSec;
    private static volatile int everStartedGen = -1;
    private static volatile int endedHandledGen = -1;
    private static volatile long loadStampMs;
    private static volatile boolean loadRetryDone;
    private static volatile long preservePlayUntilMs;
    private static volatile int lastPState = -99;
    private static volatile long lastStateTickMs;
    private static volatile long lastObservedPosMs = -1L;
    private static volatile long lastProgressWallMs;
    private static volatile int unexpectedPauseCount;
    private static volatile long lastResumeAttemptMs;
    private static volatile int stallReloadCount;
    private static volatile long lastUserPauseMs;
    private static volatile long lastPreserveNudgeMs;
    private static volatile long lastWatchdogNudgeMs;
    private static volatile boolean watchdogRunning;
    /** Package-visible test hook for simulating an external audio interruption (call / other media app). */
    static volatile boolean testExternalAudioActive;

    static String diagPlaybackState() {
        long now = SystemClock.elapsedRealtime();
        long tickAge = lastStateTickMs > 0 ? Math.max(0L, (now - lastStateTickMs) / 1000L) : -1L;
        return "want=" + wantPlaying + " gen=" + playGen + " started=" + (everStartedGen == playGen)
                + " pState=" + lastPState + " web=" + (web != null) + " ready=" + webPageReady
                + " pauseRetries=" + unexpectedPauseCount + " reloads=" + stallReloadCount
                + " tickAge=" + tickAge + "s";
    }

    /**
     * Hidden WebView hosting YouTube's official mobile HTML5 player (m.youtube.com/watch?v=...).
     * Keeps visibility reported as VISIBLE while actively playing so screen-off / foldable fold-unfold
     * / background audio stays uninterrupted.
     */
    static final class YtmWebView extends WebView {
        YtmWebView(Context c) { super(c); }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged((Player.ytm() && (wantPlaying || SystemClock.elapsedRealtime() < preservePlayUntilMs))
                    ? View.VISIBLE : visibility);
        }

        @Override protected void onVisibilityChanged(View changedView, int visibility) {
            super.onVisibilityChanged(changedView, (Player.ytm() && (wantPlaying || SystemClock.elapsedRealtime() < preservePlayUntilMs))
                    ? View.VISIBLE : visibility);
        }

        @Override public void onPause() {
            if (Player.ytm() && (wantPlaying || SystemClock.elapsedRealtime() < preservePlayUntilMs)) return;
            super.onPause();
        }

        @Override public boolean onTouchEvent(MotionEvent event) { return false; }
        @Override public boolean onInterceptTouchEvent(MotionEvent ev) { return false; }
    }

    /** Prevents YouTube mobile web from detecting background/screen-off via Page Visibility API. */
    private static final String VISIBILITY_GUARD_JS = "(function(){"
            + "if(window.__prismVisGuard)return;window.__prismVisGuard=true;"
            + "try{Object.defineProperty(document,'hidden',{get:function(){return false;},configurable:true});}catch(e){}"
            + "try{Object.defineProperty(document,'webkitHidden',{get:function(){return false;},configurable:true});}catch(e){}"
            + "try{Object.defineProperty(document,'visibilityState',{get:function(){return 'visible';},configurable:true});}catch(e){}"
            + "try{Object.defineProperty(document,'webkitVisibilityState',{get:function(){return 'visible';},configurable:true});}catch(e){}"
            + "['visibilitychange','webkitvisibilitychange','pagehide','freeze'].forEach(function(ev){"
            + "  try{window.addEventListener(ev,function(e){if(window.__prismWantPlay){e.stopImmediatePropagation();}},true);}catch(e){}"
            + "  try{document.addEventListener(ev,function(e){if(window.__prismWantPlay){e.stopImmediatePropagation();}},true);}catch(e){}"
            + "});"
            + "})();";

    private static final String BRIDGE_JS = VISIBILITY_GUARD_JS + "(function(){"
            + "if(window.__prismYtmHooked){return;}"
            + "window.__prismYtmHooked=true;"
            + "window.__prismTargetVid='';"
            + "window.__prismGen=0;"
            + "window.__prismWantPlay=false;"
            + "window.__prismPendingSeek=0;"
            + "window.__prismSawTarget=false;"
            + "window.__prismEndedGen=-1;"
            + "window.__prismErrGen=-1;"
            + "window.__prismNudgeLeft=0;"
            + "window.__prismSwitchUntil=0;"
            + "window.__prismVol=100;"
            + "window.__prismPan=0;"
            + "window.__prismLastVol=-1;"
            + "window.__prismLastPan=-99;"
            + "window.__prismQualGen=-1;"
            + "window.__prismAdBlock=true;"
            + "window.__prismWasAd=false;"
            + "window.__prismLastEvtLog=0;"
            + "function logJs(m){try{var n=Date.now();if(n-window.__prismLastEvtLog<400)return;window.__prismLastEvtLog=n;PrismYtm.onLog(m);}catch(e){}}"
            + "(function(){try{"
            + "  if(!document.getElementById('prism-lite-css')){"
            + "    var st=document.createElement('style');st.id='prism-lite-css';"
            + "    st.textContent='ytm-comment-section-renderer,ytm-item-section-renderer[section-identifier=\"related-items\"],#related,#comments{display:none!important;}';"
            + "    (document.head||document.documentElement).appendChild(st);"
            + "  }"
            + "}catch(e){}})();"
            + "function suppressMS(){"
            + "  try{if(navigator.mediaSession&&"
            + "    (navigator.mediaSession.metadata!==null||navigator.mediaSession.playbackState!=='none')){"
            + "    navigator.mediaSession.metadata=null;"
            + "    navigator.mediaSession.playbackState='none';"
            + "  }}catch(e){}"
            + "}"
            + "function dismissIdleDialog(){"
            + "  try{"
            + "    var dlg=document.querySelector('ytm-confirm-dialog-renderer,yt-confirm-dialog-renderer,.ytp-confirm-dialog');"
            + "    if(dlg&&(dlg.offsetParent!==null||dlg.offsetWidth>0)){"
            + "      var btn=dlg.querySelector('#confirm-button button,#confirm-button,.ytp-confirm-dialog-button,yt-button-renderer button,button');"
            + "      if(btn){btn.click();logJs('idle_dialog_dismissed');return true;}"
            + "    }"
            + "  }catch(e){}"
            + "  return false;"
            + "}"
            + "function getP(){return document.getElementById('movie_player');}"
            + "function getV(){return document.querySelector('video.html5-main-video')||document.querySelector('video');}"
            + "function applyPan(force){"
            + "  try{"
            + "    var vol=window.__prismVol,pan=window.__prismPan||0;"
            + "    if(!force&&vol===window.__prismLastVol&&Math.abs(pan-window.__prismLastPan)<0.005)return;"
            + "    window.__prismLastVol=vol;window.__prismLastPan=pan;"
            + "    var p=getP(),v=getV();"
            + "    if(p&&p.setVolume)p.setVolume(vol);"
            + "    if(v)v.volume=Math.max(0,Math.min(1,vol/100));"
            // left / right balance is part of the equalizer's chain (window.__prismFx)
            + "  }catch(e){}"
            + "}"
            + "function preferHighAudio(p){"
            + "  try{"
            + "    if(!p||window.__prismQualGen===window.__prismGen)return;"
            + "    var q=p.getPlaybackQuality?p.getPlaybackQuality():'';"
            + "    if(q==='tiny'||q==='small'||q==='medium'){"
            + "      window.__prismQualGen=window.__prismGen;"
            + "      if(p.setPlaybackQualityRange)p.setPlaybackQualityRange('large','hd720');"
            + "      else if(p.setPlaybackQuality)p.setPlaybackQuality('hd720');"
            + "    }else if(q){window.__prismQualGen=window.__prismGen;}"
            + "  }catch(e){}"
            + "}"
            + "window.__prismSetBalance=function(volPct,pan){window.__prismVol=volPct;window.__prismPan=pan;applyPan(true);};"
            + "window.__prismSetAdBlock=function(on){window.__prismAdBlock=!!on;};"
            + "window.__prismSkipAd=function(){"
            + "  try{"
            + "    var b=document.querySelector('.ytp-skip-ad-button,.ytp-ad-skip-button,.ytp-ad-skip-button-modern');"
            + "    if(b&&b.offsetParent!==null&&!b.disabled){b.click();return true;}"
            + "  }catch(e){}"
            + "  return false;"
            + "};"
            + "window.__prismSyncTarget=function(vid,startSec,gen,want){"
            + "  window.__prismTargetVid=vid||'';"
            + "  window.__prismGen=gen||0;"
            + "  window.__prismWantPlay=!!want;"
            + "  window.__prismPendingSeek=startSec||0;"
            + "  window.__prismSawTarget=false;"
            + "  window.__prismEndedGen=-1;"
            + "  window.__prismNudgeLeft=want?20:0;"
            + "  window.__prismSwitchUntil=Date.now()+3500;"
            + "  suppressMS();"
            + "};"
            + "window.__prismLoad=function(vid,startSec,gen){"
            + "  window.__prismSyncTarget(vid,startSec,gen,true);"
            + "  var p=getP();"
            + "  if(p&&typeof p.loadVideoById==='function'){"
            + "    try{"
            + "      p.loadVideoById({videoId:vid,startSeconds:startSec||0});"
            + "      if(p.unMute)p.unMute();"
            + "      if(p.setVolume)p.setVolume(window.__prismVol);"
            + "      if(p.playVideo)p.playVideo();"
            + "      return 'SPA';"
            + "    }catch(e){}"
            + "  }"
            + "  return 'NEED_NAV';"
            + "};"
            + "window.__prismPlay=function(){"
            + "  window.__prismWantPlay=true;window.__prismNudgeLeft=10;"
            + "  dismissIdleDialog();"
            + "  var p=getP(),v=getV();"
            + "  try{if(p&&p.unMute)p.unMute();if(p&&p.setVolume)p.setVolume(window.__prismVol);if(p&&p.playVideo)p.playVideo();}catch(e){}"
            + "  try{if(v){v.muted=false;v.play().catch(function(){});}}catch(e){}"
            + "  if(window.__prismFx&&window.__prismFx.ctx)try{window.__prismFx.ctx.resume().catch(function(){});}catch(e){}"
            + "};"
            + "window.__prismPause=function(){"
            + "  window.__prismWantPlay=false;window.__prismNudgeLeft=0;"
            + "  var p=getP(),v=getV();"
            + "  try{if(p&&p.pauseVideo)p.pauseVideo();}catch(e){}"
            + "  try{if(v)v.pause();}catch(e){}"
            + "};"
            + "window.__prismSeek=function(sec){"
            + "  window.__prismPendingSeek=0;"
            + "  var p=getP(),v=getV();"
            + "  try{if(p&&p.seekTo)p.seekTo(sec,true);else if(v)v.currentTime=sec;}catch(e){}"
            + "};"
            + "function fireEnded(){"
            + "  if(window.__prismEndedGen===window.__prismGen)return;"
            + "  window.__prismEndedGen=window.__prismGen;"
            + "  window.__prismWantPlay=false;"
            + "  var p=getP(),v=getV();"
            + "  try{if(p&&p.pauseVideo)p.pauseVideo();if(v)v.pause();}catch(e){}"
            + "  try{PrismYtm.onEnded(window.__prismGen);}catch(e){}"
            + "}"
            + "function hookVideo(v){"
            + "  if(!v||v.__prismEvents)return;"
            + "  v.__prismEvents=true;"
            + "  v.addEventListener('ended',function(){"
            + "    var p=getP();"
            + "    var ad=!!(p&&(p.classList.contains('ad-showing')||p.classList.contains('ad-interrupting')));"
            + "    if(!ad&&window.__prismSawTarget&&isFinite(v.duration)&&v.duration>5){fireEnded();}"
            + "  });"
            + "  v.addEventListener('pause',function(){"
            + "    if(window.__prismWantPlay&&!v.ended){logJs('video_pause ct='+Math.round(v.currentTime||0)+' rs='+v.readyState+' ns='+v.networkState);}"
            + "  });"
            + "  v.addEventListener('stalled',function(){if(window.__prismWantPlay)logJs('video_stalled ct='+Math.round(v.currentTime||0)+' rs='+v.readyState);});"
            + "  v.addEventListener('waiting',function(){if(window.__prismWantPlay)logJs('video_waiting ct='+Math.round(v.currentTime||0)+' rs='+v.readyState);});"
            + "  v.addEventListener('error',function(){var ec=v.error?v.error.code:0;logJs('video_error code='+ec+' ct='+Math.round(v.currentTime||0));});"
            + "}"
            + "function tick(){"
            + "  suppressMS();"
            + "  var p=getP(),v=getV();"
            + "  hookVideo(v);"
            + "  if(!p&&!v)return;"
            + "  if(window.__prismWantPlay&&dismissIdleDialog()){window.__prismPlay();}"
            + "  var ad=!!(p&&(p.classList.contains('ad-showing')||p.classList.contains('ad-interrupting')));"
            + "  var curVid='';"
            + "  try{if(p&&p.getVideoData)curVid=(p.getVideoData()&&p.getVideoData().video_id)||'';}catch(e){}"
            + "  var pState=-99,pDur=0,pCt=0;"
            + "  try{if(p&&p.getPlayerState)pState=p.getPlayerState();}catch(e){}"
            + "  try{if(p&&p.getDuration)pDur=p.getDuration()||0;}catch(e){}"
            + "  try{if(p&&p.getCurrentTime)pCt=p.getCurrentTime()||0;}catch(e){}"
            + "  var vDur=(v&&isFinite(v.duration))?v.duration:0;"
            + "  var vCt=(v&&isFinite(v.currentTime))?v.currentTime:0;"
            + "  var adRem=ad&&vDur>0?Math.max(0,Math.ceil(vDur-vCt)):0;"
            + "  var skipBtn=ad?document.querySelector('.ytp-skip-ad-button,.ytp-ad-skip-button,.ytp-ad-skip-button-modern'):null;"
            + "  var canSkip=!!(skipBtn&&skipBtn.offsetParent!==null&&!skipBtn.disabled);"
            + "  if(ad){"
            + "    window.__prismWasAd=true;"
            + "    if(window.__prismAdBlock){"
            + "      if(canSkip){try{skipBtn.click();}catch(e){}}"
            + "      try{if(v){v.muted=true;if(isFinite(vDur)&&vDur>0.5&&vCt<vDur-0.25){v.playbackRate=16;v.currentTime=Math.max(vCt,vDur-0.15);}}}catch(e){}"
            + "    }"
            + "  }else if(window.__prismWasAd){"
            + "    window.__prismWasAd=false;"
            + "    try{if(v){v.playbackRate=1;v.muted=false;v.volume=Math.max(0,Math.min(1,window.__prismVol/100));}}catch(e){}"
            + "    try{if(p&&p.unMute)p.unMute();if(p&&p.setVolume)p.setVolume(window.__prismVol);}catch(e){}"
            + "  }"
            + "  var target=window.__prismTargetVid;"
            + "  if(window.__prismWantPlay&&window.__prismNudgeLeft>0){"
            + "    if((v&&(v.paused||(!ad&&v.muted)))||pState===-1||pState===5||pState===2){"
            + "      try{if(!ad&&p&&p.unMute)p.unMute();if(!ad&&p&&p.setVolume)p.setVolume(window.__prismVol);if(p&&p.playVideo)p.playVideo();}catch(e){}"
            + "      try{if(v){if(!ad)v.muted=false;if(v.paused)v.play().catch(function(){});}}catch(e){}"
            + "      window.__prismNudgeLeft--;"
            + "    }else if(!ad&&v&&!v.paused&&vCt>0.15){"
            + "      window.__prismNudgeLeft=0;"
            + "      preferHighAudio(p);"
            + "    }"
            + "  }"
            + "  if(!ad&&target&&curVid===target){"
            + "    if((v&&!v.paused&&vCt>0.05)||pState===1||pCt>0.2){"
            + "      var firstStart=!window.__prismSawTarget;"
            + "      window.__prismSawTarget=true;"
            + "      if(firstStart){preferHighAudio(p);applyPan(true);}"
            + "      if(window.__prismPendingSeek>1){"
            + "        var sk=window.__prismPendingSeek;window.__prismPendingSeek=0;"
            + "        try{if(p&&p.seekTo)p.seekTo(sk,true);else if(v)v.currentTime=sk;}catch(e){}"
            + "      }"
            + "    }"
            + "  }"
            + "  if(!ad&&window.__prismSawTarget&&curVid&&target&&curVid!==target&&Date.now()>(window.__prismSwitchUntil||0)){"
            + "    fireEnded();return;"
            + "  }"
            + "  var dur=pDur>0?pDur:vDur;"
            + "  var ct=(!ad&&v&&isFinite(vCt)&&vCt>0)?vCt:((!ad&&pCt>0)?pCt:vCt);"
            + "  var playing=!!(v&&!v.paused&&!v.ended)||pState===1;"
            + "  if(!playing&&window.__prismWantPlay&&window.__prismErrGen!==window.__prismGen){"
            + "    var errMsg='';"
            + "    try{"
            + "      if(location.pathname.indexOf('music_premium')>=0||location.pathname.indexOf('/premium')===0){errMsg='YouTube Music Premium required in this region';}"
            + "      var er=document.querySelector('.ytp-error-content-wrap-reason,.ytp-error-content-wrap-subreason,.ytm-playability-error-supported-renderers');"
            + "      if(!errMsg&&er&&er.textContent&&er.textContent.trim().length>3){errMsg=er.textContent.trim();}"
            + "      if(!errMsg&&window.ytInitialPlayerResponse&&window.ytInitialPlayerResponse.playabilityStatus){"
            + "        var ps=window.ytInitialPlayerResponse.playabilityStatus;"
            + "        if(ps.status&&ps.status!=='OK'){errMsg=(ps.reason||ps.status||'');}"
            + "      }"
            + "    }catch(e){}"
            + "    if(errMsg){window.__prismErrGen=window.__prismGen;try{PrismYtm.onPlayError(window.__prismGen,errMsg);}catch(e){}}"
            + "  }"
            + "  if(!ad&&window.__prismSawTarget&&(pState===0||(v&&v.ended&&dur>5)||(dur>10&&ct>=dur-0.35&&playing))){"
            + "    fireEnded();return;"
            + "  }"
            + "  try{if(window.__prismFx)window.__prismFx.tick(p,v,curVid,ad);}catch(e){}"
            + "  try{"
            + "    if(PrismYtm.onStateEx)PrismYtm.onStateEx(window.__prismGen,playing,pState,Math.round(ct*1000),Math.round(dur*1000),ad,adRem,canSkip,!!document.hidden);"
            + "    else PrismYtm.onState(window.__prismGen,playing,Math.round(ct*1000),Math.round(dur*1000),ad,adRem,canSkip);"
            + "  }catch(e){}"
            + "}"
            + "window.__prismTick=tick;"
            + "setInterval(tick,500);"
            + "tick();"
            + "})();";

    static String sanitizeVideoId(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder(16);
        for (int i = 0; i < raw.length() && sb.length() < 16; i++) {
            char ch = raw.charAt(i);
            if ((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9') || ch == '-' || ch == '_') {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static boolean videoShown;
    private static String videoStyledFor = "";
    private static final android.graphics.Rect videoBox = new android.graphics.Rect();
    private static float videoRadius;

    /** A YouTube video upload (i.ytimg.com frame) rather than a song with album art (googleusercontent). */
    static boolean isVideoTrack(Player.Track t) {
        return t != null && t.art != null && t.art.contains("ytimg.com/vi");
    }

    /** Makes the player page show nothing but its <video>, filling the WebView (idempotent). */
    private static final String VIDEO_ONLY_JS = "(function(){var v=document.querySelector('video.html5-main-video')||document.querySelector('video');"
            + "if(!v)return 0;var s=document.getElementById('__prismv');"
            + "if(!s){s=document.createElement('style');s.id='__prismv';(document.head||document.documentElement).appendChild(s);}"
            + "s.textContent='html,body{background:#000!important;overflow:hidden!important}"
            + "video.html5-main-video{position:fixed!important;left:0!important;top:0!important;width:100vw!important;height:100vh!important;"
            + "object-fit:cover!important;z-index:2147483647!important;transform:none!important;background:#000!important;opacity:1!important;visibility:visible!important}';"
            + "for(var e=v.parentElement;e&&e!==document.documentElement;e=e.parentElement){"
            + "e.style.setProperty('transform','none','important');e.style.setProperty('filter','none','important');"
            + "e.style.setProperty('contain','none','important');e.style.setProperty('z-index','2147483647','important');"
            + "e.style.setProperty('opacity','1','important');e.style.setProperty('visibility','visible','important');}"
            + "return 1;})()";

    /**
     * Shows the hidden player WebView over the Now Playing cover while a video upload plays (it is decoding the
     * picture anyway), and shrinks it back to its 2dp, near-transparent spot otherwise. Called every Now Playing frame.
     */
    static void placeVideo(View np, android.graphics.RectF art, float radius, boolean open) {
        if (web == null || !(web.getParent() instanceof ViewGroup)) return;
        boolean want = open && Player.ytm() && isVideoTrack(Player.track) && art.width() > Ui.dp(48)
                && !activeVideoId.isEmpty();
        ViewGroup root = (ViewGroup) web.getParent();
        if (!want) {
            if (!videoShown) return;
            videoShown = false;
            web.setAlpha(0.01f);
            web.setTranslationX(0f);
            web.setTranslationY(0f);
            web.setClipToOutline(false);
            web.setOnTouchListener(null);
            ViewGroup.LayoutParams lp = web.getLayoutParams();
            if (lp != null && (lp.width != Ui.dp(2) || lp.height != Ui.dp(2))) { lp.width = Ui.dp(2); lp.height = Ui.dp(2); web.setLayoutParams(lp); }
            return;
        }
        if (!videoShown) {
            videoShown = true;
            // above Now Playing, under any menu opened later (added after it); no detach, so playback goes on
            root.bringChildToFront(web);
            web.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), videoRadius);
                }
            });
            web.setClipToOutline(true);
            // the picture is only a picture: taps and drags go to Now Playing (swipe down, double tap…), never the page
            web.setOnTouchListener((v, e) -> {
                android.view.MotionEvent c = android.view.MotionEvent.obtain(e);
                c.offsetLocation(v.getX() - np.getX(), v.getY() - np.getY());
                np.dispatchTouchEvent(c);
                c.recycle();
                return true;
            });
        }
        if (!activeVideoId.equals(videoStyledFor)) {
            videoStyledFor = activeVideoId;
            web.evaluateJavascript(VIDEO_ONLY_JS, r -> { if (!"1".equals(r)) videoStyledFor = ""; });
        }
        int w = Math.round(art.width()), h = Math.round(art.height());
        ViewGroup.LayoutParams lp = web.getLayoutParams();
        if (lp != null && (Math.abs(lp.width - w) > 1 || Math.abs(lp.height - h) > 1)) { lp.width = w; lp.height = h; web.setLayoutParams(lp); }
        web.setTranslationX(np.getX() + art.left);
        web.setTranslationY(np.getY() + art.top);
        if (videoRadius != radius) { videoRadius = radius; web.invalidateOutline(); }
        web.setAlpha(1f);
    }

    /** Re-attaches an already running YTM WebView into a newly created Activity (survives rotation / fold / unfold). */
    static void attachWeb(Activity a, ViewGroup root) {
        if (web == null || a == null || root == null) return;
        final boolean shouldResume = wantPlaying || SystemClock.elapsedRealtime() < preservePlayUntilMs;
        PlaybackLog.add("YTM", "attachWeb resume=" + shouldResume + " g=" + playGen);
        if (webCtx != null) webCtx.setBaseContext(a);
        if (web.getParent() instanceof ViewGroup) ((ViewGroup) web.getParent()).removeView(web);
        videoShown = false;
        videoStyledFor = "";
        web.setAlpha(0.01f);
        web.setTranslationX(0f);
        web.setTranslationY(0f);
        web.setClipToOutline(false);
        web.setOnTouchListener(null);
        root.addView(web, 0, new FrameLayout.LayoutParams(Ui.dp(2), Ui.dp(2)));
        try {
            web.onResume();
            web.resumeTimers();
        } catch (Throwable ignored) {}
        if (shouldResume && Player.ytm()) {
            wantPlaying = true;
            preservePlayUntilMs = SystemClock.elapsedRealtime() + 4000L;
            scheduleWatchdog();
            web.evaluateJavascript("window.__prismPlay&&window.__prismPlay();", null);
            final int g = playGen;
            Spotify.MAIN.postDelayed(() -> {
                if (g == playGen && wantPlaying && web != null) {
                    web.evaluateJavascript("window.__prismPlay&&window.__prismPlay();", null);
                }
            }, 260L);
            Spotify.MAIN.postDelayed(() -> {
                if (g == playGen && wantPlaying && web != null) {
                    web.evaluateJavascript("window.__prismPlay&&window.__prismPlay();", null);
                }
            }, 850L);
        }
    }

    /** Called when MainActivity enters background (screen off / app switch) so YtmWebView timers stay alive. */
    static void onActivityBackground() {
        if (!Player.ytm() || !wantPlaying) return;
        preservePlayUntilMs = SystemClock.elapsedRealtime() + 5000L;
        PlaybackLog.addAndFlush("ACT", "onPause ytm playing g=" + playGen + " pos=" + (Player.position() / 1000L) + "s");
        if (web != null) {
            try {
                web.onResume();
                web.resumeTimers();
                web.evaluateJavascript("window.__prismWantPlay=true;window.__prismNudgeLeft=Math.max(window.__prismNudgeLeft||0,12);", null);
            } catch (Throwable ignored) {}
        }
        scheduleWatchdog();
    }

    /** Detaches from a dying Activity without stopping playback (Recents swipe / fold / rotation). */
    static void detachWeb(Activity a) {
        if (web == null) return;
        boolean keepPlaying = wantPlaying || (Player.ytm() && Player.playing);
        PlaybackLog.addAndFlush("YTM", "detachWeb keep=" + keepPlaying + " g=" + playGen);
        if (keepPlaying) {
            wantPlaying = true;
            preservePlayUntilMs = SystemClock.elapsedRealtime() + 5000L;
            try {
                web.evaluateJavascript("window.__prismWantPlay=true;window.__prismNudgeLeft=24;", null);
            } catch (Throwable ignored) {}
        }
        if (webCtx != null && webCtx.getBaseContext() == a) webCtx.setBaseContext(a.getApplicationContext());
        if (web.getParent() instanceof ViewGroup && ((ViewGroup) web.getParent()).getContext() == a) {
            ((ViewGroup) web.getParent()).removeView(web);
        }
        if (keepPlaying) {
            try {
                web.onResume();
                web.resumeTimers();
            } catch (Throwable ignored) {}
            scheduleWatchdog();
        }
    }

    /** Clean system-initiated pause (e.g. headphones unplugged / ACTION_AUDIO_BECOMING_NOISY). */
    static void pauseFromSystem(String reason) {
        if (!isYtm(Player.track)) return;
        PlaybackLog.addAndFlush("YTM", "system pause: " + reason + " pos=" + (Player.position() / 1000L) + "s");
        wantPlaying = false;
        lastUserPauseMs = SystemClock.elapsedRealtime();
        unexpectedPauseCount = 0;
        Player.progress = Player.position();
        Player.playing = false;
        Player.stamp = SystemClock.elapsedRealtime();
        if (web != null) {
            try { web.evaluateJavascript("window.__prismPause&&window.__prismPause();", null); } catch (Throwable ignored) {}
        }
        sync();
    }

    /** Completely destroys the hidden WebView (used on sign-in/out cookie change or full shutdown when paused). */
    static void stopWeb() {
        webPageReady = false;
        stopWatchdog();
        if (web == null) return;
        try {
            if (web.getParent() instanceof ViewGroup) ((ViewGroup) web.getParent()).removeView(web);
            web.stopLoading();
            web.loadUrl("about:blank");
            web.destroy();
        } catch (Throwable ignored) {}
        web = null;
        webCtx = null;
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private static void ensureWeb() {
        Activity a = Player.activity;
        ViewGroup root = (a instanceof MainActivity) ? ((MainActivity) a).root : null;
        if (web != null) {
            if (a != null && root != null && web.getParent() != root) attachWeb(a, root);
            return;
        }
        Context base = a != null ? a : app;
        if (base == null) return;
        webCtx = new MutableContextWrapper(base);
        web = new YtmWebView(webCtx);
        WebSettings ws = web.getSettings();
        hardenWebSettings(ws);
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        // Save RAM & data: Prism renders artwork natively, so skip downloading thumbnails inside the hidden WebView
        ws.setBlockNetworkImage(true);
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            cm.setAcceptThirdPartyCookies(web, true);
        } catch (Throwable ignored) {}
        web.setWebViewClient(new WebViewClient() {
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view, android.webkit.WebResourceRequest request) {
                if (request != null && request.getUrl() != null && adBlockEnabled(app) && isAdUrl(request.getUrl().toString())) {
                    return new android.webkit.WebResourceResponse("text/plain", "utf-8", new java.io.ByteArrayInputStream(new byte[0]));
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest request) {
                if (request == null || request.getUrl() == null) return true;
                String u = request.getUrl().toString();
                // Block intent:// or external app-launch redirects; keep everything inside YouTube's official web player
                if (u.startsWith("https://m.youtube.com/") || u.startsWith("https://www.youtube.com/") || u.startsWith("https://music.youtube.com/")) {
                    return false;
                }
                return true;
            }

            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                if (view != web || url == null) return;
                if (url.contains("youtube.com")) {
                    try { view.evaluateJavascript(VISIBILITY_GUARD_JS, null); } catch (Throwable ignored) {}
                }
            }

            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (view != web || url == null) return;
                if (url.contains("youtube.com")) {
                    webPageReady = true;
                    injectBridgeAndSync(view);
                }
            }

            @Override public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                boolean crash = detail != null && detail.didCrash();
                PlaybackLog.addAndFlush("YTM", "renderProcessGone crash=" + crash + " want=" + wantPlaying + " pos=" + (Player.position() / 1000L) + "s");
                if (view == web) {
                    boolean shouldResume = wantPlaying && isYtm(Player.track);
                    long resumePos = Player.position();
                    webPageReady = false;
                    try {
                        if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
                        view.destroy();
                    } catch (Throwable ignored) {}
                    web = null;
                    webCtx = null;
                    if (shouldResume && !queue.isEmpty()) {
                        Spotify.MAIN.postDelayed(() -> {
                            if (wantPlaying && isYtm(Player.track)) start(resumePos);
                        }, 300L);
                    }
                }
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest r) {
                List<String> ok = new ArrayList<>();
                for (String res : r.getResources()) {
                    if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(res)) ok.add(res);
                }
                if (ok.isEmpty()) r.deny(); else r.grant(ok.toArray(new String[0]));
            }
        });
        web.addJavascriptInterface(new WebBridge(), "PrismYtm");
        try {
            web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        } catch (Throwable ignored) {}
        // Keep inside viewport at 2dp x 2dp behind the opaque backdrop so Chromium never throttles MSE audio timers
        web.setAlpha(0.01f);
        web.setTranslationX(0f);
        web.setClickable(false);
        web.setFocusable(false);
        if (root != null) {
            root.addView(web, 0, new FrameLayout.LayoutParams(Ui.dp(2), Ui.dp(2)));
        }
    }

    private static void injectBridgeAndSync(WebView view) {
        if (view == null) return;
        final String vid = sanitizeVideoId(activeVideoId);
        final int g = playGen;
        final double sk = pendingSeekSec;
        final boolean wp = wantPlaying;
        final boolean ab = adBlockEnabled(app);
        // the page may have been reloaded (a fresh chain) or only moved to the next song (the same chain):
        // either way it says again where it stands
        view.evaluateJavascript(fxJs() + BRIDGE_JS
                + "window.__prismSetAdBlock&&window.__prismSetAdBlock(" + ab + ");"
                + "window.__prismSyncTarget&&window.__prismSyncTarget('" + vid + "'," + sk + "," + g + "," + wp + ");"
                + "window.__prismFx&&window.__prismFx.resend();", null);
        applyChannelBalance();
    }

    private static String fxJsCache;
    /** How much later than the player's clock the sound is heard because of the equalizer's chain (ms). */
    static volatile int fxLatencyMs;

    /** The equalizer's processing chain for the web player (res/raw/ytm_fx.js). */
    private static String fxJs() {
        if (fxJsCache != null) return fxJsCache;
        if (app == null) return "";
        try (java.io.InputStream in = app.getResources().openRawResource(R.raw.ytm_fx)) {
            fxJsCache = Spotify.read(in) + "\n";
        } catch (Exception e) {
            fxJsCache = "";
        }
        return fxJsCache;
    }

    /** Hands the equalizer settings to the web player's processing chain. */
    static void setFx(String json) {
        Spotify.MAIN.post(() -> {
            if (web != null) web.evaluateJavascript("window.__prismFx&&window.__prismFx.set(" + json + ");", null);
        });
    }

    static void syncAdBlock() {
        final boolean ab = adBlockEnabled(app);
        Spotify.MAIN.post(() -> {
            if (web != null) {
                web.evaluateJavascript("window.__prismSetAdBlock&&window.__prismSetAdBlock(" + ab + ");", null);
            }
        });
    }

    static void skipAd() {
        Spotify.MAIN.post(() -> {
            if (web != null) {
                web.evaluateJavascript("window.__prismSkipAd&&window.__prismSkipAd();", null);
            }
        });
    }

    static final class WebBridge {
        @JavascriptInterface public void onState(int gen, boolean isPlaying, long posMs, long durMs, boolean adShowing, int adRemainSec, boolean adSkippable) {
            Spotify.MAIN.post(() -> handleWebState(gen, isPlaying, isPlaying ? 1 : 2, posMs, durMs, adShowing, adRemainSec, adSkippable, false));
        }

        @JavascriptInterface public void onStateEx(int gen, boolean isPlaying, int pState, long posMs, long durMs, boolean adShowing, int adRemainSec, boolean adSkippable, boolean docHidden) {
            Spotify.MAIN.post(() -> handleWebState(gen, isPlaying, pState, posMs, durMs, adShowing, adRemainSec, adSkippable, docHidden));
        }

        @JavascriptInterface public void onLog(String msg) {
            if (msg != null && !msg.isEmpty()) PlaybackLog.add("YTM-JS", msg);
        }

        @JavascriptInterface public void onEnded(int gen) {
            Spotify.MAIN.post(() -> handleWebEnded(gen));
        }

        @JavascriptInterface public void onPlayError(int gen, String reason) {
            Spotify.MAIN.post(() -> handleWebError(gen, reason));
        }

        /** The equalizer's chain hooked on ("on") or could not be ("drm", "fail", "none"). */
        @JavascriptInterface public void onFx(String state) {
            SoundFx.webState = state == null ? "" : state;
            Spotify.MAIN.post(Player::notifyAll0);
        }

        /** Extra delay of the equalizer's chain before the sound is heard (ms); lyrics wait that much. */
        @JavascriptInterface public void onLatency(int ms) {
            fxLatencyMs = Math.max(0, Math.min(1000, ms));
        }

        /** YouTube's loudness for this song and the level change applied (dB). */
        @JavascriptInterface public void onLoud(String vid, double db, double applied) {
            SoundFx.loudVid = vid == null ? "" : vid;
            SoundFx.loudDb = (float) db;
            SoundFx.loudApplied = (float) applied;
            Spotify.MAIN.post(Player::notifyAll0);
        }
    }

    private static boolean isExternalAudioInterrupt() {
        if (testExternalAudioActive) return true;
        if (app == null) return false;
        try {
            android.media.AudioManager am = (android.media.AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;
            int mode = am.getMode();
            if (mode == android.media.AudioManager.MODE_IN_CALL
                    || mode == android.media.AudioManager.MODE_IN_COMMUNICATION
                    || mode == android.media.AudioManager.MODE_RINGTONE) {
                return true;
            }
            // When our own WebView video is paused, musicActive == true indicates another media app holds audio output
            return am.isMusicActive();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void reloadAtPosition(int gen, long posMs, String reason) {
        if (gen != playGen || web == null || !wantPlaying) return;
        String vid = sanitizeVideoId(activeVideoId);
        if (vid.isEmpty()) return;
        stallReloadCount++;
        unexpectedPauseCount = 0;
        long now = SystemClock.elapsedRealtime();
        loadStampMs = now;
        lastProgressWallMs = now;
        lastStateTickMs = now;
        everStartedGen = -1;
        pendingSeekSec = Math.max(0L, posMs) / 1000.0;
        webPageReady = false;
        PlaybackLog.addAndFlush("YTM", reason + " -> reload #" + stallReloadCount + " vid=" + vid + " at " + (posMs / 1000L) + "s");
        try {
            web.onResume();
            web.resumeTimers();
            web.loadUrl("https://m.youtube.com/watch?v=" + vid);
        } catch (Throwable ignored) {}
    }

    private static final Runnable WATCHDOG = new Runnable() {
        @Override public void run() {
            if (!wantPlaying || !isYtm(Player.track) || web == null) {
                watchdogRunning = false;
                return;
            }
            long now = SystemClock.elapsedRealtime();
            long tickGap = lastStateTickMs > 0 ? now - lastStateTickMs : 0L;
            if (tickGap > 7000L) {
                if (now - lastWatchdogNudgeMs > 4500L) {
                    lastWatchdogNudgeMs = now;
                    PlaybackLog.addAndFlush("YTM", "watchdog: JS silent " + (tickGap / 1000L) + "s -> wake WebView");
                    try {
                        web.onResume();
                        web.resumeTimers();
                        web.evaluateJavascript("window.__prismTick&&window.__prismTick();window.__prismWantPlay&&window.__prismPlay&&window.__prismPlay();", null);
                    } catch (Throwable ignored) {}
                }
                if (tickGap > 18000L && stallReloadCount < 2) {
                    reloadAtPosition(playGen, Player.position(), "watchdog JS frozen " + (tickGap / 1000L) + "s");
                }
            } else if (everStartedGen == playGen && !Player.adPlaying && lastProgressWallMs > 0) {
                long stallMs = now - lastProgressWallMs;
                if (stallMs > 22000L && stallReloadCount < 2) {
                    long seekPos = lastObservedPosMs >= 0 ? lastObservedPosMs : Player.position();
                    reloadAtPosition(playGen, seekPos, "watchdog stalled " + (stallMs / 1000L) + "s");
                } else if (stallMs > 12000L && now - lastWatchdogNudgeMs > 5000L) {
                    lastWatchdogNudgeMs = now;
                    PlaybackLog.addAndFlush("YTM", "watchdog: progress stalled " + (stallMs / 1000L) + "s at " + (lastObservedPosMs / 1000L) + "s pState=" + lastPState + " -> nudge");
                    try {
                        web.onResume();
                        web.resumeTimers();
                        web.evaluateJavascript("window.__prismPlay&&window.__prismPlay();", null);
                    } catch (Throwable ignored) {}
                }
            }
            Spotify.MAIN.postDelayed(this, 5000L);
        }
    };

    private static void scheduleWatchdog() {
        if (watchdogRunning || testFixtures != null) return;
        watchdogRunning = true;
        Spotify.MAIN.removeCallbacks(WATCHDOG);
        Spotify.MAIN.postDelayed(WATCHDOG, 5000L);
    }

    private static void stopWatchdog() {
        watchdogRunning = false;
        Spotify.MAIN.removeCallbacks(WATCHDOG);
    }

    /** Handles YouTube player error / geo-block reported from YtmWebView, diagnosing KR IP accurately. */
    static void handleWebError(int gen, String reason) {
        if (gen != playGen || !isYtm(Player.track)) return;
        Listen.onError();
        final String msg = reason == null ? "" : reason.trim();
        PlaybackLog.addAndFlush("YTM", "playError g=" + gen + " msg=" + msg);
        YtmVpn.diagnosePlaybackFailure(app, msg, krBlocked -> {
            if (gen != playGen) return;
            if (krBlocked) {
                wantPlaying = false;
                stopWatchdog();
                Player.playing = false;
                Player.notifyAll0();
                if (Player.activity != null) {
                    YtmVpn.showKoreaIpDialog(Player.activity, msg, () -> start(0));
                } else {
                    Player.toast(R.string.ytm_kr_block_title);
                }
            }
        });
    }

    /** Convenience overload for tests and callers without ad countdown metadata. */
    static void handleWebState(int gen, boolean isPlaying, long posMs, long durMs, boolean adShowing) {
        handleWebState(gen, isPlaying, isPlaying ? 1 : 2, posMs, durMs, adShowing, 0, false, false);
    }

    /** Package-visible state handler (also directly exercised by Robolectric regression tests). */
    static void handleWebState(int gen, boolean isPlaying, long posMs, long durMs, boolean adShowing, int adRemainSec, boolean adSkippable) {
        handleWebState(gen, isPlaying, isPlaying ? 1 : 2, posMs, durMs, adShowing, adRemainSec, adSkippable, false);
    }

    /** Full state handler distinguishing YouTube buffering (pState=3) vs unexpected pause (pState=2). */
    static void handleWebState(int gen, boolean isPlaying, int pState, long posMs, long durMs, boolean adShowing, int adRemainSec, boolean adSkippable, boolean docHidden) {
        if (gen != playGen || !isYtm(Player.track)) return;
        long now = SystemClock.elapsedRealtime();
        lastStateTickMs = now;
        int prevPState = lastPState;
        lastPState = pState;

        boolean adChanged = (Player.adPlaying != adShowing)
                || (adShowing && (Player.adRemainSec != Math.max(0, adRemainSec) || Player.adSkippable != adSkippable));
        Player.adPlaying = adShowing;
        Player.adRemainSec = adShowing ? Math.max(0, adRemainSec) : 0;
        Player.adSkippable = adShowing && adSkippable;
        if (!adShowing && durMs > 1000L && Player.track != null) {
            Player.track.duration = durMs;
            Player.track.durationGuessed = false;
        }
        if (adShowing) {
            lastProgressWallMs = now;
            if (adChanged) {
                Player.notifyAll0();
                if (app != null) LocalMusic.PlaybackService.update(app);
            }
            return;
        }
        if (posMs >= 0 && (lastObservedPosMs < 0 || Math.abs(posMs - lastObservedPosMs) >= 300L)) {
            lastObservedPosMs = posMs;
            lastProgressWallMs = now;
        }
        if (isPlaying && posMs > 100L) {
            if (everStartedGen != gen) {
                everStartedGen = gen;
                PlaybackLog.add("YTM", "started g=" + gen + " pos=" + (posMs / 1000L) + "s dur=" + (durMs / 1000L) + "s");
                if (app != null) LocalMusic.PlaybackService.claimControl(app);
                applyChannelBalance();
            }
            if (unexpectedPauseCount > 0) {
                PlaybackLog.addAndFlush("YTM", "auto-resume succeeded after " + unexpectedPauseCount + " tries");
                unexpectedPauseCount = 0;
            }
        }
        // Ignore brief stale playing=true ticks immediately after an explicit user pause
        if (!wantPlaying && isPlaying && now - lastUserPauseMs < 1500L) {
            return;
        }
        boolean preserving = now < preservePlayUntilMs && wantPlaying;
        if (preserving && !isPlaying) {
            if (web != null && now - lastPreserveNudgeMs >= 900L) {
                lastPreserveNudgeMs = now;
                web.evaluateJavascript("window.__prismPlay&&window.__prismPlay();", null);
            }
            if (!Player.playing) { Player.playing = true; Player.notifyAll0(); }
            return;
        }

        // Never drop wantPlaying / WakeLock / ForegroundService while YouTube is buffering (pState=3)
        boolean buffering = (pState == 3);
        if (buffering && wantPlaying) {
            if (prevPState != 3) {
                PlaybackLog.add("YTM", "buffering g=" + gen + " pos=" + (posMs / 1000L) + "s");
            }
            long prevPos = Player.position();
            boolean changed = adChanged || !Player.playing || (posMs >= 0 && Math.abs(posMs - prevPos) > 1200L);
            Player.playing = true;
            if (posMs >= 0) {
                Player.progress = posMs;
                Player.stamp = now;
            }
            if (changed) {
                Player.notifyAll0();
                if (app != null) LocalMusic.PlaybackService.update(app);
            }
            return;
        }

        boolean newPlaying;
        if (!isPlaying && wantPlaying) {
            if (everStartedGen != gen && now - loadStampMs <= 26000L) {
                // Still within initial load + safety-reload grace window
                newPlaying = true;
            } else if (isExternalAudioInterrupt()) {
                // Phone call or another media app took audio output: yield cleanly
                PlaybackLog.addAndFlush("YTM", "external audio interrupt -> yield pause pos=" + (posMs / 1000L) + "s");
                wantPlaying = false;
                unexpectedPauseCount = 0;
                stopWatchdog();
                newPlaying = false;
            } else {
                // Spurious WebView/YouTube pause in background: attempt bounded auto-resume before giving up
                if (lastResumeAttemptMs == 0L || now - lastResumeAttemptMs >= 1400L) {
                    unexpectedPauseCount++;
                    lastResumeAttemptMs = now;
                    if (unexpectedPauseCount <= 3) {
                        PlaybackLog.addAndFlush("YTM", "unexpected pause pState=" + pState + " pos=" + (posMs / 1000L)
                                + "s hidden=" + docHidden + " -> auto-resume #" + unexpectedPauseCount);
                        if (web != null) {
                            try {
                                web.onResume();
                                web.resumeTimers();
                                web.evaluateJavascript("window.__prismPlay&&window.__prismPlay();", null);
                            } catch (Throwable ignored) {}
                        }
                    } else if (web != null && stallReloadCount < 1) {
                        reloadAtPosition(gen, posMs >= 0 ? posMs : Player.position(), "auto-resume exhausted");
                    }
                }
                if (unexpectedPauseCount <= 3 || (web != null && stallReloadCount == 1 && everStartedGen != gen)) {
                    newPlaying = true;
                } else {
                    PlaybackLog.addAndFlush("YTM", "pause persisted after recovery -> stopped pos=" + (posMs / 1000L) + "s");
                    wantPlaying = false;
                    unexpectedPauseCount = 0;
                    stopWatchdog();
                    newPlaying = false;
                }
            }
        } else {
            newPlaying = isPlaying;
        }

        long prevPos = Player.position();
        boolean changed = adChanged || (newPlaying != Player.playing) || (posMs >= 0 && Math.abs(posMs - prevPos) > 1200L);
        Player.playing = newPlaying;
        if (posMs >= 0) {
            Player.progress = posMs;
            Player.stamp = now;
        }
        if (changed) {
            Player.notifyAll0();
            if (app != null) LocalMusic.PlaybackService.update(app);
        }
    }

    /** Package-visible track-end handler (advances Prism queue / repeat instead of YouTube's own autoplay). */
    static void handleWebEnded(int gen) {
        if (gen != playGen || endedHandledGen == gen || !isYtm(Player.track)) return;
        endedHandledGen = gen;
        PlaybackLog.add("YTM", "ended g=" + gen + " idx=" + index + "/" + queue.size());
        onComplete();
    }

    static void play(List<Player.Track> list, int idx, String sourceTitle) {
        play(list, idx, null, sourceTitle);
    }

    static void play(List<Player.Track> list, int idx, String sourceUri, String sourceTitle) {
        if (list == null || list.isEmpty()) return;
        UnifiedPlaylist.clearActive();
        if (!Player.local() && !Player.ytm() && Player.playing && Spotify.loggedIn()) {
            Spotify.send("PUT", "/me/player/pause", null, null);
        }
        LocalMusic.stopForOther();
        Player.playingSourceUri = (sourceUri != null && !sourceUri.isEmpty()) ? sourceUri : "ytm:queue";
        Player.playingSourceTitle = (sourceTitle == null || sourceTitle.isEmpty()) ? "YouTube Music" : sourceTitle;
        radioCont = "";
        radioGen++;
        radioLoading = false;
        radioSeed = null;
        radioSeen.clear();
        original.clear();
        original.addAll(list);
        queue.clear();
        queue.addAll(list);
        index = Math.max(0, Math.min(idx, list.size() - 1));
        if (Player.shuffle) shuffleRest();
        start(0);
    }

    // ---------------------------------------------------------------- Radio (Spotify-style seed-anchored digging)
    /** Continuation of the running radio ("" = none yet: the next top-up starts a radio from the seed song). */
    private static String radioCont = "";
    private static int radioGen;
    private static boolean radioLoading;
    /** Anchored seed profile for the running radio session (prevents multi-hop drift into off-scene tracks). */
    private static RadioDigging.SeedProfile radioSeed;
    /** Ids (incl. video twins) and title|artist keys already in this queue. */
    private static final java.util.Set<String> radioSeen = new java.util.HashSet<>();

    /**
     * Like Spotify Song Radio: a tapped song starts a seed-anchored digging queue built from market-clean automix,
     * Watch-Next Related songs/artists ({@code MPTRt}), and 2-hop "Fans also like" peer-artist mining.
     */
    static void playRadio(Player.Track seed, String sourceTitle) {
        if (seed == null) return;
        List<Player.Track> one = new ArrayList<>();
        one.add(seed);
        String title = app == null ? sourceTitle : app.getString(R.string.ytm_radio_of, seed.name);
        play(one, 0, "ytm:radio:" + sanitizeVideoId(videoIdOf(seed.uri)), title);
        topUpQueue();
    }

    /** Keeps the queue going with seed-coherent discoveries (Spotify-style digging instead of regional chart drift). */
    private static void topUpQueue() {
        if (radioLoading || queue.isEmpty() || testFixtures != null) return;
        if (index < queue.size() - 3) return;
        if ("context".equals(Player.repeat) && !String.valueOf(Player.playingSourceUri).startsWith("ytm:radio:")) return;
        if (app != null && !Settings.pref(app, "autoplay", true) && !String.valueOf(Player.playingSourceUri).startsWith("ytm:radio:")) return;
        final Player.Track anchorTrack = radioSeed != null ? radioSeed.seed : queue.get(queue.size() - 1);
        final String vid = sanitizeVideoId(videoIdOf(anchorTrack.uri));
        if (vid.isEmpty()) return;
        final String cont = radioCont;
        final int gen = radioGen;
        if (radioSeed == null) {
            String sg = null;
            try {
                List<String> ps = splitArtists(anchorTrack.artist);
                if (!ps.isEmpty()) sg = RecapMeta.genre(ps.get(0));
            } catch (Throwable ignored) {}
            radioSeed = RadioDigging.profileOf(anchorTrack, sg);
        }
        final RadioDigging.SeedProfile seedProf = radioSeed;
        final boolean firstBatch = cont.isEmpty();
        radioLoading = true;
        IO.execute(() -> {
            java.util.LinkedHashMap<String, RadioDigging.Candidate> pool = new java.util.LinkedHashMap<>();
            java.util.Set<String> aka = new java.util.HashSet<>();
            String next = "";
            loadFamiliar();
            final String gl = seedProf.marketGl();
            final String hl = seedProf.marketHl();
            final boolean isSignedIn = signedIn(app);
            // Always send auth when signed in (unauthenticated YTM fails or drops ATV radio on Korea IPs);
            // RadioDigging.score() already hard-guards against K-pop/Hangul drift on Western seeds!
            final boolean useAuth = isSignedIn;

            // 1) Fetch seed-market RDAMVM radio; retry plain RDAMVM if discovery-tuned call yields 0 tracks
            java.util.concurrent.Future<JSONObject> fNext = IO.submit(() -> {
                try {
                    JSONObject req = new JSONObject().put("context", webRemixContext(gl, hl));
                    if (!cont.isEmpty()) req.put("continuation", cont);
                    else req.put("videoId", vid).put("playlistId", "RDAMVM" + vid).put("isAudioOnly", true)
                            .put("enablePersistentPlaylistPanel", true).put("tunerSettingValue", "AUTOMIX_SETTING_DISCOVERY");
                    JSONObject r = postJson(API_BASE + "next?prettyPrint=false", req, null, useAuth);
                    if (r == null && useAuth) r = postJson(API_BASE + "next?prettyPrint=false", req, null, false);
                    return r;
                } catch (Exception e) { return null; }
            });

            // 2) On first batch, browse seed artist page AND fetch Deezer's sonic related-artist graph in parallel!
            String knownArtistId = seedProf.seed != null && seedProf.seed.artistUri != null && seedProf.seed.artistUri.startsWith("ytm:browse:")
                    ? normalizeArtistBrowseId(seedProf.seed.artistUri.substring(11)) : "";
            final String initialArtistId = knownArtistId;
            java.util.concurrent.Future<Map<String, String>> fSeedPeers = firstBatch && initialArtistId.startsWith("UC")
                    ? IO.submit(() -> fetchArtistPeersOnlySync(initialArtistId, gl, hl, useAuth)) : null;
            String seedPrimaryDisplay = "";
            if (seedProf.seed != null && seedProf.seed.artist != null) {
                List<String> sp = splitArtists(seedProf.seed.artist);
                if (!sp.isEmpty()) seedPrimaryDisplay = sp.get(0);
            }
            final String seedArtistForGraph = seedPrimaryDisplay;
            java.util.concurrent.Future<List<String>> fDeezerPeers = firstBatch && !seedArtistForGraph.isEmpty()
                    ? IO.submit(() -> RadioDigging.fetchDeezerRelatedArtistsSync(seedArtistForGraph)) : null;

            JSONObject nextRes = null;
            try { nextRes = fNext.get(10, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) {}
            List<Player.Track> radioList = new ArrayList<>();
            if (nextRes != null) {
                parseRadio(nextRes, radioList, aka);
                next = radioContinuation(nextRes);
            }
            // Fallback: if discovery RDAMVM returned 0 tracks, retry plain RDAMVM!
            if (radioList.isEmpty() && cont.isEmpty()) {
                try {
                    JSONObject req2 = new JSONObject()
                            .put("context", webRemixContext(gl, hl))
                            .put("videoId", vid)
                            .put("playlistId", "RDAMVM" + vid)
                            .put("enablePersistentPlaylistPanel", true);
                    JSONObject r2 = postJson(API_BASE + "next?prettyPrint=false", req2, null, useAuth);
                    if (r2 == null && useAuth) r2 = postJson(API_BASE + "next?prettyPrint=false", req2, null, false);
                    if (r2 != null) {
                        parseRadio(r2, radioList, aka);
                        if (next.isEmpty()) next = radioContinuation(r2);
                        if (nextRes == null) nextRes = r2;
                    }
                } catch (Exception ignored) {}
            }
            for (int i = 0; i < radioList.size(); i++) addDiggingCandidate(pool, radioList.get(i), RadioDigging.SRC_RADIO, i);

            // If search track lacked artistUri, extract the artist UC... browseId from /next's selected row so 2-hop digging fires!
            if (firstBatch && !knownArtistId.startsWith("UC") && nextRes != null) {
                knownArtistId = extractSelectedArtistBrowseId(nextRes);
                if (knownArtistId.startsWith("UC")) {
                    Map<String, String> latePeers = fetchArtistPeersOnlySync(knownArtistId, gl, hl, useAuth);
                    registerCompatiblePeers(seedProf, latePeers);
                }
            }

            // 3) First batch: mine Watch-Next Related tab (MPTRt...) for direct similar songs & similar artists
            if (firstBatch && nextRes != null) {
                String relBid = findBrowseIdPrefix(nextRes, "MPTRt");
                if (relBid != null && !relBid.isEmpty()) {
                    List<Player.Track> relTracks = new ArrayList<>();
                    Map<String, String> relArtists = new java.util.LinkedHashMap<>();
                    fetchRelatedTabSync(relBid, gl, hl, useAuth, relTracks, relArtists);
                    for (int i = 0; i < relTracks.size(); i++) addDiggingCandidate(pool, relTracks.get(i), RadioDigging.SRC_RELATED, i);
                    registerCompatiblePeers(seedProf, relArtists);
                }
            }
            if (fSeedPeers != null) {
                try {
                    Map<String, String> peers = fSeedPeers.get(6, java.util.concurrent.TimeUnit.SECONDS);
                    registerCompatiblePeers(seedProf, peers);
                } catch (Exception ignored) {}
            }
            if (fDeezerPeers != null) {
                try {
                    List<String> dPeers = fDeezerPeers.get(1500, java.util.concurrent.TimeUnit.MILLISECONDS);
                    if (dPeers != null && !dPeers.isEmpty()) {
                        Map<String, String> dm = new java.util.LinkedHashMap<>();
                        for (int i = 0; i < dPeers.size(); i++) dm.put("dz:" + i, dPeers.get(i));
                        registerCompatiblePeers(seedProf, dm);
                    }
                } catch (Exception ignored) {}
            }

            // For Classical radio, guarantee a rich classical composer neighborhood (Debussy, Ravel, Chopin, Fauré, Liszt…)
            if (seedProf.scene == RadioDigging.Scene.CLASSICAL) {
                synchronized (seedProf) {
                    if (seedProf.peerArtistIds.size() + seedProf.peerArtistRawNames.size() < 4) {
                        Map<String, String> clsMap = new java.util.LinkedHashMap<>();
                        List<String> defaults = RadioDigging.defaultClassicalPeers(seedProf.primaryArtistNorm);
                        for (int i = 0; i < defaults.size(); i++) clsMap.put("cls:" + i, defaults.get(i));
                        registerCompatiblePeers(seedProf, clsMap);
                    }
                }
            }

            // 4) 2-hop Spotify Digging: pull tracks from up to 3 scene-compatible peer artists ("Fans also like" + Deezer graph)
            List<String> toMineIds = new ArrayList<>();
            List<String> toMineNames = new ArrayList<>();
            synchronized (seedProf) {
                while (toMineIds.size() < 3 && seedProf.peerCursor < seedProf.peerArtistIds.size()) {
                    toMineIds.add(seedProf.peerArtistIds.get(seedProf.peerCursor++));
                }
                while (toMineIds.size() + toMineNames.size() < 3 && seedProf.rawPeerCursor < seedProf.peerArtistRawNames.size()) {
                    toMineNames.add(seedProf.peerArtistRawNames.get(seedProf.rawPeerCursor++));
                }
            }
            final boolean isClassicalSeed = seedProf.scene == RadioDigging.Scene.CLASSICAL;
            if (!toMineIds.isEmpty() || !toMineNames.isEmpty()) {
                List<java.util.concurrent.Future<List<Player.Track>>> fPeers = new ArrayList<>();
                for (String pid : toMineIds) fPeers.add(IO.submit(() -> fetchArtistTopTracksSync(pid, gl, hl, useAuth, 6)));
                for (String pName : toMineNames) fPeers.add(IO.submit(() -> searchPeerArtistSongsSync(pName, gl, hl, useAuth, 4, isClassicalSeed)));
                for (java.util.concurrent.Future<List<Player.Track>> fp : fPeers) {
                    try {
                        List<Player.Track> pt = fp.get(6, java.util.concurrent.TimeUnit.SECONDS);
                        if (pt != null) for (int i = 0; i < pt.size(); i++) addDiggingCandidate(pool, pt.get(i), RadioDigging.SRC_PEER_ARTIST, i);
                    } catch (Exception ignored) {}
                }
            }

            // 5) Thin-pool safety net: if radio + related + peers returned fewer than 4 candidates, pull seed artist's other top songs
            if (pool.size() < 4 && knownArtistId.startsWith("UC")) {
                List<Player.Track> sameArtist = fetchArtistTopTracksSync(knownArtistId, gl, hl, useAuth, 8);
                for (int i = 0; i < sameArtist.size(); i++) addDiggingCandidate(pool, sameArtist.get(i), RadioDigging.SRC_RELATED, i + 4);
            }

            final List<RadioDigging.Candidate> rawCandidates = new ArrayList<>(pool.values());
            final String nextCont = next;
            final String seedCleanTitle = cleanNormTitle(anchorTrack.name);
            Spotify.MAIN.post(() -> {
                radioLoading = false;
                if (gen != radioGen) return;     // the user started something else meanwhile
                radioCont = nextCont;
                radioSeen.addAll(aka);
                for (Player.Track q : queue) { if (q.id != null) radioSeen.add(q.id); radioSeen.add(songKey(q)); }
                for (Player.Track q : queue) radioSeen.add(titleKey(q));
                radioSeen.remove("");

                List<RadioDigging.Candidate> deduped = new ArrayList<>();
                for (RadioDigging.Candidate c : rawCandidates) {
                    Player.Track t = c.track;
                    if (t == null || t.id == null || radioSeen.contains(t.id)
                            || radioSeen.contains(songKey(t)) || radioSeen.contains(titleKey(t))) continue;
                    // Never queue another song/cover with the exact same clean title as the seed song!
                    if (!seedCleanTitle.isEmpty() && seedCleanTitle.equals(cleanNormTitle(t.name))) continue;
                    deduped.add(c);
                }
                List<Player.Track> picked = RadioDigging.rankAndSequence(
                        seedProf,
                        deduped,
                        art -> {
                            try {
                                List<String> ps = splitArtists(art);
                                return ps.isEmpty() ? null : RecapMeta.genre(ps.get(0));
                            } catch (Throwable ignored) { return null; }
                        },
                        YouTubeMusic::isFamiliar,
                        16,
                        FRESH_PER_KNOWN);

                int added = 0;
                for (Player.Track t : picked) {
                    if (t.id == null || radioSeen.contains(t.id) || radioSeen.contains(songKey(t)) || radioSeen.contains(titleKey(t))) continue;
                    radioSeen.add(t.id);
                    if (!songKey(t).isEmpty()) radioSeen.add(songKey(t));
                    if (!titleKey(t).isEmpty()) radioSeen.add(titleKey(t));
                    queue.add(t);
                    original.add(t);
                    added++;
                }
                if (added > 0) { for (Runnable r : new ArrayList<>(Player.queueListeners)) r.run(); Player.notifyAll0(); }
            });
        });
    }

    /** Normalized song title stripped of parentheticals/tags, used to prevent same-title cover dupes in radio. */
    static String cleanNormTitle(String title) {
        if (title == null) return "";
        String t = title.replaceAll("\\([^)]*\\)|\\[[^]]*]", "").trim();
        return normName(t);
    }

    /** Extracts the primary artist's {@code UC...} browseId from the selected track row of a {@code /next} response. */
    private static String extractSelectedArtistBrowseId(JSONObject nextRes) {
        try {
            List<JSONObject> rows = new ArrayList<>();
            collectRadioRows(nextRes, rows, null);
            for (JSONObject r : rows) {
                if (!r.optBoolean("selected", false)) continue;
                JSONObject lb = r.optJSONObject("longBylineText");
                JSONArray runs = lb == null ? null : lb.optJSONArray("runs");
                if (runs == null) continue;
                for (int i = 0; i < runs.length(); i++) {
                    JSONObject run = runs.optJSONObject(i);
                    JSONObject nav = run == null ? null : run.optJSONObject("navigationEndpoint");
                    JSONObject be = nav == null ? null : nav.optJSONObject("browseEndpoint");
                    if (be == null) continue;
                    String bid = normalizeArtistBrowseId(be.optString("browseId", ""));
                    if (bid.startsWith("UC")) return bid;
                }
            }
        } catch (Exception ignored) {}
        return "";
    }

    private static void addDiggingCandidate(Map<String, RadioDigging.Candidate> pool, Player.Track t, int srcFlag, int rankHint) {
        if (t == null || t.id == null || t.name == null || t.name.isEmpty()) return;
        String key = songKey(t);
        if (key.isEmpty()) key = t.id;
        RadioDigging.Candidate prev = pool.get(key);
        if (prev != null) {
            prev.sources |= srcFlag;
            if (rankHint < prev.rankHint) prev.rankHint = rankHint;
        } else {
            pool.put(key, new RadioDigging.Candidate(t, srcFlag, rankHint));
        }
    }

    private static void registerCompatiblePeers(RadioDigging.SeedProfile seed, Map<String, String> peers) {
        if (seed == null || peers == null || peers.isEmpty()) return;
        synchronized (seed) {
            for (Map.Entry<String, String> e : peers.entrySet()) {
                String bid = normalizeArtistBrowseId(e.getKey());
                String name = e.getValue();
                if (name == null || name.isEmpty()) continue;
                String g = null;
                try { g = RecapMeta.genre(name); } catch (Throwable ignored) {}
                if (!RadioDigging.peerCompatible(seed, name, g)) continue;
                String nn = RadioDigging.norm(name);
                if (!nn.isEmpty() && !nn.equals(seed.primaryArtistNorm)) {
                    boolean addedNew = seed.peerArtistNames.add(nn);
                    if (addedNew && seed.peerArtistRawNames.size() < 16) {
                        seed.peerArtistRawNames.add(name);
                    }
                }
                if (bid.startsWith("UC") && !seed.peerArtistIds.contains(bid) && seed.peerArtistIds.size() < 16) {
                    seed.peerArtistIds.add(bid);
                }
            }
        }
    }

    /** Browses Watch-Next Related tab ({@code MPTRt...}) to collect similar songs & similar artists. */
    private static void fetchRelatedTabSync(String relBrowseId, String gl, String hl, boolean useAuth,
                                            List<Player.Track> outTracks, Map<String, String> outArtists) {
        try {
            JSONObject req = new JSONObject().put("context", webRemixContext(gl, hl)).put("browseId", relBrowseId);
            JSONObject res = postJsonOnce(API_BASE + "browse?prettyPrint=false", req, null, useAuth);
            if (res == null && useAuth) res = postJsonOnce(API_BASE + "browse?prettyPrint=false", req, null, false);
            if (res == null) return;
            List<Widgets.Item> items = new ArrayList<>();
            extractAnyItemsRecursive(res, items, 48);
            for (Widgets.Item it : items) {
                if (it.track != null && outTracks.size() < 20) outTracks.add(it.track);
                else if ("ytm_artist".equals(it.type) && it.id != null && it.title != null && !it.title.isEmpty()) {
                    outArtists.put(it.id, it.title);
                }
            }
        } catch (Exception ignored) {}
    }

    /** Fetches an artist page's "Fans might also like" peer artists ({@code UC... -> name}). */
    private static Map<String, String> fetchArtistPeersOnlySync(String artistBrowseId, String gl, String hl, boolean useAuth) {
        Map<String, String> peers = new java.util.LinkedHashMap<>();
        try {
            JSONObject req = new JSONObject().put("context", webRemixContext(gl, hl)).put("browseId", artistBrowseId);
            JSONObject res = postJsonOnce(API_BASE + "browse?prettyPrint=false", req, null, useAuth);
            if (res == null && useAuth) res = postJsonOnce(API_BASE + "browse?prettyPrint=false", req, null, false);
            if (res == null) return peers;
            DetailData d = new DetailData();
            d.browseId = artistBrowseId;
            d.type = "ytm_artist";
            parseDetailResponse(res, d);
            for (List<Widgets.Item> shelf : d.shelves.values()) {
                for (Widgets.Item it : shelf) {
                    if ("ytm_artist".equals(it.type) && it.id != null && it.title != null && !it.title.isEmpty()) {
                        peers.put(it.id, it.title);
                    }
                }
            }
        } catch (Exception ignored) {}
        return peers;
    }

    /** Fetches top songs from a peer artist channel for 2-hop Spotify-style digging. */
    private static List<Player.Track> fetchArtistTopTracksSync(String artistBrowseId, String gl, String hl, boolean useAuth, int max) {
        List<Player.Track> out = new ArrayList<>();
        try {
            JSONObject req = new JSONObject().put("context", webRemixContext(gl, hl)).put("browseId", artistBrowseId);
            JSONObject res = postJsonOnce(API_BASE + "browse?prettyPrint=false", req, null, useAuth);
            if (res == null && useAuth) res = postJsonOnce(API_BASE + "browse?prettyPrint=false", req, null, false);
            if (res == null) return out;
            DetailData d = new DetailData();
            d.browseId = artistBrowseId;
            d.type = "ytm_artist";
            parseDetailResponse(res, d);
            for (Widgets.Item it : d.tracks) {
                if (it.track != null) {
                    out.add(it.track);
                    if (out.size() >= max) break;
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Fallback 2-hop peer digging by artist/composer name (used when Deezer or classical defaults supply neighbors). */
    private static List<Player.Track> searchPeerArtistSongsSync(String artistName, String gl, String hl, boolean useAuth, int max, boolean classicalMode) {
        List<Player.Track> out = new ArrayList<>();
        if (artistName == null || artistName.trim().isEmpty()) return out;
        try {
            String queryStr = classicalMode ? (artistName.trim() + " classical") : artistName.trim();
            JSONObject req = new JSONObject()
                    .put("context", webRemixContext(gl, hl))
                    .put("query", queryStr)
                    .put("params", SEARCH_PARAMS_SONGS);
            JSONObject res = postJsonOnce(API_BASE + "search?prettyPrint=false", req, null, useAuth);
            if (res == null && useAuth) res = postJsonOnce(API_BASE + "search?prettyPrint=false", req, null, false);
            if (res == null) return out;
            SearchBundle sb = new SearchBundle();
            parseSearchResponse(res, sb, true);
            String want = normName(artistName);
            String lastName = "";
            String[] toks = artistName.trim().split("\\s+");
            if (toks.length >= 2) lastName = normName(toks[toks.length - 1]);
            for (Widgets.Item it : sb.tracks) {
                if (it.track == null) continue;
                if (classicalMode) {
                    if (!RadioDigging.isClassicalTrack(it.track, null)) continue;
                    if (RadioDigging.hasClutterWord(it.track.name, true)) continue;
                    String comb = normName(it.track.name + " " + it.track.artist);
                    if (!comb.contains(want) && (lastName.length() < 4 || !comb.contains(lastName))) continue;
                } else {
                    boolean matchArtist = false;
                    for (String part : splitArtists(it.track.artist)) {
                        if (normName(part).equals(want)) { matchArtist = true; break; }
                    }
                    if (!matchArtist) continue;
                    if (RadioDigging.hasClutterWord(it.track.name, false)) continue;
                }
                out.add(it.track);
                if (out.size() >= max) break;
            }
        } catch (Exception ignored) {}
        return out;
    }

    /**
     * Songs of a "next" (watch queue) response. Signed in, a song that also has a music video comes as
     * playlistPanelVideoWrapperRenderer { primaryRenderer, counterpart[] }: only the primary one is queued (the
     * official app uses the counterpart for its song / video switch). Taking both played every such song twice.
     * {@code alsoKnownAs} collects the counterparts' ids so they are recognised as duplicates later.
     */
    static void parseRadio(JSONObject res, List<Player.Track> out, java.util.Set<String> alsoKnownAs) {
        parseRadio(res, out, alsoKnownAs, true);
    }

    /** {@code skipSelected}: leave out the row marked as playing (a radio's seed); a plain list keeps it. */
    static void parseRadio(JSONObject res, List<Player.Track> out, java.util.Set<String> alsoKnownAs, boolean skipSelected) {
        List<JSONObject> rows = new ArrayList<>();
        collectRadioRows(res, rows, alsoKnownAs);
        for (JSONObject r : rows) {
            String vid = r.optString("videoId", "");
            if (vid.length() != 11) continue;
            // the row marked "selected" is the song the radio was started from, i.e. the one already playing
            if (skipSelected && r.optBoolean("selected", false)) continue;
            String title = extractText(r.optJSONObject("title"));
            if (title.isEmpty()) continue;
            String byline = extractText(r.optJSONObject("shortBylineText"));
            if (byline.isEmpty()) byline = cleanSubtitleArtist(extractText(r.optJSONObject("longBylineText")));
            long dur = parseDurationFromText(extractText(r.optJSONObject("lengthText")));
            Widgets.Item it = buildItem(vid, title, byline, "", extractBestThumb(r, vid), dur);
            enrichTrackLinks(r.optJSONObject("longBylineText"), it.track);
            out.add(it.track);
        }
    }

    static void parseRadio(JSONObject res, List<Player.Track> out) { parseRadio(res, out, null); }

    private static void collectRadioRows(Object node, List<JSONObject> out, java.util.Set<String> aka) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            JSONObject w = o.optJSONObject("playlistPanelVideoWrapperRenderer");
            if (w != null) {
                JSONObject prim = w.optJSONObject("primaryRenderer");
                JSONObject pv = prim == null ? null : prim.optJSONObject("playlistPanelVideoRenderer");
                if (pv != null) out.add(pv);
                if (aka != null) {
                    List<JSONObject> cps = new ArrayList<>();
                    collectByKey(w.opt("counterpart"), "playlistPanelVideoRenderer", cps);
                    for (JSONObject cp : cps) if (!cp.optString("videoId").isEmpty()) aka.add("ytm:" + cp.optString("videoId"));
                }
                return;
            }
            JSONObject pv = o.optJSONObject("playlistPanelVideoRenderer");
            if (pv != null) { out.add(pv); return; }
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                if ("counterpart".equals(k)) continue;
                collectRadioRows(o.opt(k), out, aka);
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) collectRadioRows(a.opt(i), out, aka);
        }
    }

    private static final int FRESH_PER_KNOWN = 4;
    private static final long FAMILIAR_TTL = 20 * 60_000L;
    private static volatile java.util.Set<String> familiar = new java.util.HashSet<>();
    private static volatile long familiarAt;

    /** The user's recent listening history (ids and song keys), refreshed every 20 minutes; worker thread only. */
    private static void loadFamiliar() {
        if (app == null || !signedIn(app) || System.currentTimeMillis() - familiarAt < FAMILIAR_TTL) return;
        familiarAt = System.currentTimeMillis();
        java.util.Set<String> s = new java.util.HashSet<>();
        for (Widgets.Item it : personalSongs()) {
            if (it.track == null) continue;
            if (it.track.id != null) s.add(it.track.id);
            s.add(songKey(it.track));
        }
        s.remove("");
        if (!s.isEmpty()) familiar = s;
    }

    private static volatile List<Widgets.Item> personal = new ArrayList<>();
    private static volatile long personalAt;

    /** Recently played + liked songs of the signed-in user (cached 10 min); worker thread only. */
    static List<Widgets.Item> personalSongs() {
        if (app == null || !signedIn(app) || testFixtures != null) return new ArrayList<>();
        if (System.currentTimeMillis() - personalAt < 10 * 60_000L) return personal;
        personalAt = System.currentTimeMillis();
        List<Widgets.Item> out = new ArrayList<>();
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (String bid : new String[]{"FEmusic_history", "VLLM"})
            for (Widgets.Item it : fetchBrowseListSync(bid, 200))
                if (it.track != null && it.id != null && ids.add(it.id)) out.add(it);
        if (!out.isEmpty()) personal = out;
        return personal;
    }

    /**
     * Exact-match songs from the user's own history / likes (e.g. a specific live or indie upload they actually listen
     * to). Requires an exact normalized title match or full multi-word title+artist match so common-word queries like
     * "love" or "night" never get hijacked by random liked tracks.
     */
    static List<Widgets.Item> personalMatches(String query, List<Widgets.Item> pool, int max) {
        List<Widgets.Item> out = new ArrayList<>();
        String q = normName(query);
        if (q.length() < 2) return out;
        String[] words = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        for (Widgets.Item it : pool) {
            if (it.track == null) continue;
            String cleanT = cleanNormTitle(it.track.name);
            String title = normName(it.track.name);
            String artist = normName(it.track.artist);
            boolean hit = cleanT.equals(q) || title.equals(q);
            if (!hit && words.length >= 2) {
                boolean titleHit = false, artistHit = false;
                String all = title + " " + artist;
                boolean allWords = true;
                for (String w : words) {
                    String nw = normName(w);
                    if (nw.length() < 2) continue;
                    if (!all.contains(nw)) { allWords = false; break; }
                    if (title.contains(nw)) titleHit = true;
                    if (artist.contains(nw)) artistHit = true;
                }
                hit = allWords && titleHit && artistHit;
            }
            if (hit) { out.add(it); if (out.size() >= max) break; }
        }
        return out;
    }

    private static boolean isFamiliar(Player.Track t) {
        java.util.Set<String> f = familiar;
        return (t.id != null && (f.contains(t.id) || Boolean.TRUE.equals(Player.LIKED_CACHE.get(t.id)))) || f.contains(songKey(t));
    }

    /** Title plus length (to 3 s): the same recording listed under another artist name, e.g. a Korean transliteration. */
    private static String titleKey(Player.Track t) {
        if (t.duration <= 0 || t.name == null) return "";
        String k = normName(t.name.replaceAll("(?i)\\((official|lyrics?|audio|music video|mv|hd|4k|visualizer)[^)]*\\)|\\[[^]]*]", ""));
        return k.isEmpty() ? "" : "t:" + k + "|" + Math.round(t.duration / 3000.0);
    }

    /** Same song by title and artist, whatever the upload (song vs. music video, re-uploads). */
    private static String songKey(Player.Track t) {
        String title = t.name == null ? "" : t.name.replaceAll("(?i)\\((official|lyrics?|audio|music video|mv|hd|4k|visualizer)[^)]*\\)|\\[[^]]*]", "");
        String artist = t.artist == null ? "" : t.artist.split(",|&|·|•")[0];
        String k = normName(title);
        return k.isEmpty() ? "" : k + "|" + normName(artist);
    }

    private static String radioContinuation(JSONObject res) {
        List<JSONObject> c = new ArrayList<>();
        collectByKey(res, "nextRadioContinuationData", c);
        if (c.isEmpty()) collectByKey(res, "nextContinuationData", c);
        return c.isEmpty() ? "" : c.get(0).optString("continuation", "");
    }

    /** Appends a track right after the currently playing track in the YTM queue (or starts it if queue is empty). */
    static void enqueueNext(Player.Track t) {
        if (t == null) return;
        if (queue.isEmpty()) {
            List<Player.Track> one = new ArrayList<>();
            one.add(t);
            play(one, 0, null, t.name);
            return;
        }
        int ins = Math.min(queue.size(), index + 1);
        queue.add(ins, t);
        original.add(t);
    }

    private static void shuffleRest() {
        if (queue.isEmpty()) return;
        Player.Track cur = queue.get(index);
        List<Player.Track> rest = new ArrayList<>(queue);
        rest.remove(cur);
        Collections.shuffle(rest, new Random());
        queue.clear();
        queue.add(cur);
        queue.addAll(rest);
        index = 0;
    }

    static void setShuffle(boolean on) {
        if (queue.isEmpty()) return;
        Player.Track cur = queue.get(index);
        if (on) shuffleRest();
        else { queue.clear(); queue.addAll(original); index = Math.max(0, queue.indexOf(cur)); }
    }

    private static void start(long seekTo) {
        Spotify.MAIN.post(YouTubeMusic::topUpQueue);
        if (queue.isEmpty() || index < 0 || index >= queue.size()) return;
        final int gen = ++playGen;
        final Player.Track t = queue.get(index);
        final String vid = sanitizeVideoId(videoIdOf(t.uri));
        final long now = SystemClock.elapsedRealtime();
        wantPlaying = true;
        activeVideoId = vid;
        pendingSeekSec = Math.max(0L, seekTo) / 1000.0;
        everStartedGen = -1;
        endedHandledGen = -1;
        loadStampMs = now;
        loadRetryDone = false;
        lastPState = -99;
        lastStateTickMs = now;
        lastObservedPosMs = seekTo;
        lastProgressWallMs = now;
        unexpectedPauseCount = 0;
        lastResumeAttemptMs = 0L;
        stallReloadCount = 0;
        PlaybackLog.add("YTM", "start g=" + gen + " vid=" + vid + " \"" + t.name + "\" pos=" + (seekTo / 1000L) + "s q=" + (index + 1) + "/" + queue.size());

        boolean changed = Player.track == null || !t.id.equals(Player.track.id);
        Player.clearAdState();
        Player.track = t;
        Player.playing = true;
        Player.progress = seekTo;
        Player.stamp = now;
        Player.deviceName = app == null ? "YouTube Music" : app.getString(R.string.this_device);
        Boolean knownLike = Player.LIKED_CACHE.get(t.id);
        Player.liked = knownLike != null && knownLike;
        Listen.onStart(app, t, seekTo);
        if (changed) {
            if (knownLike == null) fetchLikeStatus(t);
            for (Runnable r : new ArrayList<>(Player.trackListeners)) r.run();
        }
        Player.notifyAll0();
        if (app != null) LocalMusic.PlaybackService.claimControl(app);

        if (vid.isEmpty()) {
            wantPlaying = false;
            stopWatchdog();
            Player.playing = false;
            Player.notifyAll0();
            PlaybackLog.addAndFlush("YTM", "start failed: empty vid");
            Player.toast(R.string.playback_failed);
            return;
        }
        if (testFixtures != null) return; // Robolectric UI tests do not hit live YouTube pages

        ensureWeb();
        if (web == null) {
            wantPlaying = false;
            stopWatchdog();
            Player.playing = false;
            Player.notifyAll0();
            PlaybackLog.addAndFlush("YTM", "start failed: web null");
            Player.toast(R.string.playback_failed);
            return;
        }
        try {
            web.onResume();
            web.resumeTimers();
        } catch (Throwable ignored) {}
        scheduleWatchdog();
        final String watchUrl = "https://m.youtube.com/watch?v=" + vid;
        if (webPageReady) {
            web.evaluateJavascript(
                    "window.__prismLoad?window.__prismLoad('" + vid + "'," + pendingSeekSec + "," + gen + "):'NEED_NAV'",
                    res -> {
                        if (gen != playGen || web == null) return;
                        if (res == null || !res.contains("SPA")) {
                            webPageReady = false;
                            web.loadUrl(watchUrl);
                        }
                    });
        } else {
            web.loadUrl(watchUrl);
        }

        // Single safety reload if the official mobile web player hasn't begun playback within 12 seconds
        Spotify.MAIN.postDelayed(() -> {
            if (gen != playGen || !wantPlaying || everStartedGen == gen || loadRetryDone || web == null) return;
            loadRetryDone = true;
            long retryNow = SystemClock.elapsedRealtime();
            loadStampMs = retryNow;
            lastProgressWallMs = retryNow;
            lastStateTickMs = retryNow;
            webPageReady = false;
            PlaybackLog.addAndFlush("YTM", "initial load timeout 12s -> reload g=" + gen + " vid=" + vid);
            try {
                web.onResume();
                web.resumeTimers();
            } catch (Throwable ignored) {}
            web.loadUrl(watchUrl);
        }, 12000L);
    }

    /** Volume stays at the app's level; left / right balance and the rest go through the equalizer's chain. */
    static void applyChannelBalance() {
        if (web == null || app == null) return;
        Spotify.MAIN.post(() -> {
            if (web != null) web.evaluateJavascript("window.__prismSetBalance&&window.__prismSetBalance(100,0);", null);
        });
        SoundFx.push(app);
    }

    private static void onComplete() {
        Listen.willEnd(Listen.END);
        if (UnifiedPlaylist.onBackendTrackEnded()) return;
        if ("track".equals(Player.repeat)) { start(0); return; }
        if (index + 1 < queue.size()) { index++; start(0); }
        else if ("context".equals(Player.repeat) && !queue.isEmpty()) { index = 0; start(0); }
        else {
            Listen.onStopped();
            PlaybackLog.addAndFlush("YTM", "queue ended size=" + queue.size() + " rep=" + Player.repeat);
            wantPlaying = false;
            stopWatchdog();
            Player.playing = false;
            Player.progress = 0;
            sync();
        }
    }

    /** The song on now has really begun playing (not just loading). */
    static boolean audioStarted() { return everStartedGen == playGen; }

    static void stopForOther() {
        playGen++;
        wantPlaying = false;
        unexpectedPauseCount = 0;
        stopWatchdog();
        Player.clearAdState();
        if (web != null) {
            web.evaluateJavascript("window.__prismPause&&window.__prismPause();", null);
        }
    }

    static void sync() {
        if (!isYtm(Player.track)) return;
        Player.stamp = SystemClock.elapsedRealtime();
        Player.notifyAll0();
        if (app != null) LocalMusic.PlaybackService.update(app);
    }

    static void toggle() {
        if (web == null && testFixtures == null) {
            if (!queue.isEmpty()) start(Player.progress);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        wantPlaying = !Player.playing;
        unexpectedPauseCount = 0;
        lastResumeAttemptMs = 0L;
        if (wantPlaying) {
            lastProgressWallMs = now;
            lastStateTickMs = now;
            PlaybackLog.add("YTM", "user resume pos=" + (Player.position() / 1000L) + "s");
        } else {
            lastUserPauseMs = now;
            stopWatchdog();
            PlaybackLog.addAndFlush("YTM", "user pause pos=" + (Player.position() / 1000L) + "s");
        }
        Player.progress = Player.position();
        Player.playing = wantPlaying;
        Player.stamp = now;
        if (web != null) {
            if (wantPlaying) {
                try { web.onResume(); web.resumeTimers(); } catch (Throwable ignored) {}
                scheduleWatchdog();
            }
            web.evaluateJavascript(wantPlaying
                    ? "window.__prismPlay&&window.__prismPlay();"
                    : "window.__prismPause&&window.__prismPause();", null);
        }
        Player.notifyAll0();
        if (app != null) {
            if (wantPlaying) LocalMusic.PlaybackService.claimControl(app);
            else LocalMusic.PlaybackService.update(app);
        }
    }

    static void next() {
        if (queue.isEmpty()) return;
        index = (index + 1) % queue.size();
        start(0);
    }

    static void prev() {
        if (queue.isEmpty()) return;
        if (Player.position() > 3000) { seek(0); return; }
        index = (index - 1 + queue.size()) % queue.size();
        start(0);
    }

    static void seek(long ms) {
        if (Player.adPlaying) return;
        long clamped = Math.max(0L, ms);
        long now = SystemClock.elapsedRealtime();
        Player.progress = clamped;
        Player.stamp = now;
        lastObservedPosMs = clamped;
        lastProgressWallMs = now;
        if (web != null) {
            web.evaluateJavascript("window.__prismSeek&&window.__prismSeek(" + (clamped / 1000.0) + ");", null);
        }
        sync();
    }

    static List<Player.Track> upNext() {
        List<Player.Track> l = new ArrayList<>();
        for (int i = index + 1; i < queue.size() && l.size() < 50; i++) l.add(queue.get(i));
        return l;
    }

    static List<Player.Track> fullQueue() {
        return new ArrayList<>(queue);
    }

    static int currentIndex() {
        return index;
    }

    static void jumpTo(int absIndex) {
        if (absIndex < 0 || absIndex >= queue.size()) return;
        index = absIndex;
        start(0);
    }

    static void jumpUpNext(int i) {
        int to = index + 1 + i;
        if (i < 0 || to >= queue.size()) return;
        index = to;
        start(0);
    }
}
