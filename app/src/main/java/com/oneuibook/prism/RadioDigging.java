package com.oneuibook.prism;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Spotify-style seed-anchored digging & reranking engine for YouTube Music radio / autoplay and search.
 *
 * <p>Solves the classic YouTube Music / Apple Music regional-pollution problem in Korea where seeding a Western pop
 * song quickly drifts into K-pop (especially English-titled K-pop) or Korean chart hits:
 * <ul>
 *   <li>Classifies the seed's cultural/language scene ({@link Scene#WESTERN_GLOBAL}, {@link Scene#KOREAN},
 *       {@link Scene#JAPANESE}) so the radio queries the matching market ({@code gl=US/JP/KR}) without personal
 *       Korean-history pollution on non-Korean seeds.</li>
 *   <li>Builds an artist-similarity neighborhood ("Fans also like" + Watch-Next Related songs/artists) anchored to
 *       the original seed track, preventing multi-hop drift across continuations.</li>
 *   <li>Hard-guards Western/global seeds against Hangul tracks, English-titled K-pop acts, and karaoke/cover/sped-up
 *       clutter while rewarding peer artists, multi-source consensus, genre matches, and artist diversity.</li>
 * </ul>
 */
final class RadioDigging {
    private RadioDigging() {}

    enum Scene {
        WESTERN_GLOBAL,
        KOREAN,
        JAPANESE
    }

    /** Source bitflags for candidate consensus scoring. */
    static final int SRC_RADIO = 1;
    static final int SRC_RELATED = 2;
    static final int SRC_PEER_ARTIST = 4;

    static final class SeedProfile {
        final Player.Track seed;
        final Scene scene;
        final String primaryArtistNorm;
        final String genre;
        final boolean seedIsVariant;
        /** Normalized names of related artists ("Fans also like" + Watch-Next Similar Artists). */
        final Set<String> peerArtistNames = new LinkedHashSet<>();
        /** Browse IDs (UC...) of related artists for 2-hop Spotify-style digging. */
        final List<String> peerArtistIds = new ArrayList<>();
        /** Index into {@link #peerArtistIds} already mined during continuations. */
        int peerCursor;

        SeedProfile(Player.Track seed, Scene scene, String primaryArtistNorm, String genre, boolean seedIsVariant) {
            this.seed = seed;
            this.scene = scene;
            this.primaryArtistNorm = primaryArtistNorm;
            this.genre = genre == null ? "" : genre.toLowerCase(Locale.ROOT);
            this.seedIsVariant = seedIsVariant;
        }

        /** Market country code ({@code gl}) matching the seed so YouTube doesn't inject local chart noise. */
        String marketGl() {
            switch (scene) {
                case KOREAN: return "KR";
                case JAPANESE: return "JP";
                default: return "US";
            }
        }

        /** Interface language ({@code hl}) matching the seed market. */
        String marketHl() {
            switch (scene) {
                case KOREAN: return "ko";
                case JAPANESE: return "ja";
                default: return "en";
            }
        }

        /** Only send signed-in Korean account cookies when seeding Korean music; stay neutral for global digging. */
        boolean preferAuth() {
            return scene == Scene.KOREAN;
        }
    }

    static final class Candidate {
        final Player.Track track;
        int sources;
        int rankHint; // lower is earlier from upstream

        Candidate(Player.Track track, int sources, int rankHint) {
            this.track = track;
            this.sources = sources;
            this.rankHint = rankHint;
        }
    }

    // ------------------------------------------------------------------ scene & K-pop / J-pop detectors

    /**
     * Normalized names of major K-pop groups, soloists, and Korean-scene artists who frequently release 100% English
     * tracks (so script-only detection alone wouldn't catch them when seeding a Western pop song).
     */
    private static final Set<String> KPOP_ARTISTS = new HashSet<>(Arrays.asList(
            "bts", "bangtan", "jungkook", "jimin", "suga", "agustd", "jhope", "rm", "jin", "v",
            "blackpink", "rose", "rosé", "jennie", "lisa", "jisoo",
            "newjeans", "njz", "lesserafim", "illit", "ive", "aespa", "twice", "nayeon", "jihyo", "tzuyu", "misamo",
            "straykids", "seventeen", "bss", "txt", "tomorrowxtogether", "enhypen", "ateez", "zerobaseone", "zb1",
            "riize", "tws", "boynextdoor", "babymonster", "kissoflife", "katseye", "meovv", "izna", "hearts2hearts",
            "fiftyfifty", "gidle", "idle", "itzy", "nmixx", "redvelvet", "irene", "seulgi", "wendy", "joy",
            "exo", "baekhyun", "kai", "taemin", "shinee", "nct", "nct127", "nctdream", "nctwish", "wayv", "taeyong", "jaehyun", "doyoung", "mark",
            "bigbang", "gdragon", "taeyang", "daesung", "2ne1", "cl", "winner", "ikon", "treasure", "akmu",
            "iu", "taeyeon", "girlsgeneration", "snsd", "mamamoo", "hwasa", "solar", "moonbyul", "wheein",
            "fromis9", "stayc", "kep1er", "viviz", "gfriend", "ohmygirl", "apink", "everglow", "dreamcatcher",
            "loona", "artms", "loossemble", "chuu", "yves", "tripleS", "triples", "billlie", "purplekiss", "qwer",
            "day6", "xdinaryheroes", "therose", "cnblue", "ftisland", "nflyng", "nflying", "silicagel", "hyukoh", "jannabi", "waveToEarth", "wavetoearth",
            "zico", "crush", "dean", "heize", "bibi", "leehi", "psy", "rain", "jaypark", "pH1", "ph1", "dprlive", "dprian", "dpr",
            "sungsiKyung", "sungsikyung", "parkhyoshin", "limyoungwoong", "paulkim", "10cm", "bol4", "melomance", "davichi",
            "baekyerin", "yerinbaek", "somi", "jeonsomi", "chungha", "sunmi", "hyuna", "kwoneunbi", "choiyena", "yena", "joYuri", "joyuri",
            "monstax", "got7", "jacksonwang", "bambam", "theboyz", "p1harmony", "xikers", "cravity", "sf9", "astro", "chaeunwoo",
            "btob", "highlight", "infinite", "vixx", "superjunior", "tvxq", "boa", "kangdaniel", "woodz", "haon", "beo", "ashisland",
            "changmo", "giriboy", "loco", "gray", "simonDominic", "simondominic", "epikhig", "epikhigh", "dynamicduo",
            "plave", "isekaidol", "xg", "vcha", "unis", "rescen", "rescene", "kiiikiii", "aldp", "alldayproject", "cortis"
    ));

    private static final Set<String> JPOP_ARTISTS = new HashSet<>(Arrays.asList(
            "yoasobi", "ado", "kenshiyonezu", "yonezukenshi", "officialhigedandism", "mrsgreenapple",
            "vaundy", "fujiikaze", "aimyon", "kinggnu", "yorushika", "zutomayo", "lisa", "aimer",
            "backnumber", "radwimps", "oneokrock", "bumpofchicken", "spitz", "mrchildren", "utadahikaru",
            "hikaruutada", "imase", "creepynuts", "kessokuband", "mygo", "avemujica", "togenashitogeari",
            "eve", "natori", "tuki", "yuuri", "milet", "lilasikuta", "ikura", "sekainoowari", "perfume",
            "babymetal", "atarashiigakko", "manwithamission", "fujifabric", "asiankungfugeneration",
            "kanaBoon", "kanaboon", "sakanaction", "genhoshino", "hoshinogen", "radwimps", "ryokuoushoku"
    ));

    private static final String[] CLUTTER_WORDS = {
            "instrumental", "inst.", "karaoke", "backing track", "minus one", "sped up", "speed up",
            "slowed", "reverb", "nightcore", "8d", "bass boosted", "1 hour", "1hr", "loop",
            "music box", "lullaby", "piano cover", "guitar cover", "drum cover", "vocal cover",
            "tribute", "originally performed", "in the style of", "made famous", "mashup",
            "반주", "노래방", "커버", "피아노", "오르골", "1시간", "가사", "플레이리스트", "모음",
            "インスト", "カラオケ", "歌ってみた", "弾いてみた"
    };

    static String norm(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    static boolean hasHangul(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 0xAC00 && c <= 0xD7A3) || (c >= 0x3130 && c <= 0x318F)) return true;
        }
        return false;
    }

    static boolean hasKana(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 0x3040 && c <= 0x30FF) || (c >= 0x31F0 && c <= 0x31FF)) return true;
        }
        return false;
    }

    static boolean hasCjk(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x4E00 && c <= 0x9FFF) return true;
        }
        return false;
    }

    /** True when the artist credit matches a known K-pop / Korean-scene act (even with English-only song titles). */
    static boolean isKoreanArtist(String artist, String cachedGenre) {
        if (hasHangul(artist)) return true;
        if (cachedGenre != null) {
            String g = cachedGenre.toLowerCase(Locale.ROOT);
            if (g.contains("k-pop") || g.contains("kpop") || g.contains("korean") || g.contains("trot")
                    || g.contains("k-indie") || g.contains("k-hip") || g.contains("k-r&b")) return true;
        }
        if (artist == null || artist.isEmpty()) return false;
        for (String part : YouTubeMusic.splitArtists(artist)) {
            String np = norm(part);
            if (np.isEmpty()) continue;
            // Disambiguate "LiSA" (Japanese) vs "LISA" (BLACKPINK): check case/genre; default "lisa" without Japanese cues
            if ("lisa".equals(np)) {
                if ("LiSA".equals(part.trim())) return false; // Japanese rock vocalist LiSA uses mixed case "LiSA"
                return true;
            }
            if (KPOP_ARTISTS.contains(np)) return true;
        }
        return false;
    }

    static boolean isJapaneseArtist(String artist, String cachedGenre) {
        if (hasKana(artist)) return true;
        if (cachedGenre != null) {
            String g = cachedGenre.toLowerCase(Locale.ROOT);
            if (g.contains("j-pop") || g.contains("jpop") || g.contains("j-rock") || g.contains("anime")
                    || g.contains("japanese") || g.contains("vocaloid") || g.contains("city pop")) return true;
        }
        if (artist == null || artist.isEmpty()) return false;
        for (String part : YouTubeMusic.splitArtists(artist)) {
            String np = norm(part);
            if ("lisa".equals(np)) return "LiSA".equals(part.trim());
            if (JPOP_ARTISTS.contains(np)) return true;
        }
        return false;
    }

    static boolean hasClutterWord(String text) {
        if (text == null || text.isEmpty()) return false;
        String low = text.toLowerCase(Locale.ROOT);
        for (String w : CLUTTER_WORDS) {
            int idx = low.indexOf(w);
            while (idx >= 0) {
                boolean leftOk = idx == 0 || !Character.isLetterOrDigit(low.charAt(idx - 1));
                int end = idx + w.length();
                boolean rightOk = end >= low.length() || !Character.isLetterOrDigit(low.charAt(end));
                if (leftOk && rightOk) return true;
                idx = low.indexOf(w, idx + 1);
            }
        }
        return false;
    }

    /** Classifies a track into its primary cultural/musical scene. */
    static Scene classify(Player.Track t, String cachedGenre) {
        if (t == null) return Scene.WESTERN_GLOBAL;
        String title = t.name == null ? "" : t.name;
        String artist = t.artist == null ? "" : t.artist;
        String album = t.album == null ? "" : t.album;
        if (hasHangul(title) || hasHangul(artist) || hasHangul(album) || isKoreanArtist(artist, cachedGenre)) {
            return Scene.KOREAN;
        }
        if (hasKana(title) || hasKana(artist) || isJapaneseArtist(artist, cachedGenre)
                || (hasCjk(title) && !hasHangul(title))) {
            return Scene.JAPANESE;
        }
        return Scene.WESTERN_GLOBAL;
    }

    /** True when a raw search query looks like a Western/Latin query (not Hangul, not Kana, not a K-pop artist). */
    static boolean isWesternQuery(String query) {
        if (query == null) return false;
        String q = query.trim();
        if (q.isEmpty() || hasHangul(q) || hasKana(q) || hasCjk(q)) return false;
        if (KPOP_ARTISTS.contains(norm(q))) return false;
        for (String tok : q.split("\\s+")) {
            if (tok.length() >= 3 && KPOP_ARTISTS.contains(norm(tok))) return false;
        }
        return true;
    }

    /** Builds the seed profile anchored to the original tapped track. */
    static SeedProfile profileOf(Player.Track seed, String cachedGenre) {
        Scene sc = classify(seed, cachedGenre);
        String pArt = "";
        if (seed != null && seed.artist != null) {
            List<String> parts = YouTubeMusic.splitArtists(seed.artist);
            if (!parts.isEmpty()) pArt = norm(parts.get(0));
        }
        boolean variant = seed != null && hasClutterWord(seed.name);
        return new SeedProfile(seed, sc, pArt, cachedGenre, variant);
    }

    /** True if a peer artist (from "Fans also like") is scene-compatible with the seed before digging into it. */
    static boolean peerCompatible(SeedProfile seed, String artistName, String cachedGenre) {
        if (seed == null || artistName == null || artistName.isEmpty()) return false;
        if (seed.scene == Scene.WESTERN_GLOBAL) {
            return !hasHangul(artistName) && !hasKana(artistName)
                    && !isKoreanArtist(artistName, cachedGenre)
                    && !isJapaneseArtist(artistName, cachedGenre);
        }
        if (seed.scene == Scene.JAPANESE) {
            return !hasHangul(artistName) && !isKoreanArtist(artistName, cachedGenre);
        }
        return true;
    }

    // ------------------------------------------------------------------ Spotify-style scoring & sequencing

    static String primaryArtistNorm(Player.Track t) {
        if (t == null || t.artist == null) return "";
        List<String> parts = YouTubeMusic.splitArtists(t.artist);
        return parts.isEmpty() ? norm(t.artist) : norm(parts.get(0));
    }

    /**
     * Scores a candidate track against the anchored {@link SeedProfile}.
     * Negative scores (&lt;= -80) indicate strong scene/style mismatches (e.g. K-pop injected into Western Pop).
     */
    static int score(SeedProfile seed, Candidate c, String candGenre, boolean familiar) {
        Player.Track t = c.track;
        int sc = 0;

        // 1) Scene coherence guard (prevents Western Pop -> K-pop / Hangul / J-pop pollution)
        Scene cScene = classify(t, candGenre);
        if (seed.scene == Scene.WESTERN_GLOBAL) {
            if (hasHangul(t.name) || hasHangul(t.artist) || hasHangul(t.album)) {
                sc -= 200; // hard reject Hangul tracks in Western global radio
            } else if (cScene == Scene.KOREAN) {
                sc -= 150; // hard reject English-title K-pop tracks in Western global radio
            } else if (cScene == Scene.JAPANESE) {
                sc -= 120; // reject J-pop/anime drift in Western global radio
            } else {
                sc += 18;
            }
        } else if (seed.scene == Scene.JAPANESE) {
            if (cScene == Scene.JAPANESE) sc += 30;
            else if (cScene == Scene.KOREAN) sc -= 110;
        } else if (seed.scene == Scene.KOREAN) {
            if (cScene == Scene.KOREAN) sc += 16;
        }

        // 2) Audio quality & clutter filter (karaoke, covers, sped up, 1-hour loops, shorts)
        if (!seed.seedIsVariant && hasClutterWord(t.name)) {
            sc -= 75;
        }
        if (t.duration > 0) {
            long seedDur = seed.seed != null ? seed.seed.duration : 0;
            if (t.duration < 75_000L && (seedDur <= 0 || seedDur >= 90_000L)) sc -= 60;
            else if (t.duration > 600_000L && (seedDur <= 0 || seedDur <= 480_000L)) sc -= 60;
        }

        // 3) Spotify digging graph signals
        boolean inPeers = false;
        if (t.artist != null) {
            for (String part : YouTubeMusic.splitArtists(t.artist)) {
                if (seed.peerArtistNames.contains(norm(part))) { inPeers = true; break; }
            }
        }
        if (inPeers) sc += 48;

        if ((c.sources & SRC_RELATED) != 0) sc += 28;
        if ((c.sources & SRC_PEER_ARTIST) != 0) sc += 30;
        if ((c.sources & SRC_RADIO) != 0) sc += 14;

        // Multi-source consensus bonus (appeared in >= 2 independent discovery channels!)
        int srcCount = Integer.bitCount(c.sources);
        if (srcCount >= 2) sc += 24;

        // 4) Genre affinity (when RecapMeta has cached MusicBrainz genre tags)
        if (!seed.genre.isEmpty() && candGenre != null && !candGenre.isEmpty()) {
            String cg = candGenre.toLowerCase(Locale.ROOT);
            if (cg.equals(seed.genre) || cg.contains(seed.genre) || seed.genre.contains(cg)) sc += 24;
            else if (sameGenreFamily(seed.genre, cg)) sc += 14;
        }

        // 5) Same artist as seed: allow occasionally, slightly below fresh peer-artist digging
        String pArt = primaryArtistNorm(t);
        if (!seed.primaryArtistNorm.isEmpty() && seed.primaryArtistNorm.equals(pArt)) {
            sc += 10;
        }

        // 6) Discovery freshness (Spotify digging emphasizes fresh finds over repeating the user's top history)
        if (!familiar) sc += 12;

        // 7) Mild upstream rank tie-breaker (keeps top matches slightly preferred within same tier)
        sc -= Math.min(12, c.rankHint / 2);

        return sc;
    }

    private static boolean sameGenreFamily(String a, String b) {
        String[][] families = {
                {"pop", "synth-pop", "synthpop", "electropop", "indie pop", "dance-pop", "dream pop", "bedroom pop", "art pop"},
                {"r&b", "soul", "neo-soul", "contemporary r&b", "funk", "alternative r&b"},
                {"hip hop", "hip-hop", "rap", "trap", "lo-fi", "boom bap"},
                {"rock", "indie rock", "alternative rock", "pop rock", "post-punk", "shoegaze", "britpop", "punk"},
                {"electronic", "house", "edm", "techno", "drum and bass", "uk garage", "ambient", "chillwave"},
                {"jazz", "bossa nova", "lounge", "blues"},
                {"folk", "singer-songwriter", "acoustic", "country", "indie folk"}
        };
        for (String[] fam : families) {
            boolean ha = false, hb = false;
            for (String g : fam) {
                if (a.contains(g)) ha = true;
                if (b.contains(g)) hb = true;
            }
            if (ha && hb) return true;
        }
        return false;
    }

    private static final class Scored {
        final Candidate c;
        final int score;
        final boolean familiar;
        final String artistKey;
        Scored(Candidate c, int score, boolean familiar, String artistKey) {
            this.c = c; this.score = score; this.familiar = familiar; this.artistKey = artistKey;
        }
    }

    /**
     * Filters, ranks, and sequences candidates with Spotify-style artist spacing and discovery balance.
     * Drops hard scene mismatches (score &lt;= -80) unless the clean pool has fewer than 3 tracks.
     */
    static List<Player.Track> rankAndSequence(
            SeedProfile seed,
            List<Candidate> candidates,
            java.util.function.Function<String, String> genreLookup,
            java.util.function.Predicate<Player.Track> isFamiliar,
            int maxOut,
            int freshPerKnown) {
        if (candidates == null || candidates.isEmpty()) return Collections.emptyList();

        List<Scored> clean = new ArrayList<>();
        List<Scored> rejected = new ArrayList<>();
        for (Candidate c : candidates) {
            String pArt = primaryArtistNorm(c.track);
            String g = genreLookup == null ? null : genreLookup.apply(c.track.artist);
            boolean fam = isFamiliar != null && isFamiliar.test(c.track);
            int s = score(seed, c, g, fam);
            Scored sc = new Scored(c, s, fam, pArt);
            if (s <= -80) rejected.add(sc);
            else clean.add(sc);
        }

        clean.sort((a, b) -> Integer.compare(b.score, a.score));
        rejected.sort((a, b) -> Integer.compare(b.score, a.score));

        // Never play hard-rejected off-scene tracks unless we literally have almost zero clean candidates
        List<Scored> pool = new ArrayList<>(clean);
        if (pool.size() < 3 && !rejected.isEmpty()) {
            for (int i = 0; i < Math.min(3 - pool.size(), rejected.size()); i++) pool.add(rejected.get(i));
        }

        // Split into fresh vs familiar (preserving score order)
        List<Scored> fresh = new ArrayList<>(), known = new ArrayList<>();
        for (Scored s : pool) (s.familiar ? known : fresh).add(s);

        // Interleave fresh discoveries with occasional familiar tracks, enforcing artist spacing & per-batch cap
        List<Player.Track> out = new ArrayList<>();
        Map<String, Integer> artistCount = new HashMap<>();
        List<String> recentArtists = new ArrayList<>();
        int sinceKnown = 0;
        int target = Math.max(1, maxOut);

        while (out.size() < target && (!fresh.isEmpty() || !known.isEmpty())) {
            boolean wantKnown = (sinceKnown >= freshPerKnown && !known.isEmpty()) || fresh.isEmpty();
            List<Scored> src = wantKnown ? known : fresh;
            int pickIdx = pickWithSpacing(src, artistCount, recentArtists, 2, 3);
            if (pickIdx < 0) {
                List<Scored> alt = wantKnown ? fresh : known;
                pickIdx = pickWithSpacing(alt, artistCount, recentArtists, 2, 3);
                if (pickIdx >= 0) { src = alt; wantKnown = !wantKnown; }
                else {
                    pickIdx = pickWithSpacing(src, artistCount, recentArtists, 4, 1);
                    if (pickIdx < 0) break;
                }
            }
            Scored chosen = src.remove(pickIdx);
            out.add(chosen.c.track);
            if (!chosen.artistKey.isEmpty()) {
                artistCount.put(chosen.artistKey, artistCount.getOrDefault(chosen.artistKey, 0) + 1);
                recentArtists.add(chosen.artistKey);
                if (recentArtists.size() > 3) recentArtists.remove(0);
            }
            sinceKnown = wantKnown ? 0 : sinceKnown + 1;
        }
        return out;
    }

    private static int pickWithSpacing(List<Scored> list, Map<String, Integer> counts, List<String> recent, int maxPerArtist, int minGap) {
        for (int i = 0; i < list.size(); i++) {
            String ak = list.get(i).artistKey;
            if (ak == null || ak.isEmpty()) return i;
            if (counts.getOrDefault(ak, 0) >= maxPerArtist) continue;
            boolean tooClose = false;
            int start = Math.max(0, recent.size() - minGap);
            for (int r = start; r < recent.size(); r++) {
                if (ak.equals(recent.get(r))) { tooClose = true; break; }
            }
            if (!tooClose) return i;
        }
        return -1;
    }
}
