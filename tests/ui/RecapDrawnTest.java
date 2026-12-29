package com.oneuibook.prism;

import static org.junit.Assert.*;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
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
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** The drawn cards: how a story is shuffled, what the page is told, and how the story and the page work together. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class RecapDrawnTest {
    private static final long MIN = 60_000L, DAY = 86_400_000L;
    private MainActivity a;
    private final RecapStats.Meta real = RecapStats.meta;

    private static void idle(long ms) { for (long t = 0; t < ms; t += 16) Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)); }

    @Before public void open() throws Exception {
        java.util.Locale.setDefault(java.util.Locale.KOREA);
        RuntimeEnvironment.setQualifiers("ko-rKR-w360dp-h780dp-xhdpi");
        android.app.Application app = RuntimeEnvironment.getApplication();
        MainActivity.prefs(app).edit().putBoolean("ytm_only", true).commit();
        Listen.clearForTest(app);
        RecapStats.invalidate();
        RecapStats.meta = new RecapStats.Meta() {
            @Override public int releaseYear(RecapStats.Row r) { return 2014 + Math.abs(r.name.hashCode()) % 9; }
            @Override public String genre(String x) { return new String[]{"K-Pop", "Rock", "Ballad", "Jazz"}[Math.abs(x.hashCode()) % 4]; }
            @Override public String country(String x) { return new String[]{"KR", "JP", "US", "GB", "BR", "SE"}[Math.abs(x.hashCode() / 7) % 6]; }
        };
        a = Robolectric.buildActivity(MainActivity.class, new Intent(Intent.ACTION_MAIN)).setup().visible().get();
        idle(400);
    }

    @After public void after() { RecapStats.meta = real; RecapWeb.enabled = true; RecapStats.invalidate(); }

    // ------------------------------------------------------------------ the shuffle

    private static final Set<String> ALL = new HashSet<>(Arrays.asList("open", "seasons", "fl", "bands", "found", "late", "firstday", "hour", "day", "streak", "age", "rivals", "world",
            "again", "repeat", "album", "climb", "artist", "song", "quiz", "rewind", "encore", "id"));

    private static List<String> keys(List<RecapDeck.Card> l) { List<String> k = new ArrayList<>(); for (RecapDeck.Card c : l) k.add(c.k); return k; }

    @Test public void shuffles() {
        List<String> doodles = Arrays.asList("repeat", "age", "climb", "found"), surprises = Arrays.asList("quiz", "rewind", "encore");
        for (int s = 0; s < 4; s++) {
            Set<String> orders = new HashSet<>(), seen = new HashSet<>();
            for (int seed = 1; seed <= 400; seed++) {
                List<RecapDeck.Card> l = RecapDeck.draw(s, ALL, 23, seed);
                List<String> k = keys(l);
                assertEquals(l.toString(), RecapDeck.draw(s, ALL, 23, seed).toString());
                assertEquals(s + ": " + k, s == 0 ? 18 : 15, k.size());
                assertEquals("no card twice", k.size(), new HashSet<>(k).size());
                assertEquals("open", k.get(0));
                assertEquals(s == 0 ? "seasons" : "fl", k.get(1));
                int id = k.indexOf("id");
                assertTrue(id == k.size() - 1 || (id == k.size() - 2 && k.get(k.size() - 1).equals("encore")));
                assertEquals("one surprise", 1, k.stream().filter(surprises::contains).count());
                if (k.contains("quiz")) assertEquals(k.indexOf("song") - 1, k.indexOf("quiz"));
                if (k.contains("rewind")) assertTrue(k.indexOf("rewind") >= 4 && k.indexOf("rewind") < k.indexOf("song"));
                boolean thing = false;
                for (int i = 0; i < l.size(); i++) {
                    RecapDeck.Card c = l.get(i);
                    if (i > 0) assertFalse(k.toString(), doodles.contains(c.k) && doodles.contains(k.get(i - 1)));
                    if (c.look == 1) assertTrue(RecapDeck.ALT.get(s).contains(c.k));
                    if (c.look == 2) assertTrue(RecapDeck.THING.get(s).contains(c.k));
                    if (s == 0 && c.k.equals("artist")) assertNotEquals("no altarpiece without a picture", 2, c.look);
                    thing |= c.look == 2;
                    seen.add(c.toString());
                }
                assertTrue("one real thing in every story", thing);
                orders.add(k.toString());
            }
            assertTrue(orders.size() > 300);
            for (String k : RecapDeck.THING.get(s)) assertTrue(s + k, seen.contains(k + "2") || (s == 0 && k.equals("artist")));
            for (String k : RecapDeck.ALT.get(s)) assertTrue(s + k, seen.contains(k + "1"));
        }
        Set<String> altar = new HashSet<>(ALL);
        altar.add("altar");
        for (int seed = 1; seed < 50; seed++) for (RecapDeck.Card c : RecapDeck.draw(0, altar, 23, seed)) if (c.k.equals("artist")) assertEquals(2, c.look);
        // a daytime hour never gets the night sky
        for (int s = 0; s < 4; s++) for (int seed = 1; seed < 50; seed++) for (RecapDeck.Card c : RecapDeck.draw(s, ALL, 14, seed)) if (c.k.equals("hour")) assertEquals(2, c.look);
        // hardly any records: whatever is there, and never a crash
        Random r = new Random(3);
        for (int seed = 1; seed < 2000; seed++) {
            Set<String> few = new HashSet<>(Arrays.asList("open", "id"));
            for (String k : ALL) if (r.nextInt(3) == 0) few.add(k);
            if (!few.contains("song")) few.remove("quiz");
            List<String> k = keys(RecapDeck.draw(seed % 4, few, r.nextInt(24), seed));
            for (String x : k) assertTrue(few.contains(x));
            assertEquals("open", k.get(0));
        }
    }

    // ------------------------------------------------------------------ the figures

    private static RecapStats.Row play(String song, String artist, long when, long heard) {
        RecapStats.Row r = new RecapStats.Row();
        r.id = r.name = song; r.artist = artist; r.album = "앨범 " + artist; r.when = when; r.ms = heard; r.len = r.dur = 200_000L; r.exact = true;
        r.counted = heard > 30_000; r.plays = r.counted ? 1 : 0; r.skipped = heard < 30_000;
        return r;
    }

    /** Two years of listening: enough for every card. */
    private static RecapStats.Data years() {
        RecapStats.Data d = new RecapStats.Data();
        Random r = new Random(11);
        String[] artists = {"여름잠", "소요", "은파", "유월", "해질녘", "하루나기", "모래", "종이배", "새벽달", "너머", "The Long Afternoon", "Marten"};
        long from = RecapSample.at(2025, 1, 2, 0);
        for (int day = 0; day < 720; day++) {
            if (r.nextInt(12) == 0) continue;
            int n = 5 + r.nextInt(14), hour = r.nextInt(4) == 0 ? 8 : 21;
            for (int i = 0; i < n; i++) {
                int who = Math.min(artists.length - 1, (int) Math.abs(r.nextGaussian() * 4 + day / 180.0));
                d.rows.add(play(artists[who] + " " + (1 + r.nextInt(6)), artists[who], RecapSample.at(2025, 1, 2 + day, hour) + i * 4 * MIN, 190_000));
            }
        }
        long y = RecapSample.at(2026, 1, 1, 0);
        for (int i = 0; i < 5; i++) d.rows.add(play("넘기는 곡", "은파", y + (20 + i * 9) * DAY + 13 * 3_600_000L, 4_000));
        d.rows.add(play("한 번만", "하루나기", RecapSample.at(2026, 4, 4, 4) + 44 * MIN, 190_000));
        for (long at : new long[]{RecapSample.at(2025, 12, 28, 20), RecapSample.at(2026, 1, 3, 20), RecapSample.at(2026, 1, 4, 20), RecapSample.at(2026, 1, 11, 20), RecapSample.at(2026, 12, 10, 20)})
            d.rows.add(play("오랜만", "해질녘", at, 190_000));
        d.rows.sort((p, q) -> Long.compare(p.when, q.when));
        d.now = RecapSample.at(2026, 12, 20, 12);
        d.since = from;
        return d;
    }

    @Test public void figures() {
        RecapStats.Report r = RecapStats.compute(years(), RecapStats.year(2026));
        RecapExtra x = r.extra;
        assertEquals("오랜만", x.again.name);
        assertEquals(RecapSample.at(2026, 1, 11, 20), x.againOut);
        assertEquals(RecapSample.at(2026, 12, 10, 20), x.againBack);
        assertEquals(2, x.againRuns.size());
        assertArrayEquals(new long[]{RecapSample.at(2025, 12, 28, 0), RecapSample.at(2025, 12, 28, 0)}, x.againRuns.get(0));
        assertArrayEquals(new long[]{RecapSample.at(2026, 1, 3, 0), RecapSample.at(2026, 1, 4, 0)}, x.againRuns.get(1));
        assertEquals("넘기는 곡", x.skipped.name);
        assertEquals(5, x.skips);
        assertEquals("한 번만", x.once.name);
        assertTrue(x.countries.size() >= 3);
        for (int i = 1; i < x.countries.size(); i++) assertTrue(x.countries.get(i - 1).ms >= x.countries.get(i).ms);
        assertEquals(r.topDay, RecapStats.dayOf(x.dayLast.when));
        List<Integer> h = RecapExtra.nextHours(r);
        assertFalse(h.contains(r.peakHour()));
        assertTrue(r.hourMs[h.get(0)] >= r.hourMs[h.get(1)]);
        // an estimate has no date to show
        RecapStats.Data old = new RecapStats.Data();
        for (int i = 0; i < 6; i++) { RecapStats.Row q = play("옛 곡 " + i, i % 2 == 0 ? "여름잠" : "소요", RecapSample.at(2026, 4, 15, 0), 9 * MIN); q.exact = false; q.plays = 3; old.rows.add(q); }
        old.now = RecapSample.at(2026, 5, 20, 0);
        RecapStats.Report e = RecapStats.compute(old, RecapStats.season(2026, 2));
        Set<String> has = RecapExtra.cards(e, false);
        for (String k : new String[]{"world", "encore", "rewind", "again", "day", "hour", "fl", "repeat", "streak"}) assertFalse(k, has.contains(k));
        assertTrue(has.contains("song"));
    }

    private static final RecapWeb.Host NOBODY = new RecapWeb.Host() {
        @Override public void loaded() {} @Override public void ready(int i, int ink, long ms, String spoken) {} @Override public void at(int i, float u) {}
        @Override public void done(int i) {} @Override public void failed(int i) {} @Override public void lost() {}
    };

    /** Writes what the page would be given, for every season, listener and language: tests/recap/play.js draws them all. */
    @Test public void whatThePageIsTold() throws Exception {
        File out = new File(System.getProperty("prism.output"), "recap");
        out.mkdirs();
        RecapStats.Data d = years();
        for (String lang : new String[]{"ko", "en", "ja"}) {
            RuntimeEnvironment.setQualifiers("+" + (lang.equals("ko") ? "ko-rKR" : lang.equals("ja") ? "ja-rJP" : "en-rUS"));
            for (int s = 0; s < 4; s++) for (String who : new String[]{"sample", "real"}) {
                RecapStats.Period p = s == 0 ? RecapStats.year(2026) : RecapStats.season(2026, s + 1);
                RecapStats.Report r = who.equals("real") ? RecapStats.compute(d, p) : s == 0 ? RecapSample.year() : RecapSample.season(s + 1, 8742);
                boolean sample = who.equals("sample") && s == 0;
                Set<String> has = RecapExtra.cards(r, sample);
                if (who.equals("sample")) for (String k : ALL) if (!Arrays.asList(s == 0 ? new String[]{"fl", "climb"} : new String[]{"seasons", "bands", "found", "late", "firstday", "rivals"}).contains(k)) assertTrue(s + " " + k, has.contains(k));
                List<RecapDeck.Card> cards = new ArrayList<>();
                // every drawing this listener could get
                for (String k : has) {
                    if (k.equals("id") || k.equals("altar") || k.equals("late")) continue;
                    if (Arrays.asList("quiz", "rewind", "encore").contains(k)) { cards.add(new RecapDeck.Card(k, s, 0, 5)); continue; }
                    if (Arrays.asList("fl", "climb").contains(k) && s == 0) continue;
                    if (Arrays.asList("seasons", "bands", "found", "firstday", "rivals").contains(k) && s != 0) continue;
                    if (!k.equals("open") || s == 2) cards.add(new RecapDeck.Card(k, s, 0, 5));
                    if (RecapDeck.ALT.get(s).contains(k)) cards.add(new RecapDeck.Card(k, s, 1, 5));
                    if (RecapDeck.THING.get(s).contains(k) && (s != 0 || !k.equals("artist") || sample)) cards.add(new RecapDeck.Card(k, s, 2, 5));
                }
                cards.sort((p1, p2) -> p1.toString().compareTo(p2.toString()));
                RecapWeb w = RecapWeb.create(a, r, has, cards, null, sample, 24, NOBODY);
                String js = w.data();
                Files.write(new File(out, who + "-" + lang + "-" + s + ".js").toPath(), js.getBytes(StandardCharsets.UTF_8));
                JSONObject o = new JSONObject(js.substring("window.DATA=".length(), js.indexOf(";window.PLAY=")));
                assertEquals(lang, o.getString("lang"));
                assertFalse(js, js.contains("NaN") || js.contains(":null"));
                if (o.has("bands")) {
                    JSONArray g = o.getJSONObject("bands").getJSONArray("genres");
                    long all = o.getJSONObject("bands").getLong("other");
                    for (int i = 0; i < g.length(); i++) { all += g.getJSONObject(i).getLong("min"); assertTrue(g.getJSONObject(i).getInt("m0") <= g.getJSONObject(i).getInt("m1")); }
                    assertTrue(Math.abs(all - r.totalMs / MIN) <= 3);
                }
                w.close();
            }
        }
    }

    @Test public void thePagesFilesAreInTheApp() throws Exception {
        RecapWeb w = RecapWeb.create(a, RecapSample.year(), RecapExtra.cards(RecapSample.year(), true), new ArrayList<>(), null, true, 24, NOBODY);
        String html;
        try (InputStream in = w.open("index.html")) { html = new String(in.readAllBytes(), StandardCharsets.UTF_8); }
        java.util.regex.Matcher f = java.util.regex.Pattern.compile("(?:src=\"|url\\()([^\")]+)").matcher(html);
        int n = 0;
        while (f.find()) try (InputStream in = w.open(f.group(1))) { assertTrue(f.group(1), in.read() >= 0); n++; }
        assertTrue(n >= 18);
        assertNull(w.open("altar.jpg"));
        assertNull(w.open("art/9.jpg"));
        w.close();
        assertEquals(0xFFF4F7FF, RecapWeb.colour("#f4f7ff"));
        assertEquals(0xFFFFFFFF, RecapWeb.colour("#fff"));
        assertEquals(0xFFFFFFFF, RecapWeb.colour("url(x)"));
    }

    // ------------------------------------------------------------------ the story and the page

    private static Object field(Object o, String n) throws Exception { Field f = RecapStory.class.getDeclaredField(n); f.setAccessible(true); return f.get(o); }

    private static int web(Object page) throws Exception { Field f = page.getClass().getDeclaredField("web"); f.setAccessible(true); return f.getInt(page); }

    private RecapStory story() {
        for (int i = a.root.getChildCount() - 1; i >= 0; i--) if (a.root.getChildAt(i) instanceof RecapStory) return (RecapStory) a.root.getChildAt(i);
        return null;
    }

    private static void go(RecapStory s, int i) throws Exception { Method g = RecapStory.class.getDeclaredMethod("go", int.class); g.setAccessible(true); g.invoke(s, i); }

    private static void tick(RecapStory s, long later) throws Exception {
        for (String n : new String[]{"pageStart", "shownAt"}) { Field f = RecapStory.class.getDeclaredField(n); f.setAccessible(true); f.setLong(s, f.getLong(s) - later); }
        ((Runnable) field(s, "ticker")).run();
    }

    @Test public void oneStory() throws Exception {
        RecapStory.preview(a, RecapSample.year());
        idle(400);
        RecapStory s = story();
        RecapWeb.Host page = (RecapWeb.Host) field(s, "drawn");
        List<?> pages = (List<?>) field(s, "pages");
        assertEquals(18, pages.size());
        int id = -1, at = 0;
        for (int i = 0; i < pages.size(); i++) {
            int w = web(pages.get(i));
            if (w >= 0) assertEquals(at++, w);
            else if (i > 0) { assertEquals("only the listener ID is the app's own", -1, id); id = i; }
        }
        assertTrue(id >= pages.size() - 2);
        page.loaded();
        int first = web(pages.get(0)) < 0 ? 1 : 0;
        go(s, first);
        assertFalse("nothing moves before the card is there", (Boolean) field(s, "webReady"));
        tick(s, 2000);
        assertEquals(first, field(s, "index"));
        page.ready(web(pages.get(first)) + 1, 0xFF112233, 6000, "다른 카드");
        assertFalse("another card's answer", (Boolean) field(s, "webReady"));
        page.ready(web(pages.get(first)), 0xFF112233, 6000, "카드의 말");
        idle(500);
        assertTrue((Boolean) field(s, "webReady"));
        assertEquals("카드의 말", ((View) field(s, "webSpoken")).getContentDescription());
        assertEquals(0, ((android.view.ViewGroup) field(s, "stage")).getChildCount());
        tick(s, 3000);
        assertEquals(first, field(s, "index"));
        tick(s, 6500);
        assertEquals("its time is over", first + 1, field(s, "index"));
        // a card that waits for the listener
        page.ready(web(pages.get(first + 1)), 0xFFFFFFFF, 0, "");
        tick(s, 60_000);
        assertEquals(first + 1, field(s, "index"));
        page.done(web(pages.get(first + 1)));
        assertEquals(first + 2, field(s, "index"));
        // one that cannot be drawn is passed over, and so is one that never answers
        page.failed(web(pages.get(first + 2)));
        assertEquals(first + 3, field(s, "index"));
        tick(s, 5000);
        assertEquals(first + 4, field(s, "index"));
        // held by a finger
        page.ready(web(pages.get(first + 4)), 0xFFFFFFFF, 6000, "");
        long t = android.os.SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 500, 600, 0);
        s.dispatchTouchEvent(down);
        assertTrue((Boolean) field(s, "paused"));
        MotionEvent up = MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP, 500, 600, 0);
        s.dispatchTouchEvent(up);
        assertEquals("a tap goes on", first + 5, field(s, "index"));
        // the listener ID between drawn cards, and the end
        go(s, id);
        idle(900);
        assertTrue(((android.view.ViewGroup) field(s, "stage")).getChildCount() > 0);
        assertEquals(0f, ((RecapWeb) field(s, "web")).view.getAlpha(), 0f);
        s.close();
        idle(500);
        assertNull(story());
        assertNull(field(s, "web"));
    }

    @Test public void withoutAWorkingPage() throws Exception {
        RecapStory.preview(a, RecapSample.season(3, 9385));
        idle(300);
        RecapStory s = story();
        List<?> pages = (List<?>) field(s, "pages");
        assertEquals(0, web(pages.get(0)));
        tick(s, 9000);   // no sign of life
        idle(200);
        assertNull(field(s, "web"));
        assertEquals(11, pages.size());
        assertTrue(field(s, "card") instanceof RecapScenes.SceneView);
        assertEquals(0, field(s, "index"));
        s.close();
        idle(500);
        // an old winter keeps its painted cards
        RecapStory.preview(a, RecapSample.winter());
        idle(300);
        assertNull(field(story(), "web"));
        assertEquals(11, ((List<?>) field(story(), "pages")).size());
        story().close();
        idle(500);
        // the same period comes out differently the next time
        List<String> orders = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            RecapStory.preview(a, RecapSample.season(2, 8742));
            idle(200);
            Field c = RecapWeb.class.getDeclaredField("cards");
            c.setAccessible(true);
            orders.add(c.get(field(story(), "web")).toString());
            story().close();
            idle(500);
        }
        assertEquals(3, new HashSet<>(orders).size());
    }

    // ------------------------------------------------------------------ the altarpiece

    @Test public void altarpiece() throws Exception {
        RecapStats.Report r = RecapSample.year();
        assertTrue(RecapAltar.possible(r));
        assertNull(RecapAltar.picture(a, r));
        List<String> nine = RecapData.nine(r);
        for (String lang : new String[]{"ko-rKR", "en-rUS", "ja-rJP"}) {
            RuntimeEnvironment.setQualifiers("+" + lang);
            String q = RecapAltar.request(a, nine);
            for (int i = 0; i < 9; i++) assertTrue(lang + " " + i, q.contains(": " + (i + 1) + " " + nine.get(i) + "\n"));
            assertFalse(q.contains("%"));
        }
        RuntimeEnvironment.setQualifiers("+ko-rKR");
        // a square picture: it always covers the frame, however far it is pushed
        RecapAltar.FitView v = new RecapAltar.FitView(a);
        v.layout(0, 0, 561, 701);
        android.widget.FrameLayout holder = new android.widget.FrameLayout(a);
        holder.addView(v);
        Bitmap square = Bitmap.createBitmap(500, 500, Bitmap.Config.ARGB_8888);
        square.eraseColor(0xFF336699);
        v.set(square);
        long t = 1000;
        for (int[] e : new int[][]{{MotionEvent.ACTION_DOWN, 300, 300}, {MotionEvent.ACTION_MOVE, 2300, 1900}, {MotionEvent.ACTION_UP, 2300, 1900}}) v.onTouchEvent(MotionEvent.obtain(t, t += 20, e[0], e[1], e[2], 0));
        Bitmap done = v.result();
        assertEquals(RecapAltar.W, done.getWidth());
        assertEquals(RecapAltar.H, done.getHeight());
        for (int[] c : new int[][]{{2, 2}, {RecapAltar.W - 3, 2}, {2, RecapAltar.H - 3}, {RecapAltar.W - 3, RecapAltar.H - 3}}) assertEquals(0xFF336699, done.getPixel(c[0], c[1]));
        assertTrue(RecapAltar.save(a, 2026, nine, done));
        assertNotNull(RecapAltar.picture(a, r));
        assertTrue(RecapExtra.cards(r, true).contains("altar"));
        RecapWeb own = RecapWeb.create(a, r, RecapExtra.cards(r, true), Arrays.asList(new RecapDeck.Card("artist", 0, 2, 1)), RecapAltar.picture(a, r), false, 24, NOBODY);
        try (InputStream in = own.open("altar.jpg")) { assertEquals(RecapAltar.W, android.graphics.BitmapFactory.decodeStream(in).getWidth()); }
        assertTrue(own.data(), own.data().replace("\\/", "/").contains("\"altar.jpg\""));
        own.close();
        Collections.swap(r.topArtists, 3, 4);
        assertNull("made for another ranking", RecapAltar.picture(a, r));
        assertTrue(RecapAltar.outdated(a, r));
        Collections.swap(r.topArtists, 3, 4);
        Pages.RecapPage under = new Pages.RecapPage(a, 1);
        a.push(under);
        idle(400);
        RecapAltar.MakePage page = new RecapAltar.MakePage(a, r);
        a.push(page);
        for (int i = 0; i < 12; i++) { Thread.sleep(40); idle(100); }
        shot("altar_make", page.content);
        RecapAltar.remove(a, 2026);
        assertNull(RecapAltar.picture(a, r));
        RecapAltar.FitPage fit = new RecapAltar.FitPage(a, r, android.net.Uri.parse("content://none"), page);
        a.push(fit);
        idle(400);
        RecapAltar.FitView in = find(fit.content);
        Bitmap sample;
        try (InputStream s = a.getAssets().open("recap/img/altar.webp")) { sample = android.graphics.BitmapFactory.decodeStream(s); }
        assertEquals(RecapAltar.W, sample.getWidth());
        assertEquals(RecapAltar.H, sample.getHeight());
        in.set(sample);
        idle(50);
        shot("altar_fit", fit.content);
    }

    private static RecapAltar.FitView find(View v) {
        if (v instanceof RecapAltar.FitView) return (RecapAltar.FitView) v;
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) { RecapAltar.FitView f = find(((android.view.ViewGroup) v).getChildAt(i)); if (f != null) return f; }
        return null;
    }

    private static void shot(String name, View v) throws Exception {
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        cv.drawColor(Ui.bg());
        v.draw(cv);
        RecapCardsTest.save(b, name);
    }

    // ------------------------------------------------------------------ winter belongs to the year

    @Test public void winterIsTheYearsRecap() {
        assertEquals("spring", RecapStats.season(2026, 2).key(), RecapStats.mainPeriod(RecapSample.at(2026, 3, 1, 0)).key());
        assertEquals("fall", RecapStats.season(2026, 4).key(), RecapStats.mainPeriod(RecapSample.at(2026, 11, 30, 23)).key());
        for (long t : new long[]{RecapSample.at(2026, 12, 1, 0), RecapSample.at(2026, 12, 31, 23), RecapSample.at(2027, 1, 1, 0), RecapSample.at(2027, 2, 28, 23)}) {
            assertEquals(RecapStats.year(2026).key(), RecapStats.mainPeriod(t).key());
            assertEquals(RecapStats.season(2026, 4).key(), RecapStats.current(RecapStats.SEASON, t).key());
        }
        RecapStats.Data d = years();
        for (RecapStats.Period p : RecapStats.periodsWithListening(d, RecapStats.SEASON)) assertNotEquals(1, p.sub);
        assertEquals(6, RecapStats.periodsWithListening(d, RecapStats.SEASON).size());
        assertEquals("the year still shows its winter's song", 4, RecapStats.compute(d, RecapStats.year(2026)).seasonTops.stream().filter(t -> t.top != null).count());
        // an ID of an old winter stays, no new one is made
        RecapIds.issue(a, RecapStats.season(2024, 1), 2);
        List<RecapIds.Entry> l = RecapIds.sync(a, d);
        int winters = 0;
        for (RecapIds.Entry e : l) if (RecapStats.oldWinter(e.period())) winters++;
        assertEquals(1, winters);
    }
}
