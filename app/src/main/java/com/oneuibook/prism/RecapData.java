package com.oneuibook.prism;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The report as the drawn cards read it (window.DATA in assets/recap/words.js). Only what a card can be drawn from is there. */
final class RecapData {
    private RecapData() {}

    static String language(Context c) {
        String l = c.getResources().getConfiguration().getLocales().get(0).getLanguage();
        return l.equals("ko") || l.equals("ja") ? l : "en";
    }

    private static Calendar cal(long t) { return RecapStats.cal(t); }
    private static int month(long t) { return cal(t).get(Calendar.MONTH) + 1; }
    private static int day(long t) { return cal(t).get(Calendar.DAY_OF_MONTH); }
    private static int weekday(long t) { return (cal(t).get(Calendar.DAY_OF_WEEK) + 5) % 7; }

    private static JSONObject date(long t) throws JSONException { return new JSONObject().put("m", month(t)).put("d", day(t)); }

    private static JSONObject song(String name, String artist) throws JSONException { return new JSONObject().put("name", by(name)).put("artist", by(artist)); }

    private static String by(String s) { return s == null ? "" : s; }

    /** Covers the cards may show. */
    static Set<String> covers(RecapStats.Report r) {
        Set<String> s = new java.util.LinkedHashSet<>();
        for (RecapStats.Rank x : new RecapStats.Rank[]{first(r.topTracks), r.repeated, first(r.topAlbums), r.climber, r.extra == null ? null : r.extra.dayTop})
            if (x != null && x.art != null && !x.art.isEmpty()) s.add(x.art);
        return s;
    }

    private static RecapStats.Rank first(List<RecapStats.Rank> l) { return l.isEmpty() ? null : l.get(0); }

    /**
     * @param art   cover address of a song -> where the page finds the picture; one that could not be loaded is missing
     * @param altar where the altarpiece is, or null
     */
    static JSONObject json(Context c, RecapStats.Report r, Set<String> has, Map<String, String> art, String altar, boolean sample) throws JSONException {
        RecapExtra x = r.extra;
        RecapStats.Period p = r.period;
        int s = RecapDeck.season(p);
        String lang = language(c);
        long last = Math.max(p.start, Math.min(p.end, x.until) - 1);
        JSONObject o = new JSONObject().put("lang", lang).put("s", s).put("year", p.year).put("ms", r.totalMs)
                .put("m0", month(p.start)).put("m1", month(last)).put("whole", !r.hasEstimate && r.logStart <= p.start).put("ongoing", r.ongoing)
                .put("dayN", Math.round((RecapStats.dayOf(last) - p.start) / 86_400_000.0) + 1)
                .put("end", date(last).put("w", weekday(last)));
        if (has.contains("fl")) {
            o.put("first", song(r.firstPlay.name, r.firstPlay.artist).put("m", month(r.firstPlay.when)).put("d", day(r.firstPlay.when)));
            o.put("last", song(r.lastPlay.name, r.lastPlay.artist).put("m", month(r.lastPlay.when)).put("d", day(r.lastPlay.when)));
        }
        if (has.contains("repeat")) o.put("repeat", with(song(r.repeated.name, r.repeated.sub).put("n", r.repeatedRun), art, r.repeated.art));
        if (has.contains("hour")) {
            int h = r.peakHour();
            o.put("hour", new JSONObject().put("h", h).put("ms", r.hourMs[h]).put("next", new JSONArray(RecapExtra.nextHours(r))));
        }
        if (has.contains("day")) {
            Calendar k = cal(r.topDay);
            JSONObject d = date(r.topDay).put("w", weekday(r.topDay)).put("ms", r.topDayMs).put("len", k.getActualMaximum(Calendar.DAY_OF_MONTH));
            k.set(Calendar.DAY_OF_MONTH, 1);
            d.put("off", k.get(Calendar.DAY_OF_WEEK) - 1);
            if (x.dayTop != null) d.put("top", with(song(x.dayTop.name, x.dayTop.sub), art, x.dayTop.art));
            if (x.dayLast != null) d.put("last", song(x.dayLast.name, x.dayLast.artist));
            o.put("day", d);
        }
        if (has.contains("streak")) o.put("streak", new JSONObject().put("n", r.longestStreak));
        if (has.contains("age")) o.put("age", new JSONObject().put("age", r.age.age).put("from", r.age.from).put("to", r.age.to));
        if (has.contains("again")) {
            JSONArray runs = new JSONArray();
            for (long[] q : x.againRuns) runs.put(new JSONArray().put(month(q[0])).put(day(q[0])).put(month(q[1])).put(day(q[1])));
            o.put("again", song(x.again.name, x.again.sub).put("days", x.again.daysAway).put("runs", runs)
                    .put("out", new JSONArray().put(month(x.againOut)).put(day(x.againOut))).put("back", new JSONArray().put(month(x.againBack)).put(day(x.againBack))));
        }
        if (has.contains("world")) {
            JSONArray list = new JSONArray(), rest = new JSONArray();
            for (int i = 0; i < x.countries.size(); i++) {
                RecapExtra.Country k = x.countries.get(i);
                JSONObject q = date(k.first).put("name", country(k.code, lang));
                if (i < 4) list.put(q.put("code", k.code).put("iso", iso3(k.code)).put("plays", k.plays)); else rest.put(q);
            }
            o.put("world", new JSONObject().put("n", x.countries.size()).put("list", list).put("rest", rest));
        }
        if (has.contains("artist")) {
            RecapStats.Rank a = r.topArtists.get(0);
            JSONArray top = new JSONArray();
            for (int i = 0; i < Math.min(10, r.topArtists.size()); i++) top.put(r.topArtists.get(i).name);
            o.put("artist", new JSONObject().put("name", a.name).put("ms", a.ms).put("again", a.prevRank == 1).put("top", top));
        }
        if (has.contains("album")) {
            RecapStats.Rank a = r.topAlbums.get(0);
            o.put("album", with(song(a.name, a.sub).put("ms", a.ms), art, a.art));
        }
        if (has.contains("climb")) o.put("climb", with(song(r.climber.name, r.climber.sub).put("from", r.climber.prevRank).put("to", RecapPersonal.place(r.topTracks, r.climber)), art, r.climber.art));
        if (has.contains("song")) {
            JSONArray l = new JSONArray();
            for (int i = 0; i < Math.min(5, r.topTracks.size()); i++) l.put(song(r.topTracks.get(i).name, r.topTracks.get(i).sub).put("plays", r.topTracks.get(i).plays));
            RecapStats.Rank t = r.topTracks.get(0);
            o.put("songs", l).put("top", with(song(t.name, t.sub).put("plays", t.plays), art, t.art));
        }
        if (has.contains("seasons")) {
            JSONArray l = new JSONArray();
            for (RecapPersonal.SeasonTop t : r.seasonTops) if (t.top != null) l.put(new JSONObject().put("s", t.season.sub - 1).put("name", by(t.top.name)));
            o.put("seasons", l);
        }
        if (has.contains("bands")) o.put("bands", bands(c, r));
        if (has.contains("found")) o.put("found", new JSONObject().put("name", r.discovery.artist.name).put("m", r.discovery.month).put("ms", r.discovery.artist.ms));
        if (has.contains("firstday")) o.put("firstday", song(r.firstDay.song.name, r.firstDay.song.sub).put("n", r.firstDay.plays));
        if (has.contains("rivals")) {
            RecapPersonal.Rivals v = r.rivals;
            o.put("rivals", new JSONObject().put("a", v.a.name).put("b", v.b.name).put("ma", v.sumA[v.sumA.length - 1]).put("mb", v.sumB[v.sumB.length - 1]));
        }
        if (has.contains("rewind")) o.put("skipped", song(x.skipped.name, x.skipped.sub).put("n", x.skips));
        if (has.contains("encore")) {
            Calendar k = cal(x.once.when);
            o.put("once", date(x.once.when).put("name", x.once.name).put("h", k.get(Calendar.HOUR_OF_DAY)).put("min", k.get(Calendar.MINUTE)));
        }
        if (altar != null) o.put("altar", new JSONObject().put("src", altar).put("sample", sample));
        return o;
    }

    private static JSONObject with(JSONObject o, Map<String, String> art, String url) throws JSONException {
        String at = url == null ? null : art.get(url);
        return at == null ? o : o.put("art", at);
    }

    /** The genres over the months; each one's own span is the longest run of months in which it led the three. */
    private static JSONObject bands(Context c, RecapStats.Report r) throws JSONException {
        RecapPersonal.History h = r.history;
        int n = h.months.size(), k = h.genres.size();
        JSONArray genres = new JSONArray();
        long rest = r.totalMs;
        for (int g = 0; g < k; g++) {
            JSONArray share = new JSONArray();
            int from = 0, to = 0, start = -1, most = 0;
            float top = -1;
            for (int i = 0; i < n; i++) {
                float[] m = h.shares.get(i);
                share.put(m == null ? 0 : Math.round(m[g] * 1000) / 1000.0);
                boolean leads = m != null && m[g] > 0;
                for (int j = 0; leads && j < k; j++) if (m[j] > m[g]) leads = false;
                if (!leads) start = -1; else if (start < 0) start = i;
                if (start >= 0 && i - start + 1 > most) { most = i - start + 1; from = start; to = i; }
                if (most == 0 && m != null && m[g] > top) { top = m[g]; from = to = i; }
            }
            RecapStats.Rank t = null;
            for (RecapStats.Rank q : r.topGenres) if (q.key.equals(h.genres.get(g))) t = q;
            long ms = t == null ? 0 : t.ms;
            rest -= ms;
            genres.put(new JSONObject().put("name", RecapCards.genre(c, h.genres.get(g))).put("min", Math.round(ms / 60_000.0))
                    .put("m0", RecapPersonal.monthOf(h.months.get(from))).put("m1", RecapPersonal.monthOf(h.months.get(to))).put("share", share));
        }
        int end = n - 1;
        while (end > 0 && h.top.get(end) == null) end--;
        return new JSONObject().put("genres", genres).put("other", Math.max(0, Math.round(rest / 60_000.0))).put("same", h.same)
                .put("first", RecapCards.genre(c, h.first)).put("last", RecapCards.genre(c, h.last)).put("lastM", RecapPersonal.monthOf(h.months.get(end))).put("share", Math.round(h.topShare.get(end) * 100));
    }

    private static String country(String code, String lang) {
        RecapWorld.CountryMeta m = RecapWorld.metaOf(code);
        if (lang.equals("ko") && m != null) return m.koName;
        // the names people use, short enough for a tag
        if (lang.equals("en") && code.equals("US")) return "USA";
        if (lang.equals("en") && code.equals("GB")) return "UK";
        if (lang.equals("ja") && code.equals("US")) return "アメリカ";
        String n = new Locale("", code).getDisplayCountry(new Locale(lang));
        return n.isEmpty() ? code : n;
    }

    private static String iso3(String code) {
        try { String s = new Locale("", code).getISO3Country(); if (!s.isEmpty()) return s; } catch (java.util.MissingResourceException ignored) {}
        return code;
    }

    /** The cards as the page's list. */
    static JSONArray play(List<RecapDeck.Card> l) throws JSONException {
        JSONArray a = new JSONArray();
        for (RecapDeck.Card d : l) a.put(new JSONObject().put("k", d.k).put("s", d.s).put("look", d.look).put("seed", d.seed));
        return a;
    }

    /** The years with nine artists: their names, first place first. */
    static List<String> nine(RecapStats.Report r) {
        List<String> l = new ArrayList<>();
        for (int i = 0; i < Math.min(9, r.topArtists.size()); i++) l.add(r.topArtists.get(i).name);
        return l;
    }
}
