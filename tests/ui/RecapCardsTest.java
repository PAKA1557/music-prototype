package com.oneuibook.prism;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/** The illustrated cards of the season and year stories: which ones there are, and pictures of each. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class RecapCardsTest {
    static final File OUT = new File(System.getProperty("prism.output", "build/out"));
    private Context c;

    @Before public void korean() {
        java.util.Locale.setDefault(java.util.Locale.KOREA);
        RuntimeEnvironment.setQualifiers("ko-rKR-w360dp-h640dp-xhdpi");
        c = Robolectric.buildActivity(android.app.Activity.class).get();
        Ui.init(c, MainActivity.prefs(c));
    }

    /** Draws a card at {@code u} of its length, as the story would. */
    static Bitmap draw(RecapScenes.Scene s, int w, int h, float top, float bottom, double u) {
        RecapScenes.SceneView.size(s, w, h, top, bottom);
        s.prepare(RecapScenes.SceneView.cardWidth(w, h) / 360f);
        assertFalse(s.getClass().getSimpleName() + " could not be drawn", s.broken);
        RecapScenes.SceneView v = new RecapScenes.SceneView(s.c, s);
        v.layout(0, 0, w, h);
        v.at(Math.round(s.ms * u));
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        return b;
    }

    static void save(Bitmap b, String name) throws Exception {
        OUT.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(OUT, name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }

    private static List<String> names(List<RecapScenes.Scene> l) {
        List<String> n = new ArrayList<>();
        for (RecapScenes.Scene s : l) n.add(s.getClass().getSimpleName());
        return n;
    }

    /** The cards one by one on the design's own 9:16 canvas, half as large again. */
    @Test public void boards() throws Exception {
        List<RecapScenes.Scene> w = RecapCards.deck(c, RecapSample.winter()), y = RecapCards.deck(c, RecapSample.year());
        assertEquals(java.util.Arrays.asList("Landscape", "FirstLast", "Clock", "PeakDay", "Streak", "Ear", "Again", "Stage", "Jack", "TopSong"), names(w));
        assertEquals(java.util.Arrays.asList("YearTime", "Seasons", "Bands", "Letter", "FirstDay", "Clock", "PeakDay", "Streak", "Ear", "Rivals", "Again", "Stage", "TopSong"), names(y));
        for (int i = 0; i < w.size(); i++) shoot(w.get(i), "card_w" + (i + 1));
        for (int i = 0; i < y.size(); i++) shoot(y.get(i), "card_y" + (i + 1));
        for (int s = 2; s <= 4; s++) save(draw(RecapCards.deck(c, RecapSample.season(s, 7120)).get(0), 540, 960, 0, 0, .5), "card_season" + s);
    }

    private void shoot(RecapScenes.Scene s, String name) throws Exception {
        boolean doodle = s instanceof RecapScenes.Doodle;
        if (doodle) save(draw(s, 540, 960, 0, 0, .35), name + "_joke");
        save(draw(s, 540, 960, 0, 0, doodle ? .8 : .95), name);
    }

    /** Tall phone, big print, long names and a wide screen: everything still drawn, words inside the screen. */
    @Test public void awkwardCases() throws Exception {
        RecapStats.Report w = RecapSample.winter(), y = RecapSample.year();
        String song = "The Long and Winding Night We Spent Listening to Rain (Remastered 2026 Version) [feat. Somebody Else]", by = "아주 긴 이름을 가진 밴드, Another Artist & The Third Orchestra of Seoul";
        for (RecapStats.Rank r : new RecapStats.Rank[]{w.topTracks.get(0), w.climber, w.topArtists.get(0), y.topTracks.get(0), y.firstDay.song, y.topArtists.get(0), y.topArtists.get(1), y.discovery.artist}) { r.name = song; r.sub = by; }
        w.firstPlay.name = w.lastPlay.name = song; w.firstPlay.artist = w.lastPlay.artist = by;
        for (RecapPersonal.SeasonTop t : y.seasonTops) t.top.name = song;
        w.totalMs = 123_456 * 60_000L; y.firstDay.plays = 143;
        float was = Ui.fontScale;
        Ui.fontScale = 1.3f;
        try {
            int i = 0;
            for (RecapStats.Report r : new RecapStats.Report[]{w, y}) for (RecapScenes.Scene s : RecapCards.deck(c, r)) {
                i++;
                if (s instanceof RecapScenes.Doodle) save(draw(s, 720, 1560, 172, 80, .35), String.format("long_%02d_joke", i));
                save(draw(s, 720, 1560, 172, 80, .85), String.format("long_%02d", i));
            }
        } finally { Ui.fontScale = was; }
        save(draw(RecapCards.deck(c, RecapSample.winter()).get(0), 1600, 1000, 90, 40, .5), "wide_w1");
        save(draw(RecapCards.deck(c, RecapSample.winter()).get(3), 1000, 1100, 90, 40, .9), "wide_w4");
    }

    /** The same cards on a tall phone, as the story shows them. */
    @Test public void tallPhone() throws Exception {
        int i = 0;
        for (RecapScenes.Scene s : RecapCards.deck(c, RecapSample.winter())) save(draw(s, 720, 1560, 172, 80, .85), "tall_w" + ++i);
        i = 0;
        for (RecapScenes.Scene s : RecapCards.deck(c, RecapSample.year())) save(draw(s, 720, 1560, 172, 80, .85), "tall_y" + ++i);
        for (int q = 2; q <= 4; q++) save(draw(RecapCards.deck(c, RecapSample.season(q, 7120)).get(0), 720, 1560, 172, 80, .5), "tall_season" + q);
    }

    @Test public void missingCardsAreSkippedAndHabitsAreUnique() throws Exception {
        RecapStats.Report w = RecapSample.winter();
        w.age = null; w.climber = null;
        RecapStats.Rank back = RecapSample.rank("옛 노래", "누구", 1, 200_000L);
        back.daysAway = 143; back.awayExact = true;
        w.rediscovered.add(back);
        List<RecapScenes.Scene> l = RecapCards.deck(c, w);
        assertEquals(java.util.Arrays.asList("Landscape", "FirstLast", "Clock", "PeakDay", "Streak", "Again", "Stage", "TopSong"), names(l));
        save(draw(l.get(2), 720, 1560, 172, 80, .9), "spare_clock");
        save(draw(l.get(4), 720, 1560, 172, 80, .9), "spare_streak");
        w.longestStreak = 1;
        l = RecapCards.deck(c, w);
        assertEquals("Again", l.get(4).getClass().getSimpleName());
        assertTrue(l.get(4).spoken.contains("143"));
        save(draw(l.get(4), 720, 1560, 172, 80, .9), "spare_again");
        // next to nothing: only what there is
        RecapStats.Report few = new RecapStats.Report();
        few.period = w.period;
        few.totalMs = 5 * 60_000L;
        assertEquals(java.util.Arrays.asList("Landscape"), names(RecapCards.deck(c, few)));
        few.period = RecapStats.year(2026);
        assertEquals(java.util.Arrays.asList("YearTime"), names(RecapCards.deck(c, few)));
    }

    @Test public void words() {
        assertEquals("로", RecapCards.to("재즈")); assertEquals("으로", RecapCards.to("록")); assertEquals("로", RecapCards.to("메탈"));
        assertEquals("으로", RecapCards.to("K-Pop")); assertEquals("로", RecapCards.to("R&B"));
        RecapStats.Report y = RecapSample.year();
        assertEquals("발라드에서 재즈로", RecapCards.historyTitle(c, y.history));
        y.history.last = "Ballad";
        assertEquals("돌고 돌아 발라드", RecapCards.historyTitle(c, y.history));
        y.history.same = true;
        assertEquals("한 해 내내 발라드", RecapCards.historyTitle(c, y.history));
        String letter = RecapCards.deck(c, y).get(3).spoken;
        assertTrue(letter, letter.contains("1월부터 8월까지") && letter.contains("9월에 처음 듣고 벌써 39시간"));
        y.discovery.month = 1; y.discovery.lateJoke = false;
        letter = RecapCards.deck(c, y).get(3).spoken;
        assertFalse(letter, letter.contains("까지"));
        long[] a = y.rivals.sumA, b = y.rivals.sumB;
        b[12] = a[12];
        assertTrue(RecapCards.deck(c, y).get(9).spoken.contains("12월 · 동점"));
    }
}
