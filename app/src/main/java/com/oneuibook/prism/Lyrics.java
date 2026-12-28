package com.oneuibook.prism;

import android.content.Context;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Multi-provider synced lyrics fetcher with per-provider toggles in Settings:
 *   1) LRCLIB        (lrclib.net — synced LRC & dual-language LRC)
 *   2) NetEase       (music.163.com — word-synced YRC, LRC & native tlyric Korean subtitle track)
 *   3) QQ Music      (c.y.qq.com — LRC & native trans Korean subtitle track)
 *   4) Kugou         (krcs.kugou.com — word-by-word KRC; also lends its word timing to 0) and 1) where NetEase has none)
 *   5) SimpMusic     (api-lyrics.simpmusic.org — community synced LRC)
 *   6) lyrics.ovh    (api.lyrics.ovh — plain text fallback)
 *
 * Never runs awkward machine translation: Korean subtitle lines are displayed under non-Korean lyrics
 * ONLY when the lyric source itself includes a native Korean translation track or dual-language LRC
 * (and only when the app language is Korean and the setting is enabled).
 */
final class Lyrics {
    private Lyrics() {}

    static final String PREF_KO_TRANS = "lyrics_ko_trans";
    static final String PREF_NAMUWIKI = "lyrics_namuwiki";

    static final String SRC_YTM = "ytm";
    static final String SRC_LRCLIB = "lrclib";
    static final String SRC_BUGS = "bugs";
    static final String SRC_NETEASE = "netease";
    static final String SRC_QQ = "qq";
    static final String SRC_KUGOU = "kugou";
    static final String SRC_SIMPMUSIC = "simpmusic";
    static final String SRC_LYRICSOVH = "lyricsovh";
    static final String SRC_MUSIXMATCH = "musixmatch";
    static final String SRC_NAMU = "namuwiki";

    // v308: YouTube Music native timedLyricsModel first (videoId-exact sync); Namuwiki remains opt-in
    static final String[] PROVIDER_IDS = {SRC_YTM, SRC_LRCLIB, SRC_BUGS, SRC_NETEASE, SRC_QQ, SRC_KUGOU, SRC_SIMPMUSIC, SRC_MUSIXMATCH, SRC_NAMU, SRC_LYRICSOVH};
    static final String[] PROVIDER_NAMES = {"YouTube Music", "LRCLIB", "벅스 (Bugs)", "NetEase Cloud Music", "QQ Music", "Kugou Lyrics", "SimpMusic Lyrics", "Musixmatch", "나무위키", "lyrics.ovh"};

    /** "auto" (the order above) or a provider id that is asked first. Replaces 9.5.30's "Namuwiki first" switch. */
    static final String PREF_PRIORITY = "lyrics_priority";
    static final String PRIORITY_AUTO = "auto";
    /** Musixmatch developer API key (the user's own, stored encrypted). */
    static final String PREF_MXM_KEY = "mxm_api_key";

    static String providerPrefKey(String id) { return "lyr_src_" + id; }

    static boolean isProviderEnabled(Context c, String id) {
        if (c == null) c = Img.appContext;
        if (c == null) return !SRC_NAMU.equals(id);
        android.content.SharedPreferences p = MainActivity.prefs(c);
        // Namuwiki: off by default; a 9.5.30 user who had switched on "Namuwiki first" keeps it on
        boolean def = !SRC_NAMU.equals(id) || p.getBoolean(PREF_NAMUWIKI, false);
        return p.getBoolean(providerPrefKey(id), def);
    }

    static boolean namuwikiEnabled(Context c) { return isProviderEnabled(c, SRC_NAMU); }

    /** The provider asked first, or {@link #PRIORITY_AUTO}. Migrates 9.5.30's "Namuwiki first" switch. */
    static String priority(Context c) {
        if (c == null) c = Img.appContext;
        if (c == null) return PRIORITY_AUTO;
        android.content.SharedPreferences p = MainActivity.prefs(c);
        String v = p.getString(PREF_PRIORITY, null);
        if (v == null) v = p.getBoolean(PREF_NAMUWIKI, false) ? SRC_NAMU : PRIORITY_AUTO;
        if (!PRIORITY_AUTO.equals(v) && !isProviderEnabled(c, v)) return PRIORITY_AUTO;   // turned off → back to the list order
        return v;
    }

    static String providerName(String id) {
        for (int i = 0; i < PROVIDER_IDS.length; i++) if (PROVIDER_IDS[i].equals(id)) return PROVIDER_NAMES[i];
        return id;
    }

    static boolean musixmatchKeySet(Context c) {
        if (c == null) c = Img.appContext;
        return c != null && SecureVault.has(MainActivity.prefs(c), PREF_MXM_KEY);
    }

    /** Only the source's own Korean translations (never machine translation): kept for a Korean app. */
    static boolean wantNativeKorean(Context c) {
        if (c == null) c = Img.appContext;
        return c != null && isKoreanApp(c) && (MainActivity.prefs(c).getBoolean(PREF_KO_TRANS, true) || namuwikiEnabled(c));
    }

    /**
     * Bumped on every settings change / cache clear. A lookup that was already running under the old settings
     * must not write its result into the cache (memory or disk) afterwards — 9.5.30 let such stale results land,
     * so toggling lyrics settings back and forth could leave songs stuck on "no lyrics" or wrong lyrics.
     */
    private static volatile int generation;
    /** Called on the main thread after a cache clear, so an open lyrics panel reloads with the new settings. */
    static Runnable onCleared;

    static void clearCache(Context c) {
        synchronized (CACHE) { CACHE.clear(); MISSING.clear(); LENGTH.clear(); AGAIN.clear(); generation++; }
        Context ctx = c != null ? c : Img.appContext;
        if (ctx != null) {
            for (String dirName : new String[]{"lyrics_v4", "lyrics_v5", "lyrics_v6", "lyrics_v7", "lyrics_v8", "lyrics_v9", "lyrics_v10", "lyrics_v11", "lyrics_v12", "lyrics_v13", "lyrics_v14", "lyrics_v15", "lyrics_v16"}) {
                File d = new File(ctx.getCacheDir(), dirName);
                File[] fs = d.listFiles();
                if (fs != null) for (File f : fs) f.delete();
            }
        }
        settingsChanged();
    }

    /** Clears only the permanent LLM translation SQLite DB (keeps raw synced lyrics cache intact). */
    static void clearTranslationCache(Context c) {
        Context ctx = c != null ? c : Img.appContext;
        if (ctx != null) LyricsTranslateDb.clearAll(ctx);
        synchronized (CACHE) { CACHE.clear(); generation++; }
        settingsChanged();
    }

    /** Tells an open lyrics pane to reload (lyrics on/off, providers, translation, Namuwiki). */
    static void settingsChanged() {
        Runnable r = onCleared;
        if (r != null) Spotify.MAIN.post(r);
    }

    static final class Word {
        final long start;
        final long duration;
        final String text;
        Word(long s, long d, String t) { start = s; duration = Math.max(1L, d); text = t; }
    }

    static final class Line {
        final long time;
        long endTime;
        boolean explicitEnd;
        final String text;
        String trans; // native Korean translation line from lyric source (never machine-translated)
        final List<Word> words;

        Line(long t, String s) { this(t, 0, s, null, null); }
        Line(long t, long end, String s, List<Word> w) { this(t, end, s, null, w); }
        Line(long t, long end, String s, String tr, List<Word> w) {
            time = t; endTime = end; explicitEnd = end > t; text = s; trans = tr; words = w;
        }
    }

    static final class Result {
        final List<Line> lines = new ArrayList<>();
        boolean synced;
        String source = "";
        /** Machine translation engine that filled {@code trans} (null: the source's own translations or none). */
        String transEngine;
        /** Masked swear words were looked up already (or there were none to fill in). */
        boolean unmasked;
        /** Cached by an older version ({@link #CACHE_REV}): look it up again, keeping this for offline use. */
        boolean refreshGraft;
        /** The song length these were chosen for (ms), 0 when it was not known. */
        long length;
        /** Found by title: how far the length listed there is from this recording's (ms). −1: not known. Not stored. */
        long off = -1;
        /** Timed to this very upload (looked up by its id). Not stored. */
        boolean exact;
    }

    private static final Map<String, Result> CACHE = new HashMap<>();
    /** track id → time it was found to have no lyrics; retried after {@link #MISSING_TTL_MS} (a network blip isn't forever) */
    private static final Map<String, Long> MISSING = new HashMap<>();
    private static final long MISSING_TTL_MS = 10 * 60_000L;
    private static final Map<String, List<Consumer<Result>>> PENDING = new HashMap<>();
    private static final java.util.concurrent.ExecutorService POOL = java.util.concurrent.Executors.newFixedThreadPool(3);
    /** Dedicated executor so LLM translation never stalls behind lyric-provider prefetch queues. */
    private static final java.util.concurrent.ExecutorService TRANSLATE_POOL = java.util.concurrent.Executors.newFixedThreadPool(2);
    private static final Pattern TAG = Pattern.compile("\\[(\\d+):(\\d+)(?:[.:](\\d+))?]");
    private static final Pattern OFFSET_TAG = Pattern.compile("\\[offset:([+-]?\\d+)]", Pattern.CASE_INSENSITIVE);
    private static final Pattern ELRC_WORD = Pattern.compile("<(\\d+):(\\d+)(?:[.:](\\d+))?>([^<]*)");
    private static final Pattern YRC_LINE = Pattern.compile("^\\[(\\d+),(\\d+)](.*)$");
    private static final Pattern YRC_WORD = Pattern.compile("\\((\\d+),(\\d+),\\d+\\)(.*?)(?=\\(\\d+,\\d+,\\d+\\)|$)");
    private static final String LRCLIB = "https://lrclib.net/api/";

    static boolean isKoreanApp(Context c) {
        if (c == null) c = Img.appContext;
        if (c == null) return false;
        try {
            String lang = c.getResources().getConfiguration().getLocales().get(0).getLanguage();
            return Locale.KOREAN.getLanguage().equals(lang);
        } catch (Throwable t) { return false; }
    }

    /**
     * Per-track fine sync offset in ms (negative = earlier, positive = later). A song never adjusted takes what its
     * lyric source usually needs: each source times its lines its own way (some mark a line as the singing starts,
     * some a beat before), so the offsets set on other songs from the same source are its starting point.
     */
    static long syncOffsetMs(Context c, String trackId) {
        if (c == null || trackId == null) return 0L;
        android.content.SharedPreferences p = MainActivity.prefs(c);
        String k = "lyr_off_" + trackId;
        if (p.contains(k)) return p.getLong(k, 0L);
        return sourceOffsetMs(c, sourceOf(trackId));
    }

    static boolean hasOwnOffset(Context c, String trackId) {
        return c != null && trackId != null && MainActivity.prefs(c).contains("lyr_off_" + trackId);
    }

    /** The lyric source of a song whose lyrics are loaded ("lrclib", "netease" ...), null when not known. */
    static String sourceOf(String trackId) {
        Result r;
        synchronized (CACHE) { r = CACHE.get(trackId); }
        return r == null || !r.synced ? null : sourceKey(r.source);
    }

    /** The main source of a result's label ("NetEase", "Namuwiki · LRCLIB" -> "lrclib", "Musixmatch (일부)" -> "musixmatch"). */
    static String sourceKey(String label) {
        if (label == null || label.isEmpty()) return null;
        String s = label;
        int dot = s.lastIndexOf(" · ");
        if (dot >= 0) s = s.substring(dot + 3);   // Namuwiki only adds translations; the timing is the other source's
        int par = s.indexOf(" (");
        if (par > 0) s = s.substring(0, par);
        s = s.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
        return s.isEmpty() ? null : s;
    }

    /** A source is off by a few tenths; more than this is one song's other recording and says nothing about the rest. */
    private static final long SOURCE_BIAS_MAX_MS = 1000L;

    /** What a source's songs were set to (the median), once two or more songs from it have been adjusted. */
    static long sourceOffsetMs(Context c, String src) {
        if (c == null || src == null) return 0L;
        try {
            JSONObject all = new JSONObject(MainActivity.prefs(c).getString("lyr_off_src", "{}"));
            JSONObject o = all.optJSONObject(src);
            if (o == null) return 0L;
            List<Long> v = new ArrayList<>();
            for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) {
                long ms = o.getLong(it.next());
                if (Math.abs(ms) <= SOURCE_BIAS_MAX_MS) v.add(ms);
            }
            if (v.size() < 2) return 0L;
            java.util.Collections.sort(v);
            int n = v.size();
            return n % 2 == 1 ? v.get(n / 2) : (v.get(n / 2 - 1) + v.get(n / 2)) / 2;
        } catch (Exception e) { return 0L; }
    }

    private static void learnSourceOffset(Context c, String trackId, long ms) {
        String src = sourceOf(trackId);
        if (src == null) return;
        try {
            android.content.SharedPreferences p = MainActivity.prefs(c);
            JSONObject all = new JSONObject(p.getString("lyr_off_src", "{}"));
            JSONObject o = all.optJSONObject(src);
            if (o == null) { o = new JSONObject(); all.put(src, o); }
            o.remove(trackId);
            o.put(trackId, ms);
            // the 40 most recent songs per source
            while (o.length() > 40) o.remove(o.keys().next());
            p.edit().putString("lyr_off_src", all.toString()).apply();
        } catch (Exception ignored) {}
    }

    /**
     * Bluetooth earphones play the sound well after the player's clock (the radio link and the earphones' own
     * buffer), so the lyrics would run ahead: they are held back by this much (ms, negative = later) while the sound
     * goes out over Bluetooth. Adjustable from the lyrics menu.
     */
    static final long BT_DEFAULT_MS = -220L;

    static long btOffsetMs(Context c) {
        return c == null ? BT_DEFAULT_MS : MainActivity.prefs(c).getLong("lyr_off_bt", BT_DEFAULT_MS);
    }

    static void setBtOffsetMs(Context c, long ms) {
        if (c != null) MainActivity.prefs(c).edit().putLong("lyr_off_bt", Math.max(-1500L, Math.min(500L, ms))).apply();
    }

    private static long btCheckedAt;
    private static boolean btOut;

    /** Whether the sound is going out over Bluetooth now (checked at most every two seconds). */
    static boolean bluetoothOut(Context c) {
        long now = android.os.SystemClock.uptimeMillis();
        if (c != null && now - btCheckedAt > 2000L) {
            btCheckedAt = now;
            boolean bt = false;
            try {
                android.media.AudioManager am = c.getSystemService(android.media.AudioManager.class);
                // wired or USB headphones take over from Bluetooth when plugged in
                boolean wired = false;
                for (android.media.AudioDeviceInfo d : am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)) {
                    int t = d.getType();
                    if (t == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET
                            || t == android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER) bt = true;
                    if (t == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET
                            || t == android.media.AudioDeviceInfo.TYPE_USB_HEADSET) wired = true;
                }
                if (wired) bt = false;
            } catch (Throwable ignored) {}
            btOut = bt;
        }
        return btOut;
    }

    /**
     * How far to move the player's clock before matching it against the lyrics: the song's own fine offset, the
     * Bluetooth delay, and for YouTube Music the equalizer chain's delay (which already counts the output's own
     * delay, so Bluetooth is then only made up to the larger of the two).
     */
    static long playbackOffsetMs(Context c, Player.Track t) {
        long off = t == null ? 0L : syncOffsetMs(c, t.id);
        long bt = bluetoothOut(c) ? -btOffsetMs(c) : 0L;   // how much later the sound is heard
        long fx = Player.ytm() && "on".equals(SoundFx.webState) ? YouTubeMusic.fxLatencyMs : 0L;
        return off - Math.max(bt, fx);
    }

    static void setSyncOffsetMs(Context c, String trackId, long ms) {
        if (c == null || trackId == null) return;
        long v = Math.max(-10000L, Math.min(10000L, ms));
        MainActivity.prefs(c).edit().putLong("lyr_off_" + trackId, v).apply();
        forgetSourceOffset(c, trackId);
        if (Math.abs(v) <= SOURCE_BIAS_MAX_MS) learnSourceOffset(c, trackId, v);
    }

    static void clearSyncOffset(Context c, String trackId) {
        if (c == null || trackId == null) return;
        MainActivity.prefs(c).edit().remove("lyr_off_" + trackId).apply();
        forgetSourceOffset(c, trackId);
    }

    /** Takes a song out of what its source is usually off by (its lyrics may come from another source by now). */
    private static void forgetSourceOffset(Context c, String trackId) {
        try {
            android.content.SharedPreferences p = MainActivity.prefs(c);
            JSONObject all = new JSONObject(p.getString("lyr_off_src", "{}"));
            boolean any = false;
            for (java.util.Iterator<String> it = all.keys(); it.hasNext(); ) {
                JSONObject o = all.optJSONObject(it.next());
                if (o != null && o.remove(trackId) != null) any = true;
            }
            if (any) p.edit().putString("lyr_off_src", all.toString()).apply();
        } catch (Exception ignored) {}
    }

    private static boolean missingNow(String id) {
        Long at = MISSING.get(id);
        if (at == null) return false;
        if (System.currentTimeMillis() - at > MISSING_TTL_MS) { MISSING.remove(id); return false; }
        return true;
    }

    /** A tap on the empty state retries this song without dropping any successful lookups. */
    static void retryMissing(String id) {
        synchronized (CACHE) { MISSING.remove(id); }
    }

    static void prefetch(Player.Track t) {
        if (t == null || t.id == null) return;
        synchronized (CACHE) { if (CACHE.containsKey(t.id) || missingNow(t.id)) return; }
        fetch(t, null);
    }

    /** track id → the length its lyrics (or their absence) were looked up with; guarded by CACHE */
    private static final Map<String, Long> LENGTH = new HashMap<>();
    /** track id → times looked up again for another length (a player that keeps changing its mind must not loop) */
    private static final Map<String, Integer> AGAIN = new HashMap<>();

    /**
     * Main thread: the player told the song's real length. Lyrics chosen without it, or with a wrong one, may belong to
     * another recording (a longer intro, a live version), so they are looked up again; the old ones stay until then.
     */
    static void lengthKnown(Player.Track t) {
        if (t == null || t.id == null || t.durationGuessed || t.duration <= 1000L) return;
        final Result old;
        final boolean own;
        synchronized (CACHE) {
            Long used = LENGTH.get(t.id);
            if (used == null || Math.abs(used - t.duration) <= 2000L || PENDING.containsKey(t.id)) return;
            old = CACHE.get(t.id);
            // YouTube Music's own lyrics are timed to this very video, whatever its length; but the word timing and the check
            // against other sources, which are found by length, had nothing to go by
            own = ownTimes(old);
            if (own && !otherLength(old, used, t)) return;
            int n = AGAIN.getOrDefault(t.id, 0);
            if (n >= 2) return;
            AGAIN.put(t.id, n + 1);
            CACHE.remove(t.id);
            MISSING.remove(t.id);
            LENGTH.remove(t.id);
        }
        File f = own ? null : file(t.id);
        if (f != null) f.delete();
        fetch(t, r -> {
            if (r == null && own) synchronized (CACHE) { MISSING.remove(t.id); CACHE.put(t.id, old); }
            else if (r == null && old != null) {
                // nothing for this length (or no network): the words are still right, their times are not
                Result plain = new Result();
                plain.source = old.source;
                plain.length = t.duration;
                for (Line l : old.lines) if (!l.text.isEmpty()) plain.lines.add(new Line(-1, 0, l.text, l.trans, null));
                synchronized (CACHE) { MISSING.remove(t.id); CACHE.put(t.id, plain); }
            }
            if (r != null) dropOffsetOfOtherTimes(Img.appContext, t.id, old, r);
            settingsChanged();
        });
        // a pane still showing them asks again only when told to
        synchronized (CACHE) { if (old != null && !CACHE.containsKey(t.id)) CACHE.put(t.id, old); }
    }

    /** Timed by YouTube Music to the very upload that is playing. */
    private static boolean ownTimes(Result r) { return r != null && r.synced && "youtube_music".equals(sourceKey(r.source)); }

    /** {@code r} was looked up without the song's length ({@code used} 0), or has no word timing and was looked up with a wrong one. */
    private static boolean otherLength(Result r, long used, Player.Track t) {
        if (t.durationGuessed || t.duration <= 1000L) return false;
        return used <= 0 || (Math.abs(used - t.duration) > 2000L && wordCoverage(r) < 0.6f);
    }

    /** An offset set by hand for lyrics with other times would now put the right ones off. */
    private static void dropOffsetOfOtherTimes(Context c, String trackId, Result old, Result now) {
        if (old == null || !old.synced || !now.synced || old.lines.isEmpty() || now.lines.isEmpty()) return;
        if (Math.abs(old.lines.get(0).time - now.lines.get(0).time) > 300L
                || Math.abs(old.lines.get(old.lines.size() - 1).time - now.lines.get(now.lines.size() - 1).time) > 300L) clearSyncOffset(c, trackId);
    }

    /** Main thread. Callbacks always run (on the main thread), even when a lookup throws. */
    static void fetch(Player.Track t, Consumer<Result> cb) {
        if (t == null || t.id == null) { if (cb != null) cb.accept(null); return; }
        Result cached;
        boolean miss;
        synchronized (CACHE) {
            cached = CACHE.get(t.id);
            miss = cached == null && missingNow(t.id);
        }
        if (cached != null || miss) { if (cb != null) cb.accept(cached); return; }
        List<Consumer<Result>> waiting = PENDING.get(t.id);
        if (waiting != null) { if (cb != null) waiting.add(cb); return; }
        waiting = new ArrayList<>();
        if (cb != null) waiting.add(cb);
        PENDING.put(t.id, waiting);
        final Context ctx = Img.appContext;
        final int gen = generation;
        // a copy: the player writes the length into its own object while the lookup runs
        final Player.Track asked = copy(t);
        POOL.execute(() -> {
            Result r = null;
            boolean failed = false;
            try {
                r = resolve(ctx, asked, gen);
            } catch (Throwable e) {
                failed = true;   // a broken provider response must not wedge this song's lyrics
            }
            final Result res = r;
            final boolean err = failed;
            Spotify.MAIN.post(() -> {
                List<Consumer<Result>> cbs = PENDING.remove(t.id);
                if (gen != generation) {
                    // settings changed while this lookup ran: throw it away and look up again with the new settings
                    if (cbs != null && !cbs.isEmpty()) {
                        Consumer<Result> first = cbs.get(0);
                        fetch(t, first);
                        List<Consumer<Result>> again = PENDING.get(t.id);
                        for (int i = 1; i < cbs.size(); i++) { if (again != null) again.add(cbs.get(i)); else cbs.get(i).accept(null); }
                    }
                    return;
                }
                synchronized (CACHE) {
                    if (res != null) CACHE.put(t.id, res);
                    else if (!err) MISSING.put(t.id, System.currentTimeMillis());
                    LENGTH.put(t.id, res != null ? res.length : asked.durationGuessed ? 0L : asked.duration);
                }
                if (cbs != null) for (Consumer<Result> k : cbs) k.accept(res);
                // the length may have come in, or changed, while this ran
                Player.Track now = Player.track;
                if (now != null && t.id.equals(now.id) && YouTubeMusic.isYtm(now)) lengthKnown(now);
            });
        });
    }

    /** Worker thread: disk cache → providers (Namuwiki first when enabled), honouring the current settings. */
    private static Result resolve(Context ctx, Player.Track t, int gen) {
        Result r = readDisk(t.id);
        Result fallback = r != null && (r.refreshGraft || (ownTimes(r) && otherLength(r, r.length, t))) ? r : null;
        if (fallback != null) r = null;
        boolean wantKoSub = wantNativeKorean(ctx);
        boolean useNamu = namuwikiEnabled(ctx);
        String prio = priority(ctx);
        boolean dirty = false;
        String namuArtist = primaryArtist(t.artist);
        String namuTitle = t.name == null ? "" : t.name.trim();
        String namuClean = cleanTitle(namuTitle);
        YouTubeMusic.lyricsFailed();
        if (r == null) {
            // Fast path: YouTube Music / SimpMusic videoId lookups don't need duration at all, so don't stall
            // waiting for player duration before trying them.
            String ytmVid = ytmVideoId(t);
            boolean canFastVideoId = !ytmVid.isEmpty() && PRIORITY_AUTO.equals(prio)
                    && (isProviderEnabled(ctx, SRC_YTM) || isProviderEnabled(ctx, SRC_SIMPMUSIC));
            if (!canFastVideoId) takeLength(t);
            if (SRC_NAMU.equals(prio)) {
                // Namuwiki asked first: its lyrics / translations win when they belong to this song
                NamuMatch nm = fetchNamuwiki(namuArtist, namuTitle, namuClean);
                Result other = lookup(ctx, t, wantKoSub, SRC_NAMU);
                r = resolveWithNamuPriority(nm, other, wantKoSub);
            } else if (!PRIORITY_AUTO.equals(prio)) {
                // another provider asked first: its synced lyrics win; its plain lyrics win unless a synced
                // version of the same text exists elsewhere (then that one supplies the timing)
                Result first = lookupOne(ctx, t, prio, wantKoSub);
                if (first != null && first.synced && wordCoverage(first) < 0.6f && !SRC_NETEASE.equals(prio) && isProviderEnabled(ctx, SRC_NETEASE)) {
                    // the chosen provider only times lines: NetEase's word-by-word version of the same lyrics, if it has one
                    Result ne = lookupOne(ctx, t, SRC_NETEASE, wantKoSub);
                    first = preferWordTimed(first, ne);
                }
                if (first != null && first.synced) r = helped(ctx, t, first, prio);
                else {
                    Result other = lookup(ctx, t, wantKoSub, prio);
                    r = preferPlain(first, other);
                }
            } else {
                r = lookup(ctx, t, wantKoSub, null);
            }
            // Namuwiki in the list (not first): fills in when nothing else had lyrics, or adds its Korean
            // translation to synced lyrics of the same song
            if (useNamu && !SRC_NAMU.equals(prio) && (r == null || (wantKoSub && !hasTranslations(r) && needsKoreanTranslation(r)))) {
                NamuMatch nm = fetchNamuwiki(namuArtist, namuTitle, namuClean);
                if (nm != null && nm.hasLyrics()) r = r == null ? resolveWithNamuPriority(nm, null, wantKoSub) : resolveWithNamuPriority(nm, r, wantKoSub);
            }
            if (fallback != null && fallback.synced && r != null && !r.synced) r = null;
            dirty = r != null;
            // YouTube Music did not answer (no network for a moment): the others stand in for it, until the next time
            if (r != null && YouTubeMusic.lyricsFailed() && !ownTimes(r)) {
                if (fallback != null && ownTimes(fallback)) r = null;
                else r.refreshGraft = true;
                dirty = r != null && fallback == null;
            }
            if (r != null) {
                r.length = t.durationGuessed ? 0L : t.duration;
                if (fallback != null) dropOffsetOfOtherTimes(ctx, t.id, fallback, r);
                File before = file(t.id, "lyrics_v15");
                if (before != null && before.exists()) {
                    dropOffsetOfOtherTimes(ctx, t.id, readDisk(t.id, before), r);
                    before.delete();
                }
            }
        }
        if (r == null && fallback != null) r = fallback;
        // credit lines ("作词 : …", "Composer: …") and copyright notices are not lyrics (also in older cached copies)
        if (r != null) r = stripCredits(r, t.name, t.artist);
        // "****" from NetEase and others: the words come from LRCLIB's text, the timing stays (also in older cached copies)
        if (r != null && !r.unmasked && LyricsUncensor.count(r) > 0) {
            List<String> texts = isProviderEnabled(ctx, SRC_LRCLIB) ? lrclibTexts(namuArtist, namuClean) : new ArrayList<>();
            int left = LyricsUncensor.fill(r, texts == null ? new ArrayList<>() : texts);
            if (left > 0) left = LyricsUncensor.fill(r, moreTexts(ctx, t, namuArtist, namuClean));
            r.unmasked = left == 0;
            dirty = true;
        }
        if (r != null && !wantKoSub && r.transEngine == null) {
            for (Line l : r.lines) l.trans = null;   // r is this lookup's own copy (fresh or read from disk)
        }
        // only raw lyrics (+ native subtitle tracks) go to the volatile disk cache; LLM translations live permanently in SQLite
        if (dirty && r != null && gen == generation) writeDisk(t.id, r);
        // hydrate any permanently cached Groq translation from local SQLite DB (0 ms, offline)
        if (r != null) LyricsTranslate.applyCached(ctx, t.id, r);
        return r;
    }

    /** Puts the real length (0 when the player never tells it) into a lookup's own copy of the track. */
    private static void takeLength(Player.Track t) { takeLength(t, 3_500L); }

    private static void takeLength(Player.Track t, long wait) {
        Player.Track k = withKnownDuration(t, wait);
        t.duration = k.duration;
        t.durationGuessed = k.durationGuessed;
    }

    private static Player.Track copy(Player.Track t) {
        Player.Track c = new Player.Track();
        c.id = t.id; c.uri = t.uri; c.name = t.name; c.artist = t.artist; c.album = t.album;
        c.albumUri = t.albumUri; c.artistUri = t.artistUri; c.art = t.art; c.artSmall = t.artSmall;
        c.duration = t.duration; c.durationGuessed = t.durationGuessed;
        return c;
    }

    /**
     * {@code t} with its real length: waits (up to {@code wait} ms, worker thread) for the player to report it. If it
     * doesn't, the length is left out (0) so providers don't filter by a made-up one.
     */
    static Player.Track withKnownDuration(Player.Track t) { return withKnownDuration(t, 3_500L); }

    private static Player.Track withKnownDuration(Player.Track t, long wait) {
        if (t == null || !t.durationGuessed) return t;
        long until = System.currentTimeMillis() + wait;
        long real = 0;
        while (System.currentTimeMillis() < until) {
            Player.Track now = Player.track;
            if (now != null && java.util.Objects.equals(now.id, t.id) && !now.durationGuessed && now.duration > 1000L) { real = now.duration; break; }
            if (!t.durationGuessed && t.duration > 1000L) { real = t.duration; break; }
            if (now == null || !java.util.Objects.equals(now.id, t.id)) break;   // skipped to another song
            try { Thread.sleep(250); } catch (InterruptedException e) { break; }
        }
        Player.Track c = copy(t);
        c.duration = real;
        c.durationGuessed = real <= 0;
        return c;
    }

    /** Preferred provider gave plain lyrics: keep them, unless {@code other} is a synced version of the same text. */
    private static Result preferPlain(Result first, Result other) {
        if (first == null) return other;
        if (other != null && other.synced && !other.lines.isEmpty()) {
            List<String> plain = new ArrayList<>();
            for (Line l : first.lines) plain.add(l.text);
            int need = Math.max(2, Math.min(other.lines.size(), plain.size()) / 4);
            if (KoreanLyrics.apply(other, first, true) || countPlainOverlap(other, plain) >= need) {
                other.source = first.source + " · " + other.source;
                return other;
            }
        }
        return first;
    }

    /** One provider only (for "ask this one first"). */
    private static Result lookupOne(Context c, Player.Track t, String id, boolean wantKoSub) {
        String artist = primaryArtist(t.artist), name = t.name == null ? "" : t.name.trim(), clean = cleanTitle(name);
        String ytmVid = ytmVideoId(t);
        Result r = null;
        try {
            switch (id) {
                case SRC_YTM: r = lookupYtm(ytmVid); break;
                case SRC_LRCLIB: r = lookupLrclib(artist, name, clean, t.album, t.duration / 1000L, YouTubeMusic.isVideoTrack(t)); break;
                case SRC_BUGS: r = BugsLyrics.find(artist, clean); break;
                case SRC_NETEASE: r = lookupNetEase(artist, name, clean, t.duration, wantKoSub); break;
                case SRC_QQ: r = lookupQqMusic(artist, name, clean, t.duration, wantKoSub); break;
                case SRC_KUGOU: r = lookupKugou(t, clean, isProviderEnabled(c, SRC_NETEASE), null); break;
                case SRC_SIMPMUSIC: r = lookupSimpMusic(ytmVid, artist, name, clean, t.duration); break;
                case SRC_MUSIXMATCH: r = lookupMusixmatch(c, artist, clean, t.duration); break;
                case SRC_LYRICSOVH: r = lookupLyricsOvh(artist, clean); break;
                default: return null;
            }
        } catch (Exception ignored) {}
        if (r == null) return null;
        if (SRC_YTM.equals(id)) { r.exact = !YouTubeMusic.isVideoTrack(t); r.off = SongVersion.differs(t); }
        r = forUpload(r, YouTubeMusic.isYtm(t) && YouTubeMusic.isVideoTrack(t));
        if (wantKoSub) extractDualKoreanLines(r);
        return finish(r, t.duration, wantKoSub);
    }

    /** Extracts the 11-char YouTube videoId when {@code t} is a YouTube Music track, or empty string otherwise. */
    static String ytmVideoId(Player.Track t) {
        if (t == null) return "";
        if (YouTubeMusic.isYtm(t)) return YouTubeMusic.sanitizeVideoId(YouTubeMusic.videoIdOf(t.uri));
        return "";
    }

    // ---- Provider 0: YouTube Music native timedLyricsModel (videoId-exact sync!) ----
    private static Result lookupYtm(String videoId) {
        if (videoId == null || videoId.isEmpty()) return null;
        try {
            return YouTubeMusic.fetchTimedLyricsSync(videoId);
        } catch (Exception ignored) {}
        return null;
    }

    /**
     * Parses YouTube Music's {@code /browse} response for an {@code MPLYt...} lyrics tab.
     * Supports {@code timedLyricsModel.lyricsData.timedLyricsData[]} (exact videoId-timed start/end cues)
     * and falls back to untimed {@code musicDescriptionShelfRenderer.description}.
     */
    static Result parseYtmTimedLyrics(JSONObject root) {
        if (root == null) return null;
        Result untimed = new Result();
        untimed.source = "YouTube Music";
        JSONArray timedArr = findFirstJsonArray(root, "timedLyricsData");
        if (timedArr != null && timedArr.length() > 0) {
            Result r = new Result();
            for (int i = 0; i < timedArr.length(); i++) {
                JSONObject item = timedArr.optJSONObject(i);
                if (item == null) continue;
                String line = item.isNull("lyricLine") ? "" : item.optString("lyricLine", "").trim();
                if (!line.isEmpty()) untimed.lines.add(new Line(-1, line));
                JSONObject cue = item.optJSONObject("cueRange");
                if (cue == null) continue;
                long start = parseCueMs(cue.opt("startTimeMilliseconds"));
                long end = parseCueMs(cue.opt("endTimeMilliseconds"));
                if (start < 0) continue;
                if (line.isEmpty()) {
                    // Explicit blank interlude cue closes the previous line cleanly
                    if (!r.lines.isEmpty()) {
                        Line prev = r.lines.get(r.lines.size() - 1);
                        if (!prev.explicitEnd && start > prev.time + 300L) {
                            prev.endTime = start;
                            prev.explicitEnd = true;
                        }
                    }
                    continue;
                }
                r.lines.add(new Line(start, end > start ? end : 0L, line, null, null));
            }
            if (!r.lines.isEmpty()) {
                r.lines.sort((a, b) -> Long.compare(a.time, b.time));
                // The cues run on to the next line's start, pauses included (13 s for a four-second line of 밤편지), so their
                // end says nothing about when the singing stops: left open, it is worked out from the song's pace.
                for (int i = 0; i + 1 < r.lines.size(); i++) {
                    Line l = r.lines.get(i);
                    if (l.endTime >= r.lines.get(i + 1).time - 100L) { l.endTime = 0L; l.explicitEnd = false; }
                }
                r.synced = true;
                r.source = "YouTube Music";
                return r;
            }
        }
        // Fallback: untimed description shelf inside the same lyrics tab
        JSONObject shelf = findFirstJsonObject(root, "musicDescriptionShelfRenderer");
        if (shelf != null) {
            JSONObject desc = shelf.optJSONObject("description");
            String plain = joinRunsText(desc);
            if (!plain.isEmpty()) {
                Result r = parse("", plain);
                if (r != null) { r.source = "YouTube Music"; return r; }
            }
        }
        return untimed.lines.isEmpty() ? null : untimed;
    }

    private static long parseCueMs(Object v) {
        if (v == null) return -1L;
        if (v instanceof Number) return ((Number) v).longValue();
        try { return Long.parseLong(String.valueOf(v).trim()); } catch (Exception e) { return -1L; }
    }

    private static JSONArray findFirstJsonArray(Object node, String key) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            JSONArray a = o.optJSONArray(key);
            if (a != null) return a;
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                JSONArray f = findFirstJsonArray(o.opt(it.next()), key);
                if (f != null) return f;
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                JSONArray f = findFirstJsonArray(a.opt(i), key);
                if (f != null) return f;
            }
        }
        return null;
    }

    private static JSONObject findFirstJsonObject(Object node, String key) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            JSONObject hit = o.optJSONObject(key);
            if (hit != null) return hit;
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                JSONObject f = findFirstJsonObject(o.opt(it.next()), key);
                if (f != null) return f;
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                JSONObject f = findFirstJsonObject(a.opt(i), key);
                if (f != null) return f;
            }
        }
        return null;
    }

    private static String joinRunsText(JSONObject o) {
        if (o == null) return "";
        String simple = o.optString("simpleText", "");
        if (!simple.isEmpty()) return simple.trim();
        JSONArray runs = o.optJSONArray("runs");
        if (runs == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < runs.length(); i++) {
            JSONObject r = runs.optJSONObject(i);
            if (r != null) sb.append(r.optString("text", ""));
        }
        return sb.toString().trim();
    }

    // ---- Provider: Musixmatch (official developer API with the user's own key) ----
    /**
     * matcher.subtitle.get (synced; needs a Musixmatch plan that includes subtitles), then matcher.lyrics.get.
     * The free plan returns only part of the lyrics plus a notice line — that notice is removed and the source is
     * marked "Musixmatch (일부)".
     */
    private static Result lookupMusixmatch(Context c, String artist, String title, long durMs) {
        if (c == null) c = Img.appContext;
        if (c == null) return null;
        String key = SecureVault.get(MainActivity.prefs(c), PREF_MXM_KEY);
        if (key == null || key.trim().isEmpty() || artist.isEmpty() || title.isEmpty()) return null;
        String base = "https://api.musixmatch.com/ws/1.1/";
        String q = "q_track=" + Spotify.enc(title) + "&q_artist=" + Spotify.enc(artist) + "&apikey=" + Spotify.enc(key.trim());
        try {
            String sub = base + "matcher.subtitle.get?" + q + "&subtitle_format=lrc"
                    + (durMs > 0 ? "&f_subtitle_length=" + (durMs / 1000L) + "&f_subtitle_length_max_deviation=4" : "");
            JSONObject o = getObj(sub, 5500);
            JSONObject body = mxmBody(o);
            JSONObject st = body == null ? null : body.optJSONObject("subtitle");
            if (st != null) {
                Result r = parse(st.optString("subtitle_body", ""), "");
                if (r != null && r.synced) { r.source = "Musixmatch"; return r; }
            }
        } catch (Exception ignored) {}
        try {
            JSONObject o = getObj(base + "matcher.lyrics.get?" + q, 5500);
            JSONObject body = mxmBody(o);
            JSONObject ly = body == null ? null : body.optJSONObject("lyrics");
            if (ly == null) return null;
            String text = ly.optString("lyrics_body", "");
            boolean partial = text.contains("NOT for Commercial use") || text.contains("*******");
            StringBuilder sb = new StringBuilder();
            for (String line : text.split("\n")) {
                String s = line.trim();
                if (s.startsWith("*******") || s.matches("^\\(\\d+\\)$")) continue;
                sb.append(line).append('\n');
            }
            Result r = parse("", sb.toString().trim());
            if (r != null) r.source = partial ? "Musixmatch (일부)" : "Musixmatch";
            return r;
        } catch (Exception ignored) {}
        return null;
    }

    private static JSONObject mxmBody(JSONObject o) {
        JSONObject msg = o == null ? null : o.optJSONObject("message");
        if (msg == null) return null;
        JSONObject h = msg.optJSONObject("header");
        if (h == null || h.optInt("status_code") != 200) return null;
        return msg.optJSONObject("body");
    }

    /**
     * Enriches a videoId-exact synced anchor (YouTube Music or SimpMusic videoId) with NetEase's word-by-word
     * timings and/or Korean subtitles while keeping every timestamp locked to the anchor's exact audio timeline.
     */
    private static Result enrichAnchoredSynced(Context c, Player.Track t, Result anchor, String artist, String name, String clean,
            long durMs, boolean wantKoSub, String skip) {
        if (anchor == null || !anchor.synced) return anchor;
        stripParts(anchor, t.artist);
        // the others are found by title and length: without the length it could be any recording's words
        if (durMs <= 0) return anchor;
        // asked at the same time as NetEase: a third opinion on the times
        java.util.concurrent.FutureTask<Result> other = null;
        if (isProviderEnabled(c, SRC_LRCLIB) && !SRC_LRCLIB.equals(skip) && durMs > 0) {
            other = new java.util.concurrent.FutureTask<>(() -> lookupLrclib(artist, name, clean, "", durMs / 1000L, false));
            new Thread(other, "lyrics-check").start();
        }
        boolean needKo = wantKoSub && !hasTranslations(anchor) && needsKoreanTranslation(anchor);
        boolean askNetEase = isProviderEnabled(c, SRC_NETEASE) && !SRC_NETEASE.equals(skip);
        boolean needWords = wordCoverage(anchor) < 0.6f;
        if (needWords || needKo) {
            Result ne = askNetEase ? lookupNetEase(artist, name, clean, durMs, wantKoSub) : null;
            Result words = ne != null && ne.synced && wordCoverage(ne) >= 0.6f ? stripCredits(ne) : null;
            Result third = null;
            try { if (other != null) third = other.get(6, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) {}
            // Kugou has the words of most Korean songs, which NetEase only has line by line, or for another recording
            boolean poor = words == null || words.off > 1000L || LyricSync.graftExact(anchor, words) == null;
            Result kg = needWords && poor && isProviderEnabled(c, SRC_KUGOU) && !SRC_KUGOU.equals(skip) ? lookupKugou(t, clean, askNetEase, anchor) : null;
            LyricSync.settle(anchor, third, ne, kg);
            if (ne != null && ne.synced && wantKoSub) extractDualKoreanLines(ne);
            // word by word onto the anchor's own lines: one shift for the whole song would let them drift apart where
            // the two versions differ
            boolean kgFirst = kg != null && (words == null || kg.off + 1000L < words.off);
            Result grafted = kgFirst ? LyricSync.graftExact(anchor, kg) : null;
            String by = grafted != null ? "Kugou" : "NetEase";
            if (grafted == null && words != null) grafted = LyricSync.graftExact(anchor, words);
            if (grafted == null && kg != null && !kgFirst) { grafted = LyricSync.graftExact(anchor, kg); by = "Kugou"; }
            if (needKo && ne != null && ne.synced && hasTranslations(ne)) {
                long delta = computeAlignmentDelta(anchor, ne);
                if (delta != Long.MIN_VALUE) copyTranslationsWithDelta(grafted != null ? grafted : anchor, ne, delta);
            }
            if (grafted != null) {
                // Keep the timing anchor AFTER " · " so sourceKey() tracks timing by the anchor source
                grafted.source = by + " · " + anchor.source;
                return grafted;
            }
        }
        // Skip extra QQ Music China-server round-trip when the user already has an LLM translation key configured
        if (wantKoSub && !LyricsTranslate.hasKey(c) && !hasTranslations(anchor) && needsKoreanTranslation(anchor)
                && isProviderEnabled(c, SRC_QQ) && !SRC_QQ.equals(skip)) {
            Result qq = lookupQqMusic(artist, name, clean, durMs, true);
            if (qq != null && qq.synced && hasTranslations(qq)) {
                long delta = computeAlignmentDelta(anchor, qq);
                if (delta != Long.MIN_VALUE) copyTranslationsWithDelta(anchor, qq, delta);
            }
        }
        return anchor;
    }

    /**
     * Lyrics anybody may have sent in, held against NetEase and Kugou ({@link #whoseTimes}) and given word timing.
     * {@code ne[0]}: what NetEase has, when that is still of use (its translation).
     */
    private static Result checked(Context c, Player.Track t, Result r, String artist, String name, String clean, boolean wantKoSub, String skip, Result text, Result[] ne) {
        Result netEase = null, better = r;
        if (wordCoverage(r) < 0.6f && isProviderEnabled(c, SRC_NETEASE) && !SRC_NETEASE.equals(skip)) {
            // LRCLIB only knows when each line starts; NetEase often has the same lyrics word by word
            netEase = lookupNetEase(artist, name, clean, t.duration, wantKoSub);
            better = preferWordTimed(r, netEase);
        }
        boolean worded = better != r;
        Result k = !worded || !together(r, netEase) ? kugou(c, t, clean, r, skip) : null;
        Result right = whoseTimes(r, netEase, k);
        if (right != r && right == k) {
            ne[0] = netEase;
            // the upload's own text first, then the one that was asked for
            if (text == null || !useTranscript(k, text)) useTranscript(k, r);
            return k;
        }
        if (right != r) {
            Result w = withWords(netEase, k, text);
            return w != null ? w : netEase;
        }
        if (worded) { better.off = r.off; return better; }
        ne[0] = netEase;
        Result w = withWords(r, k, text);
        return w != null ? w : r;
    }

    /** Both put the same lines at about the same moments. */
    private static boolean together(Result a, Result b) { return together(a, b, 400L); }

    private static boolean together(Result a, Result b, long maxSpread) {
        long d = computeAlignmentDelta(a, b, maxSpread);
        return d != Long.MIN_VALUE && Math.abs(d) <= 1_200L;
    }

    /**
     * LRCLIB takes entries from anybody, and those of older songs were often timed to another pressing or by guesswork:
     * a whole line late from the second line on (Rain Drop), eleven seconds off (터보, 회상). It is believed unless
     * NetEase ({@code ne}) or Kugou ({@code kg}), which list the recording by its length, say otherwise: the two agree on
     * other times, or it is alone against Kugou, which is timed word by word to the sound. {@code lr} when in doubt.
     */
    static Result whoseTimes(Result lr, Result ne, Result kg) {
        if (ne != null && (!ne.synced || ne.off > 1_500L || inLanguageOf(lr, ne) == null)) ne = null;
        if (kg != null && (!kg.synced || wordCoverage(kg) < 0.6f || inLanguageOf(lr, kg) == null)) kg = null;
        if (kg != null && together(lr, kg)) return lr;
        if (kg != null && kg.off <= 1_500L) {
            // the closer of the two decides: LOVE DIVE's is Kugou's that wanders
            if (ne != null && together(lr, ne, 200L)) return lr;
            if (ne != null && together(ne, kg)) return kg;
            if (ne != null && together(lr, ne, 600L)) return lr;
            return LyricSync.sameText(lr, kg) ? kg : lr;
        }
        // NetEase times by the line as well: alone it is believed only over an entry made for another length
        return ne != null && lr.off >= 2_000L && computeAlignmentDelta(lr, ne, 800L) == Long.MIN_VALUE && LyricSync.sameText(lr, ne) ? ne : lr;
    }

    /** {@code lines} with Kugou's word timing where NetEase had none; null when it has neither, or other lyrics. */
    private static Result kugouWords(Context c, Player.Track t, String clean, Result lines, String skip, Result other) {
        return wordCoverage(lines) >= 0.6f ? null : withWords(lines, kugou(c, t, clean, lines, skip), other);
    }

    private static Result kugou(Context c, Player.Track t, String clean, Result like, String skip) {
        return isProviderEnabled(c, SRC_KUGOU) && !SRC_KUGOU.equals(skip) ? lookupKugou(t, clean, isProviderEnabled(c, SRC_NETEASE), like) : null;
    }

    private static Result withWords(Result lines, Result k, Result other) {
        if (wordCoverage(lines) >= 0.6f) return null;
        if ("NetEase".equals(lines.source)) checkKoreanLines(lines, k, other);
        Result r = k == null || wordCoverage(k) < 0.6f ? null : LyricSync.graft(lines, k);
        if (r != null) { r.source = "Kugou · " + lines.source; r.off = lines.off; r.exact = lines.exact; }
        return r;
    }

    /** Fix a small transcription error only when another source confirms the timed Korean text. */
    static void checkKoreanLines(Result base, Result words, Result other) {
        KoreanLyrics.apply(base, words, false);
        if (base == null || words == null || other == null || !base.synced || !words.synced) return;
        if (other.source != null && !other.source.isEmpty() && (other.source.equals(base.source) || other.source.equals(words.source))) return;
        long dw = computeAlignmentDelta(base, words), d2 = other.synced ? computeAlignmentDelta(base, other) : 0;
        if (dw == Long.MIN_VALUE || d2 == Long.MIN_VALUE) return;
        Map<String, Line> plain = new HashMap<>();
        if (!other.synced) for (Line l : other.lines) plain.put(norm(l.text), l);
        for (int i = 0; i < base.lines.size(); i++) {
            Line l = base.lines.get(i);
            if (l.words != null || !hasHangul(l.text)) continue;
            Line w = nearLine(words, l.time - dw);
            if (w == null || !hasHangul(w.text)) continue;
            Line second = other.synced ? nearLine(other, l.time - d2) : plain.get(norm(w.text));
            if (second == null) continue;
            String agreed = norm(w.text), original = norm(l.text);
            if (agreed.length() < 5 || original.equals(agreed) || !agreed.equals(norm(second.text))
                    || Math.abs(agreed.length() - original.length()) > 2 || LyricsUncensor.count(w.text) > 0 || LyricsUncensor.count(second.text) > 0) continue;
            // A different line break or backing vocal must not replace the main vocal.
            int start = 0, end = 0, n = Math.min(original.length(), agreed.length());
            while (start < n && original.charAt(start) == agreed.charAt(start)) start++;
            while (start + end < n && original.charAt(original.length() - 1 - end) == agreed.charAt(agreed.length() - 1 - end)) end++;
            if (start + end < Math.max(original.length(), agreed.length()) - 2) continue;
            Line fixed = new Line(l.time, l.endTime, second.text, l.trans, null);
            fixed.explicitEnd = l.explicitEnd;
            base.lines.set(i, fixed);
        }
    }

    private static Line nearLine(Result r, long time) {
        Line found = null;
        for (Line l : r.lines) {
            if (Math.abs(l.time - time) > 450L) continue;
            if (found != null) return null;
            found = l;
        }
        return found;
    }

    /**
     * Lyrics from the provider chosen in Settings, which are used as they are: the others only say whether all its times
     * are off ({@link LyricSync#settle}), and Kugou lends its word timing where the provider has whole lines only.
     */
    private static Result helped(Context c, Player.Track t, Result r, String id) {
        if (t.durationGuessed || t.duration <= 0 || YouTubeMusic.isYtm(t) && YouTubeMusic.isVideoTrack(t)) return r;
        r = stripCredits(r, t.name, t.artist);
        if (r == null) return null;
        java.util.Map<String, java.util.concurrent.FutureTask<Result>> asked = new java.util.LinkedHashMap<>();
        for (String s : new String[]{SRC_LRCLIB, SRC_YTM, SRC_KUGOU}) {
            if (s.equals(id) || !isProviderEnabled(c, s)) continue;
            java.util.concurrent.FutureTask<Result> f = new java.util.concurrent.FutureTask<>(() -> lookupOne(c, t, s, false));
            asked.put(s, f);
            new Thread(f, "lyrics-check").start();
        }
        java.util.Map<String, Result> got = new HashMap<>();
        long until = System.currentTimeMillis() + 8_000L;
        for (Map.Entry<String, java.util.concurrent.FutureTask<Result>> e : asked.entrySet()) {
            try { got.put(e.getKey(), e.getValue().get(Math.max(1, until - System.currentTimeMillis()), java.util.concurrent.TimeUnit.MILLISECONDS)); } catch (Exception ignored) {}
        }
        Result kg = got.get(SRC_KUGOU);
        if (SRC_NETEASE.equals(id)) {
            checkKoreanLines(r, kg, got.get(SRC_YTM));
            checkKoreanLines(r, kg, got.get(SRC_LRCLIB));
        }
        LyricSync.settle(r, got.get(SRC_LRCLIB), got.get(SRC_YTM), kg);
        Result worded = wordCoverage(r) >= 0.6f || kg == null || wordCoverage(kg) < 0.6f ? null : LyricSync.graft(r, kg);
        if (worded == null) return r;
        worded.source = "Kugou · " + r.source;
        worded.off = r.off; worded.exact = r.exact;
        return worded;
    }

    /**
     * A music video is cut differently from the song (an intro, a pause in the story): lyrics found by title are timed to
     * the song and would run ahead or behind all the way. Unless they were made for this upload, or for a recording of
     * just this length, only their words are used.
     */
    static Result forUpload(Result r, boolean video) {
        if (!video || r == null || !r.synced || r.exact || (r.off >= 0 && r.off <= 1500L)) return r;
        Result out = new Result();
        out.source = r.source;
        for (Line l : r.lines) if (!l.text.trim().isEmpty()) out.lines.add(new Line(-1, 0, l.text, l.trans, null));
        return out;
    }

    /** The clock can come from a source with a poor Korean transcription. Prefer the exact
     * upload's plain text, then a Korean catalogue, then other matching plain entries. */
    static void koreanSource(Context c, Player.Track t, Result timed, Result plain, String skip, List<String> alternatives) {
        if (!KoreanLyrics.hasKoreanText(timed) || !timed.synced) return;
        String artist = primaryArtist(t.artist), title = cleanTitle(t.name);
        boolean exact = plain != null && "YouTube Music".equals(plain.source);
        if (exact && useTranscript(timed, plain)) return;
        if (!SRC_BUGS.equals(skip) && isProviderEnabled(c, SRC_BUGS) && useTranscript(timed, BugsLyrics.find(artist, title))) return;
        if (!exact && plain != null && ("LRCLIB".equals(plain.source) || "SimpMusic".equals(plain.source))
                && useTranscript(timed, plain)) return;
        // Entries outside the duration tolerance can still have the right text.
        if (isProviderEnabled(c, SRC_LRCLIB) && !SRC_LRCLIB.equals(skip)) {
            for (String body : alternatives) {
                Result candidate = parse("", body);
                if (candidate == null) continue;
                candidate.source = "LRCLIB";
                if (useTranscript(timed, candidate)) return;
            }
        }
    }

    private static boolean useTranscript(Result timed, Result plain) {
        if (!KoreanLyrics.apply(timed, plain, true)) return false;
        timed.source = plain.source + " · " + timed.source;
        return true;
    }

    /** All enabled providers in list order; {@code skip} = a provider already asked (null for none). */
    private static Result lookup(Context c, Player.Track t, boolean wantKoSub, String skip) {
        String artist = primaryArtist(t.artist);
        String name = t.name == null ? "" : t.name.trim();
        String clean = cleanTitle(name);
        String ytmVid = ytmVideoId(t);
        final boolean video = YouTubeMusic.isYtm(t) && YouTubeMusic.isVideoTrack(t);
        long durSec = t.duration / 1000L;
        Result bestSynced = null;
        Result plainFallback = null;

        // 0a) YouTube Music native timedLyricsModel (videoId-exact sync: zero master-offset drift!)
        if (!ytmVid.isEmpty() && isProviderEnabled(c, SRC_YTM) && !SRC_YTM.equals(skip)) {
            Result r = lookupYtm(ytmVid);
            if (r != null) {
                // a video is given its song's lyrics with the song's times, however much longer it is (야생화: 118 s)
                r.exact = !video;
                if (video) { r.off = SongVersion.differs(t); r = forUpload(r, true); }
                if (wantKoSub) extractDualKoreanLines(r);
                if (r.synced) {
                    // a moment only: without the length they are shown as they are, and completed once it is known (lengthKnown)
                    if (t.durationGuessed) takeLength(t, 1_500L);
                    r = enrichAnchoredSynced(c, t, r, artist, name, clean, t.duration, wantKoSub, skip);
                    return finish(r, t.duration, wantKoSub);
                } else if (plainFallback == null) {
                    plainFallback = r;
                }
            }
        }

        // 0b) SimpMusic direct videoId endpoint (community LRC timed directly to this exact YouTube videoId)
        boolean simpVidTried = false;
        if (!ytmVid.isEmpty() && isProviderEnabled(c, SRC_SIMPMUSIC) && !SRC_SIMPMUSIC.equals(skip)) {
            simpVidTried = true;
            if (t.durationGuessed) takeLength(t, 1_500L);
            Result r = lookupSimpMusicByVideoId(ytmVid, t.duration);
            if (r != null) {
                r.exact = true;
                if (wantKoSub) extractDualKoreanLines(r);
                if (r.synced && t.duration > 0 && !video) {
                    // sent in under this very video, but often the same file as LRCLIB's, with times made for another pressing
                    Result own = checked(c, t, r, artist, name, clean, wantKoSub, skip, plainFallback, new Result[1]);
                    if (!own.source.endsWith(r.source)) return finish(own, t.duration, wantKoSub);
                }
                if (r.synced) {
                    r = enrichAnchoredSynced(c, t, r, artist, name, clean, t.duration, wantKoSub, skip);
                    return finish(r, t.duration, wantKoSub);
                } else if (plainFallback == null) {
                    plainFallback = r;
                }
            }
        }

        // Duration-matched providers below need a real track duration if the listing only gave a guess
        if (t.durationGuessed) {
            takeLength(t);
            durSec = t.duration / 1000L;
        }

        // 1) LRCLIB
        List<String> alternatives = new ArrayList<>();
        Result netEase = null, latin = null;
        boolean netEaseAsked = false;
        if (isProviderEnabled(c, SRC_LRCLIB) && !SRC_LRCLIB.equals(skip)) {
            Result r = lookupLrclib(artist, name, clean, t.album, durSec, video, alternatives);
            r = inLanguageOf(plainFallback, r);
            if (r != null && r.synced && LyricScript.latinized(r) && (LyricScript.asian(name) || LyricScript.asian(artist) || LyricScript.asian(plainFallback))) {
                latin = r;          // "Omoidasu no wa kimi no uta": only when nobody has it in its own letters
                r = null;
            }
            if (r != null && r.synced) {
                Result[] ne = new Result[1];
                r = checked(c, t, r, artist, name, clean, wantKoSub, skip, plainFallback, ne);
                netEase = ne[0];
                netEaseAsked = netEase != null || r.source.contains("NetEase");
            }
            // the upload's own text, where LRCLIB's writer heard something else
            if (r != null && r.synced && plainFallback != null && "YouTube Music".equals(plainFallback.source)
                    && !r.source.startsWith("YouTube Music")) useTranscript(r, plainFallback);
            r = forUpload(r, video);
            if (r != null) {
                if (wantKoSub) extractDualKoreanLines(r);
                if (r.synced) {
                    if (hasTranslations(r) || !wantKoSub || !needsKoreanTranslation(r)) return finish(r, t.duration, wantKoSub);
                    bestSynced = r;
                } else if (plainFallback == null) plainFallback = r;
            }
        }

        // 2) NetEase Cloud Music (YRC word-sync + LRC + native Korean tlyric)
        if (isProviderEnabled(c, SRC_NETEASE) && !SRC_NETEASE.equals(skip)) {
            Result r = inLanguageOf(plainFallback, netEaseAsked ? netEase : lookupNetEase(artist, name, clean, t.duration, wantKoSub));
            if (r != null && r.synced) {
                Result worded = kugouWords(c, t, clean, r, skip, plainFallback);
                if (worded != null) r = worded;
            }
            r = forUpload(r, video);
            if (r != null) {
                if (wantKoSub) extractDualKoreanLines(r);
                koreanSource(c, t, r, plainFallback, skip, alternatives);
                if (r.synced) {
                    if (hasTranslations(r) || bestSynced == null) {
                        if (hasTranslations(r) || !wantKoSub || !needsKoreanTranslation(r)) return finish(r, t.duration, wantKoSub);
                        bestSynced = r;
                    }
                } else if (plainFallback == null) plainFallback = r;
            }
        }

        // 3) QQ Music (LRC + native Korean trans track)
        if (isProviderEnabled(c, SRC_QQ) && !SRC_QQ.equals(skip)) {
            Result r = forUpload(inLanguageOf(plainFallback, lookupQqMusic(artist, name, clean, t.duration, wantKoSub)), video);
            if (r != null) {
                if (wantKoSub) extractDualKoreanLines(r);
                koreanSource(c, t, r, plainFallback, skip, alternatives);
                if (r.synced) {
                    if (hasTranslations(r)) return finish(r, t.duration, wantKoSub);
                    if (bestSynced == null) bestSynced = r;
                } else if (plainFallback == null) plainFallback = r;
            }
        }

        if (bestSynced != null) return finish(bestSynced, t.duration, wantKoSub);

        // 4) Kugou Lyrics
        if (isProviderEnabled(c, SRC_KUGOU) && !SRC_KUGOU.equals(skip)) {
            Result r = forUpload(inLanguageOf(plainFallback, lookupKugou(t, clean, isProviderEnabled(c, SRC_NETEASE), plainFallback)), video);
            if (r != null) {
                if (wantKoSub) extractDualKoreanLines(r);
                koreanSource(c, t, r, plainFallback, skip, alternatives);
                if (r.synced) return finish(r, t.duration, wantKoSub);
                if (plainFallback == null) plainFallback = r;
            }
        }

        // 5) SimpMusic Lyrics (fuzzy search fallback if videoId lookup didn't hit)
        if (isProviderEnabled(c, SRC_SIMPMUSIC) && !SRC_SIMPMUSIC.equals(skip)) {
            Result r = forUpload(lookupSimpMusic(simpVidTried ? "" : ytmVid, artist, name, clean, t.duration), video);
            if (r != null) {
                if (wantKoSub) extractDualKoreanLines(r);
                if (r.synced) return finish(r, t.duration, wantKoSub);
                if (plainFallback == null) plainFallback = r;
            }
        }

        // 6) Musixmatch (the user's own API key)
        if (isProviderEnabled(c, SRC_MUSIXMATCH) && !SRC_MUSIXMATCH.equals(skip)) {
            Result r = forUpload(lookupMusixmatch(c, artist, clean, t.duration), video);
            if (r != null) {
                if (wantKoSub) extractDualKoreanLines(r);
                if (r.synced) return finish(r, t.duration, wantKoSub);
                if (plainFallback == null) plainFallback = r;
            }
        }

        latin = forUpload(latin, video);
        if (latin != null && (latin.synced || plainFallback == null)) return finish(latin, t.duration, wantKoSub);
        if (plainFallback != null) return finish(plainFallback, t.duration, wantKoSub);

        // A Korean transcript can stand alone even when there was no clock to attach it to.
        if ((hasHangul(artist) || hasHangul(clean)) && !SRC_BUGS.equals(skip) && isProviderEnabled(c, SRC_BUGS)) {
            Result bugs = BugsLyrics.find(artist, clean);
            if (bugs != null) return bugs;
        }
        Result text = alternateTranscript(alternatives);
        if (text != null) return text;

        // 7) lyrics.ovh (plain text fallback)
        if (isProviderEnabled(c, SRC_LYRICSOVH) && !SRC_LYRICSOVH.equals(skip)) {
            Result r = lookupLyricsOvh(artist, clean);
            if (r != null) return finish(r, t.duration, wantKoSub);
        }
        return null;
    }

    /** {@code r}, unless it is the Japanese version of a song whose own text ({@code text}) is Korean, or the other way round. */
    static Result inLanguageOf(Result text, Result r) {
        if (text == null || r == null) return r;
        return LyricScript.korean(text) && LyricScript.japanese(r) || LyricScript.japanese(text) && LyricScript.korean(r) ? null : r;
    }

    private static Result finish(Result r, long trackDurationMs, boolean wantKoSub) {
        if (!wantKoSub) for (Line l : r.lines) l.trans = null;
        return finalizeEndTimes(r, trackDurationMs);
    }

    private static String primaryArtist(String a) {
        if (a == null) return "";
        int i = a.indexOf(',');
        if (i > 0) a = a.substring(0, i);
        int j = a.indexOf('&');
        if (j > 0) a = a.substring(0, j);
        return a.trim();
    }

    /** Penalizes mismatched variants (live / remix / acoustic / cover / sped up) when the target track isn't one. */
    static boolean isVersionMismatch(String targetTitle, String candTitle) {
        String t = targetTitle == null ? "" : targetTitle.toLowerCase(Locale.ROOT);
        String c = candTitle == null ? "" : candTitle.toLowerCase(Locale.ROOT);
        String[] tags = {"live", "remix", "acoustic", "instrumental", "karaoke", "sped up", "slowed", "nightcore", "cover", "piano ver"};
        for (String tag : tags) {
            if (c.contains(tag) && !t.contains(tag)) return true;
        }
        return false;
    }

    static String norm(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    // ---- Provider 1: LRCLIB ----
    private static Result lookupLrclib(String artist, String name, String clean, String album, long dur, boolean video) {
        List<String> alternatives = new ArrayList<>();
        Result result = lookupLrclib(artist, name, clean, album, dur, video, alternatives);
        return result != null ? result : alternateTranscript(alternatives);
    }

    private static Result lookupLrclib(String artist, String name, String clean, String album, long dur, boolean video, List<String> alternatives) {
        String q = "artist_name=" + Spotify.enc(artist) + "&track_name=" + Spotify.enc(name);
        Result plain = null, kept = null;
        // for a video every entry is needed, to see whose times they are
        if (!video) try {
            JSONObject o = getObj(LRCLIB + "get-cached?" + q + "&album_name=" + Spotify.enc(album == null ? "" : album) + "&duration=" + dur, 5000);
            if (o != null && (dur <= 0 || Math.abs(o.optDouble("duration", dur) - dur) <= 1.5)) {
                Result r = parse(o.optString("syncedLyrics", ""), o.optString("plainLyrics", ""));
                if (r != null) {
                    r.source = "LRCLIB";
                    if (r.synced) {
                        r.off = Math.round(1000 * Math.abs(o.optDouble("duration", dur) - dur));
                        if (!LyricScript.latinized(r) && !stopsEarly(r, dur)) return r;
                        kept = r;       // somebody may have typed all of it, or in its own letters
                    } else plain = r;
                }
            }
        } catch (Exception ignored) {}
        Result r = searchLrclib(q, artist, name, dur, alternatives);
        if (r != null) { r.source = "LRCLIB"; if (r.synced) return fuller(kept, r); if (plain == null) plain = r; }
        if (!clean.equals(name)) {
            r = searchLrclib("artist_name=" + Spotify.enc(artist) + "&track_name=" + Spotify.enc(clean), artist, clean, dur, alternatives);
            if (r != null) { r.source = "LRCLIB"; if (r.synced) return fuller(kept, r); if (plain == null) plain = r; }
        }
        r = searchLrclib("q=" + Spotify.enc((artist + " " + clean).trim()), artist, clean, dur, alternatives);
        if (r != null) { r.source = "LRCLIB"; if (r.synced) return fuller(kept, r); if (plain == null) plain = r; }
        if (!video) try {
            JSONObject o = getObj(LRCLIB + "get?" + q + "&duration=" + dur, 7000);
            if (o != null && (dur <= 0 || Math.abs((long) o.optDouble("duration", dur) - dur) <= 3)) {
                r = parse(o.optString("syncedLyrics", ""), o.optString("plainLyrics", ""));
                if (r != null) { r.source = "LRCLIB"; if (r.synced) return fuller(kept, r); if (plain == null) plain = r; }
            }
        } catch (Exception ignored) {}
        // A title-only search also finds records indexed under the other spelling of a bilingual artist.
        // Use a compact query for Korean titles and verify both fields locally before using a match.
        if (hasHangul(clean) && !artist.isEmpty()) {
            String compact = clean.replaceAll("[\\s\\p{Z}]+", "");
            r = searchLrclib("track_name=" + Spotify.enc(compact), artist, clean, dur, alternatives);
            if (r != null) { r.source = "LRCLIB"; if (r.synced) return fuller(kept, r); if (plain == null) plain = r; }
        }
        return kept != null ? kept : plain;
    }

    /** The last line comes long before the end: a text its writer never finished, or a song with a long way out. */
    private static boolean stopsEarly(Result r, long durSec) {
        return durSec > 0 && !r.lines.isEmpty() && r.lines.get(r.lines.size() - 1).time < durSec * 650L;
    }

    /** {@code kept}, unless {@code other} is in the song's own letters or goes on for longer. */
    private static Result fuller(Result kept, Result other) {
        if (kept == null || (LyricScript.latinized(kept) && !LyricScript.latinized(other))) return other;
        return other.lines.get(other.lines.size() - 1).time > kept.lines.get(kept.lines.size() - 1).time + 25_000L ? other : kept;
    }

    private static Result alternateTranscript(List<String> alternatives) {
        for (String text : alternatives) {
            Result result = parse("", text);
            if (KoreanLyrics.hasKoreanText(result)) {
                result.source = "LRCLIB";
                return result;
            }
        }
        return null;
    }

    private static boolean sameArtist(String wanted, String found) {
        String target = norm(wanted);
        if (target.isEmpty()) return false;
        if (target.equals(norm(found))) return true;
        List<String> actual = YouTubeMusic.splitArtists(found);
        for (String a : YouTubeMusic.splitArtists(wanted)) {
            String key = norm(a);
            if (!key.isEmpty()) for (String b : actual) if (key.equals(norm(b))) return true;
        }
        return false;
    }

    private static String plainText(JSONObject entry) {
        String text = entry.isNull("plainLyrics") ? "" : entry.optString("plainLyrics", "").trim();
        if (!text.isEmpty() || entry.isNull("syncedLyrics")) return text;
        Result synced = parse(entry.optString("syncedLyrics"), "");
        if (synced == null) return "";
        StringBuilder plain = new StringBuilder();
        for (Line l : synced.lines) plain.append(l.text).append('\n');
        return plain.toString().trim();
    }

    /** The words of every LRCLIB entry of this song, whatever their timing; null when it didn't answer. */
    private static List<String> lrclibTexts(String artist, String title) {
        try {
            String body = getText(LRCLIB + "search?artist_name=" + Spotify.enc(artist) + "&track_name=" + Spotify.enc(title), 5500);
            if (body == null) return null;
            JSONArray a = new JSONArray(body);
            List<String> out = new ArrayList<>();
            for (int i = 0; i < a.length() && out.size() < 10; i++) {
                String text = plainText(a.getJSONObject(i));
                if (!text.isEmpty() && !out.contains(text)) out.add(text);
            }
            return out;
        } catch (Exception e) { return null; }
    }

    /** For words still masked: LRCLIB's entries under any spelling of the artist, and YouTube Music's own text. */
    private static List<String> moreTexts(Context ctx, Player.Track t, String artist, String title) {
        List<String> out = new ArrayList<>();
        if (isProviderEnabled(ctx, SRC_LRCLIB)) {
            java.util.Set<String> names = new java.util.LinkedHashSet<>(YouTubeMusic.splitArtists(t.artist));
            names.remove(artist);
            int asked = 0;
            for (String n : names) {
                if (asked++ >= 2) break;
                List<String> l = lrclibTexts(n, title);
                if (l != null) out.addAll(l);
            }
        }
        Result y = isProviderEnabled(ctx, SRC_YTM) ? lookupYtm(ytmVideoId(t)) : null;
        if (y != null) {
            StringBuilder sb = new StringBuilder();
            for (Line l : y.lines) sb.append(l.text).append('\n');
            out.add(sb.toString());
        }
        return out;
    }

    private static Result searchLrclib(String q, String wantArtist, String wantTitle, long dur, List<String> alternatives) {
        try {
            String body = getText(LRCLIB + "search?" + q, 5500);
            if (body == null) return null;
            JSONArray a = new JSONArray(body);
            JSONObject best = null;
            long bestScore = Long.MAX_VALUE;
            List<JSONObject> close = new ArrayList<>(), elsewhere = new ArrayList<>();
            List<Long> scores = new ArrayList<>();
            String nTitle = norm(cleanTitle(wantTitle));
            String nArtist = norm(wantArtist);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String cTitle = o.optString("trackName", "");
                String cArtist = o.optString("artistName", "");
                if (isVersionMismatch(wantTitle, cTitle)) continue;
                boolean exactTitle = !nTitle.isEmpty() && nTitle.equals(norm(cleanTitle(cTitle)));
                if (q.startsWith("track_name=") && (!exactTitle || !sameArtist(wantArtist, cArtist))) continue;
                if (exactTitle && hasHangul(wantArtist) && hasHangul(cArtist) && !sameArtist(wantArtist, cArtist)) continue;
                // the exact length matters: two seconds more is often a longer intro or interlude, i.e. other times
                double d = dur <= 0 ? 0 : Math.abs(o.optDouble("duration", 0) - dur);
                boolean synced = !o.isNull("syncedLyrics") && !o.optString("syncedLyrics", "").isEmpty();
                if (d > 4 || (q.startsWith("track_name=") && (dur <= 0 || o.optDouble("duration", 0) <= 0))) {
                    if (synced && elsewhere.size() < 12) elsewhere.add(o);
                    // Save the text from this response, never its clock. No second search on the playback path.
                    if (alternatives.size() < 6 && exactTitle && sameArtist(wantArtist, cArtist)) {
                        String bodyText = plainText(o);
                        if (hasHangul(bodyText) && !alternatives.contains(bodyText)) alternatives.add(bodyText);
                    }
                    continue;
                }
                boolean plain = !o.isNull("plainLyrics") && !o.optString("plainLyrics", "").isEmpty();
                if (!synced && !plain) continue;
                long score = Math.round((d <= 1 ? 0 : d - 1) * 50) + (synced ? 0 : 200);
                if (!nTitle.isEmpty() && !norm(cleanTitle(cTitle)).contains(nTitle) && !nTitle.contains(norm(cleanTitle(cTitle)))) score += 120;
                if (!nArtist.isEmpty() && !norm(cArtist).contains(nArtist) && !nArtist.contains(norm(cArtist))) score += 120;
                if (score < bestScore) { bestScore = score; best = o; }
                if (synced) { close.add(o); scores.add(score); }
            }
            // several people timed the same recording: take the version most of the others agree with
            List<Result> timed = new ArrayList<>();
            List<JSONObject> from = new ArrayList<>();
            for (int i = 0; i < close.size() && timed.size() < 12; i++) if (scores.get(i) <= bestScore + 50) {
                Result r = parse(close.get(i).optString("syncedLyrics", ""), "");
                if (r != null && r.synced) { timed.add(r); from.add(close.get(i)); }
            }
            dropWorse(timed, from, hasHangul(wantTitle) || hasHangul(wantArtist), LyricScript.asian(wantTitle) || LyricScript.asian(wantArtist));
            if (from.size() > 0 && from.size() < 3 && !from.contains(best) && !best.isNull("syncedLyrics")) best = from.get(0);
            // (one file entered five times is still one opinion: SHEESH)
            List<Result> voices = new ArrayList<>();
            for (Result x : timed) {
                boolean again = false;
                for (Result y : voices) again |= LyricSync.sameStarts(x, y, 20L);
                if (!again) voices.add(x);
            }
            Result r = timed.size() >= 3 ? LyricSync.mostAgreed(voices.size() >= 3 ? voices : timed)
                    : best == null ? null : parse(best.optString("syncedLyrics", ""), best.optString("plainLyrics", ""));
            if (r != null && r.synced) {
                r.off = Math.round(1000 * Math.abs(best.optDouble("duration", 0) - dur));
                // the same times are listed for other lengths too (the album version's, put on the video): whose are they?
                int same = 0;
                for (JSONObject o : elsewhere) {
                    Result x = parse(o.optString("syncedLyrics", ""), "");
                    if (x != null && x.synced && LyricSync.sameStarts(x, r, 400L)) same++;
                }
                if (same >= Math.max(1, timed.size())) r.off = 5000L;
            }
            return r;
        } catch (Exception e) { return null; }
    }

    /** Leaves out what is spelled in Latin letters, in Japanese, or broken off, when another has the whole song in its own. */
    static void dropWorse(List<Result> timed, List<JSONObject> from, boolean koreanName, boolean asianName) {
        boolean korean = false;
        int own = 0, latin = 0;
        long last = 0;
        for (Result r : timed) { korean |= LyricScript.korean(r); if (LyricScript.asian(r)) own++; else if (LyricScript.latinized(r)) latin++; }
        // (a Spanish song somebody added a Korean translation to is not spelled out Korean)
        boolean asian = own > 0 && (asianName || own >= latin);
        for (int pass = 0; pass < 2; pass++) {
            for (Result r : timed) last = Math.max(last, r.lines.get(r.lines.size() - 1).time);
            for (int i = timed.size() - 1; i >= 0; i--) {
                Result r = timed.get(i);
                boolean out = pass == 0 ? asian && LyricScript.latinized(r) || korean && koreanName && LyricScript.japanese(r)
                        : r.lines.get(r.lines.size() - 1).time < last * 0.65;
                if (out) { timed.remove(i); from.remove(i); }
            }
            last = 0;
        }
    }

    /** Prefer verified artist names (including aliases) over a closer duration for a namesake song. */
    static int artistMatch(JSONObject item, String artist) {
        JSONArray artists = item.optJSONArray("artists");
        if (artists == null) artists = item.optJSONArray("ar");
        String want = norm(artist);
        if (artists == null || want.isEmpty()) return 0;
        boolean comparable = false;
        for (int i = 0; i < artists.length(); i++) {
            JSONObject a = artists.optJSONObject(i);
            if (a == null) continue;
            List<String> names = YouTubeMusic.splitArtists(a.optString("name"));
            for (String key : new String[]{"alias", "alia", "transNames"}) {
                JSONArray aliases = a.optJSONArray(key);
                if (aliases != null) for (int j = 0; j < aliases.length(); j++) names.add(aliases.optString(j));
            }
            for (String n : names) {
                if (norm(n).equals(want)) return 1;
                comparable |= hasHangul(artist) && hasHangul(n);
            }
        }
        return comparable ? -1 : 0;
    }

    // ---- Provider 2: NetEase Cloud Music (YRC + LRC + native Korean tlyric) ----
    private static Result lookupNetEase(String artist, String origTitle, String clean, long durMs, boolean wantKoSub) {
        try {
            clean = neteaseTitle(clean);
            JSONArray songs = neteaseSongs(artist, clean);
            if (songs == null || songs.length() == 0) return null;
            java.util.TreeMap<Long, JSONObject> byScore = new java.util.TreeMap<>();
            String nTitle = norm(clean);
            boolean verified = false;
            for (int i = 0; i < songs.length(); i++) {
                JSONObject item = songs.optJSONObject(i);
                if (item == null) continue;
                String cname = item.optString("name", "");
                if (isVersionMismatch(origTitle, cname)) continue;
                long d = item.optLong("duration", 0);
                long diff = (durMs > 0 && d > 0) ? Math.abs(d - durMs) : 0;
                if (durMs > 0 && d > 0 && diff > 4500) continue;     // only words are taken from it; they are fitted line by line
                String title = norm(cleanTitle(cname));
                if (title.isEmpty() || (!nTitle.isEmpty() && !title.contains(nTitle) && !nTitle.contains(title))) continue;
                int match = artistMatch(item, artist);
                if (match < 0 || (verified && match == 0) || item.optLong("id", -1) <= 0) continue;
                if (!verified && match > 0) { byScore.clear(); verified = true; }
                long score = diff + i * 150L + (title.equals(nTitle) ? 0L : 1000L);
                byScore.putIfAbsent(score, item);
            }
            // one song is often listed several times, and only some of the listings are timed word by word
            JSONObject lyr = null, selected = null;
            Result out = null;
            boolean koreanName = hasHangul(artist) || hasHangul(origTitle);
            int asked = 0;
            for (Map.Entry<Long, JSONObject> cand : byScore.entrySet()) {
                if (asked++ >= 3 || (asked > 1 && cand.getKey() >= 3000)) break;
                JSONObject l = getObj("https://music.163.com/api/song/lyric/v1?id=" + cand.getValue().optLong("id") + "&cp=false&tv=0&lv=0&rv=0&kv=0&yv=0&ytv=0&yrv=0", 5500);
                if (l == null) continue;
                JSONObject yrc = l.optJSONObject("yrc");
                Result r = yrc == null ? null : parseYrc(yrc.optString("lyric", ""));
                if (r != null && r.synced) {
                    // the Japanese version is listed under the same name and length: look on for the Korean one
                    boolean other = koreanName && LyricScript.japanese(r);
                    if (!other || out == null) { out = r; lyr = l; selected = cand.getValue(); }
                    if (!other) break;
                    continue;
                }
                if (out == null || (koreanName && LyricScript.japanese(out))) {
                    JSONObject lrc = l.optJSONObject("lrc");
                    r = lrc == null ? null : parse(lrc.optString("lyric", ""), "");
                    if (r != null) { out = r; lyr = l; selected = cand.getValue(); }
                }
            }
            if (out == null) return null;
            out.source = "NetEase";
            long duration = selected.optLong("duration");
            out.off = durMs > 0 && duration > 0 ? Math.abs(duration - durMs) : 0;
            if (wordCoverage(out) > 0 && LyricsUncensor.count(out) > 0) {
                JSONObject lrc = lyr.optJSONObject("lrc");
                if (lrc != null) {
                    Result plain = parse(lrc.optString("lyric", ""), "");
                    if (plain != null) {
                        StringBuilder donor = new StringBuilder();
                        for (Line line : plain.lines) donor.append(line.text).append('\n');
                        LyricsUncensor.fill(out, java.util.Collections.singletonList(donor.toString()));
                    }
                }
            }
            if (wantKoSub) {
                JSONObject tlyr = lyr.optJSONObject("tlyric");
                String tStr = tlyr == null ? "" : tlyr.optString("lyric", "");
                if (hasHangul(tStr)) {
                    Result tr = parse(tStr, "");
                    if (tr != null && tr.synced) mergeTranslationByTime(out, tr);
                }
            }
            LyricHeader header = new LyricHeader(origTitle, artist, out.source);
            JSONObject lrc = lyr.optJSONObject("lrc");
            if (lrc != null) header.addTags(lrc.optString("lyric", ""));
            header.addTitle(selected.optString("name"));
            addArtists(header, selected.optJSONArray("artists"));
            addArtists(header, selected.optJSONArray("ar"));
            return stripCredits(out, origTitle, artist, header);
        } catch (Exception ignored) {}
        return null;
    }

    private static void addArtists(LyricHeader header, JSONArray singers) {
        if (singers == null) return;
        for (int i = 0; i < singers.length(); i++) {
            JSONObject a = singers.optJSONObject(i);
            if (a != null) header.addArtist(a.optString("name"));
        }
    }

    // ---- Provider 3: QQ Music (LRC + native Korean trans track) ----
    private static Result lookupQqMusic(String artist, String origTitle, String clean, long durMs, boolean wantKoSub) {
        try {
            String kw = (artist + " " + clean).trim();
            if (kw.isEmpty()) return null;
            JSONObject s = getObj("https://c.y.qq.com/soso/fcgi-bin/client_search_cp?w=" + Spotify.enc(kw) + "&p=1&n=8&format=json", 5500);
            JSONObject data = s == null ? null : s.optJSONObject("data");
            JSONObject songObj = data == null ? null : data.optJSONObject("song");
            JSONArray list = songObj == null ? null : songObj.optJSONArray("list");
            if (list == null || list.length() == 0) return null;
            JSONObject selected = null;
            long bestScore = Long.MAX_VALUE;
            String nTitle = norm(clean);
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.optJSONObject(i);
                if (item == null) continue;
                String cname = item.optString("songname", "");
                if (isVersionMismatch(origTitle, cname)) continue;
                long dMs = item.optLong("interval", 0) * 1000L;
                long diff = (durMs > 0 && dMs > 0) ? Math.abs(dMs - durMs) : 0;
                if (durMs > 0 && dMs > 0 && diff > 3000) continue;
                long score = diff + i * 150L;
                if (!nTitle.isEmpty() && !norm(cleanTitle(cname)).contains(nTitle) && !nTitle.contains(norm(cleanTitle(cname)))) score += 3000;
                if (score < bestScore) { bestScore = score; selected = item; }
            }
            if (selected == null) return null;
            String bestMid = selected.optString("songmid", "");
            if (bestMid.isEmpty()) return null;
            String lyrUrl = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=" + Spotify.enc(bestMid) + "&format=json&nobase64=0";
            JSONObject lyr = getObjWithHeader(lyrUrl, "Referer", "https://y.qq.com/", 5500);
            if (lyr == null) return null;
            String b64 = lyr.optString("lyric", "");
            if (b64.isEmpty()) return null;
            String lrcStr = new String(Base64.decode(b64, Base64.DEFAULT), StandardCharsets.UTF_8);
            Result out = parse(lrcStr, "");
            if (out == null) return null;
            out.source = "QQ Music";
            if (wantKoSub) {
                String tb64 = lyr.optString("trans", "");
                if (!tb64.isEmpty()) {
                    String tStr = new String(Base64.decode(tb64, Base64.DEFAULT), StandardCharsets.UTF_8);
                    if (hasHangul(tStr)) {
                        Result tr = parse(tStr, "");
                        if (tr != null && tr.synced) mergeTranslationByTime(out, tr);
                    }
                }
            }
            LyricHeader header = new LyricHeader(origTitle, artist, out.source);
            header.addTitle(selected.optString("songname"));
            addArtists(header, selected.optJSONArray("singer"));
            header.addTags(lrcStr);
            return stripCredits(out, origTitle, artist, header);
        } catch (Exception ignored) {}
        return null;
    }

    // ---- Provider 4: Kugou (word by word; the one that has it for most Korean songs) ----
    private static Result lookupKugou(Player.Track t, String title, boolean askNetEase, Result like) {
        java.util.Set<String> names = new java.util.LinkedHashSet<>();
        for (String n : YouTubeMusic.splitArtists(t.artist)) if (names.size() < 3 && n.indexOf('(') < 0) names.add(n);
        // It only finds a singer under the name it knows ("Busker Busker", "金光石"): NetEase lists the same names.
        if (askNetEase) names.addAll(neteaseArtists(primaryArtist(t.artist), t.name, title, t.duration));
        return stripCredits(KugouLyrics.find(names, neteaseTitle(title), t.name, t.durationGuessed ? 0L : t.duration,
                like == null ? null : r -> like.synced ? (ownTimes(like) ? LyricSync.graftExact(like, r) : LyricSync.graft(like, r)) != null : LyricSync.sameText(like, r)), t.name, t.artist);
    }

    private static final Map<String, JSONObject> NETEASE_SEARCHES = new java.util.concurrent.ConcurrentHashMap<>();

    private static JSONArray neteaseSongs(String artist, String title) throws Exception {
        String kw = (artist + " " + title).trim();
        if (kw.isEmpty()) return null;
        JSONObject s = NETEASE_SEARCHES.get(kw);
        if (s == null) {
            // ("search/get/web" answers in an encrypted form)
            s = getObj("https://music.163.com/api/search/get?s=" + Spotify.enc(kw) + "&type=1&limit=10", 5500);
            if (s == null) return null;
            if (NETEASE_SEARCHES.size() > 20) NETEASE_SEARCHES.clear();
            NETEASE_SEARCHES.put(kw, s);
        }
        JSONObject res = s.optJSONObject("result");
        return res == null ? null : res.optJSONArray("songs");
    }

    /** "新時代 - New Genesis", "怪獣の花唄 - Kaiju no Hanauta": YouTube adds the reading, the others know the first part. */
    static String neteaseTitle(String clean) {
        clean = clean.replaceAll("(?i)\\s*[(\\[][^)\\]]*\\bfrom\\b[^)\\]]*[)\\]]", "").trim();     // (ウタ from ONE PIECE FILM RED)
        int dash = clean.indexOf(" - ");
        return dash > 0 && clean.charAt(dash - 1) >= 0x3040 && clean.substring(dash + 3).matches("[\\p{ASCII}]+") ? clean.substring(0, dash).trim() : clean;
    }

    /** What NetEase calls the singers of this recording (at most two, best match first). */
    private static List<String> neteaseArtists(String artist, String origTitle, String clean, long durMs) {
        List<String> out = new ArrayList<>();
        try {
            clean = neteaseTitle(clean);
            JSONArray songs = neteaseSongs(artist, clean);
            String want = norm(clean);
            for (int i = 0; songs != null && i < songs.length() && out.size() < 2; i++) {
                JSONObject o = songs.getJSONObject(i);
                if (artistMatch(o, artist) < 0 || isVersionMismatch(origTitle, o.optString("name")) || Math.abs(o.optLong("duration") - durMs) > 4500) continue;
                String n = norm(cleanTitle(o.optString("name")));
                if (n.isEmpty() || want.isEmpty() || !(n.contains(want) || want.contains(n))) continue;
                JSONArray a = o.optJSONArray("artists");
                String s = a == null || a.length() == 0 ? "" : a.getJSONObject(0).optString("name");
                if (!s.isEmpty() && !out.contains(s)) out.add(s);
            }
        } catch (Exception ignored) {}
        return out;
    }

    // ---- Provider 5: SimpMusic Lyrics API (videoId-exact + community synced LRC) ----
    private static Result lookupSimpMusicByVideoId(String videoId, long durMs) {
        if (videoId == null || videoId.isEmpty()) return null;
        try {
            String body = getText("https://api-lyrics.simpmusic.org/v1/" + Spotify.enc(videoId), 4500);
            if (body == null || body.trim().isEmpty()) return null;
            String trimmed = body.trim();
            JSONArray arr;
            if (trimmed.startsWith("[")) arr = new JSONArray(trimmed);
            else {
                JSONObject root = new JSONObject(trimmed);
                arr = root.optJSONArray("data");
                if (arr == null) { arr = new JSONArray(); arr.put(root); }
            }
            long durSec = durMs / 1000L;
            JSONObject best = null;
            long bestScore = Long.MAX_VALUE;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String sync = o.optString("syncedLyrics", "");
                String plain = o.optString("plainLyrics", "");
                if (sync.isEmpty() && plain.isEmpty()) continue;
                long d = o.optLong("durationSeconds", o.optLong("duration", 0));
                if (d > 10000) d /= 1000L;
                long diff = (durSec > 0 && d > 0) ? Math.abs(d - durSec) : 0;
                if (durSec > 0 && d > 0 && diff > 4) continue;
                long score = diff * 25 + (sync.isEmpty() ? 200 : 0);
                if (score < bestScore) { bestScore = score; best = o; }
            }
            if (best == null) return null;
            Result r = parse(best.optString("syncedLyrics", ""), best.optString("plainLyrics", ""));
            if (r != null) r.source = "SimpMusic";
            return r;
        } catch (Exception ignored) {}
        return null;
    }

    private static Result lookupSimpMusic(String videoId, String artist, String origTitle, String clean, long durMs) {
        if (videoId != null && !videoId.isEmpty()) {
            Result direct = lookupSimpMusicByVideoId(videoId, durMs);
            if (direct != null && direct.synced) return direct;
        }
        try {
            String kw = (artist + " " + clean).trim();
            if (kw.isEmpty()) return null;
            String body = getText("https://api-lyrics.simpmusic.org/v1/search?q=" + Spotify.enc(kw), 5500);
            if (body == null) return null;
            JSONArray arr = body.trim().startsWith("[") ? new JSONArray(body) : new JSONObject(body).optJSONArray("data");
            if (arr == null || arr.length() == 0) return null;
            JSONObject best = null;
            long bestScore = Long.MAX_VALUE;
            long durSec = durMs / 1000L;
            String nTitle = norm(clean);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String ct = o.optString("songTitle", o.optString("title", ""));
                if (isVersionMismatch(origTitle, ct)) continue;
                long d = o.optLong("durationSeconds", o.optLong("duration", 0));
                if (d > 10000) d /= 1000L;
                long diff = (durSec > 0 && d > 0) ? Math.abs(d - durSec) : 0;
                if (durSec > 0 && d > 0 && diff > 3) continue;
                String sync = o.optString("syncedLyrics", "");
                String plain = o.optString("plainLyrics", "");
                if (sync.isEmpty() && plain.isEmpty()) continue;
                long score = diff * 40 + (diff <= 1 ? -20 : 0) + (sync.isEmpty() ? 220 : 0);
                if (!nTitle.isEmpty() && !norm(cleanTitle(ct)).contains(nTitle) && !nTitle.contains(norm(cleanTitle(ct)))) score += 150;
                if (score < bestScore) { bestScore = score; best = o; }
            }
            if (best == null) return null;
            Result r = parse(best.optString("syncedLyrics", ""), best.optString("plainLyrics", ""));
            if (r != null) r.source = "SimpMusic";
            return r;
        } catch (Exception ignored) {}
        return null;
    }

    // ---- Provider 6: lyrics.ovh (plain text fallback) ----
    private static Result lookupLyricsOvh(String artist, String title) {
        try {
            if (artist.isEmpty() || title.isEmpty()) return null;
            JSONObject o = getObj("https://api.lyrics.ovh/v1/" + Spotify.enc(artist) + "/" + Spotify.enc(title), 5500);
            if (o == null) return null;
            String plain = o.optString("lyrics", "").trim();
            if (plain.isEmpty()) return null;
            Result r = parse("", plain);
            if (r != null) r.source = "lyrics.ovh";
            return r;
        } catch (Exception ignored) {}
        return null;
    }

    // ---- Native Korean translation subtitle helpers (NO machine translation!) ----
    static boolean hasHangul(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= 0xAC00 && ch <= 0xD7A3) return true;
        }
        return false;
    }

    static boolean needsKoreanTranslation(Result r) {
        if (r == null || r.lines.isEmpty()) return false;
        int letters = 0, hangul = 0;
        for (Line l : r.lines) {
            if (l.text == null) continue;
            for (int i = 0; i < l.text.length(); i++) {
                char ch = l.text.charAt(i);
                if (Character.isLetter(ch)) {
                    letters++;
                    if (ch >= 0xAC00 && ch <= 0xD7A3) hangul++;
                }
            }
        }
        return letters >= 12 && (hangul / (float) letters) < 0.15f;
    }

    /**
     * Translate button (mod): translates r in full song context via Groq (GPT-OSS 120B primary, Qwen 3.8 27B fallback)
     * and caches the result permanently in local SQLite DB; done(true) on the main thread if lines were translated.
     */
    static void translateNow(String id, Result r, Consumer<Boolean> done) {
        translateNow(id, null, null, r, false, null, outcome -> { if (done != null) done.accept(outcome.ok); });
    }

    /** {@code onPart} (main thread, may be null): lines ready so far, for the screen only; r changes when the whole song is done. */
    static void translateNow(String id, String title, String artist, Result r, boolean forceRefresh,
                             Consumer<List<String>> onPart, Consumer<LyricsTranslate.Outcome> done) {
        final Context ctx = Img.appContext;
        TRANSLATE_POOL.execute(() -> {
            LyricsTranslate.Outcome outcome = new LyricsTranslate.Outcome(false, LyricsTranslate.Error.FAILED);
            try {
                // translate a copy, so the lyrics on screen never see half-filled lines
                Result copy = new Result();
                copy.synced = r.synced; copy.source = r.source;
                for (Line l : r.lines) copy.lines.add(new Line(l.time, l.endTime, l.text, null, l.words));
                outcome = LyricsTranslate.translateWithOutcome(ctx, id, title, artist, copy, forceRefresh,
                        onPart == null ? null : lines -> Spotify.MAIN.post(() -> onPart.accept(lines)));
                if (outcome.ok) {
                    final Result tr = copy;
                    Spotify.MAIN.post(() -> {
                        for (int i = 0; i < r.lines.size() && i < tr.lines.size(); i++) r.lines.get(i).trans = tr.lines.get(i).trans;
                        r.transEngine = tr.transEngine;
                    });
                }
            } catch (Throwable ignored) {}
            final LyricsTranslate.Outcome res = outcome;
            Spotify.MAIN.post(() -> { if (done != null) done.accept(res); });
        });
    }

    /** Can the translate button do anything for r: its own translations, or lines not in the app's language? */
    static boolean translatable(Context c, Result r) {
        if (r == null || r.lines.isEmpty()) return false;
        if (hasTranslations(r)) return true;
        String target = LyricsTranslate.targetLang(c);
        int foreign = 0;
        for (Line l : r.lines) {
            String t = l.text == null ? "" : l.text.trim();
            if (t.length() >= 2 && LyricsTranslate.hasLetters(t) && !LyricsTranslate.alreadyIn(t, target)) foreign++;
        }
        return foreign >= 2;
    }

    static boolean hasTranslations(Result r) {
        for (Line l : r.lines) if (l.trans != null && !l.trans.isEmpty()) return true;
        return false;
    }

    /**
     * Detects dual-language LRC where a non-Korean lyric line and its human-authored Korean translation
     * share the same timestamp (<= 150ms apart), merging the Korean line into {@code line.trans}.
     */
    static void extractDualKoreanLines(Result r) {
        if (r == null || !r.synced || r.lines.size() < 2) return;
        List<Line> merged = new ArrayList<>(r.lines.size());
        int i = 0;
        while (i < r.lines.size()) {
            Line a = r.lines.get(i);
            if (i + 1 < r.lines.size()) {
                Line b = r.lines.get(i + 1);
                if (Math.abs(b.time - a.time) <= 150L) {
                    boolean aKo = hasHangul(a.text);
                    boolean bKo = hasHangul(b.text);
                    if (!aKo && bKo) {
                        a.trans = b.text;
                        merged.add(a);
                        i += 2;
                        continue;
                    } else if (aKo && !bKo) {
                        b.trans = a.text;
                        merged.add(b);
                        i += 2;
                        continue;
                    }
                }
            }
            merged.add(a);
            i++;
        }
        r.lines.clear();
        r.lines.addAll(merged);
    }

    private static void mergeTranslationByTime(Result target, Result trans) {
        for (Line l : target.lines) {
            Line best = null;
            long bestDiff = 600L;
            for (Line tl : trans.lines) {
                long d = Math.abs(tl.time - l.time);
                if (d < bestDiff) { bestDiff = d; best = tl; }
            }
            if (best != null && best.text != null && !best.text.isEmpty() && !best.text.equals(l.text)) {
                l.trans = best.text;
            }
        }
    }

    // ---- Optional real-time Namuwiki song article lyrics & Korean translation lookup (default OFF; honest app UA) ----
    private static final Pattern HTML_TR = Pattern.compile("(?is)<tr\\b[^>]*>(.*?)</tr>");
    private static final Pattern HTML_TD = Pattern.compile("(?is)<td\\b[^>]*>(.*?)</td>");
    private static final Pattern HTML_DETAILS_LYRICS = Pattern.compile("(?is)<summary\\b[^>]*>[^<]*가사[^<]*</summary>(.*?)</details>");
    private static final Pattern HTML_RUBY_ANNO = Pattern.compile("(?is)<(?:rt|rp)\\b[^>]*>.*?</(?:rt|rp)>");
    private static final Pattern HTML_BREAK = Pattern.compile("(?i)<(?:br\\b[^>]*|/p\\s*|/div\\s*|/li\\s*)>");
    private static final Pattern HTML_TAG = Pattern.compile("<[^>]+>");
    private static final Pattern HTML_SCRIPT_STYLE = Pattern.compile("(?is)<(?:script|style|noscript)\\b[^>]*>.*?</(?:script|style|noscript)>");
    private static final Pattern HTML_ENTITY_NUM = Pattern.compile("&#(x?[0-9a-fA-F]+);");

    static final class NamuMatch {
        final List<String[]> pairs;
        final List<String> plain;
        NamuMatch(List<String[]> pairs, List<String> plain) {
            this.pairs = pairs == null ? new ArrayList<>() : pairs;
            this.plain = plain == null ? new ArrayList<>() : plain;
        }
        boolean hasLyrics() {
            return pairs.size() >= 3 || plain.size() >= 4;
        }
    }

    private static List<String> namuCandidates(String artist, String origTitle, String clean) {
        String base = !clean.isEmpty() ? clean : origTitle;
        List<String> out = new ArrayList<>(6);
        if (base == null || base.isEmpty()) return out;
        if (artist != null && !artist.isEmpty()) {
            // Handle "IVE (아이브)" -> try full artist name and primary/alias tokens
            String a = artist.trim();
            addUnique(out, base + "(" + a + ")");
            int par = a.indexOf('(');
            int parEnd = a.indexOf(')');
            if (par > 0 && parEnd > par) {
                String before = a.substring(0, par).trim();
                String inside = a.substring(par + 1, parEnd).trim();
                if (!before.isEmpty()) addUnique(out, base + "(" + before + ")");
                if (!inside.isEmpty()) addUnique(out, base + "(" + inside + ")");
            }
        }
        addUnique(out, base);
        addUnique(out, base + "(노래)");
        addUnique(out, base + "(곡)");
        if (origTitle != null && !origTitle.isEmpty() && !origTitle.equals(base)) addUnique(out, origTitle);
        return out;
    }

    private static void addUnique(List<String> list, String v) {
        if (v != null && !v.isEmpty() && !list.contains(v)) list.add(v);
    }

    /** Queries Namuwiki public song articles (honest app UA, stops immediately on Cloudflare/challenge pages). */
    private static NamuMatch fetchNamuwiki(String artist, String origTitle, String clean) {
        List<String> candidates = namuCandidates(artist, origTitle, clean);
        int tried = 0;
        for (String doc : candidates) {
            if (tried >= 4) break;
            tried++;
            try {
                String url = "https://namu.wiki/w/" + Spotify.enc(doc).replace("+", "%20");
                String html = getText(url, 5500);
                if (html == null || html.isEmpty()) continue;
                // Respect anti-bot / Cloudflare challenge responses: stop immediately without bypassing.
                if (isNamuChallengePage(html)) return null;
                // 9.5.31: only the song's own article — a bare title often lands on an unrelated article
                // (another song, a film, an astronomy page…) whose text was being shown as "lyrics"
                if (!isNamuSongArticle(html, artist, origTitle, clean)) continue;
                String songTitle = clean.isEmpty() ? origTitle : clean;
                List<String[]> pairs = parseNamuwikiHtml(html, songTitle);
                List<String> plain = parseNamuwikiPlainLines(html, songTitle);
                NamuMatch m = new NamuMatch(pairs, plain);
                if (m.hasLyrics()) return m;
            } catch (Exception ignored) {}
        }
        return null;
    }

    /**
     * Resolves final lyrics with Namuwiki as TOP priority:
     * - If Namuwiki has (original, Korean) pairs:
     *   - When a synced source matches the same song, merges Namuwiki's Korean translations (overwriting other
     *     providers' translations so Namuwiki always wins) while preserving synced timestamps.
     *   - When no synced source matches (or only plain/wrong-song lyrics exist), returns Namuwiki's lyrics directly.
     * - If Namuwiki has plain lyrics (e.g. Korean songs):
     *   - Keeps synced timestamps only when the synced text matches Namuwiki; otherwise returns Namuwiki directly.
     */
    static Result resolveWithNamuPriority(NamuMatch nm, Result other, boolean wantKoSub) {
        if (nm == null || !nm.hasLyrics()) return other;
        if (nm.pairs.size() >= 3) {
            if (other != null && other.synced && !other.lines.isEmpty()) {
                int minNeed = Math.max(2, Math.min(other.lines.size(), nm.pairs.size()) / 4);
                String[] before = new String[other.lines.size()];
                for (int i = 0; i < before.length; i++) before[i] = other.lines.get(i).trans;
                int matched = applyNamuwikiPairs(other, nm.pairs);
                if (matched < minNeed) for (int i = 0; i < before.length; i++) other.lines.get(i).trans = before[i];   // wrong page: undo
                if (matched >= minNeed) {
                    other.source = (other.source == null || other.source.isEmpty())
                            ? "Namuwiki" : ("Namuwiki · " + other.source);
                    return other;
                }
                // 9.5.31: synced lyrics exist and Namuwiki's text doesn't match them → Namuwiki found the wrong page
                if (other.lines.size() >= 8) return other;
            }
            Result res = new Result();
            res.synced = false;
            res.source = "Namuwiki";
            for (String[] pair : nm.pairs) {
                res.lines.add(new Line(-1, 0, pair[0], wantKoSub ? pair[1] : null, null));
            }
            return res;
        }
        if (nm.plain.size() >= 4) {
            if (other != null && other.synced && !other.lines.isEmpty()) {
                int minNeed = Math.max(2, Math.min(other.lines.size(), nm.plain.size()) / 4);
                if (countPlainOverlap(other, nm.plain) >= minNeed) {
                    other.source = (other.source == null || other.source.isEmpty())
                            ? "Namuwiki" : ("Namuwiki · " + other.source);
                    return other;
                }
                if (other.lines.size() >= 8) return other;   // see above
            }
            Result res = new Result();
            res.synced = false;
            res.source = "Namuwiki";
            for (String ln : nm.plain) res.lines.add(new Line(-1, ln));
            return res;
        }
        return other;
    }

    private static int countPlainOverlap(Result r, List<String> plain) {
        if (r == null || plain == null || plain.isEmpty()) return 0;
        String[] normPlain = new String[plain.size()];
        for (int i = 0; i < plain.size(); i++) normPlain[i] = norm(plain.get(i));
        int matched = 0;
        for (Line l : r.lines) {
            String nl = norm(l.text);
            if (nl.length() < 2) continue;
            for (String np : normPlain) {
                if (np.length() >= 2 && lineSimilarity(nl, np) >= 0.65f) {
                    matched++;
                    break;
                }
            }
        }
        return matched;
    }

    static boolean isNamuChallengePage(String html) {
        if (html == null || html.isEmpty()) return true;
        String head = html.length() > 4000 ? html.substring(0, 4000).toLowerCase(Locale.ROOT) : html.toLowerCase(Locale.ROOT);
        if (head.contains("just a moment") || head.contains("cf-browser-verification")
                || head.contains("challenge-platform") || head.contains("attention required")) return true;
        return !hasHangul(html);
    }

    /** Extracts the best collapsible "[ 가사 보기 ]" block from a Namuwiki song article (preferring full over TV Ver.). */
    private static String extractNamuLyricsBlock(String body) {
        Matcher dm = HTML_DETAILS_LYRICS.matcher(body);
        String best = null;
        int bestLen = 0;
        while (dm.find()) {
            String block = dm.group(1);
            if (block == null) continue;
            // Prefer the longest lyrics foldout (skips short TV Ver. / chorus snippets)
            if (block.length() > bestLen) {
                best = block;
                bestLen = block.length();
            }
        }
        return best;
    }

    /** Extracts plain lyrics lines from a Namuwiki song article's lyrics box (supports Korean-only songs too). */
    static List<String> parseNamuwikiPlainLines(String html) { return parseNamuwikiPlainLines(html, null); }

    static List<String> parseNamuwikiPlainLines(String html, String title) {
        List<String> out = new ArrayList<>();
        if (html == null || html.isEmpty()) return out;
        String body = HTML_SCRIPT_STYLE.matcher(html).replaceAll("");
        NamuRegion reg = namuLyricsRegion(body, title);
        if (reg == null) return out;
        String block = reg.foldout != null ? reg.foldout : (reg.lyricsHeading ? reg.html : null);
        if (block == null) return out;
        List<String> lines = namuBlockLines(block);
        // a foldout that is mostly page chrome isn't lyrics
        if (junkShare(lines) > .3f) return out;
        // a translated song ("original / Korean translation" alternating) is handled as pairs, not as plain lyrics
        if (isTranslationLayout(lines)) return out;
        for (String line : lines) {
            if (line.length() <= 180 && !isMetaLine(line) && !isJunkLine(line)) out.add(line);
        }
        return out;
    }

    /** The foldout's lines in order, without the member colour legend ("ALL 카리나 지젤 윈터 닝닝") at the top. */
    static List<String> namuBlockLines(String block) {
        List<String> lines = splitCellLines(block);
        while (!lines.isEmpty() && isMemberLegend(lines.get(0))) lines.remove(0);
        return lines;
    }

    /** "ALL 카리나 지젤 윈터 닝닝", "카리나 지젤 윈터 닝닝": short name tokens only, the part-colour key of a group song. */
    static boolean isMemberLegend(String line) {
        String t = line.trim();
        String[] tok = t.split("\\s+");
        if (tok.length < 3) return false;
        boolean all = tok[0].equalsIgnoreCase("ALL") || tok[0].equals("전원") || tok[0].equals("모두");
        int names = 0;
        for (String k : tok) {
            if (k.length() > 6) return false;
            if (hasHangul(k) || k.equalsIgnoreCase("ALL")) names++;
        }
        return all || names == tok.length && t.length() <= 40 && !t.matches(".*[,.!?~].*");
    }

    /**
     * Namuwiki writes a foreign song as original line + Korean translation (Japanese: + reading), strictly alternating.
     * A Korean song mixes English and Korean freely — treating its next Korean line as the "translation" of an
     * English line (9.5.30) mangled it: "Look at me go" got "재미 좀 볼" as a translation and Korean lines vanished.
     */
    static boolean isTranslationLayout(List<String> lines) {
        int foreign = 0, followed = 0, hangul = 0, orphan = 0;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (isMetaLine(l) || isJunkLine(l) || !hasLettersStr(l)) continue;
            if (!hasHangul(l)) {
                foreign++;
                if (i + 1 < lines.size() && hasHangul(lines.get(i + 1))) followed++;
            } else {
                hangul++;
                boolean afterForeign = (i >= 1 && !hasHangul(lines.get(i - 1)) && hasLettersStr(lines.get(i - 1)))
                        || (i >= 2 && hasHangul(lines.get(i - 1)) && !hasHangul(lines.get(i - 2)) && hasLettersStr(lines.get(i - 2)));
                if (!afterForeign) orphan++;
            }
        }
        return foreign >= 4 && hangul >= 4 && followed >= foreign * .85f && orphan <= hangul * .15f;
    }

    /** Extracts (original, Korean translation) line pairs from a Namuwiki song article's HTML. */
    static List<String[]> parseNamuwikiHtml(String html) { return parseNamuwikiHtml(html, null); }

    static List<String[]> parseNamuwikiHtml(String html, String title) {
        List<String[]> pairs = new ArrayList<>();
        if (html == null || html.isEmpty()) return pairs;
        String full = HTML_SCRIPT_STYLE.matcher(html).replaceAll("");
        // 9.5.31: never the whole article — the top of the page (infobox, overview, other tracks) isn't lyrics
        NamuRegion reg = namuLyricsRegion(full, title);
        if (reg == null) return pairs;
        String body = reg.html;

        // 1) Modern Namuwiki collapsible "[ 가사 보기 ]" lyrics block (handles both 2-line EN/KO and 3-line JP/pronunciation/KO)
        String lyricsBlock = reg.foldout;
        if (lyricsBlock != null) {
            List<String> bl = namuBlockLines(lyricsBlock);
            // only a real translated layout gives pairs; a Korean song is plain lyrics (parseNamuwikiPlainLines)
            if (junkShare(bl) <= .3f && isTranslationLayout(bl)) extractPairsFromSequentialLines(bl, pairs);
            return pairs;
        }

        // 2) Legacy 2-column / 3-column lyric tables (orig cell + Korean translation cell)
        Matcher trm = HTML_TR.matcher(body);
        while (trm.find()) {
            String row = trm.group(1);
            List<String> cells = new ArrayList<>();
            Matcher tdm = HTML_TD.matcher(row);
            while (tdm.find()) cells.add(tdm.group(1));
            if (cells.size() < 2) continue;
            List<String> origLines = null, koLines = null;
            for (String cell : cells) {
                List<String> lines = splitCellLines(cell);
                if (lines.isEmpty()) continue;
                boolean ko = majorityHangul(lines);
                if (!ko && origLines == null && hasLetters(lines)) origLines = lines;
                else if (ko && !isMetaCell(lines)) koLines = lines; // keep last Korean cell (translation over pronunciation)
            }
            if (origLines != null && koLines != null) {
                int n = Math.min(origLines.size(), koLines.size());
                if (n > 0 && Math.abs(origLines.size() - koLines.size()) <= Math.max(2, n / 3)) {
                    for (int i = 0; i < n; i++) {
                        String o = origLines.get(i), k = koLines.get(i);
                        if (!hasHangul(o) && hasHangul(k) && !isMetaLine(k) && !isJunkLine(o) && !isJunkLine(k)) {
                            pairs.add(new String[]{o, k});
                        }
                    }
                }
            }
        }
        if (pairs.size() >= 2) return pairs;

        // (9.5.31) the old 3rd fallback — pairing any English line with the next Korean line anywhere after the
        // word "가사", or across the WHOLE page when it wasn't found — produced the unrelated "recommendation"-like
        // text. Lyrics now come only from the lyrics foldout or lyric tables.
        return pairs;
    }

    private static final Pattern HTML_TITLE = Pattern.compile("(?is)<title[^>]*>(.*?)</title>");
    private static final Pattern HTML_HEADING = Pattern.compile("(?is)<h([1-6])\\b[^>]*>(.*?)</h\\1>");

    /** The part of an article that holds the lyrics: a section's HTML and the "[ 가사 보기 ]" foldout in it (if any). */
    static final class NamuRegion {
        final String html, foldout;
        final boolean lyricsHeading;
        NamuRegion(String html, String foldout, boolean lyricsHeading) { this.html = html; this.foldout = foldout; this.lyricsHeading = lyricsHeading; }
    }

    /** "3.1. Supernova[편집]" → "Supernova" */
    static String headingText(String h) {
        String t = decodeHtmlEntities(HTML_TAG.matcher(h).replaceAll(" ")).replace('\u00A0', ' ').trim();
        t = t.replaceAll("^[0-9]+(?:\\.[0-9]+)*\\.?\\s*", "").replaceAll("\\s*\\[?편집\\]?$", "").trim();
        return t;
    }

    private static boolean isLyricsHeading(String name) {
        String n = name.replace(" ", "");
        return n.equals("가사") || n.startsWith("가사") || n.endsWith("가사") || n.equals("Lyrics");
    }

    /**
     * Finds where this song's lyrics are, by the article's section headings — never by scanning the whole page:
     *  1. a "가사" section inside the section named after the song (album articles: "3.1. Supernova" › "가사")
     *  2. a "가사" section ("2. 가사" in a song article)
     *  3. the section named after the song ("2. Shape of You", "3.1. Supernova") — its lyrics foldout
     *  4. no such heading: only when the whole article has exactly one "가사 보기" foldout
     * The section ends at the next heading of the same or a higher level. Inside it, the FIRST lyrics foldout
     * is used (the longest one was sometimes another track's lyrics in an album article).
     */
    static NamuRegion namuLyricsRegion(String body, String title) {
        List<int[]> hs = new ArrayList<>();
        List<String> names = new ArrayList<>();
        Matcher m = HTML_HEADING.matcher(body);
        while (m.find()) { hs.add(new int[]{m.start(), m.end(), Integer.parseInt(m.group(1))}); names.add(headingText(m.group(2))); }
        String nt = title == null ? "" : norm(cleanTitle(title));
        int best = -1, bestScore = 0;
        for (int i = 0; i < hs.size(); i++) {
            int lv = hs.get(i)[2];
            if (lv <= 1) continue;   // the article title
            String name = names.get(i);
            boolean songHead = !nt.isEmpty() && norm(cleanTitle(name)).equals(nt);
            int score = 0;
            if (isLyricsHeading(name)) {
                score = 3;
                // inside the song's own section (nearest enclosing heading)?
                for (int j = i - 1; j >= 0; j--) {
                    if (hs.get(j)[2] < lv) { if (!nt.isEmpty() && norm(cleanTitle(names.get(j))).equals(nt)) score = 5; break; }
                }
            } else if (songHead) score = 2;
            if (score > bestScore) { bestScore = score; best = i; }
        }
        if (best >= 0) {
            int lv = hs.get(best)[2], end = body.length();
            for (int j = best + 1; j < hs.size(); j++) if (hs.get(j)[2] <= lv) { end = hs.get(j)[0]; break; }
            String region = body.substring(hs.get(best)[1], end);
            String fold = firstLyricsFoldout(region);
            if (fold != null || bestScore >= 3) return new NamuRegion(region, fold, bestScore >= 3);
        }
        // no lyrics / song heading: accept only an unambiguous single foldout in the article
        Matcher dm = HTML_DETAILS_LYRICS.matcher(body);
        String only = null;
        int n = 0;
        while (dm.find()) { n++; only = dm.group(1); }
        return n == 1 ? new NamuRegion(only, only, false) : null;
    }

    private static String firstLyricsFoldout(String region) {
        Matcher dm = HTML_DETAILS_LYRICS.matcher(region);
        return dm.find() ? dm.group(1) : null;
    }

    /** Is this Namuwiki page the article about this song by this artist? */
    static boolean isNamuSongArticle(String html, String artist, String origTitle, String clean) {
        if (html == null) return false;
        Matcher tm = HTML_TITLE.matcher(html);
        String title = tm.find() ? decodeHtmlEntities(HTML_TAG.matcher(tm.group(1)).replaceAll("")).trim() : "";
        title = title.replaceAll("\\s*-\\s*나무위키\\s*$", "").trim();
        if (title.isEmpty()) return false;
        String base = title, paren = null;
        int p = title.lastIndexOf('(');
        if (p > 0 && title.endsWith(")")) { base = title.substring(0, p).trim(); paren = title.substring(p + 1, title.length() - 1).trim(); }
        String nb = norm(base), nc = norm(clean), no = norm(origTitle);
        boolean titleOk = !nb.isEmpty() && (nb.equals(nc) || nb.equals(no)
                || (nc.length() >= 3 && (nb.contains(nc) || nc.contains(nb)) && Math.min(nb.length(), nc.length()) * 10 >= Math.max(nb.length(), nc.length()) * 7));
        if (!titleOk) return false;
        String lower = html.toLowerCase(Locale.ROOT);
        List<String> aliases = artistAliases(artist);
        if (paren != null) {
            String np = norm(paren);
            boolean parenOk = np.equals("노래") || np.equals("곡") || np.equals("싱글") || np.startsWith("노래") || np.endsWith("노래") || np.endsWith("곡");
            for (String a : aliases) if (!norm(a).isEmpty() && (np.contains(norm(a)) || norm(a).contains(np))) parenOk = true;
            if (!parenOk) return false;   // e.g. "Supernova(천문학)", "Hype Boy(다른 가수)"
        }
        boolean artistOk = aliases.isEmpty();
        for (String a : aliases) if (a.length() >= 2 && lower.contains(a.toLowerCase(Locale.ROOT))) { artistOk = true; break; }
        if (!artistOk) return false;
        // a song article lists its credits / release
        return html.contains("작사") || html.contains("작곡") || html.contains("수록") || html.contains("발매");
    }

    /** "IVE (아이브)" → ["IVE (아이브)", "IVE", "아이브"] */
    private static List<String> artistAliases(String artist) {
        List<String> out = new ArrayList<>();
        if (artist == null) return out;
        String a = artist.trim();
        if (a.isEmpty()) return out;
        addUnique(out, a);
        int par = a.indexOf('('), end = a.indexOf(')');
        if (par > 0 && end > par) { addUnique(out, a.substring(0, par).trim()); addUnique(out, a.substring(par + 1, end).trim()); }
        return out;
    }

    private static float junkShare(List<String> lines) {
        if (lines == null || lines.isEmpty()) return 1f;
        int j = 0;
        for (String l : lines) if (isJunkLine(l)) j++;
        return j / (float) lines.size();
    }

    /** Text that is page chrome, links or recommendations rather than a lyric line. */
    static boolean isJunkLine(String s) {
        if (s == null) return true;
        String t = s.trim(), l = t.toLowerCase(Locale.ROOT);
        if (t.length() < 2) return true;
        if (l.contains("http") || l.contains("www.") || l.contains(".com") || l.contains("youtube") || l.contains("유튜브")) return true;
        String[] chrome = {"조회수", "구독자", "재생목록", "추천 영상", "추천 문서", "광고", "최근 변경", "최근 토론", "문서로", "편집 요청", "분류:", "틀:", "각주",
                "댓글", "알고리즘", "관련 영상", "다음 동영상", "앨범 정보", "수록곡", "트랙리스트", "뮤직비디오", "ⓒ", "©", "▶", "|", "[편집]"};
        for (String c : chrome) if (t.contains(c)) return true;
        int digits = 0;
        for (int i = 0; i < t.length(); i++) if (Character.isDigit(t.charAt(i))) digits++;
        return digits >= 5 || (t.length() > 3 && digits * 2 > t.length());
    }

    /**
     * Parses sequential Namuwiki lyric lines into (original, Korean translation) pairs.
     * Supports both 2-line blocks (English -> Korean translation) and 3-line Japanese blocks
     * (Japanese original -> Korean phonetic reading -> Korean translation, taking the last Hangul line).
     */
    private static void extractPairsFromSequentialLines(List<String> lines, List<String[]> out) {
        int i = 0;
        while (i < lines.size()) {
            String a = lines.get(i);
            if (a.length() < 2 || a.length() > 180 || hasHangul(a) || !hasLettersStr(a) || isMetaLine(a) || isJunkLine(a)) {
                i++;
                continue;
            }
            // Collect 1..2 immediately following Hangul lines (2 lines = phonetic reading + meaning translation)
            int j = i + 1;
            String bestKo = null;
            while (j < lines.size() && j <= i + 2) {
                String cand = lines.get(j);
                if (cand.length() < 2 || cand.length() > 180 || !hasHangul(cand) || isMetaLine(cand) || isJunkLine(cand)) break;
                bestKo = cand; // overwrite phonetic line with meaning translation line when 2 Korean lines follow
                j++;
            }
            if (bestKo != null) {
                out.add(new String[]{a, bestKo});
                i = j;
            } else {
                i++;
            }
        }
    }

    /** Matches extracted Namuwiki (original, Korean) pairs to synced Result lines and returns match count. */
    static int applyNamuwikiPairs(Result r, List<String[]> pairs) {
        if (r == null || pairs == null || pairs.isEmpty()) return 0;
        String[] normPairs = new String[pairs.size()];
        for (int i = 0; i < pairs.size(); i++) normPairs[i] = norm(pairs.get(i)[0]);
        int matched = 0;
        int cursor = 0;
        for (Line l : r.lines) {
            if (l.text == null || l.text.isEmpty() || hasHangul(l.text)) continue;
            String nl = norm(l.text);
            if (nl.length() < 2) continue;
            int bestIdx = -1;
            float bestScore = 0f;
            for (int i = 0; i < pairs.size(); i++) {
                String np = normPairs[i];
                if (np.length() < 2) continue;
                float sc = lineSimilarity(nl, np);
                // Small locality boost for sequential lines so repeated choruses align naturally
                if (i >= cursor && i <= cursor + 6) sc += 0.08f;
                if (sc > bestScore) { bestScore = sc; bestIdx = i; }
            }
            if (bestIdx >= 0 && bestScore >= 0.65f) {
                l.trans = pairs.get(bestIdx)[1];
                cursor = bestIdx + 1;
                matched++;
            }
        }
        return matched;
    }

    private static float lineSimilarity(String a, String b) {
        if (a.equals(b)) return 1.0f;
        int min = Math.min(a.length(), b.length()), max = Math.max(a.length(), b.length());
        if (min >= 4 && (a.contains(b) || b.contains(a))) return (float) min / max;
        if (a.length() < 2 || b.length() < 2) return 0f;
        Map<String, Integer> bg = new HashMap<>();
        int total = (a.length() - 1) + (b.length() - 1);
        for (int i = 0; i < a.length() - 1; i++) {
            String k = a.substring(i, i + 2);
            Integer c = bg.get(k);
            bg.put(k, c == null ? 1 : c + 1);
        }
        int common = 0;
        for (int i = 0; i < b.length() - 1; i++) {
            String k = b.substring(i, i + 2);
            Integer c = bg.get(k);
            if (c != null && c > 0) { common++; bg.put(k, c - 1); }
        }
        return (2f * common) / total;
    }

    private static List<String> splitCellLines(String html) {
        // Strip <rt>/<rp> furigana annotations BEFORE stripping tags so Japanese kanji stays exact for matching
        String s = HTML_RUBY_ANNO.matcher(html).replaceAll("");
        s = HTML_BREAK.matcher(s).replaceAll("\n");
        s = HTML_TAG.matcher(s).replaceAll("");
        s = decodeHtmlEntities(s);
        List<String> out = new ArrayList<>();
        for (String raw : s.split("\n")) {
            String t = raw.replace('\u00A0', ' ').replaceAll("\\[[0-9]+\\]", "").trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    static String decodeHtmlEntities(String s) {
        if (s == null || s.indexOf('&') < 0) return s == null ? "" : s;
        String r = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&nbsp;", " ");
        Matcher m = HTML_ENTITY_NUM.matcher(r);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            try {
                String g = m.group(1);
                int cp = g.startsWith("x") || g.startsWith("X") ? Integer.parseInt(g.substring(1), 16) : Integer.parseInt(g);
                m.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
            } catch (Exception e) {
                m.appendReplacement(sb, "");
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static boolean majorityHangul(List<String> lines) {
        int ko = 0;
        for (String s : lines) if (hasHangul(s)) ko++;
        return ko * 2 >= lines.size();
    }

    private static boolean hasLetters(List<String> lines) {
        for (String s : lines) if (hasLettersStr(s)) return true;
        return false;
    }

    private static boolean hasLettersStr(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) n++;
        return n >= 2;
    }

    /**
     * Credits Chinese / Japanese / English lyric sites put above (and sometimes below) the words: lyricist,
     * composer, arranger, producer, mixing, publisher… always "role : name".
     */
    private static final Pattern CREDIT = Pattern.compile(
            "^\\s*[(（\\[【]?\\s*(?:作词|作詞|作曲|编曲|編曲|词曲|詞曲|词|詞|曲|填词|原唱|演唱|歌手|制作人|製作人|制作|製作|"
            + "监制|監製|出品|出品人|出品方|发行|發行|混音|混音师|混音工程师|缩混|母带|母帶|母带处理|母带工程师|录音|錄音|录音师|"
            + "录音棚|录音室|和声|和聲|和音|配唱|配唱制作人|编配|人声编辑|人声|吉他|贝斯|貝斯|鼓|键盘|鍵盤|弦乐|弦樂|钢琴|鋼琴|"
            + "合成器|音乐制作|音樂製作|音乐总监|统筹|統籌|项目统筹|企划|企劃|策划|策劃|宣传|宣傳|封面|设计|設計|视觉|出版|"
            + "OP|SP|ISRC|Lyrics(?:\\s+by)?|Lyricist|Written\\s+by|Composer|Composed\\s+by|Arranger|Arranged\\s+by|"
            + "Producer|Produced\\s+by|Mixing(?:\\s+Engineer)?|Mixed\\s+by|Mastering(?:\\s+Engineer)?|Mastered\\s+by|"
            + "Recording(?:\\s+Engineer)?|Recorded\\s+by)\\s*[)）\\]】]?\\s*[:：∶]",
            Pattern.CASE_INSENSITIVE);

    /** A credit, copyright notice or "instrumental, please enjoy" line rather than a lyric. */
    static boolean isCreditLine(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.isEmpty()) return false;
        if (CREDIT.matcher(t).find()) return true;
        if (t.contains("未经") && (t.contains("许可") || t.contains("授权"))) return true;   // "not to be used without permission"
        if (t.contains("著作权") || t.contains("版权所有") || t.contains("享有本翻译作品")) return true;
        return t.contains("纯音乐") && (t.contains("欣赏") || t.contains("请"));             // "instrumental, please enjoy"
    }

    /** "Composition: …", "Vocal Directed by：…", "작사 : …", "기타：…": whoever is named before the colon had a hand in the record. */
    private static final Pattern ROLE = Pattern.compile("(?i)^(?:[^:：]{0,40}?|Contains [^:：]{0,90}?)(?:"
            + "\\bby|sessions?|composition|composer|arrangement|arranger|lyrics?|lyricist|writers?|publish(?:er|ing|ed)|producer|production|"
            + "vocals?|chorus|guitars?|bass|drums?|piano|keyboards?|keybord|synth(?:esizer)?s?|strings?|programming|mix(?:ing|ed)?|master(?:ing|ed)?|"
            + "record(?:ing|ed)?|engineer|studio|director|single|album|artist|title|label|copyright|released?|"
            + "작사가?|작곡가?|편곡자?|작사\\s*[/,·&]\\s*작곡|노래|가수|아티스트|앨범|제목|곡명|발매일?|프로듀서|프로듀싱|제작|기획|코러스|보컬|기타|드럼|베이스|피아노|건반|"
            + "스트링|신디사이저|프로그래밍|녹음|믹싱|마스터링|엔지니어|디렉팅|디렉터|연주|저작권|"
            + "[词詞曲编編][曲作]?|制作.{0,3}|製作.{0,3}|翻译|翻譯|翻唱|歌词|歌詞|专辑|專輯|混音|演唱|原唱|歌手|录音|錄音|母带|母帶"
            + ")\\s*[)）\\]】]?\\s*[:：∶]\\s*\\S.*$");
    /** "작사 김광석 작곡 김광석", without a colon. */
    private static final Pattern ROLE_KO = Pattern.compile("^\\s*(?:작사|작곡|편곡)(?:\\s*[/,·&]\\s*(?:작사|작곡|편곡))*\\s+\\S.*$|^\\s*(?:작사|작곡|편곡)\\s*[/,·&]\\s*(?:작사|작곡|편곡).*$");
    private static final Pattern LABEL = Pattern.compile("^[^:：]{1,60}：\\s*\\S.*$");
    /** "태양：" alone on its line: who sings what follows. */
    private static final Pattern SINGER = Pattern.compile("^[\\p{L}\\p{N} .&/,·()（）-]{1,24}\\s*[:：]\\s*$");

    // Only a member of the performing group, or a credited artist. Parenthesized ad-libs are lyrics.
    private static final Pattern PART = Pattern.compile(
            "^\\s*(?:[\\[【(（<]\\s*([^\\]】)）>]{1,48})[\\]】)）>]\\s*[:：∶]?|([^:：∶]{1,32}?)(?:[:：∶]|\\s+[-–—]\\s+))\\s*");
    private static final Pattern SECTION = Pattern.compile("(?i)^(?:(?:pre[- ]?)?chorus|verse|bridge|intro|outro|hook|refrain)\\s*\\d*\\s*[:：∶]\\s*");
    private static String withoutPart(String text, java.util.Set<String> singers) {
        if (text == null) return null;
        Matcher m = PART.matcher(text);
        if (!m.find()) return text;
        String label = m.group(1) == null ? m.group(2) : SECTION.matcher(m.group(1)).replaceFirst("");
        for (String who : label.split("[,&/、+·]")) if (!singers.contains(norm(who))) return text;
        return text.substring(m.end());
    }

    private static void stripParts(Result r, String artist) {
        if (artist == null || artist.trim().isEmpty()) return;
        java.util.Set<String> singers = new java.util.HashSet<>();
        for (String a : YouTubeMusic.splitArtists(artist)) {
            String name = norm(a);
            if (!name.isEmpty()) singers.add(name);
            if (name.equals("blackpink") || name.equals("블랙핑크")) {
                java.util.Collections.addAll(singers, "jisoo", "지수", "智秀", "金智秀", "jennie", "제니", "珍妮", "金珍妮",
                        "rosé", "rose", "로제", "朴彩英", "lisa", "리사", "丽莎", "all", "전체", "合");
            }
        }
        java.util.ListIterator<Line> iter = r.lines.listIterator();
        while (iter.hasNext()) {
            Line l = iter.next();
            String clean = withoutPart(l.text, singers);
            l.trans = withoutPart(l.trans, singers);
            if (clean.equals(l.text)) continue;
            if (clean.isEmpty()) { iter.remove(); continue; }
            List<Word> words = l.words;
            long time = l.time;
            if (words != null && joinWords(words).equals(l.text)) {
                StringBuilder raw = new StringBuilder();
                for (Word w : words) raw.append(w.text);
                int skip = raw.indexOf(l.text) + l.text.length() - clean.length();
                words = new ArrayList<>();
                for (Word w : l.words) {
                    if (skip >= w.text.length()) { skip -= w.text.length(); continue; }
                    words.add(skip == 0 ? w : new Word(w.start, w.duration, w.text.substring(skip)));
                    skip = 0;
                }
                if (!words.isEmpty()) time = Math.max(time, words.get(0).start);
            }
            Line n = new Line(time, l.endTime, clean, l.trans, words);
            n.explicitEnd = l.explicitEnd;
            iter.set(n);
        }
    }

    /**
     * {@link #stripCredits(Result)}, and what stands above the first sung line: the song's title and singer, and names
     * under any other role. Only up there, as further down "그가 말했다: …" is a lyric.
     */
    static Result stripCredits(Result r, String title, String artist) {
        if (r == null) return null;
        return stripCredits(r, title, artist, new LyricHeader(title, artist, r.source));
    }

    static Result stripCredits(Result r, String title, String artist, LyricHeader header) {
        r = stripCredits(r);
        if (r == null) return null;
        List<Line> keep = new ArrayList<>(r.lines);
        dropCreditBlocks(keep);
        String name = norm(cleanTitle(title == null ? "" : title));
        for (int i = 0, seen = 0; i < keep.size() && seen < 40; seen++) {
            Line l = keep.get(i);
            String s = l.text.trim();
            if (s.isEmpty() || s.equals("♪")) { i++; continue; }
            boolean info = ROLE.matcher(s).matches() || ROLE_KO.matcher(s).matches() || SINGER.matcher(s).matches() || s.matches("[-=_*~·.—–\\s]{3,}");
            int rows = header.rows(keep, i);
            if (rows > 0) {
                keep.subList(i, i + rows).clear();
                continue;
            }
            // the title alone, long before anyone sings
            if (!info && !name.isEmpty() && norm(cleanTitle(s)).equals(name)) {
                long next = -1;
                for (int k = i + 1; k < keep.size() && next < 0; k++) if (!keep.get(k).text.trim().isEmpty()) next = keep.get(k).time;
                info = r.synced && next - l.time >= 8_000L;
            }
            if (!info) break;
            keep.remove(i);
        }
        for (int i = keep.size() - 1; i >= 0; i--) if (SINGER.matcher(keep.get(i).text.trim()).matches()) keep.remove(i);
        if (keep.size() != r.lines.size()) {
            r.lines.clear();
            r.lines.addAll(keep);
        }
        stripParts(r, artist);
        for (Line l : r.lines) if (!l.text.trim().isEmpty()) return r;
        return null;
    }

    /**
     * The whole crew, a line each: three or more credits running, with what stands between them ("Irish whistle：…", the
     * end of a list of names too long for one line).
     */
    private static void dropCreditBlocks(List<Line> lines) {
        for (int i = 0; i < lines.size(); i++) {
            if (!ROLE.matcher(lines.get(i).text.trim()).matches()) continue;
            int end = i, roles = 1;
            for (int k = i + 1; k < lines.size() && k - end <= 4; k++) {
                String s = lines.get(k).text.trim();
                if (ROLE.matcher(s).matches()) { roles++; end = k; }
                else if (k - end > 1 && !LABEL.matcher(s).matches()) break;
            }
            if (roles < 3) { i = end; continue; }
            // a list of names broken off the line above, which had been taken for a credit before
            int start = i;
            if (start > 0 && start <= 2 && lines.get(start - 1).text.contains("/") && lines.get(start).time - lines.get(start - 1).time < 1_500L) start--;
            lines.subList(start, end + 1).clear();
            i = start - 1;
        }
    }

    /** {@code r} without its credit lines; null when nothing else was in it. */
    static Result stripCredits(Result r) {
        if (r == null) return null;
        boolean any = false;
        for (Line l : r.lines) if (isCreditLine(l.text)) { any = true; break; }
        if (!any) return r;
        java.util.Iterator<Line> it = r.lines.iterator();
        while (it.hasNext()) if (isCreditLine(it.next().text)) it.remove();
        return r.lines.isEmpty() ? null : r;
    }

    private static boolean isMetaCell(List<String> lines) {
        return lines.size() == 1 && isMetaLine(lines.get(0));
    }

    private static boolean isMetaLine(String s) {
        if (s == null) return true;
        String t = s.trim();
        return t.startsWith("작사") || t.startsWith("작곡") || t.startsWith("편곡")
                || t.startsWith("가수") || t.startsWith("발매") || t.startsWith("수록")
                || t.startsWith("번역") || t.startsWith("출처") || t.startsWith("원문")
                || t.startsWith("해석") || t.startsWith("편집") || t.startsWith("분류:");
    }

    static String cleanTitle(String s) {
        if (s == null) return "";
        String r = s.replaceAll("(?i)\\s*[(\\[](feat\\.?|ft\\.?|with|prod\\.?|ver\\.?|version|remaster|live|ost|from\\s)[^)\\]]*[)\\]]", "");
        r = r.replaceAll("(?i)\\s+-\\s+.*(remaster|version|edit|live|mix|mono|stereo|ver\\.).*$", "");
        return r.trim().isEmpty() ? s : r.trim();
    }

    private static String getText(String url, int timeout) throws Exception {
        return getTextWithHeader(url, null, null, timeout);
    }

    /** Tests: answers a request (null = nothing there) instead of the network. */
    static java.util.function.Function<String, String> testHttp;

    private static String getTextWithHeader(String url, String hKey, String hVal, int timeout) throws Exception {
        if (testHttp != null) return testHttp.apply(url);
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setInstanceFollowRedirects(true);
        h.setConnectTimeout(4500);
        h.setReadTimeout(timeout);
        h.setRequestProperty("User-Agent", "Prism/9.5 (Android)");
        if (hKey != null && hVal != null) h.setRequestProperty(hKey, hVal);
        try {
            if (h.getResponseCode() != 200) return null;
            return Spotify.read(h.getInputStream());
        } finally { h.disconnect(); }
    }

    static String webText(String url, int timeout) throws Exception { return getText(url, timeout); }

    private static JSONObject getObj(String url, int timeout) throws Exception {
        String s = getText(url, timeout);
        return s == null ? null : new JSONObject(s);
    }

    private static JSONObject getObjWithHeader(String url, String hKey, String hVal, int timeout) throws Exception {
        String s = getTextWithHeader(url, hKey, hVal, timeout);
        return s == null ? null : new JSONObject(s);
    }

    // ---- disk cache (v16: part labels, masks and line ends; v12: with the song length they were chosen for; v11: YouTube Music native timedLyricsModel + anchor-aligned word-sync) ----
    private static File file(String id) { return file(id, "lyrics_v16"); }

    private static File file(String id, String dir) {
        if (Img.appContext == null) return null;
        File d = new File(Img.appContext.getCacheDir(), dir);
        d.mkdirs();
        return new File(d, Integer.toHexString(id.hashCode()) + "_" + id.length() + ".json");
    }

    /** Raised when lyrics are chosen or timed better than before: older entries are looked up once more, and serve until then. */
    private static final int CACHE_REV = 346;

    private static Result readDisk(String id) { return readDisk(id, file(id)); }

    private static Result readDisk(String id, File f) {
        try {
            if (f == null || !f.exists()) return null;
            JSONObject o = new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            if (!id.equals(o.optString("id"))) return null;
            Result r = new Result();
            r.synced = o.optBoolean("synced", false);
            r.source = o.optString("src", "");
            r.refreshGraft = o.optInt("rev") < CACHE_REV;
            r.length = o.optLong("d", 0L);
            r.unmasked = o.optBoolean("um", false);
            // Pre-v315 cache files could contain old ML Kit / cloud MT lines tagged with "te"; discard them so
            // permanent Groq translations come exclusively from LyricsTranslateDb.
            boolean legacyMt = !o.optString("te", "").isEmpty();
            r.transEngine = null;
            JSONArray la = o.optJSONArray("lines");
            if (la == null) return null;
            for (int i = 0; i < la.length(); i++) {
                JSONObject lo = la.getJSONObject(i);
                List<Word> words = null;
                JSONArray wa = lo.optJSONArray("w");
                if (wa != null && wa.length() > 0) {
                    words = new ArrayList<>(wa.length());
                    for (int j = 0; j < wa.length(); j++) {
                        JSONObject wo = wa.getJSONObject(j);
                        words.add(new Word(wo.optLong("s"), wo.optLong("d"), wo.optString("t")));
                    }
                }
                String tr = legacyMt ? null : lo.optString("tr", null);
                Line line = new Line(lo.optLong("t"), lo.optLong("e"), lo.optString("x"), (tr == null || tr.isEmpty()) ? null : tr, words);
                line.explicitEnd = lo.optBoolean("explicit", line.explicitEnd);
                r.lines.add(line);
            }
            return r.lines.isEmpty() ? null : r;
        } catch (Exception e) { return null; }
    }

    private static void writeDisk(String id, Result r) {
        try {
            File f = file(id);
            if (f == null) return;
            JSONArray la = new JSONArray();
            for (Line l : r.lines) {
                JSONObject lo = new JSONObject().put("t", l.time).put("e", l.endTime).put("x", l.text).put("explicit", l.explicitEnd);
                if (l.trans != null && !l.trans.isEmpty()) lo.put("tr", l.trans);
                if (l.words != null && !l.words.isEmpty()) {
                    JSONArray wa = new JSONArray();
                    for (Word w : l.words) wa.put(new JSONObject().put("s", w.start).put("d", w.duration).put("t", w.text));
                    lo.put("w", wa);
                }
                la.put(lo);
            }
            JSONObject o = new JSONObject().put("id", id).put("synced", r.synced).put("src", r.source).put("d", r.length).put("lines", la);
            if (!r.refreshGraft) o.put("rev", CACHE_REV);
            if (r.unmasked) o.put("um", true);
            if (r.transEngine != null) o.put("te", r.transEngine);
            java.nio.file.Files.write(f.toPath(), o.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    /** Estimates natural vocal duration for a sung lyric line so instrumental interludes never drag out the fill. */
    static long estimateVocalDurationMs(String text) {
        if (text == null || text.trim().isEmpty()) return 1800L;
        String s = text.trim();
        int cjk = 0, other = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (Character.isWhitespace(ch)) continue;
            if ((ch >= 0xAC00 && ch <= 0xD7A3) || (ch >= 0x3040 && ch <= 0x30FF) || (ch >= 0x4E00 && ch <= 0x9FFF)) cjk++;
            else other++;
        }
        long est = 1050L + cjk * 240L + other * 95L;
        return Math.max(2000L, Math.min(6800L, est));
    }

    /** Rough syllable count: one per Hangul / kana / Han character, one per vowel group in other words. */
    static int syllables(String text) {
        if (text == null) return 0;
        int n = 0, groups = 0;
        boolean inVowel = false, inWord = false;
        for (int i = 0; i <= text.length(); i++) {
            char ch = i < text.length() ? Character.toLowerCase(text.charAt(i)) : ' ';
            boolean cjk = (ch >= 0xAC00 && ch <= 0xD7A3) || (ch >= 0x3040 && ch <= 0x30FF) || (ch >= 0x4E00 && ch <= 0x9FFF);
            if (Character.isLetter(ch) && !cjk) {
                boolean v = "aeiouyàáâäèéêëìíîïòóôöùúûü".indexOf(ch) >= 0;
                if (v && !inVowel) groups++;
                inVowel = v; inWord = true;
                continue;
            }
            // a word ends: its vowel groups, at least one beat for a word with none ("hmm")
            if (inWord) n += Math.max(1, groups);
            groups = 0; inVowel = false; inWord = false;
            if (cjk) n++;
        }
        return Math.max(1, n);
    }

    /**
     * The song's singing pace in ms per syllable: the gaps between line starts divided by the lines' syllables, taken
     * low (the 30th percentile) so lines followed by a pause or a held note do not slow it down. 0 when the song has
     * too few lines to tell.
     */
    static long songPaceMs(Result r) {
        float pace = pace(r, 0, r.lines.size(), 6);
        return pace <= 0 ? 0L : Math.round(Math.max(110f, Math.min(700f, pace)));
    }

    /** The pace around line {@code i}: a slow chorus after a fast verse is sung slower than the song on the whole. */
    static long paceNear(Result r, int i, long song) {
        if (song <= 0) return song;
        float near = pace(r, i - 4, i + 5, 5);
        return near <= 0 ? song : Math.round(Math.max(0.6f * song, Math.min(2.2f * song, near)));
    }

    private static float pace(Result r, int from, int to, int least) {
        List<Float> rates = new ArrayList<>();
        for (int i = Math.max(0, from); i + 1 < r.lines.size() && i < to; i++) {
            Line l = r.lines.get(i);
            if (l.words != null && !l.words.isEmpty()) continue;
            int syl = syllables(l.text);
            long gap = r.lines.get(i + 1).time - l.time;
            if (syl < 4 || gap < 600L || gap > 15000L) continue;
            rates.add(gap / (float) syl);
        }
        if (rates.size() < least) return 0f;
        java.util.Collections.sort(rates);
        return rates.get((int) (rates.size() * 0.3f));
    }

    /** Share of lines that carry their own word timing. */
    static float wordCoverage(Result r) {
        if (r == null || r.lines.isEmpty()) return 0f;
        int n = 0;
        for (Line l : r.lines) if (l.words != null && !l.words.isEmpty()) n++;
        return n / (float) r.lines.size();
    }

    private static boolean alignedLinesMatch(String normA, String normB) {
        if (normA.isEmpty() || normB.isEmpty()) return false;
        if (normA.equals(normB)) return true;
        int min = Math.min(normA.length(), normB.length());
        int max = Math.max(normA.length(), normB.length());
        if (min < 5 || min * 100 < max * 72) return false;
        return normA.contains(normB) || normB.contains(normA);
    }

    /**
     * Computes the constant time shift {@code delta = anchor.time - candidate.time} (ms) needed to align
     * {@code candidate} (e.g. NetEase Spotify-master YRC) onto {@code anchor} (e.g. YouTube Music videoId-exact cues).
     * Returns {@link Long#MIN_VALUE} if fewer than 3 lines match or if the timing differs inconsistently (wrong cut/song).
     */
    static long computeAlignmentDelta(Result anchor, Result candidate) { return computeAlignmentDelta(anchor, candidate, 600L); }

    static long computeAlignmentDelta(Result anchor, Result candidate, long maxSpread) {
        if (anchor == null || !anchor.synced || candidate == null || !candidate.synced) return Long.MIN_VALUE;
        if (anchor.lines.isEmpty() || candidate.lines.isEmpty()) return Long.MIN_VALUE;
        int aLen = anchor.lines.size(), cLen = candidate.lines.size();
        String[] aNorm = new String[aLen];
        String[] cNorm = new String[cLen];
        int nonShortAnchor = 0;
        for (int i = 0; i < aLen; i++) {
            aNorm[i] = norm(anchor.lines.get(i).text);
            if (aNorm[i].length() >= 4) nonShortAnchor++;
        }
        for (int j = 0; j < cLen; j++) cNorm[j] = norm(candidate.lines.get(j).text);

        List<Long> deltas = new ArrayList<>();
        int jMin = 0;
        for (int i = 0; i < aLen && jMin < cLen; i++) {
            if (aNorm[i].length() < 4) continue;
            long aTime = anchor.lines.get(i).time;
            int bestJ = -1;
            long bestAbsDiff = 15_001L;
            for (int j = jMin; j < cLen; j++) {
                if (cNorm[j].length() < 4) continue;
                long diff = Math.abs(aTime - candidate.lines.get(j).time);
                if (diff > 15_000L) continue;
                if (alignedLinesMatch(aNorm[i], cNorm[j]) && diff < bestAbsDiff) {
                    bestAbsDiff = diff;
                    bestJ = j;
                }
            }
            if (bestJ >= 0) {
                deltas.add(aTime - candidate.lines.get(bestJ).time);
                jMin = bestJ + 1;
            }
        }
        int minNeed = nonShortAnchor <= 5 ? 2 : 3;
        if (deltas.size() < minNeed) return Long.MIN_VALUE;
        java.util.Collections.sort(deltas);
        int n = deltas.size();
        long median = n % 2 == 1 ? deltas.get(n / 2) : (deltas.get(n / 2 - 1) + deltas.get(n / 2)) / 2L;
        if (Math.abs(median) > 12_000L) return Long.MIN_VALUE;
        List<Long> absDev = new ArrayList<>(n);
        int inliers = 0;
        for (long d : deltas) {
            long dev = Math.abs(d - median);
            absDev.add(dev);
            if (dev <= 600L) inliers++;
        }
        java.util.Collections.sort(absDev);
        long mad = absDev.get(n / 2);
        if (mad > maxSpread || inliers * 10 < n * 6) return Long.MIN_VALUE;
        return median;
    }

    /** Copies native translations from {@code srcWithTrans} onto {@code target} after shifting source timestamps by {@code deltaMs}. */
    static void copyTranslationsWithDelta(Result target, Result srcWithTrans, long deltaMs) {
        if (target == null || srcWithTrans == null) return;
        for (Line l : target.lines) {
            if (l.trans != null && !l.trans.isEmpty()) continue;
            Line best = null;
            long bestDiff = 750L;
            for (Line sl : srcWithTrans.lines) {
                if (sl.trans == null || sl.trans.isEmpty()) continue;
                long d = Math.abs((sl.time + deltaMs) - l.time);
                if (d < bestDiff) { bestDiff = d; best = sl; }
            }
            if (best != null && !best.trans.equals(l.text)) l.trans = best.trans;
        }
    }

    /**
     * {@code lineOnly} with {@code wordTimed}'s word timing when both are the same lyrics, else {@code lineOnly}. The
     * line starts stay {@code lineOnly}'s, which was chosen for this recording's length: another source's version can
     * agree on the first lines and drift apart later (a different edit), so its times are never taken as they are
     * unless every line agrees.
     */
    static Result preferWordTimed(Result lineOnly, Result wordTimed) {
        if (wordTimed == null || !wordTimed.synced || wordCoverage(wordTimed) < 0.6f) return lineOnly;
        if (lineOnly == null || !lineOnly.synced) return wordTimed;
        Result cleanWords = stripCredits(wordTimed);
        if (cleanWords == null) return lineOnly;
        Result grafted = LyricSync.graft(lineOnly, cleanWords);
        if (grafted == null) return lineOnly;
        if (KoreanLyrics.hasKoreanText(lineOnly)) return grafted;
        if (LyricsUncensor.count(wordTimed) <= LyricsUncensor.count(lineOnly) && LyricSync.sameStarts(lineOnly, wordTimed, 300L)) return wordTimed;
        return grafted;
    }

    static Result finalizeEndTimes(Result r, long trackDurationMs) {
        if (r == null || !r.synced || r.lines.isEmpty()) return r;
        // Pass 1: collapse explicit blank/interlude timestamp lines (e.g. "[01:24.00] ") into the previous line's endTime!
        List<Line> cleaned = new ArrayList<>(r.lines.size());
        for (int i = 0; i < r.lines.size(); i++) {
            Line cur = r.lines.get(i);
            String txt = cur.text == null ? "" : cur.text.trim();
            boolean isBlankMarker = txt.isEmpty() || "♪".equals(txt) || "🎵".equals(txt) || "...".equals(txt) || "…".equals(txt);
            if (isBlankMarker && !cleaned.isEmpty()) {
                Line prev = cleaned.get(cleaned.size() - 1);
                if (!prev.explicitEnd && cur.time > prev.time + 300L) {
                    prev.endTime = cur.time;
                    prev.explicitEnd = true;
                }
                continue;
            }
            cleaned.add(cur);
        }
        if (!cleaned.isEmpty()) {
            r.lines.clear();
            r.lines.addAll(cleaned);
        }

        LyricSync.borrowRepeatedWords(r);
        // Pass 2: assign vocal endTimes. A line-only lyric gives just each line's start, so how long the line is sung
        // has to be guessed: from this song's own pace (time per syllable on its tightly packed lines), so a ballad's
        // fill does not stretch over the pause before the next line, and a fast rap is not cut short.
        long pace = songPaceMs(r);
        for (int i = 0; i < r.lines.size(); i++) {
            Line cur = r.lines.get(i);
            long next = (i + 1 < r.lines.size()) ? r.lines.get(i + 1).time : -1L;
            if (cur.words != null && !cur.words.isEmpty()) {
                Word last = cur.words.get(cur.words.size() - 1);
                long wEnd = last.start + last.duration;
                if (wEnd > cur.time) {
                    cur.endTime = next > cur.time ? Math.min(wEnd, next) : wEnd;
                    cur.explicitEnd = true;
                    continue;
                }
            }
            if (cur.explicitEnd && cur.endTime > cur.time) {
                if (next > cur.time && cur.endTime > next) cur.endTime = next;
                continue;
            }
            long est = pace > 0 ? Math.max(1200L, Math.round(syllables(cur.text) * paceNear(r, i, pace) * 1.3) + 700L) : estimateVocalDurationMs(cur.text);
            if (next > cur.time) {
                long gap = next - cur.time;
                // Sung in much less time than the gap: the fill ends there and the rest is the pause before the next line.
                // Blend a held note into a pause. A 10 ms change near the old cutoff
                // could otherwise move the end of a four-syllable line by two seconds.
                long extra = pace > 0 ? Math.min(est, 3500L) : 2200L;
                long over = gap - est;
                if (over <= 0) cur.endTime = next;
                else {
                    double hold = Math.min(over, Math.max(0, 1.5 * extra - over));
                    cur.endTime = cur.time + est + Math.round(hold);
                }
            } else {
                long tail = trackDurationMs > cur.time ? Math.min(cur.time + Math.max(est, 4800L), trackDurationMs) : cur.time + est;
                cur.endTime = Math.max(cur.time + 1800L, tail);
            }
        }
        return r;
    }

    static Result parseYrc(String yrc) {
        if (yrc == null || yrc.isEmpty()) return null;
        Result r = new Result();
        for (String raw : yrc.split("\n")) {
            String trimmed = raw.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("{")) continue;
            Matcher lm = YRC_LINE.matcher(trimmed);
            if (!lm.matches()) continue;
            long start = Long.parseLong(lm.group(1));
            long dur = Long.parseLong(lm.group(2));
            String body = lm.group(3);
            Matcher wm = YRC_WORD.matcher(body);
            List<Word> words = new ArrayList<>();
            StringBuilder full = new StringBuilder();
            while (wm.find()) {
                long ws = Long.parseLong(wm.group(1));
                long wd = Long.parseLong(wm.group(2));
                String wt = wm.group(3);
                if (wt == null || wt.isEmpty()) continue;
                words.add(new Word(ws, wd, wt));
                full.append(wt);
            }
            String text = full.toString().trim();
            if (!text.isEmpty()) r.lines.add(new Line(start, start + Math.max(1L, dur), text, words.isEmpty() ? null : words));
        }
        r.lines.sort((a, b) -> Long.compare(a.time, b.time));
        r.synced = !r.lines.isEmpty();
        return r.synced ? r : null;
    }

    /** Parses standard LRC (including [offset:±ms] tag!), Enhanced LRC, and plain text fallback. */
    static Result parse(String synced, String plain) {
        Result r = new Result();
        if (synced != null && !synced.isEmpty() && !"null".equals(synced)) {
            long offsetMs = 0L;
            Matcher om = OFFSET_TAG.matcher(synced);
            if (om.find()) {
                try { offsetMs = Long.parseLong(om.group(1)); } catch (Exception ignored) {}
            }
            for (String raw : synced.split("\n")) {
                Matcher m = TAG.matcher(raw);
                List<Long> times = new ArrayList<>();
                int end = 0;
                while (m.find()) {
                    long ms = Math.max(0L, parseTagMs(m.group(1), m.group(2), m.group(3)) - offsetMs);
                    times.add(ms);
                    end = m.end();
                }
                if (times.isEmpty()) continue;
                String body = raw.substring(end).trim();
                List<Word> words = parseEnhancedWords(body, offsetMs);
                String text = words != null ? joinWords(words) : body;
                for (long tm : times) r.lines.add(new Line(tm, 0, text, words));
            }
            r.lines.sort((a, b) -> Long.compare(a.time, b.time));
            r.synced = !r.lines.isEmpty();
        }
        if (r.lines.isEmpty() && plain != null && !plain.isEmpty() && !"null".equals(plain)) {
            for (String s : plain.split("\n")) {
                String t = s.trim();
                if (!t.isEmpty()) r.lines.add(new Line(-1, t));
            }
        }
        return r.lines.isEmpty() ? null : r;
    }

    private static long parseTagMs(String min, String sec, String frac) {
        long ms = Long.parseLong(min) * 60000L + Long.parseLong(sec) * 1000L;
        if (frac != null) {
            ms += frac.length() == 2 ? Long.parseLong(frac) * 10L
                    : (frac.length() == 1 ? Long.parseLong(frac) * 100L : Long.parseLong(frac.substring(0, 3)));
        }
        return ms;
    }

    private static List<Word> parseEnhancedWords(String body, long offsetMs) {
        if (!body.contains("<")) return null;
        Matcher wm = ELRC_WORD.matcher(body);
        List<Long> starts = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        while (wm.find()) {
            starts.add(Math.max(0L, parseTagMs(wm.group(1), wm.group(2), wm.group(3)) - offsetMs));
            texts.add(wm.group(4));
        }
        if (starts.isEmpty()) return null;
        List<Word> out = new ArrayList<>(starts.size());
        for (int i = 0; i < starts.size(); i++) {
            long s = starts.get(i);
            long d = i + 1 < starts.size() ? Math.max(80L, starts.get(i + 1) - s) : 500L;
            out.add(new Word(s, d, texts.get(i)));
        }
        return out;
    }

    private static String joinWords(List<Word> words) {
        StringBuilder sb = new StringBuilder();
        for (Word w : words) sb.append(w.text);
        return sb.toString().trim();
    }
}
