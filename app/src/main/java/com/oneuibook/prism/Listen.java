package com.oneuibook.prism;

import android.content.Context;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * On-device listening log: one record per time a song was on (YouTube Music and device songs).
 *
 * <p>Time is counted only while the song is actually audible (not while loading, paused or during an ad), by wall
 * clock, so seeking to the end does not make a song "finished". A record keeps how long it was heard, why it ended
 * (natural end, Next, Previous, another song chosen, load error, app closed) and the shuffle / repeat state, so the
 * Recap can tell plays, skips and full listens apart later without guessing.
 *
 * <p>Storage (app-private, {@code files/listen/}): {@code tracks.jsonl} (song details, later lines win),
 * {@code yyyy-MM.jsonl} (one line per play), {@code current.json} (the song on now, so a killed app loses at most
 * a few seconds) and {@code meta.json} (when exact recording began).
 */
final class Listen {
    private Listen() {}

    /** Counted as a play after 30 s or half the song, whichever comes first. */
    static final long PLAY_MIN_MS = 30_000L;
    /** Finished: at least 90 % heard. */
    static final float COMPLETE_FRACTION = 0.9f;

    // end reasons
    static final String END = "end", NEXT = "next", PREV = "prev", PICK = "pick", ERROR = "error", CLOSED = "closed", STOP = "stop";

    /** One play. */
    static final class Event {
        String id;
        long start;     // epoch ms when the song was started
        long ms;        // actually heard
        long dur;       // song length
        String end = PICK;
        boolean shuffle;
        String repeat = "off";
        boolean repeatPlay; // started again by repeat-one

        boolean counted() { return ms >= PLAY_MIN_MS || (dur > 0 && ms * 2 >= dur); }
        boolean completed() { return dur > 0 && ms >= (long) (dur * COMPLETE_FRACTION); }
        boolean skipped() { return !counted() && NEXT.equals(end); }

        JSONObject json() throws Exception {
            JSONObject o = new JSONObject().put("t", id).put("s", start).put("ms", ms).put("d", dur).put("e", end);
            if (shuffle) o.put("sh", 1);
            if (!"off".equals(repeat)) o.put("rp", repeat);
            if (repeatPlay) o.put("r1", 1);
            return o;
        }

        static Event from(JSONObject o) {
            if (o == null || o.optString("t").isEmpty()) return null;
            Event e = new Event();
            e.id = o.optString("t");
            e.start = o.optLong("s");
            e.ms = Math.max(0, o.optLong("ms"));
            e.dur = o.optLong("d");
            e.end = o.optString("e", PICK);
            e.shuffle = o.optInt("sh") == 1;
            e.repeat = o.optString("rp", "off");
            e.repeatPlay = o.optInt("r1") == 1;
            return e;
        }

        String key() { return id + "@" + start; }
    }

    /** Song details kept once per song. */
    static final class Song {
        String id, uri, name, artist, album, albumUri, artistUri, art;
        long dur;

        boolean ytm() { return (uri != null && uri.startsWith("ytm:")) || (id != null && id.startsWith("ytm:")); }

        JSONObject json() throws Exception {
            return new JSONObject().put("id", id).put("u", nz(uri)).put("n", nz(name)).put("a", nz(artist))
                    .put("al", nz(album)).put("alu", nz(albumUri)).put("aru", nz(artistUri)).put("art", nz(art)).put("d", dur);
        }

        static Song from(JSONObject o) {
            if (o == null || o.optString("id").isEmpty()) return null;
            Song s = new Song();
            s.id = o.optString("id");
            s.uri = o.optString("u");
            s.name = o.optString("n");
            s.artist = o.optString("a");
            s.album = o.optString("al");
            s.albumUri = o.optString("alu");
            s.artistUri = o.optString("aru");
            s.art = o.optString("art");
            s.dur = o.optLong("d");
            return s;
        }

        static Song of(Player.Track t) {
            Song s = new Song();
            s.id = t.id;
            s.uri = t.uri;
            s.name = t.name;
            s.artist = t.artist == null ? "" : t.artist;
            s.album = t.album == null ? "" : t.album;
            s.albumUri = t.albumUri;
            s.artistUri = t.artistUri;
            s.art = t.artSmall != null ? t.artSmall : t.art;
            s.dur = t.durationGuessed ? 0 : t.duration;
            return s;
        }

        boolean sameAs(Song o) {
            return o != null && eq(name, o.name) && eq(artist, o.artist) && eq(album, o.album) && eq(art, o.art) && dur == o.dur
                    && eq(albumUri, o.albumUri) && eq(artistUri, o.artistUri);
        }
    }

    private static String nz(String s) { return s == null ? "" : s; }
    private static boolean eq(String a, String b) { return nz(a).equals(nz(b)); }

    // ------------------------------------------------------------------ the song on now

    private static final Object LOCK = new Object();
    /** Clock source; tests replace it. */
    static Clock clock = new Clock();

    static class Clock {
        long now() { return System.currentTimeMillis(); }
        long elapsed() { return SystemClock.elapsedRealtime(); }
    }

    /** Is the song on now actually audible? Set by the playback backends; tests may replace it. */
    static java.util.function.BooleanSupplier audible = () -> {
        Player.Track t = Player.track;
        if (t == null || !Player.playing || Player.adPlaying) return false;
        if (YouTubeMusic.isYtm(t)) return YouTubeMusic.audioStarted();
        if (LocalMusic.isLocal(t)) return LocalMusic.audioPlaying();
        return false;
    };

    private static Event cur;
    private static Player.Track curTrack;
    private static long lastTick;
    private static boolean lastAudible;
    private static long lastSave;
    private static String pendingEnd;
    private static long pendingEndAt;
    private static boolean ticking;
    private static Context ctx;

    private static final Runnable TICK = new Runnable() {
        @Override public void run() {
            tick();
            if (cur != null) Spotify.MAIN.postDelayed(this, 2000);
            else ticking = false;
        }
    };

    private static Context ctx(Context c) {
        if (c != null) ctx = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        if (ctx == null && Img.appContext != null) ctx = Img.appContext;
        return ctx;
    }

    /**
     * The user (or the queue) is about to leave the song on now. Called right before the backend starts the next one,
     * so the record says why the song ended.
     */
    static void willEnd(String reason) {
        pendingEnd = reason;
        pendingEndAt = clock.elapsed();
    }

    /**
     * A backend started {@code t} at {@code seekTo}. The same song resumed or reopened at a later point continues the
     * record on now; anything else closes it and opens a new one.
     */
    static void onStart(Context c, Player.Track t, long seekTo) {
        if (t == null || t.id == null || t.name == null || t.name.isEmpty()) return;
        ctx(c);
        synchronized (LOCK) {
            recoverLocked();
            tickLocked();
            boolean same = cur != null && t.id.equals(cur.id);
            if (same && seekTo > 0 && !END.equals(pendingEnd)) { curTrack = t; return; }
            String reason = pendingEnd != null && clock.elapsed() - pendingEndAt < 5000 ? pendingEnd : PICK;
            boolean repeatOne = same && END.equals(reason) && "track".equals(Player.repeat);
            closeLocked(reason);
            cur = new Event();
            cur.id = t.id;
            cur.start = clock.now();
            cur.dur = t.durationGuessed ? 0 : t.duration;
            cur.shuffle = Player.shuffle;
            cur.repeat = Player.repeat == null ? "off" : Player.repeat;
            cur.repeatPlay = repeatOne;
            curTrack = t;
            lastTick = clock.elapsed();
            lastAudible = false;
            pendingEnd = null;
            saveSongLocked(Song.of(t));
            saveCurrentLocked();
        }
        if (!ticking && Spotify.MAIN != null) {
            ticking = true;
            Spotify.MAIN.postDelayed(TICK, 2000);
        }
    }

    /** Playback of the song on now failed (bad video, no network…). */
    static void onError() {
        synchronized (LOCK) {
            tickLocked();
            if (cur != null && cur.ms < PLAY_MIN_MS) closeLocked(ERROR);
        }
    }

    /** The queue ran out and playback stopped after this song. */
    static void onStopped() {
        synchronized (LOCK) {
            tickLocked();
            closeLocked(END);
        }
    }

    /** Adds the heard time since the last tick; closes the record when another song (e.g. Spotify) took over. */
    static void tick() {
        synchronized (LOCK) { tickLocked(); }
    }

    private static void tickLocked() {
        if (cur == null) return;
        long now = clock.elapsed();
        Player.Track t = Player.track;
        if (t == null || !cur.id.equals(t.id)) {
            // something else is playing now (a Spotify song, or the backend was replaced)
            if (lastAudible) cur.ms += Math.min(now - lastTick, 30_000L);
            closeLocked(pendingEnd != null ? pendingEnd : PICK);
            return;
        }
        if (lastAudible) cur.ms += Math.max(0, Math.min(now - lastTick, 30_000L));
        lastTick = now;
        lastAudible = audible.getAsBoolean();
        if (curTrack != null && !curTrack.durationGuessed && curTrack.duration > 0) cur.dur = curTrack.duration;
        if (now - lastSave > 15_000L) saveCurrentLocked();
    }

    private static void closeLocked(String reason) {
        if (cur == null) return;
        Event e = cur;
        cur = null;
        curTrack = null;
        e.end = reason == null ? PICK : reason;
        deleteCurrentLocked();
        if (e.ms <= 0 && !ERROR.equals(e.end)) return;   // never heard: nothing to keep
        appendLocked(e);
    }

    /** The song on now as a record (for live stats); null when nothing is on. */
    static Event current() {
        synchronized (LOCK) {
            tickLocked();
            if (cur == null) return null;
            Event e = new Event();
            e.id = cur.id; e.start = cur.start; e.ms = cur.ms; e.dur = cur.dur; e.end = "now";
            e.shuffle = cur.shuffle; e.repeat = cur.repeat; e.repeatPlay = cur.repeatPlay;
            return e;
        }
    }

    // ------------------------------------------------------------------ storage

    private static File dir() {
        Context c = ctx(null);
        if (c == null) return null;
        File d = new File(c.getFilesDir(), "listen");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static String monthOf(long epochMs) {
        return new SimpleDateFormat("yyyy-MM", Locale.US).format(new Date(epochMs));
    }

    private static void append(File f, String line) {
        try (FileOutputStream os = new FileOutputStream(f, true)) {
            os.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    private static void appendLocked(Event e) {
        File d = dir();
        if (d == null) return;
        try {
            append(new File(d, monthOf(e.start) + ".jsonl"), e.json().toString());
            if (since() == 0 || e.start < since()) setSince(e.start);
            generation++;
        } catch (Exception ignored) {}
    }

    private static Map<String, Song> songs;

    private static void saveSongLocked(Song s) {
        loadSongsLocked();
        Song old = songs.get(s.id);
        if (old != null) {
            // keep what we knew when the new listing lacks it
            if (s.dur <= 0) s.dur = old.dur;
            if (nz(s.art).isEmpty()) s.art = old.art;
            if (nz(s.album).isEmpty()) s.album = old.album;
            if (nz(s.albumUri).isEmpty()) s.albumUri = old.albumUri;
            if (nz(s.artistUri).isEmpty()) s.artistUri = old.artistUri;
            if (s.sameAs(old)) return;
        }
        songs.put(s.id, s);
        File d = dir();
        if (d == null) return;
        try { append(new File(d, "tracks.jsonl"), s.json().toString()); } catch (Exception ignored) {}
    }

    private static void loadSongsLocked() {
        if (songs != null) return;
        songs = new HashMap<>();
        File d = dir();
        if (d == null) return;
        for (String line : lines(new File(d, "tracks.jsonl"))) {
            try { Song s = Song.from(new JSONObject(line)); if (s != null) songs.put(s.id, s); } catch (Exception ignored) {}
        }
    }

    /** Every known song by id. */
    static Map<String, Song> songs() {
        synchronized (LOCK) {
            loadSongsLocked();
            return new HashMap<>(songs);
        }
    }

    private static List<String> lines(File f) {
        List<String> out = new ArrayList<>();
        if (f == null || !f.exists()) return out;
        try {
            String all = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            for (String l : all.split("\n")) if (!l.trim().isEmpty()) out.add(l);
        } catch (Exception ignored) {}
        return out;
    }

    /** Bumped on every new record, so cached stats know when to recompute. */
    static volatile int generation;

    /** Every finished record, oldest first (plus the song on now when {@code withCurrent}). */
    static List<Event> events(boolean withCurrent) {
        List<Event> out = new ArrayList<>();
        synchronized (LOCK) {
            recoverLocked();
            File d = dir();
            if (d != null) {
                File[] fs = d.listFiles((x, n) -> n.matches("\\d{4}-\\d{2}\\.jsonl"));
                if (fs != null) {
                    java.util.Arrays.sort(fs, (a, b) -> a.getName().compareTo(b.getName()));
                    for (File f : fs) {
                        for (String line : lines(f)) {
                            try { Event e = Event.from(new JSONObject(line)); if (e != null) out.add(e); } catch (Exception ignored) {}
                        }
                    }
                }
            }
        }
        out.sort((a, b) -> Long.compare(a.start, b.start));
        if (withCurrent) {
            Event c = current();
            if (c != null && c.ms > 0) out.add(c);
        }
        return out;
    }

    private static JSONObject meta() {
        File d = dir();
        if (d == null) return new JSONObject();
        List<String> l = lines(new File(d, "meta.json"));
        try { return l.isEmpty() ? new JSONObject() : new JSONObject(String.join("", l)); } catch (Exception e) { return new JSONObject(); }
    }

    private static void writeMeta(JSONObject m) {
        File d = dir();
        if (d == null) return;
        try { java.nio.file.Files.write(new File(d, "meta.json").toPath(), m.toString().getBytes(StandardCharsets.UTF_8)); } catch (Exception ignored) {}
    }

    /** When exact recording began (epoch ms), 0 before the first record. */
    static long since() { return meta().optLong("since", 0); }

    private static void setSince(long t) {
        JSONObject m = meta();
        try { m.put("since", t); } catch (Exception ignored) {}
        writeMeta(m);
    }

    private static void saveCurrentLocked() {
        File d = dir();
        if (d == null || cur == null) return;
        lastSave = clock.elapsed();
        try { java.nio.file.Files.write(new File(d, "current.json").toPath(), cur.json().toString().getBytes(StandardCharsets.UTF_8)); } catch (Exception ignored) {}
    }

    private static void deleteCurrentLocked() {
        File d = dir();
        if (d != null) new File(d, "current.json").delete();
    }

    private static boolean recovered;

    /** A record left open when the app was closed or killed: keep what was heard, ended as "closed". */
    private static void recoverLocked() {
        if (recovered) return;
        File d = dir();
        if (d == null) return;
        recovered = true;
        if (cur != null) return;
        File f = new File(d, "current.json");
        List<String> l = lines(f);
        f.delete();
        if (l.isEmpty()) return;
        try {
            Event e = Event.from(new JSONObject(String.join("", l)));
            if (e != null && e.ms > 0) { e.end = CLOSED; appendLocked(e); }
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ backup

    /**
     * Everything the Recap is made of, as one JSON document: the exact records, the song details and the older
     * month-by-month counts from before exact recording began.
     */
    static JSONObject exportAll(Context c) throws Exception {
        ctx(c);
        JSONObject root = new JSONObject().put("format", "nowandthen-listening").put("version", 1)
                .put("exported", clock.now()).put("since", since());
        JSONArray ev = new JSONArray();
        for (Event e : events(false)) ev.put(e.json());
        JSONArray so = new JSONArray();
        for (Song s : songs().values()) so.put(s.json());
        root.put("events", ev).put("songs", so).put("legacy", Recap.exportLegacy(c));
        return root;
    }

    /**
     * Merges a backup in. Records already here (same song, same start) and older monthly counts already here are
     * left as they are, so importing the same file twice changes nothing. Returns how many new records were added.
     */
    static int importAll(Context c, JSONObject root) throws Exception {
        ctx(c);
        if (!"nowandthen-listening".equals(root.optString("format"))) throw new IllegalArgumentException("not a listening backup");
        int added = 0;
        synchronized (LOCK) {
            recoverLocked();
            Set<String> have = new HashSet<>();
            for (Event e : eventsUnlocked()) have.add(e.key());
            JSONArray so = root.optJSONArray("songs");
            if (so != null) for (int i = 0; i < so.length(); i++) {
                Song s = Song.from(so.optJSONObject(i));
                if (s != null) saveSongLocked(s);
            }
            // group new records per month file, appended in start order
            List<Event> fresh = new ArrayList<>();
            JSONArray ev = root.optJSONArray("events");
            if (ev != null) for (int i = 0; i < ev.length(); i++) {
                Event e = Event.from(ev.optJSONObject(i));
                if (e != null && have.add(e.key())) fresh.add(e);
            }
            fresh.sort((a, b) -> Long.compare(a.start, b.start));
            for (Event e : fresh) appendLocked(e);
            added = fresh.size();
            long s = root.optLong("since", 0);
            if (s > 0 && (since() == 0 || s < since())) setSince(s);
        }
        Recap.importLegacy(c, root.optJSONArray("legacy"));
        generation++;
        return added;
    }

    private static List<Event> eventsUnlocked() {
        List<Event> out = new ArrayList<>();
        File d = dir();
        if (d == null) return out;
        File[] fs = d.listFiles((x, n) -> n.matches("\\d{4}-\\d{2}\\.jsonl"));
        if (fs == null) return out;
        for (File f : fs) for (String line : lines(f)) {
            try { Event e = Event.from(new JSONObject(line)); if (e != null) out.add(e); } catch (Exception ignored) {}
        }
        return out;
    }

    /** Tests: forget in-memory state (files stay). */
    static void resetForTest() {
        synchronized (LOCK) {
            cur = null; curTrack = null; songs = null; recovered = false; pendingEnd = null; lastAudible = false;
        }
    }

    /** Tests: wipe the whole log. */
    static void clearForTest(Context c) {
        ctx(c);
        synchronized (LOCK) {
            File d = dir();
            File[] fs = d == null ? null : d.listFiles();
            if (fs != null) for (File f : fs) f.delete();
            cur = null; curTrack = null; songs = null; recovered = false; pendingEnd = null; lastAudible = false;
        }
    }
}
