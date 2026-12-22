package com.oneuibook.prism;

import android.content.Context;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the user likes, read from how they listened: every play counts by how much of the song was heard, a quick "next"
 * counts against it, and older listening fades (half after {@link #HALF_LIFE_DAYS} days). Computed on the phone from the
 * listening log, plus YouTube Music's history and likes when signed in. Used by search ranking and {@link Reco}.
 */
final class Taste {
    private Taste() {}

    static final double HALF_LIFE_DAYS = 45;

    static final class Song {
        String key;
        Player.Track track;     // latest details; null uri for songs that can't be played here
        double score;           // decayed: > 0 liked, < 0 skipped away
        int plays, skips;
        long last;
        boolean liked;
    }

    static final class Model {
        final Map<String, Song> songs = new HashMap<>();        // by song key
        final Map<String, Double> artists = new HashMap<>();    // by normalized name
        /** Ids, song keys and title keys of everything heard, liked or in the account's history. */
        final Set<String> known = new HashSet<>();
        double topArtist = 0;

        boolean isEmpty() { return songs.isEmpty(); }

        /** −1 (keeps being skipped) … 1 (a favourite); 0 unknown. */
        double song(Player.Track t) {
            Song s = songs.get(YouTubeMusic.songKey(t));
            return s == null ? 0 : squash(s.score);
        }

        /** 0 (never heard) … 1 (the most played artist): the best of the credited artists. */
        double artist(String credit) {
            double best = 0;
            for (String a : YouTubeMusic.splitArtists(credit)) {
                Double v = artists.get(YouTubeMusic.normName(a));
                if (v != null) best = Math.max(best, v);
            }
            return topArtist <= 0 || best <= 0 ? 0 : Math.sqrt(Math.min(1, best / topArtist));
        }

        boolean knows(Player.Track t) {
            return known.contains(nz(t.id)) || known.contains(YouTubeMusic.songKey(t)) || known.contains(YouTubeMusic.titleKey(t));
        }
    }

    private static String nz(String s) { return s == null ? "" : s; }

    static double squash(double s) { return s / (Math.abs(s) + 1.5); }

    /** What one play says about the song: 1 heard through, about half for a half, −0.8 for a skip within seconds. */
    static double playWeight(RecapStats.Row r) {
        if (!r.exact) return 0.8 * Math.max(1, r.plays);
        if (Listen.ERROR.equals(r.end)) return 0;
        double f = r.dur > 0 ? Math.min(1, r.ms / (double) r.dur) : (r.counted ? 0.7 : 0.2);
        if (r.completed || Listen.END.equals(r.end)) return 1;
        if (r.counted) return 0.35 + 0.65 * f;
        return r.skipped ? -0.8 * (1 - f) : 0;   // another song picked or the app closed says little
    }

    /** {@code account}: the signed-in history and likes (see YouTubeMusic.personalSongs), {@code liked}: ids among them. */
    static Model compute(List<RecapStats.Row> rows, List<Widgets.Item> account, Set<String> liked, long now) {
        Model m = new Model();
        for (RecapStats.Row r : rows) {
            if (r.name == null || r.name.isEmpty()) continue;
            Player.Track t = new Player.Track();
            t.id = r.id; t.uri = r.uri; t.name = r.name; t.artist = nz(r.artist); t.album = nz(r.album);
            t.albumUri = r.albumUri; t.artistUri = r.artistUri; t.art = r.art; t.artSmall = r.art; t.duration = r.dur;
            if (t.duration <= 0) { t.duration = 210_000L; t.durationGuessed = true; }
            Song s = at(m, t);
            double decay = Math.pow(0.5, Math.max(0, now - r.when) / 86_400_000.0 / HALF_LIFE_DAYS);
            s.score += playWeight(r) * decay;
            s.plays += r.plays;
            if (r.skipped) s.skips++;
            if (r.when >= s.last) { s.last = r.when; s.track = t; }
            if (r.ms > 0 && !r.skipped) know(m, t);
        }
        // the account's own list, newest first: plays on other devices, and likes
        for (int i = 0; i < account.size(); i++) {
            Player.Track t = account.get(i).track;
            if (t == null || t.name == null) continue;
            boolean lk = liked.contains(t.id);
            Song s = at(m, t);
            if (s.track == null) s.track = t;
            s.liked |= lk;
            s.score += lk ? 0.9 : 0.5 / (1 + i / 40.0);
            know(m, t);
        }
        for (Song s : m.songs.values()) {
            if (s.score == 0 || s.track == null) continue;
            // one song on repeat is not ten songs by the artist
            double v = Math.signum(s.score) * Math.sqrt(Math.abs(s.score));
            boolean first = true;
            for (String a : new java.util.LinkedHashSet<>(RecapStats.artistsOf(s.track.artist))) {
                for (String n : new HashSet<>(aliases(a))) m.artists.merge(n, first ? v : 0.6 * v, Double::sum);
                first = false;
            }
        }
        for (double v : m.artists.values()) m.topArtist = Math.max(m.topArtist, v);
        return m;
    }

    private static List<String> aliases(String artist) {
        List<String> out = new ArrayList<>();
        for (String x : YouTubeMusic.splitArtists(artist)) { String n = YouTubeMusic.normName(x); if (!n.isEmpty()) out.add(n); }
        return out;
    }

    private static Song at(Model m, Player.Track t) {
        String k = YouTubeMusic.songKey(t);
        Song s = m.songs.get(k);
        if (s == null) { s = new Song(); s.key = k; m.songs.put(k, s); }
        return s;
    }

    private static void know(Model m, Player.Track t) {
        if (t.id != null && !t.id.isEmpty()) m.known.add(t.id);
        String a = YouTubeMusic.songKey(t), b = t.durationGuessed ? "" : YouTubeMusic.titleKey(t);
        if (!a.isEmpty()) m.known.add(a);
        if (!b.isEmpty()) m.known.add(b);
    }

    private static Model cache;
    private static int cacheGen = -1;
    private static long cacheAt;

    /** Worker thread (reads the log, may ask for the account's history). */
    static synchronized Model model(Context c) { return model(c, YouTubeMusic.personalSongs()); }

    static synchronized Model model(Context c, List<Widgets.Item> account) {
        long now = System.currentTimeMillis();
        if (cache != null && cacheGen == Listen.generation && now - cacheAt < 10 * 60_000L) return cache;
        int gen = Listen.generation;
        try {
            cache = compute(RecapStats.load(c).rows, account == null ? new ArrayList<>() : account, YouTubeMusic.likedIds, now);
        } catch (Exception e) { cache = new Model(); }
        cacheGen = gen;
        cacheAt = now;
        return cache;
    }

    static synchronized void invalidate() { cache = null; }

    /** For search: how much a song is the user's own, 0…1. Worker thread. */
    static SearchRank.Affinity affinity(Context c, List<Widgets.Item> account) {
        if (c == null) return null;
        final Model m = model(c, account);
        if (m.isEmpty()) return null;
        return t -> 0.75 * Math.max(0, m.song(t)) + 0.25 * m.artist(t.artist);
    }
}
