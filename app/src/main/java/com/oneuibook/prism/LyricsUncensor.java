package com.oneuibook.prism;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Some providers mask swear words: "****", "b***h", "_____s" (NetEase above all), "sh-" (YouTube Music), "씨X". Their
 * timing is worth keeping, so only the masked words are filled in, from another provider's text of the same song: a masked word takes
 * the word that stands between the same neighbours there. Times never change.
 */
final class LyricsUncensor {
    private LyricsUncensor() {}

    private static final String MASK = "*＊●•∗×_";
    /** A swear word cut off after its first letters: "sh- was different". */
    private static final String CUT = "(?<![\\p{L}\\p{N}'’–—-])(?i:sh|f|fu|fuc|b|bi|bit|n|ni|nig|p|pu|di|mf|motherf|mothaf)[–—-]{1,4}(?![\\p{L}\\p{N}–—-])";
    private static final Pattern CUT_OFF = Pattern.compile(CUT);
    private static final Pattern TOKEN = Pattern.compile(CUT + "|[\\p{L}\\p{M}\\p{N}'’" + MASK + "]+");
    /** Korean: the second (or first) syllable is an X. */
    private static final Pattern KOREAN = Pattern.compile("[씨시존병개새][xX×]|[xX×][발같]");
    private static final Pattern MASKED = Pattern.compile(".*(?:[*＊●•∗]{2,}|_{2,}|\\p{L}[*＊●•∗]\\p{L}).*");
    private static final Pattern CROSSED = Pattern.compile("(?i)(?:f[x×]{2}k(?:ing|in|ed)?|sh[x×]t|s[x×]{2}t|b[x×]{2}ch|f[x×]{3}|sh[x×]{2})");
    private static final int REACH = 6;
    /** Only for words whose visible letters and length leave one choice. */
    private static final String[] KNOWN = {"fuck", "fucks", "fucked", "fucker", "fuckers", "fuckin", "fucking", "motherfucker", "motherfuckers",
            "motherfuckin", "motherfucking", "shit", "shits", "shitty", "bullshit", "bitch", "bitches", "ass", "asses", "asshole", "dick", "dicks",
            "pussy", "nigga", "niggas", "cock"};
    private static final String[][] KNOWN_KOREAN = {{"씨[xX×]", "씨발"}, {"시[xX×]", "시발"}, {"[xX×]발", "씨발"}, {"존[xX×]", "존나"},
            {"병[xX×]", "병신"}, {"새[xX×]", "새끼"}, {"[xX×]같", "좆같"}};

    /** What gets masked. Any other word needs much clearer evidence: the donor may be a clean edit or differ at that spot. */
    private static final Pattern USUAL = Pattern.compile(
            "f+u+c?k.*|.*fuck.*|.*shit.*|.*bitch.*|n[ie]gg.*|.*pussy.*|.*pussies|.*dick.*|.*ass|asses|.*asshole.*|.*cock|cocks|cunt.*|hoes?|whore.*|slut.*|"
            + "sex.*|cum|cumm.*|tits?|titt.*|.*damn.*|porn.*|penis|vagina.*|naked|nude.*|cocaine|heroin|weed|drugs?|kill.*|murder.*|suicide|"
            + "씨발.*|시발.*|씹.*|존나.*|졸라.*|좆.*|병신.*|개새.*|새끼.*|지랄.*");

    private static final class Tok {
        final int line, from, to;
        final String raw, norm;
        final Pattern mask;   // null: a readable word
        Tok(int line, int from, int to, String raw) {
            this.line = line; this.from = from; this.to = to; this.raw = raw;
            String m = masked(raw);
            norm = m != null ? raw : norm(raw);
            mask = m != null ? maskPattern(m) : null;
        }
    }

    private static String norm(String s) {
        String t = s.toLowerCase(Locale.ROOT).replaceAll("['’]", "");
        return t.length() > 4 && t.endsWith("ing") ? t.substring(0, t.length() - 1) : t;   // fuckin' = fucking
    }

    /** {@code raw} with a star for what is hidden, or null for a readable word. */
    private static String masked(String raw) {
        if (CROSSED.matcher(raw).matches()) return raw.replaceAll("[xX×]", "*");
        if (MASKED.matcher(raw).matches()) return raw;
        if (CUT_OFF.matcher(raw).matches()) return raw.replaceAll("[–—-]+$", "*");
        return KOREAN.matcher(raw).find() ? raw.replaceAll("[xX×]", "*") : null;
    }

    private static Pattern maskPattern(String raw) {
        StringBuilder sb = new StringBuilder();
        boolean in = false;
        for (char ch : norm(raw).toCharArray()) {
            if (MASK.indexOf(ch) >= 0) { if (!in) sb.append("\\p{L}+"); in = true; }
            else { sb.append(Pattern.quote(String.valueOf(ch))); in = false; }
        }
        return Pattern.compile(sb.toString());
    }

    private static List<Tok> tokens(List<String> lines) {
        List<Tok> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Matcher m = TOKEN.matcher(lines.get(i));
            while (m.find()) out.add(new Tok(i, m.start(), m.end(), m.group()));
        }
        return out;
    }

    /** Number of masked words. */
    static int count(Lyrics.Result r) {
        int n = 0;
        if (r != null) for (Lyrics.Line l : r.lines) n += count(l.text);
        return n;
    }

    static int count(String text) {
        int n = 0;
        Matcher m = TOKEN.matcher(text == null ? "" : text);
        while (m.find()) if (masked(m.group()) != null) n++;
        return n;
    }

    /** Fills in r's masked words from {@code others} (texts of the same song); returns how many are still masked. */
    static int fill(Lyrics.Result r, List<String> others) {
        List<String> text = new ArrayList<>();
        for (Lyrics.Line l : r.lines) text.add(l.text == null ? "" : l.text);
        List<Tok> own = tokens(text);
        List<List<Tok>> donors = new ArrayList<>();
        // A repeated line elsewhere in this recording may be intact.
        donors.add(own);
        for (String o : others) donors.add(tokens(java.util.Arrays.asList(o.split("\n"))));
        java.util.Map<Integer, List<String[]>> byLine = new java.util.TreeMap<>();
        int left = 0;
        for (int p = 0; p < own.size(); p++) {
            Tok t = own.get(p);
            if (t.mask == null) continue;
            String word = find(own, p, donors);
            if (word == null) word = known(t);
            if (word == null) left++;
            byLine.computeIfAbsent(t.line, k -> new ArrayList<>()).add(new String[]{t.raw, word == null ? t.raw : word});
        }
        for (java.util.Map.Entry<Integer, List<String[]>> e : byLine.entrySet()) {
            Lyrics.Line l = r.lines.get(e.getKey());
            Lyrics.Line n = new Lyrics.Line(l.time, l.endTime, replace(l.text, e.getValue(), new int[1]), l.trans, words(l.words, e.getValue()));
            n.explicitEnd = l.explicitEnd;
            r.lines.set(e.getKey(), n);
        }
        return left;
    }

    /** Swaps the masked words of {@code s} in order; {@code next} counts through the line's swaps. */
    private static String replace(String s, List<String[]> swaps, int[] next) {
        StringBuilder sb = new StringBuilder();
        Matcher m = TOKEN.matcher(s);
        int at = 0;
        while (m.find()) {
            if (next[0] >= swaps.size() || !m.group().equals(swaps.get(next[0])[0])) continue;
            sb.append(s, at, m.start()).append(swaps.get(next[0]++)[1]);
            at = m.end();
        }
        return sb.append(s.substring(at)).toString();
    }

    /** Join only fragments of the same masked token. Neighbouring timestamps stay intact. */
    private static List<Lyrics.Word> words(List<Lyrics.Word> words, List<String[]> swaps) {
        if (words == null) return null;
        List<Lyrics.Word> out = new ArrayList<>(words.size());
        int[] next = new int[1];
        for (Lyrics.Word w : words) out.add(new Lyrics.Word(w.start, w.duration, replace(w.text, swaps, next)));
        if (next[0] == swaps.size()) return out;

        StringBuilder raw = new StringBuilder();
        for (Lyrics.Word w : words) raw.append(w.text);
        Matcher token = TOKEN.matcher(raw);
        out.clear();
        int at = 0, until = 0;
        next[0] = 0;
        boolean found = token.find();
        for (int i = 0; i < words.size(); i++) {
            Lyrics.Word first = words.get(i), last = first;
            until += first.text.length();
            while (found && token.start() < until) {
                if (masked(token.group()) != null) {
                    while (until < token.end()) {
                        last = words.get(++i);
                        until += last.text.length();
                    }
                }
                found = token.find();
            }
            out.add(new Lyrics.Word(first.start, last.start + last.duration - first.start,
                    replace(raw.substring(at, until), swaps, next)));
            at = until;
        }
        return next[0] == swaps.size() ? out : null;
    }

    private static String find(List<Tok> own, int p, List<List<Tok>> donors) {
        Tok t = own.get(p);
        int letters = 0;
        for (char ch : t.raw.toCharArray()) if (Character.isLetter(ch)) letters++;
        String best = null;
        double bestScore = 0;
        for (List<Tok> d : donors) for (int q = 0; q < d.size(); q++) {
            Tok c = d.get(q);
            if (c.mask != null || !t.mask.matcher(c.norm).matches()) continue;
            int before = agree(own, p, d, q, -1), after = agree(own, p, d, q, 1), near = before + after;
            boolean sameLength = Math.abs(c.raw.length() - t.raw.length()) <= 1, usual = USUAL.matcher(c.norm).matches();
            if (usual ? near < (letters >= 2 ? 1 : sameLength ? 2 : 3) : !sameLength || before < 3 || after < 3) continue;
            // equal neighbours (a repeated chorus): the same place in the song wins
            double score = near + (sameLength ? 0.5 : 0) + (usual ? 2 * REACH : 0) - 0.4 * Math.abs(p / (double) own.size() - q / (double) d.size());
            if (score > bestScore) { bestScore = score; best = c.raw; }
        }
        return best;
    }

    /** How many neighbours in one direction are the same word, up to the first difference. */
    private static int agree(List<Tok> a, int p, List<Tok> b, int q, int step) {
        int n = 0;
        for (int k = 1; k <= REACH; k++) {
            int i = p + k * step, j = q + k * step;
            if (i < 0 || j < 0 || i >= a.size() || j >= b.size()) break;
            Tok x = a.get(i), y = b.get(j);
            if (x.mask != null) { if (y.mask == null && !x.mask.matcher(y.norm).matches()) break; }
            else if (y.mask != null) { if (!y.mask.matcher(x.norm).matches()) break; }
            else if (x.norm.equals(y.norm)) n++;
            else break;
        }
        return n;
    }

    private static String known(Tok t) {
        if (CUT_OFF.matcher(t.raw).matches()) return null;
        for (String[] k : KNOWN_KOREAN) if (KOREAN.matcher(t.raw).find() && Pattern.compile(k[0]).matcher(t.raw).find()) return t.raw.replaceFirst(k[0], k[1]);
        String s = t.raw.replaceAll("['’]", "").toLowerCase(Locale.ROOT);
        if (!Character.isLetter(s.charAt(0)) && !s.matches(".*(?:ing|in|ed)$")) return null;
        String hit = null;
        for (String k : KNOWN) {
            if (k.length() != s.length() || !t.mask.matcher(norm(k)).matches()) continue;
            if (hit != null) return null;
            hit = k;
        }
        if (hit == null) return null;
        if (Character.isUpperCase(t.raw.charAt(0))) hit = Character.toUpperCase(hit.charAt(0)) + hit.substring(1);
        return t.raw.endsWith("'") || t.raw.endsWith("’") ? hit + "'" : hit;
    }
}
