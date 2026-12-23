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
        JAPANESE,
        CLASSICAL
    }

    /** Source bitflags for candidate consensus scoring. */
    static final int SRC_RADIO = 1;
    static final int SRC_RELATED = 2;
    static final int SRC_PEER_ARTIST = 4;

    static final class SeedProfile {
        final Player.Track seed;
        Scene scene;
        final String primaryArtistNorm;
        final String genre;
        final boolean seedIsVariant;
        /** Normalized names of related artists ("Fans also like" + Watch-Next Similar Artists + Deezer related). */
        final Set<String> peerArtistNames = new LinkedHashSet<>();
        /** Raw display names of related artists (for fallback YTM song lookup when UC... browseIds are sparse). */
        final List<String> peerArtistRawNames = new ArrayList<>();
        /** Browse IDs (UC...) of related artists for 2-hop Spotify-style digging. */
        final List<String> peerArtistIds = new ArrayList<>();
        /** Index into {@link #peerArtistIds} already mined during continuations. */
        int peerCursor;
        /** Index into {@link #peerArtistRawNames} already mined via fallback search. */
        int rawPeerCursor;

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

    /** Canonical popularity anchor returned by public global catalog lookup (e.g. Deezer). */
    static final class CanonicalHint {
        final String title;
        final String artist;
        final String normTitle;
        final String normArtist;
        final int rank;

        CanonicalHint(String title, String artist, int rank) {
            this.title = title == null ? "" : title;
            this.artist = artist == null ? "" : artist;
            this.normTitle = norm(this.title.replaceAll("\\([^)]*\\)|\\[[^]]*]", "").trim());
            this.normArtist = norm(this.artist);
            this.rank = rank;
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
            "study music", "sleep music", "compilation", "continuous", "bgm",
            "반주", "노래방", "커버", "피아노", "오르골", "1시간", "가사", "플레이리스트", "모음",
            "공부할 때", "잠잘 때", "수면", "배경음악", "카페음악",
            "インスト", "カラオケ", "歌ってみた", "弾いてみた"
    };

    /** Classical-only clutter words (never penalizes genuine piano/orchestra/instrumental classical recordings). */
    private static final String[] CLASSICAL_CLUTTER_WORDS = {
            "karaoke", "sped up", "speed up", "slowed", "nightcore", "8d", "bass boosted",
            "1 hour", "1hr", "2 hour", "3 hour", "loop", "music box", "study music", "sleep music",
            "compilation", "continuous", "playlist", "remix", "lofi", "lo-fi", "hip hop", "trap",
            "노래방", "오르골", "1시간", "2시간", "3시간", "플레이리스트", "모음", "공부할 때", "잠잘 때", "수면", "배경음악", "리믹스", "로파이"
    };

    /** Composers, canonical classical performers, and neoclassical pianists (English + Korean). */
    private static final String[] CLASSICAL_NAMES = {
            "satie", "erik satie", "사티", "에릭 사티", "에릭사티",
            "chopin", "쇼팽", "debussy", "드뷔시", "ravel", "라벨", "bach", "바흐",
            "mozart", "모차르트", "beethoven", "베토벤", "rachmaninoff", "rachmaninov", "라흐마니노프",
            "tchaikovsky", "차이코프스키", "vivaldi", "비발디", "liszt", "리스트",
            "schubert", "슈베르트", "schumann", "슈만", "brahms", "브람스",
            "handel", "händel", "헨델", "haydn", "하이든", "mendelssohn", "멘델스존",
            "mahler", "말러", "dvorak", "dvořák", "드보르작", "드보르자크",
            "grieg", "그리그", "elgar", "엘가", "saint-saens", "saint-saëns", "생상스",
            "faure", "fauré", "포레", "prokofiev", "프로코피예프", "shostakovich", "쇼스타코비치",
            "stravinsky", "스트라빈스키", "paganini", "파가니니", "wagner", "바그너",
            "verdi", "베르디", "puccini", "푸치니", "rossini", "로시니", "bizet", "비제",
            "berlioz", "베를리오즈", "sibelius", "시벨리우스", "bartok", "bartók", "바르톡",
            "scriabin", "스크랴빈", "albeniz", "albéniz", "알베니스", "granados", "그라나도스",
            "pachelbel", "파헬벨", "albinoni", "알비노니", "scarlatti", "스카를라티",
            "telemann", "텔레만", "boccherini", "보케리니", "holst", "홀스트", "barber", "바버",
            "gershwin", "거슈윈", "copland", "코플랜드", "piazzolla", "피아졸라",
            "einaudi", "ludovico einaudi", "에이나우디", "yiruma", "이루마",
            "max richter", "막스 리히터", "olafur arnalds", "ólafur arnalds", "올라퍼 아르날즈",
            "nils frahm", "닐스 프람", "yann tiersen", "얀 티르센",
            "ryuichi sakamoto", "사카모토 류이치", "joe hisaishi", "히사이시 조",
            "alexis ffrench", "alexandre tharaud", "pascal roge", "pascal rogé",
            "reinbert de leeuw", "aldo ciccolini", "jean-yves thibaudet", "alice sara ott",
            "seong-jin cho", "조성진", "yunchan lim", "임윤찬", "lang lang", "랑랑",
            "yuja wang", "유자 왕", "martha argerich", "아르헤리치", "glenn gould", "글렌 굴드",
            "horowitz", "호로비츠", "zimerman", "짐머만", "ashkenazy", "아쉬케나지",
            "rubinstein", "루빈스타인", "pollini", "폴리니", "brendel", "브렌델",
            "hilary hahn", "힐러리 한", "yo-yo ma", "요요 마", "perlman", "펄만",
            "karajan", "카라얀", "bernstein", "번스타인", "abbado", "아바도",
            "philharmonic", "symphony orchestra", "chamber orchestra", "string quartet",
            "필하모닉", "교향악단", "오케스트라", "실내악단", "현악 사중주"
    };

    /** Classical musical forms, iconic work titles, and catalogue markers (English + Korean). */
    private static final String[] CLASSICAL_WORKS = {
            "gnossienne", "그노시엔느", "그노시엔", "gymnopedie", "gymnopédie", "짐노페디",
            "nocturne", "녹턴", "야상곡", "etude", "étude", "에튀드", "연습곡",
            "prelude", "prélude", "프렐류드", "전주곡", "sonata", "소나타",
            "concerto", "협주곡", "symphony", "교향곡", "waltz", "valse", "왈츠",
            "ballade", "polonaise", "폴로네이즈", "mazurka", "마주르카",
            "impromptu", "즉흥곡", "rhapsody", "랩소디", "광시곡", "arabesque", "아라베스크",
            "clair de lune", "달빛 소나타", "월광", "reverie", "rêverie", "pavane", "파반느",
            "bolero", "boléro", "볼레로", "canon in d", "캐논 변주곡", "requiem", "레퀴엠",
            "fantasie", "fantasia", "환상곡", "intermezzo", "간주곡", "barcarolle", "뱃노래",
            "berceuse", "serenade", "세레나데", "fugue", "푸가", "toccata", "토카타",
            "partita", "파르티타", "goldberg", "골드베르크", "well-tempered", "평균율",
            "cello suite", "첼로 모음곡", "pathetique", "pathétique", "비창",
            "appassionata", "fur elise", "für elise", "엘리제를 위하여",
            "liebestraum", "사랑의 꿈", "la campanella", "라 캄파넬라",
            "four seasons", "사계", "swan lake", "백조의 호수", "nutcracker", "호두까기",
            "humoresque", "유모레스크", "meditation from thais", "타이스의 명상곡",
            "adagio", "allegro", "andante", "largo", "presto", "moderato", "lento", "vivace",
            "scherzo", "minuet", "미뉴에트", "아다지오", "알레그로", "안단테", "스케르초",
            "op.", "bwv", "kv ", "k. ", "hob.", "rv ", "woo ", "작품번호",
            "단조", "장조", "in c minor", "in d minor", "in e minor", "in f minor", "in g minor",
            "in a minor", "in b minor", "in c major", "in d major", "in e major", "in f major",
            "in g major", "in a major", "in b major", "in c-sharp", "in f-sharp", "in b-flat", "in e-flat",
            "classical", "클래식"
    };

    /** Vocal / lyric / pop indicators that must NEVER sneak into a pure Classical radio playlist. */
    private static final String[] VOCAL_INDICATORS = {
            "feat.", "ft.", "featuring", "vocal", "lyrics", "lyric", "rap", "hip hop", "hip-hop",
            "k-pop", "kpop", "j-pop", "jpop", "pop", "r&b", "trap", "drill", "singing", "singer",
            "ost", "가사", "보컬", "랩", "힙합", "발라드", "노래방"
    };

    /** Korean-to-Latin bridge for common Korean classical searches so YTM US & Deezer return pure studio recordings. */
    private static final String[][] CLASSICAL_KO_MAP = {
            {"그노시엔느", "Erik Satie Gnossienne"},
            {"그노시엔", "Erik Satie Gnossienne"},
            {"짐노페디", "Erik Satie Gymnopedie"},
            {"에릭 사티", "Erik Satie"},
            {"에릭사티", "Erik Satie"},
            {"사티", "Erik Satie"},
            {"쇼팽", "Chopin"},
            {"드뷔시", "Debussy"},
            {"라벨", "Ravel"},
            {"바흐", "Bach"},
            {"베토벤", "Beethoven"},
            {"모차르트", "Mozart"},
            {"라흐마니노프", "Rachmaninoff"},
            {"차이코프스키", "Tchaikovsky"},
            {"비발디", "Vivaldi"},
            {"리스트", "Liszt"},
            {"슈베르트", "Schubert"},
            {"슈만", "Schumann"},
            {"브람스", "Brahms"},
            {"파가니니", "Paganini"},
            {"포레", "Faure"},
            {"생상스", "Saint-Saens"},
            {"에이나우디", "Ludovico Einaudi"},
            {"녹턴", "Nocturne"},
            {"야상곡", "Nocturne"},
            {"에튀드", "Etude"},
            {"전주곡", "Prelude"},
            {"프렐류드", "Prelude"},
            {"소나타", "Sonata"},
            {"협주곡", "Concerto"},
            {"교향곡", "Symphony"},
            {"왈츠", "Waltz"},
            {"월광", "Moonlight Sonata"},
            {"비창", "Pathetique"},
            {"달빛", "Clair de Lune"},
            {"엘리제를 위하여", "Fur Elise"},
            {"사랑의 꿈", "Liebestraum"},
            {"라 캄파넬라", "La Campanella"},
            {"조성진", "Seong-Jin Cho"},
            {"임윤찬", "Yunchan Lim"},
            {"피아노", "Piano"},
            {"1번", "No. 1"},
            {"2번", "No. 2"},
            {"3번", "No. 3"},
            {"4번", "No. 4"},
            {"5번", "No. 5"}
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

    private static boolean containsToken(String low, String token) {
        int idx = low.indexOf(token);
        while (idx >= 0) {
            boolean asciiStart = token.charAt(0) < 128;
            boolean asciiEnd = token.charAt(token.length() - 1) < 128;
            boolean leftOk = !asciiStart || idx == 0 || !Character.isLetterOrDigit(low.charAt(idx - 1));
            int end = idx + token.length();
            boolean rightOk = !asciiEnd || end >= low.length() || !Character.isLetterOrDigit(low.charAt(end));
            if (leftOk && rightOk) return true;
            idx = low.indexOf(token, idx + 1);
        }
        return false;
    }

    /** True when a track or text clearly belongs to Classical / Neoclassical instrumental repertoire. */
    static boolean isClassicalText(String text, String cachedGenre) {
        if (cachedGenre != null && !cachedGenre.isEmpty()) {
            String g = cachedGenre.toLowerCase(Locale.ROOT);
            if (g.contains("classical") || g.contains("baroque") || g.contains("romantic")
                    || g.contains("chamber") || g.contains("orchestral") || g.contains("neoclassical")
                    || g.contains("piano solo") || g.contains("impressionis")) return true;
        }
        if (text == null || text.isEmpty()) return false;
        String low = text.toLowerCase(Locale.ROOT);
        for (String w : CLASSICAL_NAMES) if (containsToken(low, w)) return true;
        for (String w : CLASSICAL_WORKS) if (containsToken(low, w)) return true;
        return false;
    }

    static boolean isClassicalTrack(Player.Track t, String cachedGenre) {
        if (t == null) return false;
        if (hasVocalCue(t, cachedGenre)) return false;
        String combined = (t.name == null ? "" : t.name) + " "
                + (t.artist == null ? "" : t.artist) + " "
                + (t.album == null ? "" : t.album);
        return isClassicalText(combined, cachedGenre);
    }

    /** True when a search query is looking for classical / neoclassical instrumental music (in Korean or English). */
    static boolean isClassicalQuery(String query) {
        return isClassicalText(query, null);
    }

    /** Translates common Korean classical queries (e.g. "그노시엔느 1번") into a clean Latin query for global US catalog lookup. */
    static String classicalLatinQuery(String query) {
        if (query == null || query.trim().isEmpty()) return "";
        String out = query.trim();
        if (!hasHangul(out)) return out;
        for (String[] kv : CLASSICAL_KO_MAP) {
            if (out.contains(kv[0])) out = out.replace(kv[0], " " + kv[1] + " ");
        }
        // Strip leftover Hangul filler words like "노래", "곡", "연주"
        out = out.replaceAll("[\\uAC00-\\uD7A3\\u3130-\\u318F]+", " ").replaceAll("\\s+", " ").trim();
        return out.length() >= 3 ? out : "";
    }

    /** Default classical composer neighbors when YTM/Deezer returns sparse classical peers. */
    static List<String> defaultClassicalPeers(String seedArtistNorm) {
        List<String> base = Arrays.asList(
                "Claude Debussy", "Maurice Ravel", "Frédéric Chopin", "Gabriel Fauré",
                "Erik Satie", "Franz Liszt", "Sergei Rachmaninoff", "Franz Schubert",
                "Johann Sebastian Bach", "Ludovico Einaudi", "Max Richter", "Robert Schumann"
        );
        List<String> out = new ArrayList<>();
        for (String a : base) {
            if (seedArtistNorm == null || !norm(a).contains(seedArtistNorm)) out.add(a);
        }
        return out;
    }

    private static boolean hasVocalCue(Player.Track t, String cachedGenre) {
        if (cachedGenre != null && !cachedGenre.isEmpty()) {
            String g = cachedGenre.toLowerCase(Locale.ROOT);
            if (g.contains("pop") || g.contains("hip hop") || g.contains("hip-hop") || g.contains("rap")
                    || g.contains("r&b") || g.contains("rock") || g.contains("indie") || g.contains("ballad")) {
                return !g.contains("classical");
            }
        }
        if (t == null) return false;
        String low = ((t.name == null ? "" : t.name) + " " + (t.artist == null ? "" : t.artist)).toLowerCase(Locale.ROOT);
        for (String w : VOCAL_INDICATORS) if (containsToken(low, w)) return true;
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
        return hasClutterWord(text, false);
    }

    static boolean hasClutterWord(String text, boolean classicalMode) {
        if (text == null || text.isEmpty()) return false;
        String low = text.toLowerCase(Locale.ROOT);
        String[] dict = classicalMode ? CLASSICAL_CLUTTER_WORDS : CLUTTER_WORDS;
        for (String w : dict) {
            if (containsToken(low, w)) return true;
        }
        return false;
    }

    /** Classifies a track into its primary cultural/musical scene. Classical is checked BEFORE script so Korean-labeled Satie/Chopin stays Classical! */
    static Scene classify(Player.Track t, String cachedGenre) {
        if (t == null) return Scene.WESTERN_GLOBAL;
        if (isClassicalTrack(t, cachedGenre)) {
            return Scene.CLASSICAL;
        }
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
    /** A classical composer, performer or orchestra in title, artist or album (a work's name alone also fits pop songs). */
    static boolean classicalName(Player.Track t) {
        if (t == null) return false;
        String low = (t.name + " " + t.artist + " " + t.album).toLowerCase(Locale.ROOT);
        for (String w : CLASSICAL_NAMES) if (containsToken(low, w)) return true;
        return false;
    }

    /** Two or more of the first five songs found carry a classical name. */
    static boolean mostlyClassical(List<Widgets.Item> found) {
        int n = 0;
        for (int i = 0; i < Math.min(5, found.size()); i++) if (classicalName(found.get(i).track)) n++;
        return n >= 2;
    }

    /**
     * The scene is guessed from names, and Korean artists who write in Latin letters and are not on the list pass for
     * Western ones. The song's own radio tells: when much of it is Korean (or Japanese), so is the song.
     */
    static void correctScene(SeedProfile p, List<Player.Track> radio) {
        if (p == null || radio == null || radio.size() < 8) return;
        if (p.scene == Scene.CLASSICAL) {
            // "Bohemian Rhapsody", 태연 "사계": a classical word in the title of a pop song
            int c = 0;
            for (Player.Track t : radio) if (classicalName(t)) c++;
            if (c >= radio.size() * 0.3) return;
            p.scene = Scene.WESTERN_GLOBAL;
        }
        if (p.scene != Scene.WESTERN_GLOBAL) return;
        int ko = 0, ja = 0;
        for (Player.Track t : radio) {
            if (hasHangul(t.name) || isKoreanArtist(t.artist, null)) ko++;
            else if (hasKana(t.name) || hasKana(t.artist) || isJapaneseArtist(t.artist, null)) ja++;
        }
        if (ko >= radio.size() * 0.4 || hasHangul(p.seed.name)) p.scene = Scene.KOREAN;
        else if (ja >= radio.size() * 0.4) p.scene = Scene.JAPANESE;
    }

    static SeedProfile profileOf(Player.Track seed, String cachedGenre) {
        Scene sc = classify(seed, cachedGenre);
        String pArt = "";
        if (seed != null && seed.artist != null) {
            List<String> parts = YouTubeMusic.splitArtists(seed.artist);
            if (!parts.isEmpty()) pArt = norm(parts.get(0));
        }
        boolean variant = seed != null && hasClutterWord(seed.name, sc == Scene.CLASSICAL);
        return new SeedProfile(seed, sc, pArt, cachedGenre, variant);
    }

    /** True if a peer artist (from "Fans also like" / Deezer) is scene-compatible with the seed before digging into it. */
    static boolean peerCompatible(SeedProfile seed, String artistName, String cachedGenre) {
        if (seed == null || artistName == null || artistName.isEmpty()) return false;
        if (seed.scene == Scene.CLASSICAL) {
            // Only allow classical composers/performers or classical-tagged artists (never vocal pop/K-pop/indie!)
            if (isKoreanArtist(artistName, cachedGenre) && !isClassicalText(artistName, cachedGenre)) return false;
            return isClassicalText(artistName, cachedGenre);
        }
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
     * Negative scores (&lt;= -80) indicate strong scene/style mismatches (e.g. vocal pop in Classical, or K-pop in Western Pop).
     */
    static int score(SeedProfile seed, Candidate c, String candGenre, boolean familiar) {
        Player.Track t = c.track;
        int sc = 0;

        // 1) Scene coherence guard (strict Classical-only guard + Western Pop K-pop/Hangul guard)
        Scene cScene = classify(t, candGenre);
        boolean classicalSeed = seed.scene == Scene.CLASSICAL;
        boolean inPeers = false;
        if (t.artist != null) {
            for (String part : YouTubeMusic.splitArtists(t.artist)) {
                if (seed.peerArtistNames.contains(norm(part))) { inPeers = true; break; }
            }
        }
        if (classicalSeed) {
            if (hasVocalCue(t, candGenre)) {
                sc -= 240; // hard reject vocal/rap/pop/lyrics-heavy songs in Classical radio!
            } else if (cScene == Scene.CLASSICAL) {
                sc += 48;  // strong reward for genuine classical repertoire
            } else if (inPeers && !isKoreanArtist(t.artist, candGenre)) {
                sc += 18;  // classical peer performer/ensemble whose title lacks composer keyword
            } else {
                sc -= 190; // hard reject non-classical songs (indie vocal, K-pop, ballads, etc.)
            }
        } else if (seed.scene == Scene.WESTERN_GLOBAL) {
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

        // 2) Audio quality & clutter filter (karaoke, covers, sped up, 1-hour loops, compilations, shorts)
        if (!seed.seedIsVariant && hasClutterWord(t.name, classicalSeed)) {
            sc -= 95;
        }
        if (t.duration > 0) {
            long seedDur = seed.seed != null ? seed.seed.duration : 0;
            long maxDur = classicalSeed ? 1_200_000L : 600_000L; // classical movements can run up to 20m; block 1-hr mixes
            if (t.duration < 60_000L && (seedDur <= 0 || seedDur >= 80_000L)) sc -= 60;
            else if (t.duration > maxDur && (seedDur <= 0 || seedDur <= maxDur)) sc -= 90;
        }

        // 3) Spotify digging graph signals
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
        // Seed track is already playing as Track #1: avoid playing the exact same artist immediately at Track #2–#3
        if (seed != null && !seed.primaryArtistNorm.isEmpty()) {
            recentArtists.add(seed.primaryArtistNorm);
        }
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

    // ------------------------------------------------------------------ YouTube Music quality & canonical popularity helpers

    /** True when a YTM subtitle clearly marks a video rather than an official audio track ("Video • …", "동영상 • …", "views"). */
    static boolean isVideoSubtitle(String sub) {
        if (sub == null || sub.isEmpty()) return false;
        String low = sub.toLowerCase(Locale.ROOT).trim();
        String first = low.split("•|·")[0].trim();
        if (first.equals("video") || first.equals("동영상") || first.equals("動画")) return true;
        return low.contains("조회수") || low.contains("views") || low.contains("回視聴");
    }

    /**
     * Parses YouTube Music play / view count labels across English, Korean, and Japanese
     * (e.g. {@code "3.5B plays"}, {@code "381M views"}, {@code "재생 1.2억회"}, {@code "조회수 50만회"}, {@code "580K plays"}).
     * Returns {@code -1} when no play/view count is present.
     */
    static long parsePlayCount(String text) {
        if (text == null || text.isEmpty()) return -1L;
        String low = text.toLowerCase(Locale.ROOT);
        if (!low.contains("play") && !low.contains("view") && !low.contains("재생")
                && !low.contains("조회") && !low.contains("視聴") && !low.contains("回")) {
            return -1L;
        }
        // Korean / Japanese units: 억 (1e8), 만/万 (1e4), 천/千 (1e3)
        java.util.regex.Matcher mk = java.util.regex.Pattern.compile("([0-9]+(?:\\.[0-9]+)?)\\s*(억|만|천|万|千)").matcher(text);
        if (mk.find()) {
            try {
                double v = Double.parseDouble(mk.group(1));
                String u = mk.group(2);
                double mul = "억".equals(u) ? 100_000_000.0 : (("만".equals(u) || "万".equals(u)) ? 10_000.0 : 1_000.0);
                return Math.round(v * mul);
            } catch (Exception ignored) {}
        }
        // English suffix: B / M / K
        java.util.regex.Matcher me = java.util.regex.Pattern.compile("([0-9]+(?:\\.[0-9]+)?)\\s*([bmk])\\b").matcher(low);
        if (me.find()) {
            try {
                double v = Double.parseDouble(me.group(1));
                String u = me.group(2);
                double mul = "b".equals(u) ? 1_000_000_000.0 : ("m".equals(u) ? 1_000_000.0 : 1_000.0);
                return Math.round(v * mul);
            } catch (Exception ignored) {}
        }
        // Plain number before plays/views/회
        java.util.regex.Matcher mp = java.util.regex.Pattern.compile("([0-9][0-9,]*)\\s*(?:plays?|views?|회)").matcher(low);
        if (mp.find()) {
            try { return Long.parseLong(mp.group(1).replace(",", "")); } catch (Exception ignored) {}
        }
        return -1L;
    }

    private static String httpGetQuick(String urlStr, int timeoutMs) {
        java.net.HttpURLConnection conn = null;
        try {
            conn = (java.net.HttpURLConnection) new java.net.URL(urlStr).openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "NowAndThen/1.0");
            if (conn.getResponseCode() != 200) return null;
            try (java.io.InputStream is = conn.getInputStream();
                 java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream()) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                return bos.toString("UTF-8");
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * Fast optional global popularity cross-check via Deezer's free public search API (900ms cap, no API key).
     * Gives canonical {@code (title, artist, rank)} anchors so YouTube Music search ranking immediately identifies
     * the real famous studio track above covers, choreography videos, and obscure bedroom uploads.
     */
    static List<CanonicalHint> fetchCanonicalHintsSync(String query) {
        List<CanonicalHint> out = new ArrayList<>();
        if (query == null || query.trim().length() < 2) return out;
        boolean classicalQ = isClassicalQuery(query);
        String effectiveQ = query.trim();
        if (classicalQ && hasHangul(effectiveQ)) {
            String latin = classicalLatinQuery(effectiveQ);
            if (!latin.isEmpty()) effectiveQ = latin;
        }
        // Skip pure Hangul non-classical queries where Deezer's Korean metadata is sparse
        if (hasHangul(effectiveQ) && !effectiveQ.matches(".*[A-Za-z]{2,}.*")) return out;
        try {
            String raw = httpGetQuick("https://api.deezer.com/search?limit=8&q=" + Spotify.enc(effectiveQ), 900);
            if (raw == null || raw.isEmpty()) return out;
            org.json.JSONObject root = new org.json.JSONObject(raw);
            org.json.JSONArray data = root.optJSONArray("data");
            if (data == null) return out;
            boolean qHasClutter = hasClutterWord(effectiveQ, classicalQ);
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < data.length(); i++) {
                org.json.JSONObject it = data.optJSONObject(i);
                if (it == null) continue;
                int rank = it.optInt("rank", 0);
                if (rank < (classicalQ ? 120_000 : 220_000)) continue;
                String title = it.optString("title", "").trim();
                org.json.JSONObject ar = it.optJSONObject("artist");
                String artist = ar == null ? "" : ar.optString("name", "").trim();
                if (title.isEmpty() || artist.isEmpty()) continue;
                if (!qHasClutter && hasClutterWord(title, classicalQ)) continue;
                CanonicalHint h = new CanonicalHint(title, artist, rank);
                String key = h.normTitle + "|" + h.normArtist;
                if (seen.add(key)) out.add(h);
                if (out.size() >= 5) break;
            }
            out.sort((a, b) -> Integer.compare(b.rank, a.rank));
        } catch (Throwable ignored) {}
        return out;
    }

    /**
     * Fetches up to 8 sonically related peer artist names from Deezer's public artist graph (1.1s cap, no key).
     * Works across Global Pop/Rock/Indie/Electronic as well as K-pop, K-indie (e.g. Silica Gel), and J-pop.
     */
    static List<String> fetchDeezerRelatedArtistsSync(String artistName) {
        List<String> out = new ArrayList<>();
        if (artistName == null || artistName.trim().length() < 2) return out;
        try {
            String raw = httpGetQuick("https://api.deezer.com/search/artist?limit=1&q=" + Spotify.enc(artistName.trim()), 1000);
            if (raw == null || raw.isEmpty()) return out;
            org.json.JSONArray data = new org.json.JSONObject(raw).optJSONArray("data");
            if (data == null || data.length() == 0) return out;
            org.json.JSONObject a0 = data.optJSONObject(0);
            long aid = a0 == null ? 0 : a0.optLong("id", 0);
            if (aid <= 0) return out;
            String relRaw = httpGetQuick("https://api.deezer.com/artist/" + aid + "/related?limit=10", 1100);
            if (relRaw == null || relRaw.isEmpty()) return out;
            org.json.JSONArray rel = new org.json.JSONObject(relRaw).optJSONArray("data");
            if (rel == null) return out;
            String wantNorm = norm(artistName);
            for (int i = 0; i < rel.length(); i++) {
                org.json.JSONObject r = rel.optJSONObject(i);
                String nm = r == null ? "" : r.optString("name", "").trim();
                if (!nm.isEmpty() && !norm(nm).equals(wantNorm)) out.add(nm);
                if (out.size() >= 8) break;
            }
        } catch (Throwable ignored) {}
        return out;
    }
}
