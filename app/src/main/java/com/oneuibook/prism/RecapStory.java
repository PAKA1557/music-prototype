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
    static final String PREF_BRIGHT = "recap_bright";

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
        /** Its background in bright mode (RecapFx.SKY ...). */
        int theme;
        /** How long it stays before moving on by itself. */
        long ms = PAGE_MS;
    }

    /** The current page is waiting for an answer: the timer holds at half way. */
    private boolean holding;
    /** Bright code-drawn backgrounds instead of the pictures (Settings, on by default). */
    private final boolean bright;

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
            // first picture ready before the story appears
            look.bitmap(m, 0, null, RecapArt.screenW(m));
            RecapProps.preload(m, new int[]{R.drawable.intro_headphones, R.drawable.intro_balloon, R.drawable.intro_cassette,
                    R.drawable.intro_speaker, R.drawable.prop_intro, R.drawable.prop_minutes, R.drawable.prop_quiz_back,
                    R.drawable.prop_quiz_front, R.drawable.prop_top_artist, R.drawable.prop_artists}, 170);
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
        bright = Settings.pref(m, PREF_BRIGHT, true);
        setClickable(true);
        setBackgroundColor(0xFF0B0B10);
        buildPages();
        stage = new FrameLayout(m);
        addView(stage, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        progress = new Progress(m, pages.size());
        addView(progress, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(4), Gravity.TOP));
        TextView close = Ui.text(m, "✕", 22f, Ui.bold, 0xFFFFFFFF);
        close.setGravity(Gravity.CENTER);
        close.setOnClickListener(v -> close());
        addView(close, new LayoutParams(Ui.dp(48), Ui.dp(48), Gravity.TOP | Gravity.END));
        setOnApplyWindowInsetsListener((v, ins) -> {
            topInset = ins.getSystemWindowInsetTop() + Ui.dp(10);
            bottomInset = ins.getSystemWindowInsetBottom() + Ui.dp(16);
            ((LayoutParams) progress.getLayoutParams()).topMargin = topInset;
            ((LayoutParams) close.getLayoutParams()).topMargin = topInset + Ui.dp(6);
            progress.requestLayout();
            close.requestLayout();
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
        final View bd;
        if (bright) bd = new RecapFx.Field(m, pg.theme, i * 104729L + 7);
        else {
            Backdrop pic = new Backdrop(m, i, look.usesPhotos() && pg.family == null);
            bd = pic;
            final int page = i;
            final int w = RecapArt.screenW(m);
            Spotify.IO.execute(() -> {
                Bitmap b = look.bitmap(m, page, pg.family, w);
                post(() -> pic.set(b));
                // the next page's picture, ready before it is needed
                if (page + 1 < pages.size()) look.bitmap(m, page + 1, pages.get(page + 1).family, w);
            });
        }
        View content = pg.build.apply(m);
        if (bright && RecapFx.light(pg.theme)) RecapFx.inkify(content);
        FrameLayout layer = new FrameLayout(m);
        layer.addView(bd, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // twinkles only on the soft pastel and night skies; the other backgrounds have their own texture
        if (bright && (pg.theme == RecapFx.SKY || pg.theme == RecapFx.LAVENDER || pg.theme == RecapFx.NIGHT || pg.theme == RecapFx.CORAL))
            layer.addView(new RecapFx.Sparkles(m, 14, i * 7919L + 3), new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LayoutParams cl = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        cl.topMargin = topInset + Ui.dp(40);
        cl.bottomMargin = bottomInset;
        // tablets lying down (and other wide windows): the page keeps a phone's proportions in the middle, the
        // background still fills the screen
        int sw = getWidth() > 0 ? getWidth() : Ui.screenW, sh = getHeight() > 0 ? getHeight() : Ui.screenH;
        if (sw > sh * 0.75f) {
            cl.width = Math.round(sh * 0.58f);
            cl.gravity = Gravity.CENTER_HORIZONTAL;
        }
        layer.addView(content, cl);
        View old = stage.getChildCount() > 0 ? stage.getChildAt(stage.getChildCount() - 1) : null;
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
                c.setAlpha(0f);
                c.setTranslationY(Ui.dpf(18));
                c.animate().alpha(1f).translationY(0).setStartDelay(90L + k * 70L).setDuration(420).setInterpolator(Ui.DECEL).start();
            }
        }
    }

    /**
     * The page being left rushes past the viewer: it grows and fades, and its props fly outwards faster than the
     * page itself, so the eye falls through into the next page.
     */
    private void diveOut(View old, boolean forward) {
        if (old == null) return;
        old.animate().cancel();
        float to = forward ? 1.7f : 0.7f;
        old.animate().alpha(0f).scaleX(to).scaleY(to).setStartDelay(0).setDuration(forward ? 420 : 360).setInterpolator(Ui.ACCEL)
                .withEndAction(() -> stage.removeView(old)).start();
        if (!forward) return;
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        List<View> props = new ArrayList<>();
        collectProps(old, props);
        int[] at = new int[2], me = new int[2];
        getLocationInWindow(me);
        for (View p : props) {
            p.getLocationInWindow(at);
            float px = at[0] - me[0] + p.getWidth() / 2f, py = at[1] - me[1] + p.getHeight() / 2f;
            p.animate().cancel();
            p.animate().translationXBy((px - cx) * 0.9f).translationYBy((py - cy) * 0.9f).scaleX(2.4f).scaleY(2.4f)
                    .setDuration(420).setInterpolator(Ui.ACCEL).start();
        }
    }

    private static void collectProps(View v, List<View> out) {
        if (v instanceof RecapProps.Prop) { out.add(v); return; }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) collectProps(((ViewGroup) v).getChildAt(i), out);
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

    /** Background theme for the next page added (bright mode). */
    private int nextTheme = RecapFx.SKY;

    private void add(String family, java.util.function.Function<Context, View> b) {
        Page p = new Page();
        p.family = family; p.build = b;
        p.theme = nextTheme;
        pages.add(p);
    }

    private static LinearLayout column(Context c, int gravity) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(gravity);
        l.setPadding(Ui.dp(28), Ui.dp(12), Ui.dp(28), Ui.dp(24));
        return l;
    }

    private static TextView t(Context c, String s, float sp, android.graphics.Typeface tf, int color) {
        TextView v = Ui.text(c, s, sp, tf, color);
        v.setSingleLine(false);
        v.setGravity(Gravity.CENTER);
        return v;
    }

    private static LinearLayout.LayoutParams gap(int dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(dp);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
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

    private void buildPages() {
        final RecapStats.Report r = rep;
        final String per = RecapUi.period(m, r.period);
        final int accent = Ui.ACCENT;

        nextTheme = RecapFx.CORAL;
        add(null, c -> {
            // the opening: four big props hang over the corners, half off screen; the first tap sends them flying
            FrameLayout open = new FrameLayout(c);
            open.setClipChildren(false);
            int[][] corners = {
                    {R.drawable.intro_headphones, Gravity.TOP | Gravity.START, -58, -30, 0},
                    {R.drawable.intro_balloon, Gravity.TOP | Gravity.END, -64, -48, 1},
                    {R.drawable.intro_cassette, Gravity.BOTTOM | Gravity.START, -70, -6, 2},
                    {R.drawable.intro_speaker, Gravity.BOTTOM | Gravity.END, -54, 10, 3}};
            for (int[] k : corners) {
                FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(Ui.dp(200), Ui.dp(200), k[1]);
                if ((k[1] & Gravity.START) == Gravity.START) pl.leftMargin = Ui.dp(k[2]); else pl.rightMargin = Ui.dp(k[2]);
                if ((k[1] & Gravity.TOP) == Gravity.TOP) pl.topMargin = Ui.dp(k[3]); else pl.bottomMargin = Ui.dp(k[3]);
                open.addView(prop(c, k[0], 200, k[4] % 2 == 0 ? RecapProps.FLOAT : RecapProps.SWAY).delay(60 + k[4] * 90L), pl);
            }
            LinearLayout l = column(c, Gravity.CENTER);
            open.addView(l, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            l.addView(prop(c, R.drawable.prop_intro, 190, RecapProps.FLOAT).delay(420), propLp(190, 0));
            l.addView(t(c, c.getString(R.string.rc_story_intro_kicker), 15f, Ui.semibold, 0xCCFFFFFF), gap(14));
            TextView big = t(c, per, 46f, Ui.heavy, 0xFFFFFFFF);
            big.setLetterSpacing(-0.04f);
            l.addView(big, gap(10));
            String range = RecapUi.range(r.period);
            if (!range.isEmpty()) l.addView(t(c, range, 16f, Ui.medium, 0xCCFFFFFF), gap(6));
            l.addView(t(c, c.getString(R.string.rc_story_intro), 17f, Ui.medium, 0xE6FFFFFF), gap(28));
            return open;
        });

        nextTheme = RecapFx.SKY;
        add(null, c -> {
            LinearLayout l = column(c, Gravity.CENTER);
            l.addView(prop(c, R.drawable.prop_minutes, 180, RecapProps.SWAY), propLp(180, 0));
            l.addView(t(c, c.getString(R.string.rc_story_time_kicker), 17f, Ui.medium, 0xE6FFFFFF), gap(12));
            l.addView(counter(c, Math.round(r.totalMs / 60_000.0), 64f), gap(12));
            l.addView(t(c, c.getString(R.string.rc_minutes_word), 20f, Ui.bold, 0xFFFFFFFF));
            long hours = r.totalMs / 3_600_000L;
            l.addView(t(c, hours >= 24 ? c.getString(R.string.rc_story_days, hours / 24, hours % 24) : RecapUi.dur(c, r.totalMs), 16f, Ui.medium, 0xCCFFFFFF), gap(18));
            String d = RecapUi.delta(c, r.deltaMs(), r.period);
            if (!d.isEmpty()) l.addView(chip(c, d), gap(16));
            l.addView(t(c, c.getString(R.string.rc_story_plays, r.plays, r.uniqueTracks), 15f, Ui.regular, 0xCCFFFFFF), gap(18));
            return l;
        });

        if (r.prev != null && r.period.kind != RecapStats.ALL && r.prevTotalMs > 0) addCompare(r);

        if (r.topArtists.size() >= 3) addQuiz(r.topArtists);

        if (!r.topArtists.isEmpty()) {
            RecapStats.Rank a = r.topArtists.get(0);
            nextTheme = RecapFx.CORAL;
            add(RecapArt.family(RecapMeta.genre(a.name)), c -> {
                LinearLayout l = column(c, Gravity.CENTER);
                l.addView(t(c, c.getString(R.string.rc_story_top_artist), 17f, Ui.medium, 0xE6FFFFFF));
                FrameLayout hero = new FrameLayout(c);
                hero.setClipChildren(false);
                hero.addView(art(c, a.art, 210, true), new FrameLayout.LayoutParams(Ui.dp(210), Ui.dp(210), Gravity.CENTER));
                FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(Ui.dp(112), Ui.dp(112), Gravity.BOTTOM | Gravity.END);
                RecapProps.Prop mic = prop(c, R.drawable.prop_top_artist, 112, RecapProps.SWAY).delay(420);
                mic.setTranslationX(Ui.dpf(22));
                mic.setZ(Ui.dpf(24));   // in front of the photo, which has its own elevation
                hero.addView(mic, ml);
                l.addView(hero, artLp(250, 14));
                TextView n = t(c, a.name, 36f, Ui.heavy, 0xFFFFFFFF);
                n.setLetterSpacing(-0.03f);
                l.addView(n, gap(22));
                l.addView(t(c, c.getString(R.string.rc_story_artist_time, RecapUi.minutes(a.ms), RecapUi.pct(r.artistShare(a))), 16f, Ui.medium, 0xE6FFFFFF), gap(8));
                return l;
            });
            nextTheme = RecapFx.LAVENDER;
            if (r.topArtists.size() >= 6) add(null, c -> bubblePage(c, r));
            else if (r.topArtists.size() >= 3) add(null, c -> rankPage(c, c.getString(R.string.recap_top_artists), r.topArtists, true, R.drawable.prop_artists));
        }

        if (!r.topTracks.isEmpty()) {
            RecapStats.Rank s = r.topTracks.get(0);
            nextTheme = RecapFx.GRAIN;
            add(null, c -> {
                LinearLayout l = column(c, Gravity.CENTER);
                l.addView(t(c, c.getString(R.string.rc_story_top_track), 17f, Ui.medium, 0xE6FFFFFF));
                l.addView(RecapProps.lp(c, s.art, 270), artLp(270, 6));
                TextView n = t(c, s.name, 30f, Ui.heavy, 0xFFFFFFFF);
                n.setLetterSpacing(-0.03f);
                l.addView(n, gap(6));
                l.addView(t(c, s.sub == null ? "" : s.sub, 17f, Ui.medium, 0xE6FFFFFF), gap(4));
                l.addView(chip(c, c.getString(R.string.rc_story_track_plays, s.plays)), gap(16));
                return l;
            });
            if (r.topTracks.size() >= 3) { nextTheme = RecapFx.PAPER; add(null, c -> rankPage(c, c.getString(R.string.recap_top_tracks), r.topTracks, false, R.drawable.prop_songs)); }
        }

        if (r.exactEvents > 0) {
            int peak = 0, wpk = 0;
            for (int i = 0; i < 24; i++) if (r.hourMs[i] > r.hourMs[peak]) peak = i;
            for (int i = 0; i < 7; i++) if (r.weekdayMs[i] > r.weekdayMs[wpk]) wpk = i;
            final int ph = peak, pw = wpk;
            nextTheme = nightPeak(r) ? RecapFx.NIGHT : RecapFx.RETRO;
            add(null, c -> {
                LinearLayout l = column(c, Gravity.CENTER);
                l.addView(t(c, c.getString(R.string.rc_story_clock_kicker), 17f, Ui.medium, 0xE6FFFFFF));
                // the hour as one of two objects, picked at random: an elevator (the display counts up to it, a brass
                // button pressed in its place) or a silver snake with the hour pushed up from inside its belly
                int pick = clockObject >= 0 ? clockObject : new java.util.Random().nextInt(2);
                if (pick == 0) {
                    RecapProps.Elevator lift = new RecapProps.Elevator(c, ph, 220);
                    lift.setElevation(Ui.dpf(14));
                    LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(Ui.dp(220), Ui.dp(330));
                    ll.gravity = Gravity.CENTER_HORIZONTAL;
                    ll.topMargin = Ui.dp(10);
                    l.addView(lift, ll);
                } else {
                    RecapSnake snake = new RecapSnake(c, ph);
                    LinearLayout.LayoutParams sl2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(150));
                    sl2.topMargin = Ui.dp(40);
                    sl2.bottomMargin = Ui.dp(30);
                    l.addView(snake, sl2);
                }
                l.addView(t(c, RecapUi.hourLabel(c, ph), 44f, Ui.heavy, 0xFFFFFFFF), gap(10));
                String wd = c.getResources().getStringArray(R.array.rc_weekdays_long)[pw];
                l.addView(t(c, c.getString(R.string.rc_story_clock, wd), 16f, Ui.medium, 0xE6FFFFFF), gap(8));
                return l;
            });
        }

        if (!r.newArtists.isEmpty() || !r.newTracks.isEmpty()) {
            RecapStats.Rank nt = r.newTracks.isEmpty() ? null : r.newTracks.get(0);
            nextTheme = RecapFx.MINT;
            add(null, c -> {
                LinearLayout l = column(c, Gravity.CENTER);
                l.addView(prop(c, R.drawable.prop_discover, 190, RecapProps.SWAY), propLp(190, 0));
                l.addView(t(c, c.getString(R.string.rc_story_discovery_kicker), 17f, Ui.medium, 0xE6FFFFFF), gap(8));
                l.addView(counter(c, r.newArtists.size(), 72f), gap(10));
                l.addView(t(c, c.getString(R.string.rc_story_new_artists), 19f, Ui.bold, 0xFFFFFFFF));
                l.addView(t(c, c.getString(R.string.rc_story_new_tracks, r.newTracks.size(), RecapUi.pct(r.discoveryShare)), 15f, Ui.regular, 0xE6FFFFFF), gap(12));
                if (nt != null) {
                    l.addView(t(c, c.getString(R.string.rc_story_best_new), 14f, Ui.semibold, 0xCCFFFFFF), gap(26));
                    l.addView(miniRow(c, nt), gap(8));
                }
                return l;
            });
        }

        if (r.exactEvents > 0) {
            nextTheme = RecapFx.PAPER;
            add(null, c -> {
                LinearLayout l = column(c, Gravity.CENTER);
                l.addView(prop(c, R.drawable.prop_streak, 160, RecapProps.PULSE), propLp(160, 0));
                l.addView(t(c, c.getString(R.string.rc_story_habits), 17f, Ui.medium, 0xE6FFFFFF), gap(8));
                if (r.longestStreak > 0) {
                    l.addView(counter(c, r.longestStreak, 72f), gap(10));
                    l.addView(t(c, c.getString(R.string.rc_story_streak), 18f, Ui.bold, 0xFFFFFFFF));
                }
                LinearLayout grid = new LinearLayout(c);
                grid.setOrientation(LinearLayout.VERTICAL);
                if (r.longestSession != null) grid.addView(statLine(c, c.getString(R.string.rc_longest_session), RecapUi.dur(c, r.longestSession.ms)));
                grid.addView(statLine(c, c.getString(R.string.rc_completion), RecapUi.pct(r.completionRate())));
                grid.addView(statLine(c, c.getString(R.string.rc_skip_rate), RecapUi.pct(r.skipRate())));
                if (r.mostRepeated != null && r.mostRepeatedRun >= 2)
                    grid.addView(statLine(c, c.getString(R.string.rc_most_repeated), r.mostRepeated.name + " ×" + r.mostRepeatedRun));
                LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                gl.topMargin = Ui.dp(26);
                grid.setBackground(Ui.round(0x26FFFFFF, 20));
                grid.setPadding(Ui.dp(18), Ui.dp(8), Ui.dp(18), Ui.dp(8));
                l.addView(grid, gl);
                return l;
            });
        }

        nextTheme = RecapFx.SKY;
        add(null, c -> hookedPage(c, r));

        final String[] persona = persona(m, r);
        // the seven types round a blue hole: they say hello, jump in, and a card comes up with yours
        nextTheme = RecapFx.GRID;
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

        nextTheme = RecapFx.PEACH;
        add(null, c -> {
            FrameLayout f = new FrameLayout(c);
            f.setClipChildren(false);
            LinearLayout stack = new LinearLayout(c);
            stack.setOrientation(LinearLayout.VERTICAL);
            stack.setClipChildren(false);
            if (!r.topTracks.isEmpty()) {
                RecapProps.Prop photo = RecapProps.frame(c, r.topTracks.get(0).art, 128);
                photo.setRotation(-7f);
                photo.setZ(Ui.dpf(20));
                LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(Ui.dp(128), Ui.dp(128));
                pl.leftMargin = Ui.dp(4);
                pl.bottomMargin = -Ui.dp(44);
                stack.addView(photo, pl);
            }
            View card = summaryCard(c, r, look.bitmap(c, 0, null, RecapArt.screenW(c)));
            card.setTag("keep");   // it carries its own picture and white text
            stack.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            sl.leftMargin = sl.rightMargin = Ui.dp(22);
            sl.bottomMargin = Ui.dp(40);
            f.addView(stack, sl);
            TextView share = RecapUi.pill(c, c.getString(R.string.rc_share_card), 0xFFFFFFFF, 0xFF111111);
            share.setOnClickListener(v -> shareSummary(m, r, look.bitmap(c, 0, null, RecapArt.screenW(c))));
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

    private static LinearLayout.LayoutParams artLp(int sizeDp, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(sizeDp), Ui.dp(sizeDp));
        lp.topMargin = Ui.dp(topDp);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        return lp;
    }

    private static LinearLayout.LayoutParams sized(int dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(dp), Ui.dp(dp));
        lp.topMargin = Ui.dp(14);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        return lp;
    }

    private static TextView chip(Context c, String s) {
        TextView v = Ui.text(c, s, 14f, Ui.semibold, 0xFFFFFFFF);
        v.setPadding(Ui.dp(14), Ui.dp(7), Ui.dp(14), Ui.dp(7));
        v.setBackground(Ui.round(0x33FFFFFF, 18));
        return v;
    }

    private static View statLine(Context c, String k, String v) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(9), 0, Ui.dp(9));
        r.addView(Ui.text(c, k, 15f, Ui.medium, 0xCCFFFFFF), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView vt = Ui.text(c, v, 16f, Ui.bold, 0xFFFFFFFF);
        vt.setMaxWidth(Ui.dp(200));
        r.addView(vt);
        return r;
    }

    private static View miniRow(Context c, RecapStats.Rank r) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.round(0x26FFFFFF, 18));
        row.setPadding(Ui.dp(10), Ui.dp(10), Ui.dp(16), Ui.dp(10));
        View a = art(c, r.art, 52, false);
        a.setElevation(0);
        row.addView(a);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(12), 0, 0, 0);
        col.addView(Ui.text(c, r.name, 16f, Ui.bold, 0xFFFFFFFF));
        col.addView(Ui.text(c, (r.sub == null ? "" : r.sub + " · ") + c.getString(R.string.recap_plays, r.plays), 13f, Ui.regular, 0xCCFFFFFF));
        row.addView(col, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    /** Numbered top five with pictures; the first is large. */
    private static View rankPage(Context c, String title, List<RecapStats.Rank> list, boolean round, int propRes) {
        LinearLayout l = column(c, Gravity.CENTER_VERTICAL);
        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClipChildren(false);
        // the prop sits beside the title, so the last word gets its own line rather than breaking inside a word
        int sp = title.lastIndexOf(' ');
        // a one- or two-letter last word ("곡") would sit alone: break one word earlier
        if (sp > 0 && title.length() - sp - 1 <= 2 && title.lastIndexOf(' ', sp - 1) > 0) sp = title.lastIndexOf(' ', sp - 1);
        String shown = sp > 0 ? title.substring(0, sp) + "\n" + title.substring(sp + 1) : title;
        TextView h = Ui.text(c, shown, 30f, Ui.heavy, 0xFFFFFFFF);
        h.setLetterSpacing(-0.03f);
        h.setSingleLine(false);
        h.setMaxLines(2);
        head.addView(h, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(prop(c, propRes, 112, RecapProps.FLOAT).delay(300), new LinearLayout.LayoutParams(Ui.dp(112), Ui.dp(112)));
        l.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        for (int i = 0; i < Math.min(5, list.size()); i++) {
            RecapStats.Rank r = list.get(i);
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView n = Ui.text(c, String.valueOf(i + 1), i == 0 ? 34f : 26f, Ui.heavy, 0xFFFFFFFF);
            n.setGravity(Gravity.CENTER);
            row.addView(n, new LinearLayout.LayoutParams(Ui.dp(40), ViewGroup.LayoutParams.WRAP_CONTENT));
            int sz = i == 0 ? 84 : 60;
            View a = art(c, r.art, sz, round);
            a.setElevation(Ui.dpf(4));
            row.addView(a);
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(Ui.dp(14), 0, 0, 0);
            TextView nm = Ui.text(c, r.name, i == 0 ? 21f : 17f, Ui.bold, 0xFFFFFFFF);
            col.addView(nm);
            String sub = round ? RecapUi.dur(c, r.ms) : (r.sub == null ? "" : r.sub + " · ") + c.getString(R.string.recap_plays, r.plays);
            col.addView(Ui.text(c, sub, 13.5f, Ui.regular, 0xCCFFFFFF));
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rl.topMargin = Ui.dp(i == 0 ? 24 : 14);
            l.addView(row, rl);
        }
        return l;
    }

    /** A one-word listener type and its explanation, from the period's figures. */
    static String[] persona(Context c, RecapStats.Report r) {
        int k = personaIndex(r);
        String[] names = c.getResources().getStringArray(R.array.rc_personas);
        String[] notes = c.getResources().getStringArray(R.array.rc_persona_notes);
        return new String[]{names[k], notes[k]};
    }

    /** The hour page's object: -1 at random, 0 the elevator, 1 the snake (tests pick one). */
    static int clockObject = -1;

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
        LinearLayout l = column(c, Gravity.CENTER);
        l.addView(RecapFx.sticker(c, c.getString(R.string.rc_hooked_kicker), 19f), wide(0));
        RecapProps.Player player = new RecapProps.Player(c, 300);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(Ui.dp(300), Ui.dp(300));
        pl.gravity = Gravity.CENTER_HORIZONTAL;
        pl.topMargin = Ui.dp(10);
        l.addView(player, pl);
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        List<String[]> rows = new ArrayList<>();
        if (r.monthlyArtists.size() >= 2) {
            List<String> months = new ArrayList<>(r.monthlyArtists.keySet());
            java.util.Collections.sort(months);
            for (String ym : months.subList(Math.max(0, months.size() - 4), months.size())) {
                List<RecapStats.Rank> top = r.monthlyArtists.get(ym);
                if (top != null && !top.isEmpty()) rows.add(new String[]{monthLabel(ym), top.get(0).name});
            }
        } else {
            for (int i = 0; i < Math.min(3, r.topTracks.size()); i++) {
                RecapStats.Rank t = r.topTracks.get(i);
                rows.add(new String[]{String.valueOf(i + 1), t.name + (t.sub == null ? "" : "  ·  " + t.sub)});
            }
        }
        for (int i = 0; i < rows.size(); i++) {
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Ui.round(0x40FFFFFF, 16));
            row.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(10));
            TextView k = Ui.text(c, rows.get(i)[0], 15f, Ui.heavy, 0xFFE8304A);
            k.setMinWidth(Ui.dp(44));
            row.addView(k);
            TextView v = Ui.text(c, rows.get(i)[1], 16f, Ui.bold, 0xFFFFFFFF);
            row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rl.topMargin = Ui.dp(8);
            list.addView(row, rl);
            row.setAlpha(0f);
            row.setTranslationX(Ui.dpf(-24));
            row.animate().alpha(1f).translationX(0).setStartDelay(900 + i * 220L).setDuration(420).setInterpolator(Ui.DECEL).start();
        }
        l.addView(list, wide(6));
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

    /** Every artist of the period as a glass bubble, the bigger the more listened; stickers above and below. */
    private static View bubblePage(Context c, RecapStats.Report r) {
        FrameLayout f = new FrameLayout(c);
        f.setClipChildren(false);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        bl.topMargin = Ui.dp(92);
        bl.bottomMargin = Ui.dp(96);
        f.addView(new RecapFx.Bubbles(c, r.topArtists, 16), bl);
        TextView top = RecapFx.sticker(c, c.getString(R.string.rc_bubbles_title, Math.max(r.artists, r.topArtists.size())), 21f);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        tl.leftMargin = tl.rightMargin = Ui.dp(28);
        tl.topMargin = Ui.dp(6);
        f.addView(top, tl);
        RecapStats.Rank a = r.topArtists.get(0);
        TextView bot = RecapFx.sticker(c, c.getString(R.string.rc_bubbles_foot, a.name, RecapUi.pct(r.artistShare(a))), 17f);
        FrameLayout.LayoutParams bt = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        bt.leftMargin = bt.rightMargin = Ui.dp(28);
        bt.bottomMargin = Ui.dp(18);
        f.addView(bot, bt);
        return f;
    }

    /**
     * This period against the one before: a lit sign rolls back to the earlier period and returns, then two bars
     * grow, the earlier one first, and the verdict lands.
     */
    private void addCompare(RecapStats.Report r) {
        nextTheme = RecapFx.POP;
        add(null, c -> {
            String[] prevNames = c.getResources().getStringArray(R.array.rc_prev_name);
            String prevName = prevNames[r.period.kind];
            String cur = RecapUi.period(c, r.period), prev = RecapUi.period(c, r.prev);
            LinearLayout l = column(c, Gravity.CENTER);
            l.addView(RecapFx.sticker(c, c.getString(R.string.rc_compare_kicker, prevName), 19f), wide(0));
            RecapFx.Ticker tk = new RecapFx.Ticker(c, new String[]{cur, prev}, 36f);
            LinearLayout.LayoutParams tkl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tkl.topMargin = Ui.dp(34);
            tkl.gravity = Gravity.CENTER_HORIZONTAL;
            l.addView(tk, tkl);
            RecapFx.Bars bars = new RecapFx.Bars(c, prev, r.prevTotalMs, cur, r.totalMs);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(150));
            bl.topMargin = Ui.dp(34);
            l.addView(bars, bl);
            int pct = Math.round(Math.abs(r.deltaMs()) * 100);
            TextView verdict = t(c, c.getString(r.totalMs >= r.prevTotalMs ? R.string.rc_compare_more : R.string.rc_compare_less, prevName, pct),
                    26f, Ui.heavy, 0xFFFFFFFF);
            verdict.setLetterSpacing(-0.02f);
            FrameLayout vh = new FrameLayout(c);   // wrapped: shown after the bars, not by the page's rise-in
            vh.addView(verdict, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            verdict.setAlpha(0f);
            l.addView(vh, wide(22));
            tk.roll(700, () -> {
                bars.play(0);
                verdict.setScaleX(0.7f); verdict.setScaleY(0.7f);
                verdict.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(1500).setDuration(420)
                        .setInterpolator(new Ui.Overshoot(2f)).start();
            });
            return l;
        });
    }

    private static LinearLayout.LayoutParams wide(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(topDp);
        return lp;
    }

    // ------------------------------------------------------------------ props and the quiz

    private static RecapProps.Prop prop(Context c, int res, int sizeDp, int motion) {
        return new RecapProps.Prop(c, res, sizeDp, motion);
    }

    private static LinearLayout.LayoutParams propLp(int sizeDp, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(sizeDp), Ui.dp(sizeDp));
        lp.topMargin = Ui.dp(topDp);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        return lp;
    }

    /**
     * "Guess your top artist": the card lands face down, turns over, and three names appear (the top three, shuffled).
     * The story waits for a pick, then shows whether it was right and moves on to the answer page.
     */
    private void addQuiz(List<RecapStats.Rank> top) {
        List<RecapStats.Rank> choices = new ArrayList<>(top.subList(0, 3));
        java.util.Collections.shuffle(choices);
        final RecapStats.Rank answer = top.get(0);
        nextTheme = RecapFx.NEON;
        add(null, c -> {
            LinearLayout l = column(c, Gravity.CENTER);
            l.addView(t(c, c.getString(R.string.rc_quiz_kicker), 15f, Ui.semibold, 0xCCFFFFFF));
            RecapProps.Prop card = prop(c, R.drawable.prop_quiz_front, 190, RecapProps.FLOAT).back(R.drawable.prop_quiz_back);
            l.addView(card, propLp(190, 10));
            TextView q = t(c, c.getString(R.string.rc_quiz_artist), 26f, Ui.heavy, 0xFFFFFFFF);
            q.setLetterSpacing(-0.02f);
            l.addView(q, gap(8));
            TextView verdict = t(c, " ", 17f, Ui.bold, 0xFFFFFFFF);
            LinearLayout opts = new LinearLayout(c);
            opts.setOrientation(LinearLayout.VERTICAL);
            opts.setAlpha(0f);
            List<TextView> pills = new ArrayList<>();
            for (RecapStats.Rank ch : choices) {
                TextView o = RecapUi.pill(c, ch.name, 0x33FFFFFF, 0xFFFFFFFF);
                o.setTextSize(16f);
                o.setSingleLine(true);
                o.setEllipsize(android.text.TextUtils.TruncateAt.END);
                pills.add(o);
                LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(50));
                ol.topMargin = Ui.dp(10);
                opts.addView(o, ol);
                o.setOnClickListener(v -> {
                    if (!holding) return;
                    holding = false;
                    // a little time to see the result, then on to the answer
                    pageStart = System.currentTimeMillis() - PAGE_MS * 5 / 8;
                    boolean right = ch == answer;
                    for (int k = 0; k < pills.size(); k++) {
                        TextView pv = pills.get(k);
                        pv.setClickable(false);
                        boolean isAnswer = choices.get(k) == answer;
                        if (isAnswer) { pv.setBackground(Ui.round(0xFFFFFFFF, 20)); pv.setTextColor(0xFF111111); pv.setText("✓  " + answer.name); }
                        else if (pv == v) { pv.setBackground(Ui.round(0x26FF4D5E, 20)); pv.setAlpha(0.8f); }
                        else pv.animate().alpha(0.45f).setDuration(200).start();
                    }
                    verdict.setText(right ? c.getString(R.string.rc_quiz_right) : c.getString(R.string.rc_quiz_wrong, answer.name));
                    verdict.setAlpha(0f);
                    verdict.animate().alpha(1f).setDuration(260).start();
                    if (right) card.hop(); else card.shake();
                });
            }
            LinearLayout.LayoutParams oll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            oll.topMargin = Ui.dp(12);
            // wrapped: the story's rise-in sets the alpha of the column's own children, and these wait for the flip
            FrameLayout optsHolder = new FrameLayout(c);
            optsHolder.addView(opts, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            l.addView(optsHolder, oll);
            l.addView(verdict, gap(14));
            card.postDelayed(() -> card.flip(() -> opts.animate().alpha(1f).setDuration(280).start()), 1100);
            return l;
        });
        pages.get(pages.size() - 1).waits = true;
    }

    // ------------------------------------------------------------------ summary card

    /** The shareable card: period, minutes, top five artists and songs. */
    static View summaryCard(Context c, RecapStats.Report r, Bitmap bg) {
        LinearLayout card = new LinearLayout(c) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            { setWillNotDraw(false); }
            @Override protected void onDraw(Canvas cv) {
                float rad = Ui.dpf(28);
                if (bg != null) { RecapArt.drawCard(cv, bg, getWidth(), getHeight(), rad, 0.35f); return; }
                p.setShader(new LinearGradient(0, 0, getWidth(), getHeight(),
                        new int[]{Ui.ACCENT, Ui.mix(Ui.ACCENT, 0xFF3B2BBF, 0.6f), 0xFF14142A}, null, Shader.TileMode.CLAMP));
                cv.drawRoundRect(0, 0, getWidth(), getHeight(), rad, rad, p);
                p.setShader(new RadialGradient(getWidth() * 0.85f, getHeight() * 0.08f, getWidth() * 0.6f, 0x40FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                cv.drawRoundRect(0, 0, getWidth(), getHeight(), rad, rad, p);
                p.setShader(null);
            }
        };
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(22), Ui.dp(22), Ui.dp(22), Ui.dp(20));
        card.addView(Ui.text(c, c.getString(R.string.rc_summary_kicker), 13f, Ui.semibold, 0xCCFFFFFF));
        TextView per = Ui.text(c, RecapUi.period(c, r.period), 30f, Ui.heavy, 0xFFFFFFFF);
        per.setLetterSpacing(-0.03f);
        card.addView(per);
        LinearLayout nums = new LinearLayout(c);
        nums.setPadding(0, Ui.dp(14), 0, Ui.dp(6));
        nums.addView(bigNum(c, RecapUi.minutes(r.totalMs), c.getString(R.string.rc_minutes_word)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nums.addView(bigNum(c, String.format(Locale.getDefault(), "%,d", r.plays), c.getString(R.string.rc_plays)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nums.addView(bigNum(c, String.valueOf(r.artists), c.getString(R.string.rc_artists)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(nums);
        LinearLayout cols = new LinearLayout(c);
        cols.setPadding(0, Ui.dp(10), 0, 0);
        cols.addView(top5(c, c.getString(R.string.recap_top_artists), r.topArtists, true), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.leftMargin = Ui.dp(12);
        cols.addView(top5(c, c.getString(R.string.recap_top_tracks), r.topTracks, false), tl);
        card.addView(cols);
        TextView foot = Ui.text(c, "NowAndThen", 12f, Ui.bold, 0x99FFFFFF);
        foot.setPadding(0, Ui.dp(16), 0, 0);
        card.addView(foot);
        return card;
    }

    private static View bigNum(Context c, String v, String label) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        TextView n = Ui.text(c, v, 24f, Ui.heavy, 0xFFFFFFFF);
        n.setLetterSpacing(-0.03f);
        l.addView(n);
        l.addView(Ui.text(c, label, 12f, Ui.medium, 0xCCFFFFFF));
        return l;
    }

    private static View top5(Context c, String title, List<RecapStats.Rank> list, boolean artists) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.addView(Ui.text(c, title, 13f, Ui.bold, 0xFFFFFFFF));
        for (int i = 0; i < Math.min(5, list.size()); i++) {
            TextView t = Ui.text(c, (i + 1) + "  " + list.get(i).name, 13.5f, i == 0 ? Ui.bold : Ui.medium, i == 0 ? 0xFFFFFFFF : 0xE6FFFFFF);
            t.setPadding(0, Ui.dp(5), 0, 0);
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

    /**
     * The page's picture, filling the screen: each page shows a different part of it (zoom and focus) and drifts
     * slowly; photos are dimmed and softened; a light shade at the top and bottom keeps the controls readable.
     */
    static final class Backdrop extends View {
        private Bitmap bmp;
        private final int page;
        private final boolean photo;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final android.graphics.Matrix mx = new android.graphics.Matrix();
        private final long born = System.currentTimeMillis();
        private static final float[][] FOCUS = {{0.5f, 0.5f}, {0.3f, 0.35f}, {0.7f, 0.6f}, {0.5f, 0.25f}, {0.35f, 0.7f}, {0.65f, 0.4f}};

        Backdrop(Context c, int page, boolean photo) {
            super(c);
            this.page = page;
            this.photo = photo;
            setBackgroundColor(0xFF0B0B10);
            if (photo) setRenderEffect(android.graphics.RenderEffect.createBlurEffect(Ui.dpf(6), Ui.dpf(6), Shader.TileMode.CLAMP));
        }

        void set(Bitmap b) {
            boolean fade = bmp == null;
            bmp = b;
            if (fade) { setAlpha(0f); animate().alpha(1f).setDuration(220).start(); }
            invalidate();
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (bmp != null && w > 0 && h > 0) {
                float t = Math.min(1f, (System.currentTimeMillis() - born) / (float) PAGE_MS);
                // each page: its own mirror (none / sideways / upside down / both), zoom and focus, then a slow push-in
                float zoom = (page == 0 ? 1f : 1.08f + 0.14f * (page % 3)) + 0.05f * t;
                float base = Math.max(w / bmp.getWidth(), h / bmp.getHeight()) * zoom;
                float bw = bmp.getWidth() * base, bh = bmp.getHeight() * base;
                float[] f = FOCUS[page % FOCUS.length];
                mx.setScale(base, base);
                mx.postTranslate((w - bw) * f[0], (h - bh) * f[1]);
                if (!photo) {
                    int mir = page % 4;
                    if (mir == 1 || mir == 3) mx.postScale(-1, 1, w / 2f, h / 2f);
                    if (mir == 2 || mir == 3) mx.postScale(1, -1, w / 2f, h / 2f);
                }
                cv.drawBitmap(bmp, mx, p);
                if (photo) cv.drawColor(0x8C000000);
            }
            p.setShader(new LinearGradient(0, 0, 0, h * 0.16f, 0x73000000, 0x00000000, Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, w, h * 0.16f, p);
            p.setShader(new LinearGradient(0, h * 0.72f, 0, h, 0x00000000, 0x66000000, Shader.TileMode.CLAMP));
            cv.drawRect(0, h * 0.72f, w, h, p);
            p.setShader(null);
            postInvalidateDelayed(40);
        }
    }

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
