package com.oneuibook.prism;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The personal results of a Recap: listening age, the song that climbed the most, the discovery of the year, the
 * first 24 hours, genre history and rivals. They are worked out once per {@link RecapStats.Report}, so the story and
 * the detailed report always show the same ones. A result without enough behind it stays null, and its card and its
 * line in the report are left out.
 */
final class RecapPersonal {
    private RecapPersonal() {}

    /** The listening age and how it came about. */
    static final class Age {
        int age, refYear, midYear;
        /** The years looked at together, as shown (from == to when only one of them has songs). */
        int from, to;
        long windowMs;
        /** Share of the listening time with a known release year. */
        float known;
    }

    static final class Discovery {
        RecapStats.Rank artist;
        long first;
        /** Month of the first play, 1-12. */
        int month;
        /** The records cover the months before it, so "what was I doing from January to August" is true. */
        boolean lateJoke;
        /** The records begin before the period did, so the first play in them can be called the first one. */
        boolean reaches;
    }

    static final class FirstDay {
        RecapStats.Rank song;
        long first;
        /** Counted plays from the first one until just before 24 hours were over. */
        int plays;
    }

    static final class SeasonTop { RecapStats.Period season; RecapStats.Rank top; }

    /** Each month's time by genre, as shares of the month's time with a known genre. */
    static final class History {
        /** First moment of every month of the period that has begun. */
        final List<Long> months = new ArrayList<>();
        /** The period's biggest genres; what is left over is "other", kept last in {@link #shares}. */
        final List<String> genres = new ArrayList<>();
        /** Per month: a share for every genre of {@link #genres}, then the rest; null: nothing known that month. */
        final List<float[]> shares = new ArrayList<>();
        /** Per month: its real number one of all genres and that one's share (null / 0 without one). */
        final List<String> top = new ArrayList<>();
        final List<Float> topShare = new ArrayList<>();
        String first, last;
        /** The same genre was number one in every month. */
        boolean same;
        float known;
    }

    static final class Rivals {
        RecapStats.Rank a, b;
        /** Time added up month by month; [0] is 0 and [i] stands at the end of month i. */
        long[] sumA, sumB;
        /** How often the lead changed hands. */
        int leadChanges;
    }

    static int yearOf(long t) { Calendar c = Calendar.getInstance(); c.setTimeInMillis(t); return c.get(Calendar.YEAR); }

    static int monthOf(long t) { Calendar c = Calendar.getInstance(); c.setTimeInMillis(t); return c.get(Calendar.MONTH) + 1; }

    static void fill(RecapStats.Report rep, RecapStats.Data d, Map<String, Map<String, Long>> artistMonth) {
        RecapStats.Period p = rep.period;
        long until = Math.min(p.end, d.now);
        rep.age = age(rep.yearMs, p.kind == RecapStats.ALL ? yearOf(d.now) : yearOf(p.end - 1), rep.totalMs);
        rep.climber = climber(rep, d);
        discoveries(rep, d, until, artistMonth);
        if (p.kind == RecapStats.YEAR) {
            for (int s = 1; s <= 4; s++) {
                SeasonTop t = new SeasonTop();
                t.season = RecapStats.season(s == 1 && RecapRules.yearWinterEndsInYear ? p.year - 1 : p.year, s);
                List<RecapStats.Rank> l = RecapStats.topTracks(d, t.season, 1);
                t.top = l.isEmpty() ? null : l.get(0);
                rep.seasonTops.add(t);
            }
        }
        if (p.kind == RecapStats.YEAR || p.kind == RecapStats.SEASON) {
            List<Long> months = months(p, until);
            rep.history = history(rep, months);
            rep.rivals = rivals(rep, months, artistMonth);
        }
    }

    /** The first moment of each month of the period that has begun by {@code until}. */
    static List<Long> months(RecapStats.Period p, long until) {
        List<Long> out = new ArrayList<>();
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(p.start);
        while (c.getTimeInMillis() < p.end && c.getTimeInMillis() < until) { out.add(c.getTimeInMillis()); c.add(Calendar.MONTH, 1); }
        return out;
    }

    /**
     * The three release years in a row with the most time; the listener is taken to have been 18 in the middle one.
     * A draw goes to the window whose middle year has more, then to the later one.
     */
    static Age age(TreeMap<Integer, Long> yearMs, int refYear, long totalMs) {
        long known = 0;
        TreeMap<Integer, Long> use = new TreeMap<>();
        for (Map.Entry<Integer, Long> e : yearMs.entrySet()) {
            if (e.getKey() <= 0 || e.getKey() > refYear || e.getValue() <= 0) continue;
            use.put(e.getKey(), e.getValue());
            known += e.getValue();
        }
        if (use.isEmpty() || known < RecapRules.ageMinMs || (totalMs > 0 && known < totalMs * RecapRules.ageMinKnown)) return null;
        int before = (RecapRules.ageWindow - 1) / 2, after = RecapRules.ageWindow - 1 - before;
        Age best = null; long bestMid = -1;
        for (int mid = use.firstKey(); mid <= use.lastKey(); mid++) {
            long sum = 0;
            for (int y = mid - before; y <= mid + after; y++) sum += use.getOrDefault(y, 0L);
            long at = use.getOrDefault(mid, 0L);
            if (sum <= 0) continue;
            if (best == null || sum > best.windowMs || (sum == best.windowMs && at >= bestMid)) {
                best = new Age();
                best.midYear = mid; best.windowMs = sum;
                bestMid = at;
            }
        }
        if (best == null) return null;
        int with = 0, only = 0;
        for (int y = best.midYear - before; y <= best.midYear + after; y++) if (use.containsKey(y)) { with++; only = y; }
        if (with == 1) best.midYear = best.from = best.to = only;
        else { best.from = best.midYear - before; best.to = Math.min(refYear, best.midYear + after); }
        best.refYear = refYear;
        best.age = RecapRules.ageBase + refYear - best.midYear;
        best.known = totalMs > 0 ? Math.min(1f, known / (float) totalMs) : 1f;
        return best;
    }

    /** The song of this period's first ten that came up the furthest; both periods need exact records. */
    private static RecapStats.Rank climber(RecapStats.Report rep, RecapStats.Data d) {
        if (rep.prev == null || rep.hasEstimate) return null;
        for (RecapStats.Row r : d.rows) if (!r.exact && rep.prev.contains(r.when)) return null;
        RecapStats.Rank best = null; int rise = 0;
        for (int i = 0; i < Math.min(RecapRules.climberTop, rep.topTracks.size()); i++) {
            RecapStats.Rank r = rep.topTracks.get(i);
            if (r.prevRank <= 0) continue;
            int up = r.prevRank - (i + 1);
            if (up >= RecapRules.climberMinRise && up > rise) { best = r; rise = up; }
        }
        return best;
    }

    /** This artist's or song's place in a list, 1-based (0: not in it). */
    static int place(List<RecapStats.Rank> l, RecapStats.Rank r) {
        for (int i = 0; i < l.size(); i++) if (l.get(i).key.equals(r.key)) return i + 1;
        return 0;
    }

    private static void discoveries(RecapStats.Report rep, RecapStats.Data d, long until, Map<String, Map<String, Long>> artistMonth) {
        RecapStats.Period p = rep.period;
        Map<String, RecapStats.Row> artistFirst = new HashMap<>(), songFirst = new HashMap<>();
        Map<String, Integer> day = new HashMap<>();
        Map<String, Long> dayMs = new HashMap<>();
        for (RecapStats.Row r : d.rows) {
            if (r.when >= until) break;
            if (RecapRules.plays(r) == 0) continue;
            for (String a : RecapStats.artistsOf(r.artist)) artistFirst.putIfAbsent(a, r);
            RecapStats.Row f = songFirst.get(r.id);
            if (f == null) songFirst.put(r.id, f = r);
            if (f.exact && r.exact && p.contains(f.when) && r.when - f.when < RecapRules.firstDayMs) {
                day.merge(r.id, 1, Integer::sum);
                dayMs.merge(r.id, r.ms, Long::sum);
            }
        }
        // the artist first heard in this period with the most time in it
        if (p.kind == RecapStats.YEAR) {
            String best = null; long bestMs = 0;
            for (Map.Entry<String, RecapStats.Row> e : artistFirst.entrySet()) {
                RecapStats.Row f = e.getValue();
                if (!f.exact || !p.contains(f.when)) continue;
                long ms = 0;
                for (long v : artistMonth.getOrDefault(e.getKey(), Collections.emptyMap()).values()) ms += v;
                if (ms > bestMs || (ms == bestMs && best != null && e.getKey().compareTo(best) < 0)) { best = e.getKey(); bestMs = ms; }
            }
            if (best != null && bestMs >= RecapRules.discoveryMinMs) {
                Discovery x = new Discovery();
                for (RecapStats.Rank a : rep.topArtists) if (a.key.equals(best)) x.artist = a;
                RecapStats.Row f = artistFirst.get(best);
                if (x.artist == null) {
                    x.artist = new RecapStats.Rank();
                    x.artist.key = x.artist.name = best; x.artist.ms = bestMs; x.artist.art = f.art; x.artist.uri = f.artistUri;
                }
                x.first = f.when;
                x.month = monthOf(f.when);
                x.reaches = rep.logStart <= p.start + RecapRules.discoveryLeadMs;
                x.lateJoke = x.month >= 3 && x.reaches;
                rep.discovery = x;
            }
        }
        // the song played most within 24 hours of its first play, once those 24 hours are over
        String best = null; int most = 0;
        for (Map.Entry<String, Integer> e : day.entrySet()) {
            RecapStats.Row f = songFirst.get(e.getKey());
            if (f.when + RecapRules.firstDayMs > until) continue;
            int n = e.getValue();
            long ms = dayMs.get(e.getKey()), was = best == null ? -1 : dayMs.get(best);
            if (n > most || (n == most && (ms > was || (ms == was && e.getKey().compareTo(best) < 0)))) { best = e.getKey(); most = n; }
        }
        if (best != null && most >= RecapRules.firstDayMinPlays) {
            RecapStats.Row f = songFirst.get(best);
            FirstDay x = new FirstDay();
            RecapStats.Rank r = new RecapStats.Rank();
            r.key = r.id = f.id; r.name = f.name; r.sub = f.artist; r.art = f.art; r.uri = f.uri; r.plays = most; r.ms = dayMs.get(best);
            x.song = r; x.first = f.when; x.plays = most;
            rep.firstDay = x;
        }
    }

    private static History history(RecapStats.Report rep, List<Long> months) {
        if (rep.topGenres.size() < 2 || rep.totalMs <= 0) return null;
        History h = new History();
        h.known = Math.min(1f, rep.genreKnownMs / (float) rep.totalMs);
        if (h.known < RecapRules.historyMinKnown) return null;
        for (int i = 0; i < Math.min(RecapRules.historyGenres, rep.topGenres.size()); i++) h.genres.add(rep.topGenres.get(i).key);
        int have = 0;
        h.same = true;
        for (long m : months) {
            h.months.add(m);
            Map<String, Long> g = rep.genreMonths.get(RecapStats.ym(m));
            long all = 0, most = 0; String top = null;
            if (g != null) for (Map.Entry<String, Long> e : g.entrySet()) {
                all += e.getValue();
                if (e.getValue() > most || (e.getValue() == most && top != null && e.getKey().compareTo(top) < 0)) { most = e.getValue(); top = e.getKey(); }
            }
            if (all <= 0) { h.shares.add(null); h.top.add(null); h.topShare.add(0f); continue; }
            float[] s = new float[h.genres.size() + 1];
            float rest = 1f;
            for (int i = 0; i < h.genres.size(); i++) { s[i] = g.getOrDefault(h.genres.get(i), 0L) / (float) all; rest -= s[i]; }
            s[h.genres.size()] = Math.max(0f, rest);
            h.shares.add(s); h.top.add(top); h.topShare.add(most / (float) all);
            if (h.first == null) h.first = top;
            if (!top.equals(h.first)) h.same = false;
            h.last = top;
            have++;
        }
        return have >= RecapRules.historyMinMonths ? h : null;
    }

    private static Rivals rivals(RecapStats.Report rep, List<Long> months, Map<String, Map<String, Long>> artistMonth) {
        if (rep.topArtists.size() < 2) return null;
        Rivals v = new Rivals();
        v.a = rep.topArtists.get(0); v.b = rep.topArtists.get(1);
        if (v.b.ms <= 0) return null;
        Map<String, Long> ma = artistMonth.getOrDefault(v.a.key, Collections.emptyMap()), mb = artistMonth.getOrDefault(v.b.key, Collections.emptyMap());
        v.sumA = new long[months.size() + 1]; v.sumB = new long[months.size() + 1];
        int lead = 0;
        for (int i = 0; i < months.size(); i++) {
            String k = RecapStats.ym(months.get(i));
            v.sumA[i + 1] = v.sumA[i] + ma.getOrDefault(k, 0L);
            v.sumB[i + 1] = v.sumB[i] + mb.getOrDefault(k, 0L);
            int now = Long.compare(v.sumA[i + 1], v.sumB[i + 1]);
            if (now != 0) { if (lead != 0 && now != lead) v.leadChanges++; lead = now; }
        }
        return v;
    }
}
