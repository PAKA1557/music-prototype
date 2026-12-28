package com.oneuibook.prism;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Which letters a song's text is written in: the same recording is also listed in Latin letters or in another language. */
final class LyricScript {
    private LyricScript() {}

    private static final Set<String> ENGLISH = new HashSet<>(Arrays.asList(("i you me my your we us it he she they the a an and or but to of in on at for with from up down out "
            + "is am are was be been do don't did have has had can can't will won't would could should i'm i'll i've you're it's that's there's let's that this what when where how why who "
            + "not no yeah oh so if like just know want got get go come love baby all never now one time way make feel say see tell need take back only more our").split(" ")));

    private static int[] count(Lyrics.Result r) {
        int[] n = new int[3];               // Hangul, kana, Han
        if (r != null) for (Lyrics.Line l : r.lines) count(l.text, n);
        return n;
    }

    private static void count(String s, int[] n) {
        for (int i = 0; s != null && i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0xAC00 && c <= 0xD7A3) n[0]++;
            else if (c >= 0x3041 && c <= 0x30FA) n[1]++;
            else if (c >= 0x4E00 && c <= 0x9FFF) n[2]++;
        }
    }

    static boolean asian(String s) {
        int[] n = new int[3];
        count(s, n);
        return n[0] + n[1] + n[2] > 0;
    }

    /** Written in Korean or Japanese letters, for a good part at least. */
    static boolean asian(Lyrics.Result r) {
        int[] n = count(r);
        return n[0] + n[1] >= 40;
    }

    static boolean korean(Lyrics.Result r) {
        int[] n = count(r);
        return n[0] >= 40 && n[0] > 2 * n[1];
    }

    static boolean japanese(Lyrics.Result r) {
        int[] n = count(r);
        return n[1] >= 40 && n[1] > 4 * n[0];
    }

    /**
     * Not a letter but Latin ones, and few English words among them ("Omoidasu no wa kimi no uta"): 7 to 30 % of them
     * where Japanese or Korean was spelled out, 54 to 66 % in English songs.
     */
    static boolean latinized(Lyrics.Result r) {
        int[] n = count(r);
        if (r == null || n[0] + n[1] + n[2] > 0) return false;
        int words = 0, english = 0;
        for (Lyrics.Line l : r.lines) for (String w : l.text.toLowerCase(java.util.Locale.ROOT).replace('’', '\'').split("[^\\p{L}']+")) {
            if (w.isEmpty()) continue;
            words++;
            if (ENGLISH.contains(w)) english++;
        }
        return words >= 40 && english * 100 < words * 40;
    }
}
