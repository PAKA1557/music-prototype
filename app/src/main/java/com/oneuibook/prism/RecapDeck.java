package com.oneuibook.prism;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Draws one story from one number: the order of the cards, which of its drawings each one takes, and where the surprise
 * sits. The same number always gives the same story. The drawings themselves are in assets/recap.
 */
final class RecapDeck {
    private RecapDeck() {}

    static final int YEAR = 0, SPRING = 1, SUMMER = 2, FALL = 3;

    static final class Card {
        final String k; final int s, look, seed;
        Card(String k, int s, int look, int seed) { this.k = k; this.s = s; this.look = look; this.seed = seed; }
        @Override public String toString() { return k + look; }
    }

    /** The cards whose place changes, by season. */
    private static final String[][] MID = {
            {"bands", "found", "firstday", "hour", "day", "streak", "age", "rivals", "world", "again", "repeat", "album"},
            {"repeat", "hour", "day", "streak", "age", "again", "world", "album", "climb", "artist"},
            {"repeat", "hour", "day", "streak", "age", "again", "world", "album", "climb", "artist"},
            {"repeat", "hour", "day", "streak", "age", "again", "world", "album", "climb", "artist"}};
    /** Cards with a second composition (look 1). */
    static final List<List<String>> ALT = Arrays.asList(
            Arrays.asList("open", "hour", "streak", "age", "world", "again", "repeat", "artist", "album", "song"),
            Arrays.asList("repeat", "hour", "day", "streak", "age", "again", "artist", "album", "climb", "song"),
            Arrays.asList("fl", "repeat", "hour", "day", "age", "again", "world", "artist", "album", "climb", "song"),
            Arrays.asList("open", "fl", "repeat", "hour", "day", "streak", "age", "again", "world", "artist", "album", "song"));
    /** Cards that can be a real thing: a passport, a receipt, a newspaper (look 2). The year's artist is the altarpiece and needs its picture. */
    static final List<List<String>> THING = Arrays.asList(
            Arrays.asList("artist", "world", "bands", "hour", "found"),
            Arrays.asList("streak", "again", "fl", "hour"),
            Arrays.asList("streak", "song", "day", "album", "hour"),
            Arrays.asList("artist", "climb", "repeat", "hour"));
    private static final List<String> DOODLE = Arrays.asList("repeat", "age", "climb", "found");

    /** Which set of drawings a period uses, or -1: a winter of its own, kept from before the year's story took its place. */
    static int season(RecapStats.Period p) {
        if (p.kind == RecapStats.YEAR) return YEAR;
        return p.kind == RecapStats.SEASON && p.sub >= 2 ? p.sub - 1 : -1;
    }

    /**
     * @param has  what {@link RecapExtra#cards} found evidence for
     * @param hour the busiest hour: a card that shows the night sky is only drawn for a night hour
     */
    static List<Card> draw(int s, Set<String> has, int hour, int seed) {
        Random r = new Random(seed * 9973L + s * 131L + 17);
        List<String> things = new ArrayList<>();
        for (String k : THING.get(s)) if (has.contains(k) && (s != YEAR || !k.equals("artist") || has.contains("altar"))) things.add(k);
        // the picture was made for this story: it is always shown
        String sure = things.isEmpty() ? null : has.contains("altar") && s == YEAR ? "artist" : things.get(r.nextInt(things.size()));
        List<String> mid = new ArrayList<>();
        for (String k : MID[s]) if (has.contains(k)) mid.add(k);
        Collections.shuffle(mid, r);
        apart(mid);
        List<String> all = new ArrayList<>();
        for (String k : s == YEAR ? new String[]{"open", "seasons"} : new String[]{"open", "fl"}) if (has.contains(k)) all.add(k);
        all.addAll(mid);
        for (String k : s == YEAR ? new String[]{"artist", "song", "id"} : new String[]{"song", "id"}) if (has.contains(k)) all.add(k);
        List<Card> out = new ArrayList<>();
        boolean day = hour >= 6 && hour < 18;
        for (String k : all) {
            int look = 0;
            if (k.equals("hour") && day) look = 2;
            else if (k.equals("found") && !has.contains("late")) look = 2;   // "why only now" needs a while without them
            else if (things.contains(k) && (k.equals(sure) || r.nextFloat() < .5f)) look = 2;
            else if (ALT.get(s).contains(k) && r.nextFloat() < .72f) look = 1;
            out.add(new Card(k, s, look, seed));
        }
        // one surprise in every story, a different kind if there is nothing to show for the first choice
        int w = r.nextInt(3);
        for (int i = 0; i < 3; i++, w = (w + 1) % 3) {
            if (w == 0 && has.contains("quiz")) {
                int at = 0;
                while (!out.get(at).k.equals("song")) at++;
                out.add(at, new Card("quiz", s, 0, seed));
            } else if (w == 1 && has.contains("rewind")) {
                int to = Math.max(1, out.size() - 3), from = Math.min(4, to);
                out.add(from + r.nextInt(to - from + 1), new Card("rewind", s, 0, seed));
            } else if (w == 2 && has.contains("encore")) out.add(new Card("encore", s, 0, seed));
            else continue;
            break;
        }
        return out;
    }

    /** Two doodles never stand side by side, as long as there are enough other cards between them. */
    private static void apart(List<String> l) {
        for (int n = 0; n < 4; n++) for (int i = 1; i < l.size(); i++) {
            if (!DOODLE.contains(l.get(i)) || !DOODLE.contains(l.get(i - 1))) continue;
            for (int j = 0; j < l.size(); j++) {
                if (j == i || DOODLE.contains(l.get(j)) || (j > 0 && DOODLE.contains(l.get(j - 1))) || (j + 1 < l.size() && DOODLE.contains(l.get(j + 1)))) continue;
                Collections.swap(l, i, j);
                break;
            }
        }
    }
}
