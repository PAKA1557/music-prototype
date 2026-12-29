package com.oneuibook.prism;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The illustrated cards of the season and year stories. A card is laid out on 360 x 640 units; on taller screens the
 * sky (or paper) gets longer and the picture and the words move apart, nothing is stretched. What does not move is
 * drawn once into bitmaps off the main thread, the words and the moving parts are drawn sharp in every frame. Which
 * cards there are, and what they say, is decided in {@link RecapCards}; no figure is worked out here.
 */
final class RecapScenes {
    private RecapScenes() {}

    /** Prepares the still parts of the cards, one after the other. */
    static final ExecutorService WORK = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "recap-scenes"); t.setDaemon(true); return t; });

    abstract static class Scene {
        final Context c;
        final Typeface geo, heavy, round, thin, plain;
        long ms = RecapRules.normalMs;
        /** Everything the card says, for screen readers. */
        String spoken = "";
        /** Colour of the mark and the progress bar at the top, and of the close button. */
        int ink = 0xFFFFFFFF, closeInk = 0xFFFFFFFF;
        /** Draws the mark itself, lower down. */
        boolean ownMark;
        float grain = 0.05f;
        /** Stands in for the picture should there be no memory for it. */
        int paper = 0xFF16264C;

        /** Height in units, how much taller than 640 that is, and the free room at both ends. */
        float H = 640, extra, safeTop = 60, safeBottom = 16;
        /** How far the words at the top and at the foot move down. */
        float up, low;
        private Bitmap[] still;
        private int readyFor = -1;
        volatile boolean broken;

        Scene(Context c) {
            this.c = c;
            geo = RecapThemes.fontGeo(c); heavy = RecapThemes.fontHeavy(c); round = RecapThemes.fontRound(c);
            plain = Ui.regular; thin = Typeface.create(Ui.regular, 300, false);
        }

        String s(int id, Object... a) { return a.length == 0 ? c.getString(id) : c.getString(id, a); }

        int layers() { return 1; }

        /** Where a still part sits, in units (null: the whole card). */
        RectF area(int i) { return null; }

        abstract void paint(RecapInk k, int i);

        /** {@code t} seconds since the card opened, {@code u} the same as a share of its length. */
        abstract void frame(RecapInk k, double t, double u);

        void size(float h, float top, float bottom) {
            H = Math.max(560, h); extra = Math.max(0, H - 640); safeTop = top; safeBottom = bottom;
            up = Math.max(0, Math.min(safeTop - 60, 24 + extra * 0.5f));
            up = Math.max(up, extra * 0.3f);
            low = Math.max(0, Math.min(extra * 0.62f, H - safeBottom - 606));
        }

        boolean ready() { return readyFor == Math.round(H) || broken; }

        /** Draws the still parts; {@code px}: pixels per unit. Slow; not on the main thread unless in a test. */
        synchronized void prepare(float px) {
            if (ready()) return;
            float q = Math.min(px, 3f);
            int key = Math.round(H);
            try {
                Bitmap[] out = new Bitmap[layers()];
                for (int i = 0; i < out.length; i++) {
                    RectF a = area(i);
                    float w = a == null ? 360 : a.width(), h = a == null ? H : a.height();
                    Bitmap b = Bitmap.createBitmap(Math.max(1, Math.round(w * q)), Math.max(1, Math.round(h * q)), Bitmap.Config.ARGB_8888);
                    Canvas cv = new Canvas(b);
                    cv.save();
                    cv.scale(q, q);
                    if (a != null) cv.translate(-a.left, -a.top);
                    paint(new RecapInk(cv), i);
                    cv.restore();
                    if (grain > 0) RecapInk.grain(cv, b.getWidth(), b.getHeight(), grain, i > 0);
                    out[i] = b;
                }
                still = out;
                readyFor = key;
            } catch (Throwable e) {   // out of memory: the card goes on without its picture
                still = null;
                broken = true;
            }
        }

        void release() { still = null; readyFor = -1; }

        /** The still part {@code i}, where it belongs. */
        void layer(RecapInk k, int i) {
            Bitmap[] b = still;
            if (b == null && i == 0) k.cv.drawColor(paper);
            if (b == null || i >= b.length) return;
            RectF a = area(i);
            if (a == null) k.bitmap(b[i], 0, 0, 360, H); else k.bitmap(b[i], a.left, a.top, a.width(), a.height());
        }

        Bitmap base() { Bitmap[] b = still; return b == null ? null : b[0]; }

        void mark(RecapInk k, double y) {
            k.alpha = 0.73f;
            Bitmap b = logo(c);
            k.bitmap(b, 21, y, 24, 24);
            k.text("NowAndThen", 58, y + 17, 14.5, "#ffffff", thin, RecapInk.LEFT);
            k.alpha = 1f;
        }
    }

    private static Bitmap logo;

    private static Bitmap logo(Context c) {
        if (logo == null) logo = android.graphics.BitmapFactory.decodeResource(c.getResources(), R.drawable.ic_stat_logo);
        return logo;
    }

    /** Shows one card and moves with the story's clock. */
    static final class SceneView extends View {
        final Scene scene;
        private long at;
        private Bitmap blur;
        private final Paint pic = new Paint(Paint.FILTER_BITMAP_FLAG);
        private boolean asked;

        SceneView(Context c, Scene s) {
            super(c);
            scene = s;
            setContentDescription(s.spoken);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }

        /** The bars at both ends in pixels. */
        private float top, bottom;

        SceneView bars(float top, float bottom) { this.top = top; this.bottom = bottom; return this; }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            if (w <= 0 || h <= 0) return;
            size(scene, w, h, top, bottom);
            blur = null;
            if (!scene.ready()) ask(cardWidth(w, h) / 360f); else asked = false;
        }

        private void ask(float px) {
            asked = true;
            WORK.execute(() -> { scene.prepare(px); postInvalidate(); });
        }

        /** The picture is there (or never will be): the card's time can begin. */
        boolean ready() { return scene.ready(); }

        void at(long ms) { if (at != ms) { at = ms; invalidate(); } }

        /** Width of the card in the view: the whole view on a phone, a phone's proportions in the middle of a wide screen. */
        static float cardWidth(float w, float h) { return w > h * 0.64f ? h * 0.5625f : w; }

        static void size(Scene s, float w, float h, float topPx, float bottomPx) {
            float px = cardWidth(w, h) / 360f;
            s.size(h / px, topPx / px, bottomPx / px);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            float cw = cardWidth(w, h), px = cw / 360f;
            if (scene instanceof Covered) ((Covered) scene).changed = this::invalidate;
            if (!scene.ready()) {
                if (!asked) ask(px);
                return;
            }
            asked = false;
            cv.save();
            if (cw < w) {
                // a wide screen: the card in the middle, its own colours softly around it
                Bitmap b = scene.base();
                if (b != null) {
                    if (blur == null) blur = Bitmap.createScaledBitmap(b, 9, 16, true);
                    cv.drawBitmap(blur, null, new RectF(-w * 0.1f, -h * 0.1f, w * 1.1f, h * 1.1f), pic);
                    cv.drawColor(0x55000000);
                }
                cv.translate((w - cw) / 2, 0);
                cv.clipRect(0, 0, cw, h);
            }
            cv.scale(px, px);
            RecapInk k = new RecapInk(cv);
            k.grow = Math.max(1f, Math.min(1.2f, Ui.fontScale));
            scene.frame(k, at / 1000.0, RecapInk.cl(at / (double) scene.ms));
            cv.restore();
        }
    }

    // ------------------------------------------------------------------ time: a landscape for each season

    static final class Landscape extends Scene {
        private final int q;       // 0 winter, 1 spring, 2 summer, 3 fall
        private final String range, label, value, unit;
        private volatile Aurora aurora;
        private static final String[] INK = {RecapInk.IVORY, "#392642", RecapInk.IVORY, "#492127"}, SOFT = {RecapInk.ICE, "#5d3f5f", "#ffd9c4", "#6d3630"};
        private static final int[] BASE = {249, 248, 238, 243};

        Landscape(Context c, int season, String range, String label, String value) {
            super(c);
            q = season - 1;
            this.range = range; this.label = label; this.value = value; unit = s(R.string.rc_minutes_word);
            spoken = range + ". " + label + ". " + value + " " + unit;
            if (q == 1) { ink = closeInk = RecapInk.color("#392642"); paper = 0xFFF2D9C8; }
            if (q == 2) paper = 0xFF743981;
            if (q == 3) { ink = closeInk = RecapInk.color("#492127"); paper = 0xFFF0B981; }
            if (q == 0) closeInk = RecapInk.color(RecapInk.NAVY);
            grain = 0.07f;
        }

        @Override int layers() { return q == 0 || q == 3 ? 2 : q == 2 ? 3 : 1; }

        @Override void paint(RecapInk k, int i) {
            k.seed(199 + q);
            if (q == 0) { if (i == 0) { aurora = new Aurora(H, 0, extra); winterSky(k); } else winterLand(k); }
            else if (q == 1) spring(k);
            else if (q == 2) summer(k, i);
            else if (i == 0) fall(k); else fallFront(k);
        }

        private void winterSky(RecapInk k) {
            k.fade(0, 0, 360, H, "#071029", "#1b2a67", "#6973a9", "#88b7e2");
            for (int i = 0; i < 160; i++) {
                double x = 360 * k.rnd(), y = (330 + extra) * k.rnd(), r = .25 + k.rnd() * .86;
                if (x < 170 && y < safeTop) continue;
                k.dot(x, y, r, "#fffde9b9");
            }
            k.star(48, 244 + up, 6, RecapInk.IVORY);
            k.star(228, 84 + up, 4, RecapInk.IVORY);
        }

        private void winterLand(RecapInk k) {
            for (int i = 0; i < 480; i++) k.rnd();   // the row of numbers goes on where the stars left off
            double my = 6 + Math.max(0, safeTop - 72);
            k.glow(323, my, 253, "#fff5d485", "#ffeec100");
            k.save().move(323, my).scale(3.25).move(-247, -285);
            k.dot(247, 285, 24, "#fff6d9");
            k.path("M234 269 Q245 275 238 281 T228 295 Q221 280 234 269M254 274L267 279 260 286 253 282", "#decea644");
            k.restore();
            k.save().move(0, extra);
            k.path("M-10 419L49 372 80 381 133 315 226 398 249 370 267 381 339 344 390 405V600H-10", "#505e9d");
            k.path("M80 381L133 315 196 371 157 351 151 359 132 341 118 365 115 351Z M267 381L339 344 377 390 338 360 327 369 313 365Z", "#d4defb");
            k.path("M0 372Q88 394 153 431Q280 391 360 343V597H0", "#32437d");
            for (int i = 0; i < 65; i++) k.tree(i * 6, 424 + Math.sin(i / 22.0) * 35, .27 + k.rnd() * .59, "#253664");
            k.path("M0 443Q126 421 243 472L360 402V640H0Z", "#98abd8");
            k.save().move(131, 422);
            k.rect(0, 0, 72, 49, "#472e40"); k.rect(72, 0, 57, 49, "#282543");
            k.path("M0 1L36 -33 72 1Z", "#4a3142");
            k.rect(92, -46, 11, 24, "#452e4b");
            k.path("M-8 4L36 -39H97L137 4H72L36 -28L2 5Z", "#c7dafa");
            k.line("M-6 5L36 -33 73 5H136", "#303662", 5);
            k.rect(31, 18, 16, 31, "#2c1f37");
            for (int x : new int[]{8, 52, 83, 109}) {
                k.save().move(x, 13);
                k.rect(0, 0, 13, 17, "#ffba59"); k.rect(5, 0, 2, 17, "#833836"); k.rect(0, 7, 13, 2, "#833836");
                k.glow(6, 9, 29, "#ffda5c88", "#ff802900");
                k.restore();
            }
            k.dot(36, -6, 6, "#ffdf76");
            k.restore();
            k.path("M0 438C128 442 136 498 360 455V650H0Z", "#d9e8fb");
            k.path("M0 521Q70 513 153 554T360 548V640H0", "#859ed6");
            k.path("M163 471Q228 475 152 496T236 542Q341 572 141 640H310Q399 550 224 527Q115 513 176 497T171 471", "#b1c2e8");
            for (int i = 0; i < 14; i++) k.tree(i % 2 == 1 ? 318 + k.rnd() * 51 : k.rnd() * 72, 510 + k.rnd() * 84, 1.25 + k.rnd() * 1.7, "#13244f");
            k.path("M0 524 Q88 549 134 650H0M360 526Q275 572 260 650H360", "#334c88");
            k.restore();
        }

        private void spring(RecapInk k) {
            k.fade(0, 0, 360, H, "#ed99ae", "#fff2db", "#f6e6a8", "#5a956a");
            k.save().move(0, extra);
            k.path("M-10 298Q56 261 134 322Q186 345 224 300Q307 238 384 301V413H-10Z", "#adbfac");
            k.path("M-1 307Q88 342 151 344Q290 303 370 322V430H-1Z", "#70a28a");
            k.fade(0, 365, 360, 280, "#c4d891", "#7fb060", "#477657");
            k.fade(new Path(RecapInk.svg("M174 365C303 389 40 416 154 455C303 514 9 531 -76 650H206C236 556 388 505 218 441C108 403 350 391 174 365Z")), "#ffefbe", "#8ec4c4", "#49889a");
            for (int i = 0; i < 165; i++) k.rect(k.rnd() * 360, 380 + k.rnd() * 258, 3 + k.rnd() * 24, .5 + k.rnd(), i % 3 != 0 ? "#fff7da65" : "#62a49144");
            Grove.spring(k);
            k.path("M0 456Q65 449 124 476Q94 523 0 567ZM360 502Q260 546 197 640H360Z", "#5c9357");
            for (int i = 0; i < 440; i++) {
                double x = k.rnd() * 360, y = 472 + k.rnd() * 178;
                if (!(x < 102 - (y - 476) * 1.12 || x > 359 - (y - 512) * 1.16)) continue;
                k.save().move(x, y).rot(-15 + k.rnd() * 30);
                k.line("M0 4V-6", "#45704d", .9);
                k.dot(0, -6, k.rnd() * 2.7, i % 3 != 0 ? "#fff8bf" : "#ffcc48");
                k.restore();
            }
            k.restore();
            k.save().move(-28, -38 + Math.max(0, safeTop - 88)).scale(1.19);
            Grove.branch(k);
            k.restore();
        }

        private void summer(RecapInk k, int i) {
            if (i == 0) {
                k.fade(0, 0, 360, H, "#161c58", "#743981", "#ff7065", "#ffa36b");
                for (int j = 0; j < 60; j++) k.dot(k.rnd() * 360, k.rnd() * 230, k.rnd(), RecapInk.IVORY);
            } else if (i == 1) {
                k.save().move(0, extra);
                k.path("M0 348L53 359 87 377 131 390H0M360 361L311 366 234 391H360", "#642758");
                k.fade(0, 382, 360, 258, "#f99975", "#86549a", "#3f3b88", "#162051");
                for (int j = 0; j < 390; j++) k.rect(k.rnd() * 383 - 29, 382 + k.rnd() * 254, 4 + k.rnd() * 39, 1 + k.rnd(), j % 2 == 1 ? "#e298a463" : "#11144837");
                k.restore();
            } else {
                k.save().move(0, extra);
                for (int j = 0; j < 160; j++) {
                    double s = k.rnd();
                    k.alpha = (float) (.88 - .88 * s);
                    k.rect(169 + (k.rnd() - .5) * (96 + s * 115) * k.rnd(), 383 + s * 215, 3 + k.rnd() * 27, .65 + k.rnd() * 1.7, "#ffe280");
                }
                k.alpha = 1f;
                k.restore();
            }
        }

        private void fall(RecapInk k) {
            k.fade(0, 0, 360, H, "#ee9056", "#ffe7b3", "#f3aca0", "#893a27");
            k.save().move(0, extra);
            for (int i = 0; i < 13; i++) k.rect(k.rnd() * 400 - 60, 252 + k.rnd() * 76, 23 + k.rnd() * 75, 1 + k.rnd() * 2, "#fff6cf69");
            k.path("M-10 290Q54 267 96 298L172 329 269 289 306 292 365 247V461H-10Z", "#d98856");
            k.path("M0 313Q52 293 121 352Q235 389 362 306V442H0Z", "#b45639");
            k.path("M0 363L108 398 218 421 360 340V493H0Z", "#874042");
            Grove.fallBack(k);
            k.fade(0, 443, 360, 199, "#ffc583", "#d08a69", "#483444");
            k.path("M-10 437Q100 455 164 449L86 456 111 459 -8 470ZM360 423L210 447 296 452 264 457 360 462Z", "#6a3432");
            for (int i = 0; i < 5; i++) {
                k.save().move(74 * i, 391);
                k.path("M0 120V6H74V120H65V56C65 8 9 8 9 56V120Z", "#492334");
                k.path("M1 120V6H74V117H69V56C69 3 4 3 4 56V120Z", "#854634");
                k.path("M0 120H9L15 166L3 156 1 197 -9 137Z", "#54233084");
                k.line("M5 116V55C6 6 68 7 68 55V116", "#e69055", 1.8);
                k.restore();
            }
            k.rect(0, 391, 360, 13, "#522331");
            k.line("M0 392H360", "#f89342", 2);
            for (int i = 0; i < 54; i++) k.rect(i * 7, 386, 1, 6, "#2e2434");
            k.line("M0 386H360", "#262437", 1.4);
            for (int i = 0; i < 213; i++) k.rect(k.rnd() * 380 - 20, 474 + k.rnd() * 129, 3 + k.rnd() * 28, .5 + k.rnd(), i % 2 == 1 ? "#ffdf937d" : "#65263964");
            k.restore();
        }

        private void fallFront(RecapInk k) {
            k.save().move(0, extra);
            for (int i = 0; i < 42; i++) k.rect(134 + k.rnd() * 80, 449 + i * 2.8, 7 + k.rnd() * 22, 1, "#ffd487b2");
            k.path("M-8 539Q108 624 219 594Q301 568 369 530V644H-8Z", "#612932");
            Grove.fallFront(k);
            k.restore();
        }

        @Override void frame(RecapInk k, double t, double u) {
            layer(k, 0);
            if (q == 0) {
                Aurora a = aurora;
                if (a != null) a.draw(k, t, extra);
                layer(k, 1);
                snow(k, t, 43, H);
            } else if (q == 2) {
                k.save().move(0, extra + 50 * u - 8);
                k.fade(new Path(RecapInk.svg("M253 322C253 362 220 395 180 395C140 395 107 362 107 322C107 282 140 249 180 249C220 249 253 282 253 322Z")), "#fffed4", "#ffbf57");
                k.restore();
                layer(k, 1);
                k.alpha = (float) (.9 - .5 * u); layer(k, 2); k.alpha = 1f;
                k.save().move(0, extra);
                k.save().move(206 + 60 * u, 460 + 3 * Math.sin(1.33 * t)).rot(2.5 * Math.cos(t));
                k.path("M-28 0H32L20 10H-18Z", "#261550"); k.path("M-25 -4L4 -72V-4Z", "#fff6c8"); k.path("M8 -59L26 -6H8Z", "#fed18b"); k.line("M5 -77V0", "#542042", 1.7);
                k.restore();
                for (int i = 0; i < 4; i++) { k.save().move(-38 * u, 2.5 * Math.sin(.67 * t + i)); k.line("M-66 " + (516 + 33 * i) + "q34 -12 68 0t68 0 68 0 68 0 68 0 68 0 68 0", "#ffdcc492", 1.3); k.restore(); }
                k.save().move(132 - 70 * u, 324 - u * 40);
                for (int i = 0; i < 4; i++) { k.save().move(i * 29, Math.sin(i) * 12); k.line("M-9 -4Q-4 -4 0 1Q3 -4 9 -5", "#381349", 1.8); k.restore(); }
                k.restore();
                k.restore();
            } else if (q == 3) {
                k.save().move(-240 + 595 * u, 359 + extra);
                for (int i = 0; i < 3; i++) {
                    k.save().move(i * 84, 0);
                    k.rect(0, 0, 82, 33, "#193444", 5); k.rect(0, 20, 82, 4, "#ed9851");
                    for (int j = 0; j < 5; j++) k.rect(5 + j * 15, 5, 11, 12, "#ffeeb4", 2);
                    k.rect(4, -4, 72, 5, "#1a2435", 2);
                    k.restore();
                }
                k.restore();
                layer(k, 1);
            }
            if (q == 1 || q == 3) drift(k, u);
            words(k);
        }

        /** Petals or leaves in the wind, thinner where the words are. */
        private void drift(RecapInk k, double u) {
            for (int i = 0; i < (q == 1 ? 22 : 7); i++) {
                double z = (i * 27 % 41) / 41.0, x = (i * 139 + u * (60 + 140 * z)) % 486 - 63 + 8 * Math.sin(3 * u + i),
                        y = (i * 57 + u * (187 + 230 * z)) % (H + 170) - 80;
                double text = RecapInk.ease((y - 66 - up) / 29) * RecapInk.ease((293 + up - y) / 30) * RecapInk.ease((x - 18) / 40) * RecapInk.ease((340 - x) / 40);
                k.alpha = (float) (.94 * (1 - .92 * text));
                k.save().move(x, y).rot(i * 67 + u * 152).scale(.4 + .74 * z);
                if (q == 1) k.path("M0 0Q-12 -9 0 -14Q10 -6 0 0", "#ff8d9e");
                else { k.scale(.31); Grove.maple(k, i % 2 == 1 ? "#f54e13" : "#ffae27"); }
                k.restore();
            }
            k.alpha = 1f;
        }

        private void words(RecapInk k) {
            double y = BASE[q] + up;
            k.text(range, 180, y - 106, 14, SOFT[q], geo, RecapInk.CENTRE);
            k.text(label, 180, y - 72, k.fit(label, 16, 12, geo, 320), INK[q], geo, RecapInk.CENTRE, .6);
            number(k, value, unit, y, 64, -2.1, round, INK[q], 19, geo);
        }
    }

    /** A figure and its unit, centred together. */
    static void number(RecapInk k, String v, String unit, double y, double size, double spacing, Typeface tf, String col, double unitSize, Typeface unitTf) {
        double room = 312 - k.width(unit, unitSize, unitTf, 0) - 12, n = k.width(v, size, tf, spacing);
        if (n > room) { size *= room / n; n = room; }
        double all = n + 12 + k.width(unit, unitSize, unitTf, 0), x = 180 - all / 2;
        k.text(v, x, y, size, col, tf, RecapInk.LEFT, spacing);
        k.text(unit, x + n + 12, y - 3, unitSize, col, unitTf, RecapInk.LEFT);
    }

    static void snow(RecapInk k, double t, int n, float h) {
        k.seed(77);
        for (int i = 0; i < n; i++) {
            double off = k.rnd() * 20, len = 10 + k.rnd() * 8, x = k.rnd() * 360, r = .5 + k.rnd() * 1.55, f = ((t + off) / len) % 1;
            k.dot(x - 14 + 39 * f + 4 * Math.sin(2 * Math.PI * f + i), -8 + (h + 22) * f, r, "#fffaf3bf");
        }
    }

    /** Trees and blossom painted leaf by leaf. */
    static final class Grove {
        static final String[] BLOSSOM = {"#c35368", "#ea8294", "#f99faa", "#ffbdc0", "#ffe2d6"}, BRONZE = {"#713032", "#9e3527", "#c6451d", "#f67528", "#ffb333"},
                GOLD = {"#9c4430", "#bc5817", "#e78520", "#feb428", "#ffde64"};

        private static void brush(RecapInk k, Path p, double x, double y, double a, double w, double l, String c) {
            double u = Math.cos(a) * l, v = Math.sin(a) * l, m = Math.sin(a) * w, n = Math.cos(a) * w;
            p.rewind();
            p.moveTo((float) x, (float) y);
            p.quadTo((float) (x + u * .55 + m), (float) (y + v * .55 - n), (float) (x + u), (float) (y + v));
            p.quadTo((float) (x + u * .48 - m), (float) (y + v * .48 + n), (float) x, (float) y);
            k.path(p, c);
        }

        private static void limb(RecapInk k, double x, double y, double u, double v, double w, String c) {
            Path p = new Path();
            p.moveTo((float) x, (float) y);
            p.quadTo((float) (x + (u - x) * .7), (float) (y + (v - y) * .35), (float) u, (float) v);
            k.line(p, c, w);
        }

        private static void bough(RecapInk k, boolean spring, Path leaf, double x, double y, double l, double dir, double thick, int d, String[] cs) {
            double a = dir + .34 * (k.rnd() - .5);
            if (spring) a = Math.min(-.04, Math.max(-3.10, a));
            double u = x + l * Math.cos(a), v = y + l * Math.sin(a);
            limb(k, x, y, u, v, thick, spring ? "#66334d" : "#421f28");
            if (d >= 3) limb(k, x + thick * .27, y, u + thick * .23, v, thick * .22, "#f6b76963");
            if (d > 0) {
                bough(k, spring, leaf, u, v, l * (.66 + k.rnd() * .23), a - .19 - .41 * k.rnd(), thick * .69, d - 1, cs);
                bough(k, spring, leaf, u, v, l * (.67 + k.rnd() * .19), a + .18 + .45 * k.rnd(), thick * .66, d - 1, cs);
                if (d == 2 || (spring && d == 4)) bough(k, spring, leaf, u, v, l * .78, a, thick * .66, d - 1, cs);
                return;
            }
            double r = l * (spring ? 2.16 : 1.9);
            for (int j = 0; j < 101; j++) {
                double th = k.rnd() * 2 * Math.PI, z = Math.sqrt(k.rnd()), dx = r * z * Math.cos(th), dy = r * .64 * z * Math.sin(th);
                int i = (int) Math.min(4, Math.max(0, Math.floor(2 - 3.6 * dy / r + 2 * (k.rnd() - .5))));
                brush(k, leaf, u + dx, v + dy, k.rnd() * 2.2 - .7, r * (.073 + .23 * k.rnd()), r * (.21 + .33 * k.rnd()), cs[i]);
            }
        }

        static void spring(RecapInk k) {
            k.round(true);
            double[][] at = {{254, 377, 9, .08}, {132, 379, 10, .06}, {285, 396, 14, -.02}, {88, 404, 17, .03}, {326, 433, 21, .05}, {-3, 478, 30, .18}};
            for (double[] b : at) {
                limb(k, b[0], b[1], b[0] + (b[0] > 180 ? 1 : -1) * b[2] * 2, b[1] + b[2] * .44, b[2] * .32, "#4c604937");
                bough(k, true, new Path(), b[0], b[1], b[2] * 1.26, -Math.PI / 2 + b[3], b[2] * .32, 5, BLOSSOM);
            }
            k.round(false);
        }

        static void fallBack(RecapInk k) {
            k.round(true);
            for (int j = 0; j < 22; j++) {
                double x = 351 * k.rnd(), y = 423 - 34 * Math.abs((x - 179) / 182);
                bough(k, false, new Path(), x, y, 7 + k.rnd() * 7, -1.56, .9, 3, j % 2 == 1 ? BRONZE : GOLD);
            }
            k.round(false);
        }

        static void fallFront(RecapInk k) {
            k.round(true);
            bough(k, false, new Path(), -15, 605, 55, -1.53, 12, 5, BRONZE);
            bough(k, false, new Path(), 382, 617, 39, -1.89, 7, 4, GOLD);
            String[] cs = {"#c05027", "#ef8c2e", "#e3ae4f", "#b33a23"};
            Path p = new Path();
            for (int i = 0; i < 400; i++) { double x = k.rnd() * 360; brush(k, p, x, 588 + Math.sin(x / 102) * 28 + 60 * k.rnd(), -k.rnd() * .57, 1.7, 4 + k.rnd() * 6, cs[i % 4]); }
            k.round(false);
        }

        static void maple(RecapInk k, String c) {
            k.path("M0 5L-23 10 -20 3 -42 -13 -32 -14 -34 -27 -19 -18 -16 -25 -10 -17 -14 -46 -8 -41 0 -63 8 -41 14 -46 10 -17 16 -25 19 -18 34 -27 32 -14 42 -13 20 3 23 10Z", c);
            k.line("M0 25V-52M0 3L-28 -18M0 3L28 -18", "#84331790", 1.5);
        }

        /** The blossom reaching in from the top right corner. */
        static void branch(RecapInk k) {
            k.path("M380 -5Q311 24 268 101Q310 42 380 13Z", "#743245");
            k.line("M319 38L254 24 216 -12 M298 58L266 55 229 78 M326 33L326 88 350 115", "#773343", 3);
            double[][] at = {{258, 22, .78}, {308, 54, 1.27}, {279, 85, 1.08}, {219, 77, .72}, {343, 111, 1.07}, {333, 23, .64}, {246, 54, .63}, {364, 42, 1.38}, {233, 8, 1}};
            for (int j = 0; j < at.length; j++) {
                k.save().move(at[j][0], at[j][1]).rot(j * 17).scale(at[j][2]);
                for (int i = 0; i < 5; i++) {
                    k.save().rot(72 * i);
                    k.path("M0 2C-12 -3 -16 -18 -5 -22L0 -18 4 -22C15 -19 14 -5 0 2Z", i % 2 == 1 ? "#ffebe6" : "#fff7e9");
                    k.path("M0 1Q-6 -6 -4 -15L1 -4 5 -14Q5 -6 0 1", "#ffb8bb");
                    k.line("M0 0L-2 -10M0 0L3 -8", "#d35965", .6);
                    k.dot(-2, -10, 1, "#e69328"); k.dot(3, -8, 1, "#e69328");
                    k.restore();
                }
                k.dot(0, 0, 2.6, "#cb3851");
                k.restore();
            }
        }
    }

    /**
     * Curtains of light behind the winter mountains, made of a thousand thin rays along a folding line. Drawn small
     * on a worker thread and shown enlarged; the last finished picture stays until the next one is done.
     */
    static final class Aurora {
        private static final int W = 180;
        private final int h;
        private final float[] acc;
        private final int[] px;
        private Bitmap front, back;
        private volatile boolean busy;
        private double shown = -1;
        private final Paint add = new Paint(Paint.FILTER_BITMAP_FLAG);
        private static final float[][] GREEN = ramp(0, "#426fff00", .17, "#498eff11", .4, "#19dbcc2b", .60, "#22ffc453", .73, "#33ffafac", .787, "#76ffcedd", .808, "#38ffc47b", .845, "#39dfff19", .91, "#317fff00", 1, "#00000000"),
                PURPLE = ramp(0, "#802ae400", .25, "#612ce92a", .58, "#9954fa76", .71, "#da85fbc8", .79, "#7b87ff8f", .84, "#5152ed17", .94, "#422af000", 1, "#00000000"),
                CYAN = ramp(0, "#3469fc00", .27, "#487bdd12", .56, "#57bffe54", .765, "#68faffb0", .82, "#77c6ff66", .92, "#375fff00", 1, "#00000000");

        Aurora(float height, double t, double down) {
            h = Math.round(height / 2);
            acc = new float[W * h * 3];
            px = new int[W * h];
            add.setBlendMode(android.graphics.BlendMode.SCREEN);
            front = Bitmap.createBitmap(W, h, Bitmap.Config.ARGB_8888);
            back = Bitmap.createBitmap(W, h, Bitmap.Config.ARGB_8888);
            render(t, down, front);
            shown = t;
        }

        /** 200 steps along a ray: red, green, blue, already multiplied by the opacity. */
        private static float[][] ramp(Object... s) {
            float[][] out = new float[200][3];
            for (int i = 0; i < 200; i++) {
                double u = i / 199.0;
                int k = 0;
                while (k + 4 < s.length && ((Number) s[k + 2]).doubleValue() < u) k += 2;
                double a = ((Number) s[k]).doubleValue(), b = ((Number) s[k + 2]).doubleValue();
                float f = RecapInk.cl((u - a) / (b - a));
                int c = RecapInk.color((String) s[k + 1]), d = RecapInk.color((String) s[k + 3]);
                float al = ((c >>> 24) * (1 - f) + (d >>> 24) * f) / 255f;
                for (int q = 0; q < 3; q++) { int sh = 16 - 8 * q; out[i][q] = al * ((c >> sh & 255) * (1 - f) + (d >> sh & 255) * f); }
            }
            return out;
        }

        private void beam(double x, double y, double dx, double len, float[][] col, double amp) {
            int max = (int) (len * .5);
            float s = 200f / max;
            x = .5 * x + .79 * max * dx; y = .5 * y - .79 * max;
            for (int j = 0; j < max; j++, x -= dx, y += 1) {
                int u = (int) Math.floor(x), v = (int) Math.floor(y);
                if (u < 0 || v < 0 || u >= W - 1 || v >= h - 1) continue;
                float[] c = col[Math.min(199, (int) (j * s))];
                float fx = (float) (x - u), fy = (float) (y - v), a = (float) amp;
                int at = 3 * (v * W + u);
                put(at, c, a * (1 - fx) * (1 - fy)); put(at + 3, c, a * fx * (1 - fy));
                put(at + W * 3, c, a * (1 - fx) * fy); put(at + W * 3 + 3, c, a * fx * fy);
            }
        }

        private void put(int at, float[] c, float p) { acc[at] += c[0] * p; acc[at + 1] += c[1] * p; acc[at + 2] += c[2] * p; }

        /** Works out the picture at {@code t} seconds; {@code down}: how far the mountains stand below their usual place. */
        private void render(double t, double down, Bitmap out) {
            java.util.Arrays.fill(acc, 0);
            double r = 2 * Math.PI * t / 24;
            for (int i = -120; i < 647; i++) {
                double u = .75 * i, z = u + 17 * Math.sin(r);
                double fold = Math.sin(.036 * z - r) + .35 * Math.sin(.083 * z + .4 * Math.cos(r));
                double x = u + 10 * fold + 9 * Math.cos(.017 * u + r);
                double y = 347 + down - 159 * RecapInk.ease((u - 215) / 178) + 17 * Math.sin(.029 * u + .8 * Math.sin(r)) + 7 * fold;
                double l = 138 + 40 * Math.cos(.045 * z) + 40 * Math.sin(.019 * z + .3) + 24 * Math.sin(.28 * u + r);
                double a = .23 * (.78 + .12 * Math.sin(.85 * u + r) + .1 * Math.cos(1.9 * u - r)) * (.81 + .19 * Math.sin(.025 * u + r));
                double s = .04 + .14 * Math.sin(u * .016 + r);
                if (x > 49 && x < 280) a *= 1 - .60 * RecapInk.ease((x - 49) / 54) * (1 - RecapInk.ease((x - 218) / 62));
                beam(x, y, s, l, GREEN, a * 1.6);
                beam(x - 4, y - 26, s, l * 1.32, PURPLE, a * 1.22);
                beam(x + 10, y + 6, s, l * 1.6, CYAN, a * .55);
            }
            // a soft halo around the rays: the picture itself, blurred twice
            float[] soft = acc.clone(), tmp = new float[acc.length];
            for (int pass = 0; pass < 2; pass++) { blur(soft, tmp, W, h, 5, true); blur(tmp, soft, W, h, 5, false); }
            for (int i = 0, j = 0; i < px.length; i++, j += 3) {
                float cr = acc[j] * .85f + soft[j] * .6f, cg = acc[j + 1] * .85f + soft[j + 1] * .6f, cb = acc[j + 2] * .85f + soft[j + 2] * .6f;
                float f = 1.27f / (1 + Math.max(cr, Math.max(cg, cb)) / 410f);
                px[i] = 0xFF000000 | Math.min(255, (int) (cr * f)) << 16 | Math.min(255, (int) (cg * f)) << 8 | Math.min(255, (int) (cb * f));
            }
            out.setPixels(px, 0, W, 0, 0, W, h);
        }

        private static void blur(float[] a, float[] b, int w, int h, int r, boolean across) {
            int n = across ? w : h, m = across ? h : w, step = across ? 3 : w * 3, line = across ? w * 3 : 3;
            for (int q = 0; q < 3; q++) for (int i = 0; i < m; i++) {
                int o = i * line + q;
                float sum = 0;
                for (int j = -r; j <= r; j++) sum += a[o + Math.max(0, Math.min(n - 1, j)) * step];
                for (int j = 0; j < n; j++) {
                    b[o + j * step] = sum / (2 * r + 1);
                    sum += a[o + Math.min(n - 1, j + r + 1) * step] - a[o + Math.max(0, j - r) * step];
                }
            }
        }

        void draw(RecapInk k, double t, double down) {
            if (!busy && Math.abs(t - shown) > .03) {
                busy = true;
                final Bitmap to = back;
                WORK.execute(() -> {
                    render(t, down, to);
                    Spotify.MAIN.post(() -> { back = front; front = to; shown = t; busy = false; });
                });
            }
            k.cv.drawBitmap(front, null, new RectF(0, 0, 360, h * 2), add);
        }
    }

    // ------------------------------------------------------------------ first and last song

    static final class FirstLast extends Scene {
        private final String firstLabel, first, firstBy, lastLabel, last, lastBy;

        FirstLast(Context c, String firstLabel, String first, String firstBy, String lastLabel, String last, String lastBy) {
            super(c);
            this.firstLabel = firstLabel; this.first = first; this.firstBy = firstBy; this.lastLabel = lastLabel; this.last = last; this.lastBy = lastBy;
            spoken = firstLabel + ". " + first + ", " + firstBy + ". " + lastLabel + ". " + last + ", " + lastBy;
        }

        private float mid() { return extra * .5f; }

        @Override void paint(RecapInk k, int i) {
            float d = mid();
            k.seed(41);
            k.fade(0, 0, 360, 320 + d, "#7b415c", "#d47a6c", "#ffb57f");
            k.save().move(0, d);
            k.dot(240, 285, 95, "#ffe4a8");
            k.path("M0 297Q63 217 149 274T360 233V331H0", "#ad605c");
            k.path("M0 287Q125 257 360 321V348H0", "#6e4058");
            k.rect(0, 320, 360, H - 320 - d, "#121f45");
            for (int j = 0; j < 65; j++) k.dot(k.rnd() * 360, 330 + k.rnd() * 125, .35 + k.rnd(), RecapInk.IVORY);
            k.path("M0 320H360V374Q269 404 180 363T0 384Z", "#324479");
            k.path("M0 320H360V331Q200 311 0 358Z", "#1c2d59");
            k.dot(69, 405, 36, "#ffefcb"); k.dot(82, 392, 32, "#121f45");
            k.restore();
        }

        @Override void frame(RecapInk k, double t, double u) {
            layer(k, 0);
            double z = u, p = RecapInk.ease(z / .8), a = RecapInk.ease(z * 5), y = up + 14 * (1 - RecapInk.ease(z * 4));
            k.alpha = (float) (.25 + .75 * a);
            RecapInk.Title tt = k.title(first, 39, 27, round, 300);
            double rise = Math.max(0, tt.height() - (up > 20 ? 22 : 8));
            k.text(k.cut(firstLabel, 16, geo, 304), 31, 104 + y - rise, 16, "#ffebc8", geo, RecapInk.LEFT);
            k.draw(tt, 28, 161 + y - rise, RecapInk.IVORY, round, RecapInk.LEFT);
            k.text(k.cut(firstBy, 17, geo, 200), 31, 197 + y - rise + tt.height(), 17, "#ffebc8", geo, RecapInk.LEFT);
            k.alpha = RecapInk.ease((z - .38) * 3);
            RecapInk.Title lt = k.title(last, 38, 27, round, 300);
            double l = Math.max(low, mid());
            l = Math.min(l, H - safeBottom - 590 - lt.height());
            l = Math.max(l, mid() - 26);
            k.text(k.cut(lastLabel, 16, geo, 304), 329, 481 + l, 16, RecapInk.ICE, geo, RecapInk.RIGHT);
            k.draw(lt, 330, 539 + l, RecapInk.IVORY, round, RecapInk.RIGHT);
            k.text(k.cut(lastBy, 17, geo, 290), 329, 577 + l + lt.height(), 17, RecapInk.ICE, geo, RecapInk.RIGHT);
            k.alpha = 1f;
            k.save().move(0, mid());
            k.line("M0 320H360", "#ffebbf", 1.5);
            k.dot(15 + 330 * p, 320, 6, RecapInk.IVORY);
            k.ring(15 + 330 * p, 320, 12, "#ffebbf", 1);
            k.restore();
        }
    }

    // ------------------------------------------------------------------ doodles: a joke that turns into the result

    /** The words of a doodle card: two short lines and a remark, then the answer in the same place. */
    abstract static class Doodle extends Scene {
        final String joke1, joke2, remark, label, value, detail;
        private final double jokeSize, valueSize;

        Doodle(Context c, String joke1, String joke2, String remark, double jokeSize, String label, String value, double valueSize, String detail) {
            super(c);
            this.joke1 = joke1; this.joke2 = joke2; this.remark = remark; this.jokeSize = jokeSize;
            this.label = label; this.value = value; this.valueSize = valueSize; this.detail = detail;
            ms = RecapRules.doodleMs;
            ink = closeInk = 0xFF181818;
            paper = 0xFFF6F4EB;
            spoken = joke1 + " " + joke2 + " " + remark + " " + label + ": " + value + ". " + detail;
            grain = 0.045f;
        }

        /** How far the drawing moves down. */
        float art() { return Math.max(extra * .36f, up * .6f); }

        String[] details(RecapInk k, double size, double max) { return lines(k, detail, size, plain, max); }

        void words(RecapInk k, double u) {
            float out = RecapInk.ease((u - RecapRules.jokeOut) / RecapRules.jokeOutLen), in = RecapInk.ease((u - RecapRules.resultIn) / RecapRules.resultInLen);
            double y = low;
            if (out < 1) {
                k.alpha = 1 - out;
                double size = Math.min(k.fit(joke1, jokeSize, 20, heavy, 304), k.fit(joke2, jokeSize, 20, heavy, 304));
                k.text(joke1, 29, 438 + y - 8 * out, size, RecapInk.K, heavy, RecapInk.LEFT, -1.1);
                k.text(joke2, 29, 438 + size * 1.13 + y - 8 * out, size, RecapInk.K, heavy, RecapInk.LEFT, -1.1);
                k.text(remark, 31, 548 + y - 8 * out, k.fit(remark, 17, 12, plain, 302), RecapInk.K, plain, RecapInk.LEFT, -.4);
            }
            if (in > 0) {
                k.alpha = in;
                y += 13 * (1 - in);
                RecapInk.Title tt = k.title(value, valueSize, Math.min(valueSize, 38), heavy, 304);
                double top = tt.height() > 0 ? 24 : 0;
                k.text(k.cut(label, 18, geo, 300), 31, 405 + y, 18, RecapInk.K, geo, RecapInk.LEFT, -.35);
                k.draw(tt, 27, (tt.lines.length > 1 ? 458 : 490 - (75 - tt.size) * .28) + y, RecapInk.K, heavy, RecapInk.LEFT);
                String[] two = details(k, 15.4, 302);
                for (int i = 0; i < two.length; i++) k.text(two[i], 31, 548 + y + (two.length > 1 ? -4 : 0) + i * 21, 15.4, RecapInk.K, plain, RecapInk.LEFT, -.4);
            }
            k.alpha = 1f;
        }
    }

    /** At most two lines, broken at a space. */
    static String[] lines(RecapInk k, String s, double size, Typeface tf, double max) {
        if (k.width(s, size, tf, 0) <= max) return new String[]{s};
        int best = -1;
        for (int i = s.indexOf(' '); i > 0; i = s.indexOf(' ', i + 1)) if (k.width(s.substring(0, i), size, tf, 0) <= max) best = i;
        if (best < 0) return new String[]{k.cut(s, size, tf, max)};
        return new String[]{s.substring(0, best).trim(), k.cut(s.substring(best).trim(), size, tf, max)};
    }

    /** Listening age: an ear drawn with one line of a pen. */
    static final class Ear extends Doodle {
        private static final String[] D = {
                "M-24 179C17 140 67 153 76 198C87 250 35 252 38 220C43 189 107 202 127 263C135 294 125 339 168 341C204 343 202 294 236 255C282 204 295 161 274 123C243 61 121 65 101 159C95 195 106 223 109 205C108 188 93 120 162 92C201 77 246 96 266 118",
                "M124 172C128 104 213 97 236 142C258 182 223 200 213 192C207 187 223 184 228 169C233 138 203 129 181 138C153 148 145 172 151 192C159 218 202 185 188 225C178 252 140 238 155 260C173 289 138 297 155 312C166 323 180 308 174 305C165 302 168 326 198 307C248 277 291 269 336 277Q368 285 394 249",
                "M197 110Q218 111 228 123M132 270Q134 308 148 316M263 110Q282 125 283 148",
                "M68 154L24 130M77 131Q63 115 47 90M93 114L83 77",
                "M298 156L317 144L337 150L375 115M299 179L316 175L328 190L369 181"};
        private static final double[] WIDE = {2.05, 1.82, 1.46, 2.06, 1.74};
        private final List<List<Path>> pen = new ArrayList<>();

        Ear(Context c, String j1, String j2, String j3, String label, String value, String detail) { super(c, j1, j2, j3, 45, label, value, 75, detail); }

        @Override void paint(RecapInk k, int i) {
            k.rect(0, 0, 360, H, "#f6f4eb");
            k.seed(12.4);
            List<List<Path>> out = new ArrayList<>();
            for (int j = 0; j < D.length; j++) out.add(RecapInk.strokes(k.hand(D[j], j)));
            synchronized (pen) { pen.clear(); pen.addAll(out); }
        }

        @Override void frame(RecapInk k, double t, double u) {
            layer(k, 0);
            k.round(true);
            k.save().move(0, art());
            synchronized (pen) {
                for (int j = 0; j < pen.size(); j++) {
                    float f = RecapInk.ease((t - .072 * j) / 1.08);
                    if (f <= 0) continue;
                    for (Path p : pen.get(j)) {
                        if (f >= 1) { k.line(p, RecapInk.K, WIDE[j]); continue; }
                        PathMeasure pm = new PathMeasure(p, false);
                        Path part = new Path();
                        pm.getSegment(0, pm.getLength() * f, part, true);
                        k.line(part, RecapInk.K, WIDE[j]);
                    }
                }
            }
            k.restore();
            k.round(false);
            words(k, u);
        }
    }

    /** Ink shapes for the two coloured doodles: a filled shape with a wobbly outline. */
    private static void shape(RecapInk k, String d, String c, double w, int j) {
        Path p = k.hand(d, j);
        k.path(p, c);
        k.line(p, RecapInk.K, w);
    }

    private static void ink(RecapInk k, String d, double w, String c, int j) { k.line(k.hand(d, j), c, w); }

    private static void zaps(RecapInk k, double x, double y, double a) {
        k.save().move(x, y).rot(a);
        k.line("M0 -7L-10 -32M9 -7Q15 -32 23 -39M19 0L42 -16", RecapInk.K, 3);
        k.restore();
    }

    /** Discovery of the year: a record with eyes looks out of its envelope. */
    static final class Letter extends Doodle {
        private static final String PAPER = "#f0effc", POP = "#4642ec";

        Letter(Context c, String j1, String j2, String j3, String label, String value, String detail) { super(c, j1, j2, j3, 38, label, value, 76, detail); }

        @Override int layers() { return 4; }

        @Override RectF area(int i) {
            float a = art();
            return i == 0 ? null : i == 1 ? new RectF(-110, -120, 110, 110) : i == 2 ? new RectF(-40, -90, 40, -50) : new RectF(60, 80 + a, 330, 372 + a);
        }

        @Override void paint(RecapInk k, int i) {
            k.seed(5.21 + i);
            k.round(true);
            if (i == 0) {
                k.rect(0, 0, 360, H, PAPER);
                k.save().move(0, art());
                k.line("M-15 173Q30 163 54 194M5 153Q34 151 66 178", RecapInk.K, 2.2);
                k.restore();
            } else if (i == 1) {
                k.rot(9);
                shape(k, "M-93 3C-95 -45 -61 -96 -3 -94C53 -94 95 -49 92 5C94 57 53 93 1 92C-56 95 -92 53 -93 3Z", RecapInk.K, 2.4, 1);
                k.line("M-82 3Q-81 -47 -40 -69M-74 -9Q-68 -45 -34 -62M43 -66Q76 -44 79 -9M56 -45Q65 -37 67 -28", PAPER, 1.5);
                shape(k, "M-40 -2C-37 -56 42 -55 42 1C41 53 -39 56 -40 -2Z", POP, 1.6, 2);
                k.dot(-1, 0, 4, PAPER);
                shape(k, "M-29 -47C-52 -82 -25 -106 -11 -97Q-4 -94 0 -85C5 -110 45 -101 35 -65Q31 -40 9 -46Q1 -49 -1 -58Q-12 -39 -29 -47Z", PAPER, 2.5, 3);
            } else if (i == 2) {
                k.ell(-13, -68, 6, 10, RecapInk.K); k.ell(20, -73, 6, 10, RecapInk.K);
            } else {
                k.save().move(0, art());
                k.save().move(183, 278).rot(8);
                shape(k, "M-95 -45Q-31 -41 97 -49L92 54Q-3 47 -94 55Z", PAPER, 2.7, 4);
                shape(k, "M-94 -44Q-5 5 94 -49L95 -14Q33 1 -3 17L-94 -12Z", POP, 2.2, 5);
                k.line("M-94 54L-28 -2M92 54L35 -2", RecapInk.K, 2);
                k.line("M-80 45Q5 39 98 47M-98 -41Q-94 12 -98 56", RecapInk.K, 1.4);
                k.restore();
                zaps(k, 261, 122, 35);
                k.line("M99 112L74 79M87 121Q76 107 58 106", RecapInk.K, 2.6);
                k.save().move(183, 357).rot(2);
                ink(k, "M-90 0 Q-43 -8 84 -7 Q13 -4 -74 8 Q-60 6 31 4T99 6", 1.65, RecapInk.K, 6);
                k.restore();
                k.restore();
            }
        }

        @Override void frame(RecapInk k, double t, double u) {
            layer(k, 0);
            k.save();
            k.cv.clipRect(0, 0, 360, 330 + art());
            k.move(197, 190 + art()).move(0, 62 * (1 - RecapInk.ease(t * 1.7)) + 3 * Math.sin(t * 3));
            layer(k, 1);
            k.rot(9).move(4 * Math.sin(3 * t), 1.8 * Math.cos(2 * t));
            layer(k, 2);
            k.restore();
            layer(k, 3);
            words(k, u);
        }
    }

    /** A song that climbed the chart: a jack is plugged in, late but with a bang. */
    static final class Jack extends Doodle {
        private static final String PAPER = "#fff3cf", POP = "#007457";

        private final String by, climb;

        Jack(Context c, String j1, String j2, String j3, String label, String value, String by, String climb) {
            super(c, j1, j2, j3, 46, label, value, 59, by.isEmpty() ? climb : by + " · " + climb);
            this.by = by; this.climb = climb;
        }

        /** The artist and the climb on one line; the artist's name gives way when it is too long. */
        @Override String[] details(RecapInk k, double size, double max) {
            if (by.isEmpty()) return lines(k, climb, size, plain, max);
            String rest = "　·　" + climb;
            double room = max - k.width(rest, size, plain, 0);
            if (k.width(by, size, plain, 0) <= room) return new String[]{by + rest};
            return new String[]{k.cut(by, size, plain, max), k.cut(climb, size, plain, max)};
        }

        @Override int layers() { return 3; }

        @Override RectF area(int i) { return i == 0 ? null : i == 1 ? new RectF(-100, -110, 160, 80) : new RectF(-60, -60, 90, 70); }

        @Override void paint(RecapInk k, int i) {
            k.seed(3.7 + i);
            k.round(true);
            if (i == 0) {
                k.rect(0, 0, 360, H, PAPER);
                k.save().move(0, art());
                ink(k, "M-18 91C67 86 17 172 58 183C110 196 107 117 49 156C4 186 12 289 116 267", 3.3, RecapInk.K, 1);
                k.line("M135 172Q153 145 205 134M172 171Q187 155 218 147M187 187L220 169", RecapInk.K, 2.1);
                k.line("M137 318Q179 287 202 283M162 321L206 299", RecapInk.K, 2.1);
                k.restore();
            } else if (i == 1) {
                k.rot(151);
                shape(k, "M-75 -6L-128 -8L-143 -3L-144 8L-129 13L-74 11Z", PAPER, 2.6, 2);
                k.line("M-131 -7L-131 11M-118 -7L-118 12M-114 -6L-114 12", RecapInk.K, 2.8);
                shape(k, "M-77 -23Q-73 -29 -63 -29L17 -26L17 30L-70 30Q-78 30 -77 22Z", POP, 2.7, 3);
                shape(k, "M14 -19L46 -13L46 17L14 21Z", RecapInk.K, 2.4, 4);
                k.line("M21 -14L20 16M29 -12L28 14M37 -10L36 13", PAPER, 1.5);
                k.line("M-66 -25L-66 29M-61 -24L-61 30M-4 -26L-4 27", RecapInk.K, 2.3);
                k.save().move(-31, 1).rot(180);
                k.ell(-11, -3, 2.5, 5, PAPER); k.ell(4, -4, 2.5, 5, PAPER);
                k.line("M-13 4Q-6 14 11 1", PAPER, 2);
                k.restore();
            } else {
                k.move(-273, -147);
                shape(k, "M267 137L274 101L279 133L307 106L290 142L336 134L300 155L326 166L290 167L301 190L275 170L266 189L262 161L235 160L253 150L229 111Z", RecapInk.K, 1.2, 5);
                k.line("M309 188L330 205M325 176L345 181", RecapInk.K, 2.4);
            }
        }

        @Override void frame(RecapInk k, double t, double u) {
            layer(k, 0);
            double bump = 1 - RecapInk.ease((t - .36) * 4);
            k.save().move(135 - 20 * bump, 255 + 11 * bump + art()); layer(k, 1); k.restore();
            double z = .05 + RecapInk.ease((t - .45) * 5) * (.99 + .05 * Math.sin(t * 5));
            k.save().move(273, 147 + art()).scale(z); layer(k, 2); k.restore();
            words(k, u);
        }
    }

    // ------------------------------------------------------------------ top artist: a microphone in the light

    static final class Stage extends Scene {
        private final String label, name, time;

        Stage(Context c, String label, String name, String time) {
            super(c);
            this.label = label; this.name = name; this.time = time;
            spoken = label + ". " + name + ". " + time;
        }

        private float art() { return Math.max(extra * .42f, Math.min(up, 14)); }

        @Override void paint(RecapInk k, int i) {
            float d = art();
            k.fade(0, 0, 360, H, "#061a31", "#22526c", "#7bb7b3");
            k.save().move(0, d);
            Path ray = new Path();
            ray.moveTo(180, 230); ray.lineTo(100, -340); ray.lineTo(272, -340); ray.close();
            ray.rewind();
            ray.moveTo(180, 230); ray.lineTo(125, -308); ray.lineTo(235, -308); ray.close();
            for (int j = 0; j < 24; j++) { k.save().rot(j * 15, 180, 230); k.path(ray, j % 2 == 1 ? "#b0fff10c" : "#b0fff118"); k.restore(); }
            k.dot(180, 224, 115, "#a6e0d3");
            k.save().move(180, 214).rot(15);
            k.line("M0 78V191", "#091c30", 15); k.line("M-3 78V191", "#afc6bd", 3);
            String arm = "M-64 0V22C-64 57.3 -35.3 86 0 86C35.3 86 64 57.3 64 22V0";
            k.line(arm, "#15324b", 15); k.line(arm, "#ffe4b3", 5);
            k.rect(-51, -89, 102, 155, "#11263b", 45); k.rect(-49, -89, 97, 145, "#ffe1a7", 43);
            k.rect(-43, -82, 86, 131, "#bf684e", 38); k.rect(-38, -76, 76, 119, "#182b41", 33);
            for (int j = 0; j < 8; j++) k.rect(-45, -58 + 12 * j, 90, 5, "#ffd9a1", 2);
            k.rect(-6, -83, 12, 134, "#ffb769", 5);
            k.dot(-66, 6, 9, "#cb7956"); k.dot(66, 6, 9, "#cb7956"); k.dot(-66, 6, 4, RecapInk.NAVY); k.dot(66, 6, 4, RecapInk.NAVY);
            k.restore();
            k.rect(0, 384, 360, H, "#102c47");
            k.restore();
        }

        @Override void frame(RecapInk k, double t, double u) {
            layer(k, 0);
            float d = art();
            k.save().move(0, d);
            double tw = .72 + .28 * Math.sin(t * 2.1);
            k.star(257, 130, 17 * (.86 + .14 * tw), RecapInk.IVORY);
            k.star(73, 257, 12 * (.8 + .2 * Math.sin(t * 2.6 + 2)), RecapInk.IVORY);
            k.star(284, 269, 9 * (.8 + .2 * Math.sin(t * 2.3 + 4)), RecapInk.IVORY);
            k.seed(9.31);
            for (int i = 0; i < 45; i++) {
                double h = 22 * (Math.sin(i * .36) + 1) * k.rnd() * (.8 + .2 * Math.sin(t * 4 + i * 1.7));
                k.rect(i * 8.2, 381 - h, 4, 52, "#102c47", 2);
            }
            k.restore();
            double y = Math.max(low, d * 1.05);
            y = Math.min(y, H - safeBottom - 566);
            RecapInk.Title tt = k.title(name, 43, 28, round, 312);
            double a = RecapInk.ease(t * 1.6);
            k.alpha = (float) (.3 + .7 * a);
            y += 8 * (1 - a);
            k.text(label, 180, 438 + y, k.fit(label, 16, 12, geo, 320), RecapInk.MINT, geo, RecapInk.CENTRE);
            k.draw(tt, 180, (tt.lines.length > 1 ? 482 : 500 - (43 - tt.size) * .4) + y, RecapInk.IVORY, round, RecapInk.CENTRE);
            k.text(time, 180, (tt.lines.length > 1 ? 552 : 546) + y, 18, RecapInk.IVORY, geo, RecapInk.CENTRE);
            k.alpha = 1f;
        }
    }

    // ------------------------------------------------------------------ covers

    /** Something with a cover: the real one when it is there, a painted one until then or without. */
    abstract static class Covered extends Scene {
        private final String url;
        private Bitmap art;
        private boolean asked;
        Runnable changed = () -> {};

        Covered(Context c, String url) { super(c); this.url = url; }

        void load() {
            if (asked || url == null || url.isEmpty()) return;
            asked = true;
            Bitmap b = Img.cached(url);
            if (b != null) { art = b; return; }
            Img.load(url, x -> { if (x != null) { art = x; changed.run(); } });
        }

        /** The cover in a pale frame inside a square of {@code size}, in its own proportions, turned by {@code turn}. */
        void cover(RecapInk k, double x, double y, double size, double turn, String frame, String shadow, int fallback) {
            Bitmap b = art;
            double w = size, h = size;
            if (b != null && !b.isRecycled() && b.getWidth() > 0 && b.getHeight() > 0) {
                double r = b.getWidth() / (double) b.getHeight();
                if (r > 1.02) h = size / r; else if (r < .98) w = size * r;
            }
            k.save().move(x + (size - w) / 2, y + (size - h) / 2).rot(turn, w / 2, h / 2);
            if (shadow != null) k.rect(3, 10, w + 12, h + 13, shadow, 2);
            k.rect(-6, -6, w + 12, h + 12, frame, 2);
            if (b != null && !b.isRecycled()) k.bitmap(b, 0, 0, w, h); else { k.save().scale(size / 216.0); layer(k, fallback); k.restore(); }
            k.restore();
        }
    }

    static void grooves(RecapInk k, double r, int n, String c, String c2) { for (int i = 0; i < n; i++) k.ring(0, 0, r + 3.22 * i, i % 7 != 0 ? c : c2, i % 7 != 0 ? .74 : 1.5); }

    /** Most played song: its cover leans on a record that is cut off by the top of the screen. */
    static final class TopSong extends Covered {
        private final String label, title, by, times;

        TopSong(Context c, String url, String label, String title, String by, String times) {
            super(c, url);
            this.label = label; this.title = title; this.by = by; this.times = times;
            closeInk = 0xFFFFFFFF; paper = 0xFFBFE0C0;
            ms = RecapRules.topSongMs;
            spoken = label + ". " + title + ". " + by + ". " + times;
        }

        @Override int layers() { return 3; }

        @Override RectF area(int i) { return i == 0 ? null : i == 1 ? new RectF(-60, -60, 60, 60) : new RectF(0, 0, 216, 216); }

        private float disc() { return Math.min(up, 34) * .55f; }

        private float art() { return Math.max(extra * .42f, up); }

        @Override void paint(RecapInk k, int i) {
            k.seed(31.7);
            if (i == 0) {
                k.fade(0, 0, 360, H, "#226f6b", "#75c7b0", "#fff1cf", "#ffe7bd");
                k.save().move(259, 27 + disc() + extra * .1);
                k.dot(0, 0, 193, "#242320");
                grooves(k, 63, 39, "#4c4842", "#6a655c");
                k.path("M0 0L-156 -107Q-120 -156 -61 -181ZM0 0L156 107Q120 156 61 181Z", "#b6dbe521");
                k.restore();
            } else if (i == 1) {
                k.dot(0, 0, 59, "#f66135");
                k.path("M-59 0H59C59 32.6 32.6 59 0 59C-32.6 59 -59 32.6 -59 0", "#f8bb4a");
                for (int j = 0; j < 5; j++) k.line("M-45 " + (8 * j - 20) + "H45", "#2d2725", 2);
                k.dot(0, 0, 9, "#fbedd5"); k.dot(0, 0, 5, "#262423");
            } else sea(k);
        }

        /** A lighthouse by the sea, for a song without a cover. */
        static void sea(RecapInk k) {
            k.fade(0, 0, 216, 216, "#5abccc", "#d2ead0", "#f7d67f");
            k.dot(136, 85, 37, "#fff4ac");
            k.path("M0 119Q47 104 86 119T216 115V216H0Z", "#1a8087");
            for (int i = 0; i < 100; i++) k.rect(k.rnd() * 216, 126 + k.rnd() * 81, 13, .8, i % 3 != 0 ? "#a8d8b6a1" : "#1f636c");
            k.path("M0 114L36 100 55 106 78 106 112 120 138 122 106 128H0Z", "#2c6266");
            k.path("M46 104L54 56H67L74 104Z", "#fff6ca");
            k.path("M49 84H71L69 72H51ZM52 59H69V45H52ZM47 46L61 37 74 46Z", "#c54121");
            k.rect(56, 48, 9, 8, "#ffecab");
            k.line("M47 59H74 M61 39V31", "#2b4845", 2);
            k.path("M0 147Q54 119 102 147T216 144V216H0Z", "#075460");
            k.path("M0 194C58 149 123 221 216 167V216H0Z", "#003c48");
            for (int i = 0; i < 17; i++) k.line("M-10 " + (183 + 3 * i) + "q45 -36 116 -4t129 -16", i % 5 != 0 ? "#65b5aa88" : "#ffe9b866", .95);
            for (int i = 0; i < 3; i++) { k.save().move(115 + 15 * i, 43 + Math.sin(4 * i) * 7); k.line("M-5 -3Q-1 -3 0 0Q1 -3 6 -3", "#12414e", 1.1); k.restore(); }
        }

        @Override void frame(RecapInk k, double t, double u) {
            load();
            layer(k, 0);
            k.save().move(259, 27 + disc() + extra * .1).rot(22 * t); layer(k, 1); k.restore();
            double in = RecapInk.ease(t * 1.5);
            cover(k, 69, 105 + art() + 14 * (1 - in), 216, -7 - 3 * (1 - in), "#fff2d2", "#0a3a3f39", 2);
            RecapInk.Title tt = k.title(title, 40, 27, round, 312);
            double y = Math.max(low, art() - 8);
            y = Math.min(y, H - safeBottom - 526 - tt.height() * .6);
            k.text(label, 180, 408 + y, k.fit(label, 16, 12, geo, 320), "#183739", geo, RecapInk.CENTRE);
            k.draw(tt, 180, (tt.lines.length > 1 ? 448 : 464 - (40 - tt.size) * .4) + y, "#0c3030", round, RecapInk.CENTRE);
            String n = by.isEmpty() ? times : k.cut(by, 18, geo, 312 - k.width("　·　" + times, 18, geo, 0)) + "　·　" + times;
            k.text(n, 180, 506 + y + tt.height() * .5, 18, "#183739", geo, RecapInk.CENTRE);
        }
    }

    /** Hooked the fastest: how often a song was played within 24 hours of the first time. */
    static final class FirstDay extends Covered {
        private final String label, title, by, when, unit;
        private final int plays;

        FirstDay(Context c, String url, String label, String title, String by, String when, int plays, String unit) {
            super(c, url);
            this.label = label; this.title = title; this.by = by; this.when = when; this.plays = plays; this.unit = unit;
            ms = RecapRules.firstDayCardMs;
            spoken = label + ". " + title + ", " + by + ". " + when + " " + plays + " " + unit;
        }

        @Override int layers() { return 3; }

        @Override RectF area(int i) { return i == 0 ? null : i == 1 ? new RectF(-215, -215, 215, 215) : new RectF(0, 0, 216, 216); }

        private float art() { return Math.max(extra * .4f, Math.min(up, 26)); }

        @Override void paint(RecapInk k, int i) {
            if (i == 0) k.fade(0, 0, 360, H, "#6d1737", "#de4444", "#ff9770");
            else if (i == 1) {
                k.scale(2.14);
                k.dot(0, 0, 100, "#14192b");
                for (int j = 0; j < 20; j++) k.ring(0, 0, 35 + j * 3.2, "#ffffff32", j % 4 != 0 ? .38 : .86);
                k.path("M0 0L-95 -27Q-90 -52 -64 -76ZM0 0L95 27Q90 52 64 76Z", "#ffffff13");
                k.dot(0, 0, 32, "#ffdc63"); k.dot(0, 0, 5, RecapInk.NAVY); k.star(19, 0, 7, RecapInk.IVORY);
            } else {
                // dunes at dusk, for a song without a cover
                k.scale(2.16);
                k.rect(0, 0, 100, 100, "#f48f89");
                k.path("M0 42Q33 53 65 19T112 2V70H0Z", "#fbc18f");
                k.path("M0 74Q37 66 67 39T105 24V90H0Z", "#b04c66");
                k.path("M0 57Q35 39 66 72T100 66V100H0Z", "#4b2d60");
                k.path("M44 100Q82 78 44 62Q96 78 66 100Z", "#f48f89");
                for (int j = 0; j < 4; j++) k.line("M" + (33 + j * 9) + " " + (36 + Math.round(6 * Math.sin(j * 1.7))) + "l3 2 3 -3", "#4b2d60", 1.6);
            }
        }

        @Override void frame(RecapInk k, double t, double u) {
            load();
            layer(k, 0);
            float d = art();
            k.save().move(219, 42 + d * .7).rot(t * 19); layer(k, 1); k.restore();
            cover(k, 45, 99 + d + 36 * (1 - RecapInk.ease(u * 3)) + 2 * Math.sin(t), 177, -10, RecapInk.IVORY, null, 2);
            k.star(285, 285 + d, 30 * (.94 + .06 * Math.sin(t * 2)), "#ffdc63");
            k.star(310, 249 + d, 10, "#ffebc8"); k.star(35, 284 + d, 12, "#ffebc8");
            double y = Math.max(low, d);
            y = Math.min(y, H - safeBottom - 604);
            y = Math.max(y, d - 14);
            k.text(k.cut(label, 17, geo, 300), 31, 352 + y, 17, "#ffebc8", geo, RecapInk.LEFT);
            double byW = Math.min(130, k.width(by, 19, geo, 0));
            RecapInk.Title tt = k.title(title, 41, 26, round, 300);
            if (tt.lines.length == 1 && k.width(title, tt.size, round, 0) + byW + 14 <= 298) {
                k.draw(tt, 30, 405 + y, RecapInk.IVORY, round, RecapInk.LEFT);
                k.text(k.cut(by, 19, geo, 130), 326, 403 + y, 19, "#ffebc8", geo, RecapInk.RIGHT);
            } else {
                String one = k.cut(title, 26, round, 300);
                k.text(tt.lines.length == 1 ? title : one, 30, 393 + y, tt.lines.length == 1 ? Math.min(34, tt.size) : 26, RecapInk.IVORY, round, RecapInk.LEFT);
                k.text(k.cut(by, 16, geo, 300), 31, 419 + y, 16, "#ffebc8", geo, RecapInk.LEFT);
            }
            k.line("M32 " + Math.round(433 + y) + "H329", "#6c183780", 1);
            k.text(when, 32, 474 + y, 17, "#18182f", geo, RecapInk.LEFT);
            String n = String.valueOf(plays);
            double size = k.fit(n, 106, 70, heavy, 170), nw = k.width(n, size, heavy, 0);
            k.text(n, 27, 582 + y, size, "#18182f", heavy, RecapInk.LEFT);
            k.text(unit, 27 + nw + 12, 576 + y, k.fit(unit, 24, 14, geo, Math.max(40, 236 - nw - 24)), "#18182f", geo, RecapInk.LEFT);
            // one bar per play, lit one after the other; the figure itself does not run
            int cols = plays <= 12 ? 4 : plays <= 24 ? 6 : 8, rows = (plays + cols - 1) / cols;
            if (rows <= 8 && plays <= 64) {
                double cw = 64.0 / cols, ch = Math.min(29, 87.0 / Math.max(1, rows));
                for (int i = 0; i < plays; i++) {
                    k.alpha = i <= RecapInk.ease(u / .8) * plays ? 1f : .18f;
                    k.rect(267 + i % cols * cw, 588 - rows * ch + i / cols * ch + y, cw * .69, ch * .82, "#ffebc8", Math.min(6, cw * .34));
                }
                k.alpha = 1f;
            }
        }
    }

    // ------------------------------------------------------------------ the year

    /** A year's minutes under its own number, cut off by the top of the screen. */
    static final class YearTime extends Scene {
        private final String year, label, value, unit;

        YearTime(Context c, int year, String label, String value) {
            super(c);
            this.year = String.valueOf(year); this.label = label; this.value = value; unit = s(R.string.rc_minutes_word);
            ownMark = true;
            closeInk = RecapInk.color("#231640");
            spoken = year + ". " + label + ". " + value + " " + unit;
            grain = 0.07f;
        }

        private float top() { return Math.min(up, 40) * .8f; }

        @Override void paint(RecapInk k, int i) {
            k.fade(0, 0, 360, H, "#231640", "#181638", "#0e1331");
        }

        @Override void frame(RecapInk k, double t, double u) {
            layer(k, 0);
            float d = top();
            k.save().move(0, d + 3 * Math.sin(t));
            double w = k.width(year, 193, heavy, -8);
            k.save().move(-15.5, 105).scale(387 / w, 1);
            k.text(year, 0, 0, 193, "#f4ead4", heavy, RecapInk.LEFT, -8);
            k.restore(); k.restore();
            k.save().move(9 * Math.sin(t), d + 4 * Math.cos(t));
            for (int i = 0; i < 8; i++) k.line("M-38 " + (113 + i * 5) + "C108 " + 240 + " 187 9 410 " + (98 + i * 5), i % 2 == 1 ? "#ffa788" : "#ff7349", 1.9);
            k.restore();
            k.save().move(0, extra);
            Path p = new Path();
            for (int i = 0; i < 31; i++) {
                p.rewind();
                for (int x = -8; x <= 368; x += 8) {
                    double y = 508 + i * 4.6 + 38 * Math.sin(.0168 * x - 3.2 + .35 * Math.sin(t * .8 + i * .03)) + 7 * Math.sin(.031 * x + t * .9 + i * .05);
                    if (x == -8) p.moveTo(x, (float) y); else p.lineTo(x, (float) y);
                }
                k.line(p, i < 20 ? RecapInk.LILA : "#ff845a", 2);
            }
            k.restore();
            double y = Math.max(up, d);
            mark(k, 187 + d + extra * .05);
            k.text(label, 180, 273 + y, k.fit(label, 16, 12, geo, 320), "#f4ead4", geo, RecapInk.CENTRE, .3);
            number(k, value, unit, 354 + y, 69, -2, geo, "#f4ead4", 19, geo);
        }
    }

    /** {@code which}: 0 winter .. 3 fall, for its colour. */
    static final class Season { int which; String name, note, title; }

    /** The number one of each season, one record after the other. */
    static final class Seasons extends Scene {
        private final String title;
        private final List<Season> list;
        private static final String[] LABEL = {RecapInk.ICE, "#f4ada8", RecapInk.MINT, RecapInk.GOLD};

        Seasons(Context c, String title, List<Season> list) {
            super(c);
            this.title = title; this.list = list;
            ms = RecapRules.seasonsMs;
            StringBuilder b = new StringBuilder(title);
            for (Season s : list) b.append(". ").append(s.name).append(' ').append(s.title);
            spoken = b.toString();
        }

        @Override int layers() { return 5; }

        @Override RectF area(int i) { return i == 0 ? null : new RectF(-32, -32, 32, 32); }

        @Override void paint(RecapInk k, int i) {
            if (i == 0) { night(k, H, "#405392", 5.9); return; }
            k.scale(.31);
            k.dot(0, 0, 100, "#14192b");
            for (int j = 0; j < 20; j++) k.ring(0, 0, 35 + j * 3.2, "#ffffff32", j % 4 != 0 ? .38 : .86);
            k.path("M0 0L-95 -27Q-90 -52 -64 -76ZM0 0L95 27Q90 52 64 76Z", "#ffffff24");
            k.dot(0, 0, 32, LABEL[i - 1]); k.dot(0, 0, 5, RecapInk.NAVY);
        }

        @Override void frame(RecapInk k, double t, double u) {
            layer(k, 0);
            k.star(292, 94 + up, 6 + Math.sin(t * 2), RecapInk.IVORY); k.star(313, 545 + low, 6 + Math.sin(t * 2.4 + 1), RecapInk.IVORY);
            k.text(title, 180, 92 + up, k.fit(title, 21, 15, geo, 230), RecapInk.IVORY, geo, RecapInk.CENTRE);
            double gap = 103 + (low - up + extra * .06) / 4, first = 156 + up + (4 - list.size()) * gap * .4;
            for (int i = 0; i < list.size(); i++) {
                Season s = list.get(i);
                float a = RecapInk.ease((t - .35 - i * .95) / .55);
                if (a <= 0) continue;
                k.save().move(35, first + i * gap + 10 * (1 - a));
                k.alpha = a;
                k.save().move(33, 0).rot(40 * t + i * 50); layer(k, 1 + s.which); k.restore();
                k.text(s.name, 88, -9, 14, RecapInk.GOLD, geo, RecapInk.LEFT);
                if (!s.note.isEmpty()) { k.alpha = a * .7f; k.text(s.note, 88 + k.width(s.name, 14, geo, 0) + 8, -9, 11.5, RecapInk.ICE, geo, RecapInk.LEFT); k.alpha = a; }
                double size = k.fit(s.title, 22, 17, geo, 222);
                k.text(k.cut(s.title, size, geo, 222), 88, 21, size, RecapInk.IVORY, geo, RecapInk.LEFT);
                k.restore();
            }
            k.alpha = 1f;
        }

    }

    static void night(RecapInk k, float h, String foot, double seed) {
        k.fade(0, 0, 360, h, "#08132f", "#192952", foot);
        k.seed(seed);
        for (int i = 0; i < 98; i++) k.dot(k.rnd() * 360, 58 + k.rnd() * (h - 85), k.rnd() * 1.2, "#fff6deaa");
    }

    /** The year's genres as bands of colour, drawn month by month. */
    static final class Bands extends Scene {
        private final RecapPersonal.History h;
        private final String label, title, other, none;
        private final String[] months;
        private static final String[] COL = {"#ff9165", "#d5f066", "#62dbc7", "#8b9bb8"};
        private final List<Path> bands = new ArrayList<>();
        private float bandsFor = -1;

        Bands(Context c, RecapPersonal.History h, String label, String title, String[] months, String other, String none) {
            super(c);
            this.h = h; this.label = label; this.title = title; this.months = months; this.other = other; this.none = none;
            ms = RecapRules.historyMs;
            StringBuilder b = new StringBuilder(label + ". " + title);
            for (int i = 0; i < months.length; i++) if (h.top.get(i) != null) b.append(". ").append(months[i]).append(' ').append(RecapCards.genre(c, h.top.get(i))).append(' ').append(RecapUi.pct(h.topShare.get(i)));
            spoken = b.toString();
        }

        @Override void paint(RecapInk k, int i) { k.rect(0, 0, 360, H, "#15273b"); }

        private float x(int i) { return months.length < 2 ? 0 : 360f * i / (months.length - 1); }

        private String colour(String genre) { int i = h.genres.indexOf(genre); return COL[i < 0 ? 3 : i]; }

        private void build(float tall) {
            bands.clear();
            bandsFor = tall;
            int n = h.genres.size() + 1;
            for (int b = 0; b < n; b++) {
                Path p = new Path();
                float px = 0, py = 0;
                boolean first = true;
                for (int i = 0; i < months.length; i++) {
                    float[] s = h.shares.get(i);
                    if (s == null) continue;   // a month without records: the bands run on to the next one that has some
                    float sum = 0;
                    for (int j = b; j < n; j++) sum += s[j];
                    float x = x(i), y = tall * (1 - sum);
                    if (first) { p.moveTo(0, y); if (x > 0) p.lineTo(x, y); first = false; }
                    else p.cubicTo((px + x) / 2, py, (px + x) / 2, y, x, y);
                    px = x; py = y;
                }
                p.lineTo(360, py); p.lineTo(360, tall); p.lineTo(0, tall); p.close();
                bands.add(p);
            }
        }

        @Override void frame(RecapInk k, double t, double u) {
            layer(k, 0);
            float tall = 250 + Math.min(70, extra * .3f);
            if (bandsFor != tall) build(tall);
            k.text(k.cut(label, 18, geo, 300), 27, 105 + up, 18, RecapInk.ICE, geo, RecapInk.LEFT);
            double size = k.fit(title, 32, 19, round, 308);
            k.text(k.cut(title, size, round, 308), 26, 154 + up, size, RecapInk.IVORY, round, RecapInk.LEFT);
            int n = months.length;
            int[] show = n <= 4 ? null : new int[]{0, Math.round((n - 1) * 3 / 11f), Math.round((n - 1) * 6 / 11f), n - 1};
            for (int j = 0; j < (show == null ? n : 4); j++) {
                int i = show == null ? j : show[j];
                k.text(months[i], i == 0 ? 9 : i == n - 1 ? 351 : x(i), 193 + up, 13, RecapInk.ICE, geo, i == 0 ? RecapInk.LEFT : i == n - 1 ? RecapInk.RIGHT : RecapInk.CENTRE);
            }
            double m = RecapInk.cl(u / .83) * (n - 1), mx = n < 2 ? 360 : m * 360 / (n - 1);
            k.save().move(0, 207 + up);
            k.save();
            k.cv.clipRect(0, 0, (float) Math.min(360, mx + 1), tall);
            for (int i = 0; i < bands.size(); i++) k.path(bands.get(i), i == bands.size() - 1 ? COL[3] : COL[i]);
            k.restore();
            k.save().move(Math.min(359, mx), 0);
            k.line("M0 0V" + Math.round(tall), "#16263eaa", 1.5); k.dot(0, 0, 5, RecapInk.IVORY);
            k.restore(); k.restore();
            // what the colours are; the rest of all genres is a band of its own
            boolean rest = false;
            for (float[] s : h.shares) if (s != null && s[s.length - 1] > .005f) rest = true;
            int cells = h.genres.size() + (rest ? 1 : 0);
            double ly = 208 + up + tall + 50, cw = 316.0 / Math.max(3, cells);
            for (int i = 0; i < cells; i++) {
                String g = i < h.genres.size() ? RecapCards.genre(c, h.genres.get(i)) : other;
                k.dot(32 + cw * i, ly - 6, 6, i < h.genres.size() ? COL[i] : COL[3]);
                double gs = cells > 3 ? 13.5 : 16;
                k.text(k.cut(g, gs, geo, cw - 22), 44 + cw * i, ly, gs, RecapInk.IVORY, geo, RecapInk.LEFT);
            }
            int at = (int) Math.round(m);
            String g = h.top.get(at), line = months[at] + "　" + (g == null ? none : RecapCards.genre(c, g) + " " + RecapUi.pct(h.topShare.get(at)));
            double y = Math.min(ly + 76, H - safeBottom - 30);
            k.text(line, 180, y, k.fit(line, 22, 15, geo, 316), g == null ? RecapInk.ICE : colour(g).equals(COL[3]) ? "#c3cee4" : colour(g), geo, RecapInk.CENTRE);
        }
    }

    /** The year's two biggest artists: their time added up month by month. */
    static final class Rivals extends Scene {
        private final RecapPersonal.Rivals v;
        private final String title;
        private final String[] months;
        private static final String[] TEAM = {"#ffc05e", "#6de4f9"};
        private final int slots;

        Rivals(Context c, RecapPersonal.Rivals v, String title, String[] months) {
            super(c);
            this.v = v; this.title = title; this.months = months;
            slots = Math.max(12, months.length);
            ms = RecapRules.rivalsMs;
            int n = v.sumA.length - 1;
            spoken = title + ". " + v.a.name + " " + RecapCards.hours(c, v.sumA[n]) + ". " + v.b.name + " " + RecapCards.hours(c, v.sumB[n]) + ". " + lead(n);
        }

        private String lead(int m) { return lead(m, v.sumA[m] > v.sumB[m] ? v.a.name : v.b.name); }

        private String lead(int m, String name) {
            long d = v.sumA[m] - v.sumB[m];
            String mo = months[Math.max(0, m - 1)];
            return Math.abs(d) < 60_000L ? s(R.string.rcs_rivals_tie, mo) : s(R.string.rcs_rivals_lead, mo, name, RecapCards.apart(c, v.sumA[m], v.sumB[m]));
        }

        @Override void paint(RecapInk k, int i) { k.fade(0, 0, 360, H, "#231338", "#251844", "#090f28"); }

        @Override void frame(RecapInk k, double t, double u) {
            layer(k, 0);
            k.text(title, 180, 99 + up, k.fit(title, 24, 16, round, 300), "#ffebc8", round, RecapInk.CENTRE);
            int n = v.sumA.length - 1;
            double m = RecapInk.cl(u / .83) * n;
            int j = (int) Math.floor(m), said = Math.max(1, (int) Math.ceil(m - 1e-6));
            long[][] sums = {v.sumA, v.sumB};
            RecapStats.Rank[] who = {v.a, v.b};
            double tall = 240 + Math.min(60, extra * .28), foot = 267 + up + tall, max = Math.max(1, Math.max(v.sumA[n], v.sumB[n]));
            for (int i = 0; i < 2; i++) {
                double size = k.fit(who[i].name, 22, 14, geo, 138);
                k.text(k.cut(who[i].name, size, geo, 138), 95 + i * 170, 161 + up, size, TEAM[i], geo, RecapInk.CENTRE);
                String h = RecapCards.hours(c, sums[i][said]);
                k.text(h, 95 + i * 170, 211 + up, k.fit(h, 32, 20, round, 140), RecapInk.IVORY, round, RecapInk.CENTRE);
            }
            k.text("VS", 180, 187 + up, 15, "#c7acd6", geo, RecapInk.CENTRE);
            for (int i = 0; i < 5; i++) for (int x = 30; x < 330; x += 8) k.rect(x, 267 + up + i * tall / 4, 3, 1, "#f1deff33");
            k.round(true);
            double step = 300.0 / slots;
            for (int i = 1; i >= 0; i--) {
                Path p = new Path();
                p.moveTo(30, (float) foot);
                for (int q = 1; q <= j; q++) p.lineTo((float) (30 + q * step), (float) (foot - sums[i][q] / max * tall * .97));
                double now = j >= n ? sums[i][n] : sums[i][j] + (sums[i][j + 1] - sums[i][j]) * (m - j), hx = 30 + m * step, hy = foot - now / max * tall * .97;
                p.lineTo((float) hx, (float) hy);
                k.line(p, TEAM[i], 4);
                k.dot(hx, hy, 8, "#15122d"); k.dot(hx, hy, 6.4, TEAM[i]);
            }
            k.round(false);
            int[] show = {1, 4, 8, 12};
            for (int q : show) k.text(RecapCards.month(q), 30 + q * step - (q == 12 ? 9 : 0), foot + 26, 13, "#dbd3ea", geo, RecapInk.CENTRE);
            String l = lead(said), name = v.sumA[said] > v.sumB[said] ? v.a.name : v.b.name;
            for (int max2 = 200; max2 >= 60 && k.width(l, 13, geo, 0) > 324; max2 -= 20) l = lead(said, k.cut(name, 13, geo, max2));
            k.text(l, 180, Math.min(foot + 87, H - safeBottom - 30), k.fit(l, 17, 12, geo, 324), RecapInk.GOLD, geo, RecapInk.CENTRE);
        }
    }

    // ------------------------------------------------------------------ listening habits

    /** An animated tear-off calendar, using the same type, paper grain and drawing units as the other cards. */
    static final class PeakDay extends Scene {
        private final String label, month, day, duration;

        PeakDay(Context c, long when, String duration) {
            super(c);
            label = s(R.string.rcs_peak_day);
            month = RecapCards.month(RecapPersonal.monthOf(when));
            day = String.valueOf(RecapStats.cal(when).get(java.util.Calendar.DAY_OF_MONTH));
            this.duration = duration;
            spoken = label + ". " + RecapCards.date(when) + ". " + duration;
            ink = closeInk = RecapInk.color("#492338");
            paper = 0xFFF6D9C6;
        }

        @Override void paint(RecapInk k, int i) {
            k.fade(0, 0, 360, H, "#f8d6cc", "#fff0d8", "#ffb880");
            k.seed(3.5);
            for (int j = 0; j < 42; j++) k.dot(k.rnd() * 360, k.rnd() * H, 1 + k.rnd(), "#ce635735");
        }

        @Override void frame(RecapInk k, double t, double u) {
            layer(k, 0);
            double center = (safeTop + H - safeBottom) / 2;
            k.save().move(180, center).scale(Math.min(1, (H - safeTop - safeBottom) / 435));
            k.text(label, 0, -180, k.fit(label, 19, 12, geo, 308), "#492338", geo, RecapInk.CENTRE);
            k.save().move(0, -10 + 24 * (1 - RecapInk.ease(t * 2))).rot(-5 + 2 * Math.sin(t * 1.5));
            k.rect(-108, -112, 232, 252, "#64233928", 17);
            for (int j = 3; j >= 0; --j) k.rect(-116, -125 + 4 * j, 232, 242, j == 0 ? "#fffaf0" : "#e8ba9c", 14);
            k.rect(-116, -125, 232, 63, "#b43642", 14);
            k.rect(-116, -78, 232, 16, "#b43642");
            for (int j = -3; j <= 3; j++) k.rect(j * 27 - 3, -136, 6, 24, "#42263a", 3);
            k.text(month, 0, -80, k.fit(month, 25, 16, geo, 198), RecapInk.IVORY, geo, RecapInk.CENTRE);
            k.text(day, 0, 81, 129, "#41253c", heavy, RecapInk.CENTRE);
            k.restore();
            k.star(-131, 63, 15 + 4 * Math.sin(t * 3), "#ba4653");
            k.star(122, -102, 23 + 6 * Math.cos(t * 3), "#ff952a");
            k.text(duration, 0, 193, k.fit(duration, 40, 20, round, 308), "#492338", round, RecapInk.CENTRE);
            k.restore();
        }
    }


    /** The hour with the most listening, on a dial of 24 hours. */
    static final class Clock extends Scene {
        private final int hour;
        private final String label, value;

        Clock(Context c, int hour, String label, String value) { super(c); this.hour = hour; this.label = label; this.value = value; spoken = label + ". " + value; }

        private float art() { return Math.max(up, extra * .3f); }

        @Override void paint(RecapInk k, int i) {
            night(k, H, "#405392", 7.3);
            k.save().move(0, extra);
            k.path("M-2 516L74 459 134 498 231 435 363 514V642H-2", "#6983b3");
            k.path("M186 464L231 435 296 474 248 460 233 465 219 453Z M31 492L74 459 110 482 71 473 56 487 53 481Z", "#d8e6ff");
            k.path("M-2 479Q117 562 363 508V642H-2", "#263e71");
            for (int j = 0; j < 32; j++) k.tree(j * 12, 556 + Math.sin(j * .12) * 27, .3 + k.rnd() * .64, RecapInk.NAVY);
            k.path("M-2 534Q83 562 364 545V642H-2Z", "#d0def2"); k.path("M0 609Q233 521 365 570V642H0Z", "#92aee1");
            k.tree(25, 606, 1.65, RecapInk.NAVY); k.tree(333, 621, 1.2, RecapInk.NAVY);
            k.restore();
        }

        @Override void frame(RecapInk k, double t, double u) {
            layer(k, 0);
            float d = art();
            k.save().move(180, 262 + d).scale(.72);
            k.ring(0, 0, 178, "#fff4d438", 1); k.ring(0, 0, 159, "#fff4d42a", 1);
            for (int i = 0; i < 96; i++) { k.save().rot(i * 3.75); k.line(i % 4 != 0 ? "M0 -154v5" : "M0 -154v13", i == hour * 4 ? RecapInk.GOLD : "#e7efffa3", i % 4 != 0 ? 1 : 2); k.restore(); }
            double a = hour * 15.0;
            if (a > 180) a -= 360;
            k.save().rot(a * RecapInk.ease(t / 1.4)); k.line("M0 0V-117", RecapInk.GOLD, 2.6); k.glow(0, -119, 34, "#ffda8e66", "#ffda8e00"); k.dot(0, -119, 13, RecapInk.GOLD); k.restore();
            k.dot(0, 0, 5, RecapInk.IVORY);
            for (int i = 0; i < 24; i += 6) k.text(String.valueOf(i), 128 * Math.sin(i * Math.PI / 12), -128 * Math.cos(i * Math.PI / 12) + 5, 14, RecapInk.IVORY, geo, RecapInk.CENTRE);
            k.restore();
            double y = d + 22;
            k.text(label, 180, 84 + d, k.fit(label, 16, 12, geo, 320), RecapInk.ICE, geo, RecapInk.CENTRE);
            k.text(value, 180, 120 + d, k.fit(value, 32, 22, round, 312), RecapInk.GOLD, round, RecapInk.CENTRE);
        }
    }

    /** Days in a row, one star each. */
    static final class Streak extends Scene {
        private final int days;
        private final String label, value;

        Streak(Context c, int days, String label, String value) { super(c); this.days = days; this.label = label; this.value = value; spoken = label + ". " + value; }

        @Override void paint(RecapInk k, int i) { night(k, H, "#46447e", 8.1); }

        @Override void frame(RecapInk k, double t, double u) {
            layer(k, 0);
            double d = extra * .42 + 6;
            k.text(label, 180, 153 + d, k.fit(label, 16, 12, geo, 320), RecapInk.IVORY, geo, RecapInk.CENTRE);
            k.text(value, 180, 219 + d, k.fit(value, 48, 28, round, 312), RecapInk.GOLD, round, RecapInk.CENTRE);
            int show = Math.min(days, 70), cols = show <= 28 ? 7 : 10, rows = (show + cols - 1) / cols;
            double gap = cols == 7 ? 38 : 28;
            for (int i = 0; i < show; i++) {
                float a = RecapInk.ease(t * 2.2 - i * 3.2 / show);
                if (a <= 0) continue;
                double x = 180 + (i % cols - (cols - 1) / 2.0) * gap, y = 294 + d + i / cols * (gap + 1);
                k.alpha = a;
                if (i == show - 1) k.star(x, y, 15 + Math.sin(t * 3), RecapInk.IVORY); else k.dot(x, y, cols == 7 ? 9 : 6.5, RecapInk.GOLD);
            }
            k.alpha = 1f;
        }
    }

    /** A song that came back after a long time. */
    static final class Again extends Scene {
        private final String label, value, song;

        Again(Context c, String label, String value, String song) { super(c); this.label = label; this.value = value; this.song = song; spoken = label + ". " + value + ". " + song; }

        @Override int layers() { return 2; }

        @Override RectF area(int i) { return i == 0 ? null : new RectF(-100, -100, 100, 100); }

        private float art() { return Math.max(extra * .4f, up * .7f); }

        @Override void paint(RecapInk k, int i) {
            if (i == 0) {
                night(k, H, "#535295", 6.2);
                for (int j = 0; j < 10; j++) k.ring(180, 222 + art(), 107 + j * 13, "#d3e2ff40", 1);
                return;
            }
            k.dot(0, 0, 99, "#14192b");
            for (int j = 0; j < 20; j++) k.ring(0, 0, 35 + j * 3.2, "#ffffff32", j % 4 != 0 ? .38 : .86);
            k.path("M0 0L-95 -27Q-90 -52 -64 -76ZM0 0L95 27Q90 52 64 76Z", "#ffffff13");
            k.dot(0, 0, 32, RecapInk.LILA); k.dot(0, 0, 5, RecapInk.NAVY); k.star(19, 0, 7, RecapInk.IVORY);
        }

        @Override void frame(RecapInk k, double t, double u) {
            layer(k, 0);
            float d = art();
            k.save().move(180, 222 + d).rot(28 * t); layer(k, 1); k.restore();
            k.star(275, 145 + d, 17, RecapInk.IVORY); k.star(62, 280 + d, 10, RecapInk.GOLD);
            double y = Math.min(Math.max(low, d), H - safeBottom - 548);
            k.text(label, 180, 405 + y, k.fit(label, 16, 12, geo, 320), RecapInk.ICE, geo, RecapInk.CENTRE);
            k.text(value, 180, 471 + y, k.fit(value, 44, 26, round, 312), RecapInk.GOLD, round, RecapInk.CENTRE);
            String[] two = lines(k, song, 19, geo, 312);
            for (int i = 0; i < two.length; i++) k.text(two[i], 180, 527 + y + i * 25 - (two.length - 1) * 6, 19, RecapInk.IVORY, geo, RecapInk.CENTRE);
        }
    }
}
