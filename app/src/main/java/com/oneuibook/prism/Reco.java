package com.oneuibook.prism;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Songs picked for the user: the daily mixes and the "New" (digging) page.
 *
 * <p>YouTube Music's radio of one song knows what goes with that song but nothing about the rest of the user's taste.
 * Here the radios of several favourites are taken together: a song that turns up in the radios of three favourites is a
 * far better guess than one from a single radio. {@link Taste} then says which songs are already known (left out of New,
 * a minority in the mixes), which keep being skipped (left out) and which artists to lean to.
 */
final class Reco {
    private Reco() {}

    static final int SEEDS = 10, MIX_SIZE = 30, NEW_SIZE = 30;

    static final class Mix {
        String title;
        final List<String> artists = new ArrayList<>();
        final List<Widgets.Item> tracks = new ArrayList<>();
    }

    /** Everything made for one day. */
    static final class Daily {
        String day = "";
        int seeds;
        final List<Mix> mixes = new ArrayList<>();
        /** Never heard, picked by several favourites at once. */
        final List<Widgets.Item> picks = new ArrayList<>();
        /** One song each by artists never heard before. */
        final List<Widgets.Item> newArtists = new ArrayList<>();
        /** Never heard and out this year or last. */
        final List<Widgets.Item> fresh = new ArrayList<>();
        /** Newly released albums by artists the user knows, or close to them. */
        final List<Widgets.Item> albums = new ArrayList<>();
        /** "Because you like …": the favourite and unheard songs from its radio. */
        final List<Mix> because = new ArrayList<>();
        boolean isEmpty() { return mixes.isEmpty() && picks.isEmpty() && fresh.isEmpty() && newArtists.isEmpty(); }
    }

    static final class Seed {
        final Player.Track track;
        final double weight;
        final List<Player.Track> radio;
        Seed(Player.Track t, double w, List<Player.Track> r) { track = t; weight = w; radio = r; }
    }

    static final class Cand {
        Player.Track t;
        double score;
        int votes;
        Seed best;
        double bestPart;
    }

    // ------------------------------------------------------------------ picking (no network; covered by tests)

    /** The songs to start from: favourites, at most one per artist, varied from day to day by {@code rng}. */
    static List<Taste.Song> pickSeeds(Taste.Model m, int n, Random rng) {
        List<Taste.Song> all = new ArrayList<>();
        for (Taste.Song s : m.songs.values()) if (s.score > 0.2 && YouTubeMusic.isYtm(s.track)) all.add(s);
        final Map<Taste.Song, Double> key = new java.util.IdentityHashMap<>();
        for (Taste.Song s : all) key.put(s, (Taste.squash(s.score) + 0.5 * m.artist(s.track.artist)) * (0.65 + 0.7 * rng.nextDouble()));
        all.sort((a, b) -> Double.compare(key.get(b), key.get(a)));
        List<Taste.Song> out = new ArrayList<>();
        Set<String> artists = new HashSet<>();
        for (int pass = 0; pass < 2 && out.size() < n; pass++) {
            for (Taste.Song s : all) {
                if (out.size() >= n) break;
                if (out.contains(s) || (pass == 0 && !artists.add(mainArtist(s.track)))) continue;
                if (pass == 1 && count(out, mainArtist(s.track)) >= 2) continue;
                out.add(s);
            }
        }
        return out;
    }

    private static int count(List<Taste.Song> l, String artist) {
        int n = 0;
        for (Taste.Song s : l) if (artist.equals(mainArtist(s.track))) n++;
        return n;
    }

    static String mainArtist(Player.Track t) {
        List<String> a = YouTubeMusic.splitArtists(t.artist);
        return a.isEmpty() ? "" : YouTubeMusic.normName(a.get(0));
    }

    /** Songs from several radios together, best first: votes by position and by how much the favourite is liked. */
    static List<Cand> vote(List<Seed> seeds, Taste.Model m) {
        Map<String, Cand> by = new LinkedHashMap<>();
        Map<String, String> twin = new HashMap<>();    // title + length → song key (another upload of the same song)
        for (Seed s : seeds) {
            Set<String> once = new HashSet<>();
            boolean seedVariant = SearchRank.unwantedVariant(s.track.name, "", "");
            for (int i = 0; i < s.radio.size(); i++) {
                Player.Track t = s.radio.get(i);
                if (!usable(t) || (!seedVariant && SearchRank.unwantedVariant(t.name, "", ""))) continue;
                String k = YouTubeMusic.songKey(t), tk = YouTubeMusic.titleKey(t);
                if (k.isEmpty()) continue;
                if (!tk.isEmpty()) { String other = twin.putIfAbsent(tk, k); if (other != null) k = other; }
                if (!once.add(k)) continue;
                Cand c = by.get(k);
                if (c == null) { c = new Cand(); c.t = t; by.put(k, c); }
                else if (c.t.year == 0 && t.year > 0) c.t = t;  // the album version rather than someone's upload
                double part = s.weight / (1 + 0.05 * i);
                c.score += part;
                c.votes++;
                if (part > c.bestPart) { c.bestPart = part; c.best = s; }
            }
        }
        List<Cand> out = new ArrayList<>(by.values());
        for (Cand c : out) {
            c.score *= 1 + 0.35 * (c.votes - 1);            // agreement between favourites is the strongest sign
            if (c.t.year == 0) c.score *= 0.5;               // no album: mostly covers and re-uploads
            double liked = m.song(c.t);
            if (liked < 0) c.score *= Math.max(0, 1 + 2 * liked);
        }
        out.removeIf(c -> c.score <= 0 || m.song(c.t) < -0.4);
        out.sort((a, b) -> Double.compare(b.score, a.score));
        return out;
    }

    static boolean usable(Player.Track t) {
        if (t == null || t.id == null || t.name == null || t.name.isEmpty()) return false;
        // hour-long compilations, 40-second interludes
        return t.durationGuessed || (t.duration >= 60_000L && t.duration <= 10 * 60_000L);
    }

    /** Best first, but no artist more than {@code perArtist} times nor again within {@code apart} songs. */
    static List<Player.Track> spread(List<Player.Track> ranked, int n, int perArtist, int apart) {
        List<Player.Track> left = new ArrayList<>(ranked), out = new ArrayList<>();
        Map<String, Integer> used = new HashMap<>();
        while (out.size() < n && !left.isEmpty()) {
            int pick = -1;
            for (int i = 0; i < left.size(); i++) {
                String a = mainArtist(left.get(i));
                if (used.getOrDefault(a, 0) >= perArtist) continue;
                boolean close = false;
                for (int j = Math.max(0, out.size() - apart); j < out.size(); j++) if (a.equals(mainArtist(out.get(j)))) close = true;
                if (close) continue;
                pick = i;
                break;
            }
            if (pick < 0) {
                // only artists just heard are left: take the best one still under its limit
                for (int i = 0; i < left.size() && pick < 0; i++) if (used.getOrDefault(mainArtist(left.get(i)), 0) < perArtist) pick = i;
                if (pick < 0) break;
            }
            Player.Track t = left.remove(pick);
            used.merge(mainArtist(t), 1, Integer::sum);
            out.add(t);
        }
        return out;
    }

    /** Favourites whose radios share artists belong in one mix; at most {@code max} groups. */
    static List<List<Seed>> group(List<Seed> seeds, int max) {
        List<List<Seed>> g = new ArrayList<>();
        for (Seed s : seeds) { List<Seed> one = new ArrayList<>(); one.add(s); g.add(one); }
        while (g.size() > 1) {
            int bi = -1, bj = -1;
            double best = -1;
            for (int i = 0; i < g.size(); i++) for (int j = i + 1; j < g.size(); j++) {
                double sum = 0;
                for (Seed a : g.get(i)) for (Seed b : g.get(j)) sum += overlap(a, b);
                double avg = sum / (g.get(i).size() * g.get(j).size());
                if (avg > best) { best = avg; bi = i; bj = j; }
            }
            // very alike: always one mix; otherwise only until few enough are left
            if (g.size() <= max && best < 0.35) break;
            g.get(bi).addAll(g.remove(bj));
        }
        g.sort((a, b) -> Double.compare(weight(b), weight(a)));
        return g;
    }

    private static double weight(List<Seed> l) { double w = 0; for (Seed s : l) w += s.weight; return w; }

    private static double overlap(Seed a, Seed b) {
        Set<String> x = new HashSet<>(), y = new HashSet<>();
        for (Player.Track t : a.radio) x.add(mainArtist(t));
        for (Player.Track t : b.radio) y.add(mainArtist(t));
        if (x.isEmpty() || y.isEmpty()) return 0;
        int n = Math.min(x.size(), y.size());
        x.retainAll(y);
        return x.size() / (double) n;
    }

    /** One mix: mostly new songs around the favourites, every third or so one the user already loves. */
    static Mix mix(List<Seed> seeds, Taste.Model m, Set<String> used) {
        Mix x = new Mix();
        Set<String> names = new LinkedHashSet<>();
        for (Seed s : seeds) names.add(displayArtist(s.track));
        for (String n : names) if (x.artists.size() < 3) x.artists.add(n);
        List<Player.Track> loved = new ArrayList<>(), fresh = new ArrayList<>();
        for (Seed s : seeds) loved.add(s.track);
        for (Cand c : vote(seeds, m)) {
            if (used.contains(YouTubeMusic.songKey(c.t))) continue;
            (m.knows(c.t) ? loved : fresh).add(c.t);
        }
        loved.removeIf(t -> m.song(t) <= 0 && !isSeed(seeds, t));
        dedupe(loved);
        int nOld = Math.min(MIX_SIZE / 3, loved.size());
        List<Player.Track> a = spread(loved, nOld, 2, 2), b = spread(fresh, MIX_SIZE - a.size(), 2, 4), out = new ArrayList<>();
        int ai = 0, bi = 0;
        while (ai < a.size() || bi < b.size()) {
            if (ai < a.size()) out.add(a.get(ai++));
            for (int k = 0; k < 2 && bi < b.size(); k++) out.add(b.get(bi++));
        }
        for (Player.Track t : spread(out, MIX_SIZE, 3, 2)) { x.tracks.add(item(t)); used.add(YouTubeMusic.songKey(t)); }
        return x;
    }

    private static boolean isSeed(List<Seed> seeds, Player.Track t) { for (Seed s : seeds) if (s.track == t) return true; return false; }

    private static void dedupe(List<Player.Track> l) {
        Set<String> seen = new HashSet<>();
        l.removeIf(t -> !seen.add(YouTubeMusic.songKey(t)));
    }

    static String displayArtist(Player.Track t) {
        List<String> a = RecapStats.artistsOf(t.artist);
        String s = a.isEmpty() ? nz(t.artist) : a.get(0);
        int p = s.indexOf('(');
        return p > 1 ? s.substring(0, p).trim() : s;
    }

    private static String nz(String s) { return s == null ? "" : s; }

    /**
     * Fills the New page from the voted songs. Known songs are out; songs offered on an earlier day and not taken up
     * wait behind ones never offered ({@code shown}: song key → times offered).
     */
    static void fillNew(Daily d, List<Seed> seeds, Taste.Model m, Map<String, Integer> shown, int year) {
        List<Cand> cs = vote(seeds, m);
        cs.removeIf(c -> m.knows(c.t));
        // a song in the radio of every corner of the user's taste is simply a hit: less of a find than one that
        // belongs to a single corner
        Map<String, Integer> corners = new HashMap<>();
        for (List<Seed> g : group(seeds, 4)) {
            Set<String> in = new HashSet<>();
            for (Seed x : g) for (Player.Track t : x.radio) in.add(YouTubeMusic.songKey(t));
            for (String k : in) corners.merge(k, 1, Integer::sum);
        }
        for (Cand c : cs) {
            c.score *= Math.pow(0.6, Math.max(0, corners.getOrDefault(YouTubeMusic.songKey(c.t), 1) - 1));
            // digging: an artist the user already plays a lot is no discovery
            c.score *= 1 - 0.65 * m.artist(c.t.artist);
            Integer n = shown.get(YouTubeMusic.songKey(c.t));
            if (n != null) c.score *= Math.pow(0.12, Math.min(3, n));
        }
        cs.sort((a, b) -> Double.compare(b.score, a.score));
        Set<String> used = new HashSet<>();
        List<Player.Track> l = new ArrayList<>();
        for (Cand c : cs) l.add(c.t);
        take(d.picks, spread(l, NEW_SIZE, 2, 4), used);
        l.clear();
        for (Cand c : cs) if (c.t.year >= year - 1 && !used.contains(YouTubeMusic.songKey(c.t))) l.add(c.t);
        take(d.fresh, spread(l, 20, 2, 3), used);
        l.clear();
        for (Cand c : cs) if (m.artist(c.t.artist) == 0 && !used.contains(YouTubeMusic.songKey(c.t))) l.add(c.t);
        // artists already shown above are no longer "first time here"
        Set<String> above = new HashSet<>();
        for (Widgets.Item it : d.picks) above.add(mainArtist(it.track));
        for (Widgets.Item it : d.fresh) above.add(mainArtist(it.track));
        l.removeIf(t -> above.contains(mainArtist(t)));
        take(d.newArtists, spread(l, 20, 1, 1), used);
        for (Seed s : seeds) {
            if (d.because.size() >= 3) break;
            Mix b = new Mix();
            b.title = s.track.name;
            b.artists.add(displayArtist(s.track));
            l.clear();
            for (Cand c : cs) if (c.best == s && !used.contains(YouTubeMusic.songKey(c.t))) l.add(c.t);
            take(b.tracks, spread(l, 12, 2, 2), used);
            if (b.tracks.size() >= 5) d.because.add(b);
        }
    }

    private static void take(List<Widgets.Item> into, List<Player.Track> from, Set<String> used) {
        for (Player.Track t : from) if (used.add(YouTubeMusic.songKey(t))) into.add(item(t));
    }

    static Widgets.Item item(Player.Track t) {
        Widgets.Item it = new Widgets.Item();
        it.type = "ytm_track";
        it.id = t.id; it.uri = t.uri; it.title = t.name; it.subtitle = t.artist; it.image = t.art; it.track = t;
        return it;
    }

    /**
     * The next songs of a running radio, in a better order: no karaoke / live / sped-up versions, nothing the user keeps
     * skipping, no artist skipped twice lately, artists spread out, and a slight lean to artists they like.
     */
    static List<Player.Track> tidyRadio(List<Player.Track> got, Taste.Model m, Player.Track seed, List<Player.Track> before) {
        boolean seedVariant = seed != null && SearchRank.unwantedVariant(seed.name, "", "");
        List<Player.Track> l = new ArrayList<>();
        final Map<Player.Track, Double> pos = new java.util.IdentityHashMap<>();
        for (int i = 0; i < got.size(); i++) {
            Player.Track t = got.get(i);
            if (!usable(t) || (!seedVariant && SearchRank.unwantedVariant(t.name, "", ""))) continue;
            if (m.song(t) < -0.3) continue;
            double a = m.artist(t.artist);
            boolean cold = a == 0 && dislikes(m, t);
            pos.put(t, i - 6 * a - 4 * Math.max(0, m.song(t)) + (cold ? 25 : 0));
            l.add(t);
        }
        l.sort((a, b) -> Double.compare(pos.get(a), pos.get(b)));
        // the songs right before count for the spacing too
        int k = Math.min(2, before.size());
        List<Player.Track> head = new ArrayList<>(before.subList(before.size() - k, before.size()));
        List<Player.Track> out = new ArrayList<>();
        Map<String, Integer> used = new HashMap<>();
        while (!l.isEmpty()) {
            int pick = -1;
            for (int i = 0; i < l.size() && pick < 0; i++) {
                String a = mainArtist(l.get(i));
                boolean close = false;
                for (int j = Math.max(0, head.size() - 2); j < head.size(); j++) if (a.equals(mainArtist(head.get(j)))) close = true;
                if (!close && used.getOrDefault(a, 0) < 4) pick = i;
            }
            if (pick < 0) break;
            Player.Track t = l.remove(pick);
            used.merge(mainArtist(t), 1, Integer::sum);
            head.add(t);
            out.add(t);
        }
        return out;
    }

    private static boolean dislikes(Taste.Model m, Player.Track t) {
        Double v = m.artists.get(mainArtist(t));
        return v != null && v < -1;
    }

    // ------------------------------------------------------------------ the day's songs

    private static Daily today;
    private static boolean loading;
    private static final List<Consumer<Daily>> waiting = new ArrayList<>();
    /** Test fixture: used instead of asking YouTube Music. */
    static Daily testDaily;

    static String dayKey() {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.HOUR_OF_DAY, -4);     // a night owl's day ends at 4
        return String.format(java.util.Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    /** Main thread. Today's songs, made once a day; {@code again} makes a new set, leaving out what was just offered. */
    static void daily(Context c, boolean again, Consumer<Daily> cb) {
        if (testDaily != null || YouTubeMusic.testFixtures != null) { cb.accept(testDaily == null ? new Daily() : testDaily); return; }
        if (!again && today != null && today.day.equals(dayKey())) { cb.accept(today); return; }
        waiting.add(cb);
        if (loading) return;
        loading = true;
        final Context app = c.getApplicationContext();
        Spotify.IO.execute(() -> {
            Daily d = null;
            try {
                if (!again) d = read(app);
                // a day begun without any listening to go by is remade once there is some
                if (d == null || !d.day.equals(dayKey()) || (d.seeds < 3 && Taste.model(app).songs.size() >= 10)) d = make(app, again);
            } catch (Throwable ignored) {}
            final Daily got = d;
            Spotify.MAIN.post(() -> {
                loading = false;
                if (got != null && !got.isEmpty()) today = got;
                List<Consumer<Daily>> l = new ArrayList<>(waiting);
                waiting.clear();
                Daily res = got != null && !got.isEmpty() ? got : (today != null ? today : new Daily());
                for (Consumer<Daily> k : l) k.accept(res);
            });
        });
    }

    /** Worker thread: asks for the favourites' radios (a few at a time) and builds the day. */
    static Daily make(Context c, boolean again) {
        Map<String, Integer> shown = readShown(c);
        String day = dayKey();
        Daily d = make(Taste.model(c), shown, day, new Random(again ? System.nanoTime() : day.hashCode()));
        if (again) {
            // "refresh" on the New page is about New: the day's mixes stay as they are
            Daily old = read(c);
            if (old != null && old.day.equals(day) && !old.mixes.isEmpty()) { d.mixes.clear(); d.mixes.addAll(old.mixes); }
        }
        if (!d.isEmpty()) write(c, d, shown);
        return d;
    }

    static Daily make(Taste.Model m, Map<String, Integer> shown, String day, Random rng) {
        Daily d = new Daily();
        d.day = day;
        List<Player.Track> from = new ArrayList<>();
        List<Double> w = new ArrayList<>();
        for (Taste.Song s : pickSeeds(m, SEEDS, rng)) { from.add(s.track); w.add(0.4 + Taste.squash(s.score)); }
        d.seeds = from.size();
        if (from.size() < 3) {
            // nothing to go by yet: what is popular now stands in for favourites
            List<Widgets.Item> hot = YouTubeMusic.popularSync();
            Collections.shuffle(hot, rng);
            for (Widgets.Item it : hot) if (it.track != null && from.size() < 6) { from.add(it.track); w.add(0.3); }
        }
        List<Seed> seeds = radios(from, w);
        if (seeds.isEmpty()) return d;
        if (d.seeds >= 3) {
            Set<String> used = new HashSet<>();
            for (List<Seed> g : group(seeds, 4)) {
                Mix x = mix(g, m, used);
                if (x.tracks.size() >= 12) d.mixes.add(x);
            }
        }
        // one step further out: the radios of the best finds reach songs no favourite's radio has
        List<Player.Track> hop = new ArrayList<>();
        List<Double> hw = new ArrayList<>();
        Set<String> artists = new HashSet<>();
        for (Cand k : vote(seeds, m)) {
            if (hop.size() >= 4) break;
            if (m.knows(k.t) || m.artist(k.t.artist) > 0 || !artists.add(mainArtist(k.t))) continue;
            hop.add(k.t); hw.add(0.3);
        }
        List<Seed> wide = new ArrayList<>(seeds);
        wide.addAll(radios(hop, hw));
        fillNew(d, wide, m, shown, Calendar.getInstance().get(Calendar.YEAR));
        d.because.removeIf(b -> { for (Player.Track t : hop) if (t.name.equals(b.title)) return true; return false; });
        // new albums by artists the user plays, then by artists around them
        Map<String, Double> near = new HashMap<>();
        for (Cand k : vote(wide, m)) near.merge(mainArtist(k.t), k.score * 0.1, Double::sum);
        List<Widgets.Item> al = new ArrayList<>();
        final Map<Widgets.Item, Double> as = new java.util.IdentityHashMap<>();
        for (Widgets.Item a : YouTubeMusic.newAlbumsSync()) {
            double s = 0;
            for (String part : YouTubeMusic.splitArtists(albumArtist(a.subtitle))) {
                Double n = near.get(YouTubeMusic.normName(part));
                s = Math.max(s, 2 * m.artist(part) + (n == null ? 0 : n));
            }
            if (s > 0) { al.add(a); as.put(a, s); }
        }
        al.sort((a, b) -> Double.compare(as.get(b), as.get(a)));
        d.albums.addAll(al.subList(0, Math.min(15, al.size())));
        for (List<Widgets.Item> l : java.util.Arrays.asList(d.picks, d.newArtists, d.fresh)) for (Widgets.Item it : l) shown.merge(YouTubeMusic.songKey(it.track), 1, Integer::sum);
        return d;
    }

    /** "앨범 • IU" → "IU". */
    static String albumArtist(String sub) {
        String[] p = nz(sub).split("•|·");
        for (int i = p.length - 1; i >= 0; i--) if (!p[i].trim().isEmpty() && !p[i].trim().matches("\\d{4}년?")) return p[i].trim();
        return "";
    }

    private static List<Seed> radios(List<Player.Track> from, List<Double> w) {
        List<java.util.concurrent.Future<List<Player.Track>>> fs = new ArrayList<>();
        java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newFixedThreadPool(3);
        try {
            for (Player.Track t : from) fs.add(ex.submit(() -> YouTubeMusic.radioSync(t)));
            List<Seed> out = new ArrayList<>();
            for (int i = 0; i < fs.size(); i++) {
                List<Player.Track> r = null;
                try { r = fs.get(i).get(20, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) {}
                if (r != null && r.size() >= 5) out.add(new Seed(from.get(i), w.get(i), r));
            }
            return out;
        } finally { ex.shutdownNow(); }
    }

    // ------------------------------------------------------------------ storage

    private static File file(Context c) { return new File(c.getFilesDir(), "reco.json"); }

    static JSONArray tracksJson(List<Widgets.Item> l) throws Exception {
        JSONArray a = new JSONArray();
        for (Widgets.Item it : l) {
            Player.Track t = it.track;
            a.put(new JSONObject().put("id", t.id).put("n", t.name).put("a", t.artist).put("al", nz(t.album)).put("alu", nz(t.albumUri))
                    .put("aru", nz(t.artistUri)).put("art", nz(t.art)).put("d", t.durationGuessed ? 0 : t.duration).put("y", t.year));
        }
        return a;
    }

    static void tracksFrom(JSONArray a, List<Widgets.Item> into) {
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || !o.optString("id").startsWith("ytm:")) continue;
            Widgets.Item it = YouTubeMusic.buildItem(o.optString("id").substring(4), o.optString("n"), o.optString("a"), o.optString("al"), o.optString("art"), o.optLong("d"));
            if (!o.optString("alu").isEmpty()) it.track.albumUri = o.optString("alu");
            if (!o.optString("aru").isEmpty()) it.track.artistUri = o.optString("aru");
            it.track.year = o.optInt("y");
            into.add(it);
        }
    }

    private static JSONArray mixesJson(List<Mix> l) throws Exception {
        JSONArray a = new JSONArray();
        for (Mix x : l) a.put(new JSONObject().put("t", nz(x.title)).put("ar", new JSONArray(x.artists)).put("l", tracksJson(x.tracks)));
        return a;
    }

    private static void mixesFrom(JSONArray a, List<Mix> into) {
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            Mix x = new Mix();
            x.title = o.optString("t");
            JSONArray ar = o.optJSONArray("ar");
            for (int j = 0; ar != null && j < ar.length(); j++) x.artists.add(ar.optString(j));
            tracksFrom(o.optJSONArray("l"), x.tracks);
            into.add(x);
        }
    }

    static JSONObject toJson(Daily d) throws Exception {
        JSONArray al = new JSONArray();
        for (Widgets.Item a : d.albums) al.put(new JSONObject().put("id", a.id).put("u", nz(a.uri)).put("t", nz(a.title)).put("s", nz(a.subtitle)).put("i", nz(a.image)).put("ty", a.type));
        return new JSONObject().put("day", d.day).put("seeds", d.seeds).put("mixes", mixesJson(d.mixes)).put("picks", tracksJson(d.picks))
                .put("artists", tracksJson(d.newArtists)).put("fresh", tracksJson(d.fresh)).put("because", mixesJson(d.because)).put("albums", al);
    }

    static Daily fromJson(JSONObject o) {
        Daily d = new Daily();
        d.day = o.optString("day");
        d.seeds = o.optInt("seeds");
        mixesFrom(o.optJSONArray("mixes"), d.mixes);
        tracksFrom(o.optJSONArray("picks"), d.picks);
        tracksFrom(o.optJSONArray("artists"), d.newArtists);
        tracksFrom(o.optJSONArray("fresh"), d.fresh);
        mixesFrom(o.optJSONArray("because"), d.because);
        JSONArray al = o.optJSONArray("albums");
        for (int i = 0; al != null && i < al.length(); i++) {
            JSONObject a = al.optJSONObject(i);
            Widgets.Item it = new Widgets.Item();
            it.id = a.optString("id"); it.uri = a.optString("u"); it.title = a.optString("t"); it.subtitle = a.optString("s"); it.image = a.optString("i"); it.type = a.optString("ty");
            d.albums.add(it);
        }
        return d;
    }

    private static JSONObject readFile(Context c) {
        try { return new JSONObject(new String(java.nio.file.Files.readAllBytes(file(c).toPath()), StandardCharsets.UTF_8)); }
        catch (Exception e) { return null; }
    }

    private static Daily read(Context c) {
        JSONObject o = readFile(c);
        return o == null || o.optJSONObject("daily") == null ? null : fromJson(o.optJSONObject("daily"));
    }

    private static Map<String, Integer> readShown(Context c) {
        Map<String, Integer> m = new LinkedHashMap<>();
        JSONObject o = readFile(c);
        JSONArray s = o == null ? null : o.optJSONArray("shown");
        for (int i = 0; s != null && i + 1 < s.length(); i += 2) m.put(s.optString(i), s.optInt(i + 1));
        return m;
    }

    private static void write(Context c, Daily d, Map<String, Integer> shown) {
        try {
            // the last ~1500 songs offered, oldest dropped first
            JSONArray s = new JSONArray();
            int skip = Math.max(0, shown.size() - 1500);
            for (Map.Entry<String, Integer> e : shown.entrySet()) { if (skip-- > 0) continue; s.put(e.getKey()).put(e.getValue()); }
            java.nio.file.Files.write(file(c).toPath(), new JSONObject().put("daily", toJson(d)).put("shown", s).toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    static void resetForTest() { today = null; testDaily = null; loading = false; waiting.clear(); }
}
