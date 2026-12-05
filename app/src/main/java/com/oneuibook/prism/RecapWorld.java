package com.oneuibook.prism;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Global listening geography & anti-template spatial visualizations for the Recap:
 * <ul>
 *   <li>{@link #resolveCountry}: resolves ISO-2 country codes from MusicBrainz cache, script/scene detectors,
 *       genre hints, and a curated global artist atlas.</li>
 *   <li>{@link WorldMapView}: stylized dot-matrix world atlas with animated curved flight-path arcs and proportional
 *       pulsing beacons for every country you listened to.</li>
 *   <li>{@link ArtistConstellation}: orbital constellation layout for Top Artists (breaks out of vertical lists).</li>
 *   <li>{@link SkyArcView}: 24-hour dawn-to-midnight horizon sky curve for Peak Hour.</li>
 * </ul>
 */
final class RecapWorld {
    private RecapWorld() {}

    static final class CountryMeta {
        final String code;
        final String koName;
        final String flag;
        final float lon; // -180 .. +180
        final float lat; // -60 .. +78
        final int color;

        CountryMeta(String code, String koName, String flag, float lon, float lat, int color) {
            this.code = code;
            this.koName = koName;
            this.flag = flag;
            this.lon = lon;
            this.lat = lat;
            this.color = color;
        }
    }

    private static final Map<String, CountryMeta> COUNTRIES = new HashMap<>();
    private static final Map<String, String> GLOBAL_ARTISTS = new HashMap<>();

    static {
        addCountry("KR", "대한민국", "\uD83C\uDDF0\uD83C\uDDF7", 127.0f, 37.5f, 0xFF38BDF8);
        addCountry("US", "미국", "\uD83C\uDDFA\uD83C\uDDF8", -98.0f, 39.5f, 0xFFDCF888);
        addCountry("GB", "영국", "\uD83C\uDDEC\uD83C\uDDE7", -2.0f, 54.0f, 0xFFFF88B8);
        addCountry("JP", "일본", "\uD83C\uDDEF\uD83C\uDDF5", 139.7f, 35.7f, 0xFFFFAD87);
        addCountry("CA", "캐나다", "\uD83C\uDDE8\uD83C\uDDE6", -106.0f, 56.0f, 0xFFA6A6FF);
        addCountry("AU", "호주", "\uD83C\uDDE6\uD83C\uDDFA", 134.0f, -25.0f, 0xFF6EE7B7);
        addCountry("FR", "프랑스", "\uD83C\uDDEB\uD83C\uDDF7", 2.3f, 46.5f, 0xFFFDE68A);
        addCountry("SE", "스웨덴", "\uD83C\uDDF8\uD83C\uDDEA", 16.0f, 62.0f, 0xFF7DD3FC);
        addCountry("DE", "독일", "\uD83C\uDDE9\uD83C\uDDEA", 10.4f, 51.1f, 0xFFF5B841);
        addCountry("ES", "스페인", "\uD83C\uDDEA\uD83C\uDDF8", -3.7f, 40.4f, 0xFFFF4D2E);
        addCountry("IT", "이탈리아", "\uD83C\uDDEE\uD83C\uDDF9", 12.6f, 42.8f, 0xFF34D399);
        addCountry("NL", "네덜란드", "\uD83C\uDDF3\uD83C\uDDF1", 5.3f, 52.1f, 0xFFFB923C);
        addCountry("NO", "노르웨이", "\uD83C\uDDF3\uD83C\uDDF4", 8.5f, 61.5f, 0xFF60A5FA);
        addCountry("IE", "아일랜드", "\uD83C\uDDEE\uD83C\uDDEA", -8.2f, 53.4f, 0xFF4ADE80);
        addCountry("NZ", "뉴질랜드", "\uD83C\uDDF3\uD83C\uDDFF", 174.0f, -41.0f, 0xFF2DD4BF);
        addCountry("BE", "벨기에", "\uD83C\uDDE7\uD83C\uDDEA", 4.5f, 50.8f, 0xFFFACC15);
        addCountry("IS", "아이슬란드", "\uD83C\uDDEE\uD83C\uDDF8", -19.0f, 64.9f, 0xFF93C5FD);
        addCountry("DK", "덴마크", "\uD83C\uDDE9\uD83C\uDDF0", 9.5f, 56.2f, 0xFFF472B6);
        addCountry("FI", "핀란드", "\uD83C\uDDEB\uD83C\uDDEE", 25.7f, 61.9f, 0xFFBAE6FD);
        addCountry("PR", "푸에르토리코", "\uD83C\uDDF5\uD83C\uDDF7", -66.5f, 18.2f, 0xFFFB7185);
        addCountry("CO", "콜롬비아", "\uD83C\uDDE8\uD83C\uDDF4", -74.0f, 4.6f, 0xFFFBBF24);
        addCountry("BR", "브라질", "\uD83C\uDDE7\uD83C\uDDF7", -51.9f, -14.2f, 0xFF22C55E);
        addCountry("MX", "멕시코", "\uD83C\uDDF2\uD83C\uDDFD", -102.5f, 23.6f, 0xFF10B981);
        addCountry("AR", "아르헨티나", "\uD83C\uDDE6\uD83C\uDDF7", -63.6f, -38.4f, 0xFF7DD3FC);
        addCountry("BB", "바베이도스", "\uD83C\uDDE7\uD83C\uDDE7", -59.5f, 13.2f, 0xFFFDE047);
        addCountry("JM", "자메이카", "\uD83C\uDDEF\uD83C\uDDF2", -77.3f, 18.1f, 0xFF84CC16);
        addCountry("TW", "대만", "\uD83C\uDDF9\uD83C\uDDFC", 121.0f, 23.7f, 0xFFF472B6);
        addCountry("HK", "홍콩", "\uD83C\uDDED\uD83C\uDDF0", 114.2f, 22.3f, 0xFFFB7185);
        addCountry("CN", "중국", "\uD83C\uDDE8\uD83C\uDDF3", 104.2f, 35.8f, 0xFFF87171);
        addCountry("ID", "인도네시아", "\uD83C\uDDEE\uD83C\uDDE9", 113.9f, -0.8f, 0xFFFB923C);
        addCountry("TH", "태국", "\uD83C\uDDF9\uD83C\uDDED", 100.5f, 15.8f, 0xFFA78BFA);
        addCountry("PH", "필리핀", "\uD83C\uDDF5\uD83C\uDDED", 121.8f, 12.9f, 0xFF38BDF8);
        addCountry("IN", "인도", "\uD83C\uDDEE\uD83C\uDDF3", 78.9f, 20.6f, 0xFFF59E0B);
        addCountry("NG", "나이지리아", "\uD83C\uDDF3\uD83C\uDDEC", 8.7f, 9.1f, 0xFF34D399);
        addCountry("ZA", "남아공", "\uD83C\uDDFF\uD83C\uDDE6", 24.0f, -29.0f, 0xFFFACC15);

        // Curated offline global artist atlas (instant accuracy before MusicBrainz background lookup finishes)
        putArtists("US",
                "taylorswift", "billieeilish", "sabrinacarpenter", "brunomars", "kendricklamar", "sza", "frankocean",
                "kanyewest", "ye", "travisscott", "tylerthecreator", "arianagrande", "oliviarodrigo", "lanadelrey",
                "chappellroan", "ladygaga", "beyonce", "beyoncé", "postmalone", "dojacat", "nirvana", "linkinpark",
                "greenday", "metallica", "eminem", "2pac", "michaeljackson", "prince", "steviewonder", "fleetwoodmac",
                "clairo", "phoebebridgers", "mitski", "keshi", "omarapollo", "stevelacy", "kaliuchis", "brentfaiyaz",
                "danielcaesar", "khalid", "lauv", "jeremyzucker", "lany", "theneighbourhood", "cigarettesaftersex",
                "fosterthepeople", "mgmt", "thestrokes", "interpol", "weezer", "redhotchilipeppers", "foofighters",
                "imaginedragons", "onerepublic", "maroon5", "charlieputh", "bensonboone", "teddySwims", "teddyswims",
                "gracieabrams", "conangray", "sombr", "alexwarren", "doechii", "playboicarti", "future", "metroboomin",
                "liluzi", "liluzivert", "21savage", "jcole", "asaprocky", "macmiller", "kidcudi", "childishgambino",
                "andersonpaak", "silksonic", "khruangbin", "boniver", "sufjanstevens", "johnmayer", "aliciakeys",
                "usher", "chrisbrown", "ne-yo", "neyo", "katyperry", "mileycyrus", "selenagomez", "demilovato",
                "halsey", "camila", "camilacabello", "megan", "megantheestallion", "cardib", "nickiminaj",
                "paramore", "mychemicalromance", "falloutboy", "panicatthedisco", "twentyonepilots", "blink182",
                "thekillers", "vampireweekend", "themarías", "themarias", "menitrust", "beabadoobee", "fayewebster",
                "tvgirl", "d4vd", "dominicfike", "sierraferrell", "zachbryan", "morganwallen", "noahkahan",
                "skrillex", "porterrobinson", "madeon", "illenium", "odesza", "marshmello", "thechainsmokers");
        putArtists("GB",
                "dualipa", "adele", "coldplay", "radiohead", "arcticmonkeys", "edsheeran", "harrystyles", "charlixcx",
                "pinkpantheress", "oasis", "queen", "thebeatles", "samsmith", "gorillaz", "blur", "eltonjohn",
                "amywinehouse", "fredagain", "disclosure", "the1975", "thesmiths", "thecure", "joydivision",
                "neworder", "depechemode", "pinkfloyd", "ledzeppelin", "therollingstones", "davidbowie", "muse",
                "florenceandthemachine", "jamesblake", "fkatwigs", "raye", "centralcee", "stormzy", "littlemix",
                "onedirection", "zayn", "niallhoran", "louis", "calvinharris", "cleanbandit", "elliegoulding",
                "jessieJ", "jessiej", "jorjasmith", "oliviadean", "cleosol", "sault", "glassanimals", "altj",
                "kingkrule", "wetleg", "idles", "bmth", "bringmethehorizon", "sleepToken", "sleeptoken",
                "bastille", "honne", "prep", "jungle", "overmono", "fourtet", "bicep", "aphextwin", "massiveattack",
                "portishead", "bonobo", "rexorangecounty", "beabadoobee", "lolaYoung", "lolayoung");
        putArtists("CA",
                "theweeknd", "drake", "justinbieber", "shawnmendes", "avrillavigne", "tatemcrae", "carlyraejepsen",
                "celinedion", "michaelbuble", "alessiacara", "macdemarco", "kaytranada", "danielcaesar",
                "partynextdoor", "torylanez", "nav", "grimes", "alvvays", "menitrust", "arcadefire", "metric",
                "deadmau5", "bbno$", "bbno", "jessieReyez", "jessiereyez", "badbadnotgood", "charlottecardin");
        putArtists("AU",
                "tameimpala", "troyesivan", "sia", "acdc", "kylieminogue", "flume", "thekidlaroi", "empireofthesun",
                "rufus", "rüfüsdusol", "rufusduSol", "rufusdusol", "parcels", "domdolla", "fisher", "vancejoy",
                "gotye", "5secondsofsummer", "5sos", "deanlewis", "kinggizzard", "hiatuskaiyote", "chetFaker", "chetfaker");
        putArtists("FR",
                "daftpunk", "phoenix", "justice", "ayanakamura", "indila", "air", "m83", "limperatrice", "l'impératrice",
                "davidguetta", "djsnake", "kungs", "petitbiscuit", "fkj", "christineandthequeens", "angele", "angèle",
                "pomme", "zaz", "edithpiaf", "sergegainsbourg", "gesaffelstein", "kavinsky", "madeon", "frenchkiwiJuice");
        putArtists("SE",
                "abba", "avicii", "zaralarsson", "robyn", "swedishhousemafia", "bladee", "yunglean", "ghost",
                "tovelo", "alesso", "galantis", "lykkeli", "thecardigans", "roxette", "aceofbase", "opeth", "dirtyloops");
        putArtists("DE",
                "rammstein", "zedd", "hanszimmer", "robinSchulz", "robinschulz", "paulKalkbrenner", "paulkalkbrenner",
                "scorpions", "kraftwerk", "milkyChance", "milkychance", "kimpetras", "ninaChuba", "ninachuba");
        putArtists("NO",
                "alanwalker", "kygo", "aurora", "aha", "sigrid", "girlinred", "royskopp", "röyksopp", "boyPablo", "boypablo");
        putArtists("NL",
                "martingarrix", "tiesto", "tiësto", "arminvanbuuren", "afrojack", "hardwell", "nickyromero", "donDiablo", "dondiablo");
        putArtists("IE",
                "u2", "hozier", "thecranberries", "sineadoconnor", "fontainesdc", "eny", "enya", "westlife", "thescript");
        putArtists("NZ",
                "lorde", "benee", "kimbra", "crowdedhouse", "unknownmortalorchestra");
        putArtists("IS",
                "laufey", "bjork", "björk", "sigurros", "sigurrós", "ofmonstersandmen");
        putArtists("BE",
                "stromae", "lostfrequencies", "dimitrivegas", "charlottedewitte", "angèle");
        putArtists("ES",
                "rosalia", "rosalía", "enriqueiglesias", "ctangana", "quevedo", "aitana");
        putArtists("IT",
                "maneskin", "måneskin", "laurapausini", "andreaBocelli", "andreabocelli", "ludovicoeinaudi", "meduza");
        putArtists("PR",
                "badbunny", "daddyyankee", "rauwaljeandro", "rauwalejandro", "ozuna", "myketowers", "luisfonsi", "residente");
        putArtists("CO",
                "shakira", "karolg", "jbalvin", "maluma", "feid", "camilo", "sebastianyatra", "manuelturizo");
        putArtists("MX",
                "pesopluma", "natanaelcano", "natalialafourcade", "luisMiguel", "luismiguel", "mana", "maná");
        putArtists("BR",
                "anitta", "antoniocarlosjobim", "tomjobim", "joaogilberto", "caetanoveloso", "alok", "seujorge");
        putArtists("AR",
                "bizarrap", "duki", "nickinicole", "mariabecerra", "tini", "sodastereo");
        putArtists("BB", "rihanna");
        putArtists("JM", "bobmarley", "bobmarleyandthewailers", "seanpaul");
        putArtists("TW", "jaychou", "jolinTsai", "jolintsai", "mayday", "ericchou", "a-lin", "alin", "sunsetrollercoaster", "decaJoins", "decajoins");
        putArtists("HK", "easonchan", "gem", "g.e.m.", "beyond", "lesliecheung", "fayewong");
        putArtists("ID", "niki", "richbrian", "stephaniepoetri", "tulus");
        putArtists("NG", "burnaboy", "wizkid", "rema", "tems", "davido", "ayrastarr", "asake");
        putArtists("ZA", "tyla", "blackcoffee", "dieantwoord");
        putArtists("JP", "joji", "nujabes", "ryuichisakamoto", "joehisaishi", "tatsuroyamashita", "mariyatakeuchi", "mikiMatsubara", "mikimatsubara", "lamp", "ichikoaoba", "fujiiKaze");
    }

    private static void addCountry(String code, String ko, String flag, float lon, float lat, int color) {
        COUNTRIES.put(code, new CountryMeta(code, ko, flag, lon, lat, color));
    }

    private static void putArtists(String code, String... names) {
        for (String n : names) GLOBAL_ARTISTS.put(RadioDigging.norm(n), code);
    }

    static CountryMeta metaOf(String code) {
        if (code == null || code.isEmpty()) return null;
        String c = code.trim().toUpperCase(Locale.ROOT);
        if ("UK".equals(c)) c = "GB";
        CountryMeta m = COUNTRIES.get(c);
        if (m != null) return m;
        // Dynamic fallback for any valid ISO-2 code returned by MusicBrainz
        if (c.length() == 2 && Character.isLetter(c.charAt(0)) && Character.isLetter(c.charAt(1))) {
            String ko = new Locale("", c).getDisplayCountry(Locale.KOREAN);
            if (ko == null || ko.isEmpty()) ko = c;
            String flag = flagFromIso(c);
            return new CountryMeta(c, ko, flag, 12f, 20f, 0xFFA6A6FF);
        }
        return null;
    }

    private static String flagFromIso(String iso2) {
        int a = 0x1F1E6 + (iso2.charAt(0) - 'A');
        int b = 0x1F1E6 + (iso2.charAt(1) - 'A');
        return new String(Character.toChars(a)) + new String(Character.toChars(b));
    }

    /**
     * Resolves an artist/track to its ISO-2 country code ("KR", "US", "GB", "JP", "CA", "FR", ...),
     * or {@code null} if genuinely unknown.
     */
    static String resolveCountry(String artist, String title, String cachedCountry, String cachedGenre) {
        if (cachedCountry != null && cachedCountry.trim().length() == 2) {
            String c = cachedCountry.trim().toUpperCase(Locale.ROOT);
            return "UK".equals(c) ? "GB" : c;
        }
        if (artist != null && !artist.isEmpty()) {
            // Check exact/primary artist in our fast global atlas first (so e.g. Joji -> JP, Dua Lipa -> GB, The Weeknd -> CA)
            for (String part : YouTubeMusic.splitArtists(artist)) {
                String np = RadioDigging.norm(part);
                if (np.isEmpty()) continue;
                String hit = GLOBAL_ARTISTS.get(np);
                if (hit != null) return hit;
            }
        }
        if (RadioDigging.hasHangul(artist) || RadioDigging.hasHangul(title) || RadioDigging.isKoreanArtist(artist, cachedGenre)) {
            return "KR";
        }
        if (RadioDigging.hasKana(artist) || RadioDigging.hasKana(title) || RadioDigging.isJapaneseArtist(artist, cachedGenre)) {
            return "JP";
        }
        if (cachedGenre != null && !cachedGenre.isEmpty()) {
            String g = cachedGenre.toLowerCase(Locale.ROOT);
            if (g.contains("k-pop") || g.contains("korean") || g.contains("trot")) return "KR";
            if (g.contains("j-pop") || g.contains("j-rock") || g.contains("anime") || g.contains("city pop")) return "JP";
            if (g.contains("britpop") || g.contains("uk ") || g.contains("grime")) return "GB";
            if (g.contains("french") || g.contains("chanson")) return "FR";
            if (g.contains("reggaeton") || g.contains("latin")) return "PR";
            if (g.contains("bossa") || g.contains("mpb") || g.contains("samba")) return "BR";
            if (g.contains("afrobeat")) return "NG";
            if (g.contains("mandopop")) return "TW";
            if (g.contains("cantopop")) return "HK";
            if (g.contains("bollywood")) return "IN";
        }
        if (RadioDigging.hasCjk(title) && !RadioDigging.hasHangul(title) && !RadioDigging.hasKana(title)) {
            return "TW";
        }
        return null;
    }

    // ------------------------------------------------------------------ Stylized Dot-Matrix World Atlas + Flight Arcs

    /**
     * Simplified continent polygons in (lon, lat) degrees for crisp editorial dot-matrix world cartography.
     * Each polygon is {lon0, lat0, lon1, lat1, ...}.
     */
    private static final float[][] LAND_POLYS = {
            // North America
            {-165, 65, -140, 70, -105, 70, -78, 62, -55, 52, -68, 43, -80, 26, -90, 20, -105, 20, -118, 32, -125, 48, -148, 60},
            // Greenland
            {-52, 60, -42, 61, -20, 72, -32, 81, -55, 78, -58, 68},
            // South America
            {-80, 10, -62, 10, -50, 1, -35, -8, -40, -23, -55, -36, -68, -54, -74, -44, -72, -18, -81, -5},
            // Europe (incl. Scandinavia)
            {-10, 36, 3, 43, -5, 48, 8, 54, 5, 60, 14, 68, 28, 70, 38, 66, 40, 48, 28, 41, 16, 40, 8, 44, -2, 36},
            // UK & Ireland
            {-10, 51, -6, 55, -2, 58, 2, 53, -1, 50, -6, 50},
            // Africa
            {-17, 15, -6, 35, 10, 37, 32, 31, 43, 12, 51, 11, 40, -10, 33, -26, 20, -35, 13, -18, 8, 4, -8, 5},
            // Eurasia / Asia
            {36, 46, 55, 66, 95, 72, 138, 68, 165, 62, 142, 46, 130, 38, 122, 30, 118, 22, 106, 10, 98, 16, 80, 8, 68, 24, 52, 24, 38, 36},
            // Korean Peninsula + Japan
            {125, 39, 130, 39, 130, 34, 126, 34},
            {130, 32, 136, 34, 141, 36, 145, 44, 141, 45, 138, 38, 130, 34},
            // SE Asia / Indonesia
            {95, 5, 106, -6, 120, -8, 132, -5, 125, 2, 108, 2},
            // Australia
            {114, -22, 130, -12, 143, -11, 153, -26, 148, -38, 136, -35, 115, -34},
            // New Zealand
            {167, -46, 174, -41, 178, -37, 173, -36, 169, -43}
    };

    private static boolean pointInPoly(float x, float y, float[] poly) {
        boolean in = false;
        int n = poly.length / 2;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            float xi = poly[i * 2], yi = poly[i * 2 + 1];
            float xj = poly[j * 2], yj = poly[j * 2 + 1];
            boolean intersect = ((yi > y) != (yj > y)) && (x < (xj - xi) * (y - yi) / (yj - yi + 0.0001f) + xi);
            if (intersect) in = !in;
        }
        return in;
    }

    private static boolean isLand(float lon, float lat) {
        for (float[] poly : LAND_POLYS) if (pointInPoly(lon, lat, poly)) return true;
        return false;
    }

    /**
     * Animated stylized dot-matrix world map showing your listening footprint across the globe,
     * with curved flight-path arcs and pulsing beacons proportional to listening share.
     */
    static final class WorldMapView extends View {
        private final List<RecapStats.Rank> countries;
        private final long totalMs;
        private final int theme;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arcPath = new Path();
        private final PathMeasure pm = new PathMeasure();
        private final float[] pos = new float[2];
        private final RectF pill = new RectF();
        private final long born = android.os.SystemClock.uptimeMillis();
        private float[] landDots; // cached normalized [u0, v0, u1, v1, ...]
        long at = -1;

        WorldMapView(Context c, List<RecapStats.Rank> countries, long totalMs, int theme) {
            super(c);
            this.countries = countries == null ? new ArrayList<>() : countries;
            this.totalMs = Math.max(1L, totalMs);
            this.theme = theme;
            tp.setTypeface(theme == RecapThemes.VINYL ? Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    : (theme == RecapThemes.WRAPPED ? RecapThemes.fontGeo(c) : Ui.bold));
            tp.setTextAlign(Paint.Align.CENTER);
            buildLandGrid();
        }

        private void buildLandGrid() {
            List<Float> pts = new ArrayList<>(1200);
            for (float lat = -52f; lat <= 74f; lat += 4.5f) {
                for (float lon = -168f; lon <= 176f; lon += 4.5f) {
                    if (isLand(lon, lat)) {
                        pts.add(lonToU(lon));
                        pts.add(latToV(lat));
                    }
                }
            }
            landDots = new float[pts.size()];
            for (int i = 0; i < pts.size(); i++) landDots[i] = pts.get(i);
        }

        private static float lonToU(float lon) { return (lon + 174f) / 356f; }
        private static float latToV(float lat) { return (78f - lat) / 136f; }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float t = (at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born) / 1000f;
            float padX = Ui.dpf(10), padY = Ui.dpf(10);
            float mw = w - padX * 2, mh = h - padY * 2;

            boolean wrapped = theme == RecapThemes.WRAPPED;
            boolean vinyl = theme == RecapThemes.VINYL;
            boolean scrap = theme == RecapThemes.SCRAPBOOK;

            // 1) Crisp map frame + subtle lat/lon graticule
            float rad = Ui.dpf(wrapped ? 10 : 20);
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(wrapped ? 0xFF101118 : (vinyl ? 0xCC1A1510 : (scrap ? 0xB811162A : 0xC40B0E18)));
            pill.set(0, 0, w, h);
            cv.drawRoundRect(pill, rad, rad, p);

            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(0.75f));
            p.setColor(vinyl ? 0x1CF5B841 : (wrapped ? 0x22C8FF2E : 0x18FFFFFF));
            for (int r = 1; r <= 3; r++) {
                float y = padY + mh * (r / 4f);
                cv.drawLine(padX, y, w - padX, y, p);
            }
            for (int c = 1; c <= 5; c++) {
                float x = padX + mw * (c / 6f);
                cv.drawLine(x, padY, x, h - padY, p);
            }

            // 2) Dot-matrix continents
            p.setStyle(Paint.Style.FILL);
            p.setColor(vinyl ? 0x45F5EFE6 : (wrapped ? 0x44C8FF2E : (scrap ? 0x42FDE68A : 0x447DD3FC)));
            float dotR = Math.max(Ui.dpf(1.05f), Math.min(Ui.dpf(1.8f), mw / 210f));
            for (int i = 0; i + 1 < landDots.length; i += 2) {
                cv.drawCircle(padX + landDots[i] * mw, padY + landDots[i + 1] * mh, dotR, p);
            }

            // 3) Curved flight-path arcs from primary hub to every top country
            int show = Math.min(6, countries.size());
            if (show == 0) return;
            CountryMeta hub = metaOf(countries.get(0).key);
            if (hub == null) hub = metaOf("KR");
            float hx = padX + lonToU(hub.lon) * mw;
            float hy = padY + latToV(hub.lat) * mh;

            for (int i = 1; i < show; i++) {
                CountryMeta cm = metaOf(countries.get(i).key);
                if (cm == null) continue;
                float tx = padX + lonToU(cm.lon) * mw;
                float ty = padY + latToV(cm.lat) * mh;
                float midX = (hx + tx) * 0.5f;
                float dist = (float) Math.hypot(tx - hx, ty - hy);
                float midY = Math.min(hy, ty) - Math.min(mh * 0.34f, dist * 0.28f);

                arcPath.reset();
                arcPath.moveTo(hx, hy);
                arcPath.quadTo(midX, midY, tx, ty);

                int arcCol = vinyl ? RecapThemes.AMBER : (wrapped ? (i % 2 == 1 ? RecapThemes.PINK : RecapThemes.LIME) : cm.color);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(1.6f));
                p.setColor(Ui.alpha(arcCol, 0.58f));
                cv.drawPath(arcPath, p);

                // Animated traveling signal pulse along the curved flight path
                pm.setPath(arcPath, false);
                float len = pm.getLength();
                if (len > 4f) {
                    float frac = ((t * 0.42f) + i * 0.23f) % 1f;
                    if (pm.getPosTan(len * frac, pos, null)) {
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(Ui.alpha(arcCol, 0.35f));
                        cv.drawCircle(pos[0], pos[1], Ui.dpf(5.5f), p);
                        p.setColor(0xFFFFFFFF);
                        cv.drawCircle(pos[0], pos[1], Ui.dpf(2.4f), p);
                    }
                }
            }

            // 4) Pulsing proportional beacons + top-4 crisp percentage callout badges
            List<RectF> placedLabels = new ArrayList<>();
            for (int i = show - 1; i >= 0; i--) {
                RecapStats.Rank rk = countries.get(i);
                CountryMeta cm = metaOf(rk.key);
                if (cm == null) continue;
                float bx = padX + lonToU(cm.lon) * mw;
                float by = padY + latToV(cm.lat) * mh;
                float share = Math.max(0.02f, Math.min(1f, rk.ms / (float) totalMs));
                int col = vinyl ? (i == 0 ? RecapThemes.AMBER : RecapThemes.TERRA)
                        : (wrapped ? (i == 0 ? RecapThemes.LIME : (i == 1 ? RecapThemes.PINK : RecapThemes.YELLOW)) : cm.color);

                float pulse = 0.7f + 0.3f * (float) Math.sin(t * 3.0f - i * 0.8f);
                float coreR = Ui.dpf(3.6f + 4.4f * (float) Math.sqrt(share));
                // Soft outer beacon glow
                p.setStyle(Paint.Style.FILL);
                p.setColor(Ui.alpha(col, 0.24f * pulse));
                cv.drawCircle(bx, by, coreR * 2.4f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(1.2f));
                p.setColor(Ui.alpha(col, 0.75f));
                cv.drawCircle(bx, by, coreR * 1.45f, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(col);
                cv.drawCircle(bx, by, coreR, p);
                p.setColor(0xFFFFFFFF);
                cv.drawCircle(bx, by, coreR * 0.38f, p);

                if (i < 4) {
                    int pct = Math.max(1, Math.round(share * 100f));
                    String tag = cm.code + " " + pct + "%";
                    tp.setTextSize(Ui.dpf(i == 0 ? 11f : 9.8f));
                    float tw = tp.measureText(tag) + Ui.dpf(12);
                    float th = Ui.dpf(18);
                    float lx = Math.max(padX + tw * 0.5f, Math.min(w - padX - tw * 0.5f, bx));
                    float ly = by - coreR - th * 0.7f - Ui.dpf(4);
                    if (ly - th * 0.5f < padY) ly = by + coreR + th * 0.7f + Ui.dpf(4);
                    RectF box = new RectF(lx - tw * 0.5f, ly - th * 0.5f, lx + tw * 0.5f, ly + th * 0.5f);
                    for (RectF prev : placedLabels) {
                        if (RectF.intersects(box, prev)) {
                            box.offset(0, th + Ui.dpf(4));
                        }
                    }
                    if (box.bottom <= h - padY) {
                        placedLabels.add(box);
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(0xE00B0D16);
                        cv.drawRoundRect(box, Ui.dpf(9), Ui.dpf(9), p);
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(Ui.dpf(1));
                        p.setColor(Ui.alpha(col, 0.85f));
                        cv.drawRoundRect(box, Ui.dpf(9), Ui.dpf(9), p);
                        tp.setColor(col);
                        cv.drawText(tag, box.centerX(), box.centerY() + Ui.dpf(3.6f), tp);
                    }
                }
            }

            // Crisp border rim around the whole atlas
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(wrapped ? 2f : 1.2f));
            p.setColor(wrapped ? RecapThemes.LIME : (vinyl ? 0x55F5B841 : 0x557DD3FC));
            pill.set(1, 1, w - 1, h - 1);
            cv.drawRoundRect(pill, rad, rad, p);

            if (at < 0) postInvalidateDelayed(33);
        }
    }

    // ------------------------------------------------------------------ Anti-Template Spatial View: ArtistConstellation

    /**
     * Orbital solar-system visualization for Top Artists: #1 pulses at center while #2–#6 orbit on tilted rings
     * with connecting telemetry lines and glowing share badges.
     */
    static final class ArtistConstellation extends View {
        private final List<RecapStats.Rank> artists;
        private final long totalMs;
        private final int accent;
        private final boolean vinyl;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        ArtistConstellation(Context c, List<RecapStats.Rank> artists, long totalMs, int accent, boolean vinyl) {
            super(c);
            this.artists = artists == null ? new ArrayList<>() : artists;
            this.totalMs = Math.max(1L, totalMs);
            this.accent = accent;
            this.vinyl = vinyl;
            tp.setTypeface(vinyl ? RecapThemes.fontSerif(c) : RecapThemes.fontHeavy(c));
            tp.setTextAlign(Paint.Align.CENTER);
            sp.setTypeface(vinyl ? Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) : Ui.bold);
            sp.setTextAlign(Paint.Align.CENTER);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0 || artists.isEmpty()) return;
            float cx = w * 0.5f, cy = h * 0.5f;
            float maxR = Math.min(w, h) * 0.42f;
            float t = (at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born) / 1000f;

            // Concentric elliptical orbital tracks
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(1));
            int[] cols = vinyl
                    ? new int[]{RecapThemes.AMBER, RecapThemes.GOLD_CREAM, RecapThemes.TERRA, 0xFFF5EFE6, RecapThemes.PEACH}
                    : new int[]{RecapThemes.NEON_LIME, RecapThemes.ICE_SKY, RecapThemes.HOT_ROSE, RecapThemes.PERIWINKLE, RecapThemes.PEACH};
            for (int ring = 1; ring <= 3; ring++) {
                float rx = maxR * (0.44f + ring * 0.19f);
                float ry = rx * 0.72f;
                p.setColor(Ui.alpha(accent, 0.24f - ring * 0.05f));
                oval.set(cx - rx, cy - ry, cx + rx, cy + ry);
                cv.drawOval(oval, p);
            }

            // Orbiting satellite artists (#2..#6)
            int count = Math.min(6, artists.size());
            float[] baseAngles = {-0.65f, 0.52f, 2.18f, 3.35f, -2.15f};
            for (int i = 1; i < count; i++) {
                RecapStats.Rank ar = artists.get(i);
                int col = cols[i % cols.length];
                float orbitFrac = 0.56f + (i - 1) * 0.11f;
                float rx = maxR * orbitFrac;
                float ry = rx * 0.74f;
                float ang = baseAngles[i - 1] + t * (0.14f - i * 0.015f) * (i % 2 == 0 ? 1 : -1);
                float nx = cx + (float) Math.cos(ang) * rx;
                float ny = cy + (float) Math.sin(ang) * ry;

                // Telemetry spoke back to core
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(1));
                p.setColor(Ui.alpha(col, 0.34f));
                cv.drawLine(cx, cy, nx, ny, p);

                // Satellite node
                float nr = Ui.dpf(20 - i * 1.6f);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xDC0E1019);
                cv.drawCircle(nx, ny, nr, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(1.6f));
                p.setColor(col);
                cv.drawCircle(nx, ny, nr, p);

                sp.setTextSize(Ui.dpf(10.5f));
                sp.setColor(col);
                cv.drawText("#" + (i + 1), nx, ny + Ui.dpf(3.8f), sp);

                // Name pill below node
                String shortNm = ar.name.length() > 14 ? ar.name.substring(0, 13) + "…" : ar.name;
                int pct = Math.max(1, Math.round(ar.ms * 100f / totalMs));
                tp.setTextSize(Ui.dpf(11.5f));
                tp.setColor(0xFFFFFFFF);
                cv.drawText(shortNm, nx, ny + nr + Ui.dpf(14), tp);
                sp.setTextSize(Ui.dpf(9.5f));
                sp.setColor(Ui.alpha(col, 0.88f));
                cv.drawText(pct + "%", nx, ny + nr + Ui.dpf(25), sp);
            }

            // #1 Core Sun Artist at center
            RecapStats.Rank top = artists.get(0);
            float coreR = Ui.dpf(48);
            float pulse = 1f + 0.05f * (float) Math.sin(t * 2.8f);
            p.setStyle(Paint.Style.FILL);
            int rgb = accent & 0xFFFFFF;
            p.setShader(new RadialGradient(cx, cy, coreR * 1.9f * pulse,
                    new int[]{(0x55 << 24) | rgb, (0x18 << 24) | rgb, rgb},
                    new float[]{0.35f, 0.72f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy, coreR * 1.9f * pulse, p);
            p.setShader(null);
            p.setColor(0xEE10121B);
            cv.drawCircle(cx, cy, coreR, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(2.4f));
            p.setColor(accent);
            cv.drawCircle(cx, cy, coreR, p);

            sp.setTextSize(Ui.dpf(10.5f));
            sp.setColor(accent);
            cv.drawText("#1", cx, cy - Ui.dpf(14), sp);
            String topNm = top.name.length() > 12 ? top.name.substring(0, 11) + "…" : top.name;
            tp.setTextSize(Ui.dpf(14.5f));
            tp.setColor(0xFFFFFFFF);
            cv.drawText(topNm, cx, cy + Ui.dpf(4), tp);
            int topPct = Math.max(1, Math.round(top.ms * 100f / totalMs));
            sp.setTextSize(Ui.dpf(11.5f));
            sp.setColor(accent);
            cv.drawText(topPct + "%", cx, cy + Ui.dpf(20), sp);

            if (at < 0) postInvalidateDelayed(33);
        }
    }

    // ------------------------------------------------------------------ Anti-Template 24h Celestial Horizon Arc

    /**
     * Sweeping 24-hour dawn-to-midnight sky horizon arc with glowing listening-intensity rays and a radiant
     * sun/moon beacon at the user's peak listening hour.
     */
    static final class SkyArcView extends View {
        private final long[] hourMs;
        private final int peakHour;
        private final int accent;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path curve = new Path();
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        SkyArcView(Context c, long[] hourMs, int peakHour, int accent) {
            super(c);
            this.hourMs = hourMs == null ? new long[24] : hourMs;
            this.peakHour = Math.max(0, Math.min(23, peakHour));
            this.accent = accent;
            tp.setTypeface(Ui.bold);
            tp.setTextAlign(Paint.Align.CENTER);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float t = (at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born) / 1000f;
            float padX = Ui.dpf(18);
            float baseLine = h * 0.76f;
            float archH = h * 0.42f;
            float uw = w - padX * 2;
            long max = 1L;
            for (long v : hourMs) if (v > max) max = v;

            // Horizon baseline
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(1));
            p.setColor(0x28FFFFFF);
            cv.drawLine(padX, baseLine, w - padX, baseLine, p);

            // Sweeping celestial sine wave (midnight low -> noon high -> midnight low)
            curve.reset();
            for (int i = 0; i <= 48; i++) {
                float u = i / 48f;
                float x = padX + u * uw;
                float y = baseLine - (float) Math.sin(u * Math.PI) * archH;
                if (i == 0) curve.moveTo(x, y);
                else curve.lineTo(x, y);
            }
            p.setStrokeWidth(Ui.dpf(1.6f));
            p.setColor(Ui.alpha(accent, 0.42f));
            cv.drawPath(curve, p);

            // 24 vertical intensity rays anchored on the celestial curve
            p.setStrokeCap(Paint.Cap.ROUND);
            for (int hr = 0; hr < 24; hr++) {
                float u = (hr + 0.5f) / 24f;
                float x = padX + u * uw;
                float cy = baseLine - (float) Math.sin(u * Math.PI) * archH;
                float f = hourMs[hr] / (float) max;
                float len = Ui.dpf(5) + f * h * 0.24f;
                boolean pk = hr == peakHour;
                p.setStrokeWidth(Ui.dpf(pk ? 4.2f : 2.2f));
                p.setColor(pk ? accent : Ui.alpha(0xFFFFFFFF, 0.25f + 0.55f * f));
                cv.drawLine(x, cy, x, cy - len, p);

                if (pk) {
                    float glowR = Ui.dpf(18) * (0.92f + 0.08f * (float) Math.sin(t * 3.2f));
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(Ui.alpha(accent, 0.30f));
                    cv.drawCircle(x, cy - len, glowR, p);
                    p.setColor(accent);
                    cv.drawCircle(x, cy - len, Ui.dpf(6.5f), p);
                    p.setColor(0xFFFFFFFF);
                    cv.drawCircle(x, cy - len, Ui.dpf(2.6f), p);
                    p.setStyle(Paint.Style.STROKE);
                }
            }

            // Dawn / Noon / Sunset / Midnight labels
            tp.setTextSize(Ui.dpf(10.5f));
            tp.setColor(0x99FFFFFF);
            String[] lbls = {"0시", "6시", "12시", "18시", "24시"};
            for (int i = 0; i < lbls.length; i++) {
                float x = padX + uw * (i / 4f);
                cv.drawText(lbls[i], x, baseLine + Ui.dpf(18), tp);
            }
            if (at < 0) postInvalidateDelayed(33);
        }
    }
}
