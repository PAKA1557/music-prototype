package com.oneuibook.prism;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts the song that was meant first in search results.
 *
 * <p>Four things are weighed together, none of which is reliable alone: where YouTube Music itself put the song (the
 * only signal for "하입보이" → "Hype Boy"), how well title and artist match what was typed, how often the song has been
 * played (tells the hit from a 124-play namesake), and whether the user listens to it.
 */
final class SearchRank {
    private SearchRank() {}

    /** Versions people rarely mean unless they type the word: instrumentals, karaoke, sped-up edits, covers… */
    private static final String[] VARIANTS = {"instrumental", "inst", "karaoke", "backing track", "minus one",
            "sped up", "speed up", "slowed", "reverb", "nightcore", "8d", "bass boosted", "cover", "remix", "acoustic",
            "piano", "lofi", "lo-fi", "music box", "orchestra", "tribute", "originally performed", "in the style of",
            "made famous", "live", "라이브", "반주", "노래방", "커버", "피아노", "오르골", "메들리", "medley", "リミックス",
            "インスト", "カラオケ", "カバー", "choreography", "dance practice", "lyric video", "1 hour", "1hr", "2 hour", "3 hour",
            "edited", "clean version", "clean edit", "re-recorded", "rerecorded", "클린버전", "클린 버전", "1시간", "2시간", "3시간", "남자키", "여자키", "study music", "sleep music", "compilation"};

    static boolean hasWord(String low, String w) {
        int i = low.indexOf(w);
        while (i >= 0) {
            boolean a = i == 0 || !Character.isLetterOrDigit(low.charAt(i - 1));
            int e = i + w.length();
            boolean z = e >= low.length() || !Character.isLetterOrDigit(low.charAt(e));
            if (a && z) return true;
            i = low.indexOf(w, i + 1);
        }
        return false;
    }

    /** Another version of a song (live, instrumental, cover…) that {@code query} (lower case) did not ask for. */
    static boolean unwantedVariant(String title, String artist, String query) {
        String low = (nz(title) + " " + nz(artist)).toLowerCase(Locale.ROOT);
        for (String w : VARIANTS) if (hasWord(low, w) && !hasWord(query, w)) return true;
        return false;
    }

    private static String nz(String s) { return s == null ? "" : s; }

    // ------------------------------------------------------------------ play counts

    private static final Pattern PLAYS = Pattern.compile("([\\d][\\d,.]*)\\s*(천|만|억|千|万|億|K|M|B|thousand|million|billion)?\\s*(?:회|回|plays?|views?)", Pattern.CASE_INSENSITIVE);

    /** "1.5억회 재생", "809만회 재생", "조회수 2.3만회", "1.2B plays", "3.4万 回再生" → the number; 0 when there is none. */
    static long plays(String text) {
        if (text == null || text.isEmpty()) return 0;
        Matcher m = PLAYS.matcher(text);
        long best = 0;
        while (m.find()) {
            try {
                double n = Double.parseDouble(m.group(1).replace(",", ""));
                String u = m.group(2) == null ? "" : m.group(2).toLowerCase(Locale.ROOT);
                switch (u) {
                    case "천": case "千": case "k": case "thousand": n *= 1e3; break;
                    case "만": case "万": n *= 1e4; break;
                    case "억": case "億": n *= 1e8; break;
                    case "m": case "million": n *= 1e6; break;
                    case "b": case "billion": n *= 1e9; break;
                    default: break;
                }
                best = Math.max(best, (long) n);
            } catch (NumberFormatException ignored) {}
        }
        return best;
    }

    // ------------------------------------------------------------------ text match

    private static final Pattern PARENS = Pattern.compile("[(\\[（【]([^)\\]）】]*)[)\\]）】]");
    private static final Pattern FEAT = Pattern.compile("(?i)[(\\[]?\\s*\\b(?:feat|ft|prod|with)\\b\\.?.*$");

    /** Every way a title may be typed: whole, without brackets, and the text in the brackets ("좋은 날 (Good Day)"). */
    static Set<String> titleForms(String title) {
        Set<String> out = new HashSet<>();
        String t = nz(title);
        String noFeat = FEAT.matcher(t).replaceAll("").trim();
        out.add(YouTubeMusic.normName(t));
        out.add(YouTubeMusic.normName(noFeat));
        out.add(YouTubeMusic.normName(PARENS.matcher(noFeat).replaceAll(" ")));
        Matcher m = PARENS.matcher(noFeat);
        while (m.find()) if (YouTubeMusic.normName(m.group(1)).length() >= 2) out.add(YouTubeMusic.normName(m.group(1)));
        // two scripts side by side: "첫 눈 The First Snow" → "첫눈", "thefirstsnow"
        StringBuilder ko = new StringBuilder(), la = new StringBuilder();
        for (String w : PARENS.matcher(noFeat).replaceAll(" ").split("\\s+")) {
            if (w.isEmpty()) continue;
            (isCjk(w) ? ko : la).append(w);
        }
        if (ko.length() > 0 && la.length() > 0) {
            if (YouTubeMusic.normName(ko.toString()).length() >= 2) out.add(YouTubeMusic.normName(ko.toString()));
            if (YouTubeMusic.normName(la.toString()).length() >= 4) out.add(YouTubeMusic.normName(la.toString()));
        }
        out.remove("");
        return out;
    }

    private static boolean isCjk(String w) {
        for (int i = 0; i < w.length(); i++) if (w.charAt(i) >= 0x3040 && Character.isLetter(w.charAt(i))) return true;
        return false;
    }

    /** What is left of the query once the artist's name is taken out ("아이유 좋은날" by 아이유(IU) → "좋은날"); null: no artist in it. */
    static String withoutArtist(String nq, String artist) {
        String best = null;
        for (String p : YouTubeMusic.splitArtists(artist)) {
            String n = YouTubeMusic.normName(p);
            if (n.length() < 2 || n.length() >= nq.length()) continue;
            String rest = nq.startsWith(n) ? nq.substring(n.length()) : (nq.endsWith(n) ? nq.substring(0, nq.length() - n.length()) : null);
            if (rest != null && (best == null || rest.length() < best.length())) best = rest;
        }
        return best;
    }

    /** 0 (nothing in common) … 3 (exactly this title, and by the artist named). */
    static double textMatch(String query, String title, String artist) {
        String nq = YouTubeMusic.normName(query);
        if (nq.isEmpty()) return 0;
        Set<String> forms = titleForms(title);
        String rest = withoutArtist(nq, artist);
        if (rest != null && forms.contains(rest)) return 3;                 // "artist title" / "title artist"
        double s = 0;
        if (forms.contains(nq)) s = 2.4;
        for (String f : forms) {
            String want = rest != null ? rest : nq;
            if (want.length() >= 2 && f.startsWith(want)) s = Math.max(s, (rest != null ? 1.9 : 1.0) * (0.5 + 0.5 * want.length() / f.length()) + 0.2);
            else if (want.length() >= 2 && f.contains(want)) s = Math.max(s, 0.5);
        }
        // every typed word somewhere in title or artist
        String all = YouTubeMusic.normName(nz(title) + " " + nz(artist));
        String[] words = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        int hit = 0, n = 0;
        for (String w : words) { String k = YouTubeMusic.normName(w); if (k.isEmpty()) continue; n++; if (all.contains(k)) hit++; }
        if (n > 1) s = Math.max(s, 1.6 * hit / n - 0.2);
        return s;
    }

    // ------------------------------------------------------------------ ranking

    /** Same recording whatever the listing: title without brackets of credit, first artist, length to a few seconds. */
    private static boolean sameSong(Widgets.Item a, Widgets.Item b) {
        if (a.track == null || b.track == null) return false;
        long da = a.track.durationGuessed ? 0 : a.track.duration, db = b.track.durationGuessed ? 0 : b.track.duration;
        if (da <= 0 || db <= 0 || Math.abs(da - db) > 2500) return false;
        String ta = bare(a.track.name), tb = bare(b.track.name);
        if (!ta.equals(tb) || ta.isEmpty()) return false;
        for (String x : YouTubeMusic.splitArtists(a.track.artist)) for (String y : YouTubeMusic.splitArtists(b.track.artist))
            if (!YouTubeMusic.normName(x).isEmpty() && YouTubeMusic.normName(x).equals(YouTubeMusic.normName(y))) return true;
        // the same recording credited to a unit and to a member has all but the same play count
        return a.plays > 100_000 && b.plays > 100_000 && Math.abs(a.plays - b.plays) < 0.02 * Math.max(a.plays, b.plays);
    }

    /** {@code it} in {@code list}: itself, or else the first song of the same name by the same artist; null: not there. */
    static Widgets.Item listed(List<Widgets.Item> list, Widgets.Item it) {
        for (Widgets.Item x : list) if (it.id.equals(x.id)) return x;
        for (Widgets.Item x : list) if (sameName(x, it)) return x;
        return null;
    }

    /** Both are songs of one name by one artist, {@code x} no live or other version unless {@code it} is. */
    static boolean sameName(Widgets.Item x, Widgets.Item it) {
        return x.track != null && it.track != null && bare(x.track.name).equals(bare(it.track.name))
                && sharesArtist(x.track.artist, it.track.artist) && !unwantedVariant(x.track.name, "", it.track.name.toLowerCase(Locale.ROOT));
    }

    private static String bare(String title) {
        return YouTubeMusic.normName(PARENS.matcher(FEAT.matcher(nz(title)).replaceAll("")).replaceAll(" "));
    }

    /** How the songs came in: position in the songs-only search, in the general search, and as its top card. */
    static final class Engine {
        final Map<String, Integer> songs = new HashMap<>(), general = new HashMap<>();
        Widgets.Item top;
        /** A search for classical music: "piano" and "orchestra" are then no arrangements of something else. */
        boolean classical;
        /** The best known songs of that name in a public catalogue (Deezer), best first. */
        List<RadioDigging.CanonicalHint> hints = new ArrayList<>();
        /** Songs offered while typing this very text, best first: what most people who type it want. */
        final Map<String, Integer> suggested = new HashMap<>();
    }

    /** Listening affinity 0…1 of a song (id, or title and artist); replaced in tests. */
    interface Affinity { double of(Player.Track t); }

    static double score(String query, Widgets.Item it, Engine e, Affinity mine) {
        Player.Track t = it.track;
        String title = t != null && t.name != null ? t.name : nz(it.title), artist = t != null && t.artist != null ? t.artist : nz(it.subtitle);
        String low = query.toLowerCase(Locale.ROOT);
        double s = 0;
        Integer rs = e.songs.get(it.id), rg = e.general.get(it.id);
        if (rs != null) s += 3.0 / (1 + 0.35 * rs);
        if (rg != null) s += 1.0 / (1 + 0.35 * rg);
        Integer sg = e.suggested.get(it.id);
        if (sg != null && textMatch(query, title, artist) >= 2) s += 4.0 / (1 + 0.8 * sg);
        if (e.top != null) {
            Player.Track tt = e.top.track;
            if (it.id != null && it.id.equals(e.top.id)) s += 2.5;
            // the top card is often the music video: what it says counts for the song itself
            else if (tt != null && sharesArtist(artist, tt.artist)) s += bare(title).equals(bare(tt.name)) ? 2.2 : 0.4;
            else if ("ytm_artist".equals(e.top.type) && sharesArtist(artist, e.top.title)) s += 1.5;
        }
        double match = textMatch(query, title, artist);
        s += match;
        if (it.plays > 0) {
            double hit = Math.max(-2.0, Math.min(2.2, 0.55 * (Math.log10(it.plays) - 5)));
            // fame tells namesakes apart; a famous song of another name is no better an answer for being famous
            // (unless the search itself puts it on top: "아파트" → APT.)
            double by = Math.max(rs != null && rs < 2 ? 0.85 : 0.2, Math.min(1, match / 1.5));
            s += hit > 0 ? hit * by : hit;
        }
        if (e.classical) {
            boolean real = t != null ? RadioDigging.isClassicalTrack(t, null) : RadioDigging.isClassicalText(title + " " + artist, null);
            s += real ? 1.2 : -2.5;
            if (RadioDigging.hasClutterWord((title + " " + artist).toLowerCase(Locale.ROOT), true) && !RadioDigging.hasClutterWord(low, true)) s -= 2.5;
        } else if (unwantedVariant(title, artist, low)) s -= 2.5;
        for (int i = 0; i < e.hints.size(); i++) {
            RadioDigging.CanonicalHint h = e.hints.get(i);
            if (h.normTitle.isEmpty() || !bare(title).equals(h.normTitle) || !sharesArtist(artist, h.artist)) continue;
            s += i == 0 ? 0.8 : 0.4;
            break;
        }
        if (mine != null && t != null) s += 2.0 * Math.max(0, Math.min(1, mine.of(t)));
        return s;
    }

    private static boolean sharesArtist(String a, String b) {
        Set<String> x = new HashSet<>();
        for (String p : YouTubeMusic.splitArtists(a)) x.add(YouTubeMusic.normName(p));
        x.remove("");
        for (String p : YouTubeMusic.splitArtists(b)) if (x.contains(YouTubeMusic.normName(p))) return true;
        return false;
    }

    /** Sorts {@code list} best first and drops repeated listings of one recording (keeping the best placed). */
    static void rank(String query, List<Widgets.Item> list, Engine e, Affinity mine) {
        if (query == null || list == null || list.size() < 2) return;
        final Map<Widgets.Item, Double> sc = new IdentityHashMap<>();
        for (Widgets.Item it : list) sc.put(it, score(query, it, e, mine));
        List<Widgets.Item> sorted = new ArrayList<>(list);
        sorted.sort((a, b) -> Double.compare(sc.get(b), sc.get(a)));
        List<Widgets.Item> out = new ArrayList<>();
        for (Widgets.Item it : sorted) {
            boolean dup = false;
            for (int i = 0; i < out.size() && !dup; i++) {
                if (!sameSong(out.get(i), it)) continue;
                dup = true;
                // a clean edit, with the swearing cut out of the sound, never stands in for the song itself
                if (it.explicit && !out.get(i).explicit) out.set(i, it);
            }
            if (!dup) out.add(it);
        }
        // a title alone is typed and the first song is all but unknown next to a namesake people do ask for
        Widgets.Item first = out.get(0), famous = null;
        if (first.track != null && !e.classical && (mine == null || mine.of(first.track) <= 0)) for (Widgets.Item it : out) {
            if (it.track == null || !e.suggested.containsKey(it.id) || it.plays < 50 * Math.max(first.plays, 100_000L)) continue;
            if (textMatch(query, it.track.name, "") < 2.4 || unwantedVariant(it.track.name, it.track.artist, query.toLowerCase(Locale.ROOT))) continue;
            if (withoutArtist(YouTubeMusic.normName(query), first.track.artist) == null && (famous == null || it.plays > famous.plays)) famous = it;
        }
        if (famous != null) { out.remove(famous); out.add(0, famous); }
        list.clear();
        list.addAll(out);
    }

    /** Ranks a list on its own (a further page of results): its own order stands in for the engine's. */
    static void rank(String query, List<Widgets.Item> list) {
        Engine e = new Engine();
        if (list != null) for (int i = 0; i < list.size(); i++) if (list.get(i).id != null) e.songs.put(list.get(i).id, i);
        rank(query, list, e, null);
    }

    /**
     * The item to show as "top result". YouTube Music's own card, except that a music video or an album of the very name
     * typed gives way to the song: a song search should open with the song.
     */
    static Widgets.Item topResult(String query, Widgets.Item top, Widgets.Item best) {
        if (best == null || best.track == null) return top;
        if (top == null) return textMatch(query, best.track.name, best.track.artist) >= 2 ? best : null;
        if ("ytm_artist".equals(top.type)) return top;
        if (top.track != null) return top.id.equals(best.id) || (sharesArtist(top.track.artist, best.track.artist) && bare(top.track.name).equals(bare(best.track.name)))
                || textMatch(query, best.track.name, best.track.artist) >= 1.3 ? best : top;
        boolean album = "ytm_album".equals(top.type);
        return album && textMatch(query, best.track.name, best.track.artist) >= 2 && best.plays >= 100_000 ? best : top;
    }
}
