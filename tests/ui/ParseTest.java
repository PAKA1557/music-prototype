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
}
