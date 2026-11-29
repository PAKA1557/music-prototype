package com.oneuibook.prism;

import android.app.Activity;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.FrameMetrics;
import android.view.Window;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Optional frame-time recorder (Settings → About → Frame measurement). Every rendered frame is filed under what
 * the app was doing — which screen, and whether it was scrolling, in a page transition, or showing the player —
 * so a report shows where frames are dropped and which stage (layout, draw, GPU…) takes the time.
 */
final class FrameStats {
    private FrameStats() {}

    static final String PREF = "frame_meter";

    /** Per-activity state tag; written on the UI thread, read on the metrics thread. */
    private static volatile String screen = "start";
    private static volatile long lastScrollAt;
    private static volatile int transitions, menus;
    private static volatile boolean playerOpen;

    private static HandlerThread thread;
    private static Window.OnFrameMetricsAvailableListener listener;
    private static Window attached;
    private static final Object LOCK = new Object();
    private static final Map<String, Bucket> BUCKETS = new LinkedHashMap<>();
    private static long startedAt;

    static final class Bucket {
        int frames, janky;
        long maxNs;
        final int[] hist = new int[101];          // 1 ms bins, last one = 100 ms and more
        // where the time went in dropped frames (sums, ns)
        long jInput, jAnim, jLayout, jDraw, jSync, jCmd, jSwap, jGpu, jTotal;
    }

    static boolean enabled(Activity a) { return Settings.pref(a, PREF, false); }

    static void setScreen(String s) { screen = s; }
    static void scrolled() { lastScrollAt = SystemClock.uptimeMillis(); }
    static void transitionStarted() { transitions++; }
    static void transitionEnded() { if (transitions > 0) transitions--; }
    static void setPlayerOpen(boolean open) { playerOpen = open; }
    static void menuMorphStarted() { menus++; }
    static void menuMorphEnded() { if (menus > 0) menus--; }

    private static String tag() {
        String state;
        if (menus > 0) state = "메뉴 열기·닫기";
        else if (transitions > 0) state = "화면 전환";
        else if (SystemClock.uptimeMillis() - lastScrollAt < 150) state = "스크롤";
        else state = "정지";
        return (playerOpen ? "재생 화면" : screen) + " · " + state;
    }

    /** Starts or stops recording for this activity according to the setting. */
    static void sync(Activity a) {
        if (Build.VERSION.SDK_INT < 24 || a == null) return;
        boolean on = enabled(a);
        Window w = a.getWindow();
        if (on && attached != w) {
            stop();
            if (thread == null) { thread = new HandlerThread("frame-stats"); thread.start(); }
            final long deadlineFallback = (long) (1_000_000_000L / Math.max(30f, a.getDisplay() != null ? a.getDisplay().getRefreshRate() : 60f));
            listener = (win, m, dropped) -> record(m, deadlineFallback);
            w.addOnFrameMetricsAvailableListener(listener, new Handler(thread.getLooper()));
            attached = w;
            if (startedAt == 0) startedAt = SystemClock.uptimeMillis();
        } else if (!on) {
            stop();
        }
    }

    static void stop() {
        if (attached != null && listener != null) {
            try { attached.removeOnFrameMetricsAvailableListener(listener); } catch (Exception ignored) {}
        }
        attached = null;
        listener = null;
    }

    static void reset() {
        synchronized (LOCK) { BUCKETS.clear(); }
        startedAt = SystemClock.uptimeMillis();
    }

    private static void record(FrameMetrics m, long deadlineFallback) {
        if (m.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1) return;
        long total = m.getMetric(FrameMetrics.TOTAL_DURATION);
        long deadline = deadlineFallback;
        if (Build.VERSION.SDK_INT >= 31) {
            long d = m.getMetric(FrameMetrics.DEADLINE);
            if (d > 0) deadline = d;
        }
        boolean jank = total > deadline * 1.15;
        String t = tag();
        synchronized (LOCK) {
            Bucket b = BUCKETS.get(t);
            if (b == null) { b = new Bucket(); BUCKETS.put(t, b); }
            b.frames++;
            b.maxNs = Math.max(b.maxNs, total);
            b.hist[(int) Math.min(100, total / 1_000_000L)]++;
            if (jank) {
                b.janky++;
                b.jTotal += total;
                b.jInput += m.getMetric(FrameMetrics.INPUT_HANDLING_DURATION);
                b.jAnim += m.getMetric(FrameMetrics.ANIMATION_DURATION);
                b.jLayout += m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION);
                b.jDraw += m.getMetric(FrameMetrics.DRAW_DURATION);
                b.jSync += m.getMetric(FrameMetrics.SYNC_DURATION);
                b.jCmd += m.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION);
                b.jSwap += m.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION);
                if (Build.VERSION.SDK_INT >= 31) b.jGpu += m.getMetric(FrameMetrics.GPU_DURATION);
            }
        }
    }

    private static int pct(int[] hist, int frames, double q) {
        if (frames == 0) return 0;
        int want = (int) Math.ceil(frames * q), acc = 0;
        for (int i = 0; i < hist.length; i++) { acc += hist[i]; if (acc >= want) return i; }
        return 100;
    }

    private static String ms(long sumNs, int n) {
        return n == 0 ? "-" : String.format(Locale.US, "%.1f", sumNs / 1e6 / n);
    }

    /** Human-readable report, worst situations first. */
    static String report(Activity a) {
        StringBuilder sb = new StringBuilder();
        sb.append("기기: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" · Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        if (a != null && a.getDisplay() != null)
            sb.append("화면 주사율: ").append(Math.round(a.getDisplay().getRefreshRate())).append("Hz\n");
        sb.append("글래스 효과: ").append(Ui.glass ? "켜짐" : "꺼짐").append(" · 스타일: ").append(Ui.gStyle ? "One UI" : "기본").append('\n');
        long mins = startedAt == 0 ? 0 : (SystemClock.uptimeMillis() - startedAt) / 60000;
        sb.append("측정 시간: 약 ").append(mins).append("분\n\n");
        List<Map.Entry<String, Bucket>> list;
        synchronized (LOCK) { list = new ArrayList<>(BUCKETS.entrySet()); }
        if (list.isEmpty()) return sb.append("기록된 프레임이 없어요. 측정을 켠 채로 앱을 써 보세요.").toString();
        list.sort((x, y) -> Integer.compare(y.getValue().janky, x.getValue().janky));
        for (Map.Entry<String, Bucket> e : list) {
            Bucket b = e.getValue();
            sb.append("■ ").append(e.getKey()).append('\n');
            sb.append(String.format(Locale.US, "  프레임 %d · 끊김 %d (%.1f%%) · 중앙값 %dms · 90%% %dms · 99%% %dms · 최대 %dms%n",
                    b.frames, b.janky, b.frames == 0 ? 0 : 100.0 * b.janky / b.frames,
                    pct(b.hist, b.frames, 0.5), pct(b.hist, b.frames, 0.9), pct(b.hist, b.frames, 0.99), b.maxNs / 1_000_000L));
            if (b.janky > 0) {
                sb.append("  끊긴 프레임 평균(ms): 전체 ").append(ms(b.jTotal, b.janky))
                        .append(" · 입력 ").append(ms(b.jInput, b.janky))
                        .append(" · 애니메이션 ").append(ms(b.jAnim, b.janky))
                        .append(" · 레이아웃 ").append(ms(b.jLayout, b.janky))
                        .append(" · 그리기 ").append(ms(b.jDraw, b.janky))
                        .append(" · 동기화 ").append(ms(b.jSync, b.janky))
                        .append(" · 명령 ").append(ms(b.jCmd, b.janky))
                        .append(" · 스왑 ").append(ms(b.jSwap, b.janky));
                if (Build.VERSION.SDK_INT >= 31) sb.append(" · GPU ").append(ms(b.jGpu, b.janky));
                sb.append('\n');
            }
        }
        return sb.toString();
    }
}
