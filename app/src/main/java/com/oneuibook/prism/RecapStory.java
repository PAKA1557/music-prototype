package com.oneuibook.prism;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Recap as a full-screen story: one figure per page with its own colour field, tap right / left to move,
 * hold to pause, and a summary card at the end that can be saved and shared as an image.
 */
final class RecapStory extends FrameLayout {
    static final long PAGE_MS = 6500;

    private final MainActivity m;
    private final RecapStats.Report rep;
    private final RecapArt.Look look;
    private final List<Page> pages = new ArrayList<>();
    private final FrameLayout stage;
    private final Progress progress;
    private int index = -1;
    private long pageStart, pausedAt;
    private boolean paused;
    private int topInset = Ui.dp(28), bottomInset = Ui.dp(16);

    /** One page: a builder for its content, and optionally a painted family of its own (e.g. the top artist's). */
    private static final class Page {
        java.util.function.Function<Context, View> build;
        String family;
        /** Waits for an answer before moving on by itself (the quiz). */
        boolean waits;
        /** The cover its background takes its colours from; null: the song playing at the time. */
        String art;
        /** How long it stays before moving on by itself. */
        long ms = PAGE_MS;
        /** Fills the screen itself: no mark at the top. */
        boolean bare;
    }

    /** The current page is waiting for an answer: the timer holds at half way. */
    private boolean holding;
    /** The app's mark at the top left (hidden on pages that fill the screen themselves). */
    private LinearLayout brand;
    /** The background behind every page, coloured by each page's song. */
    private final RecapAura aura;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!isAttachedToWindow()) return;
            if (!paused) {
                long len = pages.get(index).ms;
                if (holding) pageStart = Math.max(pageStart, System.currentTimeMillis() - len / 2);
                float f = (System.currentTimeMillis() - pageStart) / (float) len;
                progress.set(index, Math.min(1f, f));
                if (f >= 1f && index < pages.size() - 1) { go(index + 1); }
            }
            postDelayed(this, 16);
        }
    };

    static void open(MainActivity m, RecapStats.Report rep, RecapArt.Look known) {
        if (rep == null || rep.empty()) return;
        Spotify.IO.execute(() -> {
            RecapStats.Data d = RecapStats.load(m);
            RecapArt.Look look = known != null ? known : RecapArt.look(m, rep, d.rows.isEmpty() ? 0 : d.rows.get(0).when);
            // the first page's colours ready before the story appears
            if (!rep.topTracks.isEmpty()) Img.cached(rep.topTracks.get(0).art, 160);
            Spotify.MAIN.post(() -> { if (!m.isFinishing()) show(m, rep, look); });
        });
    }

    private static void show(MainActivity m, RecapStats.Report rep, RecapArt.Look look) {
        // the story plays to the period's own songs, most played first, saved as the period's playlist on the way
        RecapUi.playPeriod(m, rep);
        RecapStory s = new RecapStory(m, rep, look);
        m.root.addView(s, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        s.setAlpha(0f);
        s.setScaleX(0.96f);
        s.setScaleY(0.96f);
        s.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(Ui.DECEL).start();
    }

    /** Closes an open story (back button). */
    static boolean dismiss(ViewGroup root) {
        for (int i = root.getChildCount() - 1; i >= 0; i--) {
            View v = root.getChildAt(i);
            if (v instanceof RecapStory) { ((RecapStory) v).close(); return true; }
        }
        return false;
    }

    private RecapStory(MainActivity m, RecapStats.Report rep, RecapArt.Look look) {
        super(m);
        this.m = m;
        this.rep = rep;
        this.look = look;
        setClickable(true);
        setBackgroundColor(0xFF0B0B10);
        buildPages();
        aura = new RecapAura(m);
        addView(aura, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        stage = new FrameLayout(m);
        addView(stage, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        progress = new Progress(m, pages.size());
        addView(progress, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(4), Gravity.TOP));
        TextView close = Ui.text(m, "✕", 22f, Ui.bold, 0xFFFFFFFF);
        close.setGravity(Gravity.CENTER);
        close.setOnClickListener(v -> close());
        addView(close, new LayoutParams(Ui.dp(48), Ui.dp(48), Gravity.TOP | Gravity.END));
        // the app's mark and name at the top left, level with the close button
        brand = new LinearLayout(m);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageView logo = new android.widget.ImageView(m);
        logo.setImageResource(R.drawable.ic_stat_logo);
        brand.addView(logo, new LinearLayout.LayoutParams(Ui.dp(20), Ui.dp(20)));
        TextView name = Ui.text(m, "NowAndThen", 14f, Ui.semibold, 0xFFFFFFFF);
        name.setPadding(Ui.dp(7), 0, 0, 0);
        brand.addView(name);
        LayoutParams bl = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(48), Gravity.TOP | Gravity.START);
        bl.leftMargin = Ui.dp(22);
        addView(brand, bl);
        setOnApplyWindowInsetsListener((v, ins) -> {
            topInset = ins.getSystemWindowInsetTop() + Ui.dp(10);
            bottomInset = ins.getSystemWindowInsetBottom() + Ui.dp(16);
            ((LayoutParams) progress.getLayoutParams()).topMargin = topInset;
            ((LayoutParams) close.getLayoutParams()).topMargin = topInset + Ui.dp(6);
            ((LayoutParams) brand.getLayoutParams()).topMargin = topInset + Ui.dp(6);
            progress.requestLayout();
            close.requestLayout();
            brand.requestLayout();
            return ins;
        });
        go(0);
        postDelayed(ticker, 16);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        requestApplyInsets();
    }

    void close() {
        animate().alpha(0f).scaleX(0.96f).scaleY(0.96f).setDuration(220).withEndAction(() -> {
            ViewGroup p = (ViewGroup) getParent();
            if (p != null) p.removeView(this);
        }).start();
    }

    private float downX, downY;
    private long downAt;

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                downAt = System.currentTimeMillis();
                pause(true);
                return true;
            case MotionEvent.ACTION_UP:
                pause(false);
                // up / down on the listener types: the next best fit (stays on the page)
                float dy = e.getY() - downY, dx = e.getX() - downX;
                if (Math.abs(dy) > Ui.dp(48) && Math.abs(dy) > Math.abs(dx) * 1.3f) {
                    RecapHole hole = findHole(stage);
                    if (hole != null && hole.swipe(dy < 0 ? 1 : -1)) {
                        long len = pages.get(index).ms;
                        pageStart = Math.max(pageStart, System.currentTimeMillis() - len / 2);
                        return true;
                    }
                }
                if (System.currentTimeMillis() - downAt < 300) {
                    if (downX < getWidth() / 3f) go(Math.max(0, index - 1));
                    else if (index < pages.size() - 1) go(index + 1);
                    else close();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                pause(false);
                return true;
        }
        return super.onTouchEvent(e);
    }

    private static RecapHole findHole(View v) {
        if (v instanceof RecapHole) return (RecapHole) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = g.getChildCount() - 1; i >= 0; i--) { RecapHole h = findHole(g.getChildAt(i)); if (h != null) return h; }
        }
        return null;
    }

    private void pause(boolean p) {
        if (p == paused) return;
        paused = p;
        if (p) pausedAt = System.currentTimeMillis();
        else pageStart += System.currentTimeMillis() - pausedAt;
    }

    private void go(int i) {
        if (i < 0 || i >= pages.size()) return;
        boolean forward = i >= index;
        index = i;
        pageStart = System.currentTimeMillis();
        for (int k = 0; k < pages.size(); k++) progress.set(k, k < i ? 1f : 0f);
        Page pg = pages.get(i);
        holding = pg.waits;
        View old0 = stage.getChildCount() > 0 ? stage.getChildAt(stage.getChildCount() - 1) : null;
        colour(i, old0 == null);
        View content = pg.build.apply(m);
        FrameLayout layer = new FrameLayout(m);
        layer.setClipChildren(false);
        layer.setClipToPadding(false);
        LayoutParams cl = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        // the insets may not have reached this view (a parent can take them first): ask the window for the bars too,
        // so text never ends up under the navigation bar
        android.view.WindowInsets wi = getRootWindowInsets();
        if (wi != null) {
            topInset = Math.max(topInset, wi.getSystemWindowInsetTop() + Ui.dp(10));
            bottomInset = Math.max(bottomInset, wi.getSystemWindowInsetBottom() + Ui.dp(16));
        }
        cl.topMargin = topInset + Ui.dp(pg.bare ? 40 : 58);
        ((LayoutParams) brand.getLayoutParams()).topMargin = topInset + Ui.dp(6);
        brand.animate().alpha(pg.bare ? 0f : 1f).setDuration(250).start();
        cl.bottomMargin = bottomInset;
        // tablets lying down (and other wide windows): the page keeps a phone's proportions in the middle, the
        // background still fills the screen
        int sw = getWidth() > 0 ? getWidth() : Ui.screenW, sh = getHeight() > 0 ? getHeight() : Ui.screenH;
        if (sw > sh * 0.75f) {
            cl.width = Math.round(sh * 0.58f);
            cl.gravity = Gravity.CENTER_HORIZONTAL;
        }
        layer.addView(content, cl);
        View old = old0;
        diveOut(old, forward);
        stage.addView(layer);
        // diving in: the new page comes up from deep inside (or, going back, from in front)
        layer.setAlpha(0f);
        layer.setScaleX(forward ? 0.78f : 1.25f);
        layer.setScaleY(forward ? 0.78f : 1.25f);
        layer.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(560).setStartDelay(old == null ? 0 : 90)
                .setInterpolator(Ui.DECEL).start();
        if (old != null && forward && index == 1) flash();
        // children rise in one after another
        if (content instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) content;
            for (int k = 0; k < g.getChildCount(); k++) {
                View c = g.getChildAt(k);
                if ("own".equals(c.getTag())) continue;
                c.setTranslationY(Ui.dpf(10));
                c.animate().translationY(0).setStartDelay(120L + k * 130L).setDuration(700).setInterpolator(Ui.DECEL).start();
                RecapViews.focusIn(c, 120L + k * 130L, 700);
            }
        }
    }

    /**
     * The background takes the page's song colours: its own cover, or the song playing now. A cover with almost no
     * colour borrows the period's top song instead, so a black and white sleeve never leaves the page grey.
     */
    private void colour(int i, boolean first) {
        String url = pages.get(i).art;
        if (url == null) {
            // a page without a cover of its own borrows one of the top songs', a different one each page, so the
            // colours keep changing as the story goes (not all in the colours of whatever is playing)
            List<String> arts = new ArrayList<>();
            for (RecapStats.Rank s : rep.topTracks) if (s.art != null && !arts.contains(s.art) && arts.size() < 8) arts.add(s.art);
            if (!arts.isEmpty()) url = arts.get(i % arts.size());
        }
        if (url == null && Player.track != null) url = Player.track.art != null ? Player.track.art : Player.track.artSmall;
        String fallback = rep.topTracks.isEmpty() ? null : rep.topTracks.get(0).art;
        if (url == null) url = fallback;
        final String u = url;
        final int at = i;
        Img.load(u, 160, b -> {
            if (index != at) return;
            int[] c = RecapAura.palette(b);
            if (c != null) { if (first) aura.jump(c); else aura.set(c); return; }
            if (fallback == null || fallback.equals(u)) { aura.set(RecapAura.NONE); return; }
            Img.load(fallback, 160, fb -> {
                if (index != at) return;
                int[] f = RecapAura.palette(fb);
                aura.set(f != null ? f : RecapAura.NONE);
            });
        });
        // the next page's cover, ready before it is needed
        if (i + 1 < pages.size() && pages.get(i + 1).art != null) Img.load(pages.get(i + 1).art, 160, x -> {});
    }

    /**
     * The page being left rushes past the viewer: it grows and fades, so the eye falls through into the next page.
     */
    private void diveOut(View old, boolean forward) {
        if (old == null) return;
        old.animate().cancel();
        float to = forward ? 1.7f : 0.7f;
        old.animate().alpha(0f).scaleX(to).scaleY(to).setStartDelay(0).setDuration(forward ? 420 : 360).setInterpolator(Ui.ACCEL)
                .withEndAction(() -> stage.removeView(old)).start();
    }

    /** A white flash as the opening hands over to the story proper. */
    private void flash() {
        View f = new View(getContext());
        f.setBackgroundColor(0xFFFFFFFF);
        f.setAlpha(0f);
        addView(f, 1, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        f.animate().alpha(0.85f).setDuration(140).withEndAction(() ->
                f.animate().alpha(0f).setDuration(420).withEndAction(() -> removeView(f)).start()).start();
    }

    // ------------------------------------------------------------------ pages

    /** Cover for the next page's background colours; reset after each page (null: the song playing). */
    private String nextArt;

    private void add(String family, java.util.function.Function<Context, View> b) {
        Page p = new Page();
        p.family = family; p.build = b;
        p.art = nextArt;
        nextArt = null;
        pages.add(p);
    }

    /**
     * A page's column. Everything sits left-aligned; a "centred" page keeps its text low on the screen, where the
     * background is darkest and the art above has room.
     */
    private static LinearLayout column(Context c, int gravity) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(gravity == Gravity.CENTER ? Gravity.BOTTOM | Gravity.START : Gravity.TOP | Gravity.START);
        l.setPadding(Ui.dp(26), Ui.dp(12), Ui.dp(26), Ui.dp(34));
        return l;
    }

    private static TextView t(Context c, String s, float sp, android.graphics.Typeface tf, int color) {
        TextView v = Ui.text(c, s, sp, tf, color);
        v.setSingleLine(false);
        v.setGravity(Gravity.START);
        return v;
    }

    /** The small line above a page's main fact. */
    private static TextView kicker(Context c, String s) { return t(c, s, 14f, RecapViews.light(), RecapViews.SOFT); }

    /** The main fact: big and heavy. */
    private static TextView head(Context c, String s, float sp) {
        TextView v = t(c, s, sp, Ui.heavy, RecapViews.TEXT);
        v.setLetterSpacing(-0.035f);
        v.setLineSpacing(0, 0.95f);
        return v;
    }

    /** Details: small, light, at 82 %. */
    private static TextView body(Context c, String s) {
        TextView v = t(c, s, 14f, RecapViews.light(), RecapViews.SOFT);
        v.setLineSpacing(0, 1.12f);
        return v;
    }

    /** Label / value rows split by hairlines. */
    private static View rows(Context c, String[][] kv) {
        LinearLayout g = new LinearLayout(c);
        g.setOrientation(LinearLayout.VERTICAL);
        View top = new View(c);
        top.setBackgroundColor(0x38FFFFFF);
        g.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(1) / 2)));
        for (String[] e : kv) g.addView(statLine(c, e[0], e[1]));
        return g;
    }

    /**
     * The page's cover in the middle of the page, about two thirds of the width: lifted off the background by a
     * shadow, settling in and then very slowly coming closer. Round for an artist.
     */
    private static View cover(Context c, String url, boolean round) {
        FrameLayout f = new FrameLayout(c);
        f.setClipChildren(false);
        int size = Math.round(Math.min(Ui.screenW > 0 ? Ui.screenW : Ui.dp(393), Ui.dp(520)) * 0.64f);
        Img.ArtView a = new Img.ArtView(c, round ? 0 : 10);
        a.circle = round;
        a.setUrl(url);
        a.setElevation(Ui.dpf(24));
        android.graphics.drawable.GradientDrawable o = new android.graphics.drawable.GradientDrawable();
        o.setShape(round ? android.graphics.drawable.GradientDrawable.OVAL : android.graphics.drawable.GradientDrawable.RECTANGLE);
        o.setCornerRadius(Ui.dpf(10));
        o.setColor(0x33000000);
        a.setBackground(o);
        a.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
        f.addView(a, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        a.setScaleX(0.9f); a.setScaleY(0.9f); a.setAlpha(0f);
        a.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(250).setDuration(700).setInterpolator(Ui.DECEL)
                .withEndAction(() -> a.animate().scaleX(1.05f).scaleY(1.05f).setStartDelay(0).setDuration(14000).setInterpolator(null).start()).start();
        return f;
    }

    /** The page's cover filling the top of the screen, up under the progress bar, fading into the page. */
    private void bleed(FrameLayout f, String url, boolean round) {
        f.setClipChildren(false);
        RecapViews.FadeArt art = new RecapViews.FadeArt(f.getContext(), url, round);
        int sh = getHeight() > 0 ? getHeight() : Ui.screenH;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(sh * 0.62f), Gravity.TOP);
        lp.topMargin = -(topInset + Ui.dp(40));
        f.addView(art, lp);
    }

    /**
     * A page in three parts: the fact at the top, its picture in the middle of what is left over, the details at the
     * foot. Without a picture the details still sit at the foot, so the page is never one lump at the bottom.
     */
    private static LinearLayout stage(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.TOP | Gravity.START);
        l.setPadding(Ui.dp(26), Ui.dp(16), Ui.dp(26), Ui.dp(34));
        l.setClipChildren(false);
        return l;
    }

    /** The middle of a {@link #stage}: {@code vis} centred in the room left (heightDp 0: its own height), or room only. */
    private static void middle(LinearLayout l, View vis, int heightDp) {
        Context c = l.getContext();
        FrameLayout f = new FrameLayout(c);
        f.setClipChildren(false);
        if (vis != null) f.addView(vis, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                heightDp > 0 ? Ui.dp(heightDp) : ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lp.topMargin = lp.bottomMargin = Ui.dp(20);
        l.addView(f, lp);
    }

    /** A cover and the words that go with it, kept together in the middle of the page. */
    private static LinearLayout group(Context c, View cover) {
        LinearLayout g = new LinearLayout(c);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setClipChildren(false);
        g.addView(cover, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return g;
    }

    /** An object over a chart, as one middle (the chart may be null). */
    private static View withChart(View obj, View chart, int chartDp) {
        Context c = obj.getContext();
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setClipChildren(false);
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        v.addView(obj);
        if (chart != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(chartDp));
            lp.topMargin = Ui.dp(14);
            v.addView(chart, lp);
        }
        return v;
    }

    /** Listening per day across the period (by week when it is longer than two months); null when there is nothing. */
    private static View daysChart(Context c, RecapStats.Report r) {
        if (r.period.kind == RecapStats.ALL || r.dayMs.isEmpty()) return null;
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.setTimeInMillis(r.period.start);
        long stop = Math.min(r.period.end, System.currentTimeMillis());
        List<Long> v = new ArrayList<>();
        List<Long> when = new ArrayList<>();
        while (cal.getTimeInMillis() < stop && v.size() < 400) {
            Long ms = r.dayMs.get(RecapStats.dayOf(cal.getTimeInMillis()));
            when.add(cal.getTimeInMillis());
            v.add(ms == null ? 0L : ms);
            cal.add(java.util.Calendar.DAY_OF_MONTH, 1);
        }
        if (v.size() < 2) return null;
        int per = v.size() > 62 ? 7 : 1;
        int n = (v.size() + per - 1) / per, peak = 0;
        long[] vals = new long[n];
        for (int i = 0; i < v.size(); i++) vals[i / per] += v.get(i);
        for (int i = 0; i < n; i++) if (vals[i] > vals[peak]) peak = i;
        return new RecapViews.Line(c, vals, peak);
    }

    /** A month as a calendar, the longest run of days in a row lit; null for longer periods. */
    private static View streakCalendar(Context c, RecapStats.Report r) {
        if (r.period.kind != RecapStats.MONTH) return null;
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.setTimeInMillis(r.period.start);
        int lead = (cal.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7;   // Monday first
        int days = cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH);
        boolean[] on = new boolean[days], run = new boolean[days];
        long r0 = r.longestStreak > 0 ? RecapStats.dayOf(r.streakStart) : Long.MAX_VALUE;
        int inRun = 0;
        for (int i = 0; i < days; i++) {
            long d = RecapStats.dayOf(cal.getTimeInMillis());
            Long ms = r.dayMs.get(d);
            on[i] = ms != null && ms > 0;
            if (d == r0) inRun = r.longestStreak;
            if (inRun > 0) { run[i] = true; inRun--; }
            cal.add(java.util.Calendar.DAY_OF_MONTH, 1);
        }
        return new RecapViews.Calendar(c, lead, on, run, c.getResources().getStringArray(R.array.rc_weekdays));
    }

    /** The covers of the period's most played songs, for the first page. */
    private static View coverMosaic(Context c, RecapStats.Report r) {
        List<String> u = new ArrayList<>();
        for (RecapStats.Rank s : r.topTracks) if (s.art != null && !u.contains(s.art) && u.size() < 9) u.add(s.art);
        if (u.size() < 3) return null;
        return RecapViews.mosaic(c, u.subList(0, u.size() / 3 * 3), 3);
    }

    private static LinearLayout.LayoutParams gap(int dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(dp);
        return lp;
    }

    private static View art(Context c, String url, int sizeDp, boolean round) {
        Img.ArtView a = new Img.ArtView(c, round ? sizeDp / 2f : 18);
        a.circle = round;
        a.setUrl(url);
        a.setElevation(Ui.dpf(12));
        a.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(sizeDp), Ui.dp(sizeDp)));
        return a;
    }

    /** A number that counts up when shown. */
    private static TextView counter(Context c, long value, float sp) {
        TextView v = t(c, "0", sp, Ui.heavy, 0xFFFFFFFF);
        v.setLetterSpacing(-0.04f);
        v.post(() -> Ui.animate(0f, 1f, 1100, Ui.DECEL, a ->
                v.setText(String.format(Locale.getDefault(), "%,d", Math.round(value * (float) a.getAnimatedValue())))));
        return v;
    }

    /** A page's subject and its words in a column, centred (a cover page). */
    private static LinearLayout centred(Context c) {
        LinearLayout g = new LinearLayout(c);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setGravity(Gravity.CENTER_HORIZONTAL);
        g.setClipChildren(false);
        return g;
    }

    /** A page's figure and its words in a column, from the left (a figures page). */
    private static LinearLayout lefted(Context c) {
        LinearLayout g = centred(c);
        g.setGravity(Gravity.START);
        return g;
    }

    private static TextView cText(TextView v) { v.setGravity(Gravity.CENTER_HORIZONTAL); return v; }

    private static LinearLayout.LayoutParams at(int topDp, boolean centre) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(topDp);
        if (centre) lp.gravity = Gravity.CENTER_HORIZONTAL;
        return lp;
    }

    /**
     * The column in the middle of the page, its parts coming into focus one after another (the page's own rise-in
     * leaves it alone).
     */
    private static void hero(LinearLayout l, LinearLayout g) {
        middle(l, g, 0);
        l.getChildAt(l.getChildCount() - 1).setTag("own");
        for (int k = 0; k < g.getChildCount(); k++) {
            View v = g.getChildAt(k);
            v.setTranslationY(Ui.dpf(10));
            v.animate().translationY(0).setStartDelay(150L + k * 220L).setDuration(800).setInterpolator(Ui.DECEL).start();
            RecapViews.focusIn(v, 150L + k * 220L, 800);
        }
    }

    /** A big number that counts up, and its unit small and light beside it. */
    private static LinearLayout figure(Context c, long value, float sp, String unit, boolean centre) {
        LinearLayout num = new LinearLayout(c);
        num.setGravity(Gravity.BOTTOM);
        TextView n = counter(c, value, sp);
        n.setIncludeFontPadding(false);
        num.addView(n);
        TextView u = t(c, unit, Math.max(16f, sp * 0.24f), RecapViews.light(), RecapViews.SOFT);
        u.setPadding(Ui.dp(8), 0, 0, Math.round(sp * 0.12f * Ui.density));
        num.addView(u, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return num;
    }

    private void buildPages() {
        final RecapStats.Report r = rep;
        final String per = RecapUi.period(m, r.period);
        final int accent = Ui.ACCENT;

        nextArt = r.topTracks.isEmpty() ? null : r.topTracks.get(0).art;
        final String firstArt = nextArt;
        // 1. the period, under the top song's cover
        add(null, c -> {
            LinearLayout l = stage(c);
            LinearLayout g = centred(c);
            View cov = firstArt != null ? RecapViews.coverHero(c, firstArt, false, 0.6f) : coverMosaic(c, r);
            if (cov != null) g.addView(cov, at(0, true));
            g.addView(cText(kicker(c, c.getString(R.string.rc_story_intro_kicker))), at(cov != null ? 34 : 0, true));
            g.addView(cText(head(c, per, 58f)), at(6, true));
            String range = RecapUi.range(r.period);
            if (!range.isEmpty()) g.addView(cText(body(c, range)), at(8, true));
            hero(l, g);
            return l;
        });

        // 2. the minutes, over the days drawn as a line of light
        add(null, c -> {
            LinearLayout l = stage(c);
            LinearLayout g = lefted(c);
            g.addView(kicker(c, c.getString(R.string.rc_story_time_kicker)));
            g.addView(figure(c, Math.round(r.totalMs / 60_000.0), 92f, c.getString(R.string.rc_minutes_word), false), at(2, false));
            View days = daysChart(c, r);
            if (days != null) {
                LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(130));
                dl.topMargin = Ui.dp(34);
                g.addView(days, dl);
            }
            hero(l, g);
            return l;
        });

        if (r.prev != null && r.period.kind != RecapStats.ALL && r.prevTotalMs > 0) addCompare(r);

        if (r.topArtists.size() >= 3) addQuiz(r.topArtists);

        if (!r.topArtists.isEmpty()) {
            RecapStats.Rank a = r.topArtists.get(0);
            nextArt = a.art;
            add(null, c -> {
                LinearLayout l = stage(c);
                LinearLayout g = centred(c);
                g.addView(RecapViews.coverHero(c, a.art, true, 0.58f), at(0, true));
                g.addView(cText(kicker(c, c.getString(R.string.rc_story_top_artist))), at(34, true));
                g.addView(cText(head(c, a.name, 44f)), at(6, true));
                hero(l, g);
                return l;
            });
            nextArt = a.art;
            if (r.topArtists.size() >= 6) add(null, c -> bubblePage(c, r));
            else if (r.topArtists.size() >= 3) add(null, c -> rankPage(c, c.getString(R.string.recap_top_artists), r.topArtists, true, r.artists));
        }

        if (!r.topTracks.isEmpty()) {
            RecapStats.Rank s = r.topTracks.get(0);
            nextArt = s.art;
            add(null, c -> {
                LinearLayout l = stage(c);
                LinearLayout g = centred(c);
                g.addView(RecapViews.coverHero(c, s.art, false, 0.6f), at(0, true));
                g.addView(cText(kicker(c, c.getString(R.string.rc_story_top_track))), at(34, true));
                g.addView(cText(head(c, s.name, 40f)), at(6, true));
                if (s.sub != null) g.addView(cText(body(c, s.sub)), at(6, true));
                hero(l, g);
                return l;
            });
            if (r.topTracks.size() >= 3) { nextArt = s.art; add(null, c -> rankPage(c, c.getString(R.string.recap_top_tracks), r.topTracks, false, r.uniqueTracks)); }
        }

        if (r.exactEvents > 0) {
            int peak = 0;
            for (int i = 0; i < 24; i++) if (r.hourMs[i] > r.hourMs[peak]) peak = i;
            final int ph = peak;
            // 9. the busiest hour, over a dial of the 24 hours
            add(null, c -> {
                LinearLayout l = stage(c);
                LinearLayout g = lefted(c);
                g.addView(kicker(c, c.getString(R.string.rc_story_clock_kicker)));
                g.addView(head(c, RecapUi.hourLabel(c, ph), 72f), at(2, false));
                String[] marks = new String[4];
                for (int k = 0; k < 4; k++) marks[k] = RecapUi.hourLabel(c, k * 6);
                LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dl.topMargin = Ui.dp(30);
                g.addView(new RecapViews.Dial(c, r.hourMs, ph, marks), dl);
                hero(l, g);
                return l;
            });
        }

        if (!r.newArtists.isEmpty() || !r.newTracks.isEmpty()) {
            RecapStats.Rank nt = r.newTracks.isEmpty() ? null : r.newTracks.get(0);
            nextArt = nt != null ? nt.art : null;
            // 10. what was new: the best new song's cover, and how many artists were new
            add(null, c -> {
                LinearLayout l = stage(c);
                boolean cov = nt != null && nt.art != null;
                LinearLayout g = cov ? centred(c) : lefted(c);
                if (cov) g.addView(RecapViews.coverHero(c, nt.art, false, 0.5f), at(0, true));
                g.addView(cov ? cText(kicker(c, c.getString(R.string.rc_story_discovery_kicker))) : kicker(c, c.getString(R.string.rc_story_discovery_kicker)), at(cov ? 30 : 0, cov));
                g.addView(figure(c, r.newArtists.size(), cov ? 64f : 92f, c.getString(R.string.rc_story_new_artists), cov), at(2, cov));
                if (nt != null) {
                    TextView best = body(c, c.getString(R.string.rc_story_best_new) + " · " + nt.name);
                    g.addView(cov ? cText(best) : best, at(10, cov));
                }
                hero(l, g);
                return l;
            });
        }

        if (r.exactEvents > 0 && r.longestStreak > 0) {
            // 11. the longest run of days, over the month's calendar
            add(null, c -> {
                LinearLayout l = stage(c);
                LinearLayout g = lefted(c);
                g.addView(kicker(c, c.getString(R.string.rc_story_habits)));
                g.addView(figure(c, r.longestStreak, 92f, c.getString(R.string.rc_story_streak), false), at(2, false));
                View cal = streakCalendar(c, r);
                if (cal != null) {
                    LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    cl.topMargin = Ui.dp(32);
                    g.addView(cal, cl);
                }
                hero(l, g);
                return l;
            });
        }

        add(null, c -> hookedPage(c, r));

        final String[] persona = persona(m, r);
        // the seven types round a blue hole: they say hello, jump in, and a card comes up with yours
        add(null, c -> {
            FrameLayout f = new FrameLayout(c);
            f.setClipChildren(false);
            boolean over = RecapIds.issues(r.period, System.currentTimeMillis());
            if (over) RecapIds.issue(c, r.period, personaIndex(r));
            f.addView(new RecapHole(c, topTypes(r), typeScores(r), r.period.kind == RecapStats.YEAR,
                    c.getString(over ? R.string.rc_ids_added : R.string.rc_ids_later), persona[1],
                    c.getString(R.string.rc_story_diversity, Math.round(r.diversity * 100), RecapUi.pct(r.concentration))));
            return f;
        });
        pages.get(pages.size() - 1).ms = RecapHole.PAGE_MS;
        pages.get(pages.size() - 1).bare = true;

        nextArt = r.topTracks.isEmpty() ? null : r.topTracks.get(0).art;
        add(null, c -> {
            FrameLayout f = new FrameLayout(c);
            f.setClipChildren(false);
            LinearLayout stack = new LinearLayout(c);
            stack.setOrientation(LinearLayout.VERTICAL);
            stack.setClipChildren(false);
            View card = summaryCard(c, r, null);
            card.setTag("keep");   // it carries its own picture and white text
            stack.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            sl.leftMargin = sl.rightMargin = Ui.dp(22);
            sl.bottomMargin = Ui.dp(40);
            f.addView(stack, sl);
            TextView share = RecapUi.pill(c, c.getString(R.string.rc_share_card), 0xFFFFFFFF, 0xFF111111);
            share.setOnClickListener(v -> shareSummary(m, r, null));
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(46), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            bl.bottomMargin = Ui.dp(8);
            f.addView(share, bl);
            return f;
        });
    }

    /** The busiest listening hour is at night (18:00 - 05:59). */
    private static boolean nightPeak(RecapStats.Report r) {
        int peak = 0;
        for (int i = 0; i < 24; i++) if (r.hourMs[i] > r.hourMs[peak]) peak = i;
        return peak < 6 || peak >= 18;
    }

    private static View statLine(Context c, String k, String v) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(11), 0, Ui.dp(11));
        r.setBackground(RecapViews.hairline());
        r.addView(Ui.text(c, k, 15f, Ui.regular, RecapViews.SOFT), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView vt = Ui.text(c, v, 15.5f, Ui.bold, 0xFFFFFFFF);
        vt.setMaxWidth(Ui.dp(200));
        r.addView(vt);
        return r;
    }

    private static View miniRow(Context c, RecapStats.Rank r) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        View a = art(c, r.art, 52, false);
        a.setElevation(0);
        row.addView(a);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(12), 0, 0, 0);
        col.addView(Ui.text(c, r.name, 16f, Ui.semibold, 0xFFFFFFFF));
        col.addView(Ui.text(c, (r.sub == null ? "" : r.sub + " · ") + c.getString(R.string.recap_plays, r.plays), 13.5f, Ui.regular, RecapViews.SOFT));
        row.addView(col, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    /** Numbered top five with pictures; the first a little larger. */
    private static View rankPage(Context c, String title, List<RecapStats.Rank> list, boolean round, int total) {
        LinearLayout l = column(c, Gravity.TOP);
        l.setPadding(l.getPaddingLeft(), Ui.dp(28), l.getPaddingRight(), l.getPaddingBottom());
        l.addView(kicker(c, title));
        l.addView(head(c, c.getString(round ? R.string.rc_story_of_artists : R.string.rc_story_of_songs, Math.max(total, list.size())), 30f), gap(4));
        LinearLayout rl = new LinearLayout(c);
        rl.setOrientation(LinearLayout.VERTICAL);
        rl.setBackground(RecapViews.glass(24));
        rl.setPadding(Ui.dp(16), Ui.dp(10), Ui.dp(16), Ui.dp(10));
        for (int i = 0; i < Math.min(5, list.size()); i++) rl.addView(rankRow(c, i, list.get(i), round, null));
        middle(l, rl, 0);
        return l;
    }

    /** One row of a ranking: number, picture, name over a detail, and the share at the right end. */
    private static View rankRow(Context c, int i, RecapStats.Rank r, boolean round, String value) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
        TextView n = Ui.text(c, String.valueOf(i + 1), 14f, Ui.medium, RecapViews.SOFT);
        n.setMinWidth(Ui.dp(22));
        row.addView(n);
        int sz = i == 0 ? 62 : 48;
        View a = art(c, r.art, sz, round);
        a.setElevation(Ui.dpf(3));
        row.addView(a);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(12), 0, Ui.dp(8), 0);
        TextView nm = Ui.text(c, r.name, i == 0 ? 18f : 16f, Ui.semibold, 0xFFFFFFFF);
        col.addView(nm);
        String sub = round || r.sub == null ? "" : r.sub;
        if (!sub.isEmpty()) col.addView(Ui.text(c, sub, 13.5f, RecapViews.light(), RecapViews.SOFT));
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (value != null) row.addView(Ui.text(c, value, 13.5f, RecapViews.light(), RecapViews.SOFT));
        return row;
    }

    /** A one-word listener type and its explanation, from the period's figures. */
    static String[] persona(Context c, RecapStats.Report r) {
        int k = personaIndex(r);
        String[] names = c.getResources().getStringArray(R.array.rc_personas);
        String[] notes = c.getResources().getStringArray(R.array.rc_persona_notes);
        return new String[]{names[k], notes[k]};
    }

    /** The hour page's object: -1 at random, 0 the elevator, 1 the snake (tests pick one). */

    /** Number of listener types (rc_personas). */
    static final int TYPES = 8;

    private static float clamp01(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }

    /**
     * How strongly the period's figures fit each listener type, 0..1 (index into rc_personas): replayer, adventurer,
     * one-and-only, night owl, miracle morning, omnivore, heavy listener, trendsetter.
     */
    static float[] typeScores(RecapStats.Report r) {
        float[] s = new float[TYPES];
        long total = 0;
        for (long v : r.hourMs) total += v;
        float rs = r.repeatShare();
        s[0] = Math.max(clamp01(rs / 0.35f), clamp01((r.mostRepeatedRun - 1) / 6f));
        s[1] = clamp01(r.discoveryShare / 0.5f);
        s[2] = clamp01((r.concentration - 0.3f) / 0.45f);
        if (r.exactEvents > 0 && total > 0) {
            long night = 0, morning = 0;
            for (int h : new int[]{22, 23, 0, 1, 2, 3}) night += r.hourMs[h];
            for (int h = 5; h <= 9; h++) morning += r.hourMs[h];
            s[3] = clamp01(night / (float) total / 0.35f);
            s[4] = clamp01(morning / (float) total / 0.3f);
        }
        s[5] = clamp01((r.diversity - 0.5f) / 0.4f);
        long end = Math.min(r.period.end, System.currentTimeMillis());
        float days = r.period.kind == RecapStats.ALL ? 0 : Math.max(1f, (end - r.period.start) / 86_400_000f);
        s[6] = days == 0 ? 0.4f : clamp01(r.totalMs / days / 3_600_000f / 2.5f);
        // only when enough of the listening has a known release year
        if (r.recentShare >= 0) s[7] = clamp01(r.recentShare / 0.5f) * clamp01(r.knownYearShare / 0.3f);
        return s;
    }

    /** The three types that fit best, best first. */
    static int[] topTypes(RecapStats.Report r) {
        float[] s = typeScores(r);
        Integer[] idx = new Integer[TYPES];
        for (int i = 0; i < TYPES; i++) idx[i] = i;
        // ties go to the earlier type
        java.util.Arrays.sort(idx, (a, b) -> s[a] != s[b] ? Float.compare(s[b], s[a]) : Integer.compare(a, b));
        return new int[]{idx[0], idx[1], idx[2]};
    }

    /** The listener type the period's figures fit best (index into rc_personas). */
    static int personaIndex(RecapStats.Report r) { return topTypes(r)[0]; }

    // ------------------------------------------------------------------ what you were hooked on

    /**
     * The keyboard player playing away, and what the period was spent on: the top artist of each month, or for a
     * single month its three most played songs.
     */
    private static View hookedPage(Context c, RecapStats.Report r) {
        LinearLayout l = stage(c);
        List<String[]> rows = new ArrayList<>();
        boolean months = r.monthlyArtists.size() >= 2;
        if (months) {
            List<String> ms = new ArrayList<>(r.monthlyArtists.keySet());
            java.util.Collections.sort(ms);
            for (String ym : ms.subList(Math.max(0, ms.size() - 5), ms.size())) {
                List<RecapStats.Rank> top = r.monthlyArtists.get(ym);
                if (top != null && !top.isEmpty()) rows.add(new String[]{monthLabel(ym), top.get(0).name, top.get(0).art});
            }
        } else {
            for (int i = 0; i < Math.min(3, r.topTracks.size()); i++) {
                RecapStats.Rank t = r.topTracks.get(i);
                rows.add(new String[]{String.valueOf(i + 1), t.name, t.art});
            }
        }
        l.addView(kicker(c, c.getString(R.string.rc_hooked_kicker)));
        l.addView(head(c, c.getString(months ? R.string.rc_hooked_months : R.string.rc_hooked_songs), 32f), gap(4));
        middle(l, RecapViews.timeline(c, rows, months), 0);
        return l;
    }

    /** "2026-06" as the short month name of the language ("6월", "Jun", "6月"). */
    private static String monthLabel(String ym) {
        try {
            java.util.Calendar cal = java.util.Calendar.getInstance();
            cal.set(Integer.parseInt(ym.substring(0, 4)), Integer.parseInt(ym.substring(5, 7)) - 1, 1);
            return new java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMM"),
                    Locale.getDefault()).format(cal.getTime());
        } catch (Exception e) { return ym; }
    }

    // ------------------------------------------------------------------ bubbles and the comparison

    /** Every artist of the period as a bubble of their picture, the bigger the more listened, over the top three. */
    private static View bubblePage(Context c, RecapStats.Report r) {
        LinearLayout l = column(c, Gravity.TOP);
        l.setPadding(l.getPaddingLeft(), Ui.dp(28), l.getPaddingRight(), l.getPaddingBottom());
        l.setClipChildren(false);
        l.addView(kicker(c, c.getString(R.string.recap_top_artists)));
        l.addView(head(c, c.getString(R.string.rc_bubbles_title, Math.max(r.artists, r.topArtists.size())), 28f), gap(4));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bl.topMargin = Ui.dp(6);
        bl.bottomMargin = Ui.dp(24);
        l.addView(new RecapFx.Bubbles(c, r.topArtists, 16), bl);
        return l;
    }

    /**
     * This period against the one before: a lit sign rolls back to the earlier period and returns, then two bars
     * grow, the earlier one first, and the verdict lands.
     */
    private void addCompare(RecapStats.Report r) {
        add(null, c -> {
            String[] prevNames = c.getResources().getStringArray(R.array.rc_prev_name);
            String prevName = prevNames[r.period.kind];
            String cur = RecapUi.period(c, r.period), prev = RecapUi.period(c, r.prev);
            LinearLayout l = stage(c);
            LinearLayout g = lefted(c);
            g.addView(kicker(c, c.getString(R.string.rc_compare_kicker, prevName)));
            int pct = Math.round(r.deltaMs() * 100);
            g.addView(head(c, (pct >= 0 ? "+" : "\u2212") + Math.abs(pct) + "%", 92f), at(2, false));
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(120));
            pl.topMargin = Ui.dp(34);
            g.addView(new RecapViews.Pair(c, prev, r.prevTotalMs, cur, r.totalMs), pl);
            hero(l, g);
            return l;
        });
    }

    private static LinearLayout.LayoutParams wide(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(topDp);
        return lp;
    }

    // ------------------------------------------------------------------ props and the quiz

    /**
     * "Guess your top artist": the card lands face down, turns over, and three names appear (the top three, shuffled).
     * The story waits for a pick, then shows whether it was right and moves on to the answer page.
     */
    private void addQuiz(List<RecapStats.Rank> top) {
        List<RecapStats.Rank> choices = new ArrayList<>(top.subList(0, 3));
        java.util.Collections.shuffle(choices);
        final RecapStats.Rank answer = top.get(0);
        add(null, c -> {
            LinearLayout l = stage(c);
            l.addView(kicker(c, c.getString(R.string.rc_quiz_kicker)));
            l.addView(head(c, c.getString(R.string.rc_quiz_artist), 30f), gap(6));
            TextView verdict = t(c, " ", 16f, Ui.regular, RecapViews.SOFT);
            LinearLayout opts = new LinearLayout(c);
            opts.setOrientation(LinearLayout.VERTICAL);
            opts.setAlpha(0f);
            // the choices as a plain list split by hairlines; the answer gets a check, a wrong pick a cross
            List<LinearLayout> rowsV = new ArrayList<>();
            List<TextView> marks = new ArrayList<>();
            for (RecapStats.Rank ch : choices) {
                LinearLayout row = new LinearLayout(c);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(Ui.dp(58));
                row.setBackground(RecapViews.hairline());
                TextView name = t(c, ch.name, 19f, Ui.semibold, RecapViews.TEXT);
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView mark = t(c, "", 18f, Ui.bold, RecapViews.TEXT);
                row.addView(mark);
                rowsV.add(row);
                marks.add(mark);
                opts.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                row.setOnClickListener(v -> {
                    if (!holding) return;
                    holding = false;
                    // a little time to see the result, then on to the answer
                    pageStart = System.currentTimeMillis() - PAGE_MS * 5 / 8;
                    boolean right = ch == answer;
                    for (int k = 0; k < rowsV.size(); k++) {
                        LinearLayout rv = rowsV.get(k);
                        rv.setClickable(false);
                        boolean isAnswer = choices.get(k) == answer;
                        if (isAnswer) marks.get(k).setText("✓");
                        else if (rv == v) { marks.get(k).setText("✕"); rv.animate().alpha(0.6f).setDuration(200).start(); }
                        else rv.animate().alpha(0.35f).setDuration(200).start();
                    }
                    verdict.setText(right ? c.getString(R.string.rc_quiz_right) : c.getString(R.string.rc_quiz_wrong, answer.name));
                    verdict.setAlpha(0f);
                    verdict.animate().alpha(1f).setDuration(260).start();
                });
            }
            // the choices on a card of frosted glass, the verdict under them
            LinearLayout card = new LinearLayout(c);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(RecapViews.glass(24));
            card.setPadding(Ui.dp(20), Ui.dp(4), Ui.dp(20), Ui.dp(16));
            card.addView(opts, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            card.addView(verdict, gap(12));
            middle(l, card, 0);
            opts.postDelayed(() -> opts.animate().alpha(1f).setDuration(280).start(), 900);
            return l;
        });
        pages.get(pages.size() - 1).waits = true;
    }

    // ------------------------------------------------------------------ summary card

    /** The shareable card: period, minutes, top five artists and songs. */
    static View summaryCard(Context c, RecapStats.Report r, Bitmap bg) {
        LinearLayout card = new LinearLayout(c) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private int[] pal;
            { setWillNotDraw(false); }
            @Override protected void onDraw(Canvas cv) {
                float rad = Ui.dpf(28);
                if (bg != null) { RecapArt.drawCard(cv, bg, getWidth(), getHeight(), rad, 0.35f); return; }
                // the colours of the period's top song, as on the story's own pages
                if (pal == null) {
                    pal = r.topTracks.isEmpty() ? null : RecapAura.palette(Img.cached(r.topTracks.get(0).art, 160));
                    if (pal == null) pal = RecapAura.NONE;
                }
                // the same look as the pages: two soft lights of the song's colours over its dark, a thin rim
                float w = getWidth(), h = getHeight();
                cv.save();
                android.graphics.Path clip = new android.graphics.Path();
                clip.addRoundRect(0, 0, w, h, rad, rad, android.graphics.Path.Direction.CW);
                cv.clipPath(clip);
                cv.drawColor(pal[2]);
                glow(cv, pal[0], w * 0.15f, h * 0.1f, Math.max(w, h) * 0.85f, 0.9f);
                glow(cv, pal[1], w * 0.95f, h * 0.85f, Math.max(w, h) * 0.75f, 0.75f);
                p.setShader(new LinearGradient(0, h * 0.3f, 0, h, 0x00000000, 0x59000000, Shader.TileMode.CLAMP));
                cv.drawRect(0, 0, w, h, p);
                p.setShader(RecapAura.grain());
                cv.drawRect(0, 0, w, h, p);
                p.setShader(null);
                cv.restore();
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, Ui.dpf(0.6f)));
                p.setColor(0x33FFFFFF);
                cv.drawRoundRect(0.5f, 0.5f, w - 0.5f, h - 0.5f, rad, rad, p);
                p.setStyle(Paint.Style.FILL);
            }
            private void glow(Canvas cv, int col, float x, float y, float r, float a) {
                int rgb = col & 0xFFFFFF;
                float[] k = {1f, 0.78f, 0.45f, 0.18f, 0.05f, 0f};
                int[] cs = new int[k.length];
                for (int i = 0; i < k.length; i++) cs[i] = (Math.round(255 * a * k[i]) << 24) | rgb;
                p.setShader(new RadialGradient(x, y, r, cs, new float[]{0f, 0.2f, 0.42f, 0.64f, 0.84f, 1f}, Shader.TileMode.CLAMP));
                cv.drawCircle(x, y, r, p);
                p.setShader(null);
            }
        };
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(24), Ui.dp(24), Ui.dp(24), Ui.dp(22));
        card.addView(Ui.text(c, c.getString(R.string.rc_summary_kicker), 13f, Ui.medium, RecapViews.SOFT));
        TextView per = Ui.text(c, RecapUi.period(c, r.period), 32f, Ui.heavy, 0xFFFFFFFF);
        per.setLetterSpacing(-0.035f);
        card.addView(per);
        LinearLayout nums = new LinearLayout(c);
        nums.setPadding(0, Ui.dp(18), 0, Ui.dp(16));
        nums.setBackground(RecapViews.hairline());
        nums.addView(bigNum(c, RecapUi.minutes(r.totalMs), c.getString(R.string.rc_minutes_word)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nums.addView(bigNum(c, String.format(Locale.getDefault(), "%,d", r.plays), c.getString(R.string.rc_plays)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nums.addView(bigNum(c, String.valueOf(r.artists), c.getString(R.string.rc_artists)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(nums);
        LinearLayout cols = new LinearLayout(c);
        cols.setPadding(0, Ui.dp(16), 0, 0);
        cols.addView(top5(c, c.getString(R.string.recap_top_artists), r.topArtists, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.leftMargin = Ui.dp(12);
        cols.addView(top5(c, c.getString(R.string.recap_top_tracks), r.topTracks, false), tl);
        card.addView(cols);
        TextView foot = Ui.text(c, "NowAndThen", 12f, Ui.semibold, 0x99FFFFFF);
        foot.setPadding(0, Ui.dp(20), 0, 0);
        card.addView(foot);
        return card;
    }

    private static View bigNum(Context c, String v, String label) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        TextView n = Ui.text(c, v, 24f, Ui.heavy, 0xFFFFFFFF);
        n.setLetterSpacing(-0.035f);
        l.addView(n);
        l.addView(Ui.text(c, label, 12f, Ui.regular, RecapViews.SOFT));
        return l;
    }

    private static View top5(Context c, String title, List<RecapStats.Rank> list, boolean artists) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.addView(Ui.text(c, title, 12.5f, Ui.medium, RecapViews.SOFT));
        for (int i = 0; i < Math.min(5, list.size()); i++) {
            // the number faint, the name plain; only the first one stands out
            android.text.SpannableString sp = new android.text.SpannableString((i + 1) + "  " + list.get(i).name);
            sp.setSpan(new android.text.style.ForegroundColorSpan(RecapViews.SOFT), 0, String.valueOf(i + 1).length(), 0);
            TextView t = Ui.text(c, "", 14f, i == 0 ? Ui.semibold : Ui.regular, 0xFFFFFFFF);
            t.setText(sp);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setPadding(0, Ui.dp(6), 0, 0);
            l.addView(t);
        }
        return l;
    }

    /** Renders the summary card to a picture in Pictures/NowAndThen and offers to share it. */
    static void shareSummary(MainActivity m, RecapStats.Report r, Bitmap bg) {
        if (r == null || r.empty()) return;
        View card = summaryCard(m, r, bg);
        int w = Ui.dp(360);
        card.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
        int pad = Ui.dp(18);
        Bitmap b = Bitmap.createBitmap(card.getMeasuredWidth() + pad * 2, card.getMeasuredHeight() + pad * 2, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        cv.drawColor(0xFF0B0B10);
        cv.translate(pad, pad);
        card.draw(cv);
        Spotify.IO.execute(() -> {
            Uri uri = null;
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, "recap-" + System.currentTimeMillis() + ".png");
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/NowAndThen");
                uri = m.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (uri != null) try (OutputStream os = m.getContentResolver().openOutputStream(uri)) { b.compress(Bitmap.CompressFormat.PNG, 100, os); }
            } catch (Exception ignored) { uri = null; }
            final Uri saved = uri;
            m.runOnUiThread(() -> {
                if (saved == null) { Toast.makeText(m, R.string.action_failed, Toast.LENGTH_SHORT).show(); return; }
                Toast.makeText(m, R.string.rc_card_saved, Toast.LENGTH_SHORT).show();
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("image/png");
                i.putExtra(Intent.EXTRA_STREAM, saved);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try { m.startActivity(Intent.createChooser(i, m.getString(R.string.rc_share_card))); } catch (Exception ignored) {}
            });
        });
    }

    // ------------------------------------------------------------------ chrome

    /** Segmented progress along the top. */
    static final class Progress extends View {
        private final float[] f;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Progress(Context c, int n) { super(c); f = new float[n]; }

        void set(int i, float v) { if (i >= 0 && i < f.length && f[i] != v) { f[i] = v; invalidate(); } }

        @Override protected void onDraw(Canvas cv) {
            int n = f.length;
            if (n == 0) return;
            float pad = Ui.dpf(12), gap = Ui.dpf(4), h = getHeight();
            float w = (getWidth() - 2 * pad - gap * (n - 1)) / n;
            for (int i = 0; i < n; i++) {
                float x = pad + i * (w + gap);
                p.setColor(0x4DFFFFFF);
                cv.drawRoundRect(x, 0, x + w, h, h / 2, h / 2, p);
                p.setColor(0xFFFFFFFF);
                cv.drawRoundRect(x, 0, x + w * f[i], h, h / 2, h / 2, p);
            }
        }
    }
}
