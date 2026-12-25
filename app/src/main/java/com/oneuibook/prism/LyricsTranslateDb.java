package com.oneuibook.prism;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * Permanent local SQLite cache for LLM-translated lyrics.
 * Stored in the app's persistent databases/ directory (never cacheDir) so each song is translated once
 * and opens instantaneously offline afterwards.
 */
final class LyricsTranslateDb extends SQLiteOpenHelper {
    private static final String DB_NAME = "lyrics_translations.db";
    private static final int DB_VERSION = 1;
    private static final String TABLE = "translations";

    private static volatile LyricsTranslateDb instance;

    static final class Entry {
        final String model;
        final List<String> lines;
        final long createdAt;

        Entry(String model, List<String> lines, long createdAt) {
            this.model = model;
            this.lines = lines;
            this.createdAt = createdAt;
        }
    }

    private LyricsTranslateDb(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    static LyricsTranslateDb get(Context c) {
        if (c == null) c = Img.appContext;
        if (c == null) return null;
        if (instance == null) {
            synchronized (LyricsTranslateDb.class) {
                if (instance == null) instance = new LyricsTranslateDb(c);
            }
        }
        return instance;
    }

    /** Closes and resets the singleton (used in tests). */
    static void resetForTests() {
        synchronized (LyricsTranslateDb.class) {
            if (instance != null) {
                try { instance.close(); } catch (Throwable ignored) {}
                instance = null;
            }
        }
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE + " ("
                + "cache_key TEXT PRIMARY KEY,"
                + "track_id TEXT NOT NULL,"
                + "target_lang TEXT NOT NULL,"
                + "lyrics_hash TEXT NOT NULL,"
                + "model TEXT NOT NULL,"
                + "title TEXT,"
                + "artist TEXT,"
                + "lines_json TEXT NOT NULL,"
                + "created_at INTEGER NOT NULL"
                + ")");
        db.execSQL("CREATE INDEX idx_translations_hash ON " + TABLE + "(lyrics_hash, target_lang)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE);
        onCreate(db);
    }

    /** Deterministic SHA-256 fingerprint of a lyrics result's timestamp + text sequence. */
    static String lyricsHash(Lyrics.Result r) {
        if (r == null || r.lines.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(r.lines.size() * 48);
        sb.append(r.synced ? 'S' : 'P').append('\n');
        for (Lyrics.Line l : r.lines) {
            sb.append(l.time).append('|').append(l.text == null ? "" : l.text.trim()).append('\n');
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(dig.length * 2);
            for (byte b : dig) hex.append(String.format("%02x", b & 0xff));
            return hex.toString();
        } catch (Exception e) {
            return Integer.toHexString(sb.toString().hashCode()) + "_" + r.lines.size();
        }
    }

    private static String cacheKey(String trackId, String targetLang, String hash) {
        String id = (trackId != null && !trackId.isEmpty()) ? trackId : ("hash:" + hash);
        return id + "|" + targetLang;
    }

    /**
     * Looks up a permanently cached translation matching {@code lyricsHash} and {@code targetLang}.
     * Checks by {@code trackId} first, then falls back to {@code lyricsHash} so identical lyrics under
     * another track id (e.g. album vs single edition) reuse the cached translation with zero API calls.
     */
    static Entry find(Context c, String trackId, String targetLang, String lyricsHash, int expectedLines) {
        if (targetLang == null || lyricsHash == null || lyricsHash.isEmpty() || expectedLines <= 0) return null;
        LyricsTranslateDb helper = get(c);
        if (helper == null) return null;
        try {
            SQLiteDatabase db = helper.getReadableDatabase();
            if (trackId != null && !trackId.isEmpty()) {
                Entry e = queryOne(db,
                        "SELECT model, lines_json, created_at FROM " + TABLE
                                + " WHERE cache_key = ? AND lyrics_hash = ? LIMIT 1",
                        new String[]{cacheKey(trackId, targetLang, lyricsHash), lyricsHash},
                        expectedLines);
                if (e != null) return e;
            }
            return queryOne(db,
                    "SELECT model, lines_json, created_at FROM " + TABLE
                            + " WHERE lyrics_hash = ? AND target_lang = ? ORDER BY created_at DESC LIMIT 1",
                    new String[]{lyricsHash, targetLang},
                    expectedLines);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Entry queryOne(SQLiteDatabase db, String sql, String[] args, int expectedLines) {
        try (Cursor cur = db.rawQuery(sql, args)) {
            if (!cur.moveToFirst()) return null;
            String model = cur.getString(0);
            String json = cur.getString(1);
            long createdAt = cur.getLong(2);
            JSONArray arr = new JSONArray(json);
            if (arr.length() != expectedLines) return null;
            List<String> lines = new ArrayList<>(expectedLines);
            for (int i = 0; i < expectedLines; i++) {
                if (arr.isNull(i)) {
                    lines.add(null);
                } else {
                    String s = arr.optString(i, "");
                    lines.add(s.isEmpty() ? null : s);
                }
            }
            return new Entry(model, lines, createdAt);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Persists a whole-song translation permanently into SQLite. */
    static void put(Context c, String trackId, String targetLang, String lyricsHash,
                    String model, String title, String artist, List<String> translatedLines) {
        if (targetLang == null || lyricsHash == null || lyricsHash.isEmpty()
                || translatedLines == null || translatedLines.isEmpty()) return;
        LyricsTranslateDb helper = get(c);
        if (helper == null) return;
        try {
            JSONArray arr = new JSONArray();
            for (String s : translatedLines) {
                if (s == null || s.trim().isEmpty()) arr.put(JSONObjectNull());
                else arr.put(s.trim());
            }
            ContentValues cv = new ContentValues();
            cv.put("cache_key", cacheKey(trackId, targetLang, lyricsHash));
            cv.put("track_id", trackId == null ? "" : trackId);
            cv.put("target_lang", targetLang);
            cv.put("lyrics_hash", lyricsHash);
            cv.put("model", model == null ? "" : model);
            cv.put("title", title == null ? "" : title);
            cv.put("artist", artist == null ? "" : artist);
            cv.put("lines_json", arr.toString());
            cv.put("created_at", System.currentTimeMillis());
            helper.getWritableDatabase().insertWithOnConflict(TABLE, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Throwable ignored) {}
    }

    private static Object JSONObjectNull() {
        return org.json.JSONObject.NULL;
    }

    /** Deletes any cached translations for a single track (used when re-translating). */
    static void deleteTrack(Context c, String trackId) {
        if (trackId == null || trackId.isEmpty()) return;
        LyricsTranslateDb helper = get(c);
        if (helper == null) return;
        try {
            helper.getWritableDatabase().delete(TABLE, "track_id = ?", new String[]{trackId});
        } catch (Throwable ignored) {}
    }

    /** Deletes all cached translations. */
    static void clearAll(Context c) {
        LyricsTranslateDb helper = get(c);
        if (helper == null) return;
        try {
            helper.getWritableDatabase().delete(TABLE, null, null);
        } catch (Throwable ignored) {}
    }

    /** Number of cached song translations currently stored in the local DB. */
    static int count(Context c) {
        LyricsTranslateDb helper = get(c);
        if (helper == null) return 0;
        try (Cursor cur = helper.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM " + TABLE, null)) {
            return cur.moveToFirst() ? cur.getInt(0) : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }
}
