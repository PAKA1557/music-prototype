package com.oneuibook.prism;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pictures behind the Recap: one of 20 painted backgrounds (5 genre families × 4 seasons) when the top genre is
 * known, otherwise photos from the phone's gallery taken during the period (falling back to a painted one).
 */
final class RecapArt {
    private RecapArt() {}

    static final String[] FAMILIES = {"hiphop", "jazz", "jrock", "kpop", "rnb"};
    static final String[] SEASONS = {"spring", "summer", "autumn", "winter"};
    /** When neither a genre nor a photo is there. */
    static final String DEFAULT_FAMILY = "rnb";

    private static final int[][] RES = {
            {R.drawable.recap_bg_hiphop_spring, R.drawable.recap_bg_hiphop_summer, R.drawable.recap_bg_hiphop_autumn, R.drawable.recap_bg_hiphop_winter},
            {R.drawable.recap_bg_jazz_spring, R.drawable.recap_bg_jazz_summer, R.drawable.recap_bg_jazz_autumn, R.drawable.recap_bg_jazz_winter},
            {R.drawable.recap_bg_jrock_spring, R.drawable.recap_bg_jrock_summer, R.drawable.recap_bg_jrock_autumn, R.drawable.recap_bg_jrock_winter},
            {R.drawable.recap_bg_kpop_spring, R.drawable.recap_bg_kpop_summer, R.drawable.recap_bg_kpop_autumn, R.drawable.recap_bg_kpop_winter},
            {R.drawable.recap_bg_rnb_spring, R.drawable.recap_bg_rnb_summer, R.drawable.recap_bg_rnb_autumn, R.drawable.recap_bg_rnb_winter},
    };

    /** The painted family for a genre name (MusicBrainz style, e.g. "K-Pop", "Contemporary R&B"), or null. */
    static String family(String genre) {
        if (genre == null || genre.isEmpty()) return null;
        String g = genre.toLowerCase(Locale.ROOT);
        if (has(g, "hip hop", "hip-hop", "rap", "trap", "drill", "grime", "boom bap")) return "hiphop";
        if (has(g, "jazz", "swing", "bossa", "blues", "classical", "lo-fi", "lofi", "ambient", "orchestral", "piano", "soundtrack")) return "jazz";
        if (has(g, "r&b", "rnb", "soul", "funk", "ballad", "gospel", "disco", "city pop")) return "rnb";
        if (has(g, "j-pop", "j-rock", "anime", "vocaloid", "visual kei")) return "jrock";
        if (has(g, "k-pop", "idol")) return "kpop";
        if (has(g, "rock", "metal", "punk", "emo", "grunge", "shoegaze", "alternative")) return "jrock";
        if (has(g, "pop", "dance", "electro", "edm", "house", "synth", "techno")) return "kpop";
        return null;
    }

    private static boolean has(String g, String... words) {
        for (String w : words) if (g.contains(w)) return true;
        return false;
    }

    /** 0 spring .. 3 winter for a period; whole years and all time move through the seasons page by page. */
    static int season(RecapStats.Period p, int page) {
        switch (p.kind) {
            case RecapStats.SEASON: return p.sub == 1 ? 3 : p.sub - 2;   // sub: 1 winter, 2 spring, 3 summer, 4 fall
            case RecapStats.MONTH: {
                int m = p.sub;
                return m == 12 || m <= 2 ? 3 : m <= 5 ? 0 : m <= 8 ? 1 : 2;
            }
            default: return Math.max(0, page) % 4;
        }
    }

    static int res(String family, int season) {
        int f = 4;
        for (int i = 0; i < FAMILIES.length; i++) if (FAMILIES[i].equals(family)) f = i;
        return RES[f][Math.max(0, Math.min(3, season))];
    }

    /** The story's own family: the top genre's, or null when it is not known. */
    static String storyFamily(RecapStats.Report r) {
        for (RecapStats.Rank g : r.topGenres) {
            String f = family(g.name);
            if (f != null) return f;
        }
        return null;
    }

    // ------------------------------------------------------------------ bitmaps

    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(64 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    /** A painted background, at most {@code maxW} wide (cached). */
    static Bitmap painted(Context c, int res, int maxW) {
        String key = res + "@" + maxW;
        Bitmap b = CACHE.get(key);
        if (b != null) return b;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeResource(c.getResources(), res, o);
            int s = 1;
            while (o.outWidth / (s * 2) >= maxW) s *= 2;
            BitmapFactory.Options d = new BitmapFactory.Options();
            d.inSampleSize = s;
            d.inScaled = false;
            b = BitmapFactory.decodeResource(c.getResources(), res, d);
            if (b != null) CACHE.put(key, b);
        } catch (Throwable ignored) {}
        return b;
    }

    /** A gallery photo scaled to about {@code maxW} wide (cached). */
    static Bitmap photo(Context c, Uri u, int maxW) {
        String key = u + "@" + maxW;
        Bitmap b = CACHE.get(key);
        if (b != null) return b;
        try {
            b = c.getContentResolver().loadThumbnail(u, new Size(maxW, maxW * 2), null);
            if (b != null) CACHE.put(key, b);
        } catch (Throwable ignored) {}
        return b;
    }

    // ------------------------------------------------------------------ gallery

    static final String[] PHOTO_PERMS = Build.VERSION.SDK_INT >= 34
            ? new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED}
            : Build.VERSION.SDK_INT >= 33 ? new String[]{Manifest.permission.READ_MEDIA_IMAGES}
            : new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
    static final int REQ_PHOTOS = 43;

    /** Full or "selected photos only" access. */
    static boolean canReadPhotos(Context c) {
        for (String p : PHOTO_PERMS) if (c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) return true;
        return false;
    }

    /** Asks once for photo access (the Recap uses photos when the music's genre is not known). */
    static void askForPhotosOnce(MainActivity m) {
        if (canReadPhotos(m) || MainActivity.prefs(m).getBoolean("recap_photos_asked", false)) return;
        MainActivity.prefs(m).edit().putBoolean("recap_photos_asked", true).apply();
        try { m.requestPermissions(PHOTO_PERMS, REQ_PHOTOS); } catch (Exception ignored) {}
    }

    /**
     * Up to {@code max} photos taken during {@code p}: not screenshots or downloads, favourites first, the rest
     * spread evenly over the period. Empty without access.
     */
    static List<Uri> photos(Context c, RecapStats.Period p, long from, int max) {
        List<Uri> out = new ArrayList<>();
        if (!canReadPhotos(c)) return out;
        long start = p.kind == RecapStats.ALL ? Math.max(0, from) : p.start;
        long end = Math.min(p.end, System.currentTimeMillis() + 1);
        List<long[]> fav = new ArrayList<>(), rest = new ArrayList<>();
        String[] cols = {MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_TAKEN, MediaStore.Images.Media.RELATIVE_PATH,
                MediaStore.Images.Media.IS_FAVORITE, MediaStore.Images.Media.WIDTH, MediaStore.Images.Media.HEIGHT};
        try (Cursor cu = c.getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cols,
                MediaStore.Images.Media.DATE_TAKEN + ">=? AND " + MediaStore.Images.Media.DATE_TAKEN + "<?",
                new String[]{String.valueOf(start), String.valueOf(end)}, MediaStore.Images.Media.DATE_TAKEN + " ASC")) {
            if (cu == null) return out;
            while (cu.moveToNext()) {
                String path = cu.getString(2) == null ? "" : cu.getString(2).toLowerCase(Locale.ROOT);
                if (path.contains("screenshot") || path.contains("download") || path.contains("screen record")
                        || path.contains("kakaotalk") || path.contains("telegram")) continue;
                if (Math.max(cu.getInt(4), cu.getInt(5)) < 900) continue;
                long[] row = {cu.getLong(0), cu.getLong(1)};
                (cu.getInt(3) == 1 ? fav : rest).add(row);
            }
        } catch (Exception e) {
            return out;
        }
        List<long[]> pick = new ArrayList<>(fav.size() > max ? spread(fav, max) : fav);
        if (pick.size() < max) pick.addAll(spread(rest, max - pick.size()));
        pick.sort((a, b) -> Long.compare(a[1], b[1]));
        for (long[] r : pick) out.add(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, r[0]));
        return out;
    }

    private static List<long[]> spread(List<long[]> l, int n) {
        List<long[]> out = new ArrayList<>();
        if (n <= 0 || l.isEmpty()) return out;
        if (l.size() <= n) return new ArrayList<>(l);
        for (int i = 0; i < n; i++) out.add(l.get((int) ((i + 0.5) * l.size() / n)));
        return out;
    }

    // ------------------------------------------------------------------ what to show

    /** The backgrounds of one Recap: painted (family) or photos. */
    static final class Look {
        String family;          // painted family; null when photos are used
        List<Uri> photos = new ArrayList<>();
        RecapStats.Period period;

        boolean usesPhotos() { return family == null && !photos.isEmpty(); }

        /** Page {@code i}'s picture (with an optional family of its own, e.g. the top artist's genre). */
        Bitmap bitmap(Context c, int i, String ownFamily, int maxW) {
            if (ownFamily != null) return painted(c, res(ownFamily, season(period, i)), maxW);
            if (usesPhotos()) {
                Bitmap b = photo(c, photos.get(i % photos.size()), maxW);
                if (b != null) return b;
            }
            return painted(c, res(family != null ? family : DEFAULT_FAMILY, season(period, i)), maxW);
        }
    }

    /** Works out the look of a Recap (reads the gallery: call off the main thread). */
    static Look look(Context c, RecapStats.Report r, long dataFrom) {
        Look l = new Look();
        l.period = r.period;
        l.family = storyFamily(r);
        if (l.family == null) l.photos = photos(c, r.period, dataFrom, 12);
        return l;
    }

    /** Draws {@code b} filling a rounded {@code w}×{@code h} card (centre crop), shaded for white text on top. */
    static void drawCard(android.graphics.Canvas cv, Bitmap b, float w, float h, float rad, float shade) {
        android.graphics.Path clip = new android.graphics.Path();
        clip.addRoundRect(0, 0, w, h, rad, rad, android.graphics.Path.Direction.CW);
        cv.save();
        cv.clipPath(clip);
        float s = Math.max(w / b.getWidth(), h / b.getHeight());
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setScale(s, s);
        m.postTranslate((w - b.getWidth() * s) / 2f, (h - b.getHeight() * s) / 2f);
        cv.drawBitmap(b, m, new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
        cv.drawColor(((int) (shade * 255) << 24));
        cv.restore();
    }

    static int screenW(Context c) {
        return Math.min(1440, c.getResources().getDisplayMetrics().widthPixels);
    }
}
