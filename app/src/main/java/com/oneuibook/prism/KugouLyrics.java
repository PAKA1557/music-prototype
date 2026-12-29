package com.oneuibook.prism;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Inflater;

/** Kugou's lyrics: every word with its start and length, for many Korean songs no other source times that closely. */
final class KugouLyrics {
    private KugouLyrics() {}

    private static final ExecutorService IO = Executors.newCachedThreadPool();
    private static final byte[] KEY = {'@', 'G', 'a', 'w', '^', '2', 't', 'G', 'Q', '6', '1', '-', (byte) 0xCE, (byte) 0xD2, 'n', 'i'};
    private static final Pattern LINE = Pattern.compile("^\\[(\\d+),(\\d+)](.*)$");
    private static final Pattern WORD = Pattern.compile("<(\\d+),(\\d+),\\d+>([^<]*)");
    private static final Pattern TITLE = Pattern.compile("(?m)^\\[ti:(.*)]\\s*$"), OFFSET = Pattern.compile("(?m)^\\[offset:\\s*([+-]?\\d+)\\s*]");
    /** Longer or shorter by more than this is another recording. */
    private static final long LENGTH_MS = 3000L;

    private static final Pattern FEAT = Pattern.compile("(?i)[(\\[]\\s*(?:feat\\.?|ft\\.?|with)\\s+([^)\\]]+)[)\\]]");
    private static final Pattern PAREN = Pattern.compile("^(.+?)\\s*\\(([^()]+)\\)$"), HANGUL_THEN_LATIN = Pattern.compile("^(.*[가-힣])\\s+([A-Za-z][\\p{ASCII}]*)$");

    /**
     * Other spellings to look under when the first ones find nothing: it wants the letters just as it has them, all the
     * singers of a duet ("Don Toliver、Doja Cat"), and one or both names of a song with two ("사계 (Four Seasons)").
     */
    static List<String> spellings(Collection<String> names, String title, String fullTitle) {
        java.util.Set<String> who = new java.util.LinkedHashSet<>(), what = new java.util.LinkedHashSet<>(), out = new java.util.LinkedHashSet<>();
        List<String> all = new ArrayList<>(names);
        Matcher f = FEAT.matcher(fullTitle == null ? "" : fullTitle);
        if (!all.isEmpty() && f.find()) who.add(all.get(0) + "、" + f.group(1).trim().replaceAll("\\s*(?:,|&)\\s*", "、"));
        if (all.size() > 1) who.add(all.get(0) + "、" + all.get(1));
        for (String n : all) {
            who.add(n);
            if (n.matches("[A-Z]{4,}")) who.add(n.charAt(0) + n.substring(1).toLowerCase(java.util.Locale.ROOT));       // JANNABI, Jannabi
            else if (n.matches("[A-Z][a-z]{3,}")) who.add(n.toUpperCase(java.util.Locale.ROOT));                          // Davichi, DAVICHI
        }
        what.add(title);
        Matcher m = PAREN.matcher(title);
        if (!m.matches()) m = HANGUL_THEN_LATIN.matcher(title);
        if (m.matches()) {
            String a = m.group(1).trim(), b = m.group(2).trim();
            what.add(a); what.add(b); what.add(a + " (" + b + ")"); what.add(b + " (" + a + ")");
        }
        for (String t : what) for (String n : who) if (out.size() < 16) out.add(n + " - " + t);
        return new ArrayList<>(out);
    }

    /**
     * The lyrics of the recording closest in length, or null. {@code names}: the singer under every name known;
     * {@code fullTitle}: as listed, to tell a live or an instrumental version from the song; {@code fits}: whether these
     * are the words wanted (null: any will do). When none fits, the closest listed under the title is returned all the same.
     */
    static Lyrics.Result find(Collection<String> names, String title, String fullTitle, long durMs, java.util.function.Predicate<Lyrics.Result> fits) {
        if (title == null || title.isEmpty() || durMs <= 0) return null;
        final long until = System.currentTimeMillis() + 9_000L;
        java.util.Set<String> first = new java.util.LinkedHashSet<>();
        for (String n : names) first.add(n + " - " + title);
        // by the singer's name as Kugou has it ("东方神起", "BTS (防弹少年团)"), asked meanwhile
        Future<List<JSONObject>> listed = IO.submit(() -> songs(names, title, fullTitle, durMs, fits != null, until));
        java.util.Set<String> seen = new java.util.HashSet<>();
        Lyrics.Result any = null;
        // the other ways too when what the first one finds is a live, a remix or the Japanese version
        for (int round = 0; round < 3; round++) {
            if (System.currentTimeMillis() >= until) break;
            List<JSONObject> found = new ArrayList<>();
            if (round == 1) try { found = listed.get(Math.max(1, until - System.currentTimeMillis()), TimeUnit.MILLISECONDS); } catch (Exception ignored) {}
            else {
                List<String> keys = new ArrayList<>(first);
                if (round > 0) { keys = spellings(names, title, fullTitle); keys.removeAll(first); }
                if (!keys.isEmpty()) found = search(keys, fullTitle, durMs, until);
            }
            found.removeIf(o -> !seen.add(o.optString("id")));
            // the Japanese version can be the closer one in length (뚜두뚜두)
            for (int i = 0; i < Math.min(6, found.size()) && (i == 0 || fits != null) && System.currentTimeMillis() < until; i += 3) {
                for (Lyrics.Result r : download(found.subList(i, Math.min(i + 3, found.size())), fullTitle, durMs, until)) {
                    if (fits == null || fits.test(r)) return r;
                    // (what only the length speaks for is no answer)
                    if (any == null && round != 1) any = r;
                }
            }
        }
        return any;
    }

    private static final Pattern NOTE = Pattern.compile("\\s*[(\\[（【][^)\\]）】]*[)\\]）】]");

    /**
     * The lyrics of the songs Kugou's own search finds. It knows singers by other names than ours, so with
     * {@code checked} (the words are compared afterwards) every song of this length will do, those of this title first;
     * otherwise only this title by a singer of one of these names.
     */
    private static List<JSONObject> songs(Collection<String> names, String title, String fullTitle, long durMs, boolean checked, long until) throws Exception {
        String who = names.isEmpty() ? "" : names.iterator().next(), what = NOTE.matcher(title).replaceAll("").trim();
        if (what.isEmpty()) what = title;
        String s = Lyrics.webText("https://mobileservice.kugou.com/api/v3/search/song?format=json&page=1&pagesize=12&keyword="
                + Spotify.enc((NOTE.matcher(who).replaceAll("").trim() + " " + what).trim()), 5000);
        JSONObject data = s == null ? null : new JSONObject(s).optJSONObject("data");
        JSONArray info = data == null ? null : data.optJSONArray("info");
        List<JSONObject> same = new ArrayList<>(), others = new ArrayList<>();
        String want = Lyrics.norm(what);
        for (int i = 0; info != null && i < info.length(); i++) {
            JSONObject o = info.optJSONObject(i);
            if (o == null || Math.abs(o.optLong("duration") * 1000L - durMs) > LENGTH_MS + 500L || o.optString("hash").isEmpty()) continue;
            String name = o.optString("songname"), n = Lyrics.norm(name);
            if (Lyrics.isVersionMismatch(fullTitle, name)) continue;
            boolean titled = !want.isEmpty() && !n.isEmpty() && (n.contains(want) || want.contains(n)), sung = false;
            for (String x : names) sung |= !Lyrics.norm(x).isEmpty() && Lyrics.norm(o.optString("singername")).contains(Lyrics.norm(x));
            if (titled && (checked || sung)) same.add(o);
            else if (checked) others.add(o);
        }
        same.addAll(others);
        List<Future<List<JSONObject>>> asked = new ArrayList<>();
        for (JSONObject o : same.subList(0, Math.min(4, same.size())))
            asked.add(IO.submit(() -> search(java.util.Collections.singletonList(o.optString("singername") + " - " + o.optString("songname")), fullTitle, durMs, until, o.optString("hash"))));
        // two of each song: they are mostly the same file under several numbers
        List<List<JSONObject>> lists = new ArrayList<>();
        for (Future<List<JSONObject>> f : asked) try { lists.add(f.get(Math.max(1, until - System.currentTimeMillis()), TimeUnit.MILLISECONDS)); } catch (Exception ignored) {}
        List<JSONObject> out = new ArrayList<>();
        for (int k = 0; k < 2; k++) for (List<JSONObject> l : lists) if (l.size() > k) out.add(l.get(k));
        return out;
    }

    private static List<Lyrics.Result> download(List<JSONObject> found, String fullTitle, long durMs, long until) {
        List<Future<Lyrics.Result>> got = new ArrayList<>();
        for (JSONObject o : found) got.add(IO.submit(() -> {
            String s = Lyrics.webText("https://lyrics.kugou.com/download?ver=1&client=pc&id=" + Spotify.enc(o.optString("id"))
                    + "&accesskey=" + Spotify.enc(o.optString("accesskey")) + "&fmt=krc&charset=utf8", 5000);
            Lyrics.Result r = s == null ? null : parse(open(Base64.decode(new JSONObject(s).optString("content"), Base64.DEFAULT)), fullTitle, o);
            if (r != null) r.off = off(o, durMs);
            return r;
        }));
        List<Lyrics.Result> out = new ArrayList<>();
        for (Future<Lyrics.Result> f : got) {
            try {
                Lyrics.Result r = f.get(Math.max(1, until - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
                if (r != null) out.add(r);
            } catch (Exception ignored) {}
        }
        return out;
    }

    /** What is listed under any of {@code keys} at this length, closest first. */
    private static List<JSONObject> search(Collection<String> keys, String fullTitle, long durMs, long until) { return search(keys, fullTitle, durMs, until, ""); }

    private static List<JSONObject> search(Collection<String> keys, String fullTitle, long durMs, long until, String hash) {
        List<Future<JSONArray>> asked = new ArrayList<>();
        for (String k : keys) asked.add(IO.submit(() -> {
            String s = Lyrics.webText("https://krcs.kugou.com/search?ver=1&man=yes&client=mobi&keyword=" + Spotify.enc(k) + "&duration=" + durMs + (hash.isEmpty() ? "" : "&hash=" + hash), 4000);
            return s == null ? null : new JSONObject(s).optJSONArray("candidates");
        }));
        List<JSONObject> found = new ArrayList<>();
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (Future<JSONArray> f : asked) {
            JSONArray a = null;
            try { a = f.get(Math.max(1, until - System.currentTimeMillis()), TimeUnit.MILLISECONDS); } catch (Exception ignored) {}
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null || off(o, durMs) > LENGTH_MS || Lyrics.isVersionMismatch(fullTitle, o.optString("song")) || !ids.add(o.optString("id"))) continue;
                found.add(o);
            }
        }
        found.sort((x, y) -> Long.compare(off(x, durMs) / 500, off(y, durMs) / 500));     // near enough alike: Kugou's own order
        return found;
    }

    private static long off(JSONObject o, long durMs) { return Math.abs(o.optLong("duration", 0) - durMs); }

    /** A .krc file: "krc1", then the text, deflated and XORed. Null when it is something else. */
    static String open(byte[] file) throws Exception {
        if (file.length < 5 || file[0] != 'k' || file[1] != 'r' || file[2] != 'c' || file[3] != '1') return null;
        byte[] in = new byte[file.length - 4];
        for (int i = 0; i < in.length; i++) in[i] = (byte) (file[i + 4] ^ KEY[i % KEY.length]);
        Inflater z = new Inflater();
        try {
            z.setInput(in);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            while (!z.finished() && out.size() < 4_000_000) {
                int n = z.inflate(buf);
                if (n == 0 && (z.needsInput() || z.needsDictionary())) break;
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally { z.end(); }
    }

    /** "[start,length]&lt;offset,length,0&gt;word…" lines; null for another version than {@code fullTitle}, or without words. */
    static Lyrics.Result parse(String krc, String fullTitle) {
        return parse(krc, fullTitle, null);
    }

    private static Lyrics.Result parse(String krc, String fullTitle, JSONObject candidate) {
        if (krc == null) return null;
        krc = krc.replace("\r", "").replace("\uFEFF", "");
        Matcher ti = TITLE.matcher(krc);
        if (ti.find() && (Lyrics.isVersionMismatch(fullTitle, ti.group(1)) || (ti.group(1).contains("伴奏") && !fullTitle.contains("伴奏")))) return null;
        Matcher om = OFFSET.matcher(krc);
        long shift = 0;
        try { if (om.find()) shift = -Long.parseLong(om.group(1)); } catch (NumberFormatException ignored) {}
        Lyrics.Result r = new Lyrics.Result();
        for (String raw : krc.split("\n")) {
            Matcher l = LINE.matcher(raw.trim());
            if (!l.matches()) continue;
            long start = Long.parseLong(l.group(1)) + shift;
            List<Lyrics.Word> words = new ArrayList<>();
            StringBuilder text = new StringBuilder();
            Matcher w = WORD.matcher(l.group(3));
            while (w.find()) {
                if (w.group(3).isEmpty()) continue;
                words.add(new Lyrics.Word(Math.max(0, start + Long.parseLong(w.group(1))), Math.max(1, Long.parseLong(w.group(2))), w.group(3)));
                text.append(w.group(3));
            }
            if (text.toString().trim().isEmpty()) continue;
            Lyrics.Word z = words.get(words.size() - 1);
            r.lines.add(new Lyrics.Line(Math.max(0, start), Math.max(1, z.start + z.duration), text.toString().trim(), words));
        }
        r.lines.sort((a, b) -> Long.compare(a.time, b.time));
        r.synced = true;
        r.source = "Kugou";
        LyricHeader header = new LyricHeader(fullTitle, "", r.source);
        header.addTags(krc);
        if (candidate != null) {
            header.addArtist(candidate.optString("singer"));
            header.addTitle(candidate.optString("song"));
        }
        r = Lyrics.stripCredits(r, fullTitle, "", header);
        return r == null || r.lines.size() < 3 ? null : r;
    }
}
