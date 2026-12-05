package com.oneuibook.prism;

import android.content.Context;
import android.media.AudioManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * Lightweight circular log of playback lifecycle, buffering, stall recovery, audio focus, and service events.
 * Persists a small tail to internal storage so background kills survive into the next launch and can be copied
 * or shared as plain text on mobile.
 */
final class PlaybackLog {
    private PlaybackLog() {}

    private static final int MAX_LINES = 240;
    private static final String FILE_NAME = "playback_log.txt";
    private static final ArrayDeque<String> LINES = new ArrayDeque<>(MAX_LINES + 4);
    private static final SimpleDateFormat FMT = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);
    private static Context appCtx;
    private static boolean loaded;
    private static long lastFlushMs;

    static synchronized void init(Context c) {
        if (c == null) return;
        appCtx = c.getApplicationContext();
        if (loaded) return;
        loaded = true;
        File f = new File(appCtx.getFilesDir(), FILE_NAME);
        if (!f.exists() || f.length() <= 0) return;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            ArrayDeque<String> prev = new ArrayDeque<>();
            String line;
            while ((line = br.readLine()) != null) {
                if (line.isEmpty()) continue;
                prev.addLast(line);
                if (prev.size() > 100) prev.removeFirst();
            }
            if (!prev.isEmpty()) {
                for (String s : prev) appendLocked(s);
                appendLocked("--- new session (" + new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()) + ") ---");
            }
        } catch (Throwable ignored) {}
    }

    static synchronized void add(String tag, String msg) {
        String ts;
        synchronized (FMT) {
            ts = FMT.format(new Date());
        }
        String t = tag == null ? "APP" : tag;
        String m = msg == null ? "" : msg.replace('\n', ' ').trim();
        appendLocked(ts + " [" + t + "] " + m);
    }

    static void addAndFlush(String tag, String msg) {
        add(tag, msg);
        flushAsync(false);
    }

    static void flushAsync(boolean force) {
        final Context c;
        final String snapshot;
        synchronized (PlaybackLog.class) {
            c = appCtx;
            if (c == null) return;
            long now = SystemClock.elapsedRealtime();
            if (!force && now - lastFlushMs < 1500L) return;
            lastFlushMs = now;
            StringBuilder sb = new StringBuilder(LINES.size() * 48);
            for (String s : LINES) sb.append(s).append('\n');
            snapshot = sb.toString();
        }
        try {
            YouTubeMusic.IO.execute(() -> {
                try (FileOutputStream fos = new FileOutputStream(new File(c.getFilesDir(), FILE_NAME), false)) {
                    fos.write(snapshot.getBytes(StandardCharsets.UTF_8));
                } catch (Throwable ignored) {}
            });
        } catch (Throwable ignored) {}
    }

    private static void appendLocked(String line) {
        if (LINES.size() >= MAX_LINES) LINES.removeFirst();
        LINES.addLast(line);
    }

    static synchronized void clear(Context c) {
        LINES.clear();
        Context target = c != null ? c.getApplicationContext() : appCtx;
        if (target != null) {
            try { new File(target.getFilesDir(), FILE_NAME).delete(); } catch (Throwable ignored) {}
        }
    }

    static synchronized int size() {
        return LINES.size();
    }

    static String report(Context c) {
        Context ctx = c != null ? c.getApplicationContext() : appCtx;
        StringBuilder sb = new StringBuilder(2048);
        sb.append("NowAndThen ").append(MainActivity.VERSION)
                .append(" | ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" | Android ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("time=").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));
        if (ctx != null) {
            sb.append(" src=").append(MainActivity.source(ctx));
            try {
                PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    sb.append(" battOptIgnored=").append(pm.isIgnoringBatteryOptimizations(ctx.getPackageName()))
                            .append(" powerSave=").append(pm.isPowerSaveMode());
                }
            } catch (Throwable ignored) {}
            try {
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    sb.append(" audioMode=").append(am.getMode())
                            .append(" musicActive=").append(am.isMusicActive());
                }
            } catch (Throwable ignored) {}
        }
        sb.append('\n');
        Player.Track t = Player.track;
        sb.append("state: playing=").append(Player.playing)
                .append(" pos=").append(Player.position() / 1000L).append('s')
                .append('/').append(t == null ? 0L : t.duration / 1000L).append('s')
                .append(" repeat=").append(Player.repeat)
                .append(" shuffle=").append(Player.shuffle)
                .append(" track=").append(t == null ? "none" : (t.id + " (" + t.name + ")")).append('\n');
        sb.append("ytm: ").append(YouTubeMusic.diagPlaybackState())
                .append(" fx=").append(SoundFx.webState).append('\n');
        sb.append("---- events ----\n");
        synchronized (PlaybackLog.class) {
            if (LINES.isEmpty()) {
                sb.append("(no events yet)\n");
            } else {
                for (String s : LINES) sb.append(s).append('\n');
            }
        }
        return sb.toString();
    }
}
