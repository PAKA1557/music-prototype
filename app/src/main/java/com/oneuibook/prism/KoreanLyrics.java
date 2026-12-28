package com.oneuibook.prism;

import java.util.ArrayList;
import java.util.List;

import com.oneuibook.prism.Lyrics.Line;
import com.oneuibook.prism.Lyrics.Result;
import com.oneuibook.prism.Lyrics.Word;
import com.oneuibook.prism.LyricSync.Chars;

/** Take Korean text independently of the recording that provided the line and word clocks. */
final class KoreanLyrics {
    private KoreanLyrics() {}

    private static boolean korean(char c) { return c >= '가' && c <= '힣'; }

    static boolean hasKoreanText(Result r) {
        int count = 0;
        if (r != null) for (Line l : r.lines) {
            for (int i = 0; i < l.text.length(); i++) if (korean(l.text.charAt(i)) && ++count >= 16) return true;
        }
        return false;
    }

    private static Chars letters(Result r) {
        Chars out = new Chars();
        int row = 0;
        for (Line l : r.lines) {
            for (int i = 0; i < l.text.length(); i++) {
                char c = l.text.charAt(i);
                if (Character.isLetterOrDigit(c)) out.add(c, row, i, 0, 0);
            }
            row++;
        }
        return out;
    }

    /** A lower-priority timing provider may supply missing spaces, never different characters.
     * A preferred transcript may also supply small substitutions after a whole-song match. */
    static boolean apply(Result timed, Result text, boolean preferred) {
        if (timed == null || text == null || timed == text || !timed.synced || !hasKoreanText(text)) return false;
        Chars a = letters(timed), b = letters(text);
        if (a.n < 16 || (long) a.n * b.n > 24_000_000L) return false;
        int[] match = LyricSync.align(a, b);
        int hits = 0, ko = 0;
        for (int i = 0; i < a.n; i++) if (match[i] >= 0) {
            hits++;
            if (korean(a.c[i])) ko++;
        }
        if (ko < 12 || hits * 100 < 78 * Math.max(a.n, b.n)) return false;

        boolean changed = false, confirmed = false;
        for (int start = 0, end; start < a.n; start = end) {
            end = start + 1;
            while (end < a.n && a.line[end] == a.line[start]) end++;
            int row = a.line[start];
            Line l = timed.lines.get(row);
            if (!Lyrics.hasHangul(l.text)) continue;
            // Only an unambiguous, length-preserving mapping can keep every syllable's clock.
            int first = start;
            while (first < end && match[first] < 0) first++;
            if (first == end) continue;
            int offset = match[first] - first;
            if (start + offset < 0 || end + offset > b.n) continue;
            // Do not turn a missing syllable into a copy of the adjacent line's first or last letter.
            if (first > start && (start == 0 ? offset != 0 : match[start - 1] != start + offset - 1)) continue;
            if (match[end - 1] < 0 && (end == a.n ? end + offset != b.n : match[end] != end + offset)) continue;
            int differences = 0, spaces = 0, oldSpaces = 0, syllables = 0;
            boolean safe = true;
            StringBuilder out = new StringBuilder(l.text);
            for (int i = end - 1; i >= start; i--) {
                int j = i + offset, pos = a.index[i];
                if (match[i] >= 0 && match[i] != j) { safe = false; break; }
                if (a.c[i] != b.c[j]) {
                    if (!preferred || !korean(a.c[i]) || !korean(b.c[j])) { safe = false; break; }
                    differences++;
                    out.setCharAt(pos, b.c[j]);
                }
                if (!korean(a.c[i])) continue;
                syllables++;
                if (i == start || !korean(a.c[i - 1])) continue;
                int prev = a.index[i - 1] + 1;
                if (!l.text.substring(prev, pos).trim().isEmpty()) continue;
                if (prev < pos) oldSpaces++;
                if (b.line[j] != b.line[j - 1] || b.index[j] > b.index[j - 1] + 1) {
                    spaces++;
                    if (prev == pos) out.insert(pos, ' ');
                }
            }
            if (!safe || differences > Math.min(2, syllables / 4) || spaces * 2 > syllables
                    || (oldSpaces > 0 && !preferred)) continue;
            String revised = out.toString();
            if (revised.equals(l.text)) {
                if (spaces > 0) confirmed = true;
                continue;
            }
            Line fixed = withText(l, revised);
            if (fixed != null) {
                timed.lines.set(row, fixed);
                changed = true;
            }
        }
        // An already-correct preferred transcript must not lose to a lower-ranked variant.
        return changed || (preferred && confirmed && hits == a.n && hits == b.n);
    }

    /** Replay the same edits on the word strings. Refuse partial/mismatched word streams. */
    private static Line withText(Line l, String text) {
        List<Word> words = l.words;
        if (words != null && !words.isEmpty()) {
            words = new ArrayList<>();
            StringBuilder raw = new StringBuilder();
            for (Word w : l.words) raw.append(w.text);
            if (!raw.toString().trim().equals(l.text)) return null;
            int i = 0;
            for (Word w : l.words) {
                int from = i;
                for (int k = 0; k < w.text.length(); k++) {
                    if (Character.isWhitespace(w.text.charAt(k))) continue;
                    while (i < text.length() && Character.isWhitespace(text.charAt(i))) i++;
                    if (i == text.length()) return null;
                    i++;
                }
                while (i < text.length() && Character.isWhitespace(text.charAt(i))) i++;
                words.add(new Word(w.start, w.duration, text.substring(from, i)));
            }
            if (i != text.length()) return null;
        }
        Line fixed = new Line(l.time, l.endTime, text, l.trans, words);
        fixed.explicitEnd = l.explicitEnd;
        return fixed;
    }
}
