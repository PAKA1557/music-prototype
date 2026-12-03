package com.oneuibook.prism;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.time.Duration;

import static org.junit.Assert.assertTrue;

/** The Recap story with its painted props: one screenshot per page, and the quiz before and after a pick. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class RecapStoryTest {
    static final File OUT = new File(System.getProperty("prism.output"));

    private static void idle(long ms) {
        for (long t = 0; t < ms; t += 16) Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
    }

    private static void shot(MainActivity a, String name) throws Exception {
        View d = a.getWindow().getDecorView();
        Bitmap b = Bitmap.createBitmap(d.getWidth(), d.getHeight(), Bitmap.Config.ARGB_8888);
        d.draw(new Canvas(b));
        OUT.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(OUT, name + ".png"))) { assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, o)); }
    }

    private static RecapStats.Rank rank(String name, String sub, int plays, long ms) {
        RecapStats.Rank r = new RecapStats.Rank();
        r.name = name; r.sub = sub; r.plays = plays; r.ms = ms; r.key = name;
        return r;
    }

    private static View findText(View v, String s) {
        if (v instanceof TextView && s.contentEquals(((TextView) v).getText())) return v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            View f = findText(((ViewGroup) v).getChildAt(i), s);
            if (f != null) return f;
        }
        return null;
    }

    @Test public void storyPages() throws Exception { RecapStory.clockObject = 0; story("ko-w393dp-h852dp-xxhdpi", "rs", true); }

    /** The art-coloured background for a few kinds of cover, with a page's worth of text on it. */
    @Test public void auraSamples() throws Exception {
        RuntimeEnvironment.setQualifiers("ko-w393dp-h852dp-xxhdpi");
        MainActivity a = Robolectric.buildActivity(MainActivity.class, new Intent(Intent.ACTION_MAIN)).setup().visible().get();
        idle(300);
        // stand-in covers: warm, blue, green, black and white, very bright
        int[][] covers = {{0xFFF08A4B, 0xFFF5C96A, 0xFF7A2E3B}, {0xFF3C6DF0, 0xFF7FD3E6, 0xFF14183A},
                {0xFF7DBA5A, 0xFFE8E3B0, 0xFF1F3A2E}, {0xFF8E8E93, 0xFFE5E5EA, 0xFF1C1C1E}, {0xFFFFF4C2, 0xFFFFFFFF, 0xFFFFD6E0}};
        String[] names = {"warm", "blue", "green", "mono", "bright"};
        int W = Ui.dp(393), H = Ui.dp(852);
        OUT.mkdirs();
        for (int i = 0; i < covers.length; i++) {
            Bitmap cover = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
            Canvas cc = new Canvas(cover);
            cc.drawColor(covers[i][2]);
            android.graphics.Paint pp = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            pp.setColor(covers[i][0]); cc.drawCircle(20, 22, 20, pp);
            pp.setColor(covers[i][1]); cc.drawRect(34, 34, 64, 64, pp);
            int[] pal = RecapAura.palette(cover);
            if (i == 3) assertTrue("a black and white cover gives no colours", pal == null);
            android.widget.FrameLayout f = new android.widget.FrameLayout(a);
            RecapAura aura = new RecapAura(a);
            aura.at = 4000;
            aura.jump(pal != null ? pal : RecapAura.NONE);
            f.addView(aura);
            android.widget.LinearLayout l = new android.widget.LinearLayout(a);
            l.setOrientation(android.widget.LinearLayout.VERTICAL);
            l.setGravity(android.view.Gravity.BOTTOM);
            l.setPadding(Ui.dp(24), 0, Ui.dp(24), Ui.dp(60));
            l.addView(Ui.text(a, "1위 곡", 14f, Ui.bold, 0xCCFFFFFF));
            l.addView(Ui.text(a, "春日影", 40f, Ui.heavy, 0xFFFFFFFF));
            l.addView(Ui.text(a, "MyGO!!!!! · 212번 재생", 16f, Ui.medium, 0xE6FFFFFF));
            f.addView(l);
            f.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY));
            f.layout(0, 0, W, H);
            Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            f.draw(new Canvas(b));
            try (FileOutputStream o = new FileOutputStream(new File(OUT, "aura_" + names[i] + ".png"))) { assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, o)); }
        }
    }

    /** The hour pushed up from inside the snake's belly, for a few hours. */
    @Test public void snakeBulge() throws Exception {
        RuntimeEnvironment.setQualifiers("ko-w393dp-h852dp-xxhdpi");
        MainActivity a = Robolectric.buildActivity(MainActivity.class, new Intent(Intent.ACTION_MAIN)).setup().visible().get();
        idle(300);
        Bitmap plain = android.graphics.BitmapFactory.decodeResource(a.getResources(), R.drawable.snake_smooth);
        OUT.mkdirs();
        for (String t : new String[]{"23", "07", "18", "00", "08", "16", "04", "19"}) {
            long t0 = System.currentTimeMillis();
            Bitmap b = RecapSnake.bulge(plain, t);
            System.out.println("snake " + t + " " + (System.currentTimeMillis() - t0) + " ms");
            try (FileOutputStream o = new FileOutputStream(new File(OUT, "snake_" + t + ".png"))) { assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, o)); }
        }
        RecapStory.clockObject = -1;
    }

    /** Galaxy Tab S10+ class screens (about 1333 x 834 dp), lying down and standing up. */
    @Test public void storyTabletLandscape() throws Exception { story("ko-w1333dp-h834dp-mdpi", "tabL_", false); }

    @Test public void storyTabletPortrait() throws Exception { story("ko-w834dp-h1333dp-mdpi", "tabP_", false); }

    private void story(String qualifiers, String pre, boolean all) throws Exception {
        RuntimeEnvironment.setQualifiers(qualifiers);
        MainActivity a = Robolectric.buildActivity(MainActivity.class, new Intent(Intent.ACTION_MAIN)).setup().visible().get();
        idle(600);
        RecapStats.Report r = new RecapStats.Report();
        java.util.Calendar cal = java.util.Calendar.getInstance();
        r.period = RecapStats.month(cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1);
        r.totalMs = 41 * 3_600_000L; r.plays = 620; r.uniqueTracks = 212; r.artists = 64;
        r.prev = r.period.previous();
        r.prevTotalMs = 31 * 3_600_000L;
        String[] artists = {"MyGO!!!!!", "NewJeans", "aespa", "imase", "Bruno Mars", "YOASOBI", "IU", "Ado", "LE SSERAFIM", "ILLIT", "Kenshi Yonezu", "Aimer", "QWER", "Official HIGE DANdism"};
        for (int i = 0; i < artists.length; i++) r.topArtists.add(rank(artists[i], null, 80 - i * 5, (long) (9 * 3_600_000L / Math.pow(1.35, i))));
        String[] songs = {"春日影", "Ditto", "Supernova", "Night Dancer", "Locked out of Heaven"};
        for (int i = 0; i < 5; i++) r.topTracks.add(rank(songs[i], artists[i], 60 - i * 9, (6 - i) * 3_600_000L));
        r.exactEvents = 400; r.completedN = 300; r.skippedN = 40; r.exactMs = r.totalMs;
        for (int h = 0; h < 24; h++) r.hourMs[h] = (long) (Math.abs(Math.sin(h / 4.0)) * 3_600_000L) + (h == 23 ? 9_000_000L : 0);
        r.weekdayMs[4] = 9_000_000L;
        r.longestStreak = 23;
        r.newArtists.add(rank("Lilas Ikuta", null, 9, 1_800_000L));
        r.newTracks.add(rank("Biri-Biri", "YOASOBI", 9, 1_800_000L));
        String[] ms = {"2026-09", "2026-10", "2026-11", "2026-12"};
        for (int i = 0; i < ms.length; i++) { java.util.List<RecapStats.Rank> l = new java.util.ArrayList<>(); l.add(rank(artists[(i * 3) % artists.length], null, 9, 3_600_000L)); r.monthlyArtists.put(ms[i], l); }
        r.discoveryShare = 0.42f; r.diversity = 0.7f; r.concentration = 0.5f;
        // the period's playlist: made once, then refreshed in place, most played first
        RecapStats.Report pr = new RecapStats.Report();
        pr.period = r.period;
        for (int i = 0; i < 3; i++) { RecapStats.Rank t = rank("Song " + i, "Artist", 10 - i, 60_000L); t.uri = "content://media/external/audio/media/" + (500 + i); t.id = "local:" + (500 + i); pr.topTracks.add(t); }
        UnifiedPlaylist.Playlist p1 = RecapUi.periodPlaylist(a, pr);
        pr.topTracks.remove(2);
        UnifiedPlaylist.Playlist p2 = RecapUi.periodPlaylist(a, pr);
        assertTrue("one playlist per period", p1 != null && p2 != null && p1.id.equals(p2.id));
        assertTrue("refreshed in place", UnifiedPlaylist.get(a, p1.id).tracks.size() == 2);
        assertTrue("most played first", UnifiedPlaylist.get(a, p1.id).tracks.get(0).title.equals("Song 0"));

        // listener IDs: past periods' cards, one a year's (gold); the collection page
        RecapIds.issue(a, RecapStats.month(2026, 8), 1);
        RecapIds.issue(a, RecapStats.month(2026, 9), 1);
        RecapIds.issue(a, RecapStats.month(2026, 10), 5);
        RecapIds.issue(a, RecapStats.season(2026, 3), 2);
        RecapIds.issue(a, RecapStats.year(2025), 6);
        RecapIds.issue(a, RecapStats.current(RecapStats.MONTH, System.currentTimeMillis()), 3);
        assertTrue("only periods that are over", RecapIds.all(a).size() == 5);
        assertTrue("four types collected", RecapIds.collected(RecapIds.all(a)) == 4);
        if (all) {
            a.push(new RecapIds.IdsPage(a));
            idle(1500);
            shot(a, "ids_page");
            a.pop();
            idle(600);
        }

        RecapArt.Look look = RecapArt.look(a, r, System.currentTimeMillis());
        Method show = RecapStory.class.getDeclaredMethod("show", MainActivity.class, RecapStats.Report.class, RecapArt.Look.class);
        show.setAccessible(true);
        show.invoke(null, a, r, look);
        idle(900);
        RecapStory s = null;
        for (int i = 0; i < a.root.getChildCount(); i++) if (a.root.getChildAt(i) instanceof RecapStory) s = (RecapStory) a.root.getChildAt(i);
        assertTrue("story open", s != null);
        java.lang.reflect.Field pf = RecapStory.class.getDeclaredField("pages");
        pf.setAccessible(true);
        int n = ((java.util.List<?>) pf.get(s)).size();
        Method go = RecapStory.class.getDeclaredMethod("go", int.class);
        go.setAccessible(true);
        for (int i = 0; i < n; i++) {
            go.invoke(s, i);
            if (i == 1) { idle(130); shot(a, pre + "01_dive_a"); idle(130); shot(a, pre + "01_dive_b"); }
            idle(i == 2 ? 5200 : 2400);
            shot(a, pre + String.format("%02d", i));
            RecapProps.Elevator lift = find(s, RecapProps.Elevator.class);
            if (lift != null) {
                for (long at : new long[]{900, 1500, 2700}) { lift.at(at); idle(40); shot(a, pre + "_lift_" + at); }
                lift.at(-1);
            }
            RecapHole hole = findHole(s);
            if (hole != null) {
                // the blue hole, moment by moment
                for (long at : !all ? new long[]{3300, 4100, hole.settles() + 1200} : new long[]{2700, 3800, 6200, 6800, 7500, 7900, 8150, 8700, 9150, 9450, 9750, hole.settles() + 1200}) {
                    hole.at(at);
                    idle(40);
                    shot(a, pre + "_hole_" + at);
                }
                if (all) {
                    // swiping up brings the second, then the third best fit up large
                    long e0 = hole.settles() + 1500;
                    hole.at(e0); idle(40);
                    assertTrue("swipe up", hole.swipe(1));
                    hole.at(e0 + 300); idle(40); shot(a, pre + "_swipe_mid");
                    hole.at(e0 + 900); idle(40); shot(a, pre + "_swipe_2");
                    hole.at(e0 + 1000); assertTrue("swipe up again", hole.swipe(1));
                    hole.at(e0 + 1900); idle(40); shot(a, pre + "_swipe_3");
                    assertTrue("nothing past the third", !hole.swipe(1));
                }
                hole.at(-1);
            }
            if (i == 3) {
                // the quiz: pick a wrong name
                View pick = findText(s, artists[2]);
                assertTrue("quiz choice", pick != null);
                pick.performClick();
                idle(900);
                shot(a, pre + "03b_quiz_answered");
            }
        }
    }

    private static RecapHole findHole(View v) {
        if (v instanceof RecapHole) return (RecapHole) v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = g.getChildCount() - 1; i >= 0; i--) { RecapHole h = findHole(g.getChildAt(i)); if (h != null) return h; }
        }
        return null;
    }

    private static <T extends View> T find(View v, Class<T> type) {
        if (type.isInstance(v)) return type.cast(v);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = g.getChildCount() - 1; i >= 0; i--) { T f = find(g.getChildAt(i), type); if (f != null) return f; }
        }
        return null;
    }
}
