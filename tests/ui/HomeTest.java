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
import java.util.Arrays;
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
        MainActivity.prefs(RuntimeEnvironment.getApplication()).edit().putBoolean("ytm_only", true).putString("theme", "dark").remove("ytm_cookie").remove("theme_auto").remove("accent_color").remove(YtmLibrary.PREF_COVERS).commit();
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
        Player.track = null;
        Player.playing = false;
        MainActivity.prefs(RuntimeEnvironment.getApplication()).edit().remove("theme").remove("theme_auto").commit();
        Ui.pal = null;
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
        UnifiedPlaylist.create(RuntimeEnvironment.getApplication(), "출근길", "");
        MainActivity a = launch(PHONE, "prism");
        String[][] heads = {{"나를 위한 믹스"}, {"오늘의 발견"}, {"플레이리스트"}, {}};   // settings has cards only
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

    private static Widgets.Item saved(String type, String id, String title) {
        Widgets.Item it = album(title);
        it.type = type;
        it.id = id;
        it.subtitle = "";
        it.image = "file:///nowhere/" + id + ".png";
        return it;
    }

    /** The account's library: names say which kind a cover belongs to, and nothing is listed twice. */
    @Test public void libraryByKind() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        SecureVault.put(MainActivity.prefs(app), "ytm_cookie", "SAPISID=test");
        UnifiedPlaylist.create(app, "출근길", "");
        int[] albums = {8};
        java.util.function.Function<String, List<Widgets.Item>> home = YouTubeMusic.testFixtures;
        YouTubeMusic.testFixtures = k -> {
            List<Widgets.Item> l = new ArrayList<>();
            if (k.equals("browse:FEmusic_liked_playlists")) {
                l.add(saved("ytm_playlist", "VLLM", "좋아요 표시한 음악"));
                l.add(saved("ytm_playlist", "VLSE", "나중에 들을 에피소드"));
                for (int i = 0; i < 4; i++) l.add(saved("ytm_playlist", "VLPL" + i, "유튜브 목록 " + i));
            } else if (k.equals("browse:FEmusic_liked_albums")) for (int i = 0; i < albums[0]; i++) l.add(saved("ytm_album", "MPREb_" + i, "저장 앨범 " + i));
            else if (k.equals("browse:FEmusic_library_corpus_track_artists")) for (int i = 0; i < 5; i++) l.add(saved("ytm_artist", "MPLAUC" + i, "저장 가수 " + i));
            else return home.apply(k);
            return l;
        };
        for (String style : new String[]{"prism", "oneui"}) {
            MainActivity a = launch(PHONE, style);
            a.onTab(2, false);
            idle(900);
            Page lib = a.currentPage();
            ViewGroup c = lib.content;
            int last = 0;
            for (String t : new String[]{RecapUi.name(a), "좋아요한 곡", "플레이리스트", "출근길", "앨범", "저장 앨범 0", "저장 앨범 3", "아티스트", "저장 가수 0"}) {
                assertNotNull(t, find(c, t));
                int y = topOf(find(c, t), c);
                assertTrue(t, y > last);
                last = y;
            }
            assertEquals("side by side", topOf((View) find(c, "좋아요한 곡").getParent(), c), topOf((View) find(c, "최근 재생").getParent(), c));
            assertEquals("the app's own and the account's share the row", topOf(find(c, "출근길"), c), topOf(find(c, "유튜브 목록 0"), c));
            for (String t : new String[]{"유튜브 목록 2", "저장 앨범 6", "저장 가수 3", "좋아요 표시한 음악", "나중에 들을 에피소드", "내 플레이리스트", "빠른 선곡", "YouTube Music 계정"}) assertNull(t, find(c, t));
            shot(a, "library_" + style);

            ((View) find(c, "플레이리스트").getParent()).performClick();
            idle(900);
            Page all = a.currentPage();
            assertEquals("플레이리스트", all.title);
            for (String t : new String[]{"출근길", "유튜브 목록 0", "유튜브 목록 3", "YouTube"}) assertNotNull(t, find(all.content, t));
            assertNull(find(all.content, "좋아요 표시한 음악"));
            shot(a, "library_playlists_" + style);
            // one made meanwhile is there on the way back, and the page has not been rebuilt
            View label = find(c, "앨범");
            UnifiedPlaylist.Playlist made = UnifiedPlaylist.create(app, "새로 만든 목록", "");
            a.pop();
            idle(900);
            assertSame(lib, a.currentPage());
            assertNotNull(find(c, "새로 만든 목록"));
            assertSame(label, find(c, "앨범"));
            UnifiedPlaylist.delete(app, made.id);

            // what was saved elsewhere turns up after a while; an empty answer does not wipe the shelf
            albums[0] = 2;
            android.os.SystemClock.setCurrentTimeMillis(android.os.SystemClock.uptimeMillis() + 4 * 60_000L);
            a.onTab(0, false); idle(300); a.onTab(2, false); idle(900);
            assertNotNull(find(c, "저장 앨범 1"));
            assertNull(find(c, "저장 앨범 3"));
            albums[0] = 8;

            ((View) find(c, "출근길").getParent()).performClick();
            idle(900);
            assertTrue(a.currentPage() instanceof Pages.UnifiedPlaylistDetailPage);
            a.pop();
            idle(900);
            ((View) find(c, "좋아요한 곡").getParent()).performClick();
            idle(900);
            assertEquals("좋아요한 곡", a.currentPage().title);
            ctl.pause().stop().destroy();
            ctl = null;
        }

        // signed out while the tab was elsewhere: only the app's own things and the way back in
        MainActivity a = launch(PHONE, "prism");
        a.onTab(2, false);
        idle(900);
        MainActivity.prefs(app).edit().remove("ytm_cookie").commit();
        a.onTab(0, false); idle(300); a.onTab(2, false); idle(900);
        ViewGroup c = a.currentPage().content;
        assertNotNull(find(c, "출근길"));
        assertNotNull(find(c, a.getString(R.string.ytm_sign_in)));
        for (String t : new String[]{"좋아요한 곡", "최근 재생", "앨범", "저장 앨범 0", "유튜브 목록 0"}) assertNull(t, find(c, t));
        shot(a, "library_signed_out");
    }

    /** An unfolded foldable fits more covers in a row; an account with nothing in it says so. */
    @Test public void libraryWideAndEmpty() throws Exception {
        android.app.Application app = RuntimeEnvironment.getApplication();
        SecureVault.put(MainActivity.prefs(app), "ytm_cookie", "SAPISID=test");
        YouTubeMusic.testFixtures = k -> {
            List<Widgets.Item> l = new ArrayList<>();
            if (k.equals("browse:FEmusic_liked_albums")) for (int i = 0; i < 20; i++) l.add(saved("ytm_album", "MPREb_" + i, "저장 앨범 " + i));
            return l;
        };
        MainActivity a = launch("ko-w700dp-h800dp-xhdpi", "prism");
        a.onTab(2, false);
        idle(900);
        ViewGroup c = a.currentPage().content;
        assertEquals("four in a row", topOf(find(c, "저장 앨범 0"), c), topOf(find(c, "저장 앨범 3"), c));
        assertNull("kinds with nothing saved stay out", find(c, "아티스트"));
        shot(a, "library_wide");
        ctl.pause().stop().destroy();
        fixtures(true);
        a = launch(PHONE, "prism");
        a.onTab(2, false);
        idle(900);
        c = a.currentPage().content;
        assertNotNull(find(c, a.getString(R.string.load_failed_retry)));
        shot(a, "library_empty");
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

    // ------------------------------------------------------------------ settings and themes

    private static File cover(String name, int color) throws Exception {
        Bitmap b = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888);
        b.eraseColor(color);
        File f = new File(RuntimeEnvironment.getApplication().getCacheDir(), name + ".png");
        try (FileOutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
        return f;
    }

    private static void play(String id, File cover) {
        Player.Track t = song(id, "지금 듣는 곡").track;
        t.art = t.artSmall = "file://" + cover.getAbsolutePath();
        Player.track = t;
        Player.playing = true;
        Player.notifyAll0();
    }

    /** Lets the cover load on its own thread and the change run to its end. */
    private static void settle() throws Exception { for (int i = 0; i < 12; i++) { Thread.sleep(25); idle(200); } }

    /** Settings: the account and eight buttons that say how things stand, all on one screen. */
    @Test public void settingsButtons() throws Exception {
        Account.signIn();
        try {
            for (String style : new String[]{"prism", "oneui"}) {
                MainActivity a = launch(PHONE, style);
                Account.signIn();   // Home has put its own covers there meanwhile
                a.onTab(3, false);
                settle();
                View card = (View) find(a.currentPage().content, "내 계정").getParent().getParent().getParent();
                assertTrue("covers of the account", covers(card) > 0);
                Page p = a.currentPage();
                for (String t : new String[]{"내 계정", "YouTube Music 연결됨", "재생", "광고 차단 켜짐", "이퀄라이저", "가사", "한국어 번역 켜짐", "화면", "다크",
                        "리캡 기록", "저장 공간", "언어", "앱 정보", MainActivity.VERSION}) assertNotNull(t, find(p.content, t));
                assertNull("Spotify is hidden", find(p.content, "Spotify"));
                int end = topOf(find(p.content, MainActivity.VERSION), p.content);
                assertTrue("no scrolling needed", end < a.dock.pill.top);
                shot(a, "set_root_" + style);
                // a switch changed inside shows on its button when coming back
                a.push(new Settings.PlaybackPage(a));
                idle(700);
                assertNull(find(a.currentPage(), "Spotify 앱 열기"));
                shot(a, "set_play_" + style);
                MainActivity.prefs(a).edit().putBoolean(YouTubeMusic.PREF_ADBLOCK, false).commit();
                a.pop();
                idle(700);
                assertNotNull(find(p.content, "광고 차단 꺼짐"));
                MainActivity.prefs(a).edit().putBoolean(YouTubeMusic.PREF_ADBLOCK, true).commit();
                a.push(new Settings.AppearancePage(a));
                idle(700);
                shot(a, "set_look_" + style);
                a.pop();
                a.push(new Settings.AboutPage(a));
                idle(700);
                assertNotNull(find(a.currentPage(), "유튜브 뮤직 전용"));
                ctl.pause().stop().destroy();
                ctl = null;
            }
        } finally { Account.signOut(); }
    }

    /** Unfolded, the eight buttons stand four to a row; with Spotify allowed its account is there too. */
    @Test public void settingsWideAndWithSpotify() throws Exception {
        MainActivity a = launch("ko-w841dp-h690dp-xhdpi", "prism");
        a.onTab(3, false);
        settle();
        Page p = a.currentPage();
        assertEquals(topOf(find(p.content, "재생"), p.content), topOf(find(p.content, "화면"), p.content));
        shot(a, "set_root_wide");
        ctl.pause().stop().destroy();
        MainActivity.prefs(RuntimeEnvironment.getApplication()).edit().putBoolean("ytm_only", false).putString("source", "ytm").commit();
        a = launch(PHONE, "prism");
        a.onTab(3, false);
        settle();
        for (String t : new String[]{"Spotify", "콘텐츠"}) assertNotNull(t, find(a.currentPage().content, t));
        shot(a, "set_root_spotify");
        a.push(new Settings.PlaybackPage(a));
        idle(700);
        assertNotNull(find(a.currentPage(), "Spotify 앱 열기"));
        MainActivity.prefs(a).edit().remove("source").commit();
    }

    /** A fixed theme colours everything and keeps its place; "auto" is only one of the choices. */
    @Test public void pickingATheme() throws Exception {
        MainActivity a = launch(PHONE, "prism");
        a.onTab(3, false);
        idle(500);
        for (String k : new String[]{"navy", "black", "coffee"}) {
            Settings.AppearancePage p = new Settings.AppearancePage(a);
            a.push(p);
            idle(600);
            p.findViewWithTag("theme:" + k).performClick();
            idle(600);
            assertEquals(k, Ui.themeKey);
            assertEquals(Theme.colors(k)[Theme.BG], Ui.bg());
            assertEquals(Theme.colors(k)[Theme.ACCENT], Ui.ACCENT);
            assertTrue("still on the page", a.currentPage() == p);
            shot(a, "theme_pick_" + k);
            a.pop();
            idle(600);
        }
        for (String set[] : new String[][]{Theme.DARK, Theme.LIGHT}) for (String k : set) {
            java.util.Set<Integer> all = new java.util.HashSet<>();
            for (int c : Theme.colors(k)) assertTrue(k + " tells its colours apart", all.add(c));
        }
    }

    /** "Auto": the cover decides, once per album, only on screen; the page is neither rebuilt nor left half coloured. */
    @Test public void autoThemeFollowsTheCover() throws Exception {
        android.content.SharedPreferences sp = MainActivity.prefs(RuntimeEnvironment.getApplication());
        sp.edit().remove("theme").commit();
        UnifiedPlaylist.create(RuntimeEnvironment.getApplication(), "출근길", "");
        MainActivity a = launch("ko-w393dp-h852dp-night-xxhdpi", "prism");
        assertEquals("dark", Ui.themeKey);
        TextView head = find(a.currentPage().content, "나를 위한 믹스");
        String[][] want = {{"navy", "#2040A0"}, {"forest", "#2E8B40"}, {"dark", "#808080"}, {"wine", "#C02030"}, {"coffee", "#D08030"}, {"purple", "#7030C0"}};
        for (String[] w : want) {
            play("now" + w[0], cover(w[0], android.graphics.Color.parseColor(w[1])));
            settle();
            for (int i = 0; i < 20 && !w[0].equals(Ui.themeKey); i++) settle();   // the cover may still be queued behind other pictures
            assertEquals(w[0], Ui.themeKey);
            assertEquals(Ui.text2(), head.getCurrentTextColor());
            assertTrue("same views", head == find(a.currentPage().content, "나를 위한 믹스"));
            onlyThisTheme(a.root, w[0]);
            shot(a, "auto_" + w[0]);
        }
        // skipped through quickly: the song passed over never shows
        play("skip1", cover("skip1", 0xFF2E8B40));
        idle(300);
        play("skip2", cover("skip2", 0xFF7030C0));
        settle();
        assertEquals("purple", Ui.themeKey);
        // off screen nothing is looked at; back on screen it catches up
        ctl.pause();
        play("away", cover("away", 0xFF2040A0));
        settle();
        assertEquals("purple", Ui.themeKey);
        ctl.resume();
        settle();
        assertEquals("navy", Ui.themeKey);
        // the colour stays without music and at the next start
        Player.track = null;
        Player.notifyAll0();
        settle();
        assertEquals("navy", Ui.themeKey);
        ctl.pause().stop().destroy();
        a = launch("ko-w393dp-h852dp-night-xxhdpi", "prism");
        assertEquals("navy", Ui.themeKey);
        ctl.pause().stop().destroy();
        // a phone in light mode gets the light counterpart
        a = launch("ko-w393dp-h852dp-notnight-xxhdpi", "prism");
        assertEquals("sky", Ui.themeKey);
        for (int tab = 0; tab < 4; tab++) { a.onTab(tab, false); idle(700); shot(a, "sky_" + tab); }
        // a fixed theme is left alone
        a.setTheme("sky");
        play("fixed", cover("fixed", 0xFFC02030));
        settle();
        assertEquals("sky", Ui.themeKey);
    }

    private static void lyrics(MainActivity a, String lrc, long at, boolean playing) {
        Lyrics.Result r = Lyrics.parse(lrc, "");
        Lyrics.finalizeEndTimes(r, 180_000L);
        a.np.lyrics.set(r, "");
        a.np.lyrics.trackId = Player.track.id;
        Player.playing = playing;
        Player.progress = at;
        Player.stamp = android.os.SystemClock.elapsedRealtime();
        a.np.lyrics.invalidate();
    }

    /** Late, early and stuck position reports: the highlight only ever moves on, at an even pace, and never back to a line already sung. */
    @Test public void highlightNeverGoesBack() throws Exception {
        MainActivity a = launch(PHONE, "prism");
        play("steady", cover("steady", 0xFF3060A0));
        Player.track.duration = 180_000L;
        Player.track.durationGuessed = false;
        a.np.open();
        a.np.setPanel(1);
        settle();
        StringBuilder lrc = new StringBuilder();
        for (int i = 0; i < 60; i++) lrc.append(String.format(java.util.Locale.US, "[%02d:%05.2f]짧은 줄 %d\n", i / 60, (float) (i % 60), i + 1));
        lyrics(a, lrc.toString(), 10_000L, true);
        java.lang.reflect.Field current = a.np.lyrics.getClass().getDeclaredField("current");
        current.setAccessible(true);
        int[] jitter = {0, 260, -240, 90, -150, 230, -230, 40, -260, 180};
        long real = 10_000L, before = a.np.lyrics.shownPos();
        int back = 0, flips = 0, line = -1;
        double pace = 0;
        long worst = 0, off = 0, clock = android.os.SystemClock.elapsedRealtime();
        for (int step = 0; step < 1200; step++) {                 // 20 s at 60 frames a second
            boolean stuck = step >= 400 && step < 640;            // four seconds of buffering
            if (step % 30 == 0) YouTubeMusic.handleWebState(YouTubeMusic.playGen, true, stuck ? 3 : 1, real + (stuck ? 0 : jitter[(step / 30) % 10]), 180_000L, false, 0, false, false);
            idle(16);
            long passed = android.os.SystemClock.elapsedRealtime() - clock;      // more than 16 when the lines scroll
            clock += passed;
            if (!stuck) real += passed;
            a.np.lyrics.setPosition();
            long now = a.np.lyrics.shownPos();
            if (now < before) { back++; worst = Math.max(worst, before - now); }
            if (passed > 0) pace = Math.max(pace, (now - before - 1) / (double) passed);
            off = Math.max(off, Math.abs(now - real));
            before = now;
            int cur = current.getInt(a.np.lyrics);
            if (cur < line) flips++;
            line = cur;
        }
        System.out.println("STEADY back=" + back + " worst=" + worst + "ms flips=" + flips + " pace=" + pace + " off=" + off + "ms");
        assertEquals("steps back", 0, back);
        assertEquals("back to the line before", 0, flips);
        assertTrue("fastest " + pace, pace <= 1.6);
        assertTrue("off by " + off, off <= 500);      // a stop is told up to half a second late here
        // a real jump is followed at once
        YouTubeMusic.handleWebState(YouTubeMusic.playGen, true, 3_000L, 180_000L, false);
        idle(16);
        a.np.lyrics.setPosition();
        assertTrue(Player.position() < 5_000L);
        assertEquals(Player.position(), a.np.lyrics.shownPos(), 60);
        // a seek too, however short, and a report still on its way from the old place does not undo it
        Player.seek(4_000L);
        assertEquals(4_000L, a.np.lyrics.shownPos(), 60);
        Player.seek(50_000L);
        YouTubeMusic.handleWebState(YouTubeMusic.playGen, true, 4_100L, 180_000L, false);
        idle(16);
        assertTrue("still at the new place", Player.position() >= 50_000L);
        // buffering there, then playing, with only late reports: the time it stood still is not skipped
        Player.seek(80_000L);
        YouTubeMusic.handleWebState(YouTubeMusic.playGen, true, 3, 80_000L, 180_000L, false, 0, false, false);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(900));
        assertEquals(80_000L, Player.position());
        YouTubeMusic.handleWebState(YouTubeMusic.playGen, true, 50_100L, 180_000L, false);
        assertEquals(80_000L, Player.position());
        assertEquals(Player.position(), a.np.lyrics.shownPos(), 60);
    }

    /** The pane changes to the lyrics of the recording that plays once its length is known, also when it was closed meanwhile. */
    @Test public void openLyricsFollowTheRecording() throws Exception {
        StringBuilder b = new StringBuilder("[");
        for (int[] v : new int[][]{{260, 70}, {200, 10}}) {       // the wrong one first: length, first line (s)
            StringBuilder lrc = new StringBuilder();
            for (int i = 0; i < 8; i++) lrc.append(String.format(java.util.Locale.US, "[%02d:%02d.00]노래의 %d번째 줄\n", (v[1] + i * 5) / 60, (v[1] + i * 5) % 60, i + 1));
            b.append(b.length() > 1 ? "," : "").append(new org.json.JSONObject().put("trackName", "지금 듣는 곡").put("artistName", "")
                    .put("duration", v[0]).put("syncedLyrics", lrc.toString()));
        }
        String both = b.append("]").toString();
        MainActivity a = launch(PHONE, "prism");
        Lyrics.testHttp = url -> url.startsWith("https://lrclib.net/api/search") ? both : null;
        try {
            for (boolean hidden : new boolean[]{false, true}) {
                play("recording" + hidden, cover("recording", 0xFF3060A0));
                Player.track.duration = 260_000L;                   // still the song before
                Player.track.durationGuessed = false;
                for (Runnable r : new ArrayList<>(Player.trackListeners)) r.run();
                a.np.open();
                a.np.setPanel(1);
                settle();
                assertEquals(70_000L, a.np.lyrics.result().lines.get(0).time);
                if (hidden) { a.np.setPanel(0); settle(); }
                YouTubeMusic.handleWebState(YouTubeMusic.playGen, true, 12_000L, 200_000L, false);
                settle();
                if (hidden) { a.np.setPanel(1); settle(); }
                assertEquals("closed meanwhile: " + hidden, 10_000L, a.np.lyrics.result().lines.get(0).time);
                assertTrue(a.np.lyrics.result().synced);
            }
        } finally { Lyrics.testHttp = null; Lyrics.clearCache(a); }
    }

    /** Song / video on the player: a music video plays as its song until "video" is chosen, and goes back. */
    @Test public void musicVideoPlaysAsItsSong() throws Exception {
        MainActivity a = launch(PHONE, "prism");
        java.util.function.Function<String, List<Widgets.Item>> before = YouTubeMusic.testFixtures;
        if (before == null) YouTubeMusic.testFixtures = k -> new ArrayList<>();
        Player.Track mv = YouTubeMusic.buildItem("thevideo001", "노래", "가수", "", "https://i.ytimg.com/vi/thevideo001/hq.jpg", 319_000).track;
        Player.Track song = YouTubeMusic.buildItem("thesong0001", "노래", "가수", "", "https://lh3.googleusercontent.com/s", 251_000).track;
        Player.Track fan = YouTubeMusic.buildItem("afanupload1", "직캠", "팬", "", "https://i.ytimg.com/vi/afanupload1/hq.jpg", 200_000).track;
        SongVersion.testFind = t -> t == mv ? song : t;
        try {
            YouTubeMusic.play(new ArrayList<>(Arrays.asList(mv, fan)), 0, "ytm:list", "목록");
            settle();
            assertSame(song, Player.track);
            assertTrue(Player.playing);
            a.np.open();
            settle();
            View video = described(a.getWindow().getDecorView(), "동영상"), audio = described(a.getWindow().getDecorView(), "노래");
            assertTrue("the video stays one tap away", video.isShown());
            video.performClick();
            settle();
            assertSame(mv, Player.track);
            audio.performClick();
            settle();
            assertSame(song, Player.track);
            YouTubeMusic.jumpTo(1);
            settle();
            assertSame("nothing to replace it", fan, Player.track);
            // paused while it is still being looked up: stays paused, and play goes on with the song
            Player.Track late = YouTubeMusic.buildItem("thevideo002", "노래", "가수", "", "https://i.ytimg.com/vi/thevideo002/hq.jpg", 319_000).track;
            java.util.concurrent.CountDownLatch answer = new java.util.concurrent.CountDownLatch(1);
            SongVersion.testFind = t -> { try { answer.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {} return song; };
            YouTubeMusic.play(new ArrayList<>(Arrays.asList(late)), 0, "ytm:list", "목록");
            idle(100);
            YouTubeMusic.toggle();
            assertFalse(Player.playing);
            answer.countDown();
            settle();
            assertFalse("still paused", Player.playing);
            YouTubeMusic.toggle();
            settle();
            assertSame(song, Player.track);
            assertTrue(Player.playing);
        } finally {
            SongVersion.testFind = null;
            YouTubeMusic.testFixtures = before;
            MainActivity.prefs(a).edit().remove("ytm_video_view").commit();
        }
    }

    private static View described(View v, String text) {
        if (text.contentEquals(String.valueOf(v.getContentDescription()))) return v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
            View f = described(((ViewGroup) v).getChildAt(i), text);
            if (f != null) return f;
        }
        return null;
    }

    /** However bright the cover, nothing behind the lyrics gets brighter than white text can stand on. */
    @Test public void lyricsStayReadable() throws Exception {
        for (String size : new String[]{PHONE, "ko-w841dp-h690dp-xhdpi"}) {
            MainActivity a = launch(size, "prism");
            int[][] covers = {{0xFFFFFFFF, 0xFFFFFFFF}, {0xFFFFE030, 0xFF101010}, {0xFFF5C0D0, 0xFF60D0F0}, {0xFF181C28, 0xFF202020}};
            for (int n = 0; n < covers.length; n++) {
                Bitmap b = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888);
                for (int y = 0; y < 160; y++) for (int x = 0; x < 160; x++) b.setPixel(x, y, covers[n][x < 80 ? 0 : 1]);
                File f = new File(RuntimeEnvironment.getApplication().getCacheDir(), "ly" + n + ".png");
                try (FileOutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
                play("lyric" + n + size.length(), f);
                for (Runnable r : new ArrayList<>(Player.trackListeners)) r.run();
                a.np.open();
                settle();
                a.np.setPanel(1);
                settle();
                a.np.lyrics.set(null, "");
                float top = 0;
                int[] at = new int[2];
                a.np.lyrics.getLocationInWindow(at);
                for (int turn = 0; turn < 8; turn++) {   // the cover goes all the way round
                    idle(7000);
                    View d = a.getWindow().getDecorView();
                    Bitmap s = Bitmap.createBitmap(d.getWidth(), d.getHeight(), Bitmap.Config.ARGB_8888);
                    d.draw(new Canvas(s));
                    for (int y = at[1] + Ui.dp(60); y < at[1] + a.np.lyrics.getHeight(); y += Ui.dp(12)) for (int x = at[0] + Ui.dp(8); x < at[0] + a.np.lyrics.getWidth(); x += Ui.dp(12))
                        top = Math.max(top, android.graphics.Color.luminance(s.getPixel(x, y)));
                }
                System.out.println("LYRICS " + size + " cover " + n + " brightest " + top + " white text " + (1.05f / (top + 0.05f)));
                assertTrue("cover " + n + " white text contrast " + 1.05f / (top + 0.05f), 1.05f / (top + 0.05f) >= 5.5f);
                a.np.setPanel(0);
            }
            a.np.close();
            idle(900);
            ctl.pause().stop().destroy();
            ctl = null;
        }
    }

    private static View part(MainActivity a, String field) throws Exception {
        java.lang.reflect.Field f = NowPlaying.class.getDeclaredField(field);
        f.setAccessible(true);
        return (View) f.get(a.np);
    }

    private static android.graphics.Rect rect(View v) { return new android.graphics.Rect(v.getLeft(), v.getTop(), v.getRight(), v.getBottom()); }

    /** The device button is there only where a device can be chosen (Spotify), and neither it nor the EQ button lies on anything else. */
    @Test public void deviceButtonOnlyForSpotify() throws Exception {
        for (String size : new String[]{PHONE, "ko-w841dp-h690dp-xhdpi"}) for (String style : new String[]{"prism", "oneui"}) {
            MainActivity a = launch(size, style);
            for (boolean spotify : new boolean[]{false, true, false}) {
                play("device" + size.length() + style + spotify, cover("device", 0xFFE8D0B0));
                if (spotify) Player.track.uri = "spotify:track:device";
                Player.notifyAll0();
                for (Runnable r : new ArrayList<>(Player.trackListeners)) r.run();
                a.np.open();
                settle();
                String at = size + " " + style + " spotify " + spotify;
                View chip = part(a, "chip"), eq = part(a, "audioBadge");
                assertEquals("device button " + at, spotify ? View.VISIBLE : View.GONE, chip.getVisibility());
                assertEquals("EQ " + at, View.VISIBLE, eq.getVisibility());
                assertEquals("EQ clear " + at, 1f, eq.getAlpha(), 0.01f);
                List<View> all = new ArrayList<>(Arrays.asList(part(a, "elapsed"), part(a, "remain"), part(a, "title"), part(a, "artist"), part(a, "star"), part(a, "more"), part(a, "play"), chip, eq));
                for (View v : spotify ? Arrays.asList(eq, chip) : Arrays.asList(eq)) for (View w : all) if (v != w && w.getVisibility() == View.VISIBLE)
                    assertTrue(at + " " + rect(v) + " " + rect(w), !android.graphics.Rect.intersects(rect(v), rect(w)));
                shot(a, "p1_player_" + (size == PHONE ? "" : "wide_") + style + (spotify ? "_spotify" : ""));
                // an advert's notice stays readable with lyrics open
                if (!spotify && size == PHONE) {
                    Player.adPlaying = true;
                    Player.notifyAll0();
                    a.np.setPanel(1);
                    settle();
                    assertEquals("advert notice " + at, 1f, eq.getAlpha(), 0.01f);
                    assertTrue(at, eq.getLeft() >= part(a, "elapsed").getRight() && eq.getRight() <= part(a, "remain").getLeft());
                    Player.adPlaying = false;
                    Player.notifyAll0();
                    a.np.setPanel(0);
                    settle();
                }
            }
            a.np.close();
            idle(900);
            ctl.pause().stop().destroy();
            ctl = null;
        }
    }

    /** The names, times and bars of the player on the brightest covers. */
    @Test public void playerStaysReadable() throws Exception {
        MainActivity a = launch(PHONE, "oneui");
        int[] covers = {0xFFFFFFFF, 0xFFFFE030, 0xFFF5C0D0, 0xFF181C28};
        for (int col : covers) {
            play("read" + col, cover("read" + Integer.toHexString(col), col));
            for (Runnable r : new ArrayList<>(Player.trackListeners)) r.run();
            a.np.open();
            settle();
            float top = 0;
            for (int turn = 0; turn < 6; turn++) {
                a.np.setAodFreeze(false, 0f);
                idle(8000);
                a.np.setAodFreeze(true, 1f);   // the background alone
                View d = a.getWindow().getDecorView();
                Bitmap s = Bitmap.createBitmap(d.getWidth(), d.getHeight(), Bitmap.Config.ARGB_8888);
                d.draw(new Canvas(s));
                for (int y = Ui.dp(60); y < s.getHeight(); y += Ui.dp(12)) for (int x = Ui.dp(8); x < s.getWidth(); x += Ui.dp(12))
                    top = Math.max(top, android.graphics.Color.luminance(s.getPixel(x, y)));
            }
            a.np.setAodFreeze(false, 0f);
            System.out.println("PLAYER cover " + Integer.toHexString(col) + " white text " + 1.05f / (top + 0.05f));
            assertTrue("white text contrast " + 1.05f / (top + 0.05f), 1.05f / (top + 0.05f) >= 3.8f);
        }
        a.np.close();
        idle(900);
    }

    /** The dots of an interlude have a row of their own, which opens and closes again. */
    @Test public void interludeMakesRoom() throws Exception {
        MainActivity a = launch(PHONE, "prism");
        play("interlude", cover("interlude", 0xFF3050A0));
        for (Runnable r : new ArrayList<>(Player.trackListeners)) r.run();
        a.np.open();
        settle();
        a.np.setPanel(1);
        settle();
        String lrc = "[00:10.00] 첫 번째 줄\n[00:14.00] \n[00:24.00] 두 번째 줄\n[00:28.00] 세 번째 줄";
        long[][] want = {{12_000, 0}, {14_000, 0}, {14_225, 20}, {19_000, 40}, {23_775, 20}, {24_500, 0}};
        for (long[] w : want) {
            lyrics(a, lrc, w[0], false);
            idle(400);
            assertEquals("room at " + w[0], Ui.dpf(w[1]), a.np.lyrics.dotsRow(0, w[0]), Ui.dpf(0.6f));
        }
        a.np.close();
        idle(900);
    }

    /** No text or card may keep a colour of another theme. */
    private static void onlyThisTheme(View v, String key) {
        java.util.Set<Integer> mine = new java.util.HashSet<>(), others = new java.util.HashSet<>();
        for (int c : Theme.colors(key)) mine.add(c & 0xFFFFFF);
        for (String k : Theme.DARK) if (!k.equals("black")) for (int c : Theme.colors(k)) if (!mine.contains(c & 0xFFFFFF)) others.add(c & 0xFFFFFF);
        check(v, others);
    }

    private static void check(View v, java.util.Set<Integer> others) {
        if (v instanceof NowPlaying || v instanceof AodOverlay) return;
        if (v instanceof TextView) assertFalse(((TextView) v).getText() + " kept an old colour", others.contains(((TextView) v).getCurrentTextColor() & 0xFFFFFF));
        if (v instanceof Icons.IconView) assertFalse("icon kept an old colour", others.contains(((Icons.IconView) v).color & 0xFFFFFF));
        android.graphics.drawable.Drawable d = v.getBackground();
        if (d instanceof android.graphics.drawable.ColorDrawable) assertFalse(v + " kept an old colour", others.contains(((android.graphics.drawable.ColorDrawable) d).getColor() & 0xFFFFFF));
        if (d instanceof android.graphics.drawable.GradientDrawable && ((android.graphics.drawable.GradientDrawable) d).getColor() != null)
            assertFalse(v + " kept an old colour", others.contains(((android.graphics.drawable.GradientDrawable) d).getColor().getDefaultColor() & 0xFFFFFF));
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) check(((ViewGroup) v).getChildAt(i), others);
    }

    private static int covers(View v) {
        if (v instanceof Img.ArtView) return ((Img.ArtView) v).bitmap() != null ? 1 : 0;
        int n = 0;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) n += covers(((ViewGroup) v).getChildAt(i));
        return n;
    }

    private static final class Account {
        static void signIn() throws Exception {
            android.content.SharedPreferences p = MainActivity.prefs(RuntimeEnvironment.getApplication());
            SecureVault.put(p, "ytm_cookie", "SAPISID=test");
            StringBuilder s = new StringBuilder();
            int[] c = {0xFF3050A0, 0xFFD08030, 0xFF2E8B60, 0xFF9040A0, 0xFFC04050, 0xFF507080};
            for (int i = 0; i < c.length; i++) s.append(i > 0 ? "\n" : "").append("file://").append(cover("acc" + i, c[i]).getAbsolutePath());
            p.edit().putString(YtmLibrary.PREF_COVERS, s.toString()).commit();
        }
        static void signOut() { MainActivity.prefs(RuntimeEnvironment.getApplication()).edit().remove("ytm_cookie").remove(YtmLibrary.PREF_COVERS).commit(); }
    }
}
