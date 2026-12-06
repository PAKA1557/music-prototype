package com.oneuibook.prism;

import android.app.AlertDialog;
import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Release years and genres for the Recap, looked up once in the background and kept on the phone
 * ({@code files/recap_meta.json}). Off until the person turns it on.
 *
 * <ul>
 *   <li>Release year: the YouTube Music album page a song came from ("Album • 2024").</li>
 *   <li>Genre: the song's main artist on MusicBrainz (only the artist name is sent, at most one request a second).
 *   When the name matches several artists whose genres disagree, or none has genres, it stays unknown.</li>
 * </ul>
 */
final class RecapMeta {
    private RecapMeta() {}

    static final String PREF_GENRES = "recap_genre_lookup";
    static final long RETRY_MS = 30L * 86_400_000L;
    static final String MB = "https://musicbrainz.org/ws/2/";

    private static final Object LOCK = new Object();
    private static JSONObject years, genres, countries, tried;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static volatile boolean running;
    private static long lastMb;

    private static android.content.SharedPreferences prefs(Context c) {
        Context x = c != null ? c : Img.appContext;
        return x == null ? null : MainActivity.prefs(x);
    }

    static boolean lookupsOn(Context c) {
        android.content.SharedPreferences p = prefs(c);
        return p != null && p.getBoolean(PREF_GENRES, true);
    }

    static void askToEnable(MainActivity m, Runnable done) {
        new AlertDialog.Builder(m)
                .setTitle(R.string.rc_genres_turn_on)
                .setMessage(R.string.rc_genres_consent)
                .setPositiveButton(R.string.rc_turn_on, (d, w) -> {
                    prefs(m).edit().putBoolean(PREF_GENRES, true).apply();
                    fill(m, done);
                    if (done != null) done.run();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ------------------------------------------------------------------ cache

    private static File file() {
        Context c = Img.appContext;
        return c == null ? null : new File(c.getFilesDir(), "recap_meta.json");
    }

    private static void loadLocked() {
        if (years != null) return;
        years = new JSONObject(); genres = new JSONObject(); countries = new JSONObject(); tried = new JSONObject();
        File f = file();
        if (f == null || !f.exists()) return;
        try {
            JSONObject o = new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            if (o.optJSONObject("y") != null) years = o.optJSONObject("y");
            if (o.optJSONObject("g") != null) genres = o.optJSONObject("g");
            if (o.optJSONObject("c") != null) countries = o.optJSONObject("c");
            if (o.optJSONObject("t") != null) tried = o.optJSONObject("t");
        } catch (Exception ignored) {}
    }

    private static void saveLocked() {
        File f = file();
        if (f == null) return;
        try {
            JSONObject o = new JSONObject().put("y", years).put("g", genres).put("c", countries).put("t", tried);
            java.nio.file.Files.write(f.toPath(), o.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    private static String albumKey(String albumUri) {
        return albumUri != null && albumUri.startsWith("ytm:browse:") ? albumUri.substring(11) : null;
    }

    /** Release year of the album a song is from, 0 when not known (yet). */
    static int releaseYear(String albumUri, String album, String artist) {
        String k = albumKey(albumUri);
        if (k == null) return 0;
        synchronized (LOCK) {
            loadLocked();
            return Math.max(0, years.optInt(k, 0));
        }
    }

    /** Genre of an artist, null when not known (yet) or lookups are off. */
    static String genre(String artist) {
        if (artist == null || artist.isEmpty() || !lookupsOn(null)) return null;
        synchronized (LOCK) {
            loadLocked();
            String g = genres.optString(norm(artist), "");
            return g.isEmpty() ? null : g;
        }
    }

    /** ISO-2 country code of an artist ("KR", "US", "GB", "JP"...), null when not yet cached. */
    static String country(String artist) {
        if (artist == null || artist.isEmpty() || !lookupsOn(null)) return null;
        synchronized (LOCK) {
            loadLocked();
            String cc = countries.optString(norm(artist), "");
            return cc.length() == 2 ? cc : null;
        }
    }

    static String norm(String s) { return s == null ? "" : s.trim().toLowerCase(Locale.ROOT); }

    private static boolean due(String key, long now) {
        long t = tried.optLong(key, 0);
        return now - t > RETRY_MS;
    }

    // ------------------------------------------------------------------ background fill

    /**
     * Looks up what is missing for everything in the listening log, a bit at a time. {@code changed} runs on the
     * main thread when something new was learned.
     */
    static void fill(Context c, Runnable changed) {
        if (!lookupsOn(c) || running || "robolectric".equals(android.os.Build.FINGERPRINT)) return;
        running = true;
        WORKER.execute(() -> {
            boolean learned = false;
            try {
                RecapStats.Data d = RecapStats.load(c);
                long now = System.currentTimeMillis();
                // most-heard first, so the figures fill in where they matter
                java.util.Map<String, Long> albumMs = new java.util.HashMap<>(), artistMs = new java.util.HashMap<>();
                for (RecapStats.Row r : d.rows) {
                    String k = albumKey(r.albumUri);
                    if (k != null) albumMs.merge(k, r.ms, Long::sum);
                    List<String> a = RecapStats.artistsOf(r.artist);
                    if (!a.isEmpty()) artistMs.merge(a.get(0), r.ms, Long::sum);
                }
                List<String> albums = sortedByValue(albumMs), artists = sortedByValue(artistMs);
                int budget = 150;
                for (String k : albums) {
                    if (budget <= 0 || !lookupsOn(c)) break;
                    synchronized (LOCK) { loadLocked(); if (years.has(k) || !due("y:" + k, now)) continue; }
                    budget--;
                    int y = YouTubeMusic.albumYearSync(k);
                    synchronized (LOCK) {
                        if (y >= 0) { years.put(k, y); if (y > 0) learned = true; }
                        tried.put("y:" + k, now);
                        saveLocked();
                    }
                    Thread.sleep(250);
                }
                budget = 120;
                for (String a : artists) {
                    if (budget <= 0 || !lookupsOn(c)) break;
                    String k = norm(a);
                    synchronized (LOCK) {
                        loadLocked();
                        if (genres.has(k) && countries.has(k)) continue;
                        if (!due("gc:" + k, now)) continue;
                    }
                    budget--;
                    String[] gc = lookupArtistMeta(a);
                    synchronized (LOCK) {
                        if (gc != null) {
                            if (!genres.has(k) || !gc[0].isEmpty()) { genres.put(k, gc[0]); if (!gc[0].isEmpty()) learned = true; }
                            if (!countries.has(k) || !gc[1].isEmpty()) { countries.put(k, gc[1]); if (!gc[1].isEmpty()) learned = true; }
                        }
                        tried.put("gc:" + k, now);
                        saveLocked();
                    }
                }
            } catch (Exception ignored) {
            } finally {
                running = false;
            }
            if (learned) {
                RecapStats.invalidate();
                if (changed != null) Spotify.MAIN.post(changed);
            }
        });
    }

    private static List<String> sortedByValue(java.util.Map<String, Long> m) {
        List<java.util.Map.Entry<String, Long>> l = new ArrayList<>(m.entrySet());
        l.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        List<String> out = new ArrayList<>();
        for (java.util.Map.Entry<String, Long> e : l) out.add(e.getKey());
        return out;
    }

    // ------------------------------------------------------------------ MusicBrainz

    private static JSONObject mb(String path) throws Exception {
        long wait = 1100 - (System.currentTimeMillis() - lastMb);
        if (wait > 0) Thread.sleep(wait);
        lastMb = System.currentTimeMillis();
        HttpURLConnection c = (HttpURLConnection) new URL(MB + path).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "NowAndThen/" + MainActivity.VERSION + " (Android music player)");
        c.setRequestProperty("Accept", "application/json");
        int code = c.getResponseCode();
        if (code == 503) { Thread.sleep(3000); throw new java.io.IOException("rate limited"); }
        if (code != 200) throw new java.io.IOException("HTTP " + code);
        try (InputStream in = c.getInputStream()) { return new JSONObject(Spotify.read(in)); }
        finally { c.disconnect(); }
    }

    /**
     * Looks up both top genre and ISO-2 country code for {@code artist} from MusicBrainz.
     * Returns {@code {genre, country}} (empty strings when unknown), or {@code null} on transient network error.
     */
    static String[] lookupArtistMeta(String artist) {
        try {
            String q = URLEncoder.encode("artist:\"" + artist.replace("\"", "") + "\"", "UTF-8");
            JSONObject res = mb("artist/?query=" + q + "&fmt=json&limit=5");
            List<String> ids = exactMatches(res, artist);
            if (ids.isEmpty()) return new String[]{"", ""};
            String cc = extractCountry(res, ids.get(0));
            Set<String> foundGenres = new LinkedHashSet<>();
            for (int i = 0; i < Math.min(2, ids.size()); i++) {
                JSONObject detail = mb("artist/" + ids.get(i) + "?inc=genres&fmt=json");
                if (cc.isEmpty()) cc = countryOfArtist(detail);
                String g = topGenre(detail);
                if (!g.isEmpty()) foundGenres.add(g);
            }
            return new String[]{foundGenres.size() == 1 ? foundGenres.iterator().next() : "", cc};
        } catch (Exception e) {
            return null;
        }
    }

    /** Kept for existing callers/tests. */
    static String lookupGenre(String artist) {
        String[] gc = lookupArtistMeta(artist);
        return gc == null ? null : gc[0];
    }

    private static String extractCountry(JSONObject searchRes, String id) {
        JSONArray a = searchRes == null ? null : searchRes.optJSONArray("artists");
        if (a == null) return "";
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && id.equals(o.optString("id"))) return countryOfArtist(o);
        }
        return "";
    }

    static String countryOfArtist(JSONObject o) {
        if (o == null) return "";
        String c = o.optString("country", "").trim().toUpperCase(Locale.ROOT);
        if (c.length() == 2) return "UK".equals(c) ? "GB" : c;
        JSONObject area = o.optJSONObject("area");
        if (area != null) {
            JSONArray codes = area.optJSONArray("iso-3166-1-codes");
            if (codes != null && codes.length() > 0) {
                String ac = codes.optString(0, "").trim().toUpperCase(Locale.ROOT);
                if (ac.length() == 2) return "UK".equals(ac) ? "GB" : ac;
            }
        }
        return "";
    }

    /** MusicBrainz ids whose name, sort name or an alias is exactly {@code artist}, best score first. */
    static List<String> exactMatches(JSONObject res, String artist) {
        List<String> out = new ArrayList<>();
        JSONArray a = res == null ? null : res.optJSONArray("artists");
        if (a == null) return out;
        String want = norm(artist);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || o.optInt("score", 0) < 80) continue;
            boolean same = want.equals(norm(o.optString("name"))) || want.equals(norm(o.optString("sort-name")));
            JSONArray al = o.optJSONArray("aliases");
            if (!same && al != null) for (int j = 0; j < al.length(); j++) {
                JSONObject x = al.optJSONObject(j);
                if (x != null && want.equals(norm(x.optString("name")))) { same = true; break; }
            }
            if (same) out.add(o.optString("id"));
        }
        return out;
    }

    /** The genre with the most votes, in Title Case ("k-pop" → "K-Pop"); "" when there is none. */
    static String topGenre(JSONObject artist) {
        JSONArray g = artist == null ? null : artist.optJSONArray("genres");
        if (g == null || g.length() == 0) return "";
        JSONObject best = null;
        for (int i = 0; i < g.length(); i++) {
            JSONObject o = g.optJSONObject(i);
            if (o != null && (best == null || o.optInt("count") > best.optInt("count"))) best = o;
        }
        if (best == null || best.optInt("count") <= 0) return "";
        return title(best.optString("name"));
    }

    static String title(String s) {
        StringBuilder b = new StringBuilder();
        boolean up = true;
        for (char ch : s.toCharArray()) {
            b.append(up ? Character.toUpperCase(ch) : ch);
            up = ch == ' ' || ch == '-' || ch == '&' || ch == '/';
        }
        String t = b.toString();
        return t.replace("Hip Hop", "Hip-Hop").replace("R&B", "R&B").replace("Edm", "EDM");
    }

    /** Tests: forget the in-memory cache. */
    static void resetForTest() { synchronized (LOCK) { years = null; genres = null; countries = null; tried = null; } }
}
