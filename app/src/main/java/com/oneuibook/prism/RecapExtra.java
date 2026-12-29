package com.oneuibook.prism;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the drawn cards need beyond the report's own lists: where the music came from and when each country was first
 * reached, the earlier times the song that came back was on, the song that is always skipped, the one heard a single
 * time, and the busiest day's songs. Only records with an exact time are used, because every one of these shows a date.
 */
final class RecapExtra {
    static final class Country { String code; long first, ms; int plays; }

    /** Most time first. */
    final List<Country> countries = new ArrayList<>();
    /** The song that came back after the longest time: its last play before, its first play after, and the runs of days it was on before that. */
    RecapStats.Rank again;
    long againOut, againBack;
    final List<long[]> againRuns = new ArrayList<>();
    /** Skipped every time it came on. */
    RecapStats.Rank skipped;
    int skips;
    /** Heard once in the whole record. */
    RecapStats.Row once;
    RecapStats.Rank dayTop;
    RecapStats.Row dayLast;
    /** The report covers the period up to here. */
    long until;

    private static final long DAY = 86_400_000L;

    static RecapExtra of(RecapStats.Report rep, RecapStats.Data d) {
        RecapExtra x = new RecapExtra();
        RecapStats.Period p = rep.period;
        x.until = Math.min(p.end, d.now);
        Map<String, Country> lands = new HashMap<>();
        Map<String, int[]> skips = new HashMap<>();      // id -> {times on, times skipped}
        Map<String, Integer> ever = new HashMap<>();     // id -> records of any kind
        Map<String, RecapStats.Row> info = new HashMap<>();
        Map<String, RecapStats.Rank> day = new HashMap<>();
        for (RecapStats.Row r : d.rows) {
            ever.merge(r.id, r.exact ? 1 : Math.max(2, r.plays), Integer::sum);
            if (!p.contains(r.when) || !r.exact) continue;
            info.putIfAbsent(r.id, r);
            int n = RecapRules.plays(r);
            int[] s = skips.computeIfAbsent(r.id, k -> new int[2]);
            s[0]++;
            if (r.skipped && n == 0) s[1]++;
            if (n > 0) {
                List<String> by = RecapStats.artistsOf(r.artist);
                String pa = by.isEmpty() ? "" : by.get(0);
                RecapWorld.CountryMeta m = RecapWorld.metaOf(RecapWorld.resolveCountry(r.artist, r.name, RecapStats.meta.country(pa), RecapStats.meta.genre(pa)));
                if (m != null) {
                    Country c = lands.get(m.code);
                    if (c == null) { c = new Country(); c.code = m.code; c.first = r.when; lands.put(m.code, c); }
                    c.plays += n;
                    c.ms += r.ms;
                }
                if (r.when >= rep.topDay && RecapStats.dayOf(r.when) == rep.topDay) {
                    RecapStats.Rank t = day.get(r.id);
                    if (t == null) { t = new RecapStats.Rank(); t.key = t.id = r.id; t.name = r.name; t.sub = r.artist; t.art = r.art; day.put(r.id, t); }
                    t.plays += n;
                    t.ms += r.ms;
                    x.dayLast = r;
                }
            }
        }
        x.countries.addAll(lands.values());
        x.countries.sort((a, b) -> a.ms != b.ms ? Long.compare(b.ms, a.ms) : a.code.compareTo(b.code));
        for (RecapStats.Rank t : day.values())
            if (x.dayTop == null || t.plays > x.dayTop.plays || (t.plays == x.dayTop.plays && (t.ms > x.dayTop.ms || (t.ms == x.dayTop.ms && t.key.compareTo(x.dayTop.key) < 0)))) x.dayTop = t;
        for (Map.Entry<String, int[]> e : skips.entrySet()) {
            int[] s = e.getValue();
            if (s[1] < RecapRules.skippedMin || s[0] != s[1] || s[1] < x.skips) continue;
            if (s[1] == x.skips && x.skipped != null && e.getKey().compareTo(x.skipped.key) > 0) continue;
            RecapStats.Row r = info.get(e.getKey());
            x.skipped = new RecapStats.Rank();
            x.skipped.key = x.skipped.id = r.id; x.skipped.name = r.name; x.skipped.sub = r.artist;
            x.skips = s[1];
        }
        // the single play: far enough back to say "never again", and the one at the oddest hour
        long best = -1;
        for (RecapStats.Row r : info.values()) {
            if (ever.get(r.id) != 1 || RecapRules.plays(r) == 0 || x.until - r.when < RecapRules.onceLeadMs) continue;
            int h = RecapStats.cal(r.when).get(java.util.Calendar.HOUR_OF_DAY);
            long odd = 24 - Math.min(Math.abs(h - 4), 24 - Math.abs(h - 4));   // four in the morning is the oddest
            if (odd > best || (odd == best && (r.when < x.once.when || (r.when == x.once.when && r.id.compareTo(x.once.id) < 0)))) { best = odd; x.once = r; }
        }
        for (RecapStats.Rank t : rep.rediscovered) if (t.awayExact && (x.again == null || t.daysAway > x.again.daysAway)) x.again = t;
        if (x.again != null) x.comeback(d, p);
        return x;
    }

    /** Finds the gap itself again, and the days the song was on before it. */
    private void comeback(RecapStats.Data d, RecapStats.Period p) {
        List<Long> on = new ArrayList<>();
        long last = 0;
        for (RecapStats.Row r : d.rows) {
            if (!again.key.equals(r.id) || RecapRules.plays(r) == 0) continue;
            if (againBack == 0 && last > 0 && p.contains(r.when) && (int) ((r.when - last) / DAY) == again.daysAway) { againOut = last; againBack = r.when; }
            if (againBack == 0 && r.exact) on.add(RecapStats.dayOf(r.when));
            last = r.when;
        }
        if (againBack == 0) { again = null; return; }
        long out = RecapStats.dayOf(againOut);
        for (long at : on) {
            if (at >= out) break;
            long[] run = againRuns.isEmpty() ? null : againRuns.get(againRuns.size() - 1);
            if (run != null && at - run[1] <= DAY + DAY / 6) run[1] = at; else againRuns.add(new long[]{at, at});
        }
        while (againRuns.size() > 2) againRuns.remove(0);
    }

    /** The two hours after the busiest one, most time first. */
    static List<Integer> nextHours(RecapStats.Report r) {
        List<Integer> h = new ArrayList<>();
        for (int i = 0; i < 24; i++) if (r.hourMs[i] > 0) h.add(i);
        h.sort((a, b) -> r.hourMs[a] != r.hourMs[b] ? Long.compare(r.hourMs[b], r.hourMs[a]) : a - b);
        return h.size() < 2 ? Collections.emptyList() : new ArrayList<>(h.subList(1, Math.min(3, h.size())));
    }

    /** The cards this report has enough evidence for. */
    static Set<String> cards(RecapStats.Report r, boolean altar) {
        RecapExtra x = r.extra;
        Set<String> s = new HashSet<>(Arrays.asList("open", "id"));
        int seasons = 0;
        for (RecapPersonal.SeasonTop t : r.seasonTops) if (t.top != null) seasons++;
        if (seasons >= 2) s.add("seasons");
        if (r.firstPlay != null && r.lastPlay != null && r.firstPlay != r.lastPlay) s.add("fl");
        if (r.repeated != null && r.repeatedRun >= RecapRules.repeatMin) s.add("repeat");
        if (r.peakHour() >= 0 && r.exactMs >= RecapRules.fillMinMs) s.add("hour");
        if (r.dayMs.size() >= 2 && r.topDayMs >= RecapRules.minHeardMs) s.add("day");
        if (r.longestStreak >= RecapRules.fillStreakDays) s.add("streak");
        if (r.age != null) s.add("age");
        if (x.again != null) s.add("again");
        if (x.countries.size() >= RecapRules.countriesMin) s.add("world");
        if (!r.topArtists.isEmpty() && r.topArtists.get(0).ms >= RecapRules.minHeardMs) s.add("artist");
        if (!r.topAlbums.isEmpty() && r.topAlbums.get(0).ms >= RecapRules.minHeardMs) s.add("album");
        if (r.climber != null) s.add("climb");
        if (!r.topTracks.isEmpty()) s.add("song");
        if (r.history != null) s.add("bands");
        if (r.discovery != null && r.discovery.reaches) { s.add("found"); if (r.discovery.lateJoke) s.add("late"); }
        if (r.firstDay != null) s.add("firstday");
        if (r.rivals != null) s.add("rivals");
        if (r.topTracks.size() >= 4) s.add("quiz");
        if (x.skipped != null) s.add("rewind");
        if (x.once != null) s.add("encore");
        if (altar && s.contains("artist")) s.add("altar");
        return s;
    }
}
