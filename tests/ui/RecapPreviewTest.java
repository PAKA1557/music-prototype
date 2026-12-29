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
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class RecapPreviewTest {
    @org.junit.After public void drawn() { RecapWeb.enabled = true; }

    private static void idle(int ms) {
        for (int i = 0; i < ms; i += 16) Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
    }

    private static View find(View v, String label) {
        if (v instanceof TextView && label.contentEquals(((TextView) v).getText())) return v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = find(group.getChildAt(i), label);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static void shot(View v, String name) throws Exception {
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        try (FileOutputStream out = new FileOutputStream(new File(System.getProperty("prism.output"), name + ".png"))) {
            assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, out));
        }
    }

    @Test public void libraryAndReportUseTheSameYear() throws Exception {
        java.util.Locale.setDefault(java.util.Locale.KOREA);
        RuntimeEnvironment.setQualifiers("ko-rKR-w360dp-h800dp-xhdpi");
        MainActivity a = Robolectric.buildActivity(MainActivity.class, new Intent(Intent.ACTION_MAIN)).setup().visible().get();
        Listen.clearForTest(a);
        long now = System.currentTimeMillis();
        Listen.importAll(a, RecapUiTest.backup(now));
        RecapStats.invalidate();
        a.onTab(2, false);
        settle();
        RecapStats.Period main = RecapStats.mainPeriod(now);
        boolean year = main.kind == RecapStats.YEAR;
        assertNotNull(find(a.currentPage().content, a.getString(year ? R.string.recap_card_note_year : R.string.recap_card_note)));
        Pages.RecapPage page = new Pages.RecapPage(a, 1);
        a.push(page);
        settle();
        assertEquals(RecapUi.name(a, main), page.title);
        if (year) assertNotNull(find(page.content, RecapUi.period(a, main) + " · " + a.getString(main.isCurrent(now) ? R.string.rc_year_so_far : R.string.rc_year_complete)));
        shot(a.root, "main_report");
    }

    private static void settle() throws Exception {
        for (int i = 0; i < 25; i++) { Thread.sleep(30); idle(100); }
    }

    @Test public void sampleStoriesWithEmptyHistory() throws Exception {
        RecapWeb.enabled = false;   // the painted cards
        java.util.Locale.setDefault(java.util.Locale.KOREA);
        RuntimeEnvironment.setQualifiers("ko-rKR-w360dp-h800dp-xhdpi");
        MainActivity a = Robolectric.buildActivity(MainActivity.class, new Intent(Intent.ACTION_MAIN)).setup().visible().get();
        Listen.clearForTest(a);
        RecapStats.invalidate();
        Pages.RecapPage page = new Pages.RecapPage(a, 1);
        a.push(page);
        idle(600);
        assertTrue(find(page.content, a.getString(R.string.rc_preview)).performClick());
        idle(300);
        shot(a.root, "sample_picker");
        Method go = RecapStory.class.getDeclaredMethod("go", int.class);
        go.setAccessible(true);
        Field pages = RecapStory.class.getDeclaredField("pages");
        pages.setAccessible(true);
        Field card = RecapStory.class.getDeclaredField("card");
        card.setAccessible(true);
        Method finish = RecapStory.class.getDeclaredMethod("finish");
        finish.setAccessible(true);
        int playlistCount = UnifiedPlaylist.list(a).size();
        Player.Track before = Player.track;
        for (int i = 0; i < 4; i++) {
            String label = i < 3 ? a.getResources().getStringArray(R.array.rc_seasons)[i + 1] : a.getString(R.string.rc_sample_year);
            View button = find(page.content, label);
            assertTrue(label, button.isShown() && button.performClick());
            RecapStory s = null;
            for (int tries = 0; tries < 160 && s == null; tries++) {
                Thread.sleep(25);
                idle(32);
                for (int j = 0; j < a.root.getChildCount(); j++) {
                    if (a.root.getChildAt(j) instanceof RecapStory) s = (RecapStory) a.root.getChildAt(j);
                }
            }
            assertNotNull(label, s);
            int count = ((List<?>) pages.get(s)).size();
            assertEquals(i == 3 ? 14 : 11, count);
            for (int j = 0; j < count - 1; j++) {
                if (j > 0) go.invoke(s, j);
                idle(150);
                assertTrue("illustrated card " + j, card.get(s) instanceof RecapScenes.SceneView);
            }
            go.invoke(s, count - 1);
            idle(300);
            assertNull(card.get(s));
            finish.invoke(s);
            idle(450);
            assertSame(page, a.currentPage());
            assertFalse(s.isAttachedToWindow());
            assertTrue(RecapIds.all(a).isEmpty());
            assertEquals(playlistCount, UnifiedPlaylist.list(a).size());
            assertSame(before, Player.track);
            assertTrue(Listen.events(true).isEmpty());
        }
    }
}
