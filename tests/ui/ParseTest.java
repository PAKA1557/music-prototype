package com.oneuibook.prism;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

/** Parser checks on hand-made responses shaped like YouTube Music's (structure from youtube.js parsers). */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ParseTest {
    static JSONObject panel(String title, String sub, String browseId) throws Exception {
        return new JSONObject()
                .put("title", new JSONObject().put("content", title))
                .put("strapline", new JSONObject().put("content", sub))
                .put("textOnTap", new JSONObject().put("innertubeCommand", new JSONObject().put("browseEndpoint", new JSONObject().put("browseId", browseId))))
                .put("backgroundImage", new JSONObject().put("image", new JSONObject().put("sources", new JSONArray().put(new JSONObject().put("url", "https://example/" + browseId + ".jpg")))))
                .put("cta", new JSONObject());
    }

    static JSONObject recapPage(JSONArray panels) throws Exception {
        JSONObject model = new JSONObject().put("highlightsCarouselModel", new JSONObject().put("highlightsCarousel", new JSONObject().put("panels", panels)));
        JSONObject header = new JSONObject().put("musicElementHeaderRenderer", new JSONObject().put("elementRenderer",
                new JSONObject().put("newElement", new JSONObject().put("type", new JSONObject().put("componentType", new JSONObject().put("model", model))))));
        return new JSONObject().put("header", header).put("contents", new JSONObject());
    }

    @Test public void recapPicksNewestSeasonEvenWhenListedLater() throws Exception {
        JSONArray panels = new JSONArray()
                .put(panel("2025 여름 리캡", "6월~8월", "VLold2025summer"))
                .put(panel("2026 봄 리캡", "3월~5월", "VL2026spring"))
                .put(panel("2026 여름 리캡", "6월~8월", "VL2026summer"));
        YouTubeMusic.OfficialRecap r = new YouTubeMusic.OfficialRecap();
        List<Widgets.Item> lib = new ArrayList<>();
        Widgets.Item pl = new Widgets.Item();
        pl.type = "ytm_playlist"; pl.title = "Your 2024 Recap"; pl.id = "VL2024"; pl.uri = "ytm:browse:VL2024";
        lib.add(pl);
        Widgets.Item other = new Widgets.Item();
        other.type = "ytm_playlist"; other.title = "Workout"; other.id = "VLwork";
        lib.add(other);
        YouTubeMusic.parseRecapList(recapPage(panels), lib, r);
        assertEquals(4, r.recaps.size());
        assertEquals("2026 여름 리캡", r.recaps.get(r.defaultIndex).label);
        assertEquals("VL2026summer", r.recaps.get(r.defaultIndex).browseId);
        assertEquals("https://example/VL2026summer.jpg", r.recaps.get(r.defaultIndex).image);
        assertTrue(r.recaps.get(r.defaultIndex).fromCarousel);
    }

    @Test public void recapYearlyAfterSeasonsAndUndatedKeepsOrder() throws Exception {
        assertTrue(YouTubeMusic.recapScore("2025 리캡") > YouTubeMusic.recapScore("2025 가을 리캡"));
        assertTrue(YouTubeMusic.recapScore("2026 Winter Recap") > YouTubeMusic.recapScore("2025 Recap"));
        assertEquals(0, YouTubeMusic.recapScore("여름 리캡"));
        YouTubeMusic.OfficialRecap r = new YouTubeMusic.OfficialRecap();
        YouTubeMusic.parseRecapList(recapPage(new JSONArray().put(panel("여름 리캡", "", "VLa")).put(panel("봄 리캡", "", "VLb"))), null, r);
        assertEquals(0, r.defaultIndex);   // no dates at all: YouTube's own order
    }

    @Test public void seasonChipsOnRecapPageBecomeEntries() throws Exception {
        JSONObject chip = new JSONObject().put("chipCloudChipRenderer", new JSONObject()
                .put("text", new JSONObject().put("runs", new JSONArray().put(new JSONObject().put("text", "2026 여름"))))
                .put("navigationEndpoint", new JSONObject().put("browseEndpoint", new JSONObject().put("browseId", "FEmusic_listening_review").put("params", "abc"))));
        JSONObject page = new JSONObject().put("contents", new JSONObject().put("x", new JSONArray().put(chip)));
        YouTubeMusic.OfficialRecap r = new YouTubeMusic.OfficialRecap();
        YouTubeMusic.parseRecapList(page, null, r);
        assertEquals(1, r.recaps.size());
        assertEquals("abc", r.recaps.get(0).params);
    }

    static JSONObject button(String label, String params) throws Exception {
        return new JSONObject().put("musicNavigationButtonRenderer", new JSONObject()
                .put("buttonText", new JSONObject().put("runs", new JSONArray().put(new JSONObject().put("text", label))))
                .put("clickCommand", new JSONObject().put("browseEndpoint", new JSONObject().put("browseId", "FEmusic_moods_and_genres_category").put("params", params))));
    }

    @Test public void genreButtonsMatchKoreanLabels() throws Exception {
        String[] labels = {"운동", "집중", "K-Pop", "팝 록", "팝", "힙합", "R&B 및 소울", "J-Pop", "록", "인디 및 얼터너티브", "재즈", "클래식", "댄스 및 일렉트로닉", "발라드"};
        JSONArray items = new JSONArray();
        for (String l : labels) items.put(button(l, "p:" + l));
        JSONObject mg = new JSONObject().put("contents", new JSONObject().put("gridRenderer", new JSONObject().put("items", items)));
        JSONObject g = YouTubeMusic.diagSummary(null, null, mg, null).getJSONObject("genreButtons");
        assertTrue(g.getString("pop"), g.getString("pop").endsWith("p:팝"));
        assertTrue(g.getString("k-pop").endsWith("p:K-Pop"));
        assertTrue(g.getString("j-pop").endsWith("p:J-Pop"));
        assertTrue(g.getString("hip hop").endsWith("p:힙합"));
        assertTrue(g.getString("r&b").endsWith("p:R&B 및 소울"));
        assertTrue(g.getString("rock").endsWith("p:록"));
        assertTrue(g.getString("indie").endsWith("p:인디 및 얼터너티브"));
        assertTrue(g.getString("jazz").endsWith("p:재즈"));
        assertTrue(g.getString("classical").endsWith("p:클래식"));
        assertTrue(g.getString("electronic"), g.getString("electronic").endsWith("p:댄스 및 일렉트로닉"));
        assertTrue(g.getString("ballad").endsWith("p:발라드"));
    }

    private static Widgets.Item song(String artist, String artistUri) {
        Widgets.Item it = new Widgets.Item();
        it.type = "track";
        it.id = artist + Math.random();
        it.subtitle = "노래 • " + artist + " • 3:20";
        it.track = new Player.Track();
        it.track.artist = artist;
        it.track.artistUri = artistUri;
        return it;
    }

    @Test public void artistSongsSplitFromOthers() {
        String id = "UCIOdfgVAkc_8rxhRAz9WRDw";
        assertTrue(YouTubeMusic.isByArtist(song("Britney Spears", null), id, "Britney Spears"));
        assertTrue(YouTubeMusic.isByArtist(song("Other", "ytm:browse:" + id), id, "Britney Spears"));
        assertTrue(YouTubeMusic.isByArtist(song("will.i.am & Britney Spears", null), id, "britney spears"));
        assertTrue(YouTubeMusic.isByArtist(song("Elton John, Britney Spears", null), id, "Britney Spears"));
        assertFalse(YouTubeMusic.isByArtist(song("Melanie Martinez", "ytm:browse:UCxxxx"), id, "Britney Spears"));
        assertFalse(YouTubeMusic.isByArtist(song("Britney Spears Tribute Band", null), id, "Britney Spears"));
        YouTubeMusic.SearchBundle b = new YouTubeMusic.SearchBundle();
        Widgets.Item a = new Widgets.Item(); a.type = "ytm_artist"; a.title = "Britney Spears"; a.id = id;
        b.artists.add(a);
        assertSame(a, YouTubeMusic.searchedArtist(b, "britney  spears"));
        assertNull(YouTubeMusic.searchedArtist(b, "britney spears toxic"));
    }

    @Test public void radioRowsBecomeTracks() throws Exception {
        JSONObject row = new JSONObject("{\"playlistPanelVideoRenderer\":{\"videoId\":\"7qeBVP9AgGE\","
                + "\"title\":{\"runs\":[{\"text\":\"Shots Fired\"}]},"
                + "\"shortBylineText\":{\"runs\":[{\"text\":\"MARIN\"}]},"
                + "\"longBylineText\":{\"runs\":[{\"text\":\"MARIN\"},{\"text\":\" • \"},{\"text\":\"Shots Fired\"}]},"
                + "\"lengthText\":{\"runs\":[{\"text\":\"2:12\"}]}}}");
        JSONObject res = new JSONObject().put("contents", new JSONArray().put(row).put(new JSONObject("{\"playlistPanelVideoRenderer\":{\"videoId\":\"bad\"}}")))
                .put("continuations", new JSONArray().put(new JSONObject("{\"nextRadioContinuationData\":{\"continuation\":\"CONT\"}}")));
        List<Player.Track> out = new ArrayList<>();
        YouTubeMusic.parseRadio(res, out);
        assertEquals(1, out.size());
        assertEquals("Shots Fired", out.get(0).name);
        assertEquals("MARIN", out.get(0).artist);
        assertEquals(132_000L, out.get(0).duration);
        assertEquals("ytm:track:7qeBVP9AgGE", out.get(0).uri);
    }

    private static JSONObject panelRow(String vid, String title, String artist) throws Exception {
        return new JSONObject().put("videoId", vid)
                .put("title", new JSONObject().put("runs", new JSONArray().put(new JSONObject().put("text", title))))
                .put("shortBylineText", new JSONObject().put("runs", new JSONArray().put(new JSONObject().put("text", artist))));
    }

    @Test public void radioTakesOnlyThePrimaryOfSongVideoPairs() throws Exception {
        JSONObject wrapper = new JSONObject().put("playlistPanelVideoWrapperRenderer", new JSONObject()
                .put("primaryRenderer", new JSONObject().put("playlistPanelVideoRenderer", panelRow("AAAAAAAAAAA", "Dear Friend", "Paul McCartney")))
                .put("counterpart", new JSONArray().put(new JSONObject().put("counterpartRenderer",
                        new JSONObject().put("playlistPanelVideoRenderer", panelRow("BBBBBBBBBBB", "Dear Friend (Official Video)", "Paul McCartney"))))));
        JSONObject plain = new JSONObject().put("playlistPanelVideoRenderer", panelRow("CCCCCCCCCCC", "Piano Man", "Billy Joel"));
        JSONObject res = new JSONObject().put("playlistPanelRenderer", new JSONObject().put("contents", new JSONArray().put(wrapper).put(plain)));
        List<Player.Track> out = new ArrayList<>();
        java.util.Set<String> aka = new java.util.HashSet<>();
        YouTubeMusic.parseRadio(res, out, aka);
        assertEquals(2, out.size());
        assertEquals("ytm:AAAAAAAAAAA", out.get(0).id);
        assertEquals("ytm:CCCCCCCCCCC", out.get(1).id);
        assertTrue(aka.contains("ytm:BBBBBBBBBBB"));
    }

    @Test public void searchPutsTheOriginalBeforeInstrumentals() {
        List<Widgets.Item> l = new ArrayList<>();
        l.add(YouTubeMusic.buildItem("aaaaaaaaaa1", "Die For You (Instrumental)", "The Weeknd", "", "", 260000));
        l.add(YouTubeMusic.buildItem("aaaaaaaaaa2", "Die For You - Karaoke Version", "Sing King", "", "", 260000));
        l.add(YouTubeMusic.buildItem("aaaaaaaaaa3", "Die For You", "The Weeknd", "", "", 260000));
        l.add(YouTubeMusic.buildItem("aaaaaaaaaa4", "Die For You (Remix)", "The Weeknd, Ariana Grande", "", "", 232000));
        YouTubeMusic.rankSongs("die for you", l);
        assertEquals("aaaaaaaaaa3", YouTubeMusic.videoIdOf(l.get(0).track.uri));
        // asked for by name: the remix stays where YouTube Music put it among the matches
        List<Widgets.Item> r = new ArrayList<>();
        r.add(YouTubeMusic.buildItem("bbbbbbbbbb1", "Die For You (Remix)", "The Weeknd, Ariana Grande", "", "", 232000));
        r.add(YouTubeMusic.buildItem("bbbbbbbbbb2", "Die For You", "The Weeknd", "", "", 260000));
        YouTubeMusic.rankSongs("die for you remix", r);
        assertEquals("bbbbbbbbbb1", YouTubeMusic.videoIdOf(r.get(0).track.uri));
    }
    // ---------------------------------------------------------------- YouTube channels
    private static JSONObject textRuns(String... t) throws Exception {
        JSONArray a = new JSONArray();
        for (String x : t) a.put(new JSONObject().put("text", x));
        return new JSONObject().put("runs", a);
    }

    private static JSONObject channelLink(String name, String channelId) throws Exception {
        return new JSONObject().put("runs", new JSONArray().put(new JSONObject().put("text", name)
                .put("navigationEndpoint", new JSONObject().put("browseEndpoint", new JSONObject().put("browseId", channelId)
                        .put("browseEndpointContextSupportedConfigs", new JSONObject().put("browseEndpointContextMusicConfig",
                                new JSONObject().put("pageType", "MUSIC_PAGE_TYPE_USER_CHANNEL")))))));
    }

    @Test public void channelSearchRowsBecomeChannelEntries() throws Exception {
        JSONObject ch = new JSONObject().put("channelRenderer", new JSONObject()
                .put("channelId", "UCsB7nSo9-X44Tsr2ZEDKORw")
                .put("title", new JSONObject().put("simpleText", "역사왜곡맨"))
                .put("subscriberCountText", new JSONObject().put("simpleText", "@역사왜곡맨"))
                .put("videoCountText", new JSONObject().put("simpleText", "구독자 5.6천명"))
                .put("thumbnail", new JSONObject().put("thumbnails", new JSONArray()
                        .put(new JSONObject().put("url", "//yt3.ggpht.com/abc=s88-c-k-c0x00ffffff-no-rj-mo"))
                        .put(new JSONObject().put("url", "//yt3.ggpht.com/abc=s176-c-k-c0x00ffffff-no-rj-mo")))));
        JSONObject res = new JSONObject().put("contents", new JSONObject().put("x", new JSONArray().put(ch).put(ch)));
        List<Widgets.Item> out = new ArrayList<>();
        YouTubeMusic.parseChannelSearch(res, out, 10);
        assertEquals(1, out.size());   // the same channel twice is listed once
        Widgets.Item it = out.get(0);
        assertEquals("ytm_artist", it.type);
        assertEquals("UCsB7nSo9-X44Tsr2ZEDKORw", it.id);
        assertEquals("ytm:browse:UCsB7nSo9-X44Tsr2ZEDKORw", it.uri);
        assertEquals("@역사왜곡맨 · 구독자 5.6천명", it.subtitle);
        assertEquals("https://yt3.ggpht.com/abc=s544-c-k-c0x00ffffff-no-rj-mo", it.image);
    }

    @Test public void channelUploadsKeepOnlyThatChannelsVideos() throws Exception {
        String me = "UCsB7nSo9-X44Tsr2ZEDKORw";
        JSONObject mine1 = panelRow("AAAAAAAAAA1", "AI 케인 - 폰서트 (AI Cover)", "역사왜곡맨").put("longBylineText", channelLink("역사왜곡맨", me)).put("selected", true);
        JSONObject other = panelRow("AAAAAAAAAA2", "다른 노래", "다른 가수").put("longBylineText", channelLink("다른 가수", "UCzzzzzzzzzzzzzzzzzzzzzz"));
        JSONObject mine2 = panelRow("AAAAAAAAAA3", "AI 케인 - 미워요 (AI Cover)", "역사왜곡맨").put("longBylineText", channelLink("역사왜곡맨", me));
        JSONObject res = new JSONObject().put("playlistPanelRenderer", new JSONObject().put("contents", new JSONArray()
                .put(new JSONObject().put("playlistPanelVideoRenderer", mine1))
                .put(new JSONObject().put("playlistPanelVideoRenderer", other))
                .put(new JSONObject().put("playlistPanelVideoRenderer", mine2))
                .put(new JSONObject().put("playlistPanelVideoRenderer", mine2))));
        List<Widgets.Item> out = new ArrayList<>();
        YouTubeMusic.addChannelRows(res, me, out, 100);
        assertEquals(2, out.size());   // the first ("selected") upload is kept; the other channel's row and the repeat are not
        assertEquals("ytm:AAAAAAAAAA1", out.get(0).id);
        assertEquals("ytm:AAAAAAAAAA3", out.get(1).id);
        assertEquals("ytm:browse:" + me, out.get(1).track.artistUri);
    }

    @Test public void channelPagesAreToldApartFromArtistPages() throws Exception {
        JSONObject videosShelf = new JSONObject().put("musicCarouselShelfRenderer", new JSONObject().put("contents", new JSONArray()));
        JSONObject channel = new JSONObject().put("header", new JSONObject().put("musicVisualHeaderRenderer", new JSONObject().put("title", textRuns("역사왜곡맨"))))
                .put("contents", new JSONArray().put(videosShelf));
        assertTrue(YouTubeMusic.isChannelPage(channel, "UCsB7nSo9-X44Tsr2ZEDKORw"));
        JSONObject artist = new JSONObject().put("header", new JSONObject().put("musicImmersiveHeaderRenderer", new JSONObject().put("title", textRuns("아이유"))))
                .put("contents", new JSONArray().put(videosShelf));
        assertFalse(YouTubeMusic.isChannelPage(artist, "UCTUR0sVEkD8T5MlSHqgaI_Q"));
        JSONObject withSongs = new JSONObject().put("header", new JSONObject().put("musicVisualHeaderRenderer", new JSONObject()))
                .put("contents", new JSONArray().put(new JSONObject().put("musicShelfRenderer", new JSONObject())));
        assertFalse(YouTubeMusic.isChannelPage(withSongs, "UCqeKxDJotVkhsRT0ye3n-Mw"));
        assertFalse(YouTubeMusic.isChannelPage(channel, "MPREb_abc"));
    }

    private static Widgets.Item artistItem(String id, String name) {
        Widgets.Item it = new Widgets.Item();
        it.type = "ytm_artist"; it.id = id; it.title = name;
        return it;
    }

    @Test public void artistByNameTakesOnlyAnExactName() {
        List<Widgets.Item> found = new ArrayList<>();
        found.add(artistItem("UCaaaaaaaaaaaaaaaaaaaaaa", "더 펄스"));      // what a name search returns for an unknown band
        found.add(artistItem("MPLAUCbbbbbbbbbbbbbbbbbbbbbb", "Ballad Band"));
        assertEquals("", YouTubeMusic.exactArtistId(found, "더펄이밴드"));
        assertEquals("UCbbbbbbbbbbbbbbbbbbbbbb", YouTubeMusic.exactArtistId(found, "ballad  band"));
        assertTrue(YouTubeMusic.creditsArtist("앨범 • 주니퍼 • 2001년", "주니퍼"));
        assertFalse(YouTubeMusic.creditsArtist("앨범 • 주니퍼 • 2001년", "역사왜곡맨"));
    }

    @Test public void lyricsDoNotMatchAgainstAStandInLength() {
        Widgets.Item it = YouTubeMusic.buildItem("ccccccccccc", "곡", "가수", "", "", 0);
        assertTrue(it.track.durationGuessed);
        Player.track = null;
        Player.Track t = Lyrics.withKnownDuration(it.track);
        assertEquals(0L, t.duration);      // never the made-up 3:30
        Widgets.Item known = YouTubeMusic.buildItem("ddddddddddd", "곡", "가수", "", "", 250_000L);
        assertFalse(known.track.durationGuessed);
        assertSame(known.track, Lyrics.withKnownDuration(known.track));
    }
    // ---------------------------------------------------------------- search rows without titled shelves
    private static JSONObject searchRow(String vid, String title, String second) throws Exception {
        JSONArray cols = new JSONArray()
                .put(new JSONObject().put("musicResponsiveListItemFlexColumnRenderer", new JSONObject().put("text", textRuns(title))))
                .put(new JSONObject().put("musicResponsiveListItemFlexColumnRenderer", new JSONObject().put("text", textRuns(second))));
        return new JSONObject().put("musicResponsiveListItemRenderer", new JSONObject()
                .put("flexColumns", cols)
                .put("playlistItemData", new JSONObject().put("videoId", vid)));
    }

    @Test public void searchRowsAreSortedByTheirOwnTypeLabel() throws Exception {
        JSONArray sections = new JSONArray()
                .put(new JSONObject().put("itemSectionRenderer", new JSONObject().put("contents", new JSONArray()
                        .put(searchRow("vvvvvvvvvv1", "230520 WOODZ World tour Sour candy 4k", "Stay Tuned • 조회수 10만회 • 3:14")))))
                .put(new JSONObject().put("itemSectionRenderer", new JSONObject().put("contents", new JSONArray()
                        .put(searchRow("ssssssssss1", "Sour Candy", "노래 • Amitie")))))
                .put(new JSONObject().put("itemSectionRenderer", new JSONObject().put("contents", new JSONArray()
                        .put(searchRow("vvvvvvvvvv2", "SOUR CANDY Choreography", "동영상 • RISIN' • 조회수 26만회")))))
                .put(new JSONObject().put("itemSectionRenderer", new JSONObject().put("contents", new JSONArray()
                        .put(searchRow("eeeeeeeeee1", "뉴스쇼", "에피소드 • 2022. 9. 12.")))));
        JSONObject res = new JSONObject().put("contents", new JSONObject().put("sectionListRenderer", new JSONObject().put("contents", sections)));
        YouTubeMusic.SearchBundle b = new YouTubeMusic.SearchBundle();
        YouTubeMusic.parseSearchResponse(res, b, false);
        assertEquals(1, b.tracks.size());
        assertEquals("ytm:ssssssssss1", b.tracks.get(0).id);
        assertEquals(2, b.videos.size());
    }

    @Test public void songsByTheTopResultsArtistsGoFirst() {
        YouTubeMusic.SearchBundle b = new YouTubeMusic.SearchBundle();
        b.topResult = YouTubeMusic.buildItem("ttttttttttt", "Sour Candy", "Lady GaGa(레이디 가가) 및 BLACKPINK", "", "", 158000);
        b.tracks.add(YouTubeMusic.buildItem("aaaaaaaaaa1", "Sour Candy", "llynx", "", "", 130000));
        b.tracks.add(YouTubeMusic.buildItem("aaaaaaaaaa2", "Sour Candy (Live)", "BLACKPINK", "", "", 170000));
        b.tracks.add(YouTubeMusic.buildItem("aaaaaaaaaa3", "Sour Candy", "Lady Gaga", "", "", 158000));
        b.artists.add(artistItem("UCxxxxxxxxxxxxxxxxxxxxxx", "Sour Candy"));   // a 6-subscriber namesake
        b.tracks.add(YouTubeMusic.buildItem("aaaaaaaaaa4", "Candy", "Sour Candy", "", "", 150000));
        YouTubeMusic.preferFeaturedArtists(b);
        assertEquals("ytm:aaaaaaaaaa2", b.tracks.get(0).id);
        assertEquals("ytm:aaaaaaaaaa3", b.tracks.get(1).id);
        assertEquals("ytm:aaaaaaaaaa1", b.tracks.get(2).id);
        assertEquals("ytm:aaaaaaaaaa4", b.tracks.get(3).id);
    }
    @Test public void recapDatesReadTwoDigitYearsAndMonthRanges() {
        assertEquals(2025, YouTubeMusic.recapYear("25년 6~8월 Recap"));
        assertEquals(2026, YouTubeMusic.recapYear("Recap '26"));
        assertEquals(0, YouTubeMusic.recapYear("50곡"));
        assertEquals(2025 * 12 + 8, YouTubeMusic.recapEndIndex("25년 6~8월 Recap"));
        assertEquals(2026 * 12 + 2, YouTubeMusic.recapEndIndex("25년 12~2월 Recap"));
        assertTrue(YouTubeMusic.recapScore("26년 9~11월 Recap") > YouTubeMusic.recapScore("26년 6~8월 Recap"));
        assertTrue(YouTubeMusic.recapScore("2025 Recap") > YouTubeMusic.recapScore("25년 9~11월 Recap"));
        List<YouTubeMusic.RecapEntry> l = new ArrayList<>();
        YouTubeMusic.RecapEntry e = new YouTubeMusic.RecapEntry();
        e.label = "25년 6~8월 Recap"; e.score = YouTubeMusic.recapScore(e.label);
        l.add(e);
        assertTrue(YouTubeMusic.recapsStale(l, 2026 * 12 + 11));    // a summer-2025 Recap in November 2026
        assertFalse(YouTubeMusic.recapsStale(l, 2025 * 12 + 10));
    }

    @Test public void lyricCreditsAreDropped() {
        Lyrics.Result r = Lyrics.parse("[00:00.00] 作词 : 아이유\n[00:01.00] 作曲 : 이종훈\n[00:02.00]编曲：이채규\n"
                + "[00:03.00]制作人 : 아이유\n[00:04.00]Composer: Lee\n[00:12.00]이 밤 그날의 반딧불을\n"
                + "[00:20.00]당신의 창 가까이 보낼게요\n[03:40.00]未经著作权人许可 不得翻唱翻录或使用", "");
        r = Lyrics.stripCredits(r);
        assertNotNull(r);
        assertEquals(2, r.lines.size());
        assertEquals("이 밤 그날의 반딧불을", r.lines.get(0).text);
        // lyrics that merely contain such characters stay
        assertFalse(Lyrics.isCreditLine("夜空に作曲された星"));
        assertFalse(Lyrics.isCreditLine("Lyrics of my heart"));
        assertTrue(Lyrics.isCreditLine("（混音师）：张三"));
        assertTrue(Lyrics.isCreditLine("此歌曲为没有填词的纯音乐，请您欣赏"));
        // only credits: nothing to show
        assertNull(Lyrics.stripCredits(Lyrics.parse("[00:00.00]作词 : A\n[00:01.00]作曲 : B", "")));
    }

    @Test public void lineOnlyLyricsSweepOverTheirSungLength() {
        // only line starts known: each line fills over an estimate of how long it is sung, then the dots show
        // until the next line when the gap is clearly longer than that
        Lyrics.Result r = Lyrics.parse("[00:09.50]Ayy, ayy, ayy, ayy\n[00:12.00]Ooh, ooh, ooh, ohh\n"
                + "[00:14.50]Needless to say, I keep her in check\n[00:50.00]Then you're left in the dust", "");
        Lyrics.finalizeEndTimes(r, 158_000L);
        assertEquals(12_000L, r.lines.get(0).endTime);   // next line comes before the estimate runs out
        long est = Lyrics.estimateVocalDurationMs("Needless to say, I keep her in check");
        assertEquals(14_500L + est, r.lines.get(2).endTime);   // long break: fill ends, interlude dots
    }

    @Test public void wordTimedVersionOfTheSameLyricsIsPreferred() {
        Lyrics.Result line = Lyrics.parse("[00:09.50]Ayy, ayy, ayy, ayy\n[00:16.20]Ooh, ooh, ooh, ohh\n[00:22.80]Needless to say", "");
        Lyrics.Result words = Lyrics.parseYrc("[9600,5000](9600,1200,0)Ayy, (10800,1300,0)ayy, (12100,1300,0)ayy, (13400,1200,0)ayy\n"
                + "[16300,5000](16300,1200,0)Ooh, (17500,1200,0)ooh, (18700,1200,0)ooh, (19900,1300,0)ohh\n"
                + "[22900,4000](22900,900,0)Needless (23800,600,0)to (24400,800,0)say");
        assertSame(words, Lyrics.preferWordTimed(line, words));
        // a different song / version (starts 4 s later): keep the line-timed one
        Lyrics.Result other = Lyrics.parseYrc("[13600,5000](13600,1200,0)Ayy\n[20300,5000](20300,1200,0)Ooh\n[26900,4000](26900,900,0)Needless");
        assertSame(line, Lyrics.preferWordTimed(line, other));
        assertSame(line, Lyrics.preferWordTimed(line, null));
    }

    @Test public void lyricOffsetsLearnedPerSource() throws Exception {
        assertEquals("lrclib", Lyrics.sourceKey("LRCLIB"));
        assertEquals("lrclib", Lyrics.sourceKey("Namuwiki · LRCLIB"));
        assertEquals("musixmatch", Lyrics.sourceKey("Musixmatch (일부)"));
        assertEquals("qq_music", Lyrics.sourceKey("QQ Music"));
        android.content.Context c = org.robolectric.RuntimeEnvironment.getApplication();
        MainActivity.prefs(c).edit().putString("lyr_off_src", "{\"netease\":{\"a\":-500,\"b\":-250,\"c\":-750}}").apply();
        assertEquals(-500L, Lyrics.sourceOffsetMs(c, "netease"));
        assertEquals(0L, Lyrics.sourceOffsetMs(c, "lrclib"));
    }

    @Test public void lineFillFollowsTheSongsPace() throws Exception {
        assertEquals(3, Lyrics.syllables("all I want"));
        assertEquals(4, Lyrics.syllables("사랑해요"));
        assertEquals(2, Lyrics.syllables("hmm yeah"));
        // a ballad: ten 8-syllable lines sung in ~2.4 s, each followed by a pause up to the next line 4 s later,
        // except a few packed lines: the fill should end well before the next line
        StringBuilder lrc = new StringBuilder();
        long t = 10_000;
        for (int i = 0; i < 12; i++) {
            lrc.append(String.format(java.util.Locale.US, "[%02d:%02d.%02d]I don't want a lot for Christmas\n", t / 60000, (t / 1000) % 60, (t % 1000) / 10));
            t += i % 3 == 0 ? 2_600 : 4_000;
        }
        Lyrics.Result r = Lyrics.finalizeEndTimes(Lyrics.parse(lrc.toString(), ""), 200_000);
        Lyrics.Line l = r.lines.get(1);
        long gap = r.lines.get(2).time - l.time;
        assertTrue("fill " + (l.endTime - l.time) + " of gap " + gap, l.endTime - l.time < gap - 500);
        assertTrue(l.endTime - l.time > 2_000);
    }
}
