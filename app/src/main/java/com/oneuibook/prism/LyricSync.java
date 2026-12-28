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

    private static final long PREVIEW_MS = 80L;

    /** Scrolling can anticipate a cue even while the previous word is still being sung. */
    static int previewLine(List<Lyrics.Line> lines, long pos) {
        int i = -1;
        for (int k = 0; k < lines.size(); k++) if (lines.get(k).time <= pos + PREVIEW_MS) i = k;
        return i;
    }

    /** Leave the completed line visible for a frame before dimming it. A real cue takes priority. */
    static int activeLine(List<Lyrics.Line> lines, long pos, int preview) {
        int i = preview;
        while (i > 0 && lines.get(i).time > pos) {
            Lyrics.Line prev = lines.get(i - 1);
            if (prev.time <= pos && charsSung(prev, lines.get(i).time, pos - 16L) >= prev.text.length()) break;
            i--;
        }
        return i;
    }

    /** The display clock follows the recording until the very end. Ease into a small
     * lead inside the last syllable only, without changing stored timestamps. */
    private static long finishTail(long pos, long start, long end, long next, long tailMs) {
        if (next <= start || end > next || next - end >= PREVIEW_MS) return pos;
        long tail = Math.min(tailMs, Math.min(480L, (end - start) / 4));
        long lead = Math.min(PREVIEW_MS, (next - start) / 30) - (next - end);
        lead = Math.min(lead, tail / 6);
        if (lead <= 0 || pos <= end - tail) return pos;
        if (pos >= end - lead) return end;
        double t = (pos - (end - tail)) / (double) (tail - lead);
        return pos + Math.round(lead * t * t);
    }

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
            for (int k = 0; k < line.words.size(); k++) {
                Lyrics.Word w = line.words.get(k);
                String t = w.text.trim();
                if (t.isEmpty()) continue;
                int at = text.indexOf(t, from);
                int end = Math.min(n, (at < 0 ? from : at) + t.length());
                from = end;
                if (pos >= w.start + w.duration) { done = end; continue; }
                // Spaces before a word are not sung. Spending half an interjection on its
                // leading space makes a short syllable light up late.
                if (pos >= w.start) {
                    if (at > done && text.substring((int) done, at).trim().isEmpty()) done = at;
                    long shown = pos;
                    if (k == line.words.size() - 1) {
                        long tail = w.duration / Math.max(1, Lyrics.syllables(t));
                        shown = finishTail(pos, line.time, w.start + w.duration, next, tail);
                    }
                    done += (end - done) * (shown - w.start) / (float) w.duration;
                }
                return Math.min(n, done);
            }
            return pos >= line.time ? n : 0f;
        }
        long end = line.endTime > line.time ? line.endTime : (next > line.time ? next : line.time + 4000L);
        if (pos <= line.time) return 0f;
        if (pos >= end) return n;
        float[] w = weights(text);
        float sum = 0;
        for (float x : w) sum += x;
        int last = n - 1;
        while (last > 0 && w[last] == 0f) last--;
        long duration = end - line.time;
        long shown = finishTail(pos, line.time, end, next, (long) (duration * (w[last] / sum)));
        if (shown >= end) return n;
        float want = (shown - line.time) / (float) duration * sum;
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
                String word = s.substring(i, e);
                float each = 0.18f + 0.48f * Lyrics.syllables(word) / (e - i);
                if (i == 0 && e < n && ("I'm".equalsIgnoreCase(word) || "I’m".equalsIgnoreCase(word)
                        || "yeah".equalsIgnoreCase(word) || "ayy".equalsIgnoreCase(word))) each *= 0.75f;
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

    /** Reuse an identical chorus line only if the next cue confirms the same phrasing. */
    static void borrowRepeatedWords(Lyrics.Result r) {
        java.util.Map<String, Integer> timed = new java.util.HashMap<>();
        for (int i = 0; i + 1 < r.lines.size(); i++) {
            Lyrics.Line l = r.lines.get(i);
            if (l.words != null && l.words.size() >= 2 && l.text.length() >= 5) timed.put(l.text, i);
        }
        if (timed.isEmpty()) return;
        for (int i = 0; i + 1 < r.lines.size(); i++) {
            Lyrics.Line l = r.lines.get(i);
            if (l.explicitEnd || l.words != null) continue;
            Integer j = timed.get(l.text);
            if (j == null) continue;
            Lyrics.Line ref = r.lines.get(j), next = r.lines.get(i + 1), after = r.lines.get(j + 1);
            long gap = next.time - l.time;
            if (!after.text.equals(next.text) || Math.abs(gap - (after.time - ref.time)) > 150) continue;
            Lyrics.Word last = ref.words.get(ref.words.size() - 1);
            long span = last.start + last.duration - ref.time;
            if (span > gap || ref.words.get(0).start < ref.time) continue;
            r.lines.set(i, new Lyrics.Line(l.time, l.time + span, l.text, l.trans, moved(ref.words, l.time - ref.time, 0)));
        }
    }

    // ------------------------------------------------------------------ word timing from another source

    /** One character that is sung, with its line (line-timed side) or its time (word-timed side). */
    static final class Chars {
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
    static Lyrics.Result graft(Lyrics.Result lines, Lyrics.Result words) { return graft(lines, words, Long.MAX_VALUE); }

    /**
     * For {@code lines} timed to the very upload: words timed carelessly, half a second to and fro from line to line
     * (LOVE DIVE), are left out, being no better within a line. Well timed ones stay under 200 ms.
     */
    static Lyrics.Result graftExact(Lyrics.Result lines, Lyrics.Result words) { return graft(lines, words, 240L); }

    private static Lyrics.Result graft(Lyrics.Result lines, Lyrics.Result words, long maxStray) {
        if (lines == null || words == null) return null;
        Chars a = new Chars(), b = new Chars();
        int n = lines.lines.size();
        int[] letters = new int[n];
        for (int i = 0; i < n; i++) {
            String s = lines.lines.get(i).text;
            boolean[] side = backing(s);
            for (int k = 0; k < s.length(); k++) if (Character.isLetterOrDigit(s.charAt(k))) { a.add(s.charAt(k), i, k, 0, 0); if (!side[k]) letters[i]++; }
        }
        for (int q = 0; q < words.lines.size(); q++) {
            Lyrics.Line l = words.lines.get(q);
            if (l.words == null) continue;
            for (Lyrics.Word w : l.words) {
                int m = 0, j = 0;
                for (int k = 0; k < w.text.length(); k++) if (Character.isLetterOrDigit(w.text.charAt(k))) m++;
                for (int k = 0; k < w.text.length(); k++) if (Character.isLetterOrDigit(w.text.charAt(k))) {
                    b.add(w.text.charAt(k), q, k, w.start + w.duration * j / m, w.start + w.duration * (j + 1) / m);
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
            int from = -1;
            boolean oneLine = true;
            boolean[] side = backing(l.text);
            while (y < a.n && a.line[y] == i) {
                int m = match[y];
                if (m >= 0) {
                    if (!side[a.index[y]]) hits++;
                    if (from < 0) from = b.line[m];
                    oneLine &= from == b.line[m];
                    t[a.index[y] * 2] = b.from[m]; t[a.index[y] * 2 + 1] = b.to[m];
                    lo = Math.min(lo, b.from[m]); hi = Math.max(hi, b.to[m]);
                }
                y++;
            }
            // letters picked up from all over the song are no match; one line there may be held for as long as it likes
            long room = Math.max(9_000L, letters[i] * 900L);
            if (hits >= 0.7f * letters[i] && hits > 0 && (oneLine || hi - lo <= room)) {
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
        List<Long> stray = new ArrayList<>();
        for (int i = 0; i < n; i++) if (ok[i]) stray.add(Math.abs(delta[i] - around(delta, ok, i)));
        java.util.Collections.sort(stray);
        if (stray.get(stray.size() / 2) > maxStray) return null;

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
            d = localShift(d, m);
            long next = i + 1 < n ? lines.lines.get(i + 1).time : Long.MAX_VALUE;
            if (i + 1 < n && ok[i + 1]) {
                long dn = delta[i + 1], mn = around(delta, ok, i + 1);
                next = first[i + 1] + localShift(dn, mn);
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

    // Suppress small cue jitter, but never let nearby lines pull a good onset half a beat away.
    private static long localShift(long own, long median) {
        long diff = median - own;
        if (Math.abs(diff) > 700L) return own;
        return own + Math.max(-150L, Math.min(150L, diff));
    }

    private static final java.util.regex.Pattern BACKING = java.util.regex.Pattern.compile("\\([^)]*\\)|(?i)\\b(?:o+h+|a+h+|wo+a*h*|ye+a+h+|hey|uh+|mm+)\\b");

    /** Which letters are the choir's: "(ooh)", "Yeah" — one source writes them, the next leaves them out. All-choir lines count in full. */
    private static boolean[] backing(String s) {
        boolean[] b = new boolean[s.length()];
        java.util.regex.Matcher m = BACKING.matcher(s);
        while (m.find()) Arrays.fill(b, m.start(), m.end(), true);
        for (int k = 0; k < b.length; k++) if (!b[k] && Character.isLetterOrDigit(s.charAt(k))) return b;
        return new boolean[s.length()];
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
        // Never move the middle words to squeeze in an incompatible ending.
        // A held last note may spill over; if the last word itself cannot fit,
        // keep the recording's own line instead of speeding up the whole phrase.
        if (g[n - 1] > next) {
            if (next - f[n - 1] < 80L || next - f[0] < 0.6 * (g[n - 1] - f[0])) return null;
            g[n - 1] = next;
        }
        List<Lyrics.Word> out = new ArrayList<>(n);
        for (int k = 0; k < n; k++) out.add(new Lyrics.Word(f[k], g[k] - f[k], s.substring(cut.get(k)[0], cut.get(k)[1])));
        return out;
    }

    /** Global alignment of the two letter streams: for each letter of {@code a} the equal letter of {@code b}, or −1. */
    static int[] align(Chars a, Chars b) {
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
     * YouTube Music's own times ({@code anchor}) are now and then all early or late, by up to half a second or more. Other
     * sources that agree with each other, line after line, outvote them: the whole song is moved ({@link #vote}). Where the
     * singing stops, which YouTube Music never says, is taken over from {@code a} for lines it marks an end for.
     */
    static void settle(Lyrics.Result anchor, Lyrics.Result a, Lyrics.Result... others) {
        if (!anchor.synced || anchor.lines.isEmpty()) return;
        List<Lyrics.Result> heard = new ArrayList<>();
        List<Long> says = new ArrayList<>();
        long da = Lyrics.computeAlignmentDelta(anchor, a);
        // with two better ones to go by, one that comes now early, now late has no say (LOVE DIVE)
        int good = steady(anchor, a) ? 1 : 0;
        if (others != null) for (Lyrics.Result r : others) if (steady(anchor, r)) good++;
        if (da != Long.MIN_VALUE && (good < 2 || steady(anchor, a)) && !copied(anchor, a)) { heard.add(a); says.add(-da); }
        if (others != null) for (Lyrics.Result r : others) {
            long d = Lyrics.computeAlignmentDelta(anchor, r);
            if (d == Long.MIN_VALUE || (good >= 2 && !steady(anchor, r))) continue;
            boolean again = copied(anchor, r);         // the anchor's own file has nothing to add
            for (Lyrics.Result h : heard) again |= copied(h, r);
            if (!again) { heard.add(r); says.add(-d); }
        }
        List<Lyrics.Result> asked = new ArrayList<>();
        asked.add(a);
        if (others != null) asked.addAll(Arrays.asList(others));
        if (retime(anchor, asked)) return;
        long shift = vote(says);
        if (shift == 0 && says.size() > 1) {
            // all to the same side but far apart (서른 즈음에: 0.6 and 1.5 s): the one timed word by word was made to the sound
            long timed = 0;
            boolean oneSide = true;
            for (int i = 0; i < says.size(); i++) {
                long d = says.get(i);
                oneSide &= Math.abs(d) >= 220L && Long.signum(d) == Long.signum(says.get(0));
                if (timed == 0 && Math.abs(d) <= 1500L && voice(heard.get(i), asked)) timed = d;
            }
            if (oneSide) shift = timed;
        }
        if (da == Long.MIN_VALUE && shift == 0) return;
        for (int i = 0; i < anchor.lines.size(); i++) {
            Lyrics.Line l = anchor.lines.get(i);
            long next = i + 1 < anchor.lines.size() ? anchor.lines.get(i + 1).time : Long.MAX_VALUE;
            Lyrics.Line n = new Lyrics.Line(l.time == 0 ? 0 : Math.max(0, l.time + shift), l.endTime > 0 ? Math.max(1, l.endTime + shift) : 0, l.text, l.trans, moved(l.words, shift, 0));
            n.explicitEnd = l.explicitEnd;
            if (!n.explicitEnd && da != Long.MIN_VALUE) for (int k = 0; k + 1 < a.lines.size(); k++) {
                Lyrics.Line x = a.lines.get(k), mark = a.lines.get(k + 1);
                long at = mark.time + da + shift;
                if (!mark.text.trim().isEmpty() || Math.abs(x.time + da - l.time) > 900L || !x.text.equalsIgnoreCase(l.text)) continue;
                if (at > n.time + 300L && at < next + shift) { n.endTime = at; n.explicitEnd = true; }
                break;
            }
            anchor.lines.set(i, n);
        }
    }

    /** Nearly the same letters in the same order, wherever the lines are cut. */
    static boolean sameText(Lyrics.Result x, Lyrics.Result y) {
        Chars a = new Chars(), b = new Chars();
        for (Lyrics.Line l : x.lines) for (int k = 0; k < l.text.length(); k++) if (Character.isLetterOrDigit(l.text.charAt(k))) a.add(l.text.charAt(k), 0, k, 0, 0);
        for (Lyrics.Line l : y.lines) for (int k = 0; k < l.text.length(); k++) if (Character.isLetterOrDigit(l.text.charAt(k))) b.add(l.text.charAt(k), 0, k, 0, 0);
        if (a.n < 8 || b.n < 8 || (long) a.n * b.n > 24_000_000L) return false;
        int hits = 0;
        for (int m : align(a, b)) if (m >= 0) hits++;
        return hits >= 0.7 * Math.min(a.n, b.n) && hits >= 0.5 * Math.max(a.n, b.n);
    }

    /** The two are apart by the same time from line to line. */
    static boolean steady(Lyrics.Result anchor, Lyrics.Result r) {
        return Lyrics.computeAlignmentDelta(anchor, r, 300L) != Long.MIN_VALUE;
    }

    /** {@code r}, or a source {@code r} is a copy of, is timed word by word. */
    private static boolean voice(Lyrics.Result r, List<Lyrics.Result> asked) {
        if (Lyrics.wordCoverage(r) >= 0.6f) return true;
        for (Lyrics.Result x : asked) if (x != null && x != r && Lyrics.wordCoverage(x) >= 0.6f && copied(r, x)) return true;
        return false;
    }

    private static List<Lyrics.Word> moved(List<Lyrics.Word> words, double a, double b) {
        if (words == null) return null;
        List<Lyrics.Word> out = new ArrayList<>();
        for (Lyrics.Word w : words) out.add(new Lyrics.Word(Math.max(0, Math.round(w.start + a + b * w.start)), w.duration, w.text));
        return out;
    }

    /**
     * Times made for a pressing that runs a little slower or faster (Come and Get Your Love: 1 %) are right at first and
     * a second or two off at the end. When two sources made for a recording of just this length agree on that, the lines
     * are moved by more and more. A source of another length has no say: it may well be the other pressing.
     */
    private static boolean retime(Lyrics.Result anchor, List<Lyrics.Result> asked) {
        List<double[]> fits = new ArrayList<>();
        List<Long> off = new ArrayList<>();
        List<Lyrics.Result> heard = new ArrayList<>();
        for (Lyrics.Result r : asked) {
            if (r == null || !r.synced || r.off < 0 || r.off > 1500L) continue;
            boolean again = false;
            for (Lyrics.Result h : heard) again |= copied(h, r);
            double[] f = again ? null : drift(anchor, r);
            if (f != null) { heard.add(r); fits.add(f); off.add(r.off); }
        }
        long end = anchor.lines.get(anchor.lines.size() - 1).time;
        for (int i = 0; i < fits.size(); i++) for (int j = i + 1; j < fits.size(); j++) {
            double[] x = fits.get(i), y = fits.get(j);
            if (Math.abs(x[1]) * end < 1200 || Math.abs(y[1]) * end < 1200 || x[1] * y[1] < 0) continue;
            if (Math.abs(x[0] - y[0]) > 600 || Math.abs(x[0] + x[1] * end - y[0] - y[1] * end) > 600) continue;
            boolean denied = false;
            for (int k = 0; k < fits.size(); k++) if (k != i && k != j) denied |= Math.abs(fits.get(k)[1]) * end < 300 && off.get(k) <= Math.max(off.get(i), off.get(j)) + 300L;
            if (denied) continue;
            double a = (x[0] + y[0]) / 2, b = (x[1] + y[1]) / 2;
            for (int k = 0; k < anchor.lines.size(); k++) {
                Lyrics.Line l = anchor.lines.get(k);
                Lyrics.Line n = new Lyrics.Line(l.time == 0 ? 0 : Math.max(0, Math.round(l.time + a + b * l.time)),
                        l.endTime > 0 ? Math.max(1, Math.round(l.endTime + a + b * l.endTime)) : 0, l.text, l.trans, moved(l.words, a, b));
                n.explicitEnd = l.explicitEnd;
                anchor.lines.set(k, n);
            }
            return true;
        }
        return false;
    }

    /**
     * {@code r} against {@code anchor}: {ms at the start, ms more for each ms of song}; null when a straight line does not
     * describe it. The texts are matched letter by letter, as the two seldom split the lines alike.
     */
    static double[] drift(Lyrics.Result anchor, Lyrics.Result r) {
        Chars a = new Chars(), b = new Chars();
        for (int i = 0; i < anchor.lines.size(); i++) {
            String s = anchor.lines.get(i).text;
            for (int k = 0, m = 0; k < s.length(); k++) if (Character.isLetterOrDigit(s.charAt(k))) a.add(s.charAt(k), i, m++, 0, 0);
        }
        for (Lyrics.Line l : r.lines) {
            boolean first = true;
            if (l.words == null) {
                for (int k = 0; k < l.text.length(); k++) if (Character.isLetterOrDigit(l.text.charAt(k))) { b.add(l.text.charAt(k), 0, 0, first ? l.time : -1, 0); first = false; }
            } else for (Lyrics.Word w : l.words) {
                first = true;
                for (int k = 0; k < w.text.length(); k++) if (Character.isLetterOrDigit(w.text.charAt(k))) { b.add(w.text.charAt(k), 0, 0, first ? w.start : -1, 0); first = false; }
            }
        }
        if (a.n < 8 || b.n < 8 || (long) a.n * b.n > 24_000_000L) return null;
        int[] match = align(a, b);
        List<long[]> at = new ArrayList<>();
        for (int x = 0; x + 2 < a.n; x++) {
            int m = match[x];
            if (a.index[x] != 0 || m < 0 || b.from[m] < 0 || match[x + 1] != m + 1 || match[x + 2] != m + 2) continue;
            long t = anchor.lines.get(a.line[x]).time;
            if (Math.abs(b.from[m] - t) <= 5_000L) at.add(new long[]{t, b.from[m] - t});
        }
        if (at.size() < 10) return null;
        List<Double> slopes = new ArrayList<>();
        for (int i = 0; i < at.size(); i++) for (int j = i + 1; j < at.size(); j++)
            if (at.get(j)[0] - at.get(i)[0] >= 20_000L) slopes.add((at.get(j)[1] - at.get(i)[1]) / (double) (at.get(j)[0] - at.get(i)[0]));
        if (slopes.size() < 20) return null;
        java.util.Collections.sort(slopes);
        double slope = slopes.get(slopes.size() / 2);
        List<Double> v = new ArrayList<>();
        for (long[] p : at) v.add(p[1] - slope * p[0]);
        java.util.Collections.sort(v);
        double start = v.get(v.size() / 2);
        for (int i = 0; i < v.size(); i++) v.set(i, Math.abs(v.get(i) - start));
        java.util.Collections.sort(v);
        return v.get(v.size() * 3 / 4) > 450 || Math.abs(slope) > 0.03 ? null : new double[]{start, slope};
    }

    /** How far to move the anchor, from how far each independent source says it is early (+) or late (−). */
    static long vote(List<Long> says) {
        List<Long> off = new ArrayList<>();
        boolean agreesWithAnchor = false, split = false;
        for (long d : says) {
            if (Math.abs(d) < 220L) agreesWithAnchor = true;
            else if (Math.abs(d) <= 1500L) off.add(d);          // more than that is another recording, and no opinion
        }
        if (agreesWithAnchor || off.size() < 2) return 0;
        java.util.Collections.sort(off);
        int at = -1;
        for (int i = 0; i + 1 < off.size(); i++) {
            long x = off.get(i), y = off.get(i + 1);
            if (Long.signum(x) != Long.signum(y)) { split = true; continue; }
            if (y - x <= 200L && (at < 0 || y - x < off.get(at + 1) - off.get(at))) at = i;
        }
        if (at >= 0) return (off.get(at) + off.get(at + 1)) / 2;
        // all to the same side and not far apart: as far as every one of them goes
        return split || off.get(off.size() - 1) - off.get(0) > 400L ? 0 : off.get(0) > 0 ? off.get(0) : off.get(off.size() - 1);
    }

    /** The same file passed on from one source to the other: most lines keep the very same distance. */
    static boolean copied(Lyrics.Result a, Lyrics.Result b) {
        List<Long> d = new ArrayList<>();
        int j = 0;
        for (Lyrics.Line x : a.lines) {
            if (x.text.trim().length() < 4) continue;
            for (int k = j; k < b.lines.size(); k++) {
                Lyrics.Line y = b.lines.get(k);
                if (Math.abs(x.time - y.time) > 3000L || !x.text.trim().equalsIgnoreCase(y.text.trim())) continue;
                d.add(y.time - x.time);
                j = k + 1;
                break;
            }
        }
        if (d.size() < 8) return false;
        java.util.Collections.sort(d);
        long mid = d.get(d.size() / 2);
        int same = 0;
        for (long v : d) if (Math.abs(v - mid) <= 15L) same++;
        return same * 2 > d.size();
    }

    /** Both start every line within {@code ms} of each other (same number of lines). */
    static boolean sameStarts(Lyrics.Result a, Lyrics.Result b, long ms) {
        if (a.lines.size() != b.lines.size()) return false;
        for (int i = 0; i < a.lines.size(); i++) if (Math.abs(a.lines.get(i).time - b.lines.get(i).time) > ms) return false;
        return true;
    }
}
