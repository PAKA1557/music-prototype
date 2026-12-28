package com.oneuibook.prism;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The song behind an official music video. A video has its own cut (intros, scenes with the music paused), and no lyrics
 * are timed to it; with "song" chosen on the player (the default), the song itself is played instead. The video stays one
 * tap away. Uploads by fans, live stages, covers and the like are played as they are: they are not that song.
 */
final class SongVersion {
    private SongVersion() {}

    /** video id → its song, or the video itself when there is none. */
    private static final Map<String, Player.Track> KNOWN = new ConcurrentHashMap<>();
    /** Tests: answers instead of the network. */
    static java.util.function.Function<Player.Track, Player.Track> testFind;

    /** The song of {@code video}, {@code video} itself when it has none, null when that is not known yet. */
    static Player.Track known(Player.Track video) { return KNOWN.get(video.id); }

    /** Looks it up (worker thread). A failed request is not remembered. */
    static Player.Track find(Player.Track video) {
        Player.Track k = known(video);
        if (k != null) return k;
        try {
            Player.Track s = testFind != null ? testFind.apply(video) : ask(video);
            if (s == null) return video;
            if (s != video) s.video = video;
            KNOWN.put(video.id, s);
            return s;
        } catch (Exception e) { return video; }
    }

    private static Player.Track ask(Player.Track video) throws Exception {
        String vid = YouTubeMusic.sanitizeVideoId(YouTubeMusic.videoIdOf(video.uri));
        if (vid.isEmpty() || variant(video.name)) return video;
        JSONObject next = YouTubeMusic.watchNextSync(vid);
        if (next == null) return null;
        String[] type = new String[1];
        Player.Track own = counterpart(next, vid, type);
        if (own != null) return own;
        if (type[0] == null || !(type[0].endsWith("_OMV") || type[0].endsWith("_OFFICIAL_SOURCE_MUSIC"))) return video;
        List<Widgets.Item> songs = YouTubeMusic.songsSync(query(video));
        if (songs == null) return null;
        Player.Track s = pick(video, songs);
        return s == null ? video : s;
    }

    /** Signed in, the watch page itself pairs video and song. {@code type}: what kind of upload {@code vid} is. */
    static Player.Track counterpart(JSONObject next, String vid, String[] type) {
        List<JSONObject> pairs = new ArrayList<>(), rows = new ArrayList<>();
        YouTubeMusic.collectByKey(next, "playlistPanelVideoWrapperRenderer", pairs);
        for (JSONObject p : pairs) {
            List<JSONObject> both = new ArrayList<>();
            YouTubeMusic.collectByKey(p, "playlistPanelVideoRenderer", both);
            boolean here = false;
            for (JSONObject r : both) here |= vid.equals(r.optString("videoId"));
            if (here) for (JSONObject r : both) if (!vid.equals(r.optString("videoId")) && kind(r).endsWith("_ATV")) return YouTubeMusic.panelTrack(r);
        }
        YouTubeMusic.collectByKey(next, "playlistPanelVideoRenderer", rows);
        for (JSONObject r : rows) if (vid.equals(r.optString("videoId"))) { type[0] = kind(r); break; }
        return null;
    }

    private static String kind(JSONObject row) {
        JSONObject n = row.optJSONObject("navigationEndpoint"), w = n == null ? null : n.optJSONObject("watchEndpoint");
        JSONObject c = w == null ? null : w.optJSONObject("watchEndpointMusicSupportedConfigs");
        JSONObject m = c == null ? null : c.optJSONObject("watchEndpointMusicConfig");
        return m == null ? "" : m.optString("musicVideoType", "");
    }

    private static final String LABELS = "(?i)[(\\[]?\\s*(?:official\\s*)?(?:music video|lyric video|video|audio|m/?v|뮤직비디오)(?:\\s*(?:ver\\.?|version|teaser))?\\s*[)\\]]?\\s*$";

    /** "Eminem - Not Afraid (Official Music Video)" by Eminem → "Not Afraid". */
    static String title(Player.Track video) {
        String t = video.name == null ? "" : video.name.trim();
        String cut = t.replaceFirst(LABELS, "").replaceFirst("(?i)[(\\[]?\\s*official\\s*[)\\]]?\\s*$", "").trim();
        if (cut.isEmpty()) cut = t;
        int d = cut.indexOf(" - ");
        if (d > 0 && sameArtist(cut.substring(0, d), video.artist)) cut = cut.substring(d + 3).trim();
        if (cut.length() > 2 && "'\"‘“".indexOf(cut.charAt(0)) >= 0 && "'\"’”".indexOf(cut.charAt(cut.length() - 1)) >= 0) cut = cut.substring(1, cut.length() - 1);
        return cut;
    }

    private static boolean variant(String name) {
        String low = (name == null ? "" : name).toLowerCase(Locale.ROOT).replace("lyric video", "");
        return SearchRank.unwantedVariant(low, "", "") || low.contains("teaser") || low.contains("performance") || low.contains("티저") || low.contains("퍼포먼스") || low.contains("special clip")
                || low.contains(" @ ") || low.contains("concert") || low.contains("콘서트");
    }

    private static String query(Player.Track v) {
        List<String> a = YouTubeMusic.splitArtists(v.artist);
        return (a.isEmpty() ? "" : a.get(0) + " ") + title(v);
    }

    /** The song of just this title by this artist, or null. */
    static Player.Track pick(Player.Track video, List<Widgets.Item> songs) {
        if (variant(video.name)) return null;
        java.util.Set<String> want = SearchRank.titleForms(title(video));
        Widgets.Item best = null;
        for (Widgets.Item it : songs) {
            Player.Track s = it.track;
            if (s == null || s.id.equals(video.id) || YouTubeMusic.isVideoTrack(s) || variant(s.name)) continue;
            // "요아소비" and "YOASOBI": names in two scripts can't be compared, the first answer to both is trusted
            if (!sameArtist(s.artist, video.artist) && !(it == songs.get(0) && latin(s.artist) != latin(video.artist))) continue;
            java.util.Set<String> forms = SearchRank.titleForms(s.name);
            forms.retainAll(want);
            if (forms.isEmpty()) continue;
            // a video may add minutes to the song; one that is much shorter is a teaser or shows another cut
            if (!video.durationGuessed && !s.durationGuessed && (s.duration > video.duration + 20_000L || video.duration > 2.2 * s.duration)) continue;
            if (best == null || (it.explicit && !best.explicit && Math.abs(best.track.duration - s.duration) < 4000L)) best = it;
        }
        return best == null ? null : best.track;
    }

    private static boolean latin(String s) { return s != null && s.matches("[\\p{ASCII}\\p{IsLatin}]*"); }

    /** How far {@code video} is from its song in length (ms), −1 when the song is not known. */
    static long differs(Player.Track video) {
        Player.Track s = known(video);
        return s == null || s == video || s.durationGuessed || video.durationGuessed ? -1L : Math.abs(s.duration - video.duration);
    }

    private static boolean sameArtist(String a, String b) {
        for (String x : YouTubeMusic.splitArtists(a)) for (String y : YouTubeMusic.splitArtists(b)) {
            String p = YouTubeMusic.normName(x), q = YouTubeMusic.normName(y);
            if (p.length() < 2 || q.length() < 2) continue;
            if (p.equals(q) || (Math.min(p.length(), q.length()) >= 4 && (p.startsWith(q) || q.startsWith(p)))) return true;
        }
        return false;
    }
}
