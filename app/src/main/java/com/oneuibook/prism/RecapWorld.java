package com.oneuibook.prism;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RadialGradient;
import android.graphics.Rect;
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
                        cv.drawRoundRect(box, Ui.dpf(3.5f), Ui.dpf(3.5f), p);
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(Ui.dpf(1));
                        p.setColor(Ui.alpha(col, 0.85f));
                        cv.drawRoundRect(box, Ui.dpf(3.5f), Ui.dpf(3.5f), p);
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
     * Rich 3D orbital orrery / constellation visualization for Top Artists:
     * <ul>
     *   <li>Twinkling deep-space starfield, celestial compass ring ({@code 0°/90°/180°/270°}), and tilted 3D elliptical orbits.</li>
     *   <li>Real circular artist cover art inside #1 core sun and #2–#6 orbiting planets (with 3D gradient sphere fallback).</li>
     *   <li>Vinyl mode: spinning LP micro-grooves + rotating brass astrolabe ticks around #1; Neon mode: dual counter-rotating radar arcs + pulsing corona.</li>
     *   <li>True 3D depth Z-sorting (far-side planets sweep behind the sun, near-side planets pass in front) + glowing orbital comet wake trails + telemetry pulse beads + mini-moons on top satellites + crisp sharp-edged nameplates.</li>
     * </ul>
     */
    static final class ArtistConstellation extends View {
        private static final int MAX_SHOW = 6;
        private static final int STAR_COUNT = 48;
        private final List<RecapStats.Rank> artists;
        private final Bitmap[] covers = new Bitmap[MAX_SHOW];
        private final long totalMs;
        private final int accent;
        private final boolean vinyl;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint imgPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private final RectF tagBox = new RectF();
        private final Rect srcRect = new Rect();
        private final Path clipPath = new Path();
        private final DashPathEffect dashOrbit = new DashPathEffect(new float[]{Ui.dpf(4), Ui.dpf(5)}, 0f);
        private final DashPathEffect dashFine = new DashPathEffect(new float[]{Ui.dpf(2), Ui.dpf(4)}, 0f);
        private final float[] starX = new float[STAR_COUNT];
        private final float[] starY = new float[STAR_COUNT];
        private final float[] starR = new float[STAR_COUNT];
        private final float[] starPhase = new float[STAR_COUNT];
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        ArtistConstellation(Context c, List<RecapStats.Rank> artists, long totalMs, int accent, boolean vinyl) {
            super(c);
            this.artists = artists == null ? new ArrayList<>() : artists;
            this.totalMs = Math.max(1L, totalMs);
            this.accent = accent;
            this.vinyl = vinyl;
            tp.setTypeface(vinyl ? RecapThemes.fontSerif(c) : RecapThemes.fontGeo(c));
            tp.setTextAlign(Paint.Align.CENTER);
            sp.setTypeface(vinyl ? Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) : RecapThemes.fontChunky(c));
            sp.setTextAlign(Paint.Align.CENTER);
            // Deterministic starfield (no random flicker across frames)
            int seed = 0x51A7;
            for (int i = 0; i < STAR_COUNT; i++) {
                seed = seed * 1664525 + 1013904223;
                starX[i] = ((seed >>> 8) & 0xFFFF) / 65535f;
                seed = seed * 1664525 + 1013904223;
                starY[i] = ((seed >>> 8) & 0xFFFF) / 65535f;
                seed = seed * 1664525 + 1013904223;
                starR[i] = 0.7f + (((seed >>> 8) & 0xFF) / 255f) * 1.45f;
                starPhase[i] = (i * 0.73f) % 6.283f;
            }
            // Load circular artist covers asynchronously (instant hit from cache if already decoded)
            int n = Math.min(MAX_SHOW, this.artists.size());
            for (int i = 0; i < n; i++) {
                final int idx = i;
                String url = this.artists.get(i).art;
                if (url == null || url.isEmpty()) continue;
                Bitmap cached = Img.cached(url, 160);
                if (cached != null) {
                    covers[idx] = cached;
                } else {
                    Img.load(url, 160, bmp -> {
                        if (bmp != null) {
                            covers[idx] = bmp;
                            postInvalidate();
                        }
                    });
                }
            }
        }

        private static float[] orbitPoint(float cx, float cy, float rx, float ry, float tiltRad, float ang) {
            float lx = (float) Math.cos(ang) * rx;
            float ly = (float) Math.sin(ang) * ry;
            float ct = (float) Math.cos(tiltRad), st = (float) Math.sin(tiltRad);
            return new float[]{cx + lx * ct - ly * st, cy + lx * st + ly * ct};
        }

        private void drawClippedCover(Canvas cv, Bitmap bmp, float cx, float cy, float r, int tintCol, float alpha) {
            if (bmp == null || bmp.isRecycled()) return;
            int bw = bmp.getWidth(), bh = bmp.getHeight();
            if (bw <= 0 || bh <= 0) return;
            int sq = Math.min(bw, bh);
            int ox = (bw - sq) / 2, oy = (bh - sq) / 2;
            srcRect.set(ox, oy, ox + sq, oy + sq);
            oval.set(cx - r, cy - r, cx + r, cy + r);
            cv.save();
            clipPath.reset();
            clipPath.addCircle(cx, cy, r, Path.Direction.CW);
            cv.clipPath(clipPath);
            imgPaint.setAlpha(Math.round(255 * alpha));
            cv.drawBitmap(bmp, srcRect, oval, imgPaint);
            // Subtle glossy rim shading so the portrait sits cleanly inside the planetary ring
            p.setShader(new RadialGradient(cx - r * 0.25f, cy - r * 0.25f, r * 1.25f,
                    new int[]{0x00000000, Ui.alpha(0xFF000000, 0.22f * alpha), Ui.alpha(tintCol, 0.34f * alpha)},
                    new float[]{0.45f, 0.82f, 1f}, Shader.TileMode.CLAMP));
            p.setStyle(Paint.Style.FILL);
            cv.drawCircle(cx, cy, r, p);
            p.setShader(null);
            cv.restore();
        }

        private void drawPlanetFallback(Canvas cv, float cx, float cy, float r, int col, float alpha) {
            int rgb = col & 0xFFFFFF;
            p.setStyle(Paint.Style.FILL);
            p.setShader(new RadialGradient(cx - r * 0.32f, cy - r * 0.32f, r * 1.45f,
                    new int[]{Ui.alpha(0xFFFFFFFF, 0.72f * alpha), Ui.alpha(col, 0.90f * alpha), Ui.alpha(0xFF0B0C14, 0.96f * alpha)},
                    new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy, r, p);
            p.setShader(null);
            // Subtle equatorial band
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(0.9f));
            p.setColor((Math.round(90 * alpha) << 24) | rgb);
            oval.set(cx - r * 0.85f, cy - r * 0.28f, cx + r * 0.85f, cy + r * 0.28f);
            cv.drawOval(oval, p);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0 || artists.isEmpty()) return;
            float cx = w * 0.5f, cy = h * 0.485f;
            float maxR = Math.min(w, h) * 0.435f;
            float t = (at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born) / 1000f;

            int[] cols = vinyl
                    ? new int[]{RecapThemes.AMBER, RecapThemes.GOLD_CREAM, RecapThemes.TERRA, 0xFFE5C49F, RecapThemes.PEACH, 0xFFD4A373}
                    : new int[]{RecapThemes.NEON_LIME, RecapThemes.ICE_SKY, RecapThemes.HOT_ROSE, RecapThemes.PERIWINKLE, RecapThemes.EMERALD, RecapThemes.PEACH};

            // 1) Deep nebula haze + twinkling starfield
            p.setStyle(Paint.Style.FILL);
            int accRgb = accent & 0xFFFFFF;
            p.setShader(new RadialGradient(cx, cy, maxR * 1.35f,
                    new int[]{(0x2A << 24) | accRgb, (0x10 << 24) | (cols[1] & 0xFFFFFF), 0x00000000},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy, maxR * 1.35f, p);
            p.setShader(null);

            for (int i = 0; i < STAR_COUNT; i++) {
                float sx = starX[i] * w, sy = starY[i] * h;
                float tw = 0.22f + 0.78f * (0.5f + 0.5f * (float) Math.sin(t * (1.4f + (i % 5) * 0.45f) + starPhase[i]));
                int sCol = (i % 7 == 0) ? accent : (vinyl ? 0xFFF5EFE6 : 0xFFE2F1FF);
                p.setColor(Ui.alpha(sCol, tw * 0.72f));
                float r = Ui.dpf(starR[i]);
                cv.drawCircle(sx, sy, r, p);
                if (i % 9 == 0 && tw > 0.75f) {
                    // Subtle 4-point star glint
                    p.setStrokeWidth(Ui.dpf(0.75f));
                    float gLen = r * 3.1f;
                    cv.drawLine(sx - gLen, sy, sx + gLen, sy, p);
                    cv.drawLine(sx, sy - gLen, sx, sy + gLen, p);
                }
            }

            // 2) Calibrated outer celestial compass / brass orrery degree ring + faint axes
            float compassR = maxR * 1.04f;
            p.setStyle(Paint.Style.STROKE);
            p.setPathEffect(null);
            p.setStrokeWidth(Ui.dpf(0.9f));
            p.setColor(Ui.alpha(accent, vinyl ? 0.24f : 0.18f));
            cv.drawCircle(cx, cy, compassR, p);
            // Crosshair axis hairlines
            p.setColor(Ui.alpha(accent, 0.10f));
            cv.drawLine(cx - compassR, cy, cx + compassR, cy, p);
            cv.drawLine(cx, cy - compassR * 0.88f, cx, cy + compassR * 0.88f, p);
            // 24 degree ticks around outer bezel
            for (int deg = 0; deg < 360; deg += 15) {
                double rad = Math.toRadians(deg);
                boolean major = deg % 90 == 0;
                float r0 = compassR - Ui.dpf(major ? 7f : 3.5f);
                float r1 = compassR + Ui.dpf(major ? 2f : 0f);
                p.setStrokeWidth(Ui.dpf(major ? 1.4f : 0.8f));
                p.setColor(Ui.alpha(accent, major ? 0.52f : 0.22f));
                cv.drawLine(cx + (float) Math.cos(rad) * r0, cy + (float) Math.sin(rad) * r0,
                        cx + (float) Math.cos(rad) * r1, cy + (float) Math.sin(rad) * r1, p);
            }
            sp.setTextSize(Ui.dpf(8.5f));
            sp.setColor(Ui.alpha(accent, 0.48f));
            String[] degLbls = {"0°", "90°", "180°", "270°"};
            float lblR = compassR + Ui.dpf(10);
            for (int d = 0; d < 4; d++) {
                double rad = Math.toRadians(d * 90 - 90);
                float lx = cx + (float) Math.cos(rad) * lblR;
                float ly = cy + (float) Math.sin(rad) * lblR + Ui.dpf(3f);
                if (lx > Ui.dpf(12) && lx < w - Ui.dpf(12) && ly > Ui.dpf(10) && ly < h - Ui.dpf(6)) {
                    cv.drawText(degLbls[d], lx, ly, sp);
                }
            }

            // 3) Precompute orbital geometry for #2..#6 planets (tilted 3D ellipses)
            int count = Math.min(MAX_SHOW, artists.size());
            float[] baseAngles = {-0.72f, 0.58f, 2.15f, 3.42f, -2.08f};
            float[] tiltDegs = {-11f, 9f, -6f, 13f, -8f};
            float[] px = new float[count], py = new float[count], pDepth = new float[count];
            float[] pRx = new float[count], pRy = new float[count], pTilt = new float[count], pAng = new float[count];
            int[] pDir = new int[count];

            for (int i = 1; i < count; i++) {
                float frac = 0.54f + (i - 1) * 0.115f;
                pRx[i] = maxR * frac;
                pRy[i] = pRx[i] * (0.64f + (i % 2) * 0.08f);
                pTilt[i] = (float) Math.toRadians(tiltDegs[i - 1]);
                pDir[i] = (i % 2 == 0) ? 1 : -1;
                float speed = (0.20f - (i - 1) * 0.024f) * pDir[i];
                pAng[i] = baseAngles[i - 1] + t * speed;
                float[] pt = orbitPoint(cx, cy, pRx[i], pRy[i], pTilt[i], pAng[i]);
                px[i] = pt[0];
                py[i] = pt[1];
                // Depth along screen Z: sin(ang) in [-1..+1] -> -1 is behind sun, +1 is in front
                pDepth[i] = (float) Math.sin(pAng[i]);
            }

            // 4) Draw tilted orbital rings + glowing comet wake trails
            for (int i = 1; i < count; i++) {
                int col = cols[i % cols.length];
                cv.save();
                cv.rotate(tiltDegs[i - 1], cx, cy);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(i == 1 ? 1.25f : 0.95f));
                p.setPathEffect(i % 2 == 0 ? dashOrbit : null);
                p.setColor(Ui.alpha(col, vinyl ? 0.30f : 0.26f));
                oval.set(cx - pRx[i], cy - pRy[i], cx + pRx[i], cy + pRy[i]);
                cv.drawOval(oval, p);
                cv.restore();
                p.setPathEffect(null);

                // Luminous comet wake trailing behind each orbiting planet
                int segs = 12;
                float wakeSpan = 0.72f * pDir[i];
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                for (int s = 0; s < segs; s++) {
                    float f0 = s / (float) segs;
                    float f1 = (s + 1) / (float) segs;
                    float[] a0 = orbitPoint(cx, cy, pRx[i], pRy[i], pTilt[i], pAng[i] - wakeSpan * f0);
                    float[] a1 = orbitPoint(cx, cy, pRx[i], pRy[i], pTilt[i], pAng[i] - wakeSpan * f1);
                    float fade = (1f - f0);
                    p.setStrokeWidth(Ui.dpf(3.0f * fade + 0.6f));
                    p.setColor(Ui.alpha(col, 0.58f * fade * fade));
                    cv.drawLine(a0[0], a0[1], a1[0], a1[1], p);
                }
            }

            // 5) Z-sorted 3D rendering: far-side planets (depth < 0) -> #1 Core Star -> near-side planets (depth >= 0)
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 1; i < count; i++) {
                    boolean front = pDepth[i] >= 0f;
                    if ((pass == 0 && front) || (pass == 1 && !front)) continue;
                    drawSatellite(cv, i, cx, cy, px[i], py[i], pDepth[i], cols[i % cols.length], t);
                }
                if (pass == 0) {
                    drawCoreStar(cv, cx, cy, t, cols[0]);
                }
            }

            if (at < 0) postInvalidateDelayed(33);
        }

        private void drawCoreStar(Canvas cv, float cx, float cy, float t, int coreCol) {
            RecapStats.Rank top = artists.get(0);
            float coreR = Ui.dpf(44);
            float pulse = 1f + 0.045f * (float) Math.sin(t * 2.8f);
            int rgb = coreCol & 0xFFFFFF;

            // Ambient solar corona glow
            p.setStyle(Paint.Style.FILL);
            p.setShader(new RadialGradient(cx, cy, coreR * 2.15f * pulse,
                    new int[]{(0x58 << 24) | rgb, (0x1E << 24) | rgb, rgb},
                    new float[]{0.30f, 0.68f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy, coreR * 2.15f * pulse, p);
            p.setShader(null);

            if (vinyl) {
                // Spinning LP vinyl outer skirt + concentric grooves + rotating brass astrolabe ring
                float discR = coreR * 1.32f;
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xF012100E);
                cv.drawCircle(cx, cy, discR, p);
                // Specular vinyl light wedge rotating slowly
                cv.save();
                cv.rotate((t * 24f) % 360f, cx, cy);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(0.85f));
                for (float gr = coreR * 1.07f; gr < discR - Ui.dpf(2); gr += Ui.dpf(3.2f)) {
                    p.setColor(0x28F5EFE6);
                    cv.drawCircle(cx, cy, gr, p);
                }
                // Warm amber specular arcs on opposite quadrants
                oval.set(cx - discR * 0.88f, cy - discR * 0.88f, cx + discR * 0.88f, cy + discR * 0.88f);
                p.setStrokeWidth(Ui.dpf(5f));
                p.setColor(Ui.alpha(RecapThemes.AMBER, 0.16f));
                cv.drawArc(oval, -35f, 45f, false, p);
                cv.drawArc(oval, 145f, 45f, false, p);
                cv.restore();

                // Outer brass astrolabe tick bezel
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(1.3f));
                p.setColor(Ui.alpha(RecapThemes.AMBER, 0.72f));
                cv.drawCircle(cx, cy, discR, p);
            } else {
                // Neon dual counter-rotating radar arcs + pulsing sonar ring
                float ring1 = coreR * 1.24f;
                float ring2 = coreR * 1.42f;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(1.8f));
                p.setColor(Ui.alpha(coreCol, 0.78f));
                oval.set(cx - ring1, cy - ring1, cx + ring1, cy + ring1);
                float a1 = (t * 42f) % 360f;
                cv.drawArc(oval, a1, 78f, false, p);
                cv.drawArc(oval, a1 + 180f, 78f, false, p);

                p.setStrokeWidth(Ui.dpf(1.1f));
                p.setColor(Ui.alpha(RecapThemes.ICE_SKY, 0.56f));
                oval.set(cx - ring2, cy - ring2, cx + ring2, cy + ring2);
                float a2 = (-t * 28f) % 360f;
                cv.drawArc(oval, a2, 54f, false, p);
                cv.drawArc(oval, a2 + 120f, 54f, false, p);
                cv.drawArc(oval, a2 + 240f, 54f, false, p);
            }

            // Core portrait disk (#1 artist cover art or 3D solar sphere fallback)
            if (covers[0] != null && !covers[0].isRecycled()) {
                drawClippedCover(cv, covers[0], cx, cy, coreR, coreCol, 1f);
            } else {
                drawPlanetFallback(cv, cx, cy, coreR, coreCol, 1f);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(2.4f));
            p.setColor(coreCol);
            cv.drawCircle(cx, cy, coreR, p);

            // Sharp-cornered #1 nameplate anchored right below core sun
            String topNm = top.name.length() > 14 ? top.name.substring(0, 13) + "…" : top.name;
            int topPct = Math.max(1, Math.round(top.ms * 100f / totalMs));
            String line = "#1  " + topNm + "  " + topPct + "%";
            tp.setTextSize(Ui.dpf(12.2f));
            float tw = tp.measureText(line) + Ui.dpf(16);
            float th = Ui.dpf(22);
            float py = cy + coreR + Ui.dpf(14);
            tagBox.set(cx - tw * 0.5f, py - th * 0.5f, cx + tw * 0.5f, py + th * 0.5f);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xEB0E1018);
            cv.drawRoundRect(tagBox, Ui.dpf(3), Ui.dpf(3), p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(1.3f));
            p.setColor(coreCol);
            cv.drawRoundRect(tagBox, Ui.dpf(3), Ui.dpf(3), p);
            tp.setColor(0xFFFFFFFF);
            cv.drawText(line, cx, py + Ui.dpf(4.2f), tp);
        }

        private void drawSatellite(Canvas cv, int i, float cx, float cy, float nx, float ny, float depth, int col, float t) {
            RecapStats.Rank ar = artists.get(i);
            float share = Math.max(0.02f, Math.min(0.6f, ar.ms / (float) totalMs));
            float scale = 0.88f + 0.14f * ((depth + 1f) * 0.5f); // 0.88x far -> 1.02x near
            float alpha = 0.72f + 0.28f * ((depth + 1f) * 0.5f);
            float nr = Ui.dpf(17.5f + 14.0f * (float) Math.sqrt(share)) * scale;

            // Gravity / telemetry tether back to sun + animated pulse bead
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(0.95f));
            p.setPathEffect(dashFine);
            p.setColor(Ui.alpha(col, 0.30f * alpha));
            cv.drawLine(cx, cy, nx, ny, p);
            p.setPathEffect(null);

            float pulseFrac = (t * 0.45f + i * 0.21f) % 1f;
            float bx = cx + (nx - cx) * pulseFrac;
            float by = cy + (ny - cy) * pulseFrac;
            p.setStyle(Paint.Style.FILL);
            p.setColor(Ui.alpha(col, 0.82f * alpha));
            cv.drawCircle(bx, by, Ui.dpf(2.2f), p);

            // Soft planetary atmosphere halo
            p.setColor(Ui.alpha(col, 0.20f * alpha));
            cv.drawCircle(nx, ny, nr * 1.38f, p);

            // Planet body: real circular artist cover art or 3D shaded sphere fallback
            if (covers[i] != null && !covers[i].isRecycled()) {
                drawClippedCover(cv, covers[i], nx, ny, nr, col, alpha);
            } else {
                drawPlanetFallback(cv, nx, ny, nr, col, alpha);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(1.8f));
            p.setColor(Ui.alpha(col, 0.92f * alpha));
            cv.drawCircle(nx, ny, nr, p);

            // Mini orbiting moonlet around top 2 satellites (#2, #3)
            if (i <= 2) {
                float moonR = nr * 1.46f;
                float mAng = t * (i == 1 ? 1.6f : -1.3f) + i * 2.1f;
                float mx = nx + (float) Math.cos(mAng) * moonR;
                float my = ny + (float) Math.sin(mAng) * moonR * 0.65f;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(0.7f));
                p.setColor(Ui.alpha(col, 0.28f * alpha));
                oval.set(nx - moonR, ny - moonR * 0.65f, nx + moonR, ny + moonR * 0.65f);
                cv.drawOval(oval, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFFFFFFFF);
                cv.drawCircle(mx, my, Ui.dpf(2.4f), p);
            }

            // Sharp rank tag (#2..#6) at top-right rim
            String rkTxt = "#" + (i + 1);
            sp.setTextSize(Ui.dpf(8.8f));
            float rw = sp.measureText(rkTxt) + Ui.dpf(7);
            float rh = Ui.dpf(14);
            float rx = nx + nr * 0.72f;
            float ry = ny - nr * 0.72f;
            tagBox.set(rx - rw * 0.5f, ry - rh * 0.5f, rx + rw * 0.5f, ry + rh * 0.5f);
            p.setStyle(Paint.Style.FILL);
            p.setColor(col);
            cv.drawRoundRect(tagBox, Ui.dpf(2.5f), Ui.dpf(2.5f), p);
            sp.setColor(RecapThemes.INK);
            cv.drawText(rkTxt, rx, ry + Ui.dpf(3.2f), sp);

            // Crisp sharp-bordered telemetry nameplate below planet (Artist · XX%)
            String shortNm = ar.name.length() > 11 ? ar.name.substring(0, 10) + "…" : ar.name;
            int pct = Math.max(1, Math.round(ar.ms * 100f / totalMs));
            String cap = shortNm + " " + pct + "%";
            tp.setTextSize(Ui.dpf(10.2f));
            float cw = tp.measureText(cap) + Ui.dpf(11);
            float ch = Ui.dpf(17);
            float cyTag = ny + nr + Ui.dpf(12);
            tagBox.set(nx - cw * 0.5f, cyTag - ch * 0.5f, nx + cw * 0.5f, cyTag + ch * 0.5f);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Ui.alpha(0xFF0C0E16, 0.86f * alpha));
            cv.drawRoundRect(tagBox, Ui.dpf(3), Ui.dpf(3), p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(0.9f));
            p.setColor(Ui.alpha(col, 0.65f * alpha));
            cv.drawRoundRect(tagBox, Ui.dpf(3), Ui.dpf(3), p);
            tp.setColor(Ui.alpha(0xFFFFFFFF, alpha));
            cv.drawText(cap, nx, cyTag + Ui.dpf(3.6f), tp);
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
