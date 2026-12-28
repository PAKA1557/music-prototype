package com.oneuibook.prism;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Timing inside lyrics: how far a line has been sung at a given moment, and moving one source's word timing onto
 * another source's lines.
 */
final class LyricSync {
    private LyricSync() {}

    // ------------------------------------------------------------------ how far a line has been sung

    /**
     * Characters of {@code line.text} sung at {@code pos} (fractional). Uses the word timing when there is one,
     * otherwise a guess from the text: syllable by syllable, resting at commas, holding the last syllable, and done a
     * breath before {@code next} (start of the following line, or ≤ 0).
     */
    static float charsSung(Lyrics.Line line, long next, long pos) {
        String text = line.text;
        int n = text.length();
        if (n == 0) return 0f;
        if (line.words != null && !line.words.isEmpty()) {
            float done = 0f;
            int from = 0;
            for (Lyrics.Word w : line.words) {
                String t = w.text.trim();
                if (t.isEmpty()) continue;
                int at = text.indexOf(t, from);
                int end = Math.min(n, (at < 0 ? from : at) + t.length());
                from = end;
                if (pos >= w.start + w.duration) { done = end; continue; }
                if (pos > w.start) done += (end - done) * (pos - w.start) / (float) w.duration;
                return Math.min(n, done);
            }
            return pos >= line.time ? n : 0f;
        }
        long end = line.endTime > line.time ? line.endTime : (next > line.time ? next : line.time + 4000L);
        if (next > line.time && end >= next) end = next - (next - line.time) / 100;
        float p = (pos - line.time) / (float) Math.max(250L, end - line.time);
        if (p <= 0) return 0f;
        if (p >= 1) return n;
        float[] w = weights(text);
        float sum = 0;
        for (float x : w) sum += x;
        float want = p * sum;
        for (int i = 0; i < n; i++) {
            if (want < w[i]) return i + want / w[i];
            want -= w[i];
        }
        return n;
    }

    private static boolean kana(char c) { return c >= 0x3040 && c <= 0x30FF; }
    private static boolean han(char c) { return c >= 0x4E00 && c <= 0x9FFF; }
    private static boolean cjk(char c) { return kana(c) || han(c) || (c >= 0xAC00 && c <= 0xD7A3); }

    private static final String SMALL_KANA = "ゃゅょャュョぁぃぅぇぉァィゥェォ", PAUSES = ",，、.…;!?~";

    /**
     * Roughly how long each character takes to sing. The numbers were fitted to about eighty songs (Korean, Japanese,
     * English) whose word timing is known. Guessed words are still 0.38 s off on average (0.44 s when the fill simply
     * ran evenly): held notes and pauses inside a line can't be read from the text.
     */
    static float[] weights(String s) {
        int n = s.length();
        float[] w = new float[n];
        boolean japanese = false;
        for (int i = 0; i < n; i++) if (kana(s.charAt(i))) japanese = true;
        int from = -1, last = -1;       // the last syllable
        for (int i = 0; i < n; ) {
            char c = s.charAt(i);
            if (cjk(c)) {
                w[i] = SMALL_KANA.indexOf(c) >= 0 ? 0.38f : (kana(c) ? 0.95f : (han(c) && japanese ? 1.55f : 0.8f));
                from = last = i++;
            } else if (Character.isLetter(c)) {
                int e = i;
                while (e < n && (Character.isLetter(s.charAt(e)) || s.charAt(e) == '\'' || s.charAt(e) == '’') && !cjk(s.charAt(e))) e++;
                float each = 0.18f + 0.48f * Lyrics.syllables(s.substring(i, e)) / (e - i);
                for (int k = i; k < e; k++) w[k] = each;
                last = e - 1;
                from = Math.max(i, e - 3);
                i = e;
            } else {
                if (Character.isDigit(c)) { w[i] = 1.5f; from = last = i; }
                else if (PAUSES.indexOf(c) >= 0 && (i == 0 || PAUSES.indexOf(s.charAt(i - 1)) < 0)) w[i] = 1.25f;
                i++;
            }
        }
        if (last < 0) { Arrays.fill(w, 1f); return w; }
        for (int i = last + 1; i < n; i++) w[i] = 0f;                               // nothing to wait for any more
        for (int i = from; i <= last; i++) w[i] += 1.55f / (last - from + 1);       // the last syllable is held
        return w;
    }

    // ------------------------------------------------------------------ word timing from another source

    /** One character that is sung, with its line (line-timed side) or its time (word-timed side). */
    private static final class Chars {
        char[] c = new char[256];
        int[] line = new int[256], index = new int[256];
        long[] from = new long[256], to = new long[256];
        int n;
        void add(char ch, int l, int i, long f, long t) {
            if (n == c.length) {
                int m = n * 2;
                c = Arrays.copyOf(c, m); line = Arrays.copyOf(line, m); index = Arrays.copyOf(index, m);
                from = Arrays.copyOf(from, m); to = Arrays.copyOf(to, m);
            }
            c[n] = Character.toLowerCase(ch); line[n] = l; index[n] = i; from[n] = f; to[n] = t; n++;
        }
    }

    /**
     * {@code lines} (whose line starts fit this recording) with the word timing of {@code words}, the same lyrics from
     * another source. The two may split lines differently and be off by a different amount in different parts of the
     * song (another edit, a longer interlude): the whole texts are matched letter by letter, and each line's words are
     * moved by what that part of the song is off by. Lines without a counterpart stay line-timed. Null when too little
     * matches for them to be the same lyrics.
     */
    static Lyrics.Result graft(Lyrics.Result lines, Lyrics.Result words) {
        Chars a = new Chars(), b = new Chars();
        int n = lines.lines.size();
        int[] letters = new int[n];
        for (int i = 0; i < n; i++) {
            String s = lines.lines.get(i).text;
            for (int k = 0; k < s.length(); k++) if (Character.isLetterOrDigit(s.charAt(k))) { a.add(s.charAt(k), i, k, 0, 0); letters[i]++; }
        }
        for (Lyrics.Line l : words.lines) {
            if (l.words == null) continue;
            for (Lyrics.Word w : l.words) {
                int m = 0, j = 0;
                for (int k = 0; k < w.text.length(); k++) if (Character.isLetterOrDigit(w.text.charAt(k))) m++;
                for (int k = 0; k < w.text.length(); k++) if (Character.isLetterOrDigit(w.text.charAt(k))) {
                    b.add(w.text.charAt(k), 0, k, w.start + w.duration * j / m, w.start + w.duration * (j + 1) / m);
                    j++;
                }
            }
        }
        if (a.n < 8 || b.n < 8 || (long) a.n * b.n > 24_000_000L) return null;
        int[] match = align(a, b);

        long[][] at = new long[n][];        // per line: from/to of each character of its text (−1 unknown)
        long[] first = new long[n], delta = new long[n];
        boolean[] ok = new boolean[n];
        for (int x = 0; x < a.n; ) {
            int i = a.line[x], y = x, hits = 0;
            Lyrics.Line l = lines.lines.get(i);
            long[] t = new long[l.text.length() * 2];
            Arrays.fill(t, -1);
            long lo = Long.MAX_VALUE, hi = -1;
            while (y < a.n && a.line[y] == i) {
                int m = match[y];
                if (m >= 0) {
                    hits++;
                    t[a.index[y] * 2] = b.from[m]; t[a.index[y] * 2 + 1] = b.to[m];
                    lo = Math.min(lo, b.from[m]); hi = Math.max(hi, b.to[m]);
                }
                y++;
            }
            // letters picked up from all over the song are no match
            long room = Math.max(9_000L, letters[i] * 900L);
            if (hits >= 0.7f * letters[i] && hits > 0 && hi - lo <= room) {
                ok[i] = true;
                at[i] = t;
                // where the line would start were its first letters matched too
                int lead = 0;
                while (lead < l.text.length() && t[lead * 2] < 0) lead++;
                int missed = 0;
                for (int k = 0; k < lead; k++) if (Character.isLetterOrDigit(l.text.charAt(k))) missed++;
                first[i] = lo - missed * (hi - lo) / Math.max(1, hits);
                delta[i] = l.time - first[i];
            }
            x = y;
        }
        int good = 0, all = 0;
        for (int i = 0; i < n; i++) if (letters[i] > 0) { all++; if (ok[i]) good++; }
        if (good < 3 || good < 0.6f * all) return null;

        Lyrics.Result out = new Lyrics.Result();
        out.synced = true;
        out.source = (words.source == null || words.source.isEmpty() ? "" : words.source + " · ") + lines.source;
        out.transEngine = lines.transEngine;
        for (int i = 0; i < n; i++) {
            Lyrics.Line l = lines.lines.get(i);
            if (!ok[i]) { out.lines.add(l); continue; }
            // line starts are typed by ear, a few tenths off: take what the lines around agree on, unless this line
            // really is elsewhere
            long d = delta[i], m = around(delta, ok, i);
            if (Math.abs(d - m) <= 700L) d = m;
            long next = i + 1 < n ? lines.lines.get(i + 1).time : Long.MAX_VALUE;
            if (i + 1 < n && ok[i + 1]) {
                long dn = delta[i + 1], mn = around(delta, ok, i + 1);
                next = first[i + 1] + (Math.abs(dn - mn) <= 700L ? mn : dn);
            }
            List<Lyrics.Word> ws = tokens(l.text, at[i], d, Math.max(0, first[i] + d), next);
            if (ws == null) { out.lines.add(l); continue; }
            long start = ws.get(0).start;
            Lyrics.Word z = ws.get(ws.size() - 1);
            out.lines.add(new Lyrics.Line(start, z.start + z.duration, l.text, l.trans, ws));
        }
        out.lines.sort((p, q) -> Long.compare(p.time, q.time));
        return out;
    }

    /** Median of the deltas of the matched lines near {@code i} (itself included). */
    private static long around(long[] delta, boolean[] ok, int i) {
        List<Long> v = new ArrayList<>();
        v.add(delta[i]);
        for (int k = i - 1, c = 0; k >= 0 && c < 3; k--) if (ok[k]) { v.add(delta[k]); c++; }
        for (int k = i + 1, c = 0; k < delta.length && c < 3; k++) if (ok[k]) { v.add(delta[k]); c++; }
        java.util.Collections.sort(v);
        return v.get(v.size() / 2);
    }

    /** The line cut at spaces (and between CJK characters), each piece with its time; pieces nothing matched share the gap. */
    private static List<Lyrics.Word> tokens(String s, long[] t, long d, long start, long next) {
        List<int[]> cut = new ArrayList<>();
        for (int i = 0; i < s.length(); ) {
            int e = i + 1;
            if (!cjk(s.charAt(i))) while (e < s.length() && !cjk(s.charAt(e)) && !Character.isWhitespace(s.charAt(e - 1))) e++;
            else while (e < s.length() && !Character.isLetterOrDigit(s.charAt(e))) e++;
            cut.add(new int[]{i, e});
            i = e;
        }
        int n = cut.size();
        long[] f = new long[n], g = new long[n];
        for (int k = 0; k < n; k++) {
            f[k] = -1; g[k] = -1;
            for (int i = cut.get(k)[0]; i < cut.get(k)[1]; i++) if (t[i * 2] >= 0) {
                if (f[k] < 0) f[k] = t[i * 2] + d;
                g[k] = t[i * 2 + 1] + d;
            }
        }
        long prev = start;
        for (int k = 0; k < n; k++) {
            if (f[k] >= 0) { f[k] = Math.max(prev, f[k]); g[k] = Math.max(f[k] + 1, g[k]); prev = g[k]; continue; }
            int e = k;
            while (e < n && f[e] < 0) e++;
            long to = e < n ? Math.max(prev, f[e]) : prev + 250L * (e - k);
            int chars = cut.get(e - 1)[1] - cut.get(k)[0], done = 0;
            for (int q = k; q < e; q++) {
                f[q] = prev + (to - prev) * done / chars;
                done += cut.get(q)[1] - cut.get(q)[0];
                g[q] = Math.max(f[q] + 1, prev + (to - prev) * done / chars);
            }
            prev = to;
            k = e - 1;
        }
        // the next line begins: whatever is left of this one is squeezed in before it
        long end = g[n - 1];
        if (end > next && next - f[0] >= 200L) {
            double r = (next - f[0]) / (double) (end - f[0]);
            if (r < 0.6) return null;           // not the same phrasing after all
            long f0 = f[0];
            for (int k = 0; k < n; k++) { f[k] = f0 + Math.round((f[k] - f0) * r); g[k] = f0 + Math.round((g[k] - f0) * r); }
        }
        List<Lyrics.Word> out = new ArrayList<>(n);
        for (int k = 0; k < n; k++) out.add(new Lyrics.Word(f[k], g[k] - f[k], s.substring(cut.get(k)[0], cut.get(k)[1])));
        return out;
    }

    /** Global alignment of the two letter streams: for each letter of {@code a} the equal letter of {@code b}, or −1. */
    private static int[] align(Chars a, Chars b) {
        int w = b.n + 1;
        byte[] dir = new byte[(a.n + 1) * w];           // 1 diagonal, 2 up (a only), 3 left (b only)
        int[] prev = new int[w], cur = new int[w];
        for (int j = 1; j < w; j++) { prev[j] = -j; dir[j] = 3; }
        for (int i = 1; i <= a.n; i++) {
            cur[0] = -i;
            dir[i * w] = 2;
            char c = a.c[i - 1];
            for (int j = 1; j < w; j++) {
                boolean eq = c == b.c[j - 1];
                // letters matched in a row count more: keeps a line's letters together
                int diag = prev[j - 1] + (eq ? (dir[(i - 1) * w + j - 1] == 1 && i > 1 && j > 1 && a.c[i - 2] == b.c[j - 2] ? 3 : 2) : -3);
                int up = prev[j] - 1, left = cur[j - 1] - 1;
                if (diag >= up && diag >= left) { cur[j] = diag; dir[i * w + j] = 1; }
                else if (up >= left) { cur[j] = up; dir[i * w + j] = 2; }
                else { cur[j] = left; dir[i * w + j] = 3; }
            }
            int[] x = prev; prev = cur; cur = x;
        }
        int[] out = new int[a.n];
        Arrays.fill(out, -1);
        for (int i = a.n, j = b.n; i > 0 || j > 0; ) {
            int d = dir[i * w + j];
            if (d == 1) { i--; j--; if (a.c[i] == b.c[j]) out[i] = j; }
            else if (d == 2) i--;
            else j--;
        }
        return out;
    }

    /** Of several timings of one recording, the one whose lines the most others put at the same moments. */
    static Lyrics.Result mostAgreed(List<Lyrics.Result> l) {
        Lyrics.Result best = l.get(0);
        double top = -1;
        for (Lyrics.Result a : l) {
            double sum = 0;
            for (Lyrics.Result b : l) if (a != b) {
                int hit = 0;
                for (Lyrics.Line x : a.lines) {
                    long near = Long.MAX_VALUE;
                    for (Lyrics.Line y : b.lines) near = Math.min(near, Math.abs(x.time - y.time));
                    if (near <= 350L) hit++;
                }
                // lines missing from one of them count against it
                sum += hit / (double) Math.max(a.lines.size(), b.lines.size());
            }
            if (sum > top + 1e-9) { top = sum; best = a; }
        }
        return best;
    }

    /**
     * YouTube Music's own times ({@code anchor}) are now and then all early or late, by up to half a second or more. Two
     * other sources that agree with each other, line after line, outvote them: the whole song is moved. Where the singing
     * stops, which YouTube Music never says, is taken over from {@code a} for lines it marks an end for.
     */
    static void settle(Lyrics.Result anchor, Lyrics.Result a, Lyrics.Result b) {
        long da = Lyrics.computeAlignmentDelta(anchor, a);
        if (da == Long.MIN_VALUE) return;
        long db = Lyrics.computeAlignmentDelta(anchor, b);
        long shift = 0;
        if (db != Long.MIN_VALUE && Math.abs(da - db) <= 200L && Math.abs(da) >= 220L && Math.abs(db) >= 220L
                && Math.abs(da) <= 1500L && Long.signum(da) == Long.signum(db)) shift = -(da + db) / 2;
        for (int i = 0; i < anchor.lines.size(); i++) {
            Lyrics.Line l = anchor.lines.get(i);
            long next = i + 1 < anchor.lines.size() ? anchor.lines.get(i + 1).time : Long.MAX_VALUE;
            Lyrics.Line n = new Lyrics.Line(Math.max(0, l.time + shift), l.endTime > 0 ? Math.max(1, l.endTime + shift) : 0, l.text, l.trans, l.words);
            n.explicitEnd = l.explicitEnd;
            if (!n.explicitEnd) for (int k = 0; k + 1 < a.lines.size(); k++) {
                Lyrics.Line x = a.lines.get(k), mark = a.lines.get(k + 1);
                long at = mark.time + da + shift;
                if (!mark.text.trim().isEmpty() || Math.abs(x.time + da - l.time) > 900L || !x.text.equalsIgnoreCase(l.text)) continue;
                if (at > n.time + 300L && at < next + shift) { n.endTime = at; n.explicitEnd = true; }
                break;
            }
            anchor.lines.set(i, n);
        }
    }

    /** Both start every line within {@code ms} of each other (same number of lines). */
    static boolean sameStarts(Lyrics.Result a, Lyrics.Result b, long ms) {
        if (a.lines.size() != b.lines.size()) return false;
        for (int i = 0; i < a.lines.size(); i++) if (Math.abs(a.lines.get(i).time - b.lines.get(i).time) > ms) return false;
        return true;
    }
}
