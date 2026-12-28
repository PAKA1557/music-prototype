package com.oneuibook.prism;

import static org.junit.Assert.*;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;

import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import java.util.Calendar;
import java.util.Random;

/** The Recap built from a few months of listening: figures, the hub screen and the story. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class RecapUiTest {
    static final File OUT = new File(System.getProperty("prism.output", "build/out"));

    static final String[][] SONGS = {
            {"Supernova", "aespa", "Armageddon"}, {"Whiplash", "aespa", "Whiplash"}, {"Armageddon", "aespa", "Armageddon"},
            {"Ditto", "NewJeans", "OMG"}, {"How Sweet", "NewJeans", "How Sweet"}, {"Supernatural", "NewJeans", "Supernatural"},
            {"Night Dancer", "imase", "Bonsai"}, {"Magnet", "ILLIT", "SUPER REAL ME"}, {"春日影", "MyGO!!!!!", "迷跡波"},
            {"壱雫空", "MyGO!!!!!", "迷跡波"}, {"APT.", "ROSÉ & Bruno Mars", "rosie"}, {"Die With A Smile", "Lady Gaga, Bruno Mars", "Mayhem"},
            {"Golden", "HUNTR/X", "KPop Demon Hunters"}, {"Soda Pop", "Saja Boys", "KPop Demon Hunters"}, {"Love wins all", "IU", "The Winning"},
            {"Shopper", "IU", "The Winning"}, {"Drowning", "WOODZ", "OO-LI"}, {"Small girl", "Lee Young Ji", "16 Fantasy"},
            {"Hype Boy", "NewJeans", "New Jeans"}, {"Spicy", "aespa", "MY WORLD"},
    };

    /** About four months of listening up to today, with a late-evening habit and a few skips. */
    static JSONObject backup(long now) throws Exception {
        Random rnd = new Random(7);
        JSONArray songs = new JSONArray(), events = new JSONArray();
        for (int i = 0; i < SONGS.length; i++) {
            songs.put(new JSONObject().put("id", "ytm:v" + i).put("u", "ytm:track:v" + i).put("n", SONGS[i][0]).put("a", SONGS[i][1])
                    .put("al", SONGS[i][2]).put("d", 180_000 + i * 5000));
        }
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(now);
        c.add(Calendar.DAY_OF_MONTH, -120);
        for (int day = 0; day < 120; day++) {
            c.add(Calendar.DAY_OF_MONTH, 1);
            if (rnd.nextInt(9) == 0) continue;                     // a few days off
            int plays = 4 + rnd.nextInt(16);
            int hour = rnd.nextInt(4) == 0 ? 8 : 21 + rnd.nextInt(3);
            Calendar t = (Calendar) c.clone();
            t.set(Calendar.HOUR_OF_DAY, hour);
            t.set(Calendar.MINUTE, rnd.nextInt(30));
            for (int p = 0; p < plays; p++) {
                if (t.getTimeInMillis() >= now) break;
                // later months lean on newer favourites
                int pool = day < 40 ? 10 : day < 80 ? 15 : SONGS.length;
                int s = Math.min(pool - 1, (int) Math.abs(rnd.nextGaussian() * pool / 2.2));
                long dur = 180_000 + s * 5000;
                boolean skip = rnd.nextInt(8) == 0;
                long ms = skip ? 4000 + rnd.nextInt(15000) : (long) (dur * (0.8 + rnd.nextDouble() * 0.2));
                events.put(new JSONObject().put("t", "ytm:v" + s).put("s", t.getTimeInMillis()).put("ms", ms).put("d", dur)
                        .put("e", skip ? "next" : "end").put("sh", rnd.nextInt(3) == 0 ? 1 : 0));
                t.add(Calendar.MILLISECOND, (int) ms + 2000);
            }
        }
        return new JSONObject().put("format", "nowandthen-listening").put("version", 1).put("songs", songs).put("events", events);
    }

    private static void idle(long ms) {
        for (long t = 0; t < ms; t += 16) Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
    }

    /** Lets the background worker finish and its result reach the screen. */
    private static void settle(long ms) throws Exception {
        for (long t = 0; t < ms; t += 100) { Thread.sleep(25); idle(100); }
    }

    private static void shot(MainActivity a, String name) throws Exception {
        View d = a.getWindow().getDecorView();
        Bitmap b = Bitmap.createBitmap(d.getWidth(), d.getHeight(), Bitmap.Config.ARGB_8888);
        d.draw(new Canvas(b));
        OUT.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(OUT, name + ".png"))) { assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, o)); }
    }

    @Test public void figuresFromTheLog() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        Listen.clearForTest(app);
        Spotify.prefs = MainActivity.prefs(app);
        long now = System.currentTimeMillis();
        Listen.importAll(app, backup(now));
        RecapStats.invalidate();
        RecapStats.Data d = RecapStats.load(app);
        RecapStats.Report all = RecapStats.compute(d, RecapStats.all());
        assertTrue(all.plays > 500);
        assertEquals("aespa", all.topArtists.get(0).name);
        // "ROSÉ & Bruno Mars" and "Lady Gaga, Bruno Mars" both credit Bruno Mars
        boolean bruno = false;
        for (RecapStats.Rank r : all.topArtists) if (r.name.equals("Bruno Mars")) bruno = true;
        assertTrue(bruno);
        assertTrue(all.skipRate() > 0.05f && all.skipRate() < 0.25f);
        assertTrue(all.longestStreak >= 3);
        int peak = 0;
        for (int i = 0; i < 24; i++) if (all.hourMs[i] > all.hourMs[peak]) peak = i;
        assertTrue("evening listener", peak >= 21 && peak <= 23);
        // the current month compares against the one before
        RecapStats.Report month = RecapStats.compute(d, RecapStats.current(RecapStats.MONTH, now));
        assertNotNull(month.prev);
        assertFalse(month.empty() && RecapStats.compute(d, month.prev).empty());
        // songs first heard in the last month are "new"
        assertFalse(all.newTracks.isEmpty());
        // seasons: December belongs to that year's winter, February to the previous one
        Calendar dec = Calendar.getInstance(); dec.clear(); dec.set(2026, Calendar.DECEMBER, 10);
        Calendar feb = Calendar.getInstance(); feb.clear(); feb.set(2027, Calendar.FEBRUARY, 10);
        assertEquals(RecapStats.seasonOf(dec.getTimeInMillis()).key(), RecapStats.seasonOf(feb.getTimeInMillis()).key());
    }

    @Test public void hubAndStory() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        MainActivity.prefs(app).edit().putBoolean("ytm_only", true).commit();
        Listen.clearForTest(app);
        long now = System.currentTimeMillis();
        Listen.importAll(app, backup(now));
        RecapStats.invalidate();
        // the owner's phone: 1440 x 3120
        RuntimeEnvironment.setQualifiers("ko-w360dp-h780dp-xxxhdpi");
        RecapStats.Meta realMeta = RecapStats.meta;
        RecapStats.meta = new RecapStats.Meta() {
            @Override public int releaseYear(RecapStats.Row r) { return r.name.length() % 3 == 0 ? 2024 : r.name.length() % 3 == 1 ? 2025 : 2019; }
            @Override public String genre(String artist) {
                if (artist.startsWith("aespa") || artist.startsWith("NewJeans") || artist.startsWith("ILLIT") || artist.startsWith("IU")) return "K-Pop";
                if (artist.startsWith("MyGO")) return "J-Rock";
                if (artist.startsWith("Bruno") || artist.startsWith("Lady")) return "Pop";
                return null;
            }
        };
        try {
        ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class, new Intent(Intent.ACTION_MAIN)).setup().visible();
        MainActivity a = c.get();
        idle(600);
        Pages.RecapPage page = new Pages.RecapPage(a, 1);
        a.push(page);
        settle(2500);
        shot(a, "r1_hub_top");
        int h = page.content.getHeight();
        String[] names = {"r2_hub_rankings", "r3_hub_share", "r4_hub_patterns", "r5_hub_patterns2", "r6_hub_taste", "r7_hub_discovery", "r8_hub_end"};
        for (int i = 0; i < names.length; i++) {
            page.scroll.scrollTo(0, (int) (h * (i + 1) / (float) (names.length + 1)));
            idle(300);
            shot(a, names[i]);
        }
        page.scroll.scrollTo(0, 0);

        RecapStats.Report rep = RecapStats.compute(RecapStats.load(a), RecapStats.current(RecapStats.SEASON, now));
        if (rep.empty()) rep = RecapStats.compute(RecapStats.load(a), RecapStats.current(RecapStats.SEASON, now).previous());
        RecapStory.open(a, rep, null);
        settle(1500);
        RecapStory story = null;
        for (int i = 0; i < a.root.getChildCount(); i++) if (a.root.getChildAt(i) instanceof RecapStory) story = (RecapStory) a.root.getChildAt(i);
        assertNotNull(story);
        java.lang.reflect.Method go = RecapStory.class.getDeclaredMethod("go", int.class);
        go.setAccessible(true);
        java.lang.reflect.Field pagesF = RecapStory.class.getDeclaredField("pages");
        pagesF.setAccessible(true);
        int n = ((java.util.List<?>) pagesF.get(story)).size();
        // a season: its cards and the listener ID last, no more than seven (fewer with little behind them)
        assertTrue("pages " + n, n >= 5 && n <= 7);
        for (int i = 0; i < n; i++) {
            go.invoke(story, i);
            settle(1200);
            shot(a, String.format("s%02d_story", i + 1));
        }
        a.onBackPressed();
        idle(500);
        for (int i = 0; i < a.root.getChildCount(); i++) assertFalse(a.root.getChildAt(i) instanceof RecapStory);
        } finally {
            RecapStats.meta = realMeta;
        }
    }

    @Test public void musicBrainzMatchesOnlyTheSameNameAndTakesTheTopGenre() throws Exception {
        JSONObject res = new JSONObject().put("artists", new JSONArray()
                .put(new JSONObject().put("id", "a1").put("name", "IU").put("score", 100))
                .put(new JSONObject().put("id", "a2").put("name", "IU Band").put("score", 95))
                .put(new JSONObject().put("id", "a3").put("name", "아이유").put("score", 90)
                        .put("aliases", new JSONArray().put(new JSONObject().put("name", "iu"))))
                .put(new JSONObject().put("id", "a4").put("name", "IU").put("score", 40)));
        assertEquals(java.util.Arrays.asList("a1", "a3"), RecapMeta.exactMatches(res, "IU"));
        JSONObject artist = new JSONObject().put("genres", new JSONArray()
                .put(new JSONObject().put("name", "ballad").put("count", 2))
                .put(new JSONObject().put("name", "k-pop").put("count", 7)));
        assertEquals("K-Pop", RecapMeta.topGenre(artist));
        assertEquals("", RecapMeta.topGenre(new JSONObject()));
        assertEquals("Hip-Hop", RecapMeta.title("hip hop"));
    }
}
