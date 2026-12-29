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
        SearchRank.rank("die for you", l);
        assertEquals("aaaaaaaaaa3", YouTubeMusic.videoIdOf(l.get(0).track.uri));
        // asked for by name: the remix stays where YouTube Music put it among the matches
        List<Widgets.Item> r = new ArrayList<>();
        r.add(YouTubeMusic.buildItem("bbbbbbbbbb1", "Die For You (Remix)", "The Weeknd, Ariana Grande", "", "", 232000));
        r.add(YouTubeMusic.buildItem("bbbbbbbbbb2", "Die For You", "The Weeknd", "", "", 260000));
        SearchRank.rank("die for you remix", r);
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
        SearchRank.Engine e = new SearchRank.Engine();
        e.top = b.topResult;
        for (int i = 0; i < b.tracks.size(); i++) e.songs.put(b.tracks.get(i).id, i);
        SearchRank.rank("sour candy", b.tracks, e, null);
        // the song itself first, the live take nobody asked for not before the other namesakes' studio songs
        assertEquals("ytm:aaaaaaaaaa3", b.tracks.get(0).id);
        assertEquals("ytm:aaaaaaaaaa1", b.tracks.get(1).id);
        assertEquals("ytm:aaaaaaaaaa3", SearchRank.topResult("sour candy", b.topResult, b.tracks.get(0)).id);
    }

    private static Widgets.Item song(String id, String title, String artist, long ms, long plays) {
        Widgets.Item it = YouTubeMusic.buildItem((id + "xxxxxxxxxxx").substring(0, 11), title, artist, "", "", ms);
        it.plays = plays;
        return it;
    }

    private static String firstFor(String q, Widgets.Item... l) {
        List<Widgets.Item> x = new ArrayList<>(java.util.Arrays.asList(l));
        SearchRank.rank(q, x);
        return x.get(0).track.artist;
    }

    @Test public void playCountsAreRead() {
        assertEquals(150_000_000L, SearchRank.plays("1.5억회 재생"));
        assertEquals(26_000L, SearchRank.plays("조회수 2.6만회"));
        assertEquals(1_200_000_000L, SearchRank.plays("1.2B plays"));
        assertEquals(34_000L, SearchRank.plays("3.4万 回再生"));
        assertEquals(124L, SearchRank.plays("124회 재생"));
        assertEquals(0L, SearchRank.plays("아이유 • 3:54"));
    }

    @Test public void theKnownSongComesBeforeItsNamesakes() {
        assertEquals("ROSÉ & Bruno Mars", firstFor("아파트", song("a", "APT.", "ROSÉ & Bruno Mars", 170_000, 4_500_000_000L),
                song("b", "아파트", "뽕짝메들리", 187_000, 14_000)));
        assertEquals("EXO", firstFor("첫눈", song("a", "첫 눈 The First Snow", "EXO", 208_000, 140_000_000L), song("b", "첫눈", "TotoDays", 190_000, 124)));
        assertEquals("NewJeans", firstFor("hype boy", song("b", "Boy", "Someone", 190_000, 90_000_000L), song("a", "Hype Boy", "NewJeans", 180_000, 800_000_000L)));
        // the artist named decides, whatever the play counts
        assertEquals("WOODZ", firstFor("woodz drowning", song("b", "Drowning (feat. Kodak Black)", "A Boogie Wit da Hoodie", 210_000, 1_200_000_000L),
                song("a", "Drowning", "WOODZ", 245_000, 200_000_000L)));
    }

    @Test public void repeatedListingsOfOneRecordingAreDropped() {
        List<Widgets.Item> l = new ArrayList<>(java.util.Arrays.asList(song("a", "Spring Day", "BTS", 275_000, 900_000_000L),
                song("b", "Spring Day", "BTS", 275_600, 100_000L), song("c", "Spring Day", "BaB", 147_000, 1000)));
        SearchRank.rank("spring day", l);
        assertEquals(2, l.size());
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

    @Test public void songInfoAboveTheLyricsIsDropped() {
        Lyrics.Result r = Lyrics.stripCredits(Lyrics.parse("[00:00.60]\n[00:00.90]TAEYEON (태연) – 사계 (Four Seasons)\n[00:00.95]Single: 사계 (Four Seasons)\n"
                + "[00:01.10]Composition: Josh Cumbee, Kenzie\n[00:01.20]Vocal Directed by：Kriz\n[00:01.30]Original Publisher：San Remo Music\n[00:01.40]작사 : 켄지\n"
                + "[00:01.45]작곡/편곡 켄지\n[00:01.47]演唱&混音：阿米\n[00:01.48]----------\n[00:01.50]기타：서원진\n[00:01.60]사계절이 와, 그리고 또 떠나\n[00:07.60]그가 말했다: 노래: 안녕\n[00:12.00]태양：\n[00:12.10]내 겨울을 주고", ""), "사계 Four Seasons", "TAEYEON");
        List<String> left = new ArrayList<>();
        for (Lyrics.Line l : r.lines) if (!l.text.trim().isEmpty()) left.add(l.text);
        assertEquals(java.util.Arrays.asList("사계절이 와, 그리고 또 떠나", "그가 말했다: 노래: 안녕", "내 겨울을 주고"), left);
        // the title alone, long before the singing; a title that is sung stays
        r = Lyrics.stripCredits(Lyrics.parse("[00:06.49]바람기억\n[00:32.50]바람 불어와\n[00:47.00]지나간 세월에", ""), "바람기억", "나얼");
        assertEquals("바람 불어와", r.lines.get(0).text);
        r = Lyrics.stripCredits(Lyrics.parse("[00:02.00]Supernova\n[00:05.00]Watch out\n[00:07.00]Look at me go - oh", ""), "Supernova", "aespa");
        assertEquals(3, r.lines.size());
        r = Lyrics.stripCredits(Lyrics.parse("[00:02.00]Oh - my - love\n[00:05.00]Watch out", ""), "Supernova", "aespa");
        assertEquals(2, r.lines.size());
    }

    @Test public void localizedTitleCardsAreRemovedBeforePartLabels() {
        for (String header : new String[]{"예시제목-金小明", "金小明－예시제목", "예시제목（原声带）—金小明 (김소명)",
                "金小明｜《예시제목》", "예시제목 金小明", "金小明 예시제목", "예시제목（金小明）", "김소명 - 예시제목", "歌曲名：예시제목\n[00:00.22]演唱者：金小明",
                "예시제목\n[00:00.22]金小明", "金小明\n[00:00.22]예시제목"}) {
            Lyrics.Result r = named(Lyrics.parse("[00:00.00]" + header + "\n[00:00.50]作词：测试\n"
                    + "[00:02.00]첫 번째 문장입니다\n[00:05.00]예시제목\n[00:07.00]金小明", ""), "Kugou · NetEase");
            r = Lyrics.stripCredits(r, "예시제목 (영화 OST)", "김소명");
            assertEquals(header, 3, r.lines.size());
            assertEquals("첫 번째 문장입니다", r.lines.get(0).text);
            assertEquals(2000L, r.lines.get(0).time);
            assertEquals("金小明", r.lines.get(2).text);
        }
    }

    @Test public void kugouUsesLocalTagsAndKeepsTheFirstSungWords() {
        String body = "[1000,2100]<0,1000,0>첫 줄 - <1000,1100,0>예시\n"
                + "[4000,900]<0,900,0>두 번째\n[5000,900]<0,900,0>세 번째";
        for (String start : new String[]{"", "[ti:本地标题]\n[ar:王小明]\n[0,900]<0,900,0>王小明-本地标题\n"}) {
            Lyrics.Result r = KugouLyrics.parse(start + body, "Example");
            assertNotNull(r);
            assertEquals(3, r.lines.size());
            Lyrics.Line first = r.lines.get(0);
            assertEquals("첫 줄 - 예시", first.text);
            assertEquals(1000, first.time);
            assertEquals(2000, first.words.get(1).start);
            assertEquals(3100, first.endTime);
        }
    }

    @Test public void qqHeaderRemovedBeforeItCanBecomeTheFirstLinesTranslation() throws Exception {
        String lrc = "[00:00.00]示例歌名／王小明\n[00:00.05]시작 문장입니다\n[00:02.40]두 번째 문장";
        String response = new JSONObject().put("lyric", android.util.Base64.encodeToString(
                lrc.getBytes("UTF-8"), android.util.Base64.NO_WRAP)).toString();
        String page = new JSONObject().put("data", new JSONObject().put("song", new JSONObject().put("list",
                new JSONArray().put(new JSONObject().put("songname", "示例歌名").put("songmid", "test")
                        .put("singer", new JSONArray().put(new JSONObject().put("name", "王小明"))))))).toString();
        Lyrics.testHttp = url -> url.contains("client_search") ? page : response;
        try {
            java.lang.reflect.Method lookup = Lyrics.class.getDeclaredMethod("lookupQqMusic", String.class, String.class,
                    String.class, long.class, boolean.class);
            lookup.setAccessible(true);
            Lyrics.Result r = (Lyrics.Result) lookup.invoke(null, "가수예시", "Example", "Example", 180000L, true);
            Lyrics.extractDualKoreanLines(r);
            assertEquals("시작 문장입니다", r.lines.get(0).text);
            assertNull(r.lines.get(0).trans);
            assertEquals(50, r.lines.get(0).time);
        } finally { Lyrics.testHttp = null; }
    }

    @Test public void neteaseUsesTheSelectedRecordingsArtistName() throws Exception {
        String search = new JSONObject().put("result", new JSONObject().put("songs", new JSONArray()
                .put(new JSONObject().put("name", "Example").put("id", 42).put("duration", 181000)
                        .put("artists", new JSONArray().put(new JSONObject().put("name", "王小明")))))).toString();
        String lyrics = new JSONObject().put("lrc", new JSONObject().put("lyric",
                "[00:09.00]王小明－Example\n[00:10.25]첫 문장입니다\n[00:12.00]다음 문장입니다")).toString();
        Lyrics.testHttp = url -> url.contains("/search/") ? search : lyrics;
        try {
            java.lang.reflect.Method lookup = Lyrics.class.getDeclaredMethod("lookupNetEase", String.class, String.class,
                    String.class, long.class, boolean.class);
            lookup.setAccessible(true);
            Lyrics.Result r = (Lyrics.Result) lookup.invoke(null, "왕소명", "Example", "Example", 180000L, false);
            assertEquals("첫 문장입니다", r.lines.get(0).text);
            assertEquals(10250, r.lines.get(0).time);
            assertEquals(1000, r.off);
        } finally { Lyrics.testHttp = null; }
    }

    @Test public void genuineOpeningLyricsAreNotCredits() {
        for (String opening : new String[]{"晴天", "두 글자", "첫 줄 - 둘째 말", "비-가 내려", "노래하는 사람"}) {
            Lyrics.Result r = Lyrics.stripCredits(named(Lyrics.parse("[00:00.00]" + opening
                    + "\n[00:01.00]오늘의 문장\n[00:04.00]비-金小明", ""), "NetEase"), "비", "김소명");
            assertEquals(opening, r.lines.get(0).text);
            assertEquals(3, r.lines.size());
        }
    }

    @Test public void farApartButOnOneSideGoesWithTheWordTimed() {
        java.util.function.LongFunction<Lyrics.Result> song = at -> {
            Lyrics.Result r = new Lyrics.Result();
            r.synced = true;
            for (int i = 0; i < 12; i++) {
                long s = 10_000L + 5_000L * i + at + (at == 0 ? 0 : (i * (at + 37) % 11) * 12 - 60);
                String x = "이건 " + (char) ('가' + i * 600) + "번째 줄이야";
                r.lines.add(new Lyrics.Line(s, s + 2_000L, x, at == 1_400L ? new ArrayList<>(java.util.Arrays.asList(new Lyrics.Word(s, 2_000L, x))) : null));
            }
            return r;
        };
        Lyrics.Result y = song.apply(0);
        LyricSync.settle(y, song.apply(600), song.apply(1_400L));
        assertEquals(11_400L, y.lines.get(0).time, 150);
        // what was word-timed moves with its line
        Lyrics.Result w = song.apply(1_400L);
        LyricSync.settle(w, song.apply(0), song.apply(5));
        assertEquals(w.lines.get(3).time, w.lines.get(3).words.get(0).start);
        assertEquals(25_000L, w.lines.get(3).time, 150);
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

    private static String entry(int seconds, int firstLine) throws Exception {
        StringBuilder lrc = new StringBuilder();
        for (int i = 0; i < 8; i++) lrc.append(String.format(java.util.Locale.US, "[%02d:%02d.00]이 노래의 %d번째 줄이야\n", (firstLine + i * 5) / 60, (firstLine + i * 5) % 60, i + 1));
        return new JSONObject().put("trackName", "같은 노래").put("artistName", "가수").put("duration", seconds).put("syncedLyrics", lrc.toString()).put("plainLyrics", "").toString();
    }

    private static Lyrics.Result lyricsOf(Player.Track t) throws Exception {
        Lyrics.Result[] got = new Lyrics.Result[1];
        boolean[] done = {false};
        Lyrics.fetch(t, r -> { got[0] = r; done[0] = true; });
        for (int i = 0; i < 400 && !done[0]; i++) { Thread.sleep(25); org.robolectric.shadows.ShadowLooper.idleMainLooper(); }
        assertTrue("lyrics looked up", done[0]);
        return got[0];
    }

    /**
     * One song, two recordings: the one playing (200 s) and one with a minute of intro (260 s). Lyrics looked up before
     * the length is known, or with a wrong one, are looked up again once the player tells it.
     */
    @Test public void lyricsOfTheRecordingThatPlays() throws Exception {
        android.content.Context c = org.robolectric.RuntimeEnvironment.getApplication();
        Img.appContext = c;
        String both = "[" + entry(260, 70) + "," + entry(200, 10) + "]";
        Lyrics.testHttp = url -> url.startsWith("https://lrclib.net/api/search") ? both : null;
        YouTubeMusic.testFixtures = k -> new ArrayList<>();
        try {
            for (long wrong : new long[]{0L, 260_000L}) {      // not known in time / still the song before
                Lyrics.clearCache(c);
                Player.Track t = YouTubeMusic.buildItem("recording" + wrong, "같은 노래", "가수", "", "https://lh3.googleusercontent.com/a", wrong).track;
                assertEquals(wrong == 0, t.durationGuessed);
                Player.track = t;
                assertEquals("the best guess meanwhile", 70_000L, lyricsOf(t).lines.get(0).time);
                YouTubeMusic.handleWebState(YouTubeMusic.playGen, true, 12_000L, 200_000L, false);
                for (int i = 0; i < 20; i++) { Thread.sleep(25); org.robolectric.shadows.ShadowLooper.idleMainLooper(); }
                assertEquals("lyrics of the recording that plays", 10_000L, lyricsOf(t).lines.get(0).time);
                // and that is what is kept
                Lyrics.settingsChanged();
                assertEquals(10_000L, lyricsOf(t).lines.get(0).time);
            }
        } finally { Lyrics.testHttp = null; YouTubeMusic.testFixtures = null; Player.track = null; Player.playing = false; Lyrics.clearCache(c); }
    }

    /** Until the new song sounds (position -1: the page still has the old one) its clock stays at the start. */
    @Test public void clockWaitsForTheNewSong() throws Exception {
        YouTubeMusic.testFixtures = k -> new ArrayList<>();
        try {
            List<Player.Track> q = new ArrayList<>();
            q.add(YouTubeMusic.buildItem("waiting0001", "새 노래", "가수", "", "", 200_000L).track);
            YouTubeMusic.play(q, 0, "");
            for (int i = 0; i < 6; i++) {
                org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(500));
                YouTubeMusic.handleWebState(YouTubeMusic.playGen, true, -1L, 0L, false);
                assertEquals(0L, Player.position());
                assertEquals(200_000L, Player.track.duration);
            }
            YouTubeMusic.handleWebState(YouTubeMusic.playGen, true, 600L, 200_000L, false);
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(400));
            assertEquals(1_000L, Player.position(), 160);
        } finally { YouTubeMusic.testFixtures = null; Player.track = null; Player.playing = false; }
    }

    /** A line held by mistake moves one song at most, and a reset really puts it back. */
    @Test public void bigOffsetsStayWithTheirSong() throws Exception {
        android.content.Context c = org.robolectric.RuntimeEnvironment.getApplication();
        Img.appContext = c;
        Lyrics.testHttp = url -> { try { return url.startsWith("https://lrclib.net/api/search") ? "[" + entry(200, 10) + "]" : null; } catch (Exception e) { return null; } };
        YouTubeMusic.testFixtures = k -> new ArrayList<>();
        try {
            Player.Track[] t = new Player.Track[4];
            for (int i = 0; i < 4; i++) { t[i] = YouTubeMusic.buildItem("offset" + i, "같은 노래", "가수", "", "", 200_000L).track; Player.track = t[i]; assertNotNull(lyricsOf(t[i])); }
            Lyrics.setSyncOffsetMs(c, t[0].id, 2_300L);
            Lyrics.setSyncOffsetMs(c, t[1].id, 2_100L);
            assertEquals("another song", 0L, Lyrics.syncOffsetMs(c, t[2].id));
            Lyrics.clearSyncOffset(c, t[0].id);
            assertEquals("reset", 0L, Lyrics.syncOffsetMs(c, t[0].id));
            Lyrics.setSyncOffsetMs(c, t[2].id, -400L);
            Lyrics.setSyncOffsetMs(c, t[3].id, -300L);
            assertEquals("what a source is usually off by", -350L, Lyrics.syncOffsetMs(c, t[0].id));
            Lyrics.clearSyncOffset(c, t[2].id);
            assertEquals("forgotten with the reset", 0L, Lyrics.syncOffsetMs(c, t[2].id));
        } finally { Lyrics.testHttp = null; YouTubeMusic.testFixtures = null; Player.track = null; Lyrics.clearCache(c); }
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
        // a ballad: 8-syllable lines sung in ~2.4 s, some packed, some with 12 s to the next line: there the fill ends
        // well before it. With only 4 s the last note is held (what such lines mostly do), so it runs on.
        StringBuilder lrc = new StringBuilder();
        long t = 10_000;
        for (int i = 0; i < 12; i++) {
            lrc.append(String.format(java.util.Locale.US, "[%02d:%02d.%02d]I don't want a lot for Christmas\n", t / 60000, (t / 1000) % 60, (t % 1000) / 10));
            t += i % 3 == 0 ? 2_600 : i % 3 == 1 ? 12_000 : 4_000;
        }
        Lyrics.Result r = Lyrics.finalizeEndTimes(Lyrics.parse(lrc.toString(), ""), 200_000);
        Lyrics.Line l = r.lines.get(1);
        long gap = r.lines.get(2).time - l.time;
        assertTrue("fill " + (l.endTime - l.time) + " of gap " + gap, l.endTime - l.time < gap - 500);
        assertTrue(l.endTime - l.time > 2_000);
        assertEquals("held", r.lines.get(3).time, r.lines.get(2).endTime);
    }

    // ---------------------------------------------------------------- lyrics timing
    /** Six lines sung a word every 400 ms; {@code shift}: ms added from line {@code from} on. */
    private static String yrc(int from, long shift) {
        String[] lines = {"In the middle of the night", "I was calling out your name", "Every street was full of light",
                "Nothing here will be the same", "Hold me closer till the dawn", "Now the summer days are gone"};
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            long t = 10_000L + i * 5_000L + (i >= from ? shift : 0);
            String[] w = lines[i].split(" ");
            b.append("[").append(t).append(",").append(w.length * 400).append("]");
            for (int k = 0; k < w.length; k++) b.append("(").append(t + k * 400).append(",400,0)").append(w[k]).append(k + 1 < w.length ? " " : "");
            b.append("\n");
        }
        return b.toString();
    }

    private static final String LRC = "[00:10.10]In the middle of the night\n[00:14.90]I was calling out your name\n[00:20.00]Every street was full of light\n"
            + "[00:25.10]Nothing here will be the same\n[00:30.00]Hold me closer till the dawn\n[00:35.00]Now the summer days are gone";

    @Test public void wordTimingThatDriftsAfterTheIntroIsMovedBackOntoTheLines() {
        // the first three lines agree, then the other source's version runs 6 s later: once taken as it was
        Lyrics.Result r = Lyrics.preferWordTimed(Lyrics.parse(LRC, ""), Lyrics.parseYrc(yrc(3, 6_000L)));
        assertEquals(6, r.lines.size());
        long[] want = {10_000, 15_000, 20_000, 25_000, 30_000, 35_000};
        for (int i = 0; i < 6; i++) {
            assertTrue("line " + i + " starts " + r.lines.get(i).time, Math.abs(r.lines.get(i).time - want[i]) <= 300);
            assertNotNull(r.lines.get(i).words);
        }
        // the third word of the fourth line, 800 ms into it
        assertEquals(25_800, r.lines.get(3).words.get(2).start, 300);
        assertEquals("lrclib", Lyrics.sourceKey(Lyrics.preferWordTimed(named(Lyrics.parse(LRC, ""), "LRCLIB"), named(Lyrics.parseYrc(yrc(3, 6_000L)), "NetEase")).source));
    }

    private static Lyrics.Result named(Lyrics.Result r, String s) { r.source = s; return r; }

    @Test public void wordTimingFitsLinesThatAreSplitDifferently() {
        // two of the source's lines are one line here
        String joined = "[00:10.00]In the middle of the night I was calling out your name\n[00:20.00]Every street was full of light\n"
                + "[00:25.00]Nothing here will be the same\n[00:30.00]Hold me closer till the dawn\n[00:35.00]Now the summer days are gone";
        Lyrics.Result r = Lyrics.preferWordTimed(Lyrics.parse(joined, ""), Lyrics.parseYrc(yrc(0, 0)));
        assertEquals(5, r.lines.size());
        assertEquals(12, r.lines.get(0).words.size());
        assertEquals(15_000, r.lines.get(0).words.get(6).start, 50);     // "I", in the second half
        // unrelated lyrics: nothing is taken over
        Lyrics.Result line = Lyrics.parse("[00:10.00]완전히 다른 노래의 가사\n[00:15.00]한 글자도 겹치지 않아요\n[00:20.00]그래서 그대로 둬요", "");
        assertSame(line, Lyrics.preferWordTimed(line, Lyrics.parseYrc(yrc(0, 0))));
    }

    @Test public void wordsWithBracketsAreKept() {
        Lyrics.Result r = Lyrics.parseYrc("[1000,2000](1000,500,0)(Hey) (1500,500,0)you (2000,1000,0)(ooh)");
        assertEquals("(Hey) you (ooh)", r.lines.get(0).text);
        assertEquals(3, r.lines.get(0).words.size());
    }

    @Test public void theFillFollowsTheWords() {
        Lyrics.Line l = Lyrics.parseYrc("[1000,3000](1000,500,0)Oh (2500,1500,0)baby").lines.get(0);
        assertEquals(0f, LyricSync.charsSung(l, 6000, 900), 0.01f);
        assertEquals(1f, LyricSync.charsSung(l, 6000, 1250), 0.01f);
        assertEquals(2f, LyricSync.charsSung(l, 6000, 2400), 0.01f);     // rests between the words
        assertEquals(7f, LyricSync.charsSung(l, 6000, 4000), 0.01f);
        // no word timing: steady over the syllables, waits at the comma, holds the end, and never runs backwards
        Lyrics.Line g = new Lyrics.Line(1000, "사랑해, 너만을");
        g.endTime = 5000;
        float last = 0;
        for (long p = 1000; p <= 5000; p += 50) { float x = LyricSync.charsSung(g, 9000, p); assertTrue(x >= last); last = x; }
        assertEquals(8f, last, 0.01f);
        assertTrue("last syllable held", LyricSync.charsSung(g, 9000, 4200) < 7.5f);
    }

    // ---------------------------------------------------------------- recommendations
    private static RecapStats.Row row(Player.Track t, long when, boolean skipped) {
        RecapStats.Row r = new RecapStats.Row();
        r.id = t.id; r.uri = t.uri; r.name = t.name; r.artist = t.artist; r.dur = t.duration; r.when = when;
        r.exact = true; r.plays = skipped ? 0 : 1; r.skipped = skipped; r.counted = r.completed = !skipped;
        r.ms = skipped ? 5_000 : t.duration; r.end = skipped ? "next" : Listen.END;
        return r;
    }

    private static Player.Track track(String id, String name, String artist, long ms) {
        Player.Track t = song(id, name, artist, ms, 0).track;
        t.year = 2020;
        return t;
    }

    @Test public void tasteWeighsPlaysSkipsAndTime() {
        long now = 1_800_000_000_000L, day = 86_400_000L;
        Player.Track fav = track("f", "Fav", "A", 200_000), old = track("o", "Old", "B", 200_000), bad = track("b", "Bad", "C", 200_000);
        List<RecapStats.Row> rows = new ArrayList<>();
        for (int i = 0; i < 5; i++) { rows.add(row(fav, now - i * day, false)); rows.add(row(old, now - (300 + i) * day, false)); rows.add(row(bad, now - i * day, true)); }
        Taste.Model m = Taste.compute(rows, new ArrayList<>(), new java.util.HashSet<>(), now);
        assertTrue(m.song(fav) > 0.6);
        assertTrue(m.song(old) < 0.2 && m.song(old) > 0);
        assertTrue(m.song(bad) < -0.4);
        assertEquals(1.0, m.artist("A"), 0.01);
        assertEquals(0.0, m.artist("C"), 0.01);
        assertTrue(m.knows(old));
        assertFalse(m.knows(track("n", "New", "D", 200_000)));
    }

    @Test public void newHoldsOnlyUnheardSongsAndPutsSharedOnesFirst() throws Exception {
        long now = 1_800_000_000_000L;
        Player.Track s1 = track("s1", "Seed 1", "A", 200_000), s2 = track("s2", "Seed 2", "B", 201_000), bad = track("b", "Bad", "C", 202_000);
        List<RecapStats.Row> rows = new ArrayList<>();
        for (int i = 0; i < 4; i++) { rows.add(row(s1, now - i, false)); rows.add(row(s2, now - i, false)); rows.add(row(bad, now - i, true)); }
        Taste.Model m = Taste.compute(rows, new ArrayList<>(), new java.util.HashSet<>(), now);
        assertEquals(2, Reco.pickSeeds(m, 10, new java.util.Random(1)).size());
        List<Player.Track> r1 = new ArrayList<>(), r2 = new ArrayList<>();
        r1.add(s2); r1.add(bad); r1.add(track("kk", "Song (Karaoke Version)", "K", 200_000));
        for (int i = 0; i < 20; i++) r1.add(track("p" + i, "One " + i, "P" + i / 2, 150_000 + i * 3000));
        r1.add(track("both", "Both", "Z", 260_000));
        r2.add(track("both", "Both", "Z", 260_000));
        for (int i = 0; i < 20; i++) r2.add(track("q" + i, "Two " + i, "Q" + i / 2, 151_000 + i * 3000));
        List<Reco.Seed> seeds = java.util.Arrays.asList(new Reco.Seed(s1, 1, r1), new Reco.Seed(s2, 1, r2));
        assertEquals("Both", Reco.vote(seeds, m).stream().filter(c -> c.votes == 2).findFirst().get().t.name);
        Reco.Daily d = new Reco.Daily();
        Reco.fillNew(d, seeds, m, new java.util.HashMap<>(), 2026);
        assertEquals(30, d.picks.size());
        String prev = "", prev2 = "";
        for (Widgets.Item it : d.picks) {
            assertFalse(it.title, m.knows(it.track) || it.title.contains("Karaoke"));
            assertFalse("artists are spread out", it.track.artist.equals(prev) || it.track.artist.equals(prev2));
            prev2 = prev; prev = it.track.artist;
        }
        // offered before: others go first the next day
        java.util.Map<String, Integer> shown = new java.util.HashMap<>();
        for (Widgets.Item it : d.picks.subList(0, 10)) shown.put(YouTubeMusic.songKey(it.track), 1);
        Reco.Daily e = new Reco.Daily();
        Reco.fillNew(e, seeds, m, shown, 2026);
        for (Widgets.Item it : e.picks.subList(0, 10)) assertFalse(shown.containsKey(YouTubeMusic.songKey(it.track)));
        // a mix leans on new songs but has the favourites in it, and survives being stored
        Reco.Mix x = Reco.mix(seeds, m, new java.util.HashSet<>());
        assertTrue(x.tracks.stream().anyMatch(i -> i.id.equals(s1.id)));
        e.mixes.add(x);
        e.day = "2026-01-01";
        Reco.Daily back = Reco.fromJson(Reco.toJson(e));
        assertEquals(x.tracks.size(), back.mixes.get(0).tracks.size());
        assertEquals(e.picks.get(3).track.uri, back.picks.get(3).track.uri);
        assertEquals(2020, back.picks.get(3).track.year);
    }

    @Test public void aRunningRadioIsTidied() {
        long now = 1_800_000_000_000L;
        Player.Track seed = track("s", "Seed", "A", 200_000), bad = track("b", "Bad", "C", 202_000);
        List<RecapStats.Row> rows = new ArrayList<>();
        for (int i = 0; i < 4; i++) { rows.add(row(seed, now - i, false)); rows.add(row(bad, now - i, true)); }
        Taste.Model m = Taste.compute(rows, new ArrayList<>(), new java.util.HashSet<>(), now);
        List<Player.Track> got = java.util.Arrays.asList(track("1", "One", "X", 200_000), track("2", "Two", "X", 210_000), bad,
                track("3", "Three (Live)", "Y", 220_000), track("4", "Four", "Y", 230_000), track("5", "Five", "Z", 240_000));
        List<Player.Track> out = Reco.tidyRadio(got, m, seed, new ArrayList<>());
        assertEquals("One", out.get(0).name);
        assertEquals("Four", out.get(1).name);
        for (Player.Track t : out) assertFalse(t.name.equals("Bad") || t.name.contains("Live"));
    }

    @Test public void theTimingMostPeopleAgreeOnIsTaken() {
        Lyrics.Result a = Lyrics.parse(LRC, ""), b = Lyrics.parse(LRC.replace(".10]", ".20]"), "");
        Lyrics.Result off = Lyrics.parse(LRC.replace("[00:25", "[00:29").replace("[00:30", "[00:34").replace("[00:35", "[00:39"), "");
        assertTrue(LyricSync.mostAgreed(java.util.Arrays.asList(off, a, b)) != off);
    }

    @Test public void aSlowChorusIsFilledSlowerThanAFastVerse() {
        StringBuilder lrc = new StringBuilder();
        long t = 0;
        for (int i = 0; i < 24; i++) {
            lrc.append(String.format(java.util.Locale.US, "[%02d:%02d.%02d]사랑을 노래해 다시\n", t / 60000, (t / 1000) % 60, (t % 1000) / 10));
            t += i < 12 ? 1_600 : 4_000;
        }
        Lyrics.Result r = Lyrics.finalizeEndTimes(Lyrics.parse(lrc.toString(), ""), 200_000);
        // with one pace for the whole song the chorus was full after half of its line
        assertEquals(r.lines.get(19).time, r.lines.get(18).endTime);
    }

    @Test public void youtubeCuesDoNotStretchTheFillOverPauses() throws Exception {
        StringBuilder b = new StringBuilder("{\"timedLyricsModel\":{\"lyricsData\":{\"timedLyricsData\":[");
        long t = 1_000;
        for (int i = 0; i < 12; i++) {
            long next = t + (i == 6 ? 13_000 : 3_000);
            b.append(i > 0 ? "," : "").append("{\"lyricLine\":\"그날의 반딧불을 당신의\",\"cueRange\":{\"startTimeMilliseconds\":\"").append(t)
                    .append("\",\"endTimeMilliseconds\":\"").append(next).append("\"}}");
            t = next;
        }
        Lyrics.Result r = Lyrics.finalizeEndTimes(Lyrics.parseYtmTimedLyrics(new JSONObject(b + "]}}}")), 60_000);
        assertEquals("YouTube Music", r.source);
        Lyrics.Line slow = r.lines.get(6);
        assertTrue("sung for " + (slow.endTime - slow.time), slow.endTime - slow.time < 6_000);
    }

    @Test public void englishTitlesOfKoreanSongsStayFirst() {
        List<Widgets.Item> l = new ArrayList<>();
        l.add(song("ghrlZIMDzbM", "Hype Boy", "NewJeans", 180_000L, 850_000_000L));
        l.add(song("Uaaaaaaaaaa", "I'll Whip Ya Head Boy", "50 Cent", 237_000L, 90_000_000L));
        SearchRank.rank("hype boy", l);
        assertEquals("Hype Boy", l.get(0).track.name);
    }

    @Test public void aRadioTellsWhichSceneASongBelongsTo() {
        Player.Track queen = YouTubeMusic.buildItem("aaaaaaaaaaa", "Bohemian Rhapsody", "Queen", "", "", 355_000L).track;
        RadioDigging.SeedProfile p = RadioDigging.profileOf(queen, null);
        List<Player.Track> radio = new ArrayList<>();
        for (int i = 0; i < 10; i++) radio.add(YouTubeMusic.buildItem("bbbbbbbbbb" + i, "Dream On " + i, "Aerosmith", "", "", 200_000L).track);
        RadioDigging.correctScene(p, radio);
        assertEquals(RadioDigging.Scene.WESTERN_GLOBAL, p.scene);
    }

    @Test public void groqContextTranslationParsesAndRedistributesToTimestamps() {
        Lyrics.Result r = Lyrics.parse(
                "[00:05.00]I remember when you said\n"
                + "[00:08.50]that you would never let me go\n"
                + "[00:12.00]이미 한국어인 가사\n"
                + "[00:22.00]Even if the sky falls down", "");
        String prompt = LyricsTranslate.buildUserPrompt("Skyline", "Nova", "ko", r);
        assertTrue("includes title and artist", prompt.contains("Song: Skyline — Nova"));
        assertTrue("includes numbered timestamps", prompt.contains("[0] (00:05) I remember when you said"));
        assertTrue("marks stanza pause", prompt.contains("\n\n[3] (00:22) Even if the sky falls down"));

        String raw = "<think>group 0+1 together</think>\n```json\n"
                + "{\"lines\":["
                + "{\"i\":0,\"t\":\"네가 했던 그 말을 기억해\"},"
                + "{\"i\":1,\"t\":\"절대 날 놓지 않겠다던\"},"
                + "{\"i\":2,\"t\":\"이미 한국어인 가사\"},"
                + "{\"i\":3,\"t\":\"하늘이 무너져 내려도\"}"
                + "]}\n```";
        List<String> parsed = LyricsTranslate.parseResponse(raw, r, "ko");
        assertNotNull(parsed);
        assertEquals(4, parsed.size());
        assertEquals("네가 했던 그 말을 기억해", parsed.get(0));
        assertEquals("절대 날 놓지 않겠다던", parsed.get(1));
        assertNull("already-Korean line left null", parsed.get(2));
        assertEquals("하늘이 무너져 내려도", parsed.get(3));
    }

    @Test public void deepSeekThinkingIsAlwaysExplicit() throws Exception {
        for (boolean optional : new boolean[]{true, false}) for (String effort : new String[]{"low", LyricsTranslate.EFFORT_NONE}) {
            JSONObject req = new JSONObject(LyricsTranslate.buildRequestJson(LyricsTranslate.Provider.DEEPSEEK,
                    LyricsTranslate.MODEL_DEEPSEEK, "s", "u", effort, 100, optional));
            boolean low = "low".equals(effort);
            assertEquals(low ? "enabled" : "disabled", req.getJSONObject("thinking").getString("type"));
            assertEquals(low ? "low" : "", req.optString("reasoning_effort", ""));
        }
    }

    @Test public void longSongsGoOutInPartsAndRepeatsAreAskedOnce() throws Exception {
        StringBuilder lrc = new StringBuilder();
        for (int i = 0; i < 50; i++) {
            String text = i % 10 == 9 ? "This is the chorus" : i == 5 ? "Oh oh oh" : "Different line number " + (char) ('a' + i % 26) + i;
            lrc.append(String.format(java.util.Locale.US, "[%02d:%02d.00]%s\n", i * 3 / 60, i * 3 % 60, text));
        }
        Lyrics.Result r = Lyrics.parse(lrc.toString(), "");
        java.util.Set<Integer> asked = java.util.Collections.synchronizedSet(new java.util.TreeSet<>());
        List<List<String>> shown = java.util.Collections.synchronizedList(new ArrayList<>());
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger(), failed = new java.util.concurrent.atomic.AtomicInteger();
        LyricsTranslate.testTransport = (url, key, json) -> {
            calls.incrementAndGet();
            if (failed.getAndIncrement() == 0) throw new java.io.IOException("one dropped connection");
            String user = new JSONObject(json).getJSONArray("messages").getJSONObject(1).getString("content");
            assertTrue("every part sees the whole song", user.contains("[0] ") && user.contains("[49] "));
            String ids = user.substring(user.indexOf("indices: ") + 9); ids = ids.substring(0, ids.indexOf('.'));
            JSONObject t = new JSONObject();
            for (String id : ids.split(", ")) { assertTrue("asked once: " + id, asked.add(Integer.parseInt(id))); t.put(id, "번역 " + id); }
            String content = new JSONObject().put("t", t).toString();
            return new LyricsTranslate.HttpReply(200, new JSONObject().put("choices", new org.json.JSONArray()
                    .put(new JSONObject().put("message", new JSONObject().put("content", content)))).toString());
        };
        try {
            List<String> out = LyricsTranslate.callInParts("deepseek-flash", "k", "s", "T", "A", "low", 100, r, "ko", shown::add).lines;
            assertEquals("each part but the last is handed on", 3, shown.size());
            int before = 0;
            for (List<String> s : shown) {
                assertEquals(50, s.size());
                int n = 0; for (int i = 0; i < 50; i++) if (s.get(i) != null) { n++; assertEquals(out.get(i), s.get(i)); }
                assertTrue("grows, not complete yet", n > before && n < 49); before = n;
            }
            assertEquals("45 distinct lines in 4 parts, one retried", 5, calls.get());
            assertEquals(45, asked.size());
            assertEquals("번역 0", out.get(0));
            assertNull("vocalization", out.get(5));
            assertEquals("번역 9", out.get(9));
            assertEquals("repeat copied", "번역 9", out.get(49));
        } finally { LyricsTranslate.testTransport = null; }
    }

    @Test public void maskedWordsAreFilledInFromAnotherTextAndKeepTheirTiming() {
        Lyrics.Result r = Lyrics.parseYrc("[1000,3000](1000,500,0)What (1500,500,0)the (2000,700,0)**** (2700,300,0)is (3000,1000,0)that\n"
                + "[5000,2000](5000,500,0)Bad (5500,700,0)b***h, (6200,800,0)walking\n[8000,2000](8000,500,0)Keep (8500,500,0)on (9000,1000,0)****in'\n"
                + "[11000,2000](11000,500,0)Lonely (11500,1500,0)*****");
        assertEquals(4, LyricsUncensor.count(r));
        assertEquals(1, LyricsUncensor.fill(r, java.util.Arrays.asList("What the hell is this\nWhat the fuck is that\nBad bitch, walking\nKeep on fuckin'")));
        assertEquals("What the fuck is that", r.lines.get(0).text);
        assertEquals("fuck", r.lines.get(0).words.get(2).text.trim());
        assertEquals(2000, r.lines.get(0).words.get(2).start);
        assertEquals("Bad bitch, walking", r.lines.get(1).text);
        assertEquals("Keep on fuckin'", r.lines.get(2).text);
        assertEquals("not guessed when nothing shows what it was", "Lonely *****", r.lines.get(3).text);
        assertTrue(LyricsTranslate.buildUserPrompt("T", "A", "ko", r).contains("censored swearing"));

        Lyrics.Result alone = Lyrics.parse("[00:01.00]Oh s**t, a** and F***ing\n[00:03.00]snake_case * star\n[00:05.00]d**n", "");
        assertEquals(1, LyricsUncensor.fill(alone, new ArrayList<>()));
        assertEquals("Oh shit, ass and Fucking", alone.lines.get(0).text);
        assertEquals("snake_case * star", alone.lines.get(1).text);
        assertEquals("d**n", alone.lines.get(2).text);
        assertFalse(LyricsTranslate.buildUserPrompt("T", "A", "ko", Lyrics.parse("[00:01.00]Clean", "")).contains("censored"));
    }

    @Test public void lineNumbersWithMissingQuotesAreStillRead() {
        Lyrics.Result r = Lyrics.parse("[00:01.00]One more night\n[00:04.00]Two more lies\n[00:07.00]Three more tries", "");
        List<String> want = java.util.Arrays.asList("하룻밤만 더", "거짓말 두 번", "세 번 더");
        assertEquals(want, LyricsTranslate.parseResponse("{\n \"0\": \"하룻밤만 더\",\n 1: \"거짓말 두 번\",\n 2: \"세 번 더\"\n}", r, "ko"));
        assertEquals(want, LyricsTranslate.parseResponse("{\n \"0\": \"하룻밤만 더\",\n 1\": \"거짓말 두 번\",\n \"2\": \"세 번 더\"\n}", r, "ko"));
    }

    @org.robolectric.annotation.Config(qualifiers = "ko")
    @Test public void groqFallsBackToQwenAndCachesPermanentlyInSqlite() throws Exception {
        android.content.Context ctx = org.robolectric.RuntimeEnvironment.getApplication();
        LyricsTranslateDb.resetForTests();
        LyricsTranslateDb.clearAll(ctx);
        LyricsTranslate.saveKey(ctx, "gsk_unit_test_key");

        Lyrics.Result r = Lyrics.parse(
                "[00:01.00]Hold my hand tonight\n"
                + "[00:04.00]We can chase the morning light\n"
                + "[00:07.00]Never looking back again\n"
                + "[00:10.00]Until the stars fade out", "");

        List<String> calledModels = new ArrayList<>();
        LyricsTranslate.testTransport = (url, apiKey, requestJson) -> {
            assertEquals("gsk_unit_test_key", apiKey);
            JSONObject req = new JSONObject(requestJson);
            String model = req.getString("model");
            calledModels.add(model);
            if (LyricsTranslate.MODEL_PRIMARY.equals(model)) {
                return new LyricsTranslate.HttpReply(429, "{\"error\":{\"message\":\"rate limit\"}}");
            }
            String content = "{\"lines\":["
                    + "{\"i\":0,\"t\":\"오늘 밤 내 손을 잡아줘\"},"
                    + "{\"i\":1,\"t\":\"아침 빛을 쫓아갈 수 있어\"},"
                    + "{\"i\":2,\"t\":\"다시는 뒤돌아보지 않고\"},"
                    + "{\"i\":3,\"t\":\"별빛이 사그라질 때까지\"}]}";
            String reply = new JSONObject().put("choices", new org.json.JSONArray()
                    .put(new JSONObject().put("message", new JSONObject().put("content", content)))).toString();
            return new LyricsTranslate.HttpReply(200, reply);
        };
        try {
            assertTrue("fallback succeeds", LyricsTranslate.translate(ctx, "track-A", "Dawn", "Echo", r, false));
            assertEquals(2, calledModels.size());
            assertEquals(LyricsTranslate.MODEL_PRIMARY, calledModels.get(0));
            assertEquals(LyricsTranslate.MODEL_FALLBACK, calledModels.get(1));
            assertEquals(LyricsTranslate.LABEL_FALLBACK, r.transEngine);
            assertEquals("오늘 밤 내 손을 잡아줘", r.lines.get(0).trans);
            assertEquals(1, LyricsTranslateDb.count(ctx));

            // Second call on a different trackId with identical lyrics hits SQLite cache with 0 API calls
            Lyrics.Result r2 = Lyrics.parse(
                    "[00:01.00]Hold my hand tonight\n"
                    + "[00:04.00]We can chase the morning light\n"
                    + "[00:07.00]Never looking back again\n"
                    + "[00:10.00]Until the stars fade out", "");
            assertTrue("cached hit", LyricsTranslate.translate(ctx, "track-B-album-edition", "Dawn", "Echo", r2, false));
            assertEquals("zero extra network calls", 2, calledModels.size());
            assertEquals("별빛이 사그라질 때까지", r2.lines.get(3).trans);

            // 401 fails fast without calling fallback
            calledModels.clear();
            LyricsTranslate.testTransport = (url, apiKey, req) -> {
                calledModels.add(new JSONObject(req).getString("model"));
                return new LyricsTranslate.HttpReply(401, "{\"error\":{\"message\":\"invalid api key\"}}");
            };
            assertFalse("401 fails fast", LyricsTranslate.translate(ctx, "track-C", "Dawn", "Echo", r2, true));
            assertEquals(1, calledModels.size());
            assertEquals(LyricsTranslate.Error.INVALID_KEY, LyricsTranslate.lastError());
        } finally {
            LyricsTranslate.testTransport = null;
            LyricsTranslate.removeKey(ctx);
            LyricsTranslateDb.clearAll(ctx);
            LyricsTranslateDb.resetForTests();
        }
    }

    // ---------------------------------------------------------------- music videos, times, swearing, search (v337)
    private static Widgets.Item listed(String id, String title, String artist, long ms, boolean video) {
        return YouTubeMusic.buildItem((id + "___________").substring(0, 11), title, artist, "", video ? "https://i.ytimg.com/vi/x/hq.jpg" : "https://lh3.googleusercontent.com/" + id, ms);
    }

    /** A music video gives way to its song, and only to that. */
    @Test public void songOfAMusicVideo() throws Exception {
        Player.Track mv = listed("mv", "Eminem - The Monster (Official Music Video)", "Eminem(에미넴) 및 Rihanna", 319_000, true).track;
        assertEquals("The Monster", SongVersion.title(mv));
        Widgets.Item clean = listed("clean", "The Monster (feat. Rihanna)", "Eminem", 251_000, false), song = listed("song", "The Monster (feat. Rihanna)", "Eminem", 250_000, false);
        song.explicit = true;
        List<Widgets.Item> found = java.util.Arrays.asList(listed("cover", "The Monster", "Somebody Else", 250_000, false), listed("live", "The Monster (Live)", "Eminem", 260_000, false),
                listed("other", "Lose Yourself", "Eminem", 320_000, false), clean, song);
        assertSame("the uncut one", song.track, SongVersion.pick(mv, found));
        assertNull("a teaser", SongVersion.pick(listed("t", "The Monster", "Eminem", 30_000, true).track, found));
        for (String name : new String[]{"The Monster (Live)", "The Monster Dance Practice", "The Monster @ Some Stage", "The Monster (Cover)"})
            assertNull(name, SongVersion.pick(listed("v", name, "Eminem", 260_000, true).track, found));
        assertNotNull("names in two scripts", SongVersion.pick(listed("y", "アイドル - Idol", "요아소비", 236_000, true).track, java.util.Arrays.asList(listed("i", "アイドル", "YOASOBI", 214_000, false))));

        String row = "{\"playlistPanelVideoRenderer\":{\"videoId\":\"%s\",\"title\":{\"runs\":[{\"text\":\"T\"}]},\"navigationEndpoint\":{\"watchEndpoint\":{\"watchEndpointMusicSupportedConfigs\":{\"watchEndpointMusicConfig\":{\"musicVideoType\":\"MUSIC_VIDEO_TYPE_%s\"}}}}}}";
        String v = String.format(row, "videovideo1", "OMV"), a = String.format(row, "audioaudio1", "ATV");
        String[] type = new String[1];
        assertEquals("ytm:audioaudio1", SongVersion.counterpart(new JSONObject("{\"x\":[{\"playlistPanelVideoWrapperRenderer\":{\"primaryRenderer\":" + v + ",\"counterpart\":[{\"counterpartRenderer\":" + a + "}]}}]}"), "videovideo1", type).id);
        assertNull(SongVersion.counterpart(new JSONObject("{\"x\":[" + v + "]}"), "videovideo1", type));
        assertEquals("MUSIC_VIDEO_TYPE_OMV", type[0]);
    }

    /** Lyrics timed to the song run ahead on its video, even when somebody listed them with the video's length. */
    @Test public void videosAreNotTimedLikeTheirSong() throws Exception {
        android.content.Context c = org.robolectric.RuntimeEnvironment.getApplication();
        Img.appContext = c;
        YouTubeMusic.testFixtures = k -> new ArrayList<>();
        String[] body = new String[1];
        Lyrics.testHttp = url -> url.startsWith("https://lrclib.net/api/search") ? body[0] : null;
        try {
            Lyrics.clearCache(c);
            int n = 0;
            for (Object[] x : new Object[][]{
                    {"[" + entry(250, 10) + "," + entry(251, 10) + "," + entry(319, 10) + "]", 319_000L, true, false},     // the song's times under the video's length
                    {"[" + entry(250, 10) + "," + entry(319, 45) + "]", 319_000L, true, true},                                // timed to the video itself
                    {"[" + entry(250, 10) + "]", 253_000L, true, false}, {"[" + entry(250, 10) + "]", 253_000L, false, true}}) {
                body[0] = (String) x[0];
                Player.Track t = listed("upload" + n++, "같은 노래", "가수", (Long) x[1], (Boolean) x[2]).track;
                Player.track = t;
                Lyrics.Result r = lyricsOf(t);
                assertEquals("case " + n, x[3], r.synced);
                assertEquals("이 노래의 1번째 줄이야", r.lines.get(0).text);
            }
        } finally { Lyrics.testHttp = null; YouTubeMusic.testFixtures = null; Player.track = null; Lyrics.clearCache(c); }
    }

    private static Lyrics.Result lines(long shift, long... jitter) {
        Lyrics.Result r = new Lyrics.Result();
        r.synced = true;
        String[] s = {"In the middle of the night", "I was calling out your name", "Every street was full of light", "Nothing here will be the same", "Hold me closer till the dawn", "Now the summer days are gone"};
        for (int i = 0; i < s.length; i++) r.lines.add(new Lyrics.Line(10_000L + i * 5_000L + shift + (jitter.length > i ? jitter[i] : 0), s[i]));
        return r;
    }

    @Test public void twoSourcesOutvoteAnEarlyOne() {
        Lyrics.Result y = lines(0);
        LyricSync.settle(y, lines(400, 0, 60, -40), lines(480));
        assertEquals(10_440L, y.lines.get(0).time, 45);
        assertEquals(35_440L, y.lines.get(5).time, 45);
        for (Lyrics.Result[] o : new Lyrics.Result[][]{{lines(400), lines(1_400)}, {lines(400), null}, {null, lines(400)}, {lines(100), lines(120)}, {lines(-400), lines(400)}}) {
            y = lines(0);
            LyricSync.settle(y, o[0], o[1]);
            assertEquals("no majority", 10_000L, y.lines.get(0).time);
        }
        // where the singing stops is taken over
        Lyrics.Result marked = lines(0);
        marked.lines.add(2, new Lyrics.Line(17_200L, ""));
        y = lines(0);
        LyricSync.settle(y, marked, null);
        assertEquals(17_200L, Lyrics.finalizeEndTimes(y, 60_000).lines.get(1).endTime);
    }

    @Test public void aCopiedFileIsOneVote() {
        java.util.function.LongFunction<Lyrics.Result> song = at -> {
            Lyrics.Result r = new Lyrics.Result();
            r.synced = true;
            for (int i = 0; i < 12; i++) r.lines.add(new Lyrics.Line(10_000L + 5_000L * i + at + (at == 0 ? 0 : (i * 37 % 11) * 12 - 60), "이건 " + (char) ('가' + i * 600) + "번째 줄이야"));
            return r;
        };
        Lyrics.Result a = song.apply(700), b = song.apply(702), other = new Lyrics.Result();
        other.synced = true;
        for (int i = 0; i < a.lines.size(); i++) other.lines.add(new Lyrics.Line(a.lines.get(i).time + (i * 53 % 7) * 30 - 90, a.lines.get(i).text));
        assertTrue(LyricSync.copied(a, b));
        assertFalse(LyricSync.copied(a, other));
        Lyrics.Result y = song.apply(0);
        LyricSync.settle(y, null, a, b);
        assertEquals("the same file twice", 10_000L, y.lines.get(0).time);
        LyricSync.settle(y, null, a, other);
        assertEquals("two of their own", 10_700L, y.lines.get(0).time, 60);
        assertEquals(545, LyricSync.vote(java.util.Arrays.asList(530L, -240L, 560L)));
        assertEquals("one is with YouTube Music", 0, LyricSync.vote(java.util.Arrays.asList(740L, 0L, 692L)));
        assertEquals("the nearer of the two", 390, LyricSync.vote(java.util.Arrays.asList(390L, 655L)));
        assertEquals(-390, LyricSync.vote(java.util.Arrays.asList(-390L, -655L)));
        assertEquals(0, LyricSync.vote(java.util.Arrays.asList(700L)));
    }

    /** Come and Get Your Love: YouTube Music has the times of a pressing that runs 1 % slower. */
    @Test public void slowerPressingIsPulledBack() {
        java.util.function.BiFunction<Double, Long, Lyrics.Result> song = (speed, off) -> {
            Lyrics.Result r = new Lyrics.Result();
            r.synced = true;
            r.off = off;
            for (int i = 0; i < 30; i++) r.lines.add(new Lyrics.Line(Math.round((10_000L + 6_500L * i) * speed) + (off == 0 ? i * 37 % 90 : i * 53 % 110), "line " + (char) ('a' + i % 26) + (i * 7919) + " of the song"));
            return r;
        };
        Lyrics.Result y = song.apply(1.011, -1L);
        long last = y.lines.get(29).time;
        LyricSync.settle(y, song.apply(1.0, 0L), song.apply(1.011, 2_250L), song.apply(1.0, 65L));
        assertEquals(10_000L, y.lines.get(0).time, 200);
        assertEquals(198_500L, y.lines.get(29).time, 200);
        for (Lyrics.Result third : new Lyrics.Result[]{null, song.apply(1.011, 65L)}) {
            y = song.apply(1.011, -1L);
            LyricSync.settle(y, song.apply(1.0, 0L), third);
            assertEquals("one source is not enough", last, y.lines.get(29).time);
        }
    }

    /** A line held for a quarter of a minute keeps its word timing. */
    @Test public void longHeldLineKeepsItsWords() {
        Lyrics.Result a = Lyrics.parse("[00:10.00]바람 불어와\n[00:30.00]지나간 세월에\n[00:36.00]두 눈을 감아본다\n[00:42.00]나를 스치는", "");
        Lyrics.Result w = KugouLyrics.parse("[10000,16000]<0,800,0>바람 <800,15200,0>불어와\n[30000,5000]<0,2000,0>지나간 <2000,3000,0>세월에\n[36000,5000]<0,400,0>두 <400,1100,0>눈을 <1500,3500,0>감아본다\n[42000,4000]<0,2000,0>나를 <2000,2000,0>스치는", "");
        Lyrics.Result g = LyricSync.graft(a, w);
        assertNotNull(g.lines.get(0).words);
        assertEquals(26_000L, g.lines.get(0).endTime, 50);
    }

    @Test public void kugouWordTiming() throws Exception {
        String krc = "[ti:사계]\r\n[offset:0]\r\n[0,900]<0,900,0>태연 - 사계\r\n[1000,2000]<0,400,0>사계절이 <400,1600,0>와\r\n[3500,1000]<0,300,0>그<300,700,0>리고 \r\n[5000,3000]<0,3000,0>또\r\n";
        byte[] key = {64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45, (byte) 206, (byte) 210, 110, 105};
        java.io.ByteArrayOutputStream z = new java.io.ByteArrayOutputStream();
        try (java.util.zip.DeflaterOutputStream d = new java.util.zip.DeflaterOutputStream(z)) { d.write(krc.getBytes("UTF-8")); }
        byte[] in = z.toByteArray(), file = new byte[in.length + 4];
        System.arraycopy("krc1".getBytes("UTF-8"), 0, file, 0, 4);
        for (int i = 0; i < in.length; i++) file[i + 4] = (byte) (in[i] ^ key[i % 16]);
        assertEquals(krc, KugouLyrics.open(file));
        assertNull(KugouLyrics.open("<html>".getBytes("UTF-8")));
        Lyrics.Result r = KugouLyrics.parse(krc, "사계");
        Lyrics.Line held = r.lines.get(r.lines.size() - 3);
        assertEquals("사계절이 와", held.text);
        assertEquals(1_400L, held.words.get(1).start);
        assertEquals(1_600L, held.words.get(1).duration);
        assertEquals("그리고", r.lines.get(r.lines.size() - 2).text);
        assertNull("a live recording is not the song", KugouLyrics.parse(krc.replace("사계]", "사계 (Live)]"), "사계"));
        assertNull("nor is its backing track", KugouLyrics.parse(krc.replace("사계]", "사계 (伴奏)]"), "사계"));

        List<String> s = KugouLyrics.spellings(java.util.Arrays.asList("Don Toliver"), "Lose My Mind", "Lose My Mind [From F1® The Movie] (feat. Doja Cat)");
        assertTrue(s.toString(), s.contains("Don Toliver、Doja Cat - Lose My Mind"));
        s = KugouLyrics.spellings(java.util.Arrays.asList("JANNABI"), "사계 Four Seasons", "사계 Four Seasons");
        assertTrue(s.toString(), s.contains("Jannabi - 사계") && s.contains("JANNABI - 사계 (Four Seasons)") && s.size() <= 16);
    }

    private static final String KOREAN_SAMPLE = "새로운 예시 문장입니다\n교실에서 공책을 찾아 주세요\n마지막 확인 문장입니다";
    private static Lyrics.Result timedKorean() {
        Lyrics.Result r = Lyrics.parseYrc("[1000,2000](1000,2000,0)새로운예시문장입니다\n"
                + "[4000,3000](4000,800,0)교실에서(4800,800,0)공책을(5600,600,0)읽어(6200,800,0)주세요\n"
                + "[8000,2000](8000,2000,0)마지막확인문장입니다");
        r.source = "Kugou · NetEase";
        return r;
    }

    @Test public void ytmWithoutCuesStillProvidesPlainLyrics() throws Exception {
        JSONArray lines = new JSONArray().put(new JSONObject().put("lyricLine", "첫 번째 문장"))
                .put(new JSONObject().put("lyricLine", "두 번째 문장").put("cueRange", new JSONObject()));
        JSONObject root = new JSONObject().put("timedLyricsModel", new JSONObject().put("timedLyricsData", lines));
        Lyrics.Result r = Lyrics.parseYtmTimedLyrics(root);
        assertNotNull(r);
        assertFalse(r.synced);
        assertEquals("두 번째 문장", r.lines.get(1).text);
        assertNull(Lyrics.parseYtmTimedLyrics(new JSONObject().put("timedLyricsModel", new JSONObject())));
    }

    private static Lyrics.Result koreanLookup(String source, java.util.function.Function<String,String> http) throws Exception {
        android.content.Context c = org.robolectric.RuntimeEnvironment.getApplication();
        android.content.SharedPreferences prefs = MainActivity.prefs(c);
        for (String id : Lyrics.PROVIDER_IDS) prefs.edit().putBoolean(Lyrics.providerPrefKey(id), source.equals(id)).commit();
        Player.Track t = new Player.Track();
        t.id = "lookup-ko"; t.name = "예시 제목"; t.artist = "예시가수 (Example)"; t.duration = 180000;
        Lyrics.testHttp = http;
        try {
            java.lang.reflect.Method lookup = Lyrics.class.getDeclaredMethod("lookup", android.content.Context.class,
                    Player.Track.class, boolean.class, String.class);
            lookup.setAccessible(true);
            return (Lyrics.Result) lookup.invoke(null, c, t, false, null);
        } finally {
            Lyrics.testHttp = null;
            for (String id : Lyrics.PROVIDER_IDS) prefs.edit().remove(Lyrics.providerPrefKey(id)).commit();
        }
    }

    @Test public void compactTitleSearchRequiresTheArtistAndRejectsOtherVersions() throws Exception {
        String url = "https://lrclib.net/api/search?track_name=" + Spotify.enc("예시제목");
        JSONObject match = new JSONObject().put("artistName", "예시가수").put("trackName", "예시제목")
                .put("duration", 180).put("syncedLyrics", "[00:03.00]정확한 첫 번째 문장\n[00:07.00]다음 문장");
        JSONArray candidates = new JSONArray()
                .put(new JSONObject(match.toString()).put("artistName", "다른가수"))
                .put(new JSONObject(match.toString()).put("trackName", "예시제목 (Live)"));
        assertNull(koreanLookup(Lyrics.SRC_LRCLIB, q -> q.equals(url) ? candidates.toString() : null));
        candidates.put(match);
        Lyrics.Result result = koreanLookup(Lyrics.SRC_LRCLIB, q -> q.equals(url) ? candidates.toString() : null);
        assertEquals("LRCLIB", result.source);
        assertTrue(result.synced);
        assertEquals(3000L, result.lines.get(0).time);
    }

    @Test public void otherDurationProvidesTextOnlyWhenNoTimingWasFound() throws Exception {
        String body = new JSONArray().put(new JSONObject().put("artistName", "예시가수").put("trackName", "예시제목")
                .put("duration", 208).put("syncedLyrics", "[00:12.00]다른 음원의 첫 번째 문장\n[00:15.00]두 번째 문장입니다")).toString();
        Lyrics.Result r = koreanLookup(Lyrics.SRC_LRCLIB, q -> q.contains("/api/search?") ? body : null);
        assertEquals("LRCLIB", r.source);
        assertFalse(r.synced);
        assertEquals(-1L, r.lines.get(0).time);
        assertEquals("다른 음원의 첫 번째 문장", r.lines.get(0).text);
    }

    @Test public void bugsAloneCanReturnLyricsWithoutWordOrLineTiming() throws Exception {
        Lyrics.Result r = koreanLookup(Lyrics.SRC_BUGS, q -> {
            if (q.contains("/search/track?")) return "<tr trackid='123'><p class='title'>예시제목</p>"
                    + "<p class='artist'><a>예시가수</a></p></tr>";
            if (q.endsWith("/track/123")) return "<div class='lyricsContainer'><xmp>" + KOREAN_SAMPLE + "</xmp></div>";
            return null;
        });
        assertNotNull(r);
        assertEquals("Bugs", r.source);
        assertFalse(r.synced);
        assertEquals(3, r.lines.size());
    }

    @Test public void retryClearsOnlyTheCurrentMiss() throws Exception {
        android.content.Context c = org.robolectric.RuntimeEnvironment.getApplication();
        android.content.Context old = Img.appContext;
        Img.appContext = c;
        Lyrics.clearCache(c);
        for (String id : Lyrics.PROVIDER_IDS) MainActivity.prefs(c).edit()
                .putBoolean(Lyrics.providerPrefKey(id), Lyrics.SRC_LRCLIB.equals(id)).commit();
        Player.Track t = new Player.Track();
        t.id = "retry-1"; t.name = "같은 노래"; t.artist = "가수"; t.duration = 200000;
        String body = "[" + entry(200, 12) + "]";
        try {
            Lyrics.testHttp = q -> null;
            assertNull(lyricsOf(t));
            t.id = "retry-2";
            assertNull(lyricsOf(t));
            Lyrics.testHttp = q -> q.contains("/api/search?") ? body : null;
            Lyrics.retryMissing("retry-1");
            assertNull(lyricsOf(t));
            t.id = "retry-1";
            assertEquals(12000L, lyricsOf(t).lines.get(0).time);
        } finally {
            Lyrics.testHttp = null;
            for (String id : Lyrics.PROVIDER_IDS) MainActivity.prefs(c).edit().remove(Lyrics.providerPrefKey(id)).commit();
            Lyrics.clearCache(c);
            Img.appContext = old;
        }
    }

    @Test public void koreanPlainSourceWinsWithoutChangingWordClocks() {
        Lyrics.Result r = timedKorean();
        r.lines.get(1).trans = "translation";
        Lyrics.Result plain = Lyrics.parse("", KOREAN_SAMPLE.replace("공책을 ", "공책을\n"));
        plain.source = "YouTube Music";
        Lyrics.testHttp = url -> { fail("exact plain lyrics already available"); return null; };
        try { Lyrics.koreanSource(null, new Player.Track(), r, plain, null, new ArrayList<>()); }
        finally { Lyrics.testHttp = null; }
        assertEquals("YouTube Music · Kugou · NetEase", r.source);
        assertEquals("netease", Lyrics.sourceKey(r.source));
        Lyrics.Line l = r.lines.get(1);
        assertEquals("교실에서 공책을 찾아 주세요", l.text);
        assertEquals("translation", l.trans);
        assertEquals(4000L, l.time);
        assertEquals(7000L, l.endTime);
        assertTrue(l.explicitEnd);
        assertEquals(4, l.words.size());
        assertEquals("찾아", l.words.get(2).text.trim());
        assertEquals(5600L, l.words.get(2).start);
        assertEquals(600L, l.words.get(2).duration);
        assertEquals(l.text.indexOf("찾아"), LyricSync.charsSung(l, 8000, 5600), .001f);
    }

    @Test public void koreanTimingDonorCanSupplySpacesButNotReplaceWords() {
        Lyrics.Result r = timedKorean();
        Lyrics.checkKoreanLines(r, Lyrics.parse("", KOREAN_SAMPLE), null);
        assertEquals("새로운 예시 문장입니다", r.lines.get(0).text);
        assertEquals("교실에서공책을읽어주세요", r.lines.get(1).text);
        Lyrics.Result unrelated = Lyrics.parse("", "서로 다른 노래입니다\n제가 만든 테스트 자료입니다\n나머지 글자도 전부 다릅니다");
        assertFalse(KoreanLyrics.apply(r, unrelated, true));
        assertEquals("교실에서공책을읽어주세요", r.lines.get(1).text);
    }

    @Test public void koreanCatalogueChecksArtistAndVersionBeforeTakingText() {
        Player.Track t = new Player.Track();
        t.artist = "가수예시"; t.name = "예시 제목";
        String row = "<tr trackid='10'><th><p class='title'><a>예시 <b>제목</b></a></p></th>"
                + "<td><p class='artist'><a>가수예시</a></p></td></tr>";
        String page = row.replace("가수예시", "다른가수").replace("10", "11")
                + row.replace("제목", "제목 (Live)").replace("10", "12") + row;
        List<String> urls = new ArrayList<>();
        Lyrics.testHttp = url -> {
            urls.add(url);
            if (url.startsWith("https://music.bugs.co.kr/search/track?q=")) return page;
            if (url.equals("https://music.bugs.co.kr/track/10")) return "<div class=\"lyricsContainer\">\n<xmp>" + KOREAN_SAMPLE + "</xmp></div>";
            return null;
        };
        try {
            Lyrics.Result r = timedKorean();
            Lyrics.koreanSource(null, t, r, null, null, new ArrayList<>());
            assertEquals(2, urls.size());
            assertEquals("Bugs · Kugou · NetEase", r.source);
            assertEquals("교실에서 공책을 찾아 주세요", r.lines.get(1).text);
            urls.clear();
            Lyrics.koreanSource(null, t, Lyrics.parse(LRC, ""), null, null, new ArrayList<>());
            assertTrue(urls.isEmpty());
        } finally { Lyrics.testHttp = null; }
    }

    @Test public void koreanAlternateDurationGivesOnlyTextAndDisabledSourceIsNotCalled() throws Exception {
        android.content.Context c = org.robolectric.RuntimeEnvironment.getApplication();
        String pref = Lyrics.providerPrefKey(Lyrics.SRC_BUGS);
        MainActivity.prefs(c).edit().putBoolean(pref, false).commit();
        Player.Track t = new Player.Track(); t.artist = "테스트"; t.name = "제목"; t.duration = 180000;
        String body = new JSONArray().put(new JSONObject().put("duration", 999).put("trackName", t.name)
                .put("artistName", t.artist).put("plainLyrics", KOREAN_SAMPLE)).toString();
        String search = new JSONObject().put("result", new JSONObject().put("songs",
                new JSONArray().put(new JSONObject().put("name", t.name).put("id", 102).put("duration", t.duration)))).toString();
        String lyrics = new JSONObject().put("yrc", new JSONObject().put("lyric",
                "[1000,2000](1000,2000,0)새로운예시문장입니다\n[4000,3000](4000,3000,0)교실에서공책을읽어주세요\n[8000,2000](8000,2000,0)마지막확인문장입니다")).toString();
        Lyrics.testHttp = url -> {
            if (url.contains("bugs.co.kr")) fail("disabled provider");
            if (url.startsWith("https://lrclib.net/api/search")) return body;
            if (url.contains("music.163.com/api/search")) return search;
            if (url.contains("music.163.com/api/song/lyric")) return lyrics;
            return null;
        };
        try {
            java.lang.reflect.Method lookup = Lyrics.class.getDeclaredMethod("lookup", android.content.Context.class,
                    Player.Track.class, boolean.class, String.class);
            lookup.setAccessible(true);
            Lyrics.Result r = (Lyrics.Result) lookup.invoke(null, c, t, false, null);
            assertEquals("LRCLIB · NetEase", r.source);
            assertEquals(4000, r.lines.get(1).time);
            assertEquals("교실에서 공책을 찾아 주세요", r.lines.get(1).text);
        } finally {
            Lyrics.testHttp = null;
            MainActivity.prefs(c).edit().remove(pref).commit();
        }
    }

    @Test public void koreanTextCacheRefreshesOnceEvenWithRecentWordClocks() throws Exception {
        android.content.Context old = Img.appContext;
        Img.appContext = org.robolectric.RuntimeEnvironment.getApplication();
        String id = "ko-source-v342";
        try {
            java.lang.reflect.Method write = Lyrics.class.getDeclaredMethod("writeDisk", String.class, Lyrics.Result.class);
            java.lang.reflect.Method read = Lyrics.class.getDeclaredMethod("readDisk", String.class);
            java.lang.reflect.Method file = Lyrics.class.getDeclaredMethod("file", String.class);
            write.setAccessible(true); read.setAccessible(true); file.setAccessible(true);
            Lyrics.Result r = timedKorean();
            write.invoke(null, id, r);
            java.nio.file.Path path = ((java.io.File) file.invoke(null, id)).toPath();
            JSONObject o = new JSONObject(new String(java.nio.file.Files.readAllBytes(path), "UTF-8"));
            assertTrue(o.getInt("rev") > 0);
            o.remove("rev");
            java.nio.file.Files.write(path, o.toString().getBytes("UTF-8"));
            assertTrue(((Lyrics.Result) read.invoke(null, id)).refreshGraft);
            write.invoke(null, id, r);
            assertFalse(((Lyrics.Result) read.invoke(null, id)).refreshGraft);
        } finally { Img.appContext = old; }
    }

    @Test public void koreanTypoNeedsTwoMatchingSources() {
        String sample = "[00:01.00]첫번째예시입니다\n[00:05.00]가나다라마바\n[00:09.00]두번째예시입니다\n[00:12.00]끝나는예시입니다";
        Lyrics.Result base = Lyrics.parse(sample.replace("라마", "러마"), "");
        Lyrics.checkKoreanLines(base, Lyrics.parse(sample, ""), Lyrics.parse(sample.replace("라마", "루마"), ""));
        assertEquals("가나다러마바", base.lines.get(1).text);
        Lyrics.checkKoreanLines(base, Lyrics.parse(sample, ""), Lyrics.parse(sample, ""));
        assertEquals("가나다라마바", base.lines.get(1).text);
        assertEquals(5000, base.lines.get(1).time);
    }

    @Test public void cachedLineRetainsEstimatedTiming() throws Exception {
        android.content.Context old = Img.appContext;
        Img.appContext = org.robolectric.RuntimeEnvironment.getApplication();
        String id = "estimated-end-test";
        try {
            Lyrics.Result r = Lyrics.finalizeEndTimes(Lyrics.parse("[00:01.00]가나다라\n[00:04.50]test", ""), 12000);
            java.lang.reflect.Method write = Lyrics.class.getDeclaredMethod("writeDisk", String.class, Lyrics.Result.class);
            java.lang.reflect.Method read = Lyrics.class.getDeclaredMethod("readDisk", String.class);
            write.setAccessible(true);
            read.setAccessible(true);
            write.invoke(null, id, r);
            Lyrics.Result loaded = (Lyrics.Result) read.invoke(null, id);
            assertFalse(loaded.lines.get(0).explicitEnd);
            assertEquals(LyricSync.charsSung(r.lines.get(0), 4500, 4100), LyricSync.charsSung(loaded.lines.get(0), 4500, 4100), 0.001f);
        } finally {
            Img.appContext = old;
        }
    }

    @Test public void onlyOlderEntriesNeedToBeFetchedAgain() throws Exception {
        android.content.Context old = Img.appContext;
        Img.appContext = org.robolectric.RuntimeEnvironment.getApplication();
        String id = "v341-merged-cache";
        try {
            java.lang.reflect.Method write = Lyrics.class.getDeclaredMethod("writeDisk", String.class, Lyrics.Result.class);
            java.lang.reflect.Method read = Lyrics.class.getDeclaredMethod("readDisk", String.class);
            write.setAccessible(true);
            read.setAccessible(true);
            Lyrics.Result r = Lyrics.parse(LRC, "");
            r.source = "Kugou · NetEase";
            r.refreshGraft = true;
            write.invoke(null, id, r);
            assertTrue(((Lyrics.Result) read.invoke(null, id)).refreshGraft);
            r.refreshGraft = false;
            write.invoke(null, id, r);
            assertFalse(((Lyrics.Result) read.invoke(null, id)).refreshGraft);
            // v345: lines from one source alone may be cut short or in Latin letters, and are looked up again as well
            r.refreshGraft = true;
            r.source = "NetEase";
            write.invoke(null, id, r);
            assertTrue(((Lyrics.Result) read.invoke(null, id)).refreshGraft);
        } finally {
            Img.appContext = old;
        }
    }

    @Test public void anIsolatedTimingDisagreementCannotMoveTheOnsetHalfASecond() {
        Lyrics.Result anchor = Lyrics.parse(LRC.replace("[00:20.00]", "[00:20.60]"), "");
        Lyrics.Result combined = LyricSync.graft(anchor, Lyrics.parseYrc(yrc(0, 0)));
        assertEquals(20600, combined.lines.get(2).time, 150);
    }

    @Test public void partPrefixesAreNotTimedAsLyrics() {
        Lyrics.Result r = Lyrics.stripCredits(Lyrics.parseYrc(
                "[1000,2100](1000,300,0)JISOO：(1300,800,0)첫 (2100,1000,0)표시\n"
                + "[4000,900](4000,900,0)[Verse 2: ROSÉ] 다음\n"
                + "[5000,900](5000,900,0)(Yeah) keep this\n"
                + "[6000,900](6000,900,0)【제니】\n"
                + "[7000,900](7000,900,0)그가 말했다: 안녕"), "Test", "BLACKPINK");
        assertEquals(4, r.lines.size());
        assertEquals("첫 표시", r.lines.get(0).text);
        assertEquals(1300, r.lines.get(0).time);
        assertEquals(2100, r.lines.get(0).words.get(1).start);
        assertEquals("다음", r.lines.get(1).words.get(0).text);
        assertEquals("(Yeah) keep this", r.lines.get(2).text);
        assertEquals("그가 말했다: 안녕", r.lines.get(3).text);
        Lyrics.Result label = Lyrics.stripCredits(Lyrics.parse("[00:10.00]LISA - test", ""), "Song", "블랙핑크");
        assertEquals("test", label.lines.get(0).text);
    }

    @Test public void fragmentedMasksPreserveTheNextWord() {
        Lyrics.Result r = Lyrics.parseYrc("[1000,2000](1000,100,0)test (1100,200,0)**(1300,300,0)** (1600,400,0)again (2000,1000,0)shxt");
        assertEquals(0, LyricsUncensor.fill(r, java.util.Arrays.asList("test fuck again shit")));
        assertEquals("test fuck again shit", r.lines.get(0).text);
        List<Lyrics.Word> w = r.lines.get(0).words;
        assertEquals(1100, w.get(1).start);
        assertEquals(500, w.get(1).duration);
        assertEquals(1600, w.get(2).start);
        assertEquals("shit", w.get(3).text);
        assertEquals(0, LyricsUncensor.count("TXT XXX X-ray"));
    }

    @Test public void matchesArtistAliasesForNamesakeRecordings() throws Exception {
        JSONObject singer = new JSONObject().put("name", "Other").put("alias", new JSONArray().put("신승훈"));
        JSONObject item = new JSONObject().put("artists", new JSONArray().put(singer));
        assertEquals(1, Lyrics.artistMatch(item, "신승훈"));
        assertEquals(-1, Lyrics.artistMatch(item, "다른가수"));
        assertEquals(0, Lyrics.artistMatch(new JSONObject(), "신승훈"));
    }

    @Test public void aFewMillisecondsCannotTurnAHeldNoteIntoAPause() {
        long last = -1;
        for (int gap = 2900; gap < 6200; gap += 10) {
            Lyrics.Result r = new Lyrics.Result();
            r.synced = true;
            for (int i = 0; i < 13; i++) r.lines.add(new Lyrics.Line(i * 1000L + (i > 6 ? gap - 1000 : 0), "가나다라"));
            Lyrics.finalizeEndTimes(r, 30000);
            long duration = r.lines.get(6).endTime - 6000;
            if (last >= 0) assertTrue(Math.abs(duration - last) <= 10);
            assertTrue(duration <= gap && duration >= 2000);
            last = duration;
        }
        assertEquals(2000, last);
    }

    @Test public void lineOnlyFillKeepsItsPaceUntilTheLastSyllable() {
        for (long duration : new long[]{700, 1200, 2400, 4000}) {
            Lyrics.Line l = new Lyrics.Line(1000, "가나다라마바");
            l.endTime = l.time + duration;
            float before = 0;
            for (long t = l.time; t <= l.endTime; t += 5) {
                float reference = LyricSync.charsSung(l, -1, t);
                float shown = LyricSync.charsSung(l, l.endTime, t);
                if (reference < 5f || t <= l.time + duration * 3 / 4)
                    assertEquals("unchanged through the middle", reference, shown, 0.0001f);
                assertTrue(shown >= before && shown <= 6f);
                before = shown;
            }
            assertTrue(LyricSync.charsSung(l, l.endTime, l.endTime - 81) < 6f);
            assertEquals(6f, LyricSync.charsSung(l, l.endTime, l.endTime - 5), 0f);
            assertEquals(l.time + duration, l.endTime);
        }
    }

    @Test public void middleWordsAndRestsStayOnTheirTimestamps() {
        Lyrics.Line l = Lyrics.parseYrc("[1000,4000](1000,600,0)aa (2000,1600,0)bb (4000,1000,0)cc").lines.get(0);
        for (int t = 1000; t <= 4520; t += 10)
            assertEquals(LyricSync.charsSung(l, -1, t), LyricSync.charsSung(l, 5000, t), 0f);
        assertEquals(4f, LyricSync.charsSung(l, 5000, 2800), 0f);
        assertEquals(5f, LyricSync.charsSung(l, 5000, 3900), 0f);
        assertEquals(8f, LyricSync.charsSung(l, 5000, 4920), 0f);
        assertTrue("natural pause needs no lead", LyricSync.charsSung(l, 5400, 4920) < 8f);
        assertEquals(1000, l.words.get(2).duration);
    }

    @Test public void shortRowsDoNotStealThePreviousEnding() {
        Lyrics.Result r = Lyrics.finalizeEndTimes(Lyrics.parse("[00:01.00]가나다라\n[00:01.70]마바사아\n[00:02.40]다음", ""), 9000);
        assertEquals(-1, LyricSync.activeLine(r.lines, 919, LyricSync.previewLine(r.lines, 919)));
        assertEquals(0, LyricSync.activeLine(r.lines, 920, LyricSync.previewLine(r.lines, 920)));
        assertEquals(1, LyricSync.previewLine(r.lines, 1620));
        assertEquals(0, LyricSync.activeLine(r.lines, 1620, LyricSync.previewLine(r.lines, 1620)));
        assertEquals(0, LyricSync.activeLine(r.lines, 1675, LyricSync.previewLine(r.lines, 1675)));
        assertEquals(1, LyricSync.activeLine(r.lines, 1700, LyricSync.previewLine(r.lines, 1700)));
        assertEquals(0f, LyricSync.charsSung(r.lines.get(1), 2400, 1699), 0f);
        assertEquals(2, LyricSync.activeLine(r.lines, 2400, LyricSync.previewLine(r.lines, 2400)));
        assertEquals(0, LyricSync.activeLine(r.lines, 1300, LyricSync.previewLine(r.lines, 1300)));
    }

    @Test public void incompatibleWordTrackNeverSpeedsUpTheWholeLine() {
        Lyrics.Result a = Lyrics.parse("[00:01.00]one two three\n[00:04.00]four five\n[00:07.00]six seven", "");
        Lyrics.Result w = Lyrics.parseYrc("[1000,4000](1000,1000,0)one (2000,1960,0)two (3960,1040,0)three\n"
                + "[4000,1500](4000,1500,0)four five\n[7000,1200](7000,1200,0)six seven");
        Lyrics.Result combined = LyricSync.graft(a, w);
        assertSame(a.lines.get(0), combined.lines.get(0));
        assertNotNull(combined.lines.get(1).words);
    }

    @Test public void anOverlappingLastNoteDoesNotCompressEarlierWords() {
        Lyrics.Result a = Lyrics.parse("[00:01.00]one two three\n[00:04.00]four five\n[00:07.00]six seven", "");
        Lyrics.Result w = Lyrics.parseYrc("[1000,4000](1000,1000,0)one (2000,1000,0)two (3000,2000,0)three\n"
                + "[4000,1500](4000,1500,0)four five\n[7000,1200](7000,1200,0)six seven");
        Lyrics.Line l = LyricSync.graft(a, w).lines.get(0);
        assertEquals(2000, l.words.get(1).start);
        assertEquals(3000, l.words.get(2).start);
        assertEquals(4000, l.endTime);
    }

    @Test public void repeatedPhrasesOnlyShareTimingAtTheSamePace() {
        Lyrics.Result r = Lyrics.parse("[00:01.00]first test\n[00:04.00]more\n[00:08.00]first test\n"
                + "[00:11.00]more\n[00:15.00]first test\n[00:20.00]more", "");
        r.lines.set(0, Lyrics.parseYrc("[1000,2000](1000,300,0)first (1300,1700,0)test").lines.get(0));
        Lyrics.finalizeEndTimes(r, 23000);
        assertEquals(8300, r.lines.get(2).words.get(1).start);
        assertNull(r.lines.get(4).words);
    }

    @Test public void aSpaceDoesNotDelayTheNextSyllable() {
        Lyrics.Line l = Lyrics.parseYrc("[1000,2000](1000,500,0)go (1500,1500,0)A").lines.get(0);
        assertEquals(3.5f, LyricSync.charsSung(l, 4000, 2250), 0.01f);
    }

    @Test public void cutOffAndKoreanSwearingIsFilledIn() {
        Lyrics.Result r = Lyrics.parse("[00:01.00]They gon' tell the story, sh- was different with me\n[00:03.00]Su- su- sugar, b- baby\n[00:05.00]아 씨X 몰라 존X 좋아\n[00:07.00]TXT의 노래 X세대", "");
        assertEquals(4, LyricsUncensor.count(r));
        LyricsUncensor.fill(r, java.util.Arrays.asList("They gon' tell the story, shit was different with me\nSu- su- sugar, b- baby"));
        assertEquals("They gon' tell the story, shit was different with me", r.lines.get(0).text);
        assertEquals("a stutter stays", "Su- su- sugar, b- baby", r.lines.get(1).text);
        assertEquals("아 씨발 몰라 존나 좋아", r.lines.get(2).text);
        assertEquals("TXT의 노래 X세대", r.lines.get(3).text);
    }

    @Test public void searchPrefersTheUncutAndTheKnownOne() {
        SearchRank.Engine e = new SearchRank.Engine();
        Widgets.Item cut = listed("cut", "Without Me", "Eminem", 290_000, false), whole = listed("whole", "Without Me", "Eminem", 291_000, false);
        whole.explicit = true;
        cut.plays = whole.plays = 1_000_000;
        List<Widgets.Item> l = new ArrayList<>(java.util.Arrays.asList(cut, whole));
        e.songs.put(cut.id, 0);
        SearchRank.rank("without me", l, e, null);
        assertEquals(1, l.size());
        assertSame(whole, l.get(0));

        Widgets.Item small = listed("small", "FANFARE!", "스텔라이브", 160_000, false), known = listed("known", "Fanfare", "TWICE", 221_000, false);
        small.plays = 800_000;
        known.plays = 110_000_000;
        e = new SearchRank.Engine();
        e.songs.put(small.id, 0);
        e.general.put(small.id, 0);
        e.top = small;
        l = new ArrayList<>(java.util.Arrays.asList(small, known));
        SearchRank.rank("fanfare", l, e, null);
        assertSame("nobody asks for it by that name", small, l.get(0));
        e.suggested.put(known.id, 4);
        SearchRank.rank("fanfare", l, e, null);
        assertSame(known, l.get(0));
        SearchRank.rank("fanfare", l, e, t -> t == small.track ? 1 : 0);
        assertSame("the listener's own song", small, l.get(0));
    }

    private static Lyrics.Result moved(Lyrics.Result r, long ms) {
        Lyrics.Result out = new Lyrics.Result();
        out.synced = true;
        // (a little unevenly, or it would pass for a copy of the same file)
        for (int i = 0; i < r.lines.size(); i++) out.lines.add(new Lyrics.Line(r.lines.get(i).time + ms + (i * ms / 140 % 5 - 2) * 40, r.lines.get(i).text));
        return out;
    }

    private static Lyrics.Result lookup(Player.Track t) throws Exception {
        java.lang.reflect.Method m = Lyrics.class.getDeclaredMethod("lookup", android.content.Context.class, Player.Track.class, boolean.class, String.class);
        m.setAccessible(true);
        return (Lyrics.Result) m.invoke(null, org.robolectric.RuntimeEnvironment.getApplication(), t, false, null);
    }

    private static String lrc(String text, int lines, int step) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < lines; i++) { int at = 10 + i * step; s.append(String.format("[%02d:%02d.00]%s %s\n", at / 60, at % 60, text, (char) (text.charAt(0) > 0x3000 ? '가' + i * 28 : 'a' + i))); }
        return s.toString();
    }

    private static JSONObject lrclibEntry(String title, String artist, double seconds, String synced) throws Exception {
        return new JSONObject().put("trackName", title).put("artistName", artist).put("duration", seconds).put("syncedLyrics", synced).put("plainLyrics", "");
    }

    /** LRCLIB's quick answer was taken as it came, though the song was spelled in Latin letters or broke off after a minute. */
    @Test public void lrclibPrefersOwnLettersAndTheWholeSong() throws Exception {
        Player.Track t = new Player.Track(); t.artist = "Tester"; t.name = "Prefer"; t.album = ""; t.duration = 200000;
        String whole = lrc("노래가 끝까지 있어요", 18, 10), latin = lrc("noraega kkeutkkaji isseoyo", 18, 10), cut = lrc("노래가 끝까지 있어요", 6, 10);
        for (String first : new String[]{latin, cut}) {
            String quick = lrclibEntry(t.name, t.artist, 200, first).toString();
            String all = new JSONArray().put(lrclibEntry(t.name, t.artist, 200, first)).put(lrclibEntry(t.name, t.artist, 201, whole)).toString();
            Lyrics.testHttp = url -> url.contains("lrclib.net/api/get-cached") ? quick : url.contains("lrclib.net/api/search") ? all : null;
            try {
                Lyrics.Result r = lookup(t);
                assertEquals(18, r.lines.size());
                assertTrue(r.lines.get(0).text.startsWith("노래가"));
                // nothing better anywhere: better these than none
                Lyrics.testHttp = url -> url.contains("lrclib.net/api/get-cached") ? quick : null;
                assertTrue(lookup(t).synced);
            } finally { Lyrics.testHttp = null; }
        }
    }

    @Test public void englishAndSpelledOutKoreanAreToldApart() {
        assertTrue(LyricScript.latinized(Lyrics.parse(lrc("Nuneul tteun sunghan pieona bureul jilleora", 18, 10), "")));
        assertFalse(LyricScript.latinized(Lyrics.parse(lrc("I don't know what you want me to say", 18, 10), "")));
        assertFalse(LyricScript.latinized(Lyrics.parse(lrc("노래가 끝까지 있어요", 18, 10), "")));
    }

    @Test public void japaneseVersionIsNotShownForAKoreanText() {
        Lyrics.Result ko = Lyrics.parse(lrc("노래가 끝까지 있어요", 18, 10), ""), ja = Lyrics.parse(lrc("うたがきこえるよ", 18, 10), "");
        assertNull(Lyrics.inLanguageOf(ko, ja));
        assertSame(ko, Lyrics.inLanguageOf(ko, ko));
        assertSame(ja, Lyrics.inLanguageOf(null, ja));
    }

    /** ANTIFRAGILE, MANIAC: the crew stayed on as the first lines, where one role was unknown. */
    @Test public void wholeCrewIsLeftOutButNotLyricsWithAColon() {
        Lyrics.Result r = Lyrics.parse("[00:00.50](Someone (13)/Another (13)/Third Person\n[00:00.70]Keyboard：Someone\n[00:00.80]Bass：Another\n[00:00.90]Irish whistle：Third\n"
                + "[00:01.00]Ocarina：Third\n[00:01.10]Background Vocals：Third\n[00:01.70]Assisted by：Fourth\n[00:11.00]첫 번째 줄\n[00:15.00]그가 말했다: 가지 마\n[00:20.00]세 번째 줄", "");
        r.source = "Kugou";
        r = Lyrics.stripCredits(r, "제목", "가수");
        assertEquals(3, r.lines.size());
        assertEquals("첫 번째 줄", r.lines.get(0).text);
        assertEquals("그가 말했다: 가지 마", r.lines.get(1).text);
    }

    /** LOVE DIVE: lines half a second to and fro in Kugou's file moved the whole song and lent it their words. */
    @Test public void carelessTimesNeitherVoteNorLendTheirWords() {
        StringBuilder a = new StringBuilder(), bad = new StringBuilder();
        String[] w = {"가나다라마바", "사아자차카타", "파하거너더러", "머버서어저처", "커터퍼허고노", "도로모보소오", "조초코토포호", "구누두루무부", "수우주추쿠투", "푸후그느드르"};
        for (int i = 0; i < w.length; i++) {
            int at = 10000 + i * 5000, off = new int[]{-900, 700, 1200, -800, 300, 1300, -1100, 900, 100, -700}[i];
            a.append(String.format("[00:%02d.000]%s\n", at / 1000, w[i]));
            bad.append("[").append(at + off).append(",2000]");
            for (int k = 0; k < 6; k++) bad.append("(").append(at + off + k * 300).append(",300,0)").append(w[i].charAt(k));
            bad.append("\n");
        }
        Lyrics.Result anchor = Lyrics.parse(a.toString(), ""), careless = Lyrics.parseYrc(bad.toString());
        assertNull(LyricSync.graftExact(anchor, careless));
        assertNotNull("lines from elsewhere are no surer than the words", LyricSync.graft(anchor, careless));
        Lyrics.Result b = moved(anchor, 420), d = moved(anchor, 560);
        LyricSync.settle(anchor, b, d, careless);
        assertEquals(10490, anchor.lines.get(0).time);
    }

    /** From Home a song comes without its length: what was found then is only half of it, and was kept for good. */
    @Test public void ownTimesFoundWithoutTheLengthAreLookedUpAgainAndKeptWhenNothingIsFound() throws Exception {
        android.content.Context c = org.robolectric.RuntimeEnvironment.getApplication(), old = Img.appContext;
        Img.appContext = c;
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        Lyrics.testHttp = url -> { asked.incrementAndGet(); return null; };
        try {
            java.lang.reflect.Method write = Lyrics.class.getDeclaredMethod("writeDisk", String.class, Lyrics.Result.class);
            java.lang.reflect.Method resolve = Lyrics.class.getDeclaredMethod("resolve", android.content.Context.class, Player.Track.class, int.class);
            write.setAccessible(true); resolve.setAccessible(true);
            Player.Track t = new Player.Track(); t.id = "no-length-v345"; t.artist = "Tester"; t.name = "Length"; t.album = ""; t.duration = 200000;
            Lyrics.Result r = Lyrics.parse(LRC, "");
            r.source = "YouTube Music";
            r.length = 200000;
            write.invoke(null, t.id, r);
            assertNotNull(resolve.invoke(null, c, t, -1));
            assertEquals("complete: read from disk alone", 0, asked.get());
            r.length = 0;
            write.invoke(null, t.id, r);
            Lyrics.Result now = (Lyrics.Result) resolve.invoke(null, c, t, -1);
            assertTrue(asked.get() > 0);
            assertTrue(now.synced);
            assertEquals(r.lines.get(1).time, now.lines.get(1).time);
        } finally { Lyrics.testHttp = null; Img.appContext = old; }
    }

    private static final String[] RAIN = {"가나다라마바사", "나무위에앉은새", "다리건너저마을", "라디오를켜놓고", "마당에핀꽃들아", "바람부는날에는", "사랑이라는말은", "아침이오는소리", "자전거를타고서", "차가운겨울바다", "카메라를들고서", "타오르는불빛에"};

    /** Lines starting at {@code at(i)}, with word timing when {@code words}. */
    private static Lyrics.Result timed(String source, long off, boolean words, java.util.function.IntUnaryOperator at) {
        Lyrics.Result r = new Lyrics.Result();
        r.synced = true; r.source = source; r.off = off;
        for (int i = 0; i < RAIN.length; i++) {
            List<Lyrics.Word> w = words ? new ArrayList<>() : null;
            if (words) for (int k = 0; k < RAIN[i].length(); k++) w.add(new Lyrics.Word(at.applyAsInt(i) + k * 300, 300, RAIN[i].substring(k, k + 1)));
            r.lines.add(new Lyrics.Line(at.applyAsInt(i), 0, RAIN[i], null, w));
        }
        return r;
    }

    /** 레인드롭: LRCLIB's entry, four seconds longer than the song, came a whole line late from the second line on. */
    @Test public void lrclibIsOutvotedWhenItsTimesAreAnotherPressings() {
        java.util.function.IntUnaryOperator right = i -> 13000 + i * 5000 + (i % 3) * 90, late = i -> i == 0 ? 14000 : 13000 + i * 5000 + 1500 + (i * 1700) % 5200;
        Lyrics.Result lr = timed("LRCLIB", 4000, false, late), ne = timed("NetEase", 400, false, right), kg = timed("Kugou", 30, true, i -> right.applyAsInt(i) + 300);
        assertSame(kg, Lyrics.whoseTimes(lr, ne, kg));
        assertSame(kg, Lyrics.whoseTimes(lr, null, kg));
        assertSame(ne, Lyrics.whoseTimes(lr, ne, null));
        Lyrics.Result good = timed("LRCLIB", 0, false, right);
        assertSame("one of the others is with it", good, Lyrics.whoseTimes(good, timed("NetEase", 400, false, late), kg));
        Lyrics.Result alone = timed("Kugou", 30, true, i -> right.applyAsInt(i) + 4300);
        assertSame(good, Lyrics.whoseTimes(good, ne, alone));
        assertSame("another recording's length", good, Lyrics.whoseTimes(good, null, timed("Kugou", 2500, true, i -> right.applyAsInt(i) + 4300)));
    }

    /** An account that is given the words without their times is asked for again as a visitor; no answer is not "has none". */
    @Test public void youTubeLyricsAreAskedForAsAVisitorToo() throws Exception {
        android.content.Context c = org.robolectric.RuntimeEnvironment.getApplication();
        java.lang.reflect.Field app = YouTubeMusic.class.getDeclaredField("app");
        app.setAccessible(true);
        Object before = app.get(null);
        app.set(null, c);
        SecureVault.put(MainActivity.prefs(c), "ytm_cookie", "SAPISID=x");
        try {
            assertTrue(YouTubeMusic.signedIn(c));
            JSONObject tab = new JSONObject("{\"browseEndpoint\":{\"browseId\":\"MPLYt_abc\"}}");
            JSONObject plain = new JSONObject("{\"musicDescriptionShelfRenderer\":{\"description\":{\"runs\":[{\"text\":\"가나다라\\n마바사아\"}]}}}");
            JSONObject timed = new JSONObject("{\"timedLyricsData\":[{\"lyricLine\":\"가나다라\",\"cueRange\":{\"startTimeMilliseconds\":\"1000\",\"endTimeMilliseconds\":\"2000\"}}]}");
            YouTubeMusic.lyricsFailed();
            YouTubeMusic.testPost = (path, body, auth) -> path.equals("next") ? tab : auth ? plain : timed;
            assertTrue(YouTubeMusic.fetchTimedLyricsSync("EQzqq0LNlto").synced);
            assertFalse(YouTubeMusic.lyricsFailed());
            YouTubeMusic.testPost = (path, body, auth) -> path.equals("next") ? tab : plain;
            assertFalse(YouTubeMusic.fetchTimedLyricsSync("EQzqq0LNlto").synced);
            assertFalse("answered: there are no times", YouTubeMusic.lyricsFailed());
            YouTubeMusic.testPost = (path, body, auth) -> null;
            assertNull(YouTubeMusic.fetchTimedLyricsSync("EQzqq0LNlto"));
            assertTrue(YouTubeMusic.lyricsFailed());
            assertFalse("said once", YouTubeMusic.lyricsFailed());
        } finally {
            YouTubeMusic.testPost = null;
            SecureVault.put(MainActivity.prefs(c), "ytm_cookie", "");
            app.set(null, before);
        }
    }

    /** Another song of the same length and language is not this one's, however few of its times are known. */
    @Test public void anotherSongsWordsAreNotTheSameText() {
        Lyrics.Result mine = timed("YouTube Music", 0, false, i -> i * 4000), other = new Lyrics.Result();
        for (String s : new String[]{"오늘도비가내리네요", "우산없이걸어가다", "젖은어깨위로바람", "골목끝가로등아래", "너를기다리던날들"}) other.lines.add(new Lyrics.Line(0, s));
        assertTrue(LyricSync.sameText(mine, timed("Kugou", 0, true, i -> i * 4000 + 300)));
        assertFalse(LyricSync.sameText(mine, other));
    }

    private static Widgets.Item song(String title, String artist, long plays) {
        Widgets.Item it = new Widgets.Item();
        it.id = "ytm:" + title + artist;
        it.title = title; it.subtitle = artist; it.plays = plays;
        it.track = new Player.Track();
        it.track.id = it.id; it.track.name = title; it.track.artist = artist; it.track.duration = 200_000 + title.hashCode() % 50_000;
        return it;
    }

    private static List<String> ranked(String q, Widgets.Item top, Widgets.Item... songs) {
        SearchRank.Engine e = new SearchRank.Engine();
        e.top = top;
        List<Widgets.Item> l = new ArrayList<>();
        for (Widgets.Item it : songs) { e.songs.put(it.id, l.size()); l.add(it); }
        SearchRank.rank(q, l, e, null);
        List<String> out = new ArrayList<>();
        for (Widgets.Item it : l) out.add(it.track.name);
        return out;
    }

    /** A famous song without a word of what was typed used to lead: 한여름밤의 꿀 for "정인 날 사랑해요". */
    @Test public void koreanSearchesOpenWithTheWordsTyped() {
        assertEquals("날 사랑해요", ranked("정인 날 사랑해요", null, song("한여름밤의 꿀", "San E", 79_620_000), song("날 사랑해요", "정인", 110_000)).get(0));
        assertEquals("횡단보도", ranked("이무진 횡단보도", null, song("신호등", "이무진", 160_000_000), song("횡단보도", "아기싱어", 100_000)).get(0));
        assertEquals("said the same in Latin letters", "Hype Boy", ranked("뉴진스 하입보이", null, song("Hype Boy", "NewJeans", 600_000_000), song("하입보이", "아무개", 1_000)).get(0));
        assertEquals("날 사랑해요", ranked("날 사랑해요", null, song("사랑해요,", "artist BM", 300_000), song("날 사랑해요", "정인", 110_000)).get(0));
        assertEquals("a singer's name is no title", "SILLY", ranked("데이브레이크 살랑", null, song("Daybreak", "노형우", 9_500), song("SILLY", "데이브레이크", 1_440_000)).get(0));
        assertEquals("Supernova", ranked("에스파 슈퍼노바", null, song("Supernova", "aespa", 300_000_000), song("슈퍼노바", "아무개", 500)).get(0));
        Widgets.Item apt = song("Rain Drop", "아이유(IU)", 90_000_000);
        assertEquals("a search for its words", "Rain Drop", ranked("소나기가 내려온다", apt, apt, song("소나기", "이클립스", 200_000_000)).get(0));
        assertEquals("the singer alone", "좋은 날", ranked("아이유", null, song("좋은 날", "아이유", 9), song("밤편지", "아이유", 8), song("팔레트", "아이유", 7), song("Celebrity", "아이유", 6), song("아이유 메들리송", "아무개", 1)).get(0));
    }

    @Test public void aVideoStandsInForASongThatIsNotThere() {
        List<Widgets.Item> songs = new ArrayList<>(), videos = new ArrayList<>();
        songs.add(song("SILLY", "데이브레이크", 1_440_000)); songs.add(song("Daybreak", "노형우", 9_500));
        videos.add(song("꽃길만 걷게 해줄게", "데이브레이크", 670_000)); videos.add(song("데이브레이크 (DAYBREAK) - 살랑 Official M/V", "GENIE MUSIC", 97_000));
        SearchRank.videoInstead("데이브레이크 살랑", songs, videos, null);
        assertEquals("GENIE MUSIC", songs.get(0).track.artist);
        assertEquals(1, videos.size());
        SearchRank.videoInstead("데이브레이크 실리", songs, videos, null);
        assertEquals("a song that has the words keeps its place", 1, videos.size());
    }

    @Test public void koreanSpellingsOfForeignTitles() {
        for (String[] p : new String[][]{{"하입보이", "hypeboy"}, {"슈퍼노바", "supernova"}, {"러브다이브", "lovedive"}, {"블라인딩라이츠", "blindinglights"}, {"어텐션", "attention"},
                {"스테이", "stay"}, {"아파트", "apt"}, {"마리골드", "マリーゴールド"}, {"베텔기우스", "ベテルギウス"}, {"데스파시토", "despacito"}, {"쉐이프오브유", "shapeofyou"}, {"스트레이키즈", "straykids"}, {"웨이포럽", "way4luv"}, {"마그네틱", "magnetic"}})
            assertTrue(p[0] + " " + SearchRank.sound(p[0]) + " " + SearchRank.sound(p[1]), SearchRank.sameSound(p[0], p[1]));
        assertFalse(SearchRank.sameSound("신호등", "camouflage"));
        assertFalse(SearchRank.sameSound("신메뉴", "ceremony"));
        assertFalse(SearchRank.sameSound("횡단보도", "hypeboy"));
        assertFalse(SearchRank.sameSound("텔레파시", "tellme"));
    }

    @Test public void missingKoreanSongsAreAskedForInOtherWords() {
        YouTubeMusic.SearchBundle b = new YouTubeMusic.SearchBundle();
        b.tracks.add(song("SILLY", "데이브레이크", 1));
        assertEquals(java.util.Arrays.asList("살랑 데이브레이크", "데이브레이크", "\"살랑\""), YouTubeMusic.otherWords("데이브레이크 살랑", b));
        assertEquals(java.util.Arrays.asList("\"오랜 버릇처럼\"", "버릇처럼 오랜"), YouTubeMusic.otherWords("오랜 버릇처럼", new YouTubeMusic.SearchBundle()));
    }
}
