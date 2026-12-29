package com.oneuibook.prism;

import static org.junit.Assert.*;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** The Recap's rules: what counts, where periods begin and end, and the personal results. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class RecapRulesTest {
    static final long MIN = 60_000L, HOUR = 60 * MIN, DAY = 24 * HOUR;
    private RecapStats.Meta real;
    private final Map<String, Integer> years = new HashMap<>();
    private final Map<String, String> genres = new HashMap<>();

    @Before public void meta() {
        real = RecapStats.meta;
        RecapStats.meta = new RecapStats.Meta() {
            @Override public int releaseYear(RecapStats.Row r) { return years.getOrDefault(r.id, 0); }
            @Override public String genre(String a) { return genres.get(a); }
        };
    }

    @After public void restore() { RecapStats.meta = real; }

    static long at(int y, int m, int d, int h, int min) {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(y, m - 1, d, h, min);
        return c.getTimeInMillis();
    }

    static RecapStats.Row row(String id, String artist, long when, long len, long heard) {
        RecapStats.Row r = new RecapStats.Row();
        r.id = id; r.name = id; r.artist = artist; r.when = when; r.ms = heard; r.dur = r.len = len;
        r.exact = true;
        r.counted = heard >= 30_000L || (len > 0 && heard * 2 >= len);
        r.plays = r.counted ? 1 : 0;
        return r;
    }

    static RecapStats.Row play(String id, String artist, long when) { return row(id, artist, when, 200_000L, 190_000L); }

    static RecapStats.Data data(long now, RecapStats.Row... rows) {
        RecapStats.Data d = new RecapStats.Data();
        d.now = now;
        for (RecapStats.Row r : rows) d.rows.add(r);
        d.rows.sort((a, b) -> Long.compare(a.when, b.when));
        return d;
    }

    @Test public void aPlayNeedsASongOverAMinuteAndAMinuteHeard() {
        assertEquals(0, RecapRules.plays(row("a", "x", 0, 60_000L, 60_000L)));
        assertEquals(0, RecapRules.plays(row("a", "x", 0, 61_000L, 59_900L)));
        assertEquals(1, RecapRules.plays(row("a", "x", 0, 61_000L, 60_000L)));
        assertEquals("unknown length", 0, RecapRules.plays(row("a", "x", 0, 0, 180_000L)));
        long t = at(2026, 1, 10, 12, 0);
        // two short plays are not one long one, and the time stays whatever the count says
        RecapStats.Report r = RecapStats.compute(data(at(2026, 2, 1, 0, 0), row("a", "x", t, 200_000L, 40_000L), row("a", "x", t + HOUR, 200_000L, 40_000L),
                row("b", "y", t + 2 * HOUR, 0, 180_000L)), RecapStats.month(2026, 1));
        assertEquals(0, r.plays);
        assertEquals(260_000L, r.totalMs);
        assertTrue(r.topTracks.isEmpty());
        // the app's own judgement of a play is untouched
        Listen.Event e = new Listen.Event();
        e.ms = 40_000L; e.dur = 200_000L;
        assertTrue(e.counted());
    }

    @Test public void periodsBeginAndEndOnTheLocalCalendar() {
        assertEquals("1:2023:1", RecapStats.seasonOf(at(2023, 12, 1, 0, 0)).key());
        assertEquals("1:2023:4", RecapStats.seasonOf(at(2023, 12, 1, 0, 0) - 1).key());
        assertEquals("1:2023:1", RecapStats.seasonOf(at(2024, 2, 29, 23, 59)).key());
        assertEquals("1:2024:2", RecapStats.seasonOf(at(2024, 3, 1, 0, 0)).key());
        assertFalse(RecapStats.year(2026).contains(at(2026, 1, 1, 0, 0) - 1));
        assertTrue(RecapStats.year(2026).contains(at(2026, 1, 1, 0, 0)));
        assertFalse(RecapStats.year(2026).contains(at(2027, 1, 1, 0, 0)));
    }

    @Test public void listeningAge() {
        TreeMap<Integer, Long> y = new TreeMap<>();
        y.put(2016, 4 * HOUR); y.put(2017, 3 * HOUR); y.put(2018, 4 * HOUR); y.put(2025, 9 * HOUR); y.put(2030, 90 * HOUR); y.put(0, 90 * HOUR);
        RecapPersonal.Age a = RecapPersonal.age(y, 2026, 0);
        assertEquals(27, a.age);
        assertEquals(2016, a.from); assertEquals(2018, a.to);
        assertNull("no release years, no age", RecapPersonal.age(new TreeMap<>(), 2026, 10 * HOUR));
        // a draw: the window whose middle year has more, then the later one
        TreeMap<Integer, Long> t = new TreeMap<>();
        t.put(2000, HOUR); t.put(2001, 2 * HOUR); t.put(2002, HOUR);
        t.put(2010, HOUR + 30 * MIN); t.put(2011, HOUR); t.put(2012, HOUR + 30 * MIN);
        assertEquals(2001, RecapPersonal.age(t, 2026, 0).midYear);
        t.put(2000, HOUR + 30 * MIN); t.put(2001, HOUR); t.put(2002, HOUR + 30 * MIN);
        assertEquals(2011, RecapPersonal.age(t, 2026, 0).midYear);
        TreeMap<Integer, Long> one = new TreeMap<>();
        one.put(2020, 5 * HOUR);
        RecapPersonal.Age o = RecapPersonal.age(one, 2026, 0);
        assertEquals(24, o.age); assertEquals(2020, o.from); assertEquals(2020, o.to);
        // the assumed age can be changed in one place
        int was = RecapRules.ageBase;
        try { RecapRules.ageBase = 20; assertEquals(29, RecapPersonal.age(y, 2026, 0).age); } finally { RecapRules.ageBase = was; }
        // winter is worked out for the year it ends in
        years.put("old", 2017);
        RecapStats.Data d = data(at(2026, 3, 5, 0, 0), row("old", "x", at(2025, 12, 5, 9, 0), 40 * MIN, 40 * MIN));
        assertEquals(27, RecapStats.compute(d, RecapStats.season(2025, 1)).age.age);
    }

    @Test public void climberNeedsARealRankBefore() {
        RecapStats.Data d = new RecapStats.Data();
        long fall = at(2025, 10, 1, 12, 0), winter = at(2025, 12, 5, 12, 0);
        // last season: 86 songs ahead of "low", which was played once; song k twice
        for (int k = 0; k < 86; k++) { d.rows.add(play("s" + k, "a" + k, fall + k * 10 * MIN)); d.rows.add(play("s" + k, "a" + k, fall + DAY + k * 10 * MIN)); }
        d.rows.add(play("low", "eunpa", fall + 3 * DAY));
        // this season: s0..s2 ahead, "low" fourth, "new" fifth and never heard before
        String[] ids = {"s0", "s1", "s2", "low", "new"};
        for (int i = 0; i < ids.length; i++) for (int n = 0; n < 10 - i; n++) d.rows.add(play(ids[i], ids[i].equals("low") ? "eunpa" : "z", winter + (i * 20 + n) * 10 * MIN));
        d.rows.sort((a, b) -> Long.compare(a.when, b.when));
        d.now = at(2026, 3, 2, 0, 0);
        RecapStats.Report r = RecapStats.compute(d, RecapStats.season(2025, 1));
        assertEquals("low", r.climber.key);
        assertEquals(87, r.climber.prevRank);
        assertEquals(4, RecapPersonal.place(r.topTracks, r.climber));
        RecapStats.Rank fresh = r.topTracks.get(4);
        assertEquals("new", fresh.key);
        assertEquals("no rank before is not a rank of 0", 0, fresh.prevRank);
        assertTrue(fresh.fresh);
        // the months of estimates give no such card
        for (RecapStats.Row x : d.rows) if (x.id.equals("s5")) x.exact = false;
        assertNull(RecapStats.compute(d, RecapStats.season(2025, 1)).climber);
    }

    @Test public void firstDayIsTwentyFourHoursAndOver() {
        long t = at(2026, 5, 5, 20, 0);
        RecapStats.Data d = data(at(2026, 12, 31, 12, 0),
                play("before", "x", at(2025, 11, 1, 9, 0)),
                play("a", "x", t), play("a", "x", t + DAY - MIN), play("a", "x", t + DAY),
                // heard already last year: not a first time, however often it plays
                play("before", "x", t), play("before", "x", t + HOUR), play("before", "x", t + 2 * HOUR),
                // still inside its first 24 hours
                play("late", "x", at(2026, 12, 31, 8, 0)), play("late", "x", at(2026, 12, 31, 9, 0)), play("late", "x", at(2026, 12, 31, 10, 0)));
        RecapStats.Report r = RecapStats.compute(d, RecapStats.year(2026));
        assertEquals("a", r.firstDay.song.key);
        assertEquals(2, r.firstDay.plays);
    }

    @Test public void discoveryAndItsJoke() {
        RecapStats.Row old = play("o", "old", at(2025, 11, 1, 9, 0));
        RecapStats.Report sep = RecapStats.compute(data(at(2026, 12, 31, 0, 0), old, row("o", "old", at(2026, 9, 1, 9, 0), 4 * HOUR, 4 * HOUR),
                row("m", "sand", at(2026, 9, 3, 9, 0), HOUR, HOUR)), RecapStats.year(2026));
        assertEquals("sand", sep.discovery.artist.name);
        assertEquals(9, sep.discovery.month);
        assertTrue(sep.discovery.lateJoke);
        RecapStats.Report jan = RecapStats.compute(data(at(2026, 12, 31, 0, 0), old, row("m", "sand", at(2026, 1, 3, 9, 0), HOUR, HOUR)), RecapStats.year(2026));
        assertFalse(jan.discovery.lateJoke);
        // the records themselves only begin in June: nobody knows what was heard before
        RecapStats.Report young = RecapStats.compute(data(at(2026, 12, 31, 0, 0), play("o", "old", at(2026, 6, 1, 9, 0)),
                row("m", "sand", at(2026, 9, 3, 9, 0), HOUR, HOUR)), RecapStats.year(2026));
        assertEquals("sand", young.discovery.artist.name);
        assertFalse(young.discovery.lateJoke);
    }

    @Test public void seasonsOfAYearAndFirstAndLast() {
        RecapStats.Data d = data(at(2026, 12, 20, 0, 0),
                play("snow", "x", at(2025, 12, 24, 9, 0)), play("spring", "x", at(2026, 4, 1, 9, 0)), play("sea", "x", at(2026, 7, 1, 9, 0)),
                play("leaf", "x", at(2026, 10, 1, 9, 0)), row("short", "x", at(2026, 12, 19, 9, 0), 50_000L, 50_000L), play("dec", "x", at(2026, 12, 18, 9, 0)));
        RecapStats.Report y = RecapStats.compute(d, RecapStats.year(2026));
        String[] want = {"snow", "spring", "sea", "leaf"};
        for (int i = 0; i < 4; i++) assertEquals(want[i], y.seasonTops.get(i).top.key);
        assertEquals("spring", y.firstPlay.id);
        assertEquals("a song too short to count is not the last one", "dec", y.lastPlay.id);
        assertTrue(y.ongoing);
        for (RecapPersonal.SeasonTop t : y.seasonTops) assertEquals(RecapStats.compute(d, t.season).topTracks.get(0).key, t.top.key);
        RecapRules.yearWinterEndsInYear = false;
        try { assertEquals("dec", RecapStats.compute(d, RecapStats.year(2026)).seasonTops.get(0).top.key); } finally { RecapRules.yearWinterEndsInYear = true; }
    }

    @Test public void historyAddsUpAndRivalsStayTheYearsTopTwo() {
        String[] g = {"Ballad", "Rock", "Jazz", "Pop", "Folk", "Metal", "House"};
        for (int i = 0; i < g.length; i++) genres.put("a" + i, g[i]);
        RecapStats.Data d = new RecapStats.Data();
        d.now = at(2027, 1, 5, 0, 0);
        for (int m = 1; m <= 12; m++) for (int i = 0; i < g.length; i++) {
            long h = i == 0 ? 13 - m : i == 2 ? m : 1;
            d.rows.add(row("s" + i, i == 1 ? "a1, a2" : "a" + i, at(2026, m, 1 + i, 9, 0), h * HOUR, h * HOUR));
        }
        RecapStats.Report r = RecapStats.compute(d, RecapStats.year(2026));
        assertEquals(12, r.history.months.size());
        for (float[] s : r.history.shares) { float all = 0; for (float x : s) all += x; assertEquals(1f, all, 0.001f); }
        assertEquals("Ballad", r.history.first); assertEquals("Jazz", r.history.last);
        assertFalse(r.history.same);
        RecapPersonal.Rivals v = r.rivals;
        assertEquals(r.topArtists.get(0).ms, v.sumA[12]);
        assertEquals(r.topArtists.get(1).ms, v.sumB[12]);
        assertEquals(1, v.leadChanges);
        float parts = 0;
        for (RecapStats.Rank a : r.topArtists) parts += r.artistPart(a);
        assertEquals("songs by two artists do not make more than all the time", 1f, parts, 0.001f);
        List<RecapStats.Rank> one = RecapStats.compute(data(d.now, play("s", "solo", at(2026, 3, 1, 9, 0))), RecapStats.year(2026)).topArtists;
        assertEquals(1, one.size());
        assertNull(RecapStats.compute(data(d.now, play("s", "solo", at(2026, 3, 1, 9, 0))), RecapStats.year(2026)).rivals);
    }

    /** Listener types and so the IDs already collected do not move with the Recap's count. */
    @Test public void listenerTypesKeepTheAppsJudgement() {
        RecapStats.Data d = new RecapStats.Data();
        d.now = at(2026, 2, 10, 0, 0);
        for (int i = 0; i < 40; i++) d.rows.add(row("s", "x", at(2026, 1, 3, 9, 0) + i * HOUR, 200_000L, 45_000L));
        RecapStats.Report r = RecapStats.compute(d, RecapStats.month(2026, 1));
        assertEquals(0, r.plays);
        assertEquals(40, r.mostRepeatedRun);
        assertEquals(1f, r.discoveryShare, 0.001f);
        assertEquals(0, r.repeatedRun);
    }
}
