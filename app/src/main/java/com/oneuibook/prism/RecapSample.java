package com.oneuibook.prism;

import java.util.Calendar;

/** The made-up listener of the design boards, as finished reports. Used only in preview and tests. */
final class RecapSample {
    static final long MIN = 60_000L, H = 60 * MIN, DAY = 24 * H;

    static long at(int y, int m, int d, int h) { Calendar c = Calendar.getInstance(); c.clear(); c.set(y, m - 1, d, h, 0); return c.getTimeInMillis(); }

    static RecapStats.Rank rank(String name, String sub, int plays, long ms) {
        RecapStats.Rank r = new RecapStats.Rank();
        r.key = r.id = r.name = name; r.sub = sub; r.plays = plays; r.ms = r.shareMs = ms;
        return r;
    }

    static RecapStats.Row row(String name, String artist, long when) {
        RecapStats.Row r = new RecapStats.Row();
        r.id = r.name = name; r.artist = artist; r.when = when; r.ms = r.len = r.dur = 200_000L; r.exact = r.counted = true; r.plays = 1;
        return r;
    }

    private static void common(RecapStats.Report r, int minutes) {
        r.prev = r.period.previous();
        r.prevKnown = true;
        r.logStart = at(2024, 5, 1, 9);
        r.exactFrom = r.period.start;
        r.totalMs = minutes * MIN;
        r.prevTotalMs = Math.round(r.totalMs * 0.91);
        r.exactMs = r.totalMs;
        r.exactEvents = minutes / 3; r.completedN = r.exactEvents * 7 / 10; r.skippedN = r.exactEvents / 8;
        for (int h = 0; h < 24; h++) r.hourMs[h] = (long) (r.totalMs * (h >= 22 || h < 4 ? 0.08 : 0.52 / 18));
        r.hourMs[23] += 1;
        for (int d = 0; d < 7; d++) r.weekdayMs[d] = r.totalMs / 7 + (d == 4 ? 60 * MIN : 0);
        r.topDay = r.period.start + 16 * 86400000L;
        r.topDayMs = 3 * H + 47 * MIN;
        r.dayMs.put(r.period.start, 23 * MIN);
        r.dayMs.put(r.topDay, r.topDayMs);
        RecapStats.Rank back = rank("종이비행기", "해질녘", 3, 11 * MIN);
        back.daysAway = 121;
        back.awayExact = true;
        r.rediscovered.add(back);
        r.longestStreak = 21; r.concentration = 0.41f; r.diversity = 0.62f; r.discoveryShare = 0.18f; r.mostRepeatedRun = 3;
        r.plays = r.exactEvents; r.uniqueTracks = 412; r.artists = 96; r.albums = 140;
        r.age = new RecapPersonal.Age();
        r.age.age = 27; r.age.refYear = 2026; r.age.midYear = 2017; r.age.from = 2016; r.age.to = 2018; r.age.windowMs = r.totalMs / 3; r.age.known = 0.83f;
        for (int y = 2005; y <= 2026; y++) r.yearMs.put(y, (long) (r.totalMs * (y >= 2016 && y <= 2018 ? 0.11 : 0.03)));
        r.knownYearShare = 0.83f;
        r.repeated = rank("푸른 오후", "여름잠", 42, 150 * MIN);
        r.repeatedRun = 9;
        r.hourMs[8] += r.totalMs / 40; r.hourMs[18] += r.totalMs / 50;
        extra(r, back);
    }

    /** What only the drawn cards show, from the same made-up season. */
    private static void extra(RecapStats.Report r, RecapStats.Rank back) {
        RecapExtra x = r.extra = new RecapExtra();
        x.until = r.period.end;
        Object[][] lands = {{"KR", 2, 412}, {"JP", 8, 96}, {"GB", 32, 31}, {"BR", 80, 4}};
        for (Object[] l : lands) {
            RecapExtra.Country c = new RecapExtra.Country();
            c.code = (String) l[0]; c.first = r.period.start + (int) l[1] * DAY + 9 * H; c.plays = (int) l[2]; c.ms = c.plays * 3 * MIN;
            x.countries.add(c);
        }
        x.again = back;
        x.againBack = r.period.start + 72 * DAY + 20 * H;
        x.againOut = x.againBack - 121 * DAY;
        for (int d : new int[]{14, 8}) { long at = RecapStats.dayOf(x.againOut - d * DAY); x.againRuns.add(new long[]{at, at + (d == 8 ? DAY : 0)}); }
        x.dayTop = rank("푸른 오후", "여름잠", 9, 34 * MIN);
        x.dayLast = row("오후의 눈", "유월", r.topDay + 23 * H);
        x.skipped = rank("모래성", "은파", 0, 0);
        x.skips = 14;
        x.once = row("밤의 정류장", "하루나기", r.period.start + 33 * DAY + 4 * H + 44 * MIN);
    }

    /** From the third place on: names for the rankings, and one album. */
    private static void more(RecapStats.Report r, String album) {
        String[] who = {"여름잠", "소요", "은파", "유월", "해질녘", "하루나기", "모래", "종이배", "새벽달", "너머"};
        for (String w : who) {
            boolean in = false;
            for (RecapStats.Rank a : r.topArtists) in |= a.name.equals(w);
            if (!in) r.topArtists.add(rank(w, null, 60, r.topArtists.get(r.topArtists.size() - 1).ms * 9 / 10));
        }
        r.topArtists.get(0).prevRank = 1;
        String[][] songs = {{"낮은 파도", "은파"}, {"오후의 눈", "유월"}, {"너머", "모래"}};
        for (String[] q : songs) {
            boolean in = false;
            for (RecapStats.Rank t : r.topTracks) in |= t.name.equals(q[0]);
            if (!in) r.topTracks.add(rank(q[0], q[1], r.topTracks.get(r.topTracks.size() - 1).plays - 5, 80 * MIN));
        }
        r.topAlbums.add(rank(album, "여름잠", 96, 9 * H + 24 * MIN));
    }

    static RecapStats.Report winter() { return season(1, 7512); }

    static RecapStats.Report season(int s, int minutes) {
        RecapStats.Report r = new RecapStats.Report();
        r.period = RecapStats.season(s == 1 ? 2025 : 2026, s);
        common(r, minutes);
        r.topTracks.add(rank("푸른 오후", "여름잠", 42, 150 * MIN));
        r.topTracks.add(rank("새벽 산책", "소요", 38, 130 * MIN));
        r.topTracks.add(rank("너머", "유월", 31, 100 * MIN));
        RecapStats.Rank low = rank("낮은 파도", "은파", 29, 95 * MIN);
        low.prevRank = 87;
        r.topTracks.add(low);
        r.topTracks.get(0).prevRank = 3; r.topTracks.get(1).prevRank = 2; r.topTracks.get(2).fresh = true;
        r.climber = low;
        r.topArtists.add(rank("여름잠", null, 210, 18 * H + 12 * MIN));
        r.topArtists.add(rank("소요", null, 180, 14 * H));
        r.topArtists.add(rank("은파", null, 90, 6 * H));
        r.firstPlay = row("새벽 산책", "소요", r.period.start + 9 * H);
        r.lastPlay = row("오후의 눈", "유월", r.period.end - 9 * H);
        more(r, new String[]{"하얀 밤", "봄의 안부", "여름의 끝", "낙엽 편지"}[s - 1]);
        return r;
    }

    static RecapStats.Report year() {
        RecapStats.Report r = new RecapStats.Report();
        r.period = RecapStats.year(2026);
        common(r, 33_665);
        r.topTracks.add(rank("푸른 오후", "여름잠", 152, 9 * H));
        r.topTracks.add(rank("새벽 산책", "소요", 120, 7 * H));
        r.topArtists.add(rank("여름잠", null, 900, 71 * H + 20 * MIN));
        r.topArtists.add(rank("소요", null, 700, 59 * H + 5 * MIN));
        r.topArtists.add(rank("모래", null, 500, 39 * H + 10 * MIN));
        String[] top = {"푸른 오후", "새벽 산책", "너머", "낮은 파도"};
        for (int s = 1; s <= 4; s++) {
            RecapPersonal.SeasonTop t = new RecapPersonal.SeasonTop();
            t.season = RecapStats.season(s == 1 ? 2025 : 2026, s);
            t.top = rank(top[s - 1], "", 40, H);
            r.seasonTops.add(t);
        }
        RecapPersonal.Discovery d = new RecapPersonal.Discovery();
        d.artist = r.topArtists.get(2); d.first = at(2026, 9, 3, 21); d.month = 9; d.lateJoke = d.reaches = true;
        r.discovery = d;
        r.firstDay = new RecapPersonal.FirstDay();
        r.firstDay.song = rank("새벽 산책", "소요", 12, 40 * MIN); r.firstDay.first = at(2026, 4, 2, 20); r.firstDay.plays = 12;
        RecapPersonal.History h = new RecapPersonal.History();
        double[] ballad = {.57, .63, .55, .39, .30, .20, .14, .17, .23, .22, .20, .24}, jazz = {.16, .17, .20, .25, .22, .21, .20, .30, .35, .48, .56, .57};
        for (String g : new String[]{"Ballad", "Rock", "Jazz"}) h.genres.add(g);
        for (int i = 0; i < 12; i++) {
            float a = (float) ballad[i], c = (float) jazz[i], b = 1 - a - c;
            h.months.add(at(2026, i + 1, 1, 0));
            h.shares.add(new float[]{a, b, c, 0});
            h.top.add(a >= b && a >= c ? "Ballad" : c >= b ? "Jazz" : "Rock");
            h.topShare.add(Math.max(a, Math.max(b, c)));
        }
        h.first = "Ballad"; h.last = "Jazz"; h.known = 0.9f;
        r.history = h;
        for (String g : h.genres) r.topGenres.add(rank(g, null, 100, r.totalMs / 4));
        RecapPersonal.Rivals v = new RecapPersonal.Rivals();
        v.a = r.topArtists.get(0); v.b = r.topArtists.get(1);
        double[] a = {0, 7, 11, 17, 21, 25, 31, 40, 49, 54, 58, 64, 71.3334}, b = {0, 3, 11, 19, 26, 31, 34, 37, 42, 48, 52, 56, 59.0834};
        v.sumA = new long[13]; v.sumB = new long[13];
        for (int i = 0; i <= 12; i++) { v.sumA[i] = Math.round(a[i] * 60) * MIN; v.sumB[i] = Math.round(b[i] * 60) * MIN; }
        v.leadChanges = 2;
        r.rivals = v;
        more(r, "여름의 끝");
        return r;
    }
}
