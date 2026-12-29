package com.oneuibook.prism;

import android.content.Context;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Everything the Recap shows, computed from the listening log ({@link Listen}) plus the older month-by-month
 * counts ({@link Recap#legacy}). Exact records give the time-of-day, weekday, daily, session, skip and
 * full-listen figures; the older counts only add to totals and rankings and are marked as estimates.
 */
final class RecapStats {
    private RecapStats() {}

    static final int MONTH = 0, SEASON = 1, YEAR = 2, ALL = 3;
    /** Sessions are split by a break longer than this. */
    static final long SESSION_GAP_MS = 30 * 60_000L;
    /** "Played again after a long break": at least this many days without it. */
    static final int REDISCOVER_DAYS = 90;

    /** A stretch of time a Recap covers: [start, end). */
    static final class Period {
        final int kind;
        final long start, end;
        /** year, month (1-12) or season (1 winter .. 4 fall) of the start. */
        final int year, sub;

        Period(int kind, long start, long end, int year, int sub) {
            this.kind = kind; this.start = start; this.end = end; this.year = year; this.sub = sub;
        }

        String key() { return kind + ":" + year + ":" + sub; }

        boolean contains(long t) { return t >= start && t < end; }

        /** The same kind of period just before this one (null for all time). */
        Period previous() {
            Calendar c = cal(start);
            switch (kind) {
                case MONTH: c.add(Calendar.MONTH, -1); return month(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1);
                case SEASON: c.add(Calendar.MONTH, -3); return seasonOf(c.getTimeInMillis());
                case YEAR: return year(year - 1);
                default: return null;
            }
        }

        boolean isCurrent(long now) { return contains(now); }
    }

    static Calendar cal(long t) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        return c;
    }

    private static long at(int y, int m0, int d) {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(y, m0, d, 0, 0, 0);
        return c.getTimeInMillis();
    }

    static Period month(int y, int m) {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(y, m - 1, 1);
        long s = c.getTimeInMillis();
        c.add(Calendar.MONTH, 1);
        return new Period(MONTH, s, c.getTimeInMillis(), y, m);
    }

    /** Seasons: winter Dec-Feb (named after the December's year), spring Mar-May, summer Jun-Aug, fall Sep-Nov. */
    static Period seasonOf(long t) {
        Calendar c = cal(t);
        int m = c.get(Calendar.MONTH) + 1, y = c.get(Calendar.YEAR);
        if (m == 12) return season(y, 1);
        if (m <= 2) return season(y - 1, 1);
        return season(y, m <= 5 ? 2 : m <= 8 ? 3 : 4);
    }

    static Period season(int y, int s) {
        int startMonth0 = s == 1 ? 11 : s == 2 ? 2 : s == 3 ? 5 : 8;
        long st = at(y, startMonth0, 1);
        Calendar c = cal(st);
        c.add(Calendar.MONTH, 3);
        return new Period(SEASON, st, c.getTimeInMillis(), y, s);
    }

    /**
     * The Recap of the moment: spring, summer and fall have one of their own, and from December to the end of February it
     * is the year's. There is no winter Recap beside it.
     */
    static Period mainPeriod(long now) {
        Period p = seasonOf(now);
        return p.sub == 1 ? year(p.year) : p;
    }

    /** A winter of its own, as it was before the year's Recap took its place. */
    static boolean oldWinter(Period p) { return p.kind == SEASON && p.sub == 1; }

    static boolean hasPlays(Data d, Period period) {
        for (int i = d.rows.size() - 1; i >= 0; i--) {
            Row row = d.rows.get(i);
            if (row.when < period.start) break;
            if (period.contains(row.when) && RecapRules.plays(row) > 0) return true;
        }
        return false;
    }

    static Period year(int y) { return new Period(YEAR, at(y, 0, 1), at(y + 1, 0, 1), y, 0); }

    static Period all() { return new Period(ALL, 0, Long.MAX_VALUE, 0, 0); }

    static Period current(int kind, long now) {
        Calendar c = cal(now);
        switch (kind) {
            case MONTH: return month(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1);
            case SEASON: {   // in winter the last season that has a Recap: the fall before it
                Period p = seasonOf(now);
                return p.sub == 1 ? season(p.year, 4) : p;
            }
            case YEAR: return year(c.get(Calendar.YEAR));
            default: return all();
        }
    }

    // ------------------------------------------------------------------ inputs

    /** One song-play row used by every figure: an exact record, or an older monthly count (estimated). */
    static final class Row {
        String id, name, artist, album, art, uri, albumUri, artistUri;
        long when;       // exact: start; older count: middle of its month
        long ms;
        int plays;       // 1 (or 0 when it did not count) for exact records; the stored count for older rows
        boolean exact, counted, completed, skipped, shuffle, repeat;
        String end;
        long dur;
        long len;        // the song's length as far as it is known from any play of it (0: unknown)
    }

    static final class Data {
        final List<Row> rows = new ArrayList<>();   // oldest first
        long since;                                 // exact recording began (0: never)
        long now;
    }

    private static Data cache;
    private static int cacheGen = -1;
    private static long cacheAt;

    /** Every row, cached until a new record arrives (or a minute passes, for the song on now). */
    static Data load(Context c) {
        long now = System.currentTimeMillis();
        synchronized (RecapStats.class) {
            if (cache != null && cacheGen == Listen.generation && now - cacheAt < 60_000L) return cache;
        }
        Data d = new Data();
        d.now = now;
        d.since = Listen.since();
        Map<String, Listen.Song> songs = Listen.songs();
        for (Recap.Entry e : Recap.legacy(c)) {
            if (e.plays <= 0 || e.ym == null || e.ym.length() < 7) continue;
            Row r = new Row();
            r.id = e.id; r.name = e.name; r.artist = e.artist; r.album = e.album; r.art = e.art; r.uri = e.uri;
            try {
                int y = Integer.parseInt(e.ym.substring(0, 4)), m = Integer.parseInt(e.ym.substring(5, 7));
                Period p = month(y, m);
                r.when = Math.min(p.start + (p.end - p.start) / 2, e.lastPlayedAt > 0 ? e.lastPlayedAt : Long.MAX_VALUE);
                if (r.when < p.start) r.when = p.start;
            } catch (Exception ex) { continue; }
            r.ms = e.listenedMs;
            r.plays = e.plays;
            r.counted = true;
            r.dur = r.len = e.durationMs;
            d.rows.add(r);
        }
        for (Listen.Event ev : Listen.events(true)) {
            Listen.Song s = songs.get(ev.id);
            Row r = new Row();
            r.id = ev.id;
            if (s != null) { r.name = s.name; r.artist = s.artist; r.album = s.album; r.art = s.art; r.uri = s.uri; r.albumUri = s.albumUri; r.artistUri = s.artistUri; }
            if (r.name == null || r.name.isEmpty()) continue;
            r.when = ev.start; r.ms = ev.ms; r.exact = true; r.dur = ev.dur;
            r.len = ev.dur > 0 ? ev.dur : s.dur;
            r.counted = ev.counted(); r.plays = r.counted ? 1 : 0;
            r.completed = ev.completed(); r.skipped = ev.skipped();
            r.shuffle = ev.shuffle; r.repeat = !"off".equals(ev.repeat); r.end = ev.end;
            d.rows.add(r);
        }
        d.rows.sort((a, b) -> Long.compare(a.when, b.when));
        synchronized (RecapStats.class) { cache = d; cacheGen = Listen.generation; cacheAt = now; }
        return d;
    }

    static void invalidate() { synchronized (RecapStats.class) { cache = null; } }

    // ------------------------------------------------------------------ results

    static final class Rank {
        String key, name, sub, art, uri, id;
        int plays;
        long ms;
        /** Rank in the previous period (0: it had none). */
        int prevRank;
        /** Heard for the first time ever in this period, with records reaching back before it. */
        boolean fresh;
        /** An artist's time with songs by several artists split between them, so that shares never add up to more than all. */
        long shareMs;
        /** Played again after this many days away; {@link #awayExact}: both plays have an exact time. */
        int daysAway;
        boolean awayExact;
    }

    static final class Session { long start, end, ms; int songs; }

    static final class Milestone { String kind; long value; long when; }

    static final class Report {
        Period period, prev;
        boolean hasEstimate;          // older monthly counts are part of it
        long exactFrom;               // exact records cover the period from here (0: none)
        long totalMs, prevTotalMs;
        int plays, prevPlays, uniqueTracks, artists, albums;
        long dailyAvgMs;
        int days;                     // days the average is over

        final List<Rank> topTracks = new ArrayList<>(), topArtists = new ArrayList<>(), topAlbums = new ArrayList<>();
        final List<Rank> topGenres = new ArrayList<>(), decades = new ArrayList<>(), topCountries = new ArrayList<>();
        Rank mostRepeated; int mostRepeatedRun;

        // patterns (exact records only)
        final long[] hourMs = new long[24];
        final long[] weekdayMs = new long[7];     // 0 = Monday
        final TreeMap<Long, Long> dayMs = new TreeMap<>(); // local midnight -> ms
        final LinkedHashMap<String, Long> monthMs = new LinkedHashMap<>(); // yyyy-MM -> ms (includes estimates)
        int longestStreak; long streakStart;
        Session longestSession;
        long topDay, topDayMs;
        int exactEvents, completedN, skippedN;
        long shuffleMs, repeatMs, exactMs;

        // taste
        final LinkedHashMap<String, List<Rank>> monthlyArtists = new LinkedHashMap<>();
        final LinkedHashMap<String, List<Rank>> monthlyGenres = new LinkedHashMap<>();
        float concentration;          // share of time on the top 10 artists
        float diversity;              // 0..1: evenness of time across artists
        float newMusicShare = -1, knownYearShare;  // songs released in the listening year; share with a known year
        /**
         * Share of the time with a known release year that went to songs out for about half a year or less when heard
         * (-1 unknown). Only the year is known: released that same year, or late the year before when heard early on.
         */
        float recentShare = -1;
        final LinkedHashMap<String, LinkedHashMap<String, Long>> artistTrend = new LinkedHashMap<>(); // artist -> month -> ms

        // discovery
        final List<Rank> newArtists = new ArrayList<>(), newTracks = new ArrayList<>(), rediscovered = new ArrayList<>();
        Rank consistentArtist; int consistentDays;
        float discoveryShare;
        /** Newly discovered exact tracks with a 7-day window in period, and how many were revisited on another day within 7 days. */
        int fastFollowEligible, fastFollowRevisited;

        final List<Milestone> milestones = new ArrayList<>();

        // the personal cards, shared by the story and the detailed report (see RecapPersonal)
        /** The first song played back to back most often, by the Recap's own count ({@link #mostRepeatedRun} is the listener type's). */
        Rank repeated; int repeatedRun;
        /** When the records of this app begin (exact or not; 0: none). */
        long logStart;
        /** The period is still running. */
        boolean ongoing;
        /** The previous period has records at all; without them a missing rank says nothing. */
        boolean prevKnown;
        /** First and last counted play with an exact time. */
        Row firstPlay, lastPlay;
        /** Release year -> time (years after the listening are left out). */
        final TreeMap<Integer, Long> yearMs = new TreeMap<>();
        RecapPersonal.Age age;
        Rank climber;
        RecapPersonal.Discovery discovery;
        RecapPersonal.FirstDay firstDay;
        /** A year's four seasons with their top songs (top null: nothing heard). */
        final List<RecapPersonal.SeasonTop> seasonTops = new ArrayList<>();
        /** Month -> genre -> time, every genre; months in order. */
        final TreeMap<String, Map<String, Long>> genreMonths = new TreeMap<>();
        long genreKnownMs;
        RecapPersonal.History history;
        RecapPersonal.Rivals rivals;
        /** What only the drawn cards show. */
        RecapExtra extra;

        float completionRate() { return exactEvents == 0 ? -1 : completedN / (float) exactEvents; }
        float skipRate() { return exactEvents == 0 ? -1 : skippedN / (float) exactEvents; }
        float shuffleShare() { return exactMs == 0 ? -1 : shuffleMs / (float) exactMs; }
        float repeatShare() { return exactMs == 0 ? -1 : repeatMs / (float) exactMs; }
        /** Change against the previous period as a fraction (+0.25 = 25 % more), or NaN when there is nothing to compare. */
        float deltaMs() { return prevTotalMs <= 0 ? Float.NaN : (totalMs - prevTotalMs) / (float) prevTotalMs; }
        float deltaPlays() { return prevPlays <= 0 ? Float.NaN : (plays - prevPlays) / (float) prevPlays; }
        boolean empty() { return plays == 0 && totalMs == 0; }
        float artistShare(Rank a) { return totalMs == 0 ? 0 : a.ms / (float) totalMs; }
        /** Like {@link #artistShare}, but songs by several artists are split, so that all shares together make at most one. */
        float artistPart(Rank a) { return totalMs == 0 ? 0 : (a.shareMs > 0 ? a.shareMs : a.ms) / (float) totalMs; }
        /** Hour of the day with the most listening, or -1. */
        int peakHour() {
            int k = 0; long all = 0;
            for (int i = 0; i < 24; i++) { all += hourMs[i]; if (hourMs[i] > hourMs[k]) k = i; }
            return all == 0 ? -1 : k;
        }
    }

    /** Song / album / artist details that come from outside the log (release year, genre, country), filled in by stage 4. */
    interface Meta {
        int releaseYear(Row r);           // 0 unknown
        String genre(String artist);      // null unknown
        default String country(String artist) { return null; }
    }

    static Meta meta = new Meta() {
        @Override public int releaseYear(Row r) { return RecapMeta.releaseYear(r.albumUri, r.album, r.artist); }
        @Override public String genre(String artist) { return RecapMeta.genre(artist); }
        @Override public String country(String artist) { return RecapMeta.country(artist); }
    };

    /** Artists credited on a row ("A, B & C" credits all three). */
    static List<String> artistsOf(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        for (String p : s.split("\\s*(?:,|&|·|•| x | X | feat\\. | ft\\. | featuring )\\s*")) {
            String t = p.trim();
            if (!t.isEmpty() && !out.contains(t)) out.add(t);
        }
        if (out.isEmpty() && !s.trim().isEmpty()) out.add(s.trim());
        return out;
    }

    private static String primaryArtist(String s) {
        List<String> a = artistsOf(s);
        return a.isEmpty() ? "" : a.get(0);
    }

    static long dayOf(long t) {
        Calendar c = cal(t);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static String ym(long t) {
        Calendar c = cal(t);
        return String.format(Locale.US, "%04d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1);
    }

    private static final class Acc {
        String name, sub, art, uri, id;
        int plays, daysAway; long ms, shareMs; boolean awayExact;
        Rank rank(String key) {
            Rank r = new Rank();
            r.key = key; r.name = name; r.sub = sub; r.art = art; r.uri = uri; r.id = id; r.plays = plays; r.ms = ms; r.daysAway = daysAway; r.shareMs = shareMs; r.awayExact = awayExact;
            return r;
        }
    }

    /** Adds a row; {@code n}: the plays it is worth in the Recap. */
    private static void add(Map<String, Acc> m, String key, String name, String sub, String art, String uri, String id, Row r, int n) {
        if (key == null || key.isEmpty()) return;
        Acc a = m.get(key);
        if (a == null) { a = new Acc(); a.name = name; a.sub = sub; a.uri = uri; a.id = id; m.put(key, a); }
        if ((a.art == null || a.art.isEmpty()) && r.art != null && !r.art.isEmpty()) a.art = r.art;
        a.plays += n;
        a.ms += r.ms;
    }

    /** Most time first, then most plays, then the key, so that a draw always comes out the same. */
    private static List<Rank> ranked(Map<String, Acc> m, int max) {
        List<Rank> out = new ArrayList<>();
        for (Map.Entry<String, Acc> e : m.entrySet()) out.add(e.getValue().rank(e.getKey()));
        out.sort((a, b) -> a.ms != b.ms ? Long.compare(b.ms, a.ms) : a.plays != b.plays ? Integer.compare(b.plays, a.plays) : a.key.compareTo(b.key));
        return out.size() > max ? new ArrayList<>(out.subList(0, max)) : out;
    }

    /** Tracks rank by plays (then time), like every chart people know. */
    private static List<Rank> rankedByPlays(Map<String, Acc> m, int max) {
        List<Rank> out = new ArrayList<>();
        for (Map.Entry<String, Acc> e : m.entrySet()) if (e.getValue().plays > 0) out.add(e.getValue().rank(e.getKey()));
        out.sort((a, b) -> a.plays != b.plays ? Integer.compare(b.plays, a.plays) : a.ms != b.ms ? Long.compare(b.ms, a.ms) : a.key.compareTo(b.key));
        return out.size() > max ? new ArrayList<>(out.subList(0, max)) : out;
    }

    static String albumKey(Row r) {
        if (r.album == null || r.album.isEmpty()) return null;
        return r.album + "\u0001" + primaryArtist(r.artist);
    }

    /** Computes the whole Recap for {@code p}. */
    static Report compute(Data d, Period p) {
        Report rep = new Report();
        rep.period = p;
        rep.prev = p.previous();
        long nowCap = Math.min(p.end, d.now);

        Map<String, Acc> tracks = new HashMap<>(), artists = new HashMap<>(), albums = new HashMap<>(), genres = new HashMap<>(), decades = new HashMap<>(), countries = new HashMap<>();
        Map<String, Map<String, Long>> countryTrackMs = new HashMap<>();
        Map<String, Row> countryTrackInfo = new HashMap<>();
        // first time ever heard (for "new" figures) and last time heard before each row (for "played again")
        Map<String, Long> firstTrack = new HashMap<>(), firstArtist = new HashMap<>(), lastTrack = new HashMap<>();
        Set<String> newTrackIds = new HashSet<>();
        Map<String, Long> fastFollowFirst = new HashMap<>();
        Set<String> fastFollowDone = new HashSet<>();
        final long fastFollowWindowMs = 7L * 86_400_000L;
        Map<String, Acc> rediscovered = new HashMap<>();
        Map<String, Set<Long>> artistDays = new HashMap<>();
        Map<String, Map<String, Long>> artistMonth = new HashMap<>();
        Map<String, Map<String, Long>> monthArtist = new TreeMap<>(), monthGenre = new TreeMap<>();
        long newMs = 0, knownYearMs = 0, sameYearMs = 0, recentMs = 0;
        String lastId = null; int run = 0;
        // the Recap's own count of plays (RecapRules) next to the app's: listener types keep the app's judgement, so
        // that IDs already collected stay what they are
        Map<String, Long> firstTrackR = new HashMap<>();
        Set<String> newTrackR = new HashSet<>(), lastRough = new HashSet<>();
        String lastIdR = null; int runR = 0;
        rep.logStart = d.rows.isEmpty() ? 0 : d.rows.get(0).when;
        rep.ongoing = p.kind != ALL && d.now < p.end;
        List<Row> exactIn = new ArrayList<>();

        for (Row r : d.rows) {
            boolean in = p.contains(r.when);
            final int n = RecapRules.plays(r);
            if (rep.prev != null && rep.prev.contains(r.when)) { rep.prevTotalMs += r.ms; rep.prevPlays += n; }
            boolean firstOfTrack = !firstTrack.containsKey(r.id) && r.plays > 0;
            if (firstOfTrack) firstTrack.put(r.id, r.when);
            boolean firstR = n > 0 && firstTrackR.putIfAbsent(r.id, r.when) == null;
            Long before = lastTrack.get(r.id);
            boolean beforeExact = !lastRough.contains(r.id);
            if (n > 0) { lastTrack.put(r.id, r.when); if (r.exact) lastRough.remove(r.id); else lastRough.add(r.id); }
            List<String> credited = artistsOf(r.artist);
            if (n > 0) for (String a : credited) firstArtist.putIfAbsent(a, r.when);
            if (!in) continue;

            if (!r.exact) rep.hasEstimate = true;
            else if (rep.exactFrom == 0) rep.exactFrom = r.when;
            rep.totalMs += r.ms;
            rep.plays += n;
            String month = ym(r.when);
            rep.monthMs.merge(month, r.ms, Long::sum);

            if (n > 0 || r.ms > 0) {
                add(tracks, r.id, r.name, r.artist, r.art, r.uri, r.id, r, n);
                for (String a : credited) {
                    add(artists, a, a, null, r.art, r.artistUri, null, r, n);
                    artists.get(a).shareMs += r.ms / credited.size();
                    artistMonth.computeIfAbsent(a, k -> new TreeMap<>()).merge(month, r.ms, Long::sum);
                    monthArtist.computeIfAbsent(month, k -> new HashMap<>()).merge(a, r.ms, Long::sum);
                    if (r.exact && n > 0) artistDays.computeIfAbsent(a, k -> new HashSet<>()).add(dayOf(r.when));
                }
                String ak = albumKey(r);
                if (ak != null) add(albums, ak, r.album, primaryArtist(r.artist), r.art, r.albumUri, null, r, n);
                String pa = primaryArtist(r.artist);
                String g = meta.genre(pa);
                if (g != null) {
                    add(genres, g, g, null, null, null, null, r, n);
                    rep.genreKnownMs += r.ms;
                    monthGenre.computeIfAbsent(month, k -> new HashMap<>()).merge(g, r.ms, Long::sum);
                }
                String cc = RecapWorld.resolveCountry(r.artist, r.name, meta.country(pa), g);
                if (cc != null) {
                    RecapWorld.CountryMeta cm = RecapWorld.metaOf(cc);
                    if (cm != null) {
                        add(countries, cm.code, cm.koName, r.name, r.art, null, null, r, n);
                        if (r.id != null && !r.id.isEmpty()) {
                            countryTrackMs.computeIfAbsent(cm.code, k -> new HashMap<>()).merge(r.id, Math.max(1L, r.ms), Long::sum);
                            countryTrackInfo.putIfAbsent(r.id, r);
                        }
                    }
                }
                int yr = meta.releaseYear(r);
                if (yr > 0) {
                    String dec = (yr / 10 * 10) + "s";
                    add(decades, dec, dec, null, r.art, null, null, r, n);
                    knownYearMs += r.ms;
                    // only a year is known: "new" means released in the year it was heard
                    Calendar hc = cal(r.when);
                    int hy = hc.get(Calendar.YEAR), hm = hc.get(Calendar.MONTH) + 1;
                    if (yr <= hy) rep.yearMs.merge(yr, r.ms, Long::sum);
                    if (yr == hy) sameYearMs += r.ms;
                    if (yr == hy || (yr == hy - 1 && hm <= 5)) recentMs += r.ms;
                }
            }
            // new to you: heard for the first time ever inside this period
            if (firstOfTrack) newTrackIds.add(r.id);
            if (newTrackIds.contains(r.id)) newMs += r.ms;
            if (firstR) newTrackR.add(r.id);
            if (before != null && n > 0 && r.when - before >= REDISCOVER_DAYS * 86_400_000L) {
                Acc acc = rediscovered.get(r.id);
                if (acc == null) { acc = new Acc(); acc.name = r.name; acc.sub = r.artist; acc.art = r.art; acc.uri = r.uri; acc.id = r.id; rediscovered.put(r.id, acc); }
                int away = (int) ((r.when - before) / 86_400_000L);
                if (away > acc.daysAway) { acc.daysAway = away; acc.awayExact = r.exact && beforeExact; }
            }
            if (r.exact) {
                exactIn.add(r);
                if (n > 0) {
                    if (rep.firstPlay == null) rep.firstPlay = r;
                    rep.lastPlay = r;
                    if (r.id.equals(lastIdR)) runR++; else { lastIdR = r.id; runR = 1; }
                    if (runR > rep.repeatedRun) { rep.repeatedRun = runR; rep.repeated = tracks.get(r.id).rank(r.id); }
                }
                // back-to-back plays of one song
                if (r.counted) {
                    if (firstOfTrack && nowCap - r.when > fastFollowWindowMs) {
                        fastFollowFirst.put(r.id, r.when);
                    } else if (!firstOfTrack && !fastFollowDone.contains(r.id)) {
                        Long f0 = fastFollowFirst.get(r.id);
                        if (f0 != null && r.when > f0 && r.when - f0 <= fastFollowWindowMs && dayOf(r.when) != dayOf(f0)) {
                            fastFollowDone.add(r.id);
                        }
                    }
                    if (r.id.equals(lastId)) run++; else { lastId = r.id; run = 1; }
                    if (run > rep.mostRepeatedRun) { rep.mostRepeatedRun = run; rep.mostRepeated = tracks.get(r.id).rank(r.id); }
                }
            }
        }
        rep.fastFollowEligible = fastFollowFirst.size();
        rep.fastFollowRevisited = fastFollowDone.size();

        for (Map.Entry<String, Acc> ce : countries.entrySet()) {
            Map<String, Long> tm = countryTrackMs.get(ce.getKey());
            if (tm == null || tm.isEmpty()) continue;
            String bestId = null; long bestMs = -1;
            for (Map.Entry<String, Long> te : tm.entrySet()) {
                if (te.getValue() > bestMs) { bestMs = te.getValue(); bestId = te.getKey(); }
            }
            Row bestRow = bestId != null ? countryTrackInfo.get(bestId) : null;
            if (bestRow != null) {
                ce.getValue().sub = bestRow.name;
                if (bestRow.art != null && !bestRow.art.isEmpty()) ce.getValue().art = bestRow.art;
            }
        }

        rep.topTracks.addAll(rankedByPlays(tracks, 100));
        rep.topArtists.addAll(ranked(artists, 50));
        rep.topAlbums.addAll(ranked(albums, 50));
        rep.topGenres.addAll(ranked(genres, 20));
        rep.decades.addAll(ranked(decades, 20));
        rep.topCountries.addAll(ranked(countries, 12));
        rep.uniqueTracks = 0;
        for (Acc a : tracks.values()) if (a.plays > 0) rep.uniqueTracks++;
        for (Acc a : artists.values()) if (a.plays > 0) rep.artists++;
        for (Acc a : albums.values()) if (a.plays > 0) rep.albums++;

        // daily average over the days of the period so far (all time: since the first row)
        long from = p.kind == ALL ? (d.rows.isEmpty() ? nowCap : dayOf(d.rows.get(0).when)) : p.start;
        rep.days = (int) Math.max(1, Math.ceil((nowCap - from) / 86_400_000.0));
        rep.dailyAvgMs = rep.totalMs / rep.days;

        // previous period ranks for the up / down arrows, from the whole of it (not only what its lists show)
        if (rep.prev != null) {
            PrevRanks pr = prevRanks(d, rep.prev);
            rep.prevKnown = rep.prevTotalMs > 0;
            boolean older = rep.logStart < p.start;
            for (Rank r : rep.topTracks) { r.prevRank = pr.tracks.getOrDefault(r.key, 0); r.fresh = older && newTrackR.contains(r.key); }
            for (Rank r : rep.topArtists) {
                r.prevRank = pr.artists.getOrDefault(r.key, 0);
                Long f = firstArtist.get(r.key);
                r.fresh = older && f != null && p.contains(f);
            }
            for (Rank r : rep.topAlbums) r.prevRank = pr.albums.getOrDefault(r.key, 0);
            for (Rank r : rep.topGenres) r.prevRank = pr.genres.getOrDefault(r.key, 0);
        }

        patterns(rep, exactIn);

        // taste
        long top10 = 0;
        for (int i = 0; i < Math.min(10, rep.topArtists.size()); i++) top10 += rep.topArtists.get(i).ms;
        rep.concentration = rep.totalMs == 0 ? 0 : Math.min(1f, top10 / (float) rep.totalMs);
        rep.diversity = evenness(artists.values());
        if (knownYearMs > 0) { rep.newMusicShare = sameYearMs / (float) knownYearMs; rep.recentShare = recentMs / (float) knownYearMs; }
        rep.knownYearShare = rep.totalMs == 0 ? 0 : knownYearMs / (float) rep.totalMs;
        for (Map.Entry<String, Map<String, Long>> e : monthArtist.entrySet()) rep.monthlyArtists.put(e.getKey(), top(e.getValue(), 5));
        for (Map.Entry<String, Map<String, Long>> e : monthGenre.entrySet()) rep.monthlyGenres.put(e.getKey(), top(e.getValue(), 5));
        for (int i = 0; i < Math.min(5, rep.topArtists.size()); i++) {
            String a = rep.topArtists.get(i).key;
            rep.artistTrend.put(a, new LinkedHashMap<>(artistMonth.getOrDefault(a, Collections.emptyMap())));
        }

        // discovery
        for (Rank r : rankedByPlays(tracks, Integer.MAX_VALUE)) {
            if (newTrackR.contains(r.key)) rep.newTracks.add(r);
            if (rep.newTracks.size() >= 50) break;
        }
        for (Rank a : rep.topArtists) {
            Long f = firstArtist.get(a.key);
            if (f != null && p.contains(f)) rep.newArtists.add(a);
        }
        for (Map.Entry<String, Acc> e : rediscovered.entrySet()) {
            Acc t = tracks.get(e.getKey());
            Rank r = e.getValue().rank(e.getKey());
            if (t != null) { r.plays = t.plays; r.ms = t.ms; }
            rep.rediscovered.add(r);
        }
        rep.rediscovered.sort((a, b) -> Integer.compare(b.daysAway, a.daysAway)); // longest away first
        for (Map.Entry<String, Set<Long>> e : artistDays.entrySet()) {
            if (e.getValue().size() > rep.consistentDays) {
                rep.consistentDays = e.getValue().size();
                Acc a = artists.get(e.getKey());
                if (a != null) rep.consistentArtist = a.rank(e.getKey());
            }
        }
        rep.discoveryShare = rep.totalMs == 0 ? 0 : newMs / (float) rep.totalMs;

        milestones(rep, d, p);
        rep.genreMonths.putAll(monthGenre);
        RecapPersonal.fill(rep, d, artistMonth);
        rep.extra = RecapExtra.of(rep, d);
        return rep;
    }

    private static final class PrevRanks {
        final Map<String, Integer> tracks = new HashMap<>(), artists = new HashMap<>(), albums = new HashMap<>(), genres = new HashMap<>();
    }

    /** Everything's place in {@code prev}, by the same rules as this period's lists. */
    private static PrevRanks prevRanks(Data d, Period prev) {
        Map<String, Acc> t = new HashMap<>(), a = new HashMap<>(), al = new HashMap<>(), g = new HashMap<>();
        for (Row r : d.rows) {
            if (!prev.contains(r.when)) continue;
            int n = RecapRules.plays(r);
            if (n == 0 && r.ms <= 0) continue;
            add(t, r.id, r.name, r.artist, r.art, r.uri, r.id, r, n);
            for (String x : artistsOf(r.artist)) add(a, x, x, null, r.art, r.artistUri, null, r, n);
            String ak = albumKey(r), pa = primaryArtist(r.artist), gn = meta.genre(pa);
            if (ak != null) add(al, ak, r.album, pa, r.art, r.albumUri, null, r, n);
            if (gn != null) add(g, gn, gn, null, null, null, null, r, n);
        }
        PrevRanks out = new PrevRanks();
        number(rankedByPlays(t, Integer.MAX_VALUE), out.tracks);
        number(ranked(a, Integer.MAX_VALUE), out.artists);
        number(ranked(al, Integer.MAX_VALUE), out.albums);
        number(ranked(g, Integer.MAX_VALUE), out.genres);
        return out;
    }

    private static void number(List<Rank> l, Map<String, Integer> out) { for (int i = 0; i < l.size(); i++) out.put(l.get(i).key, i + 1); }

    /** The most played songs of {@code p}, exactly as that period's own report ranks them. */
    static List<Rank> topTracks(Data d, Period p, int max) {
        Map<String, Acc> m = new HashMap<>();
        for (Row r : d.rows) {
            if (!p.contains(r.when)) continue;
            int n = RecapRules.plays(r);
            if (n > 0 || r.ms > 0) add(m, r.id, r.name, r.artist, r.art, r.uri, r.id, r, n);
        }
        return rankedByPlays(m, max);
    }

    private static List<Rank> top(Map<String, Long> m, int n) {
        List<Rank> out = new ArrayList<>();
        for (Map.Entry<String, Long> e : m.entrySet()) {
            Rank r = new Rank(); r.key = e.getKey(); r.name = e.getKey(); r.ms = e.getValue(); out.add(r);
        }
        out.sort((a, b) -> Long.compare(b.ms, a.ms));
        return out.size() > n ? new ArrayList<>(out.subList(0, n)) : out;
    }

    /** Normalised Shannon entropy of listening time across artists: 1 = spread evenly, 0 = one artist. */
    static float evenness(java.util.Collection<Acc> accs) {
        long total = 0; int n = 0;
        for (Acc a : accs) if (a.ms > 0) { total += a.ms; n++; }
        if (n < 2 || total == 0) return 0;
        double h = 0;
        for (Acc a : accs) if (a.ms > 0) { double q = a.ms / (double) total; h -= q * Math.log(q); }
        return (float) (h / Math.log(n));
    }

    private static void patterns(Report rep, List<Row> rows) {
        Session cur = null;
        Set<Long> days = new HashSet<>();
        for (Row r : rows) {
            rep.exactEvents++;
            if (r.completed) rep.completedN++;
            if (r.skipped) rep.skippedN++;
            if (r.ms <= 0) continue;
            rep.exactMs += r.ms;
            if (r.shuffle) rep.shuffleMs += r.ms;
            if (r.repeat) rep.repeatMs += r.ms;
            // spread the heard time over the hours it actually covered
            long t = r.when, left = r.ms;
            while (left > 0) {
                Calendar c = cal(t);
                long hourEnd = t + (60 - c.get(Calendar.MINUTE)) * 60_000L - c.get(Calendar.SECOND) * 1000L;
                long part = Math.min(left, Math.max(1000, hourEnd - t));
                rep.hourMs[c.get(Calendar.HOUR_OF_DAY)] += part;
                int wd = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7;
                rep.weekdayMs[wd] += part;
                rep.dayMs.merge(dayOf(t), part, Long::sum);
                t += part; left -= part;
            }
            if (RecapRules.plays(r) > 0) days.add(dayOf(r.when));
            long end = r.when + Math.max(r.ms, 1000);
            if (cur == null || r.when - cur.end > SESSION_GAP_MS) {
                cur = new Session();
                cur.start = r.when;
                cur.end = end;
            }
            cur.end = Math.max(cur.end, end);
            cur.ms += r.ms;
            cur.songs++;
            if (rep.longestSession == null || cur.ms > rep.longestSession.ms) rep.longestSession = cur;
        }
        for (Map.Entry<Long, Long> e : rep.dayMs.entrySet()) if (e.getValue() > rep.topDayMs) { rep.topDayMs = e.getValue(); rep.topDay = e.getKey(); }
        // longest run of days in a row with at least one play
        List<Long> sorted = new ArrayList<>(days);
        Collections.sort(sorted);
        int streak = 0; long start = 0, prevDay = Long.MIN_VALUE;
        for (long day : sorted) {
            Calendar c = cal(prevDay == Long.MIN_VALUE ? day : prevDay);
            c.add(Calendar.DAY_OF_MONTH, 1);
            if (prevDay != Long.MIN_VALUE && dayOf(c.getTimeInMillis()) == day) streak++;
            else { streak = 1; start = day; }
            if (streak > rep.longestStreak) { rep.longestStreak = streak; rep.streakStart = start; }
            prevDay = day;
        }
    }

    static final long[] PLAY_MARKS = {100, 500, 1000, 2500, 5000, 10000, 25000, 50000};
    static final long[] HOUR_MARKS = {10, 50, 100, 250, 500, 1000, 2500, 5000};
    static final long[] ARTIST_MARKS = {10, 50, 100, 250, 500, 1000};

    /** Lifetime milestones reached inside {@code p} (all of them for all time). */
    private static void milestones(Report rep, Data d, Period p) {
        long plays = 0, ms = 0;
        Set<String> artists = new HashSet<>();
        int pi = 0, hi = 0, ai = 0;
        for (Row r : d.rows) {
            int n = RecapRules.plays(r);
            plays += n;
            ms += r.ms;
            if (n > 0) artists.addAll(artistsOf(r.artist));
            while (pi < PLAY_MARKS.length && plays >= PLAY_MARKS[pi]) { mark(rep, p, "plays", PLAY_MARKS[pi], r.when); pi++; }
            while (hi < HOUR_MARKS.length && ms >= HOUR_MARKS[hi] * 3_600_000L) { mark(rep, p, "hours", HOUR_MARKS[hi], r.when); hi++; }
            while (ai < ARTIST_MARKS.length && artists.size() >= ARTIST_MARKS[ai]) { mark(rep, p, "artists", ARTIST_MARKS[ai], r.when); ai++; }
        }
    }

    private static void mark(Report rep, Period p, String kind, long v, long when) {
        if (!p.contains(when)) return;
        Milestone m = new Milestone();
        m.kind = kind; m.value = v; m.when = when;
        rep.milestones.add(m);
    }

    /** Every period that has listening in it, newest first: months, the three seasons with a Recap, and years (for the archive). */
    static List<Period> periodsWithListening(Data d, int kind) {
        LinkedHashMap<String, Period> seen = new LinkedHashMap<>();
        for (int i = d.rows.size() - 1; i >= 0; i--) {
            Row r = d.rows.get(i);
            if (r.plays <= 0) continue;
            Period p;
            Calendar c = cal(r.when);
            if (kind == MONTH) p = month(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1);
            else if (kind == SEASON) { p = seasonOf(r.when); if (p.sub == 1) continue; }
            else p = year(c.get(Calendar.YEAR));
            seen.putIfAbsent(p.key(), p);
        }
        List<Period> out = new ArrayList<>(seen.values());
        out.sort((a, b) -> Long.compare(b.start, a.start));
        return out;
    }
}
