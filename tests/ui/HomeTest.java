package com.oneuibook.prism;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** YouTube Music Home: which blocks it shows and in what order, the greeting, and where the tabs' titles stand. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class HomeTest {
    private static final String PHONE = "ko-w393dp-h852dp-xxhdpi";
    private ActivityController<MainActivity> ctl;

    @Before public void setUp() {
        MainActivity.prefs(RuntimeEnvironment.getApplication()).edit().putBoolean("ytm_only", true).putString("theme", "dark").commit();
        for (UnifiedPlaylist.Playlist pl : new ArrayList<>(UnifiedPlaylist.list(RuntimeEnvironment.getApplication()))) UnifiedPlaylist.delete(RuntimeEnvironment.getApplication(), pl.id);
        Reco.Daily d = new Reco.Daily();
        d.seeds = 10;
        Reco.Mix x = new Reco.Mix();
        x.artists.add("검정치마");
        x.artists.add("잔나비");
        for (int i = 0; i < 20; i++) x.tracks.add(song("mix" + i, "믹스 곡 " + i));
        d.mixes.add(x);
        for (int i = 0; i < 12; i++) d.picks.add(song("pick" + i, "처음 듣는 노래 " + i));
        Reco.testDaily = d;
        fixtures(false);
    }

    @After public void tearDown() {
        if (ctl != null) ctl.pause().stop().destroy();
        YouTubeMusic.testFixtures = null;
        Reco.resetForTest();
        Ui.gStyle = false;
    }

    private static void fixtures(boolean empty) {
        YouTubeMusic.testFixtures = k -> {
            List<Widgets.Item> l = new ArrayList<>();
            if (empty) return l;
            for (int i = 0; i < 9; i++) {
                if (k.equals("home_albums")) l.add(album("앨범 " + i));
                else l.add(song(k.replaceAll("[^a-z]", "") + i, (k.equals("charts") ? "차트 곡 " : "다시 들을 곡 ") + (i + 1)));
            }
            return l;
        };
    }

    private static Widgets.Item song(String id, String title) {
        return YouTubeMusic.buildItem((id + "abcdefghijk").substring(0, 11), title, "가수", "", "", 200_000L);
    }

    private static Widgets.Item album(String title) {
        Widgets.Item it = new Widgets.Item();
        it.type = "ytm_album";
        it.id = "MPREb_" + title.hashCode();
        it.title = title;
        it.subtitle = "앨범 • 가수 이름";
        return it;
    }

    private MainActivity launch(String qualifiers, String style) {
        MainActivity.prefs(RuntimeEnvironment.getApplication()).edit().putString("player_style", style).commit();
        RuntimeEnvironment.setQualifiers(qualifiers);
        ctl = Robolectric.buildActivity(MainActivity.class).setup().visible();
        idle(900);
        return ctl.get();
    }

    private static void idle(int ms) { for (int t = 0; t < ms; t += 16) ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS); }

    private static TextView find(View v, String text) {
        if (v instanceof TextView && text.contentEquals(((TextView) v).getText())) return (TextView) v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            TextView f = find(((ViewGroup) v).getChildAt(i), text);
            if (f != null) return f;
        }
        return null;
    }

    private static int topOf(View v, ViewGroup in) {
        Rect r = new Rect();
        in.offsetDescendantRectToMyCoords(v, r);
        return r.top;
    }

    private static void shot(MainActivity a, String name) throws Exception {
        View d = a.getWindow().getDecorView();
        Bitmap b = Bitmap.createBitmap(d.getWidth(), d.getHeight(), Bitmap.Config.ARGB_8888);
        d.draw(new Canvas(b));
        File out = new File(System.getProperty("prism.output", "out"));
        out.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(out, name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }

    @Test public void blocksInOrder() throws Exception {
        UnifiedPlaylist.Playlist mine = UnifiedPlaylist.create(RuntimeEnvironment.getApplication(), "출근길", "");
        assertNotNull(mine);
        MainActivity a = launch(PHONE, "prism");
        assertOrder(a, "나를 위한 믹스", "다시 듣기", "내 플레이리스트", "맞춤 추천 앨범", "인기 차트");
        ViewGroup c = a.currentPage().content;
        assertNull("no recap banner", find(c, RecapUi.name(a)));
        assertNotNull("artist on the album cover", find(c, "가수 이름"));
        View mix = (View) find(c, "검정치마 믹스").getParent(), album = (View) find(c, "앨범 0").getParent().getParent();
        assertTrue("albums are larger than mixes", album.getWidth() > mix.getWidth() * 1.3f);
        assertNull("other shelves stay out", find(c, "charts"));
        assertNotNull(find(c, "차트 곡 1"));
        assertNotNull("rank", find(c, "1"));
        assertEquals("labels are grey, not white", Ui.text2(), find(c, "다시 듣기").getCurrentTextColor());
        shot(a, "home_blocks");
    }

    private static void assertOrder(MainActivity a, String... titles) {
        ViewGroup c = a.currentPage().content;
        int y = -1;
        for (String t : titles) {
            TextView v = find(c, t);
            assertNotNull(t, v);
            int top = topOf(v, c);
            assertTrue(t + " below the one before", top > y);
            y = top;
        }
    }

    @Test public void emptyBlocksStayHidden() {
        fixtures(true);
        MainActivity a = launch(PHONE, "prism");
        ViewGroup c = a.currentPage().content;
        assertNotNull(find(c, "나를 위한 믹스"));
        for (String t : new String[]{"다시 듣기", "내 플레이리스트", "맞춤 추천 앨범", "인기 차트"}) assertNull(t, find(c, t));
    }

    @Test public void greetingFollowsTheClock() {
        int[][] want = {{0, 3}, {4, 3}, {5, 0}, {11, 0}, {12, 1}, {17, 1}, {18, 2}, {23, 2}};
        for (int[] w : want) assertEquals("hour " + w[0], w[1], Pages.dayPart(w[0]));
        MainActivity a = launch(PHONE, "prism");
        TextView g = find(a.currentPage().titleView(), a.getString(Pages.greeting(Pages.dayPartNow())));
        assertNotNull("greeting beside the title", g);
        assertEquals("grey like the labels", Ui.text2(), g.getCurrentTextColor());
        assertNull("plain background on every tab", a.currentPage().content.getBackground());
    }

    @Test public void titlesShareTheButtonsLine() throws Exception {
        for (String style : new String[]{"prism", "oneui"}) {
            MainActivity a = launch(PHONE, style);
            RectFProbe pill = new RectFProbe(a);
            for (int tab = 0; tab < 4; tab++) {
                a.onTab(tab, false);
                idle(700);
                Page p = a.currentPage();
                int top = topOf(p.titleView(), p.content);
                assertEquals(style + " tab " + tab, Ui.statusInset + Ui.dp(12), top);
                assertEquals(style + " tab " + tab, Ui.dp(18), p.titleView().getLeft());
                float mid = top + p.titleView().getHeight() / 2f;
                assertEquals("level with the account button", pill.centerY(), mid, Ui.dpf(1.5f));
                assertTrue("clear of the account button", p.titleView().getRight() <= pill.left());
                shot(a, "tab_" + style + "_" + tab);
                assertEquals(0f, p.titleProgress(), 0f);
                p.scroll.scrollTo(0, Ui.dp(40));
                if (p.scroll.getScrollY() >= Ui.dp(28)) assertEquals("only the small title while scrolled", 0f, p.titleView().getAlpha(), 0.01f);
                shot(a, "tab_" + style + "_" + tab + "_scrolled");
            }
            // a page opened from a tab keeps its title below the back button
            a.push(new Settings.LyricsPage(a));
            idle(700);
            Page sub = a.currentPage();
            if (sub.titleView().getVisibility() == View.VISIBLE) assertTrue(topOf(sub.titleView(), sub.content) >= Ui.statusInset + Ui.dp(64));
            else assertTrue(sub.content.getPaddingTop() >= Ui.statusInset + Ui.dp(60));
            shot(a, "sub_" + style);
            ctl.pause().stop().destroy();
            ctl = null;
        }
    }

    /** The header's button group, on screen. */
    private static final class RectFProbe {
        final android.graphics.RectF r;
        RectFProbe(MainActivity a) throws Exception {
            java.lang.reflect.Method m = Header.class.getDeclaredMethod("layoutRects");
            m.setAccessible(true);
            m.invoke(a.header);
            java.lang.reflect.Field f = Header.class.getDeclaredField("pill");
            f.setAccessible(true);
            r = new android.graphics.RectF((android.graphics.RectF) f.get(a.header));
        }
        float centerY() { return r.centerY(); }
        float left() { return r.left; }
    }

    @Test public void otherScreens() throws Exception {
        String[][] q = {{"cover", "ko-w393dp-h560dp-xxhdpi"}, {"fold", "ko-w700dp-h800dp-xhdpi"}, {"tablet", "ko-w1200dp-h800dp-land-xhdpi"}, {"english", "en-w360dp-h780dp-xxhdpi"}, {"japanese", "ja-w360dp-h780dp-xxhdpi"}};
        for (String[] x : q) {
            MainActivity a = launch(x[1], "prism");
            assertNotNull(x[0] + " greeting", find(a.currentPage().content, a.getString(Pages.greeting(Pages.dayPartNow()))));
            shot(a, "home_" + x[0]);
            ctl.pause().stop().destroy();
            ctl = null;
        }
        MainActivity.prefs(RuntimeEnvironment.getApplication()).edit().putString("theme", "light").commit();
        shot(launch(PHONE, "prism"), "home_light");
    }

    /** Every heading on the four tabs is the small grey one with a red icon. */
    @Test public void tabsShareOneLook() throws Exception {
        MainActivity a = launch(PHONE, "prism");
        String[][] heads = {{"나를 위한 믹스"}, {"오늘의 발견"}, {"YouTube Music", "빠른 선곡"}, {"계정", "애플리케이션"}};
        for (int tab = 0; tab < 4; tab++) {
            a.onTab(tab, false);
            idle(900);
            ViewGroup c = a.currentPage().content;
            for (String h : heads[tab]) {
                TextView t = find(c, h);
                assertNotNull(h, t);
                assertEquals(h, Ui.text2(), t.getCurrentTextColor());
                Rect r = new Rect();
                c.offsetDescendantRectToMyCoords(t, r);
                assertEquals(h, Ui.dp(37), r.left);
            }
            shot(a, "tone_" + tab);
        }
    }

    /** Explore: unheard music, then the genres, under a wall of covers that is not a button; a genre has one cover. */
    @Test public void exploreAndGenre() throws Exception {
        for (int i = 0; i < 5; i++) Reco.testDaily.albums.add(album("새 앨범 " + i));
        for (Widgets.Item x : Reco.testDaily.picks) x.image = "file:///nowhere/" + x.title + ".png";
        java.util.function.Function<String, List<Widgets.Item>> home = YouTubeMusic.testFixtures;
        YouTubeMusic.testFixtures = k -> {
            if (!k.startsWith("genre:")) return home.apply(k);
            List<Widgets.Item> l = new ArrayList<>();
            for (int i = 0; i < 4; i++) { Widgets.Item p = album("장르 모음 " + i); p.image = "file:///nowhere/g" + i + ".png"; l.add(p); }
            for (int i = 0; i < 6; i++) l.add(song("genre" + i, "장르 곡 " + i));
            return l;
        };
        for (String style : new String[]{"prism", "oneui"}) {
            MainActivity a = launch(PHONE, style);
            a.onTab(1, false);
            idle(900);
            ViewGroup c = a.currentPage().content;
            assertTrue("covers behind the title", c.getBackground() instanceof CoverBackdrop);
            assertFalse(a.currentPage().titleView().isClickable());
            assertNull("the chart is Home's", find(c, "인기 차트"));
            int last = Ui.statusInset + Ui.dp(220);
            for (String t : new String[]{"오늘의 발견", "새 앨범", "K-POP", "일렉트로닉"}) {
                assertNotNull(t, find(c, t));
                int y = topOf(find(c, t), c);
                assertTrue(t, y > last);
                last = y;
            }
            shot(a, "explore_" + style);
            ((View) find(c, a.getString(R.string.exp_refresh)).getParent()).performClick();
            idle(900);
            assertEquals("picked again, shown once", 1, count(c, "오늘의 발견"));

            find(c, "인디").performClick();
            idle(900);
            Page g = a.currentPage();
            assertEquals("인디", g.title);
            assertTrue("one cover", g.content.getBackground() instanceof CoverBackdrop);
            assertNotNull("the cover's playlist stays in reach", find(g.content, "장르 모음 0"));
            int y = topOf(find(g.content, a.getString(R.string.exp_fresh_tracks)), g.content);
            assertTrue("below the title", y > g.titleBottom());
            assertTrue("songs on the first screen", y < Ui.dp(400));
            shot(a, "genre_" + style);
            ctl.pause().stop().destroy();
            ctl = null;
        }
        // nothing to recommend: no covers, the genres are still there
        Reco.testDaily = new Reco.Daily();
        MainActivity a = launch(PHONE, "prism");
        a.onTab(1, false);
        idle(900);
        assertNull(a.currentPage().content.getBackground());
        assertNotNull(find(a.currentPage().content, "인디"));
    }

    private static int count(View v, String text) {
        int n = v instanceof TextView && text.contentEquals(((TextView) v).getText()) ? 1 : 0;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) n += count(((ViewGroup) v).getChildAt(i), text);
        return n;
    }

    @Test public void recapIsNamedAfterTheSeason() throws Exception {
        MainActivity a = launch(PHONE, "prism");
        java.util.Calendar c = java.util.Calendar.getInstance();
        String[][] want = {{"2026-12-27", "2026 겨울 리캡"}, {"2027-02-28", "2026 겨울 리캡"}, {"2027-03-01", "2027 봄 리캡"}, {"2027-07-15", "2027 여름 리캡"}, {"2027-11-30", "2027 가을 리캡"}};
        for (String[] w : want) {
            String[] d = w[0].split("-");
            c.clear();
            c.set(Integer.parseInt(d[0]), Integer.parseInt(d[1]) - 1, Integer.parseInt(d[2]), 12, 0);
            assertEquals(w[0], w[1], RecapUi.name(a, RecapStats.current(RecapStats.SEASON, c.getTimeInMillis())));
        }
        a.onTab(2, false);
        idle(700);
        String now = RecapUi.name(a);
        assertNotNull("entry in the library", find(a.currentPage().content, now));
        assertNull(find(a.currentPage().content, "YouTube Music 리캡"));
        a.push(new Pages.RecapPage(a, 1));
        for (int i = 0; i < 6; i++) { Thread.sleep(60); idle(200); }
        Page p = a.currentPage();
        assertEquals(now, p.title);
        assertNotNull(find(p.titleView(), now));
        shot(a, "recap_named");
        p.setTitle("2026 가을 리캡");
        idle(200);
        assertNotNull(find(p.titleView(), "2026 가을 리캡"));
        assertNull(find(p.content, now));
        assertEquals("still above everything else", 0, p.content.indexOfChild(p.titleView()));
    }

    @Test public void albumArtistFromSubtitle() {
        String[][] want = {{"앨범 • 가수", "가수"}, {"싱글 • 가수 • 2024", "가수"}, {"가수", "가수"}, {"앨범 • 2024", null}, {"앨범", null}, {"", null}, {null, null}, {"EP • A, B & C", "A, B & C"}, {"앨범 • 싱글벙글", "싱글벙글"}};
        for (String[] w : want) assertEquals(String.valueOf(w[0]), w[1], Pages.albumArtist(w[0]));
    }

    @Test public void homeShelvesByTitle() {
        Map<String, List<Widgets.Item>> s = new LinkedHashMap<>();
        List<Widgets.Item> songs = Collections.singletonList(song("a", "곡")), fresh = Collections.singletonList(album("신보")), forYou = Collections.singletonList(album("추천"));
        s.put("빠른 선곡", songs);
        s.put("신규 앨범 및 싱글", fresh);
        s.put("새 앨범 및 싱글", fresh);
        s.put("New albums & singles", fresh);
        assertTrue(YouTubeMusic.listenAgain(s).isEmpty());
        assertTrue("new releases are not recommendations", YouTubeMusic.albumsForYou(s).isEmpty());
        s.put("다시 듣기", songs);
        s.put("맞춤 추천 앨범", forYou);
        assertSame(songs, YouTubeMusic.listenAgain(s));
        assertEquals("추천", YouTubeMusic.albumsForYou(s).get(0).title);
    }
}
