package com.oneuibook.prism;

import static org.junit.Assert.*;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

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

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.List;

/** The season and year stories from the first card to the report behind the listener ID. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class RecapFinishTest {
    private MainActivity a;

    private static void idle(long ms) { for (long t = 0; t < ms; t += 16) Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)); }

    private static void settle(long ms) throws Exception { for (long t = 0; t < ms; t += 100) { Thread.sleep(40); idle(100); } }

    @Before public void open() throws Exception {
        RecapWeb.enabled = false;   // the painted cards; the drawn ones have a test of their own
        java.util.Locale.setDefault(java.util.Locale.KOREA);
        RuntimeEnvironment.setQualifiers("ko-rKR-w360dp-h780dp-xhdpi");
        android.app.Application app = RuntimeEnvironment.getApplication();
        MainActivity.prefs(app).edit().putBoolean("ytm_only", true).commit();
        Listen.clearForTest(app);
        Listen.importAll(app, RecapUiTest.backup(System.currentTimeMillis()));
        RecapStats.invalidate();
        a = Robolectric.buildActivity(MainActivity.class, new Intent(Intent.ACTION_MAIN)).setup().visible().get();
        idle(500);
    }

    @After public void time() { RecapWeb.enabled = true; Listen.clearForTest(RuntimeEnvironment.getApplication()); RecapStats.invalidate(); }

    private RecapStory show(RecapStats.Report r) throws Exception {
        Method show = RecapStory.class.getDeclaredMethod("show", MainActivity.class, RecapStats.Report.class, RecapArt.Look.class);
        show.setAccessible(true);
        show.invoke(null, a, r, null);
        settle(300);
        return story();
    }

    private RecapStory story() {
        for (int i = a.root.getChildCount() - 1; i >= 0; i--) if (a.root.getChildAt(i) instanceof RecapStory) return (RecapStory) a.root.getChildAt(i);
        return null;
    }

    private static Object field(Object o, String n) throws Exception { Field f = RecapStory.class.getDeclaredField(n); f.setAccessible(true); return f.get(o); }

    private static void set(Object o, String n, Object v) throws Exception { Field f = RecapStory.class.getDeclaredField(n); f.setAccessible(true); f.set(o, v); }

    private static void go(RecapStory s, int i) throws Exception { Method g = RecapStory.class.getDeclaredMethod("go", int.class); g.setAccessible(true); g.invoke(s, i); }

    private static void tap(View v, float x) {
        long t = android.os.SystemClock.uptimeMillis();
        for (int act : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) { MotionEvent e = MotionEvent.obtain(t, t, act, x, 600, 0); v.dispatchTouchEvent(e); e.recycle(); }
    }

    private int depth() { int n = 0; for (int i = 0; i < 4; i++) n += a.currentPage() instanceof Pages.RecapPage ? 1 : 0; return stack().size(); }

    private List<?> stack() {
        try {
            Field t = MainActivity.class.getDeclaredField("tabs"), i = MainActivity.class.getDeclaredField("tab");
            t.setAccessible(true); i.setAccessible(true);
            Object nav = ((Object[]) t.get(a))[i.getInt(a)];
            Field s = nav.getClass().getDeclaredField("stack");
            s.setAccessible(true);
            return (List<?>) s.get(nav);
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    private void shot(String name) throws Exception {
        View d = a.getWindow().getDecorView();
        Bitmap b = Bitmap.createBitmap(d.getWidth(), d.getHeight(), Bitmap.Config.ARGB_8888);
        d.draw(new Canvas(b));
        RecapCardsTest.save(b, name);
    }

    @Test public void everyPageAndTheIdLast() throws Exception {
        for (RecapStats.Report r : new RecapStats.Report[]{RecapSample.winter(), RecapSample.year()}) {
            boolean year = r.period.kind == RecapStats.YEAR;
            RecapStory s = show(r);
            List<?> pages = (List<?>) field(s, "pages");
            assertEquals(year ? 14 : 11, pages.size());
            for (int i = 0; i < pages.size(); i++) {
                go(s, i);
                settle(2600);
                // as if most of the page's time had passed
                Field ms = pages.get(i).getClass().getDeclaredField("ms");
                ms.setAccessible(true);
                boolean last = i == pages.size() - 1;
                set(s, "pageStart", System.currentTimeMillis() - (long) (ms.getLong(pages.get(i)) * .85));
                idle(50);
                if (last) { RecapHole h = hole(s); assertNotNull(h); h.at(RecapHole.pageMs(false) - 2000); idle(100); }
                shot((year ? "story_y" : "story_w") + (i + 1));
            }
            s.close();
            idle(500);
            assertNull(story());
        }
    }

    private static RecapHole hole(View v) throws Exception { Method f = RecapStory.class.getDeclaredMethod("findHole", View.class); f.setAccessible(true); return (RecapHole) f.invoke(null, v); }

    @Test public void theLastPageOpensOneReport() throws Exception {
        RecapStats.Report r = RecapStats.compute(RecapStats.load(a), RecapStats.current(RecapStats.YEAR, System.currentTimeMillis()));
        int before = depth();
        RecapStory s = show(r);
        int n = ((List<?>) field(s, "pages")).size();
        go(s, n - 1);
        idle(100);
        assertEquals(before, depth());
        // its time runs out and it is tapped in the same moment, twice
        set(s, "pageStart", System.currentTimeMillis() - 60_000);
        tap(s, 650);
        tap(s, 650);
        ((Runnable) field(s, "ticker")).run();
        settle(1500);
        assertNull("the story is gone", story());
        assertEquals("one report", before + 1, depth());
        assertTrue(a.currentPage() instanceof Pages.RecapPage);
        Method showing = Pages.RecapPage.class.getDeclaredMethod("showing", RecapStats.Period.class);
        showing.setAccessible(true);
        for (int i = 0; i < 40 && !(Boolean) showing.invoke(a.currentPage(), r.period); i++) settle(200);
        assertTrue("of the same year", (Boolean) showing.invoke(a.currentPage(), r.period));
        // again from that report: it is not stacked a second time
        s = show(r);
        go(s, n - 1);
        tap(s, 650);
        settle(800);
        assertNull(story());
        assertEquals("still one report", before + 1, depth());
    }

    @Test public void theLastPageEndsByItself() throws Exception {
        RecapStats.Report r = RecapStats.compute(RecapStats.load(a), RecapStats.current(RecapStats.YEAR, System.currentTimeMillis()));
        int before = depth();
        RecapStory s = show(r);
        go(s, ((List<?>) field(s, "pages")).size() - 1);
        set(s, "pageStart", System.currentTimeMillis() - 60_000);
        settle(800);
        assertNull(story());
        assertEquals(before + 1, depth());
    }

    @Test public void leavingOnTheWayOpensNothing() throws Exception {
        int before = depth();
        RecapStory s = show(RecapSample.winter());
        go(s, ((List<?>) field(s, "pages")).size() - 1);
        idle(50);
        a.onBackPressed();                                  // back on the very last page is still leaving
        set(s, "pageStart", System.currentTimeMillis() - 60_000);
        ((Runnable) field(s, "ticker")).run();
        tap(s, 650);
        settle(600);
        assertNull(story());
        assertEquals(before, depth());
        // a month's story has no report behind it: its last tap closes, as before
        RecapStats.Report m = RecapSample.winter();
        m.period = RecapStats.month(2026, 1);
        s = show(m);
        go(s, ((List<?>) field(s, "pages")).size() - 1);
        tap(s, 650);
        settle(600);
        assertNull(story());
        assertEquals(before, depth());
    }

    @Test public void holdingAndLeavingTheAppStopTheClock() throws Exception {
        RecapStory s = show(RecapSample.winter());
        go(s, 1);
        settle(1500);
        long t = android.os.SystemClock.uptimeMillis();
        MotionEvent d = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 650, 600, 0);
        s.dispatchTouchEvent(d);
        assertTrue((Boolean) field(s, "paused"));
        long left = System.currentTimeMillis() - (Long) field(s, "pageStart");
        Thread.sleep(400);
        MotionEvent c = MotionEvent.obtain(t, t, MotionEvent.ACTION_CANCEL, 650, 600, 0);
        s.dispatchTouchEvent(c);
        assertTrue(System.currentTimeMillis() - (Long) field(s, "pageStart") - left < 250);
        s.dispatchWindowVisibilityChanged(View.GONE);
        assertTrue((Boolean) field(s, "paused"));
        s.dispatchWindowVisibilityChanged(View.VISIBLE);
        assertFalse((Boolean) field(s, "paused"));
    }

    /** The report of a season from the top to the end, also in Japanese (every type name has to be there). */
    @Test public void theReport() throws Exception {
        RecapStats.Meta real = RecapStats.meta;
        RecapStats.meta = new RecapStats.Meta() {
            @Override public int releaseYear(RecapStats.Row r) { return 2014 + Math.abs(r.name.hashCode()) % 12; }
            @Override public String genre(String x) { String[] g = {"K-Pop", "Rock", "Ballad", "Jazz"}; return g[Math.abs(x.hashCode()) % 4]; }
            @Override public String country(String x) { return x.startsWith("MyGO") || x.startsWith("imase") ? "JP" : x.startsWith("Lady") || x.startsWith("Bruno") ? "US" : "KR"; }
        };
        try {
            for (int kind : new int[]{RecapStats.SEASON, RecapStats.YEAR}) {
                RecapStats.Period p = RecapStats.current(kind, System.currentTimeMillis());
                Pages.RecapPage page = new Pages.RecapPage(a, p);
                a.push(page);
                settle(3500);
                View all = page.content;
                Bitmap b = Bitmap.createBitmap(all.getWidth(), Math.min(all.getHeight(), 16000), Bitmap.Config.ARGB_8888);
                Canvas cv = new Canvas(b);
                cv.drawColor(Ui.bg());
                all.draw(cv);
                RecapCardsTest.save(b, kind == RecapStats.YEAR ? "report_year" : "report_season");
                assertTrue(all.getHeight() > 3000);
            }
        } finally { RecapStats.meta = real; }
        for (String lang : new String[]{"ja", "en", "ko"}) {
            android.content.res.Configuration cfg = new android.content.res.Configuration(a.getResources().getConfiguration());
            cfg.setLocale(new java.util.Locale(lang));
            android.content.res.Resources rs = a.createConfigurationContext(cfg).getResources();
            assertEquals(lang, RecapStory.TOTAL_TYPES, rs.getStringArray(R.array.rc_personas).length);
            assertEquals(lang, RecapStory.TOTAL_TYPES, rs.getStringArray(R.array.rc_persona_notes).length);
        }
    }
}
