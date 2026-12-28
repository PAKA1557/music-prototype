package com.oneuibook.prism;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Korean text only. Never take a search result's position as proof of identity. */
final class BugsLyrics {
    private BugsLyrics() {}

    private static final String ROOT = "https://music.bugs.co.kr/";
    private static final Pattern ROW = Pattern.compile("(?is)<tr\\b[^>]*\\btrackid=['\"](\\d+)['\"][^>]*>(.*?)</tr>");
    private static final Pattern TITLE = Pattern.compile("(?is)<p\\b[^>]*class=['\"]title['\"][^>]*>(.*?)</p>");
    private static final Pattern ARTIST = Pattern.compile("(?is)<p\\b[^>]*class=['\"]artist['\"][^>]*>(.*?)</p>");
    private static final Pattern LINK = Pattern.compile("(?is)<a\\b[^>]*>(.*?)</a>");
    private static final Pattern TEXT = Pattern.compile("(?is)<div\\b[^>]*class=['\"][^'\"]*\\blyricsContainer\\b[^'\"]*['\"][^>]*>\\s*<xmp\\b[^>]*>(.*?)</xmp>");

    static Lyrics.Result find(String artist, String title) {
        if (artist.isEmpty() || title.isEmpty()) return null;
        try {
            String page = Lyrics.webText(ROOT + "search/track?q=" + Spotify.enc(artist + " " + title), 3000);
            if (page == null) return null;
            List<String> names = YouTubeMusic.splitArtists(artist);
            Matcher rows = ROW.matcher(page);
            while (rows.find()) {
                Matcher song = TITLE.matcher(rows.group(2)), who = ARTIST.matcher(rows.group(2));
                if (!song.find() || !who.find()) continue;
                String found = label(song.group(1));
                if (Lyrics.isVersionMismatch(title, found) || !Lyrics.norm(Lyrics.cleanTitle(found)).equals(Lyrics.norm(title))) continue;
                boolean same = false;
                Matcher links = LINK.matcher(who.group(1));
                while (links.find() && !same) {
                    for (String name : YouTubeMusic.splitArtists(label(links.group(1)))) {
                        for (String n : names) if (!Lyrics.norm(n).isEmpty() && Lyrics.norm(n).equals(Lyrics.norm(name))) same = true;
                    }
                }
                if (!same) continue;
                String track = Lyrics.webText(ROOT + "track/" + rows.group(1), 3000);
                if (track == null) return null;
                Matcher text = TEXT.matcher(track);
                if (!text.find()) return null;
                Lyrics.Result r = Lyrics.parse("", Lyrics.decodeHtmlEntities(text.group(1)).replace('\u00a0', ' '));
                if (r == null || !KoreanLyrics.hasKoreanText(r)) return null;
                r.source = "Bugs";
                return r;
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String label(String html) {
        return Lyrics.decodeHtmlEntities(html.replaceAll("<[^>]+>", "")).trim();
    }
}
