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
    private int theme;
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
        /** Optional themed backdrop (Wrapped / Scrapbook / Vinyl); null uses {@link RecapAura}. */
        RecapThemes.BgSpec bg;
        /** True when top chrome (progress, logo, buttons) should be dark ink over a bright slide. */
        boolean darkInk;
        /** An illustrated card that fills the screen and moves with the page's clock (season and year stories). */
        RecapScenes.Scene scene;
        /** The place among {@link #web}'s cards of a card drawn there, or -1. */
        int web = -1;
    }

    /** The current page is waiting for an answer: the timer holds at half way. */
    private boolean holding;
    /** The app's mark at the top left (hidden on pages that fill the screen themselves). */
    private final LinearLayout brand;
    private final android.widget.ImageView brandLogo;
    private final TextView brandName;
    private final TextView closeBtn, themeBtn;
    /** The background behind every page, coloured by each page's song. */
    private final RecapAura aura;
    /** Themed backdrop layered over {@link #aura} for Wrapped / Scrapbook / Vinyl (hidden on Replay & Blue Hole). */
    private final RecapThemes.Backdrop backdrop;

    /** A season's or a year's story: illustrated cards, the listener ID last, and then the detailed report. */
    private final boolean cards;
    private final boolean preview;
    /** The card showing now (null: the page is not one). */
    private RecapScenes.SceneView card;
    /** How long a card may wait for its picture before its time begins anyway. */
    private static final long PICTURE_MS = 4000;
    private long shownAt;
    /** Plays the drawn cards (null: this story uses the painted ones). */
    private RecapWeb web;
    /** The page can show cards; the current card is on; it goes on only when the listener is done with it. */
    private boolean webLoaded, webReady, webWaits;
    private float webAt;
    /** What the drawn card says, for a screen reader. */
    private final View webSpoken;
    /** Without a sign of life for this long the painted cards take over. */
    private static final long WEB_MS = 8000;
    /** The story was left with its last page (true) or on the way (closed); either happens once. */
    private boolean finished, closed;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!isAttachedToWindow() || finished || closed) return;
            if (!paused) {
                long len = pages.get(index).ms, now = System.currentTimeMillis();
                if (holding) pageStart = Math.max(pageStart, now - len / 2);
                if (card != null && !card.ready() && now - shownAt < PICTURE_MS) pageStart = now;
                boolean drawn = pages.get(index).web >= 0;
                if (drawn && !webReady) {
                    pageStart = now;
                    if (!webLoaded) { if (now - shownAt > WEB_MS) paintedCards(); }
                    else if (now - shownAt > PICTURE_MS) next();
                } else if (drawn && webWaits) {
                    pageStart = now;
                    progress.set(index, Math.min(1f, webAt));
                } else {
                    float f = (now - pageStart) / (float) len;
                    progress.set(index, Math.min(1f, f));
                    if (card != null) card.at(Math.min(len, now - pageStart));
                    if (f >= 1f && (cards || index < pages.size() - 1)) next();
                }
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
        attach(m, rep, look, false);
    }

    static void preview(MainActivity m, RecapStats.Report sample) {
        if (RecapCards.has(sample.period)) attach(m, sample, null, true);
    }

    private static void attach(MainActivity m, RecapStats.Report rep, RecapArt.Look look, boolean preview) {
        RecapStory s = new RecapStory(m, rep, look, preview);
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

    private RecapStory(MainActivity m, RecapStats.Report rep, RecapArt.Look look, boolean preview) {
        super(m);
        this.preview = preview;
        this.m = m;
        this.rep = rep;
        this.look = look;
        this.theme = RecapThemes.pickTheme();
        this.cards = RecapCards.has(rep.period);
        setClickable(true);
        setBackgroundColor(0xFF0B0B10);
        webSpoken = new View(m);
        buildPages();
        aura = new RecapAura(m);
        addView(aura, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        backdrop = new RecapThemes.Backdrop(m);
        addView(backdrop, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (web != null) {
            addView(web.view, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL));
            webSpoken.setVisibility(GONE);
            addView(webSpoken, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        stage = new FrameLayout(m);
        addView(stage, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        progress = new Progress(m, pages.size());
        addView(progress, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(4), Gravity.TOP));
        closeBtn = Ui.text(m, "✕", 22f, Ui.bold, 0xFFFFFFFF);
        closeBtn.setGravity(Gravity.CENTER);
        closeBtn.setOnClickListener(v -> close());
        addView(closeBtn, new LayoutParams(Ui.dp(48), Ui.dp(48), Gravity.TOP | Gravity.END));
        // subtle theme-switch button right next to close so the user can jump to another style anytime
        themeBtn = Ui.text(m, "↻", 20f, Ui.bold, 0xCCFFFFFF);
        themeBtn.setGravity(Gravity.CENTER);
        themeBtn.setOnClickListener(v -> cycleTheme());
        LayoutParams tl = new LayoutParams(Ui.dp(44), Ui.dp(48), Gravity.TOP | Gravity.END);
        tl.rightMargin = Ui.dp(46);
        addView(themeBtn, tl);
        // the app's mark and name at the top left, level with the close button
        brand = new LinearLayout(m);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        brandLogo = new android.widget.ImageView(m);
        brandLogo.setImageResource(R.drawable.ic_stat_logo);
        brand.addView(brandLogo, new LinearLayout.LayoutParams(Ui.dp(cards ? 26 : 20), Ui.dp(cards ? 26 : 20)));
        brandName = Ui.text(m, preview ? m.getString(R.string.rc_sample) : "NowAndThen", cards ? 14.5f : 14f, cards ? android.graphics.Typeface.create(Ui.regular, 300, false) : Ui.semibold, 0xFFFFFFFF);
        brandName.setPadding(Ui.dp(7), 0, 0, 0);
        brand.addView(brandName);
        LayoutParams bl = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(48), Gravity.TOP | Gravity.START);
        bl.leftMargin = Ui.dp(22);
        addView(brand, bl);
        setOnApplyWindowInsetsListener((v, ins) -> {
            topInset = ins.getSystemWindowInsetTop() + Ui.dp(10);
            bottomInset = ins.getSystemWindowInsetBottom() + Ui.dp(16);
            ((LayoutParams) progress.getLayoutParams()).topMargin = topInset;
            ((LayoutParams) closeBtn.getLayoutParams()).topMargin = topInset + Ui.dp(6);
            ((LayoutParams) themeBtn.getLayoutParams()).topMargin = topInset + Ui.dp(6);
            ((LayoutParams) brand.getLayoutParams()).topMargin = topInset + Ui.dp(6);
            progress.requestLayout();
            closeBtn.requestLayout();
            themeBtn.requestLayout();
            brand.requestLayout();
            return ins;
        });
        go(0);
        postDelayed(ticker, 16);
    }

    /** Switches to the next visual theme while staying on the current page. */
    void cycleTheme() {
        if (cards) return;
        theme = (theme + 1) % RecapThemes.COUNT;
        int cur = Math.max(0, index);
        pages.clear();
        buildPages();
        int target = Math.min(cur, pages.size() - 1);
        index = -1;
        go(target);
    }

    int theme() { return theme; }

    private void applyChromeInk(boolean darkInk) {
        int col = darkInk ? RecapThemes.INK : 0xFFFFFFFF;
        int softCol = darkInk ? 0xBB111111 : 0xCCFFFFFF;
        progress.setDarkInk(darkInk);
        brandName.setTextColor(col);
        brandLogo.setColorFilter(col);
        closeBtn.setTextColor(col);
        themeBtn.setTextColor(softCol);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        requestApplyInsets();
    }

    /**
     * The last page has been seen to its end (or tapped away): on to the detailed report of the same period. Only the
     * first call counts, so that the page's own end and a tap at the same moment open one report.
     */
    private void finish() {
        if (finished || closed) return;
        finished = true;
        if (!preview) Pages.RecapPage.openFor(m, rep.period);
        leave();
    }

    /** Leaves the story on the way: nothing opens. */
    void close() {
        if (finished || closed) return;
        closed = true;
        leave();
    }

    private void leave() {
        removeCallbacks(ticker);
        if (web != null) web.hold(true);
        m.storyStatus(null);
        animate().alpha(0f).scaleX(0.96f).scaleY(0.96f).setDuration(220).withEndAction(() -> {
            ViewGroup p = (ViewGroup) getParent();
            if (p != null) p.removeView(this);
        }).start();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(ticker);
        for (Page p : pages) if (p.scene != null) p.scene.release();
        if (web != null) { web.close(); web = null; }
    }

    /** On a wide screen the drawn cards keep a phone's proportions in the middle, like the painted ones. */
    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (web == null || w <= 0 || h <= 0) return;
        int cw = Math.round(RecapScenes.SceneView.cardWidth(w, h));
        ViewGroup.LayoutParams l = web.view.getLayoutParams();
        if (l.width == cw) return;
        l.width = cw;
        post(() -> { if (web != null) web.view.requestLayout(); });
    }

    /** The story waits while the app is in the background. */
    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        away = visibility != VISIBLE;
        pause(away || touching);
    }

    private boolean away, touching;
    private float downX, downY;
    private long downAt;

    /** A finger on a card that waits for the listener belongs to the card first; what it has no use for turns the page. */
    private boolean played(MotionEvent e) {
        int act = e.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) handed = index >= 0 && pages.get(index).web >= 0 && webReady && webWaits;
        if (!handed || web == null) return false;
        float x = e.getX(), y = e.getY();
        if (act == MotionEvent.ACTION_DOWN) { downX = x; downY = y; downAt = System.currentTimeMillis(); web.touch(0, x, y, null); }
        else if (act == MotionEvent.ACTION_MOVE) web.touch(1, x, y, null);
        else if (act == MotionEvent.ACTION_CANCEL) web.touch(3, x, y, null);
        else if (act == MotionEvent.ACTION_UP) {
            final int at = index;
            final boolean tap = System.currentTimeMillis() - downAt < 300 && Math.hypot(x - downX, y - downY) < Ui.dp(16);
            web.touch(2, x, y, used -> { if (!used && tap && index == at) turn(downX); });
        }
        return true;
    }

    private boolean handed;

    /** A short tap: the left third goes back, the rest goes on. */
    private void turn(float x) {
        if (x < getWidth() / 3f) go(Math.max(0, index - 1));
        else if (index < pages.size() - 1) go(index + 1);
        else if (cards) finish();
        else close();
    }

    /** This page is over. */
    private void next() {
        if (index < pages.size() - 1) go(index + 1);
        else if (cards) finish();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (played(e)) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                downAt = System.currentTimeMillis();
                touching = true;
                pause(true);
                return true;
            case MotionEvent.ACTION_UP:
                touching = false;
                pause(away);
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
                if (System.currentTimeMillis() - downAt < 300) turn(downX);
                return true;
            case MotionEvent.ACTION_CANCEL:
                touching = false;
                pause(away);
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
        else { long d = System.currentTimeMillis() - pausedAt; pageStart += d; shownAt += d; }
        if (web != null && webReady && pages.get(index).web >= 0) web.hold(p);
    }

    private void go(int i) {
        if (i < 0 || i >= pages.size() || finished || closed) return;
        boolean forward = i >= index;
        index = i;
        pageStart = shownAt = System.currentTimeMillis();
        if (paused) pausedAt = pageStart;
        for (int k = 0; k < pages.size(); k++) progress.set(k, k < i ? 1f : 0f);
        Page pg = pages.get(i);
        holding = pg.waits;
        View old0 = stage.getChildCount() > 0 ? stage.getChildAt(stage.getChildCount() - 1) : null;
        webReady = webWaits = false;
        if (pg.web >= 0) { showDrawn(i); return; }
        if (web != null) {
            // the drawn card lies still under the painted one, or fades with the room that opens behind it
            final int here = i;
            webSpoken.setVisibility(GONE);
            web.view.animate().cancel();
            web.view.animate().alpha(pg.scene != null ? 0.99f : 0f).setDuration(pg.scene != null ? 340 : 700).withEndAction(() -> { if (web != null && index == here) { web.view.setAlpha(0f); web.away(); ahead(); } }).start();
        }
        if (pg.scene != null) { showCard(i, old0); return; }
        card = null;
        if (cards) { closeBtn.setTextColor(0xFFFFFFFF); closeBtn.setShadowLayer(0, 0, 0, 0); }
        m.storyStatus(false);
        colour(i, old0 == null);
        backdrop.show(pg.bare ? null : pg.bg, old0 == null);
        applyChromeInk(!pg.bare && (pg.darkInk || (pg.bg != null && pg.bg.darkInk)));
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
        ((LayoutParams) themeBtn.getLayoutParams()).topMargin = topInset + Ui.dp(6);
        ((LayoutParams) closeBtn.getLayoutParams()).topMargin = topInset + Ui.dp(6);
        brand.animate().alpha(pg.bare ? 0f : 1f).setDuration(250).start();
        themeBtn.animate().alpha(pg.bare ? 0f : 1f).setDuration(250).start();
        themeBtn.setClickable(!pg.bare);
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
        // per-theme page transition (Blue Hole always fades slowly in place)
        layer.setAlpha(0f);
        if (pg.bare) {
            layer.animate().alpha(1f).setDuration(1100).setStartDelay(old == null ? 0 : 200).setInterpolator(Ui.DECEL).start();
        } else if (theme == RecapThemes.WRAPPED) {
            layer.setTranslationX(Ui.dpf(forward ? 52 : -52));
            layer.setScaleX(0.94f);
            layer.setScaleY(0.94f);
            layer.animate().alpha(1f).translationX(0f).scaleX(1f).scaleY(1f).setDuration(420)
                    .setStartDelay(old == null ? 0 : 40).setInterpolator(Ui.ONEUI_POPUP_ENTER).start();
        } else if (theme == RecapThemes.SCRAPBOOK) {
            layer.setTranslationY(Ui.dpf(forward ? 36 : -28));
            layer.animate().alpha(1f).translationY(0f).setDuration(480)
                    .setStartDelay(old == null ? 0 : 60).setInterpolator(Ui.DECEL).start();
        } else if (theme == RecapThemes.VINYL) {
            layer.setTranslationX(Ui.dpf(forward ? 28 : -28));
            layer.animate().alpha(1f).translationX(0f).setDuration(520)
                    .setStartDelay(old == null ? 0 : 70).setInterpolator(Ui.DECEL).start();
        } else {
            // Neon: snappy kinetic rise & slight scale pop
            layer.setTranslationY(Ui.dpf(forward ? 28 : -24));
            layer.setScaleX(0.95f);
            layer.setScaleY(0.95f);
            layer.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(420)
                    .setStartDelay(old == null ? 0 : 40).setInterpolator(Ui.ONEUI_POPUP_ENTER).start();
        }
        // children rise in one after another according to the active theme
        if (content instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) content;
            for (int k = 0; k < g.getChildCount(); k++) {
                View c = g.getChildAt(k);
                if ("own".equals(c.getTag())) continue;
                animateChildIn(c, theme, 120L + k * 120L);
            }
        }
    }

    /** The header's place on a card that fills the screen. */
    private void cardHeader() {
        android.view.WindowInsets wi = getRootWindowInsets();
        if (wi != null) {
            topInset = Math.max(topInset, wi.getSystemWindowInsetTop() + Ui.dp(10));
            bottomInset = Math.max(bottomInset, wi.getSystemWindowInsetBottom() + Ui.dp(16));
        }
        for (View v : new View[]{brand, themeBtn, closeBtn}) { ((LayoutParams) v.getLayoutParams()).topMargin = topInset + Ui.dp(6); v.requestLayout(); }
        backdrop.show(null, true);
        // one look from the first card to the last
        themeBtn.animate().cancel();
        themeBtn.setAlpha(0f);
        themeBtn.setClickable(false);
    }

    // ------------------------------------------------------------------ the drawn cards (RecapWeb)

    /** Asks for a drawn card; what is on now stays until the card is there. */
    private void showDrawn(int i) {
        card = null;
        cardHeader();
        webAt = 0;
        if (webLoaded) web.go(pages.get(i).web, i + 1 < pages.size() ? pages.get(i + 1).web : -1);
    }

    /** The next drawn card is made while a page of the story's own is on. */
    private void ahead() {
        if (web != null && webLoaded && index >= 0 && pages.get(index).web < 0 && index + 1 < pages.size() && pages.get(index + 1).web >= 0) web.ahead(pages.get(index + 1).web);
    }

    private final RecapWeb.Host drawn = new RecapWeb.Host() {
        private boolean on(int i) { return web != null && !finished && !closed && index >= 0 && pages.get(index).web == i; }

        @Override public void loaded() {
            webLoaded = true;
            if (finished || closed || index < 0) return;
            if (pages.get(index).web >= 0) showDrawn(index); else ahead();
        }

        @Override public void ready(int i, int ink, long ms, String spoken) {
            if (!on(i)) return;
            webReady = true;
            webWaits = ms <= 0;
            if (ms > 0) pages.get(index).ms = ms;
            pageStart = System.currentTimeMillis();
            if (paused) { pausedAt = pageStart; web.hold(true); }
            progress.setInk(ink);
            brandName.setTextColor(ink);
            brandLogo.setColorFilter(ink);
            closeBtn.setTextColor(ink);
            closeBtn.setShadowLayer(0, 0, 0, 0);
            m.storyStatus(android.graphics.Color.luminance(ink) < 0.4f);
            brand.animate().alpha(0.73f).setDuration(200).start();
            web.view.animate().cancel();
            web.view.setAlpha(1f);
            webSpoken.setContentDescription(spoken);
            webSpoken.setVisibility(VISIBLE);
            for (int k = stage.getChildCount() - 1; k >= 0; k--) {
                View old = stage.getChildAt(k);
                old.animate().cancel();
                old.animate().alpha(0f).setStartDelay(0).setDuration(findHole(old) != null ? 700 : 320).withEndAction(() -> stage.removeView(old)).start();
            }
        }

        @Override public void at(int i, float u) { if (on(i)) webAt = u; }

        @Override public void done(int i) { if (on(i)) next(); }

        @Override public void failed(int i) { if (on(i)) next(); }

        @Override public void lost() { if (!finished && !closed) paintedCards(); }
    };

    /** No working web view after all: the same report with the painted cards, from the start. */
    private void paintedCards() {
        if (web != null) { web.close(); web = null; }
        painted = true;
        webReady = webWaits = webLoaded = false;
        webSpoken.setVisibility(GONE);
        for (Page p : pages) if (p.scene != null) p.scene.release();
        pages.clear();
        buildPages();
        progress.count(pages.size());
        index = -1;
        go(0);
    }

    private boolean painted;

    /** The story as {@link RecapDeck} draws it: a painted first scene where the season keeps its own, the listener ID, and drawn cards for the rest. */
    private boolean buildDrawn(RecapStats.Report r) {
        int s = RecapDeck.season(r.period);
        if (painted || s < 0 || r.extra == null) return false;
        java.io.File altar = preview || s != RecapDeck.YEAR ? null : RecapAltar.picture(m, r);
        boolean sample = preview && s == RecapDeck.YEAR;
        java.util.Set<String> has = RecapExtra.cards(r, sample || altar != null);
        List<RecapDeck.Card> deck = RecapDeck.draw(s, has, r.peakHour(), seed(r.period)), drawnCards = new ArrayList<>();
        for (RecapDeck.Card d : deck) if (!ownPage(d)) drawnCards.add(d);
        android.view.WindowInsets wi = m.getWindow().getDecorView().getRootWindowInsets();
        float safe = (wi == null ? 0 : wi.getSystemWindowInsetTop()) / getResources().getDisplayMetrics().density;
        web = RecapWeb.create(m, r, has, drawnCards, altar, sample, safe, drawn);
        if (web == null) return false;
        int at = 0;
        for (RecapDeck.Card d : deck) {
            if (d.k.equals("id")) { addIdPage(r); continue; }
            Page p = new Page();
            if (ownPage(d)) { p.scene = RecapCards.opening(m, r); p.ms = p.scene.ms; }
            else p.web = at++;
            pages.add(p);
        }
        return true;
    }

    private static boolean ownPage(RecapDeck.Card d) { return d.k.equals("id") || (d.k.equals("open") && d.look == 0 && d.s != RecapDeck.SUMMER); }

    /** Another number each time the same period is played, so that its story comes out differently. */
    private int seed(RecapStats.Period p) {
        String k = "recap_seen_" + (preview ? "sample_" : "") + p.key();
        int n = MainActivity.prefs(m).getInt(k, 0) + 1;
        MainActivity.prefs(m).edit().putInt(k, n).apply();
        return Math.floorMod(p.key().hashCode(), 9973) + n * 7;
    }

    /** Shows an illustrated card over the whole screen, and gets the next one's picture ready. */
    private void showCard(int i, View old) {
        RecapScenes.Scene s = pages.get(i).scene;
        cardHeader();
        progress.setInk(s.ink);
        brandName.setTextColor(s.ink);
        brandLogo.setColorFilter(s.ink);
        closeBtn.setTextColor(s.closeInk);
        // where the cross lies half on a moon or a figure and half beside it, a soft edge keeps it readable
        if (s.closeInk != s.ink) closeBtn.setShadowLayer(Ui.dpf(5), 0, 0, 0xE6FFF6D9); else closeBtn.setShadowLayer(0, 0, 0, 0);
        m.storyStatus(s.ink != 0xFFFFFFFF);
        brand.animate().alpha(s.ownMark ? 0f : 0.73f).setDuration(200).start();
        int w = getWidth() > 0 ? getWidth() : Ui.screenW, h = getHeight() > 0 ? getHeight() : Ui.screenH;
        float top = topInset + Ui.dp(50), bottom = bottomInset;
        if (!s.ready()) RecapScenes.SceneView.size(s, w, h, top, bottom);
        card = new RecapScenes.SceneView(m, s).bars(top, bottom);
        diveOut(old, true);
        stage.addView(card, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.setAlpha(0f);
        card.animate().alpha(1f).setDuration(320).setInterpolator(Ui.DECEL).start();
        for (int k = 0; k < pages.size(); k++) if (Math.abs(k - i) > 1 && pages.get(k).scene != null) pages.get(k).scene.release();
        RecapScenes.Scene next = i + 1 < pages.size() ? pages.get(i + 1).scene : null;
        if (next != null && !next.ready()) {
            RecapScenes.SceneView.size(next, w, h, top, bottom);
            float px = RecapScenes.SceneView.cardWidth(w, h) / 360f;
            final int at = i;
            RecapScenes.WORK.execute(() -> { if (!finished && !closed && Math.abs(index - at) <= 1) next.prepare(px); });
            if (next instanceof RecapScenes.Covered) ((RecapScenes.Covered) next).load();
        }
    }

    private static void animateChildIn(View c, int theme, long delay) {
        if (theme == RecapThemes.WRAPPED) {
            c.setAlpha(0f);
            c.setScaleX(0.86f);
            c.setScaleY(0.86f);
            c.setTranslationY(Ui.dpf(18));
            c.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                    .setStartDelay(delay).setDuration(440).setInterpolator(Ui.ONEUI_POPUP_ENTER).start();
        } else if (theme == RecapThemes.SCRAPBOOK) {
            c.setAlpha(0f);
            c.setTranslationY(Ui.dpf(26));
            c.animate().alpha(1f).translationY(0f)
                    .setStartDelay(delay).setDuration(520).setInterpolator(Ui.DECEL).start();
        } else if (theme == RecapThemes.VINYL) {
            c.setAlpha(0f);
            c.setTranslationY(Ui.dpf(12));
            c.animate().alpha(1f).translationY(0f)
                    .setStartDelay(delay).setDuration(540).setInterpolator(Ui.DECEL).start();
        } else {
            // Neon kinetic entrance: crisp upward slide + micro scale snap
            c.setAlpha(0f);
            c.setScaleX(0.94f);
            c.setScaleY(0.94f);
            c.setTranslationY(Ui.dpf(16));
            c.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                    .setStartDelay(delay).setDuration(420).setInterpolator(Ui.ONEUI_POPUP_ENTER).start();
        }
    }

    /**
     * The background takes the page's song colours: its own cover, or the song playing now. A cover with almost no
     * colour borrows the period's top song instead, so a black and white sleeve never leaves the page grey.
     */
    private static final int[] HOLE_BLUE = {0xFF1A2C78, 0xFF0B1748, 0xFF050B26};

    private void colour(int i, boolean first) {
        if (pages.get(i).bare) { aura.set(HOLE_BLUE); return; }   // the hole's room, so the change is a blend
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
        if (old instanceof RecapScenes.SceneView) {   // a card lies still under the next one until that covers it
            old.animate().alpha(0.99f).setStartDelay(0).setDuration(cards && card == null ? 1300 : 340).withEndAction(() -> stage.removeView(old)).start();
            return;
        }
        boolean room = findHole(old) != null;   // the hole's room fades away where it is, like it came
        if (room) {
            old.animate().alpha(0f).setStartDelay(0).setDuration(700).setInterpolator(Ui.DECEL)
                    .withEndAction(() -> stage.removeView(old)).start();
            return;
        }
        if (theme == RecapThemes.WRAPPED) {
            old.animate().alpha(0f).translationX(Ui.dpf(forward ? -56 : 56)).setStartDelay(0).setDuration(260)
                    .setInterpolator(Ui.ACCEL).withEndAction(() -> stage.removeView(old)).start();
        } else if (theme == RecapThemes.SCRAPBOOK) {
            old.animate().alpha(0f).translationY(Ui.dpf(forward ? -28 : 28)).setStartDelay(0).setDuration(300)
                    .setInterpolator(Ui.DECEL).withEndAction(() -> stage.removeView(old)).start();
        } else if (theme == RecapThemes.VINYL) {
            old.animate().alpha(0f).translationX(Ui.dpf(forward ? -26 : 26)).setStartDelay(0).setDuration(320)
                    .setInterpolator(Ui.DECEL).withEndAction(() -> stage.removeView(old)).start();
        } else {
            old.animate().alpha(0f).translationY(Ui.dpf(forward ? -24 : 24)).scaleX(1.04f).scaleY(1.04f)
                    .setStartDelay(0).setDuration(260).setInterpolator(Ui.ACCEL)
                    .withEndAction(() -> stage.removeView(old)).start();
        }
    }

    /** A white flash as the opening hands over to the story proper. */
    private void flash() {
        View f = new View(getContext());
        f.setBackgroundColor(0xFFFFFFFF);
        f.setAlpha(0f);
        addView(f, 2, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        f.animate().alpha(0.85f).setDuration(140).withEndAction(() ->
                f.animate().alpha(0f).setDuration(420).withEndAction(() -> removeView(f)).start()).start();
    }

    // ------------------------------------------------------------------ pages

    /** Cover for the next page's background colours; reset after each page (null: the song playing). */
    private String nextArt;
    /** Optional themed backdrop for the next page; reset after each {@link #add}. */
    private RecapThemes.BgSpec nextBg;

    private void add(String family, java.util.function.Function<Context, View> b) {
        Page p = new Page();
        p.family = family; p.build = b;
        p.art = nextArt;
        p.bg = nextBg;
        p.darkInk = nextBg != null && nextBg.darkInk;
        nextArt = null;
        nextBg = null;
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
        l.setClipToPadding(false);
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
        return counter(c, value, sp, Ui.heavy);
    }

    private static TextView counter(Context c, long value, float sp, android.graphics.Typeface tf) {
        TextView v = t(c, "0", sp, tf, 0xFFFFFFFF);
        v.setLetterSpacing(-0.03f);
        v.post(() -> Ui.animate(0f, 1f, 1100, Ui.DECEL, a ->
                v.setText(String.format(Locale.getDefault(), "%,d", Math.round(value * (float) a.getAnimatedValue())))));
        return v;
    }

    /** Styled display headline with an explicit typeface and color. */
    private static TextView displayHead(Context c, String s, float sp, android.graphics.Typeface tf, int color) {
        TextView v = t(c, s, sp, tf, color);
        v.setLetterSpacing(-0.025f);
        v.setLineSpacing(0, 0.98f);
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
     * The column in the middle of the page, its parts entering according to the active theme (the page's own rise-in
     * leaves it alone).
     */
    private void hero(LinearLayout l, LinearLayout g) { hero(l, g, 0); }

    private void hero(LinearLayout l, LinearLayout g, long after) {
        middle(l, g, 0);
        l.getChildAt(l.getChildCount() - 1).setTag("own");
        for (int k = 0; k < g.getChildCount(); k++) {
            View v = g.getChildAt(k);
            animateChildIn(v, theme, after + 120L + k * (theme == RecapThemes.NEON ? 110L : 130L));
        }
    }

    /** A big number that counts up, and its unit small and light beside it. */
    private static LinearLayout figure(Context c, long value, float sp, String unit, boolean centre) {
        return figure(c, value, sp, unit, centre, 0xFFFFFFFF, RecapViews.SOFT, Ui.heavy, 0f);
    }

    private static LinearLayout figure(Context c, long value, float sp, String unit, boolean centre, int numCol, int unitCol) {
        return figure(c, value, sp, unit, centre, numCol, unitCol, Ui.heavy, 0f);
    }

    private static LinearLayout figure(Context c, long value, float sp, String unit, boolean centre, int numCol, int unitCol, android.graphics.Typeface tf, float glowDp) {
        LinearLayout num = new LinearLayout(c);
        num.setGravity(centre ? Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL : Gravity.BOTTOM);
        TextView n = counter(c, value, sp, tf);
        n.setTextColor(numCol);
        if (glowDp > 0f) RecapThemes.glow(n, numCol, glowDp);
        n.setIncludeFontPadding(false);
        num.addView(n);
        if (unit != null && !unit.isEmpty()) {
            TextView u = t(c, unit, Math.max(16f, sp * 0.24f), RecapViews.light(), unitCol);
            u.setPadding(Ui.dp(8), 0, 0, Math.round(sp * 0.12f * Ui.density));
            num.addView(u, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        return num;
    }

    private static String daysHoursLabel(Context c, long totalMs) {
        long hours = totalMs / 3_600_000L;
        int days = (int) (hours / 24L);
        int remH = (int) (hours % 24L);
        if (days > 0) return c.getString(R.string.rc_story_days, days, remH);
        return RecapUi.dur(c, totalMs);
    }

    private void buildPages() {
        final RecapStats.Report r = rep;
        if (cards) {
            if (buildDrawn(r)) return;
            for (RecapScenes.Scene s : RecapCards.deck(m, r)) {
                Page p = new Page();
                p.scene = s;
                p.ms = s.ms;
                pages.add(p);
            }
            addIdPage(r);
            return;
        }
        final String per = RecapUi.period(m, r.period);
        final int th = theme;

        nextArt = r.topTracks.isEmpty() ? null : r.topTracks.get(0).art;
        final String firstArt = nextArt;
        // 1. Opening — genuinely distinct composition, font & motif per theme
        if (th == RecapThemes.WRAPPED) {
            nextBg = RecapThemes.wrappedBg(0, null);
            add(null, c -> {
                LinearLayout l = stage(c);
                RecapThemes.MarqueeRibbon ribbon = new RecapThemes.MarqueeRibbon(c, per + " RECAP");
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(34));
                rlp.leftMargin = rlp.rightMargin = -Ui.dp(30);
                rlp.topMargin = Ui.dp(6);
                l.addView(ribbon, rlp);
                LinearLayout g = lefted(c);
                TextView kicker = displayHead(c, c.getString(R.string.rc_story_intro_kicker), 18f, RecapThemes.fontGeo(c), RecapThemes.INK);
                g.addView(kicker);
                TextView yr = displayHead(c, per, per.length() <= 6 ? 76f : 54f, RecapThemes.fontHeavy(c), RecapThemes.INK);
                yr.setShadowLayer(0, Ui.dpf(4), Ui.dpf(4), RecapThemes.PINK);
                g.addView(yr, at(8, false));
                String range = RecapUi.range(r.period);
                if (!range.isEmpty()) {
                    View tag = RecapThemes.stickerBadge(c, range, RecapThemes.INK, RecapThemes.LIME, -1.6f);
                    g.addView(tag, at(22, false));
                }
                hero(l, g);
                return l;
            });
        } else if (th == RecapThemes.SCRAPBOOK) {
            nextBg = RecapThemes.scrapbookBg(0);
            add(null, c -> {
                LinearLayout l = stage(c);
                LinearLayout g = centred(c);
                g.addView(RecapThemes.fanCards(c, r.topTracks), at(0, true));
                g.addView(RecapThemes.pillBadge(c, per + " RECAP", 0xFFE11D48, 0xFFFFFFFF), at(22, true));
                g.addView(cText(displayHead(c, c.getString(R.string.rc_story_intro_kicker), 34f, RecapThemes.fontRound(c), RecapThemes.GOLD_CREAM)), at(10, true));
                String range = RecapUi.range(r.period);
                if (!range.isEmpty()) g.addView(cText(body(c, range)), at(6, true));
                hero(l, g);
                return l;
            });
        } else if (th == RecapThemes.VINYL) {
            nextBg = RecapThemes.vinylBg(0);
            add(null, c -> {
                LinearLayout l = stage(c);
                LinearLayout g = centred(c);
                int sz = Ui.dp(224);
                String discLbl = r.period.year > 0 ? String.valueOf(r.period.year) : "ALL";
                RecapThemes.VinylDisc disc = new RecapThemes.VinylDisc(c, "SIDE A", discLbl, null);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(sz, sz);
                dlp.gravity = Gravity.CENTER_HORIZONTAL;
                g.addView(disc, dlp);
                g.addView(cText(RecapThemes.monoLabel(c, "NOW PRESSING  ·  33\u2153 RPM", 11.5f, RecapThemes.AMBER)), at(26, true));
                TextView yr = cText(displayHead(c, per, 48f, RecapThemes.fontSerif(c), RecapThemes.GOLD_CREAM));
                g.addView(yr, at(6, true));
                String range = RecapUi.range(r.period);
                if (!range.isEmpty()) g.addView(cText(RecapThemes.monoLabel(c, range, 11.5f, 0x99F5EFE6)), at(8, true));
                hero(l, g);
                return l;
            });
        } else {
            // Neon Opening: Kinetic Typography backdrop + live KineticMarquee + NeonSpectrumRing + glowing chunky period + WaveStrip
            nextBg = RecapThemes.kineticBg(0, per);
            add(null, c -> {
                LinearLayout l = stage(c);
                RecapThemes.KineticMarquee ticker = new RecapThemes.KineticMarquee(c, per + " RECAP", RecapThemes.ICE_SKY);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(30));
                tlp.leftMargin = tlp.rightMargin = -Ui.dp(30);
                tlp.topMargin = Ui.dp(4);
                l.addView(ticker, tlp);
                LinearLayout g = centred(c);
                String heroName = r.topTracks.isEmpty() ? per : r.topTracks.get(0).name;
                g.addView(new RecapThemes.NeonSpectrumRing(c, firstArt, heroName, 174, false, RecapThemes.ICE_SKY, RecapThemes.NEON_LIME), at(0, true));
                g.addView(RecapThemes.neonPill(c, c.getString(R.string.rc_story_intro_kicker), RecapThemes.ICE_SKY), at(12, true));
                TextView year = cText(displayHead(c, per, per.length() <= 6 ? 68f : 50f, RecapThemes.fontChunky(c), RecapThemes.NEON_LIME));
                RecapThemes.glow(year, RecapThemes.NEON_LIME, 20f);
                g.addView(year, at(6, true));
                String range = RecapUi.range(r.period);
                if (!range.isEmpty()) g.addView(cText(body(c, range)), at(4, true));
                LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(40));
                wlp.topMargin = Ui.dp(20);
                g.addView(new RecapThemes.WaveStrip(c, RecapThemes.NEON_LIME, RecapThemes.ICE_SKY), wlp);
                hero(l, g);
                return l;
            });
        }

        // 2. Total listening minutes
        final long minsVal = Math.round(r.totalMs / 60_000.0);
        if (th == RecapThemes.WRAPPED) {
            nextBg = RecapThemes.wrappedBg(1, String.format(Locale.getDefault(), "%,d", minsVal));
            add(null, c -> {
                LinearLayout l = stage(c);
                LinearLayout g = lefted(c);
                g.addView(RecapThemes.stickerBadge(c, c.getString(R.string.rc_story_time_kicker), RecapThemes.YELLOW, RecapThemes.INK, -2f));
                g.addView(figure(c, minsVal, 74f, c.getString(R.string.rc_minutes_word), false,
                        RecapThemes.INK, 0xCC111111, RecapThemes.fontHeavy(c), 0f), at(14, false));
                LinearLayout bar = RecapThemes.hardCard(c, RecapThemes.YELLOW, RecapThemes.INK, 2, 6, 8);
                bar.addView(Ui.text(c, daysHoursLabel(c, r.totalMs), 16f, RecapThemes.fontGeo(c), RecapThemes.INK));
                g.addView(bar, wide(18));
                View footBadge = RecapThemes.stickerBadge(c, c.getString(R.string.rc_story_plays, r.plays, r.uniqueTracks), RecapThemes.INK, RecapThemes.LIME, 1.8f);
                LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                flp.topMargin = Ui.dp(18); flp.gravity = Gravity.END;
                g.addView(footBadge, flp);
                hero(l, g);
                return l;
            });
        } else if (th == RecapThemes.SCRAPBOOK) {
            nextBg = RecapThemes.scrapbookBg(1);
            add(null, c -> {
                LinearLayout l = stage(c);
                LinearLayout g = lefted(c);
                g.addView(RecapThemes.pillBadge(c, c.getString(R.string.rc_story_time_kicker), 0x3338BDF8, 0xFF7DD3FC));
                LinearLayout big = RecapThemes.bentoCard(c, 0xFFF43F5E, 0xFFFB923C, 24);
                big.addView(Ui.text(c, per, 12f, Ui.semibold, 0xDDFFFFFF));
                big.addView(figure(c, minsVal, 56f, c.getString(R.string.rc_minutes_word), false,
                        0xFFFFFFFF, 0xE6FFFFFF, RecapThemes.fontChunky(c), 0f), at(2, false));
                big.addView(Ui.text(c, daysHoursLabel(c, r.totalMs), 13.5f, RecapThemes.fontRound(c), 0xF0FFFFFF), at(4, false));
                g.addView(big, wide(14));
                LinearLayout pair = new LinearLayout(c);
                LinearLayout left = RecapThemes.bentoCard(c, 0xFF22C55E, 0xFF10B981, 22);
                left.addView(Ui.text(c, c.getString(R.string.rc_plays), 11.5f, Ui.bold, 0xFF052E16));
                left.addView(Ui.text(c, String.format(Locale.getDefault(), "%,d", r.plays), 28f, RecapThemes.fontChunky(c), 0xFF052E16), at(4, false));
                pair.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                LinearLayout right = RecapThemes.bentoCard(c, 0xFF38BDF8, 0xFF0EA5E9, 22);
                right.addView(Ui.text(c, c.getString(R.string.rc_artists), 11.5f, Ui.bold, 0xFF082F49));
                right.addView(Ui.text(c, String.valueOf(r.artists), 28f, RecapThemes.fontChunky(c), 0xFF082F49), at(4, false));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                rlp.leftMargin = Ui.dp(10);
                pair.addView(right, rlp);
                g.addView(pair, wide(10));
                LinearLayout bot = new LinearLayout(c);
                bot.setGravity(Gravity.CENTER_VERTICAL);
                bot.setBackground(RecapViews.glass(20));
                bot.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(12));
                bot.addView(Ui.text(c, c.getString(R.string.rc_story_unique), 13f, Ui.medium, RecapViews.SOFT),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                bot.addView(RecapThemes.pillBadge(c, r.uniqueTracks + "", RecapThemes.AMBER, RecapThemes.INK));
                g.addView(bot, wide(10));
                hero(l, g);
                return l;
            });
        } else if (th == RecapThemes.VINYL) {
            nextBg = RecapThemes.vinylBg(1);
            add(null, c -> {
                LinearLayout l = stage(c);
                LinearLayout g = lefted(c);
                g.addView(RecapThemes.monoLabel(c, "REC ●  TOTAL RUNTIME", 12f, RecapThemes.TERRA));
                LinearLayout lcd = new LinearLayout(c);
                lcd.setOrientation(LinearLayout.VERTICAL);
                android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
                bg.setColor(0xFF0B0A09);
                bg.setCornerRadius(Ui.dpf(14));
                bg.setStroke(Ui.dp(1), 0x33FFFFFF);
                lcd.setBackground(bg);
                lcd.setPadding(Ui.dp(18), Ui.dp(16), Ui.dp(18), Ui.dp(16));
                long hrs = r.totalMs / 3_600_000L, remM = (r.totalMs / 60_000L) % 60L;
                TextView tc = Ui.text(c, String.format(Locale.US, "%02d:%02d:00", hrs, remM), 44f,
                        android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD), RecapThemes.AMBER);
                RecapThemes.glow(tc, RecapThemes.AMBER, 10f);
                tc.setLetterSpacing(0.04f);
                lcd.addView(tc);
                lcd.addView(RecapThemes.monoLabel(c, String.format(Locale.getDefault(), "%,d %s  ·  %s", minsVal, c.getString(R.string.rc_minutes_word), daysHoursLabel(c, r.totalMs)),
                        11.5f, 0x99F5EFE6), at(6, false));
                g.addView(lcd, wide(16));
                LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(44));
                vlp.topMargin = Ui.dp(24);
                g.addView(new RecapThemes.VuMeter(c), vlp);
                g.addView(RecapThemes.monoLabel(c, c.getString(R.string.rc_story_plays, r.plays, r.uniqueTracks), 12f, 0xCCF5EFE6), at(22, false));
                hero(l, g);
                return l;
            });
        } else {
            // Neon Minutes: Thermal Aurora + giant glowing lime numeral + live WaveStrip + 2-column Neon HUD pods
            nextBg = RecapThemes.thermalBg(0);
            add(null, c -> {
                LinearLayout l = stage(c);
                LinearLayout g = centred(c);
                g.addView(RecapThemes.neonPill(c, c.getString(R.string.rc_story_time_kicker), RecapThemes.NEON_LIME), at(0, true));
                TextView num = cText(counter(c, minsVal, minsVal >= 10000 ? 74f : 86f, RecapThemes.fontChunky(c)));
                RecapThemes.glow(num, RecapThemes.NEON_LIME, 22f);
                num.setIncludeFontPadding(false);
                g.addView(num, at(10, true));
                TextView sub = cText(Ui.text(c, c.getString(R.string.rc_minutes_word) + " · " + daysHoursLabel(c, r.totalMs), 16.5f, Ui.bold, 0xFFF4F6FA));
                sub.setSingleLine(false);
                g.addView(sub, at(6, true));
                LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(44));
                wlp.topMargin = Ui.dp(22);
                g.addView(new RecapThemes.WaveStrip(c, RecapThemes.NEON_LIME, RecapThemes.HOT_ROSE), wlp);
                LinearLayout pods = new LinearLayout(c);
                LinearLayout p1 = RecapThemes.neonHudCard(c, RecapThemes.ICE_SKY, 16);
                p1.addView(Ui.text(c, c.getString(R.string.rc_plays), 11.5f, Ui.bold, RecapThemes.ICE_SKY));
                p1.addView(Ui.text(c, String.format(Locale.getDefault(), "%,d", r.plays), 26f, RecapThemes.fontChunky(c), 0xFFFFFFFF), at(2, false));
                pods.addView(p1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                LinearLayout p2 = RecapThemes.neonHudCard(c, RecapThemes.HOT_ROSE, 16);
                p2.addView(Ui.text(c, c.getString(R.string.rc_story_unique), 11.5f, Ui.bold, RecapThemes.HOT_ROSE));
                p2.addView(Ui.text(c, String.format(Locale.getDefault(), "%,d", r.uniqueTracks), 26f, RecapThemes.fontChunky(c), 0xFFFFFFFF), at(2, false));
                LinearLayout.LayoutParams p2lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                p2lp.leftMargin = Ui.dp(10);
                pods.addView(p2, p2lp);
                g.addView(pods, wide(14));
                hero(l, g);
                return l;
            });
        }

        if (r.prev != null && r.period.kind != RecapStats.ALL && r.prevTotalMs > 0) addCompare(r);

        if (r.topArtists.size() >= 3) addQuiz(r.topArtists);

        // 5. Top Artist
        if (!r.topArtists.isEmpty()) {
            RecapStats.Rank a = r.topArtists.get(0);
            nextArt = a.art;
            String arStat = cShare(m, r, a);
            if (th == RecapThemes.WRAPPED) {
                nextBg = RecapThemes.wrappedBg(2, null);
                add(null, c -> {
                    LinearLayout l = stage(c);
                    LinearLayout g = lefted(c);
                    // Asymmetric editorial poster: #1 badge + right-shifted portrait + massive left headline
                    LinearLayout topRow = new LinearLayout(c);
                    topRow.setGravity(Gravity.CENTER_VERTICAL);
                    TextView rankBig = displayHead(c, "#1", 68f, RecapThemes.fontChunky(c), RecapThemes.LIME);
                    rankBig.setShadowLayer(0, Ui.dpf(4), Ui.dpf(4), RecapThemes.INK);
                    topRow.addView(rankBig, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    LinearLayout frame = RecapThemes.hardCard(c, 0xFFFFFFFF, RecapThemes.INK, 2, 7, 10);
                    frame.setPadding(Ui.dp(6), Ui.dp(6), Ui.dp(6) + Ui.dp(7), Ui.dp(6) + Ui.dp(7));
                    frame.addView(RecapThemes.coverOrTile(c, a.art, a.name, Ui.dp(156), 6f, false, 1));
                    frame.setRotation(3f);
                    topRow.addView(frame);
                    g.addView(topRow, wide(0));
                    g.addView(RecapThemes.stickerBadge(c, c.getString(R.string.rc_story_top_artist), RecapThemes.PINK, 0xFFFFFFFF, -1.5f), at(22, false));
                    TextView nm = displayHead(c, a.name, 46f, RecapThemes.fontGeo(c), RecapThemes.YELLOW);
                    nm.setShadowLayer(0, Ui.dpf(3), Ui.dpf(3), RecapThemes.INK);
                    g.addView(nm, at(10, false));
                    g.addView(RecapThemes.stickerBadge(c, arStat, RecapThemes.INK, RecapThemes.LIME, 0.8f), at(14, false));
                    hero(l, g);
                    return l;
                });
            } else if (th == RecapThemes.SCRAPBOOK) {
                nextBg = RecapThemes.scrapbookBg(1);
                add(null, c -> {
                    LinearLayout l = stage(c);
                    LinearLayout g = centred(c);
                    FrameLayout archWrap = new FrameLayout(c);
                    archWrap.setClipChildren(false);
                    int aw = Ui.dp(206), ah = Ui.dp(248);
                    archWrap.addView(new RecapThemes.ArchCover(c, a.art, a.name), new FrameLayout.LayoutParams(aw, ah, Gravity.CENTER_HORIZONTAL));
                    TextView badge = RecapThemes.pillBadge(c, "★ #1 ARTIST", RecapThemes.AMBER, RecapThemes.INK);
                    FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                    blp.bottomMargin = -Ui.dp(12);
                    archWrap.addView(badge, blp);
                    LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(aw, ah + Ui.dp(12));
                    wlp.gravity = Gravity.CENTER_HORIZONTAL;
                    g.addView(archWrap, wlp);
                    g.addView(cText(displayHead(c, a.name, 40f, RecapThemes.fontRound(c), RecapThemes.PEACH)), at(22, true));
                    g.addView(cText(body(c, c.getString(R.string.rc_story_top_artist) + " · " + arStat)), at(6, true));
                    hero(l, g);
                    return l;
                });
            } else if (th == RecapThemes.VINYL) {
                nextBg = RecapThemes.vinylBg(0);
                add(null, c -> {
                    LinearLayout l = stage(c);
                    LinearLayout g = centred(c);
                    g.addView(RecapThemes.sleeveDisc(c, a.art, a.name), at(0, true));
                    g.addView(cText(RecapThemes.monoLabel(c, "MOST SPUN ARTIST  ·  SIDE A", 11.5f, RecapThemes.AMBER)), at(28, true));
                    TextView nm = cText(displayHead(c, a.name, 42f, RecapThemes.fontSerif(c), RecapThemes.GOLD_CREAM));
                    g.addView(nm, at(6, true));
                    g.addView(cText(RecapThemes.monoLabel(c, arStat, 12f, 0xBBF5EFE6)), at(8, true));
                    hero(l, g);
                    return l;
                });
            } else {
                // Neon Top Artist: Thermal Aurora + NeonSpectrumRing circular portrait + glowing Gold Cream headline + Neon HUD stat bar
                nextBg = RecapThemes.thermalBg(1);
                add(null, c -> {
                    LinearLayout l = stage(c);
                    LinearLayout g = centred(c);
                    g.addView(RecapThemes.neonPill(c, "★  " + c.getString(R.string.rc_story_top_artist), RecapThemes.HOT_ROSE), at(0, true));
                    g.addView(new RecapThemes.NeonSpectrumRing(c, a.art, a.name, 196, true, RecapThemes.HOT_ROSE, RecapThemes.GOLD_CREAM), at(12, true));
                    TextView nm = cText(displayHead(c, a.name, 44f, RecapThemes.fontHeavy(c), RecapThemes.GOLD_CREAM));
                    RecapThemes.glow(nm, RecapThemes.GOLD_CREAM, 16f);
                    g.addView(nm, at(14, true));
                    LinearLayout statCard = RecapThemes.neonHudCard(c, RecapThemes.HOT_ROSE, 18);
                    statCard.setGravity(Gravity.CENTER_HORIZONTAL);
                    TextView st = cText(Ui.text(c, arStat, 14.5f, Ui.bold, 0xFFFFFFFF));
                    statCard.addView(st);
                    g.addView(statCard, wide(16));
                    hero(l, g);
                    return l;
                });
            }
            nextArt = a.art;
            if (th == RecapThemes.WRAPPED) nextBg = RecapThemes.wrappedBg(3, null);
            else if (th == RecapThemes.SCRAPBOOK) nextBg = RecapThemes.scrapbookBg(2);
            else if (th == RecapThemes.VINYL) nextBg = RecapThemes.vinylBg(1);
            else nextBg = RecapThemes.sonarBg(1);
            if (r.topArtists.size() >= 6) add(null, c -> bubblePage(c, r));
            else if (r.topArtists.size() >= 3) add(null, c -> rankPage(c, c.getString(R.string.recap_top_artists), r.topArtists, true, r.artists));
        }

        // 7. Top Track + Top 5 Tracks — zero clones of Top Artist or Intro!
        if (!r.topTracks.isEmpty()) {
            RecapStats.Rank s = r.topTracks.get(0);
            nextArt = s.art;
            String trackSub = (s.sub != null ? s.sub + " · " : "") + m.getString(R.string.rc_story_track_plays, s.plays);
            if (th == RecapThemes.WRAPPED) {
                nextBg = RecapThemes.wrappedBg(5, null);
                add(null, c -> {
                    LinearLayout l = stage(c);
                    LinearLayout g = lefted(c);
                    // Anti-template diagonal editorial poster: massive tilted #01 + overlapping raw rotated art + high-contrast ribbon
                    FrameLayout poster = new FrameLayout(c);
                    poster.setClipChildren(false);
                    TextView giant01 = displayHead(c, "01", 118f, RecapThemes.fontChunky(c), RecapThemes.INK);
                    giant01.setAlpha(0.18f);
                    giant01.setRotation(-6f);
                    giant01.setIncludeFontPadding(false);
                    poster.addView(giant01, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.TOP));
                    LinearLayout artWrap = new LinearLayout(c);
                    artWrap.setPadding(Ui.dp(5), Ui.dp(5), Ui.dp(5), Ui.dp(5));
                    artWrap.setBackgroundColor(RecapThemes.INK);
                    artWrap.setRotation(4.5f);
                    artWrap.addView(RecapThemes.coverOrTile(c, s.art, s.name, Ui.dp(178), 4f, false, 0));
                    FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.CENTER_VERTICAL);
                    alp.topMargin = Ui.dp(14);
                    alp.rightMargin = Ui.dp(4);
                    poster.addView(artWrap, alp);
                    View ribbon = RecapThemes.stickerBadge(c, c.getString(R.string.rc_story_track_plays, s.plays), RecapThemes.PINK, 0xFFFFFFFF, -3.5f);
                    FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.BOTTOM);
                    rlp.bottomMargin = Ui.dp(8);
                    poster.addView(ribbon, rlp);
                    g.addView(poster, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(218)));
                    g.addView(RecapThemes.stickerBadge(c, c.getString(R.string.rc_story_top_track), RecapThemes.INK, RecapThemes.YELLOW, -1.2f), at(18, false));
                    TextView nm = displayHead(c, s.name, 42f, RecapThemes.fontHeavy(c), RecapThemes.INK);
                    nm.setShadowLayer(0, Ui.dpf(3), Ui.dpf(3), RecapThemes.YELLOW);
                    g.addView(nm, at(8, false));
                    if (s.sub != null) g.addView(Ui.text(c, s.sub, 16f, RecapThemes.fontGeo(c), 0xDD111111), at(6, false));
                    hero(l, g);
                    return l;
                });
            } else if (th == RecapThemes.SCRAPBOOK) {
                nextBg = RecapThemes.scrapbookBg(0);
                add(null, c -> {
                    LinearLayout l = stage(c);
                    LinearLayout g = centred(c);
                    LinearLayout polaroid = new LinearLayout(c);
                    polaroid.setOrientation(LinearLayout.VERTICAL);
                    polaroid.setBackground(Ui.round(0xFFFAF8F5, 18));
                    polaroid.setPadding(Ui.dp(10), Ui.dp(10), Ui.dp(10), Ui.dp(14));
                    polaroid.setElevation(Ui.dpf(18));
                    polaroid.setRotation(-2f);
                    polaroid.addView(RecapThemes.coverOrTile(c, s.art, s.name, Ui.dp(202), 12f, false, 0));
                    TextView cap = Ui.text(c, c.getString(R.string.rc_story_track_plays, s.plays), 14f, RecapThemes.fontRound(c), 0xFF52525B);
                    cap.setGravity(Gravity.CENTER_HORIZONTAL);
                    cap.setPadding(0, Ui.dp(10), 0, 0);
                    polaroid.addView(cap, Widgets.MW);
                    g.addView(polaroid, at(0, true));
                    g.addView(RecapThemes.pillBadge(c, c.getString(R.string.rc_story_top_track), 0xFFF43F5E, 0xFFFFFFFF), at(22, true));
                    g.addView(cText(displayHead(c, s.name, 36f, RecapThemes.fontRound(c), RecapThemes.ICE_SKY)), at(8, true));
                    if (s.sub != null) g.addView(cText(body(c, s.sub)), at(4, true));
                    hero(l, g);
                    return l;
                });
            } else if (th == RecapThemes.VINYL) {
                // Uses CassetteTape instead of repeating VinylDisc!
                nextBg = RecapThemes.vinylBg(2);
                add(null, c -> {
                    LinearLayout l = stage(c);
                    LinearLayout g = centred(c);
                    RecapThemes.CassetteTape tape = new RecapThemes.CassetteTape(c, s.name, trackSub);
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(Ui.dp(296), Ui.dp(186));
                    tlp.gravity = Gravity.CENTER_HORIZONTAL;
                    g.addView(tape, tlp);
                    g.addView(cText(RecapThemes.monoLabel(c, "CASSETTE DECK  ·  TRACK 01", 11.5f, RecapThemes.AMBER)), at(26, true));
                    TextView nm = cText(displayHead(c, s.name, 36f, RecapThemes.fontSerif(c), RecapThemes.PEACH));
                    g.addView(nm, at(6, true));
                    g.addView(cText(RecapThemes.monoLabel(c, trackSub, 11.5f, 0xCCF5EFE6)), at(8, true));
                    hero(l, g);
                    return l;
                });
            } else {
                // Neon Top Track: Kinetic backdrop + split neon poster (massive glowing 01 + rimmed cover) + WaveStrip
                nextBg = RecapThemes.kineticBg(2, "TOP 01");
                add(null, c -> {
                    LinearLayout l = stage(c);
                    LinearLayout g = lefted(c);
                    LinearLayout topRow = new LinearLayout(c);
                    topRow.setGravity(Gravity.BOTTOM);
                    TextView big01 = displayHead(c, "01", 82f, RecapThemes.fontChunky(c), RecapThemes.ICE_SKY);
                    RecapThemes.glow(big01, RecapThemes.ICE_SKY, 20f);
                    big01.setIncludeFontPadding(false);
                    topRow.addView(big01, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    LinearLayout covRim = RecapThemes.neonHudCard(c, RecapThemes.ICE_SKY, 20);
                    covRim.setPadding(Ui.dp(6), Ui.dp(6), Ui.dp(6), Ui.dp(6));
                    covRim.addView(RecapThemes.coverOrTile(c, s.art, s.name, Ui.dp(162), 14f, false, 0));
                    topRow.addView(covRim);
                    g.addView(topRow, wide(0));
                    g.addView(RecapThemes.neonPill(c, c.getString(R.string.rc_story_top_track), RecapThemes.ICE_SKY), at(22, false));
                    TextView nm = displayHead(c, s.name, 40f, RecapThemes.fontHeavy(c), 0xFFFFFFFF);
                    RecapThemes.glow(nm, RecapThemes.ICE_SKY, 10f);
                    g.addView(nm, at(8, false));
                    LinearLayout subCard = RecapThemes.neonHudCard(c, RecapThemes.EMERALD, 16);
                    subCard.addView(Ui.text(c, trackSub, 14f, Ui.bold, RecapThemes.EMERALD));
                    g.addView(subCard, wide(14));
                    LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(38));
                    wlp.topMargin = Ui.dp(14);
                    g.addView(new RecapThemes.WaveStrip(c, RecapThemes.ICE_SKY, RecapThemes.EMERALD), wlp);
                    hero(l, g);
                    return l;
                });
            }
            if (r.topTracks.size() >= 3) {
                nextArt = s.art;
                if (th == RecapThemes.WRAPPED) nextBg = RecapThemes.wrappedBg(3, null);
                else if (th == RecapThemes.SCRAPBOOK) nextBg = RecapThemes.scrapbookBg(2);
                else if (th == RecapThemes.VINYL) nextBg = RecapThemes.vinylBg(0);
                else nextBg = RecapThemes.thermalBg(2);
                add(null, c -> rankPage(c, c.getString(R.string.recap_top_tracks), r.topTracks, false, r.uniqueTracks));
            }
        }

        // 8. World Country Breakdown — Dot-matrix world atlas + curved flight-path arcs + 4 genuinely distinct global layouts
        if (!r.topCountries.isEmpty()) {
            long countryKnownMs = 0;
            for (RecapStats.Rank cr : r.topCountries) countryKnownMs += cr.ms;
            final long cDenom = Math.max(1L, countryKnownMs);
            final int nCountries = r.topCountries.size();
            final RecapStats.Rank topC = r.topCountries.get(0);
            final RecapWorld.CountryMeta topCm = RecapWorld.metaOf(topC.key);
            final String topFlag = topCm != null ? topCm.flag : "";
            final int topPct = Math.max(1, Math.round(topC.ms * 100f / cDenom));
            if (th == RecapThemes.WRAPPED) nextBg = RecapThemes.wrappedBg(2, null);
            else if (th == RecapThemes.SCRAPBOOK) nextBg = RecapThemes.scrapbookBg(3);
            else if (th == RecapThemes.VINYL) nextBg = RecapThemes.vinylBg(1);
            else nextBg = RecapThemes.sonarBg(0);
            add(null, c -> {
                LinearLayout l = stage(c);
                if (th == RecapThemes.WRAPPED) {
                    // WORLD TOUR PASSPORT: tilted stamp + dark dot-matrix atlas + stacked color proportion bar + stamp chips
                    LinearLayout g = lefted(c);
                    g.addView(RecapThemes.stickerBadge(c, "WORLD TOUR  ·  " + nCountries + " COUNTRIES", RecapThemes.YELLOW, RecapThemes.INK, -1.6f));
                    TextView hd = displayHead(c, topFlag + " " + topC.name + " " + topPct + "%", 38f, RecapThemes.fontHeavy(c), RecapThemes.LIME);
                    hd.setShadowLayer(0, Ui.dpf(3), Ui.dpf(3), RecapThemes.INK);
                    g.addView(hd, at(8, false));
                    LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(204));
                    mlp.topMargin = Ui.dp(14);
                    g.addView(new RecapWorld.WorldMapView(c, r.topCountries, cDenom, RecapThemes.WRAPPED), mlp);
                    // Horizontal stacked proportional color strip
                    LinearLayout bar = new LinearLayout(c);
                    bar.setPadding(Ui.dp(3), Ui.dp(3), Ui.dp(3), Ui.dp(3));
                    bar.setBackgroundColor(RecapThemes.INK);
                    int barN = Math.min(5, r.topCountries.size());
                    int[] stripCols = {RecapThemes.LIME, RecapThemes.PINK, RecapThemes.YELLOW, RecapThemes.SKY, 0xFFFFFFFF};
                    for (int i = 0; i < barN; i++) {
                        int wPct = Math.max(4, Math.round(r.topCountries.get(i).ms * 100f / cDenom));
                        View seg = new View(c);
                        seg.setBackgroundColor(stripCols[i % stripCols.length]);
                        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, Ui.dp(12), wPct);
                        if (i > 0) slp.leftMargin = Ui.dp(2);
                        bar.addView(seg, slp);
                    }
                    g.addView(bar, wide(14));
                    // Tilted passport stamp chips
                    LinearLayout chips = new LinearLayout(c);
                    chips.setClipChildren(false);
                    int chipN = Math.min(3, r.topCountries.size());
                    for (int i = 0; i < chipN; i++) {
                        RecapStats.Rank cr = r.topCountries.get(i);
                        RecapWorld.CountryMeta cm = RecapWorld.metaOf(cr.key);
                        int cp = Math.max(1, Math.round(cr.ms * 100f / cDenom));
                        String lbl = (cm != null ? cm.flag + " " : "") + cr.name + " " + cp + "%";
                        View ch = RecapThemes.stickerBadge(c, lbl, stripCols[i % stripCols.length], RecapThemes.INK, i % 2 == 0 ? -1.4f : 1.4f);
                        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        if (i > 0) clp.leftMargin = Ui.dp(8);
                        chips.addView(ch, clp);
                    }
                    g.addView(chips, wide(14));
                    hero(l, g);
                    return l;
                } else if (th == RecapThemes.SCRAPBOOK) {
                    // SOUND POSTCARDS: warm atlas + tilted boarding-pass postcard rows with cover art & #1 track
                    LinearLayout g = lefted(c);
                    g.addView(RecapThemes.pillBadge(c, c.getString(R.string.rc_world_kicker) + " · " + nCountries, 0x33FDE68A, RecapThemes.GOLD_CREAM));
                    TextView hd = displayHead(c, c.getString(R.string.rc_world_count, nCountries), 28f, RecapThemes.fontRound(c), RecapThemes.GOLD_CREAM);
                    g.addView(hd, at(6, false));
                    LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(190));
                    mlp.topMargin = Ui.dp(12);
                    g.addView(new RecapWorld.WorldMapView(c, r.topCountries, cDenom, RecapThemes.SCRAPBOOK), mlp);
                    int pcN = Math.min(3, r.topCountries.size());
                    for (int i = 0; i < pcN; i++) {
                        RecapStats.Rank cr = r.topCountries.get(i);
                        RecapWorld.CountryMeta cm = RecapWorld.metaOf(cr.key);
                        int cp = Math.max(1, Math.round(cr.ms * 100f / cDenom));
                        LinearLayout card = new LinearLayout(c);
                        card.setGravity(Gravity.CENTER_VERTICAL);
                        card.setBackground(Ui.round(0xFFFAF8F5, 16));
                        card.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(12), Ui.dp(8));
                        card.setRotation(i % 2 == 0 ? -1.0f : 1.0f);
                        card.addView(RecapThemes.coverOrTile(c, cr.art, cr.name, Ui.dp(38), 8f, false, i));
                        LinearLayout col = new LinearLayout(c);
                        col.setOrientation(LinearLayout.VERTICAL);
                        col.setPadding(Ui.dp(10), 0, Ui.dp(8), 0);
                        col.addView(Ui.text(c, (cm != null ? cm.flag + " " : "") + cr.name, 14.5f, RecapThemes.fontRound(c), 0xFF18181B));
                        if (cr.sub != null && !cr.sub.isEmpty()) {
                            TextView sn = Ui.text(c, cr.sub, 11.5f, Ui.regular, 0xFF52525B);
                            sn.setSingleLine(true); sn.setEllipsize(android.text.TextUtils.TruncateAt.END);
                            col.addView(sn);
                        }
                        card.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        card.addView(RecapThemes.pillBadge(c, cp + "%", cm != null ? cm.color : RecapThemes.AMBER, RecapThemes.INK));
                        g.addView(card, wide(i == 0 ? 12 : 8));
                    }
                    hero(l, g);
                    return l;
                } else if (th == RecapThemes.VINYL) {
                    // SHORTWAVE WORLD LOG: monospace header + amber atlas + frequency/share ledger
                    LinearLayout g = lefted(c);
                    g.addView(RecapThemes.monoLabel(c, "SHORTWAVE SIGNAL LOG  ·  " + nCountries + " REGIONS", 11.5f, RecapThemes.AMBER));
                    TextView hd = displayHead(c, topFlag + " " + topC.name + " · " + topPct + "%", 34f, RecapThemes.fontSerif(c), RecapThemes.GOLD_CREAM);
                    g.addView(hd, at(6, false));
                    LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(202));
                    mlp.topMargin = Ui.dp(14);
                    g.addView(new RecapWorld.WorldMapView(c, r.topCountries, cDenom, RecapThemes.VINYL), mlp);
                    LinearLayout log = new LinearLayout(c);
                    log.setOrientation(LinearLayout.VERTICAL);
                    android.graphics.drawable.GradientDrawable lb = new android.graphics.drawable.GradientDrawable();
                    lb.setColor(0xFF1B1713); lb.setCornerRadius(Ui.dpf(14)); lb.setStroke(Ui.dp(1), 0x44F5B841);
                    log.setBackground(lb);
                    log.setPadding(Ui.dp(14), Ui.dp(10), Ui.dp(14), Ui.dp(10));
                    android.graphics.Typeface monoB = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
                    int logN = Math.min(4, r.topCountries.size());
                    for (int i = 0; i < logN; i++) {
                        RecapStats.Rank cr = r.topCountries.get(i);
                        RecapWorld.CountryMeta cm = RecapWorld.metaOf(cr.key);
                        int cp = Math.max(1, Math.round(cr.ms * 100f / cDenom));
                        LinearLayout row = new LinearLayout(c);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setPadding(0, Ui.dp(5), 0, Ui.dp(5));
                        if (i > 0) row.setBackground(RecapViews.hairline());
                        TextView codeV = Ui.text(c, cr.key, 12f, monoB, RecapThemes.AMBER);
                        codeV.setMinWidth(Ui.dp(32));
                        row.addView(codeV);
                        TextView nmV = Ui.text(c, (cm != null ? cm.flag + " " : "") + cr.name + (cr.sub != null && !cr.sub.isEmpty() ? " · " + cr.sub : ""), 13.5f, i == 0 ? RecapThemes.fontSerif(c) : Ui.regular, RecapThemes.VINYL_TEXT);
                        nmV.setSingleLine(true); nmV.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        row.addView(nmV, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        TextView pV = Ui.text(c, String.format(Locale.US, "%2d%%", cp), 12.5f, monoB, i == 0 ? RecapThemes.AMBER : 0xCCF5EFE6);
                        pV.setPadding(Ui.dp(8), 0, 0, 0);
                        row.addView(pV);
                        log.addView(row, Widgets.MW);
                    }
                    g.addView(log, wide(14));
                    hero(l, g);
                    return l;
                } else {
                    // NEON GLOBAL SIGNAL ATLAS: Sonar backdrop + glowing hero country + live WorldMapView + 3-column HUD telemetry pods
                    LinearLayout g = centred(c);
                    g.addView(RecapThemes.neonPill(c, "GLOBAL MAP  ·  " + nCountries + "개국", RecapThemes.ICE_SKY), at(0, true));
                    TextView heroC = cText(displayHead(c, topFlag + " " + topC.name + " " + topPct + "%", 38f, RecapThemes.fontChunky(c), RecapThemes.NEON_LIME));
                    RecapThemes.glow(heroC, RecapThemes.NEON_LIME, 16f);
                    g.addView(heroC, at(8, true));
                    LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(218));
                    mlp.topMargin = Ui.dp(14);
                    g.addView(new RecapWorld.WorldMapView(c, r.topCountries, cDenom, RecapThemes.NEON), mlp);
                    LinearLayout pods = new LinearLayout(c);
                    int podN = Math.min(3, r.topCountries.size());
                    for (int i = 0; i < podN; i++) {
                        RecapStats.Rank cr = r.topCountries.get(i);
                        RecapWorld.CountryMeta cm = RecapWorld.metaOf(cr.key);
                        int ac = cm != null ? cm.color : RecapThemes.ICE_SKY;
                        int cp = Math.max(1, Math.round(cr.ms * 100f / cDenom));
                        LinearLayout pod = RecapThemes.neonHudCard(c, ac, 16);
                        pod.setPadding(Ui.dp(10), Ui.dp(10), Ui.dp(10), Ui.dp(10));
                        pod.addView(Ui.text(c, (cm != null ? cm.flag + " " : "") + cr.name, 12f, Ui.bold, 0xFFFFFFFF));
                        TextView pv = Ui.text(c, cp + "%", 22f, RecapThemes.fontChunky(c), ac);
                        RecapThemes.glow(pv, ac, 8f);
                        pod.addView(pv, at(2, false));
                        if (cr.sub != null && !cr.sub.isEmpty()) {
                            TextView sn = Ui.text(c, cr.sub, 10.5f, Ui.regular, 0xBBFFFFFF);
                            sn.setSingleLine(true); sn.setEllipsize(android.text.TextUtils.TruncateAt.END);
                            pod.addView(sn, at(2, false));
                        }
                        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                        if (i > 0) plp.leftMargin = Ui.dp(8);
                        pods.addView(pod, plp);
                    }
                    g.addView(pods, wide(14));
                    hero(l, g);
                    return l;
                }
            });
        }

        // 9. Peak Hour — Dial on Neon, SkyArcView on Scrapbook, 24h PeakPillars skyline on Wrapped/Vinyl
        if (r.exactEvents > 0) {
            int peak = 0;
            for (int i = 0; i < 24; i++) if (r.hourMs[i] > r.hourMs[peak]) peak = i;
            final int ph = peak;
            if (th == RecapThemes.WRAPPED) nextBg = RecapThemes.wrappedBg(4, null);
            else if (th == RecapThemes.SCRAPBOOK) nextBg = RecapThemes.scrapbookBg(1);
            else if (th == RecapThemes.VINYL) nextBg = RecapThemes.vinylBg(1);
            else nextBg = RecapThemes.sonarBg(1);
            add(null, c -> {
                LinearLayout l = stage(c);
                String[] marks = new String[4];
                for (int k = 0; k < 4; k++) marks[k] = RecapUi.hourLabel(c, k * 6);
                if (th == RecapThemes.WRAPPED) {
                    LinearLayout g = lefted(c);
                    g.addView(RecapThemes.stickerBadge(c, c.getString(R.string.rc_story_clock_kicker), RecapThemes.LIME, RecapThemes.INK, -1.8f));
                    TextView hr = displayHead(c, RecapUi.hourLabel(c, ph), 62f, RecapThemes.fontGeo(c), RecapThemes.HOT_ROSE);
                    RecapThemes.glow(hr, RecapThemes.HOT_ROSE, 12f);
                    g.addView(hr, at(10, false));
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(150));
                    plp.topMargin = Ui.dp(26);
                    g.addView(new RecapThemes.PeakPillars(c, r.hourMs, ph, 0x55FFFFFF, RecapThemes.LIME, 0xBBFFFFFF), plp);
                    hero(l, g);
                    return l;
                } else if (th == RecapThemes.VINYL) {
                    LinearLayout g = lefted(c);
                    g.addView(RecapThemes.monoLabel(c, "PEAK BROADCAST SPECTRUM", 11.5f, RecapThemes.AMBER));
                    TextView hr = displayHead(c, RecapUi.hourLabel(c, ph), 62f, RecapThemes.fontSerif(c), RecapThemes.AMBER);
                    g.addView(hr, at(6, false));
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(150));
                    plp.topMargin = Ui.dp(26);
                    g.addView(new RecapThemes.PeakPillars(c, r.hourMs, ph, 0x44F5EFE6, RecapThemes.TERRA, 0x99F5EFE6), plp);
                    hero(l, g);
                    return l;
                } else if (th == RecapThemes.SCRAPBOOK) {
                    LinearLayout g = centred(c);
                    g.addView(RecapThemes.pillBadge(c, c.getString(R.string.rc_story_clock_kicker), 0x33FFAD87, RecapThemes.PEACH), at(0, true));
                    TextView hr = cText(displayHead(c, RecapUi.hourLabel(c, ph), 58f, RecapThemes.fontRound(c), RecapThemes.PEACH));
                    g.addView(hr, at(10, true));
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(180));
                    slp.topMargin = Ui.dp(22);
                    g.addView(new RecapWorld.SkyArcView(c, r.hourMs, ph, RecapThemes.PEACH), slp);
                    hero(l, g);
                    return l;
                } else {
                    // Neon Peak Hour: Sonar Wave + neon pill + glowing chunky ice-sky hour + circular Dial inside HUD frame
                    LinearLayout g = centred(c);
                    g.addView(RecapThemes.neonPill(c, c.getString(R.string.rc_story_clock_kicker), RecapThemes.ICE_SKY), at(0, true));
                    TextView hr = cText(displayHead(c, RecapUi.hourLabel(c, ph), 62f, RecapThemes.fontChunky(c), RecapThemes.ICE_SKY));
                    RecapThemes.glow(hr, RecapThemes.ICE_SKY, 20f);
                    g.addView(hr, at(8, true));
                    LinearLayout dialBox = RecapThemes.neonHudCard(c, RecapThemes.ICE_SKY, 24);
                    dialBox.setPadding(Ui.dp(14), Ui.dp(18), Ui.dp(14), Ui.dp(18));
                    dialBox.addView(new RecapViews.Dial(c, r.hourMs, ph, marks), Widgets.MW);
                    g.addView(dialBox, wide(18));
                    hero(l, g);
                    return l;
                }
            });
        }

        // 10. Discovery — 4 distinct compositions (Thermal HUD / Wrapped poster / Scrapbook duo / Vinyl log)
        if (!r.newArtists.isEmpty() || !r.newTracks.isEmpty()) {
            RecapStats.Rank nt = r.newTracks.isEmpty() ? null : r.newTracks.get(0);
            nextArt = nt != null ? nt.art : null;
            if (th == RecapThemes.WRAPPED) nextBg = RecapThemes.wrappedBg(0, null);
            else if (th == RecapThemes.SCRAPBOOK) nextBg = RecapThemes.scrapbookBg(3);
            else if (th == RecapThemes.VINYL) nextBg = RecapThemes.vinylBg(2);
            else nextBg = RecapThemes.thermalBg(1);
            add(null, c -> {
                LinearLayout l = stage(c);
                if (th == RecapThemes.WRAPPED) {
                    LinearLayout g = lefted(c);
                    g.addView(RecapThemes.stickerBadge(c, c.getString(R.string.rc_story_discovery_kicker), 0xFFFFFFFF, RecapThemes.INK, -2f));
                    g.addView(figure(c, r.newArtists.size(), 80f, c.getString(R.string.rc_story_new_artists), false,
                            RecapThemes.INK, 0xCC111111, RecapThemes.fontGeo(c), 0f), at(12, false));
                    if (nt != null) {
                        LinearLayout card = RecapThemes.hardCard(c, RecapThemes.PINK, RecapThemes.INK, 2, 6, 8);
                        card.setRotation(1.2f);
                        card.addView(Ui.text(c, c.getString(R.string.rc_story_best_new), 11.5f, Ui.bold, 0xDDFFFFFF));
                        card.addView(Ui.text(c, nt.name, 18f, RecapThemes.fontHeavy(c), 0xFFFFFFFF), at(4, false));
                        g.addView(card, wide(20));
                    }
                    hero(l, g);
                    return l;
                } else if (th == RecapThemes.SCRAPBOOK) {
                    LinearLayout g = lefted(c);
                    g.addView(RecapThemes.pillBadge(c, c.getString(R.string.rc_story_discovery_kicker), 0xFF10B981, 0xFF052E16));
                    LinearLayout tile = RecapThemes.bentoCard(c, 0xFF10B981, 0xFF0D9488, 22);
                    tile.addView(figure(c, r.newArtists.size(), 64f, c.getString(R.string.rc_story_new_artists), false,
                            0xFF042F2E, 0xCC042F2E, RecapThemes.fontChunky(c), 0f));
                    g.addView(tile, wide(16));
                    if (nt != null) {
                        LinearLayout note = new LinearLayout(c);
                        note.setGravity(Gravity.CENTER_VERTICAL);
                        note.setBackground(Ui.round(0xFFFAF8F5, 18));
                        note.setPadding(Ui.dp(12), Ui.dp(12), Ui.dp(14), Ui.dp(12));
                        note.setRotation(-1.2f);
                        note.addView(RecapThemes.coverOrTile(c, nt.art, nt.name, Ui.dp(54), 10f, false, 2));
                        LinearLayout col = new LinearLayout(c);
                        col.setOrientation(LinearLayout.VERTICAL);
                        col.setPadding(Ui.dp(12), 0, 0, 0);
                        col.addView(Ui.text(c, c.getString(R.string.rc_story_best_new), 11.5f, Ui.bold, 0xFF71717A));
                        col.addView(Ui.text(c, nt.name, 17f, RecapThemes.fontRound(c), 0xFF18181B), at(2, false));
                        note.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        g.addView(note, wide(14));
                    }
                    hero(l, g);
                    return l;
                } else if (th == RecapThemes.VINYL) {
                    LinearLayout g = lefted(c);
                    g.addView(RecapThemes.monoLabel(c, "NEW PRESSINGS ARCHIVE", 11.5f, RecapThemes.AMBER));
                    g.addView(figure(c, r.newArtists.size(), 78f, c.getString(R.string.rc_story_new_artists), false,
                            RecapThemes.GOLD_CREAM, 0xBBF5EFE6, RecapThemes.fontSerif(c), 0f), at(10, false));
                    if (nt != null) {
                        LinearLayout log = new LinearLayout(c);
                        log.setOrientation(LinearLayout.VERTICAL);
                        android.graphics.drawable.GradientDrawable lb = new android.graphics.drawable.GradientDrawable();
                        lb.setColor(0xFF221D18); lb.setCornerRadius(Ui.dpf(12)); lb.setStroke(Ui.dp(1), 0x44F5B841);
                        log.setBackground(lb);
                        log.setPadding(Ui.dp(16), Ui.dp(14), Ui.dp(16), Ui.dp(14));
                        log.addView(RecapThemes.monoLabel(c, "HIGHLIGHT  ·  " + c.getString(R.string.rc_story_best_new), 11f, RecapThemes.AMBER));
                        log.addView(displayHead(c, nt.name, 22f, RecapThemes.fontSerif(c), RecapThemes.VINYL_TEXT), at(6, false));
                        g.addView(log, wide(22));
                    }
                    hero(l, g);
                    return l;
                } else {
                    // Neon Discovery: Thermal Aura + neon pill + giant chunky glowing peach numeral + Neon HUD card
                    LinearLayout g = centred(c);
                    g.addView(RecapThemes.neonPill(c, c.getString(R.string.rc_story_discovery_kicker), RecapThemes.PEACH), at(0, true));
                    TextView num = cText(counter(c, r.newArtists.size(), 90f, RecapThemes.fontChunky(c)));
                    RecapThemes.glow(num, RecapThemes.PEACH, 22f);
                    num.setIncludeFontPadding(false);
                    g.addView(num, at(8, true));
                    TextView sub = cText(Ui.text(c, c.getString(R.string.rc_story_new_artists), 18f, Ui.bold, 0xFFF4F6FA));
                    g.addView(sub, at(6, true));
                    if (nt != null) {
                        LinearLayout bar = RecapThemes.neonHudCard(c, RecapThemes.PEACH, 20);
                        bar.setOrientation(LinearLayout.HORIZONTAL);
                        bar.setGravity(Gravity.CENTER_VERTICAL);
                        bar.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(16), Ui.dp(10));
                        bar.addView(RecapThemes.coverOrTile(c, nt.art, nt.name, Ui.dp(48), 10f, false, 3));
                        LinearLayout col = new LinearLayout(c);
                        col.setOrientation(LinearLayout.VERTICAL);
                        col.setPadding(Ui.dp(12), 0, 0, 0);
                        col.addView(Ui.text(c, c.getString(R.string.rc_story_best_new), 11.5f, Ui.bold, RecapThemes.PEACH));
                        col.addView(Ui.text(c, nt.name, 16.5f, RecapThemes.fontHeavy(c), 0xFFFFFFFF), at(2, false));
                        bar.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        g.addView(bar, wide(24));
                    }
                    hero(l, g);
                    return l;
                }
            });
        }

        // 11. Longest Streak — Sonar Wave on Neon, StreakChain punch-card on Wrapped/Vinyl, Calendar on Neon/Scrapbook
        if (r.exactEvents > 0 && r.longestStreak > 0) {
            if (th == RecapThemes.WRAPPED) nextBg = RecapThemes.wrappedBg(4, null);
            else if (th == RecapThemes.SCRAPBOOK) nextBg = RecapThemes.scrapbookBg(0);
            else if (th == RecapThemes.VINYL) nextBg = RecapThemes.vinylBg(2);
            else nextBg = RecapThemes.sonarBg(2);
            add(null, c -> {
                LinearLayout l = stage(c);
                if (th == RecapThemes.WRAPPED) {
                    LinearLayout g = lefted(c);
                    g.addView(RecapThemes.stickerBadge(c, c.getString(R.string.rc_story_habits), RecapThemes.YELLOW, RecapThemes.INK, 1.8f));
                    g.addView(figure(c, r.longestStreak, 82f, c.getString(R.string.rc_story_streak), false,
                            RecapThemes.LIME, 0xCCFFFFFF, RecapThemes.fontHeavy(c), 12f), at(10, false));
                    LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(88));
                    cl.topMargin = Ui.dp(26);
                    g.addView(new RecapThemes.StreakChain(c, r.longestStreak, RecapThemes.LIME, 0x22FFFFFF, RecapThemes.INK), cl);
                    hero(l, g);
                    return l;
                } else if (th == RecapThemes.VINYL) {
                    LinearLayout g = lefted(c);
                    g.addView(RecapThemes.monoLabel(c, "CONTINUOUS PLAY RUN", 11.5f, RecapThemes.AMBER));
                    g.addView(figure(c, r.longestStreak, 80f, c.getString(R.string.rc_story_streak), false,
                            RecapThemes.AMBER, 0xBBF5EFE6, RecapThemes.fontSerif(c), 0f), at(8, false));
                    LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(88));
                    cl.topMargin = Ui.dp(26);
                    g.addView(new RecapThemes.StreakChain(c, r.longestStreak, RecapThemes.AMBER, 0x22F5EFE6, RecapThemes.VINYL_BG), cl);
                    hero(l, g);
                    return l;
                } else if (th == RecapThemes.SCRAPBOOK) {
                    LinearLayout g = lefted(c);
                    g.addView(RecapThemes.pillBadge(c, c.getString(R.string.rc_story_habits), 0xFFF43F5E, 0xFFFFFFFF));
                    g.addView(figure(c, r.longestStreak, 76f, c.getString(R.string.rc_story_streak), false,
                            RecapThemes.GOLD_CREAM, RecapViews.SOFT, RecapThemes.fontRound(c), 0f), at(8, false));
                    View cal = streakCalendar(c, r);
                    if (cal != null) {
                        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        cl.topMargin = Ui.dp(24);
                        g.addView(cal, cl);
                    } else {
                        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(88));
                        cl.topMargin = Ui.dp(24);
                        g.addView(new RecapThemes.StreakChain(c, r.longestStreak, RecapThemes.HOT_ROSE, 0x22FFFFFF, 0xFFFFFFFF), cl);
                    }
                    hero(l, g);
                    return l;
                } else {
                    // Neon Streak: Sonar Wave + neon pill + giant chunky glowing rose-pink numeral + HUD calendar/chain
                    LinearLayout g = centred(c);
                    g.addView(RecapThemes.neonPill(c, c.getString(R.string.rc_story_habits), RecapThemes.HOT_ROSE), at(0, true));
                    TextView num = cText(counter(c, r.longestStreak, 94f, RecapThemes.fontChunky(c)));
                    RecapThemes.glow(num, RecapThemes.HOT_ROSE, 22f);
                    num.setIncludeFontPadding(false);
                    g.addView(num, at(6, true));
                    TextView sub = cText(Ui.text(c, c.getString(R.string.rc_story_streak), 18f, Ui.bold, 0xFFF4F6FA));
                    g.addView(sub, at(6, true));
                    LinearLayout box = RecapThemes.neonHudCard(c, RecapThemes.HOT_ROSE, 20);
                    View cal = streakCalendar(c, r);
                    if (cal != null) box.addView(cal, Widgets.MW);
                    else box.addView(new RecapThemes.StreakChain(c, r.longestStreak, RecapThemes.HOT_ROSE, 0x22FFFFFF, RecapThemes.INK),
                            new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(88)));
                    g.addView(box, wide(20));
                    hero(l, g);
                    return l;
                }
            });
        }

        // 12. Hooked On
        if (th == RecapThemes.WRAPPED) nextBg = RecapThemes.wrappedBg(3, null);
        else if (th == RecapThemes.SCRAPBOOK) nextBg = RecapThemes.scrapbookBg(3);
        else if (th == RecapThemes.VINYL) nextBg = RecapThemes.vinylBg(0);
        else nextBg = RecapThemes.kineticBg(0, "HOOKED");
        add(null, c -> hookedPage(c, r));

        addIdPage(r);
        // 14. Themed Summary Card + Share
        nextArt = r.topTracks.isEmpty() ? null : r.topTracks.get(0).art;
        if (th == RecapThemes.WRAPPED) nextBg = RecapThemes.wrappedBg(4, null);
        else if (th == RecapThemes.SCRAPBOOK) nextBg = RecapThemes.scrapbookBg(0);
        else if (th == RecapThemes.VINYL) nextBg = RecapThemes.vinylBg(1);
        else nextBg = RecapThemes.thermalBg(0);
        final int shareTheme = th;
        add(null, c -> {
            FrameLayout f = new FrameLayout(c);
            f.setClipChildren(false);
            LinearLayout stack = new LinearLayout(c);
            stack.setOrientation(LinearLayout.VERTICAL);
            stack.setClipChildren(false);
            View card = RecapThemes.summaryCard(c, shareTheme, r, null);
            card.setTag("keep");   // carries its own styled surface
            stack.addView(card, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            sl.leftMargin = sl.rightMargin = Ui.dp(22);
            sl.bottomMargin = Ui.dp(44);
            f.addView(stack, sl);
            int btnBg = shareTheme == RecapThemes.WRAPPED ? RecapThemes.LIME
                    : (shareTheme == RecapThemes.VINYL ? RecapThemes.AMBER
                    : (shareTheme == RecapThemes.NEON ? RecapThemes.NEON_LIME : 0xFFFFFFFF));
            TextView share = RecapUi.pill(c, c.getString(R.string.rc_share_card), btnBg, 0xFF111111);
            share.setOnClickListener(v -> shareSummary(m, shareTheme, r, null));
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(46), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            bl.bottomMargin = Ui.dp(8);
            f.addView(share, bl);
            return f;
        });
    }

    /** The listener ID, with its own timing. */
    private void addIdPage(RecapStats.Report r) {
        // 13. Blue Hole — NowAndThen signature finale (8 regular types; Hidden Card Ahyeon unlocks at 8/8 collected)
        final String[] persona = persona(m, r);
        final boolean hiddenUnlocked = RecapIds.allRegularCollected(m);
        add(null, c -> {
            FrameLayout f = new FrameLayout(c);
            f.setClipChildren(false);
            boolean over = !preview && RecapIds.issues(r.period, System.currentTimeMillis());
            if (over) RecapIds.issue(c, r.period, personaIndex(r));
            boolean unlockedNow = RecapIds.allRegularCollected(c);
            f.addView(new RecapHole(c, topTypes(r), typeWeights(r), r.period.kind == RecapStats.YEAR,
                    c.getString(preview ? R.string.rc_sample : over ? R.string.rc_ids_added : R.string.rc_ids_later), persona[1],
                    cards ? RecapCards.reason(c, r, personaIndex(r))
                            : c.getString(R.string.rc_story_diversity, Math.round(r.diversity * 100), RecapUi.pct(r.concentration)),
                    unlockedNow));
            return f;
        });
        pages.get(pages.size() - 1).ms = RecapHole.pageMs(hiddenUnlocked);
        pages.get(pages.size() - 1).bare = true;
    }

    private static String cShare(Context c, RecapStats.Report r, RecapStats.Rank a) {
        float share = r.totalMs > 0 ? a.ms / (float) r.totalMs : 0f;
        return c.getString(R.string.rc_story_artist_time, RecapUi.minutes(a.ms), RecapUi.pct(share));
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

    /** Numbered top five styled according to the active theme. */
    private View rankPage(Context c, String title, List<RecapStats.Rank> list, boolean round, int total) {
        LinearLayout l = column(c, Gravity.TOP);
        l.setPadding(l.getPaddingLeft(), Ui.dp(20), l.getPaddingRight(), l.getPaddingBottom());
        String subHead = c.getString(round ? R.string.rc_story_of_artists : R.string.rc_story_of_songs, Math.max(total, list.size()));

        if (theme == RecapThemes.WRAPPED) {
            l.addView(RecapThemes.stickerBadge(c, title.toUpperCase(Locale.ROOT), RecapThemes.INK, RecapThemes.LIME, -1.5f));
            TextView hd = displayHead(c, subHead, 28f, RecapThemes.fontGeo(c), RecapThemes.INK);
            l.addView(hd, gap(8));
            LinearLayout bars = new LinearLayout(c);
            bars.setOrientation(LinearLayout.VERTICAL);
            int[] cols = {RecapThemes.LIME, RecapThemes.PINK, RecapThemes.SKY, RecapThemes.YELLOW, 0xFFFFFFFF};
            long topMs = Math.max(1L, list.get(0).ms);
            for (int i = 0; i < Math.min(5, list.size()); i++) {
                RecapStats.Rank it = list.get(i);
                LinearLayout row = RecapThemes.hardCard(c, cols[i % cols.length], RecapThemes.INK, 2, 5, 6);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(12), Ui.dp(9), Ui.dp(12) + Ui.dp(5), Ui.dp(9) + Ui.dp(5));
                TextView num = Ui.text(c, String.valueOf(i + 1), 18f, RecapThemes.fontChunky(c), RecapThemes.INK);
                num.setMinWidth(Ui.dp(24));
                row.addView(num);
                row.addView(RecapThemes.coverOrTile(c, it.art, it.name, Ui.dp(38), round ? 19f : 6f, round, i));
                LinearLayout col = new LinearLayout(c);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(Ui.dp(10), 0, 0, 0);
                TextView nm = Ui.text(c, it.name, 15.5f, RecapThemes.fontGeo(c), RecapThemes.INK);
                nm.setSingleLine(true); nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
                col.addView(nm);
                String sub = round || it.sub == null ? RecapUi.minutes(it.ms) + c.getString(R.string.rc_minutes_word) : it.sub;
                TextView st = Ui.text(c, sub, 11.5f, Ui.bold, 0xB3111111);
                st.setSingleLine(true); st.setEllipsize(android.text.TextUtils.TruncateAt.END);
                col.addView(st);
                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                float frac = Math.max(0.72f, Math.min(1f, 0.72f + 0.28f * (it.ms / (float) topMs)));
                LinearLayout wrapper = new LinearLayout(c);
                wrapper.setWeightSum(1f);
                wrapper.addView(row, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, frac));
                LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) wlp.topMargin = Ui.dp(8);
                wrapper.setTranslationX(-Ui.dpf(90));
                wrapper.setAlpha(0f);
                wrapper.animate().alpha(1f).translationX(0f).setStartDelay(180L + i * 110L).setDuration(420).setInterpolator(Ui.ONEUI_POPUP_ENTER).start();
                bars.addView(wrapper, wlp);
            }
            middle(l, bars, 0);
            l.getChildAt(l.getChildCount() - 1).setTag("own");
            return l;
        }

        if (theme == RecapThemes.SCRAPBOOK) {
            l.addView(RecapThemes.pillBadge(c, title, 0x2EFFFFFF, RecapThemes.GOLD_CREAM));
            l.addView(displayHead(c, subHead, 26f, RecapThemes.fontRound(c), RecapThemes.GOLD_CREAM), gap(8));
            LinearLayout cards = new LinearLayout(c);
            cards.setOrientation(LinearLayout.VERTICAL);
            cards.setClipChildren(false);
            for (int i = 0; i < Math.min(5, list.size()); i++) {
                RecapStats.Rank it = list.get(i);
                boolean first = i == 0;
                LinearLayout row = new LinearLayout(c);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(12), Ui.dp(first ? 12 : 9), Ui.dp(12), Ui.dp(first ? 12 : 9));
                row.setBackground(first ? Ui.round(0xFFFAF8F5, 18) : RecapViews.glass(18));
                row.setRotation(i % 2 == 0 ? -0.7f : 0.7f);
                row.addView(RecapThemes.coverOrTile(c, it.art, it.name, Ui.dp(first ? 50 : 42), round ? 25f : 10f, round, i));
                LinearLayout col = new LinearLayout(c);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(Ui.dp(12), 0, Ui.dp(8), 0);
                TextView nm = Ui.text(c, it.name, first ? 16.5f : 15f, first ? RecapThemes.fontRound(c) : Ui.bold, first ? 0xFF18181B : 0xFFFFFFFF);
                nm.setSingleLine(true); nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
                col.addView(nm);
                String sub = round || it.sub == null ? RecapUi.minutes(it.ms) + c.getString(R.string.rc_minutes_word) : it.sub;
                TextView st = Ui.text(c, sub, 12f, Ui.regular, first ? 0xFF52525B : RecapViews.SOFT);
                st.setSingleLine(true); st.setEllipsize(android.text.TextUtils.TruncateAt.END);
                col.addView(st);
                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(RecapThemes.pillBadge(c, "#" + (i + 1), first ? 0xFFF43F5E : 0x26FFFFFF, 0xFFFFFFFF));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rlp.topMargin = Ui.dp(8);
                row.setAlpha(0f);
                row.setTranslationY(Ui.dpf(26));
                row.animate().alpha(1f).translationY(0f).setStartDelay(180L + i * 100L).setDuration(460).setInterpolator(Ui.DECEL).start();
                cards.addView(row, rlp);
            }
            middle(l, cards, 0);
            l.getChildAt(l.getChildCount() - 1).setTag("own");
            return l;
        }

        if (theme == RecapThemes.VINYL) {
            android.graphics.Typeface mono = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
            l.addView(RecapThemes.monoLabel(c, "LINER NOTES  ·  SIDE A", 11.5f, RecapThemes.AMBER));
            TextView hd = displayHead(c, subHead, 26f, RecapThemes.fontSerif(c), RecapThemes.GOLD_CREAM);
            l.addView(hd, gap(4));
            LinearLayout jcard = new LinearLayout(c);
            jcard.setOrientation(LinearLayout.VERTICAL);
            android.graphics.drawable.GradientDrawable jb = new android.graphics.drawable.GradientDrawable();
            jb.setColor(0xFF221D18);
            jb.setCornerRadius(Ui.dpf(14));
            jb.setStroke(Ui.dp(1), 0x44F5B841);
            jcard.setBackground(jb);
            jcard.setPadding(Ui.dp(18), Ui.dp(16), Ui.dp(18), Ui.dp(16));
            LinearLayout hdr = new LinearLayout(c);
            hdr.addView(Ui.text(c, "TRACKLIST", 11f, mono, RecapThemes.AMBER), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            hdr.addView(Ui.text(c, "TIME", 11f, mono, RecapThemes.AMBER));
            jcard.addView(hdr);
            View sep = new View(c);
            sep.setBackgroundColor(0x33FFFFFF);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(1)));
            slp.topMargin = Ui.dp(8); slp.bottomMargin = Ui.dp(8);
            jcard.addView(sep, slp);
            for (int i = 0; i < Math.min(5, list.size()); i++) {
                RecapStats.Rank it = list.get(i);
                LinearLayout row = new LinearLayout(c);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, Ui.dp(9), 0, Ui.dp(9));
                row.setBackground(RecapViews.hairline());
                TextView idx = Ui.text(c, String.format(Locale.US, "%02d", i + 1), 13f, mono, i == 0 ? RecapThemes.AMBER : 0x99F5EFE6);
                idx.setMinWidth(Ui.dp(28));
                row.addView(idx);
                LinearLayout col = new LinearLayout(c);
                col.setOrientation(LinearLayout.VERTICAL);
                TextView nm = Ui.text(c, it.name, i == 0 ? 17f : 15f, i == 0 ? RecapThemes.fontSerif(c) : Ui.semibold, i == 0 ? RecapThemes.GOLD_CREAM : RecapThemes.VINYL_TEXT);
                nm.setSingleLine(true); nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
                col.addView(nm);
                if (!round && it.sub != null && !it.sub.isEmpty()) {
                    TextView st = Ui.text(c, it.sub, 12f, Ui.regular, 0x99F5EFE6);
                    st.setSingleLine(true); st.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    col.addView(st);
                }
                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView dur = Ui.text(c, RecapUi.minutes(it.ms) + "m", 12.5f, mono, 0xCCF5EFE6);
                dur.setPadding(Ui.dp(8), 0, 0, 0);
                row.addView(dur);
                jcard.addView(row);
            }
            middle(l, jcard, 0);
            return l;
        }

        // Neon: neon pill kicker + glowing lime headline + 5 animated proportional spectrum-fill rows!
        int accent = round ? RecapThemes.ICE_SKY : RecapThemes.NEON_LIME;
        l.addView(RecapThemes.neonPill(c, title, accent));
        TextView hd = displayHead(c, subHead, 28f, RecapThemes.fontHeavy(c), accent);
        RecapThemes.glow(hd, accent, 12f);
        l.addView(hd, gap(8));
        LinearLayout rl = new LinearLayout(c);
        rl.setOrientation(LinearLayout.VERTICAL);
        long topMs = Math.max(1L, list.get(0).ms);
        for (int i = 0; i < Math.min(5, list.size()); i++) {
            View row = RecapThemes.neonRankRow(c, i, list.get(i), topMs, round, accent);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rlp.topMargin = Ui.dp(9);
            row.setAlpha(0f);
            row.setTranslationX(Ui.dpf(36));
            row.animate().alpha(1f).translationX(0f).setStartDelay(160L + i * 90L).setDuration(400).setInterpolator(Ui.ONEUI_POPUP_ENTER).start();
            rl.addView(row, rlp);
        }
        middle(l, rl, 0);
        l.getChildAt(l.getChildCount() - 1).setTag("own");
        return l;
    }

    /** One row of a ranking: number, picture, name over a detail, and the share at the right end. */
    private static View rankRow(Context c, int i, RecapStats.Rank r, boolean round, String value) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
        TextView n = Ui.text(c, String.valueOf(i + 1), i == 0 ? 18f : 14f, i == 0 ? RecapThemes.fontChunky(c) : Ui.medium, i == 0 ? RecapThemes.NEON_LIME : RecapViews.SOFT);
        n.setMinWidth(Ui.dp(24));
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

    /** Number of regular listener types (0..7). Index 8 (Trendsetter Ahyeon) is the unlockable Hidden Card. */
    static final int TYPES = 8;
    /** Index of the Hidden Card (Trendsetter Ahyeon) in rc_personas / rc_persona_notes / RecapProps.typeRes. */
    static final int HIDDEN_TYPE = 8;
    /** Total persona entries including the Hidden Card (8 regular + 1 hidden). */
    static final int TOTAL_TYPES = 9;

    private static float clamp01(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }

    /**
     * How strongly the period's figures fit each regular listener type, 0..1 (index into rc_personas 0..7):
     * replayer, adventurer, one-and-only, night owl, miracle morning, omnivore, heavy listener, fast follower.
     * Trendsetter (index 8) is kept as an unlockable Hidden Card once all 8 regular IDs are collected.
     */
    static float[] typeScores(RecapStats.Report r) { return typeScores(r, true); }

    /** Like {@link #typeScores} but not capped at 1, so that strong fits still differ from each other (up to 3). */
    static float[] typeWeights(RecapStats.Report r) { return typeScores(r, false); }

    private static float[] typeScores(RecapStats.Report r, boolean cap) {
        java.util.function.Function<Float, Float> fitF = v -> cap ? clamp01(v) : Math.max(0f, Math.min(3f, v));
        java.util.function.Function<Float, Float> fitRaw = v -> Math.max(0f, Math.min(3f, v));
        float[] s = new float[TYPES];
        long total = 0;
        for (long v : r.hourMs) total += v;
        float rs = r.repeatShare();
        s[0] = Math.max(fitF.apply(rs / 0.35f), fitF.apply((r.mostRepeatedRun - 1) / 6f));
        s[1] = fitF.apply(r.discoveryShare / 0.5f);
        s[2] = fitF.apply((r.concentration - 0.3f) / 0.45f);
        if (r.exactEvents > 0 && total > 0) {
            long night = 0, morning = 0;
            for (int h : new int[]{22, 23, 0, 1, 2, 3}) night += r.hourMs[h];
            for (int h = 5; h <= 9; h++) morning += r.hourMs[h];
            s[3] = fitF.apply(night / (float) total / 0.35f);
            s[4] = fitF.apply(morning / (float) total / 0.3f);
        }
        s[5] = fitF.apply((r.diversity - 0.5f) / 0.4f);
        long end = Math.min(r.period.end, System.currentTimeMillis());
        float days = r.period.kind == RecapStats.ALL ? 0 : Math.max(1f, (end - r.period.start) / 86_400_000f);
        s[6] = days == 0 ? 0.4f : fitF.apply(r.totalMs / days / 3_600_000f / 2.5f);
        // 8th (index 7): fast follower (Reptilian Zuckerberg) — revisits newly discovered tracks on another day within 7 days
        float raw0 = Math.max(fitRaw.apply(rs / 0.35f), fitRaw.apply((r.mostRepeatedRun - 1) / 6f));
        float raw1 = fitRaw.apply(r.discoveryShare / 0.5f);
        float m01 = Math.max(raw0, raw1);
        float a = r.discoveryShare;
        if (r.fastFollowEligible >= 8 && a >= 0.10f && a < 0.45f && m01 < 1.25f) {
            float rate = r.fastFollowRevisited / (float) r.fastFollowEligible;
            float raw7 = 2.0f * clamp01((rate - 0.25f) / 0.45f) * clamp01((a - 0.10f) / 0.10f);
            s[7] = fitF.apply(raw7);
        }
        return s;
    }

    /** The three types that fit best, best first. */
    static int[] topTypes(RecapStats.Report r) {
        float[] s = typeWeights(r);   // uncapped, so the order matches the shares shown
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
     * What the period was spent on: the top artist of each month, or for a single month its three most played songs.
     */
    private View hookedPage(Context c, RecapStats.Report r) {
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
        String headTxt = c.getString(months ? R.string.rc_hooked_months : R.string.rc_hooked_songs);
        if (theme == RecapThemes.WRAPPED) {
            // Brutalist Swiss-grid dark-ink stacked timeline cards (completely different from shared timeline!)
            l.addView(RecapThemes.stickerBadge(c, c.getString(R.string.rc_hooked_kicker), RecapThemes.INK, RecapThemes.LIME, -1.5f));
            l.addView(displayHead(c, headTxt, 28f, RecapThemes.fontGeo(c), RecapThemes.INK), gap(8));
            LinearLayout cards = new LinearLayout(c);
            cards.setOrientation(LinearLayout.VERTICAL);
            int[] cols = {RecapThemes.YELLOW, RecapThemes.LIME, 0xFFFFFFFF, RecapThemes.SKY, RecapThemes.PINK};
            for (int i = 0; i < rows.size(); i++) {
                String[] it = rows.get(i);
                LinearLayout row = RecapThemes.hardCard(c, cols[i % cols.length], RecapThemes.INK, 2, 5, 8);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(12) + Ui.dp(5), Ui.dp(10) + Ui.dp(5));
                TextView badge = Ui.text(c, it[0], 13f, RecapThemes.fontGeo(c), RecapThemes.LIME);
                badge.setBackgroundColor(RecapThemes.INK);
                badge.setPadding(Ui.dp(8), Ui.dp(4), Ui.dp(8), Ui.dp(4));
                row.addView(badge);
                View artBox = RecapThemes.coverOrTile(c, it[2], it[1], Ui.dp(38), months ? 19f : 6f, months, i);
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(38), Ui.dp(38));
                alp.leftMargin = Ui.dp(10);
                row.addView(artBox, alp);
                TextView nm = Ui.text(c, it[1], 16f, RecapThemes.fontHeavy(c), RecapThemes.INK);
                nm.setSingleLine(true); nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
                nm.setPadding(Ui.dp(10), 0, 0, 0);
                row.addView(nm, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rlp.topMargin = Ui.dp(9);
                cards.addView(row, rlp);
            }
            middle(l, cards, 0);
            return l;
        }
        if (theme == RecapThemes.NEON) {
            l.addView(RecapThemes.neonPill(c, c.getString(R.string.rc_hooked_kicker), RecapThemes.EMERALD));
            TextView hd = displayHead(c, headTxt, 28f, RecapThemes.fontHeavy(c), RecapThemes.EMERALD);
            RecapThemes.glow(hd, RecapThemes.EMERALD, 12f);
            l.addView(hd, gap(8));
            LinearLayout cards = new LinearLayout(c);
            cards.setOrientation(LinearLayout.VERTICAL);
            int[] accents = {RecapThemes.EMERALD, RecapThemes.ICE_SKY, RecapThemes.NEON_LIME, RecapThemes.HOT_ROSE, RecapThemes.PERIWINKLE};
            for (int i = 0; i < rows.size(); i++) {
                String[] it = rows.get(i);
                int ac = accents[i % accents.length];
                LinearLayout row = RecapThemes.neonHudCard(c, ac, 16);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(14), Ui.dp(10));
                TextView badge = RecapThemes.neonPill(c, it[0], ac);
                row.addView(badge);
                View artBox = RecapThemes.coverOrTile(c, it[2], it[1], Ui.dp(42), months ? 21f : 10f, months, i);
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(42), Ui.dp(42));
                alp.leftMargin = Ui.dp(10);
                row.addView(artBox, alp);
                TextView nm = Ui.text(c, it[1], 16f, RecapThemes.fontHeavy(c), 0xFFFFFFFF);
                nm.setSingleLine(true); nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
                nm.setPadding(Ui.dp(12), 0, 0, 0);
                row.addView(nm, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) rlp.topMargin = Ui.dp(10);
                cards.addView(row, rlp);
            }
            middle(l, cards, 0);
            return l;
        }
        if (theme == RecapThemes.SCRAPBOOK) {
            l.addView(RecapThemes.pillBadge(c, c.getString(R.string.rc_hooked_kicker), 0x33FFAD87, RecapThemes.PEACH));
            l.addView(displayHead(c, headTxt, 28f, RecapThemes.fontRound(c), RecapThemes.PEACH), gap(6));
        } else {
            l.addView(RecapThemes.monoLabel(c, "SESSION TIMELINE", 11.5f, RecapThemes.AMBER));
            l.addView(displayHead(c, headTxt, 28f, RecapThemes.fontSerif(c), RecapThemes.GOLD_CREAM), gap(6));
        }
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

    /** Every artist of the period as a bubble of their picture, the bigger the more listened. */
    private View bubblePage(Context c, RecapStats.Report r) {
        LinearLayout l = column(c, Gravity.TOP);
        l.setPadding(l.getPaddingLeft(), Ui.dp(24), l.getPaddingRight(), l.getPaddingBottom());
        l.setClipChildren(false);
        String title = c.getString(R.string.rc_bubbles_title, Math.max(r.artists, r.topArtists.size()));
        if (theme == RecapThemes.WRAPPED) {
            l.addView(RecapThemes.stickerBadge(c, c.getString(R.string.recap_top_artists), RecapThemes.INK, RecapThemes.LIME, -1.5f));
            l.addView(displayHead(c, title, 28f, RecapThemes.fontGeo(c), RecapThemes.INK), gap(8));
        } else if (theme == RecapThemes.SCRAPBOOK) {
            l.addView(RecapThemes.pillBadge(c, c.getString(R.string.recap_top_artists), 0x2EFFFFFF, RecapThemes.PEACH));
            l.addView(displayHead(c, title, 28f, RecapThemes.fontRound(c), RecapThemes.GOLD_CREAM), gap(6));
        } else if (theme == RecapThemes.VINYL) {
            l.addView(RecapThemes.monoLabel(c, "ARTIST ROSTER", 11.5f, RecapThemes.AMBER));
            l.addView(displayHead(c, title, 28f, RecapThemes.fontSerif(c), RecapThemes.GOLD_CREAM), gap(4));
        } else {
            l.addView(RecapThemes.neonPill(c, c.getString(R.string.recap_top_artists), RecapThemes.PERIWINKLE));
            TextView hd = displayHead(c, title, 28f, RecapThemes.fontHeavy(c), RecapThemes.PERIWINKLE);
            RecapThemes.glow(hd, RecapThemes.PERIWINKLE, 12f);
            l.addView(hd, gap(8));
        }
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bl.topMargin = Ui.dp(6);
        bl.bottomMargin = Ui.dp(24);
        if (theme == RecapThemes.NEON || theme == RecapThemes.VINYL) {
            bl.leftMargin = bl.rightMargin = -Ui.dp(12);
            boolean isVinyl = theme == RecapThemes.VINYL;
            l.addView(new RecapWorld.ArtistConstellation(c, r.topArtists, r.totalMs,
                    isVinyl ? RecapThemes.AMBER : RecapThemes.NEON_LIME, isVinyl), bl);
        } else {
            bl.leftMargin = bl.rightMargin = -Ui.dp(40);   // the bubbles may float past the sides
            l.addView(new RecapFx.Bubbles(c, r.topArtists, 16), bl);
        }
        return l;
    }

    /**
     * This period against the one before: genuinely distinct visual layouts across all 4 themes.
     */
    private void addCompare(RecapStats.Report r) {
        final int th = theme;
        if (th == RecapThemes.WRAPPED) nextBg = RecapThemes.wrappedBg(2, null);
        else if (th == RecapThemes.SCRAPBOOK) nextBg = RecapThemes.scrapbookBg(2);
        else if (th == RecapThemes.VINYL) nextBg = RecapThemes.vinylBg(0);
        else nextBg = RecapThemes.sonarBg(0);
        add(null, c -> {
            String[] prevNames = c.getResources().getStringArray(R.array.rc_prev_name);
            String prevName = prevNames[r.period.kind];
            String cur = RecapUi.period(c, r.period), prev = RecapUi.period(c, r.prev);
            int pct = Math.round(r.deltaMs() * 100);
            String pctText = (pct >= 0 ? "+" : "\u2212") + Math.abs(pct) + "%";
            String deltaNote = c.getString(pct >= 0 ? R.string.rc_compare_more : R.string.rc_compare_less, prevName, Math.abs(pct));
            LinearLayout l = stage(c);
            if (th == RecapThemes.WRAPPED) {
                LinearLayout g = lefted(c);
                g.addView(RecapThemes.stickerBadge(c, c.getString(R.string.rc_compare_kicker, prevName), RecapThemes.YELLOW, RecapThemes.INK, -2f));
                TextView big = displayHead(c, pctText, 82f, RecapThemes.fontGeo(c), RecapThemes.LIME);
                big.setShadowLayer(0, Ui.dpf(4), Ui.dpf(4), RecapThemes.INK);
                g.addView(big, at(8, false));
                LinearLayout card = RecapThemes.hardCard(c, 0xFF121218, RecapThemes.LIME, 2, 6, 10);
                LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(116));
                card.addView(new RecapViews.Pair(c, prev, r.prevTotalMs, cur, r.totalMs), pl);
                g.addView(card, wide(20));
                hero(l, g);
                return l;
            } else if (th == RecapThemes.SCRAPBOOK) {
                // Side-by-side pastel cards + floating delta pill (no repeated RecapViews.Pair!)
                LinearLayout g = centred(c);
                g.addView(RecapThemes.pillBadge(c, c.getString(R.string.rc_compare_kicker, prevName), 0x336EE7B7, RecapThemes.EMERALD), at(0, true));
                TextView big = cText(displayHead(c, pctText, 78f, RecapThemes.fontRound(c), RecapThemes.EMERALD));
                RecapThemes.glow(big, RecapThemes.EMERALD, 14f);
                g.addView(big, at(10, true));
                LinearLayout pair = new LinearLayout(c);
                LinearLayout leftC = RecapThemes.bentoCard(c, 0xFF312E81, 0xFF4338CA, 20);
                leftC.setRotation(-1.5f);
                leftC.addView(Ui.text(c, prev, 12f, Ui.bold, 0xCCFFFFFF));
                leftC.addView(Ui.text(c, RecapUi.minutes(r.prevTotalMs) + c.getString(R.string.rc_minutes_word), 24f, RecapThemes.fontChunky(c), 0xFFFFFFFF), at(6, false));
                pair.addView(leftC, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                LinearLayout rightC = RecapThemes.bentoCard(c, 0xFF059669, 0xFF10B981, 20);
                rightC.setRotation(1.5f);
                rightC.addView(Ui.text(c, cur, 12f, Ui.bold, 0xFF022C22));
                rightC.addView(Ui.text(c, RecapUi.minutes(r.totalMs) + c.getString(R.string.rc_minutes_word), 24f, RecapThemes.fontChunky(c), 0xFF022C22), at(6, false));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                rlp.leftMargin = Ui.dp(12);
                pair.addView(rightC, rlp);
                g.addView(pair, wide(24));
                g.addView(cText(body(c, deltaNote)), at(14, true));
                hero(l, g);
                return l;
            } else if (th == RecapThemes.VINYL) {
                LinearLayout g = lefted(c);
                g.addView(RecapThemes.monoLabel(c, "A / B LEVEL DELTA", 11.5f, RecapThemes.AMBER));
                TextView big = displayHead(c, pctText, 82f, RecapThemes.fontSerif(c), RecapThemes.AMBER);
                g.addView(big, at(4, false));
                g.addView(RecapThemes.monoLabel(c, deltaNote, 12f, 0xCCF5EFE6), at(6, false));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(74));
                tlp.topMargin = Ui.dp(32);
                g.addView(new RecapThemes.TugBar(c, prev, r.prevTotalMs, cur, r.totalMs, 0x55F5EFE6, RecapThemes.AMBER, RecapThemes.VINYL_TEXT), tlp);
                hero(l, g);
                return l;
            } else {
                // Neon Compare: Sonar Wave + neon pill + giant chunky glowing periwinkle percentage + TugBar inside HUD card
                LinearLayout g = centred(c);
                g.addView(RecapThemes.neonPill(c, c.getString(R.string.rc_compare_kicker, prevName), RecapThemes.PERIWINKLE), at(0, true));
                TextView big = cText(displayHead(c, pctText, 86f, RecapThemes.fontChunky(c), RecapThemes.PERIWINKLE));
                RecapThemes.glow(big, RecapThemes.PERIWINKLE, 22f);
                g.addView(big, at(8, true));
                TextView sub = cText(Ui.text(c, deltaNote, 17f, Ui.bold, 0xFFF4F6FA));
                sub.setSingleLine(false);
                g.addView(sub, at(8, true));
                LinearLayout hud = RecapThemes.neonHudCard(c, RecapThemes.PERIWINKLE, 20);
                hud.setPadding(Ui.dp(16), Ui.dp(16), Ui.dp(16), Ui.dp(14));
                hud.addView(new RecapThemes.TugBar(c, prev, r.prevTotalMs, cur, r.totalMs, 0x44FFFFFF, RecapThemes.PERIWINKLE, 0xFFFFFFFF),
                        new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(74)));
                g.addView(hud, wide(24));
                hero(l, g);
                return l;
            }
        });
    }

    private static LinearLayout.LayoutParams wide(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(topDp);
        return lp;
    }

    // ------------------------------------------------------------------ props and the quiz

    /**
     * "Guess your top artist": three names (the top three, shuffled). The story waits for a pick, then shows whether
     * it was right and moves on to the answer page.
     */
    private void addQuiz(List<RecapStats.Rank> top) {
        List<RecapStats.Rank> choices = new ArrayList<>(top.subList(0, 3));
        java.util.Collections.shuffle(choices);
        final RecapStats.Rank answer = top.get(0);
        final int th = theme;
        if (th == RecapThemes.WRAPPED) nextBg = RecapThemes.wrappedBg(3, null);
        else if (th == RecapThemes.SCRAPBOOK) nextBg = RecapThemes.scrapbookBg(2);
        else if (th == RecapThemes.VINYL) nextBg = RecapThemes.vinylBg(1);
        else nextBg = RecapThemes.kineticBg(1, "QUIZ");
        add(null, c -> {
            LinearLayout l = stage(c);
            boolean darkInk = th == RecapThemes.WRAPPED;
            if (th == RecapThemes.WRAPPED) l.addView(RecapThemes.stickerBadge(c, "QUIZ", RecapThemes.PINK, 0xFFFFFFFF, -2f));
            else if (th == RecapThemes.SCRAPBOOK) l.addView(RecapThemes.pillBadge(c, c.getString(R.string.rc_quiz_kicker), RecapThemes.AMBER, RecapThemes.INK));
            else if (th == RecapThemes.VINYL) l.addView(RecapThemes.monoLabel(c, "TRACK SELECT  ·  QUIZ", 11.5f, RecapThemes.AMBER));
            else l.addView(RecapThemes.neonPill(c, "QUIZ  ·  " + c.getString(R.string.rc_quiz_kicker), RecapThemes.NEON_LIME));

            int qCol = darkInk ? RecapThemes.INK : (th == RecapThemes.VINYL ? RecapThemes.GOLD_CREAM : (th == RecapThemes.SCRAPBOOK ? RecapThemes.PEACH : RecapThemes.NEON_LIME));
            TextView q = displayHead(c, c.getString(R.string.rc_quiz_artist), 30f, RecapThemes.titleFont(c, th), qCol);
            if (th == RecapThemes.NEON) RecapThemes.glow(q, RecapThemes.NEON_LIME, 12f);
            l.addView(q, gap(8));

            TextView verdict = t(c, " ", 15.5f, darkInk ? Ui.bold : Ui.regular, darkInk ? RecapThemes.INK : RecapViews.SOFT);
            LinearLayout opts = new LinearLayout(c);
            opts.setOrientation(LinearLayout.VERTICAL);
            opts.setAlpha(0f);
            List<LinearLayout> rowsV = new ArrayList<>();
            List<TextView> marks = new ArrayList<>();
            android.graphics.Typeface monoB = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);

            String[] letters = {"A", "B", "C"};
            int[] neonAccents = {RecapThemes.ICE_SKY, RecapThemes.HOT_ROSE, RecapThemes.NEON_LIME};
            for (int ci = 0; ci < choices.size(); ci++) {
                RecapStats.Rank ch = choices.get(ci);
                LinearLayout row;
                if (th == RecapThemes.WRAPPED) {
                    row = RecapThemes.hardCard(c, 0xFFFFFFFF, RecapThemes.INK, 2, 5, 8);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setPadding(Ui.dp(14), Ui.dp(13), Ui.dp(14) + Ui.dp(5), Ui.dp(13) + Ui.dp(5));
                } else if (th == RecapThemes.NEON) {
                    row = RecapThemes.neonHudCard(c, neonAccents[ci % neonAccents.length], 18);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setMinimumHeight(Ui.dp(62));
                    row.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(16), Ui.dp(12));
                } else {
                    row = new LinearLayout(c);
                    row.setMinimumHeight(Ui.dp(58));
                    if (th == RecapThemes.SCRAPBOOK) {
                        row.setBackground(RecapViews.glass(18));
                        row.setPadding(Ui.dp(18), Ui.dp(14), Ui.dp(18), Ui.dp(14));
                    } else {
                        row.setBackground(RecapViews.hairline());
                    }
                }
                row.setGravity(Gravity.CENTER_VERTICAL);
                if (th == RecapThemes.WRAPPED) {
                    TextView badge = Ui.text(c, letters[ci], 13f, RecapThemes.fontGeo(c), RecapThemes.LIME);
                    badge.setBackgroundColor(RecapThemes.INK);
                    badge.setPadding(Ui.dp(8), Ui.dp(3), Ui.dp(8), Ui.dp(3));
                    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    blp.rightMargin = Ui.dp(10);
                    row.addView(badge, blp);
                } else if (th == RecapThemes.NEON) {
                    int ac = neonAccents[ci % neonAccents.length];
                    TextView code = RecapThemes.neonPill(c, "0" + (ci + 1), ac);
                    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    blp.rightMargin = Ui.dp(12);
                    row.addView(code, blp);
                } else if (th == RecapThemes.VINYL) {
                    TextView code = Ui.text(c, "A" + (ci + 1), 13f, monoB, RecapThemes.AMBER);
                    code.setMinWidth(Ui.dp(32));
                    row.addView(code);
                }
                android.graphics.Typeface optTf = th == RecapThemes.WRAPPED ? RecapThemes.fontGeo(c)
                        : (th == RecapThemes.SCRAPBOOK ? RecapThemes.fontRound(c)
                        : (th == RecapThemes.VINYL ? RecapThemes.fontSerif(c) : RecapThemes.fontHeavy(c)));
                TextView name = t(c, ch.name, 18.5f, optTf, darkInk ? RecapThemes.INK : RecapViews.TEXT);
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView mark = t(c, "", 18f, Ui.bold, darkInk ? RecapThemes.INK : (th == RecapThemes.VINYL ? RecapThemes.AMBER : RecapThemes.NEON_LIME));
                row.addView(mark);
                rowsV.add(row);
                marks.add(mark);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (ci > 0 && (th == RecapThemes.WRAPPED || th == RecapThemes.SCRAPBOOK || th == RecapThemes.NEON)) rlp.topMargin = Ui.dp(10);
                opts.addView(row, rlp);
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
                        if (isAnswer) {
                            marks.get(k).setText("✓");
                            if (th == RecapThemes.SCRAPBOOK) rv.setBackground(Ui.round(0x4422C55E, 18));
                            else if (th == RecapThemes.NEON) {
                                android.graphics.drawable.GradientDrawable okBg = new android.graphics.drawable.GradientDrawable();
                                okBg.setColor(0x4422C55E);
                                okBg.setCornerRadius(Ui.dpf(18));
                                okBg.setStroke(Ui.dp(2), RecapThemes.NEON_LIME);
                                rv.setBackground(okBg);
                            }
                        } else if (rv == v) {
                            marks.get(k).setText("✕");
                            rv.animate().alpha(0.6f).setDuration(200).start();
                        } else {
                            rv.animate().alpha(0.35f).setDuration(200).start();
                        }
                    }
                    verdict.setText(right ? c.getString(R.string.rc_quiz_right) : c.getString(R.string.rc_quiz_wrong, answer.name));
                    verdict.setAlpha(0f);
                    verdict.animate().alpha(1f).setDuration(260).start();
                });
            }

            if (th == RecapThemes.WRAPPED || th == RecapThemes.SCRAPBOOK || th == RecapThemes.NEON) {
                LinearLayout box = new LinearLayout(c);
                box.setOrientation(LinearLayout.VERTICAL);
                box.addView(opts, Widgets.MW);
                box.addView(verdict, gap(14));
                middle(l, box, 0);
            } else {
                LinearLayout card = new LinearLayout(c);
                card.setOrientation(LinearLayout.VERTICAL);
                android.graphics.drawable.GradientDrawable vb = new android.graphics.drawable.GradientDrawable();
                vb.setColor(0xFF221D18);
                vb.setCornerRadius(Ui.dpf(16));
                vb.setStroke(Ui.dp(1), 0x44F5B841);
                card.setBackground(vb);
                card.setPadding(Ui.dp(20), Ui.dp(6), Ui.dp(20), Ui.dp(16));
                card.addView(opts, Widgets.MW);
                card.addView(verdict, gap(12));
                middle(l, card, 0);
            }
            opts.postDelayed(() -> opts.animate().alpha(1f).setDuration(280).start(), 700);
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
        TextView per = Ui.text(c, RecapUi.period(c, r.period), 32f, RecapThemes.fontHeavy(c), RecapThemes.ICE_SKY);
        per.setLetterSpacing(-0.025f);
        card.addView(per);
        LinearLayout nums = new LinearLayout(c);
        nums.setPadding(0, Ui.dp(18), 0, Ui.dp(16));
        nums.setBackground(RecapViews.hairline());
        nums.addView(bigNum(c, RecapUi.minutes(r.totalMs), c.getString(R.string.rc_minutes_word), RecapThemes.NEON_LIME), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nums.addView(bigNum(c, String.format(Locale.getDefault(), "%,d", r.plays), c.getString(R.string.rc_plays), RecapThemes.PERIWINKLE), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nums.addView(bigNum(c, String.valueOf(r.artists), c.getString(R.string.rc_artists), RecapThemes.PEACH), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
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

    private static View bigNum(Context c, String v, String label, int col) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        TextView n = Ui.text(c, v, 24f, RecapThemes.fontChunky(c), col);
        n.setLetterSpacing(-0.02f);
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
        shareSummary(m, RecapThemes.REPLAY, r, bg);
    }

    static void shareSummary(MainActivity m, int theme, RecapStats.Report r, Bitmap bg) {
        if (r == null || r.empty()) return;
        View card = RecapThemes.summaryCard(m, theme, r, bg);
        int w = Ui.dp(360);
        card.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
        int pad = Ui.dp(18);
        Bitmap b = Bitmap.createBitmap(card.getMeasuredWidth() + pad * 2, card.getMeasuredHeight() + pad * 2, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        cv.drawColor(theme == RecapThemes.VINYL ? RecapThemes.VINYL_BG : 0xFF0B0B10);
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
        private float[] f;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean darkInk;

        void count(int n) { f = new float[n]; invalidate(); }
        private int ink;

        /** One colour of a card's own for the bars. */
        void setInk(int c) { ink = c; invalidate(); }

        Progress(Context c, int n) { super(c); f = new float[n]; }

        void setDarkInk(boolean dark) { if (darkInk != dark || ink != 0) { darkInk = dark; ink = 0; invalidate(); } }

        void set(int i, float v) { if (i >= 0 && i < f.length && f[i] != v) { f[i] = v; invalidate(); } }

        @Override protected void onDraw(Canvas cv) {
            int n = f.length;
            if (n == 0) return;
            float pad = Ui.dpf(12), gap = Ui.dpf(4), h = getHeight();
            float w = (getWidth() - 2 * pad - gap * (n - 1)) / n;
            for (int i = 0; i < n; i++) {
                float x = pad + i * (w + gap);
                p.setColor(ink != 0 ? (ink & 0xFFFFFF) | 0x47000000 : darkInk ? 0x38111111 : 0x4DFFFFFF);
                cv.drawRoundRect(x, 0, x + w, h, h / 2, h / 2, p);
                p.setColor(ink != 0 ? ink : darkInk ? RecapThemes.INK : 0xFFFFFFFF);
                cv.drawRoundRect(x, 0, x + w * f[i], h, h / 2, h / 2, p);
            }
        }
    }
}
