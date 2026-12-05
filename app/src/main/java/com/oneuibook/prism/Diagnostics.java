package com.oneuibook.prism;

import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * "Export diagnostics": asks YouTube Music for the pages this app depends on (Recap, Explore charts, Moods &
 * genres) with the user's own login, saves the raw answers plus what the app's parsers made of them and the
 * frame-time report to Downloads as one JSON file, and offers to share it. No cookies or keys are written.
 */
final class Diagnostics {
    private Diagnostics() {}

    private static final int MAX_BODY = 600_000;

    static void export(MainActivity m) {
        Toast.makeText(m, R.string.diag_collecting, Toast.LENGTH_SHORT).show();
        final String frames = FrameStats.report(m);
        YouTubeMusic.IO.execute(() -> {
            JSONObject root = new JSONObject();
            String err = null;
            try {
                root.put("app", MainActivity.VERSION).put("package", m.getPackageName())
                        .put("device", Build.MANUFACTURER + " " + Build.MODEL)
                        .put("android", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")")
                        .put("time", new Date().toString())
                        .put("glass", Ui.glass).put("oneUiStyle", Ui.gStyle)
                        .put("ytmOnly", MainActivity.ytmOnly(m));
                JSONObject probes = new JSONObject();
                JSONObject recap = probe(probes, "recap", "FEmusic_listening_review", true);
                JSONObject liked = probe(probes, "liked_playlists", "FEmusic_liked_playlists", true);
                JSONObject charts = probe(probes, "charts_signed_in", "FEmusic_charts", true);
                probe(probes, "charts_anonymous", "FEmusic_charts", false);
                JSONObject mg = probe(probes, "moods_and_genres", "FEmusic_moods_and_genres", true);
                probe(probes, "explore", "FEmusic_explore", true);
                // the Recap as the phone app sees it (the web player only gets an "update the app" notice)
                for (java.util.Map.Entry<String, JSONObject> c : YouTubeMusic.recapClients().entrySet()) {
                    JSONObject req = new JSONObject().put("context", c.getValue()).put("browseId", "FEmusic_listening_review");
                    store(probes, "recap_" + c.getKey(), YouTubeMusic.rawPost("browse?prettyPrint=false", req, true), true);
                }
                // the radio YouTube Music builds around the song playing now (what "Up next" is filled from)
                Player.Track t = Player.track;
                String vid = t != null && YouTubeMusic.isYtm(t) ? YouTubeMusic.sanitizeVideoId(YouTubeMusic.videoIdOf(t.uri)) : "";
                if (!vid.isEmpty()) {
                    JSONObject req = new JSONObject().put("context", YouTubeMusic.diagContext()).put("videoId", vid)
                            .put("playlistId", "RDAMVM" + vid).put("isAudioOnly", true)
                            .put("enablePersistentPlaylistPanel", true).put("tunerSettingValue", "AUTOMIX_SETTING_NORMAL");
                    store(probes, "radio", YouTubeMusic.rawPost("next?prettyPrint=false", req, true), true);
                }
                // the last search typed in the app, as YouTube Music answers it (all results, then songs only)
                String lq = MainActivity.prefs(m).getString("diag_last_query", "");
                if (!lq.isEmpty()) {
                    JSONObject req = new JSONObject().put("context", YouTubeMusic.diagContext()).put("query", lq);
                    store(probes, "search_all", YouTubeMusic.rawPost("search?prettyPrint=false", req, true), true);
                    req.put("params", YouTubeMusic.SEARCH_PARAMS_SONGS);
                    store(probes, "search_songs", YouTubeMusic.rawPost("search?prettyPrint=false", req, true), true);
                }
                root.put("parsed", YouTubeMusic.diagSummary(recap, liked, mg, charts));
                root.put("frames", frames);
                root.put("playbackLog", PlaybackLog.report(m));
                root.put("responses", probes);
            } catch (Exception e) {
                err = String.valueOf(e);
            }
            final String name = "prism-diagnostics-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".json";
            Uri uri = null;
            if (err == null) {
                try {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                    v.put(MediaStore.Downloads.MIME_TYPE, "application/json");
                    v.put(MediaStore.Downloads.RELATIVE_PATH, "Download/");
                    uri = m.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (uri != null) {
                        try (OutputStream os = m.getContentResolver().openOutputStream(uri)) {
                            os.write(root.toString(1).getBytes(StandardCharsets.UTF_8));
                        }
                    }
                } catch (Exception e) {
                    err = String.valueOf(e);
                }
            }
            final Uri saved = uri;
            final String error = err;
            m.runOnUiThread(() -> {
                if (m.isFinishing()) return;
                if (saved == null) {
                    Toast.makeText(m, m.getString(R.string.diag_failed, error == null ? "" : error), Toast.LENGTH_LONG).show();
                    return;
                }
                new AlertDialog.Builder(m)
                        .setTitle(R.string.diag_saved_title)
                        .setMessage(m.getString(R.string.diag_saved_msg, name))
                        .setPositiveButton(R.string.diag_share, (d, w) -> {
                            Intent i = new Intent(Intent.ACTION_SEND);
                            i.setType("application/json");
                            i.putExtra(Intent.EXTRA_STREAM, saved);
                            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            m.startActivity(Intent.createChooser(i, name));
                        })
                        .setNegativeButton(android.R.string.ok, null)
                        .show();
            });
        });
    }

    /** One browse call: status, size and body (parsed JSON when possible). Returns the parsed body or null. */
    private static JSONObject probe(JSONObject probes, String key, String browseId, boolean auth) throws Exception {
        JSONObject req = new JSONObject().put("context", YouTubeMusic.diagContext()).put("browseId", browseId);
        return store(probes, key, YouTubeMusic.rawPost("browse?prettyPrint=false", req, auth), auth);
    }

    private static JSONObject store(JSONObject probes, String key, String[] r, boolean auth) throws Exception {
        JSONObject p = new JSONObject().put("status", r[0]).put("signedIn", auth).put("bytes", r[1].length());
        JSONObject parsed = null;
        try { parsed = new JSONObject(r[1]); } catch (Exception ignored) {}
        if (parsed != null && r[1].length() <= MAX_BODY) p.put("body", parsed);
        else p.put("bodyText", r[1].length() > MAX_BODY ? r[1].substring(0, MAX_BODY) : r[1]);
        probes.put(key, p);
        return parsed;
    }

    /** Frame report dialog with copy / reset. */
    static void showFrames(MainActivity m) {
        String text = FrameStats.report(m);
        new AlertDialog.Builder(m)
                .setTitle(R.string.frame_report)
                .setMessage(text)
                .setPositiveButton(R.string.diag_copy, (d, w) -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) m.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("frames", text));
                    Toast.makeText(m, R.string.diag_copied, Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton(R.string.diag_reset, (d, w) -> FrameStats.reset())
                .setNegativeButton(android.R.string.ok, null)
                .show();
    }

    /** Playback event log dialog with 1-tap clipboard copy and plain-text (.txt) share for mobile chat. */
    static void showPlaybackLog(MainActivity m) {
        final String text = PlaybackLog.report(m);
        android.widget.ScrollView sv = new android.widget.ScrollView(m);
        android.widget.TextView tv = new android.widget.TextView(m);
        tv.setText(text);
        tv.setTextSize(11.5f);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        int pad = Ui.dp(18);
        tv.setPadding(pad, Ui.dp(12), pad, Ui.dp(12));
        sv.addView(tv);
        sv.post(() -> sv.fullScroll(android.view.View.FOCUS_DOWN));
        new AlertDialog.Builder(m)
                .setTitle(R.string.playback_log)
                .setView(sv)
                .setPositiveButton(R.string.diag_copy, (d, w) -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) m.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("playback_log", text));
                    Toast.makeText(m, R.string.diag_copied, Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton(R.string.diag_share, (d, w) -> sharePlaybackLogTxt(m, text))
                .setNegativeButton(R.string.diag_reset, (d, w) -> {
                    PlaybackLog.clear(m);
                    Toast.makeText(m, R.string.diag_reset, Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private static void sharePlaybackLogTxt(MainActivity m, String text) {
        YouTubeMusic.IO.execute(() -> {
            final String name = "prism-playback-log-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt";
            Uri uri = null;
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                v.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
                v.put(MediaStore.Downloads.RELATIVE_PATH, "Download/");
                uri = m.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri != null) {
                    try (OutputStream os = m.getContentResolver().openOutputStream(uri)) {
                        os.write(text.getBytes(StandardCharsets.UTF_8));
                    }
                }
            } catch (Throwable ignored) {}
            final Uri saved = uri;
            m.runOnUiThread(() -> {
                if (m.isFinishing()) return;
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                if (saved != null) {
                    i.putExtra(Intent.EXTRA_STREAM, saved);
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    Toast.makeText(m, m.getString(R.string.diag_saved_msg, name), Toast.LENGTH_SHORT).show();
                } else {
                    i.putExtra(Intent.EXTRA_TEXT, text);
                }
                m.startActivity(Intent.createChooser(i, name));
            });
        });
    }
}
