package com.oneuibook.prism;

import android.content.Context;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Which cards a season's or a year's story has, in which order, and what they say. Everything is taken from the
 * finished {@link RecapStats.Report}; a card without enough evidence is left out.
 */
final class RecapCards {
    private RecapCards() {}

    static boolean has(RecapStats.Period p) { return p.kind == RecapStats.SEASON || p.kind == RecapStats.YEAR; }

    /** The cards before the listener ID, in order. */
    static List<RecapScenes.Scene> deck(Context c, RecapStats.Report r) {
        List<RecapScenes.Scene> out = r.period.kind == RecapStats.YEAR ? year(c, r) : season(c, r);
        out.removeIf(scene -> scene == null);
        return out;
    }

    /** The painted first card of a story whose other cards are drawn; the aurora belongs to the year's end. */
    static RecapScenes.Scene opening(Context c, RecapStats.Report r) {
        boolean year = r.period.kind == RecapStats.YEAR;
        return new RecapScenes.Landscape(c, year ? 1 : r.period.sub, year ? String.valueOf(r.period.year) : range(r.period),
                c.getString(year ? R.string.rcs_time_year : R.string.rcs_time_season), RecapUi.minutes(r.totalMs));
    }

    /** Listening habits have their own place in the story, even when every ranking is available. */
    private static void habits(Context c, RecapStats.Report r, List<RecapScenes.Scene> out) {
        int h = r.peakHour();
        if (h >= 0 && r.exactMs >= RecapRules.fillMinMs)
            out.add(new RecapScenes.Clock(c, h, c.getString(R.string.rcs_clock_label), RecapUi.hourLabel(c, h)));
        if (r.dayMs.size() >= 2 && r.topDayMs >= RecapRules.minHeardMs)
            out.add(new RecapScenes.PeakDay(c, r.topDay, RecapUi.dur(c, r.topDayMs)));
        if (r.longestStreak >= RecapRules.fillStreakDays)
            out.add(new RecapScenes.Streak(c, r.longestStreak, c.getString(R.string.rcs_streak_label), c.getString(R.string.rcs_streak_value, r.longestStreak)));
    }

    private static RecapScenes.Scene rediscovery(Context c, RecapStats.Report r) {
        RecapStats.Rank back = null;
        for (RecapStats.Rank t : r.rediscovered)
            if (t.awayExact && (back == null || t.daysAway > back.daysAway)) back = t;
        return back == null ? null : new RecapScenes.Again(c, c.getString(R.string.rcs_again_label),
                c.getString(R.string.rcs_again_value, back.daysAway), by(back.sub).isEmpty() ? back.name : back.name + " · " + back.sub);
    }

    private static List<RecapScenes.Scene> season(Context c, RecapStats.Report r) {
        String name = c.getResources().getStringArray(R.array.rc_seasons)[r.period.sub - 1];
        List<RecapScenes.Scene> l = new ArrayList<>();
        l.add(new RecapScenes.Landscape(c, r.period.sub, range(r.period), c.getString(R.string.rcs_time_season), RecapUi.minutes(r.totalMs)));
        l.add(firstLast(c, r, name));
        habits(c, r, l);
        l.add(age(c, r));
        l.add(rediscovery(c, r));
        l.add(artist(c, r));
        l.add(climber(c, r));
        l.add(song(c, r));
        return l;
    }

    private static List<RecapScenes.Scene> year(Context c, RecapStats.Report r) {
        List<RecapScenes.Scene> l = new ArrayList<>();
        l.add(new RecapScenes.YearTime(c, r.period.year, c.getString(R.string.rcs_time_year), RecapUi.minutes(r.totalMs)));
        l.add(seasons(c, r));
        l.add(r.history == null ? null : new RecapScenes.Bands(c, r.history, c.getString(R.string.rcs_history_label), historyTitle(c, r.history),
                monthNames(r.history.months), c.getString(R.string.rcs_other), c.getString(R.string.rcs_no_data)));
        l.add(discovery(c, r));
        l.add(r.firstDay == null ? null : new RecapScenes.FirstDay(c, r.firstDay.song.art, c.getString(R.string.rcs_day_label), r.firstDay.song.name,
                by(r.firstDay.song.sub), c.getString(R.string.rcs_day_when), r.firstDay.plays, c.getString(R.string.rcs_day_unit)));
        habits(c, r, l);
        l.add(age(c, r));
        if (r.rivals != null) l.add(new RecapScenes.Rivals(c, r.rivals, c.getString(R.string.rcs_rivals_title), monthNames(RecapPersonal.months(r.period, r.period.end))));
        l.add(rediscovery(c, r));
        l.add(artist(c, r));
        l.add(song(c, r));
        return l;
    }

    // ------------------------------------------------------------------ the cards

    private static RecapScenes.Scene firstLast(Context c, RecapStats.Report r, String name) {
        RecapStats.Row a = r.firstPlay, b = r.lastPlay;
        if (a == null || b == null || a == b) return null;
        boolean whole = !r.hasEstimate && r.logStart <= r.period.start;
        return new RecapScenes.FirstLast(c, whole ? c.getString(R.string.rcs_first, name, date(a.when)) : c.getString(R.string.rcs_first_log, date(a.when)), a.name, by(a.artist),
                r.ongoing ? c.getString(R.string.rcs_last_yet, date(b.when)) : c.getString(R.string.rcs_last, name, date(b.when)), b.name, by(b.artist));
    }

    private static RecapScenes.Scene age(Context c, RecapStats.Report r) {
        RecapPersonal.Age a = r.age;
        if (a == null) return null;
        return new RecapScenes.Ear(c, c.getString(R.string.rcs_age_joke1), c.getString(R.string.rcs_age_joke2), c.getString(R.string.rcs_age_note),
                c.getString(R.string.rcs_age_label), c.getString(R.string.rcs_age_value, a.age), ageDetail(c, a));
    }

    static String ageDetail(Context c, RecapPersonal.Age a) {
        return a.from == a.to ? c.getString(R.string.rcs_age_detail_one, a.from) : c.getString(R.string.rcs_age_detail, a.from, a.to);
    }

    private static RecapScenes.Scene artist(Context c, RecapStats.Report r) {
        if (r.topArtists.isEmpty() || r.topArtists.get(0).ms < 60_000L) return null;
        RecapStats.Rank a = r.topArtists.get(0);
        return new RecapScenes.Stage(c, c.getString(R.string.rcs_artist_label), a.name, RecapUi.dur(c, a.ms));
    }

    private static RecapScenes.Scene climber(Context c, RecapStats.Report r) {
        RecapStats.Rank k = r.climber;
        if (k == null) return null;
        int now = RecapPersonal.place(r.topTracks, k);
        return new RecapScenes.Jack(c, c.getString(R.string.rcs_climb_joke1), c.getString(R.string.rcs_climb_joke2), c.getString(R.string.rcs_climb_note, k.prevRank),
                c.getString(R.string.rcs_climb_label), k.name, by(k.sub), c.getString(R.string.rcs_climb_detail, k.prevRank, now));
    }

    private static RecapScenes.Scene song(Context c, RecapStats.Report r) {
        if (r.topTracks.isEmpty()) return null;
        RecapStats.Rank t = r.topTracks.get(0);
        return new RecapScenes.TopSong(c, t.art, c.getString(R.string.rc_story_top_track), t.name, by(t.sub), c.getString(R.string.rcs_times, t.plays));
    }

    private static RecapScenes.Scene seasons(Context c, RecapStats.Report r) {
        String[] names = c.getResources().getStringArray(R.array.rc_seasons);
        List<RecapScenes.Season> l = new ArrayList<>();
        for (RecapPersonal.SeasonTop t : r.seasonTops) {
            if (t.top == null) continue;
            RecapScenes.Season s = new RecapScenes.Season();
            s.which = t.season.sub - 1;
            s.name = names[s.which];
            // the winter reaches into another year: say which one
            s.note = t.season.sub == 1 ? span(t.season) : "";
            s.title = t.top.name;
            l.add(s);
        }
        return l.size() < 2 ? null : new RecapScenes.Seasons(c, c.getString(R.string.rcs_seasons_title), l);
    }

    private static RecapScenes.Scene discovery(Context c, RecapStats.Report r) {
        RecapPersonal.Discovery d = r.discovery;
        if (d == null) return null;
        String mo = month(d.month), h = hours(c, d.artist.ms);
        String detail = c.getString(d.reaches ? R.string.rcs_find_detail : R.string.rcs_find_detail_log, mo, h);
        String label = c.getString(R.string.rcs_find_label);
        return d.lateJoke
                ? new RecapScenes.Letter(c, c.getString(R.string.rcs_find_joke1, month(d.month - 1)), c.getString(R.string.rcs_find_joke2), c.getString(R.string.rcs_find_note, mo), label, d.artist.name, detail)
                : new RecapScenes.Letter(c, c.getString(R.string.rcs_find_plain1), c.getString(R.string.rcs_find_plain2), c.getString(R.string.rcs_find_plain_note), label, d.artist.name, detail);
    }

    // ------------------------------------------------------------------ words, shared with the report

    static String by(String s) { return s == null ? "" : s; }

    static String historyTitle(Context c, RecapPersonal.History h) {
        String a = genre(c, h.first), b = genre(c, h.last);
        if (h.same) return c.getString(R.string.rcs_history_same, a);
        if (h.first.equals(h.last)) return c.getString(R.string.rcs_history_back, a);
        return c.getString(R.string.rcs_history_from_to, a, b, to(b));
    }

    private static final String[][] KO = {{"Ballad", "발라드"}, {"Rock", "록"}, {"Jazz", "재즈"}, {"Pop", "팝"}, {"Hip-Hop", "힙합"}, {"Hip Hop", "힙합"}, {"Electronic", "일렉트로닉"},
            {"Dance", "댄스"}, {"Folk", "포크"}, {"Metal", "메탈"}, {"Classical", "클래식"}, {"Indie", "인디"}, {"Soul", "솔"}, {"House", "하우스"}, {"Blues", "블루스"}, {"Punk", "펑크"},
            {"Indie Pop", "인디 팝"}, {"Indie Rock", "인디 록"}, {"Synth-Pop", "신스팝"}, {"Dance-Pop", "댄스 팝"}, {"Pop Rock", "팝 록"}, {"City Pop", "시티팝"}, {"Trot", "트로트"}, {"Country", "컨트리"}};

    /** A genre's name in the phone's language where there is a common one. */
    static String genre(Context c, String g) {
        if (g != null && "ko".equals(c.getResources().getConfiguration().getLocales().get(0).getLanguage()))
            for (String[] k : KO) if (k[0].equalsIgnoreCase(g)) return k[1];
        return g == null ? "" : g;
    }

    /** "으로" or "로" after this word, by how it ends (also for the usual sounds of Latin letters). */
    static String to(String w) {
        String s = w == null ? "" : w.replaceAll("[^\\p{L}\\p{N}]+$", "");
        if (s.isEmpty()) return "로";
        char z = s.charAt(s.length() - 1);
        if (z >= 0xAC00 && z <= 0xD7A3) { int end = (z - 0xAC00) % 28; return end == 0 || end == 8 ? "로" : "으로"; }
        boolean word = s.length() > 1 && Character.isLetter(s.charAt(s.length() - 2));
        return word && "bckmnpt".indexOf(Character.toLowerCase(z)) >= 0 ? "으로" : "로";
    }

    static String month(int m) {
        Calendar k = Calendar.getInstance();
        k.clear();
        k.set(2026, m - 1, 1);
        return new SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMM"), Locale.getDefault()).format(k.getTime());
    }

    private static String[] monthNames(List<Long> months) {
        String[] s = new String[months.size()];
        for (int i = 0; i < s.length; i++) s[i] = month(RecapPersonal.monthOf(months.get(i)));
        return s;
    }

    static String date(long t) {
        return new SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMd"), Locale.getDefault()).format(new Date(t));
    }

    private static String range(RecapStats.Period p) { return month(RecapPersonal.monthOf(p.start)) + " — " + month(RecapPersonal.monthOf(p.end - 1)); }

    /** "2025.12–2026.2" */
    private static String span(RecapStats.Period p) {
        return RecapPersonal.yearOf(p.start) + "." + RecapPersonal.monthOf(p.start) + "–" + RecapPersonal.yearOf(p.end - 1) + "." + RecapPersonal.monthOf(p.end - 1);
    }

    /** Whole hours; under an hour the minutes. */
    static String hours(Context c, long ms) { return ms < 3_600_000L ? RecapUi.dur(c, ms) : c.getString(R.string.rc_h, ms / 3_600_000L); }

    /** How far apart two times are: as their whole hours shown differ, or exactly when it is close. */
    static String apart(Context c, long a, long b) {
        long d = Math.abs(a - b);
        return d < 3 * 3_600_000L ? RecapUi.dur(c, d) : c.getString(R.string.rc_h, Math.abs(a / 3_600_000L - b / 3_600_000L));
    }

    /** The figure that made the period this listener type. */
    static String reason(Context c, RecapStats.Report r, int type) {
        long all = 0, night = 0, morning = 0;
        for (int h = 0; h < 24; h++) {
            all += r.hourMs[h];
            if (h >= 22 || h < 4) night += r.hourMs[h];
            if (h >= 5 && h <= 9) morning += r.hourMs[h];
        }
        float per = Math.max(1, all);
        switch (type) {
            case 0: return r.repeatShare() / 0.35f >= (r.mostRepeatedRun - 1) / 6f
                    ? c.getString(R.string.rcs_why_repeat, RecapUi.pct(Math.max(0, r.repeatShare()))) : c.getString(R.string.rcs_why_run, r.mostRepeatedRun);
            case 1: return c.getString(R.string.rcs_why_new, RecapUi.pct(r.discoveryShare));
            case 2: return c.getString(R.string.rcs_why_few, RecapUi.pct(r.concentration));
            case 3: return c.getString(R.string.rcs_why_night, RecapUi.pct(night / per));
            case 4: return c.getString(R.string.rcs_why_morning, RecapUi.pct(morning / per));
            case 5: return c.getString(R.string.rcs_why_wide, Math.round(r.diversity * 100));
            case 6: {
                if (r.period.kind == RecapStats.ALL) return c.getString(R.string.rcs_why_daily, RecapUi.dur(c, r.dailyAvgMs));
                double days = Math.max(1, (Math.min(r.period.end, System.currentTimeMillis()) - r.period.start) / 86_400_000.0);
                return c.getString(R.string.rcs_why_daily, RecapUi.dur(c, (long) (r.totalMs / days)));
            }
            default: return c.getString(R.string.rcs_why_back, r.fastFollowEligible, r.fastFollowRevisited);
        }
    }
}
