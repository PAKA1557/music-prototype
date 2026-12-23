package com.oneuibook.prism;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Four distinct visual themes for {@link RecapStory}, chosen at random on each open (never repeating twice in a row)
 * and switchable on the spot:
 * <ul>
 *   <li>{@link #NEON}: High-density YouTube-Recap thermal aurora, sweeping sonar rings, glowing kinetic typography &amp; HUD cards.</li>
 *   <li>{@link #WRAPPED}: Bold per-slide color blocks, halftones, hard-shadow stickers, kinetic marquee (Spotify Wrapped mood).</li>
 *   <li>{@link #SCRAPBOOK}: Fanned photo cards, modular bento grid, arch portraits, 4-cut photobooth (YouTube Music mood).</li>
 *   <li>{@link #VINYL}: Spinning LP vinyl, sliding record sleeve, studio VU meter, thermal receipt (NowAndThen original).</li>
 * </ul>
 */
final class RecapThemes {
    private RecapThemes() {}

    static final int NEON = 0;
    /** Alias kept for existing test references; Apple Music Replay aesthetic is retired in favor of {@link #NEON}. */
    static final int REPLAY = NEON;
    static final int WRAPPED = 1;
    static final int SCRAPBOOK = 2;
    static final int VINYL = 3;
    static final int COUNT = 4;

    /** Test seam: pin a specific theme (0..3), or -1 for normal random selection. */
    static int forcedTheme = -1;
    private static int lastTheme = -1;

    static final int INK = 0xFF111111;
    static final int CREAM = 0xFFF4EFE4;
    static final int LIME = 0xFFC8FF2E;
    static final int CORAL = 0xFFFF4D2E;
    static final int PINK = 0xFFFF3B8B;
    static final int VIOLET = 0xFF4F3BFF;
    static final int YELLOW = 0xFFFFE600;
    static final int SKY = 0xFF38BDF8;
    static final int MINT = 0xFF22C55E;
    static final int AMBER = 0xFFF5B841;
    static final int TERRA = 0xFFE85D3F;
    static final int VINYL_BG = 0xFF171411;
    static final int VINYL_TEXT = 0xFFF5EFE6;

    // Luminous display accents (YouTube Music Recap thermal/sonar inspired + vibrant slide highlights)
    static final int NEON_LIME = 0xFFDCF888;
    static final int PERIWINKLE = 0xFFA6A6FF;
    static final int PEACH = 0xFFFFAD87;
    static final int ICE_SKY = 0xFF7DD3FC;
    static final int HOT_ROSE = 0xFFFF88B8;
    static final int GOLD_CREAM = 0xFFFDE68A;
    static final int EMERALD = 0xFF6EE7B7;

    // ------------------------------------------------------------------ bundled Korean display fonts & glow

    private static Typeface tfChunky, tfHeavy, tfGeo, tfRound, tfSerif;

    private static Typeface loadFont(Context c, int resId, Typeface fallback) {
        if (c == null) return fallback;
        try {
            Typeface t = c.getResources().getFont(resId);
            return t != null ? t : fallback;
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    /** Sharp neo-grotesque black display (GothicA1-Black) — crisp high-impact numerals & Neon titles. */
    static Typeface fontChunky(Context c) {
        if (tfChunky == null) tfChunky = loadFont(c, R.font.recap_chunky, Ui.heavy);
        return tfChunky;
    }

    /** Ultra-black poster display (BlackHanSans) — bold sharp headlines & big stats. */
    static Typeface fontHeavy(Context c) {
        if (tfHeavy == null) tfHeavy = loadFont(c, R.font.recap_heavy, Ui.heavy);
        return tfHeavy;
    }

    /** Technical geometric display (IBMPlexSansKR-Bold) — crisp Swiss-grid typography for Wrapped & data tags. */
    static Typeface fontGeo(Context c) {
        if (tfGeo == null) tfGeo = loadFont(c, R.font.recap_geo, Ui.heavy);
        return tfGeo;
    }

    /** High-contrast editorial display serif (NanumMyeongjo-ExtraBold) — sharp magazine typography for Scrapbook. */
    static Typeface fontRound(Context c) {
        if (tfRound == null) tfRound = loadFont(c, R.font.recap_round, Ui.bold);
        return tfRound;
    }

    /** Refined Korean editorial serif (SongMyung) — analog album liner & Vinyl typography. */
    static Typeface fontSerif(Context c) {
        if (tfSerif == null) tfSerif = loadFont(c, R.font.recap_serif, Typeface.SERIF);
        return tfSerif;
    }

    /** Theme-signature headline typeface. */
    static Typeface titleFont(Context c, int theme) {
        switch (theme) {
            case WRAPPED: return fontGeo(c);
            case SCRAPBOOK: return fontRound(c);
            case VINYL: return fontSerif(c);
            default: return fontHeavy(c);
        }
    }

    /** Applies a vivid color plus soft luminous halo glow (matching thermal/sonar display numerals). */
    static TextView glow(TextView tv, int color, float radiusDp) {
        tv.setTextColor(color);
        tv.setShadowLayer(Ui.dpf(radiusDp), 0f, 0f, Ui.alpha(color, 0.72f));
        return tv;
    }

    /** Picks a random theme different from the previous open (or {@link #forcedTheme} in tests). */
    static int pickTheme() {
        if (forcedTheme >= 0 && forcedTheme < COUNT) return forcedTheme;
        int t = ThreadLocalRandom.current().nextInt(COUNT);
        if (t == lastTheme) t = (t + 1 + ThreadLocalRandom.current().nextInt(COUNT - 1)) % COUNT;
        lastTheme = t;
        return t;
    }

    /** Short badge name for debugging / accessibility. */
    static String code(int theme) {
        switch (theme) {
            case WRAPPED: return "wrapped";
            case SCRAPBOOK: return "scrapbook";
            case VINYL: return "vinyl";
            default: return "neon";
        }
    }

    // ------------------------------------------------------------------ background specs & animated backdrop

    static final class BgSpec {
        final int style;     // 0 none (use aura), 1 wrapped, 2 scrapbook, 3 vinyl, 4 thermal, 5 sonar, 6 kinetic
        final int variant;   // palette/pattern index
        final String watermark;
        final boolean darkInk;

        BgSpec(int style, int variant, String watermark, boolean darkInk) {
            this.style = style;
            this.variant = variant;
            this.watermark = watermark;
            this.darkInk = darkInk;
        }
    }

    static BgSpec wrappedBg(int variant, String watermark) {
        // variants: 0 lime(darkInk), 1 coral(darkInk), 2 violet(light), 3 paper(darkInk), 4 ink(light), 5 yellow(darkInk)
        boolean darkInk = variant == 0 || variant == 1 || variant == 3 || variant == 5;
        return new BgSpec(1, variant, watermark, darkInk);
    }

    static BgSpec scrapbookBg(int variant) { return new BgSpec(2, variant, null, false); }
    static BgSpec vinylBg(int variant) { return new BgSpec(3, variant, null, false); }
    /** Dark grainy canvas with iridescent top/bottom thermal aurora plumes + contour rings. */
    static BgSpec thermalBg(int variant) { return new BgSpec(4, variant, null, false); }
    /** Dark grainy canvas with sweeping concentric sonar waves + telemetry ticks. */
    static BgSpec sonarBg(int variant) { return new BgSpec(5, variant, null, false); }
    /** Obsidian kinetic-typography poster canvas with scrolling diagonal ghost bands + neon crosshairs. */
    static BgSpec kineticBg(int variant, String word) { return new BgSpec(6, variant, word, false); }

    /**
     * Full-bleed themed backdrop placed directly over {@link RecapAura}. Smoothly fades out when entering the Blue
     * Hole so {@link RecapAura} takes over seamlessly.
     */
    static final class Backdrop extends View {
        private BgSpec spec;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF oval = new RectF();
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        Backdrop(Context c) {
            super(c);
            setAlpha(0f);
            tp.setTypeface(fontGeo(c));
        }

        void show(BgSpec next, boolean immediate) {
            if (next == null || next.style == 0) {
                animate().cancel();
                if (immediate) { setAlpha(0f); spec = null; }
                else animate().alpha(0f).setDuration(600).setInterpolator(Ui.DECEL).withEndAction(() -> {
                    if (getAlpha() < 0.02f) spec = null;
                }).start();
                return;
            }
            spec = next;
            invalidate();
            animate().cancel();
            if (immediate) setAlpha(1f);
            else animate().alpha(1f).setDuration(420).setInterpolator(Ui.DECEL).start();
        }

        @Override protected void onDraw(Canvas cv) {
            BgSpec s = spec;
            if (s == null || s.style == 0) return;
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float t = (at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born) / 1000f;
            if (s.style == 1) drawWrapped(cv, w, h, t, s.variant, s.watermark);
            else if (s.style == 2) drawScrapbook(cv, w, h, t, s.variant);
            else if (s.style == 3) drawVinyl(cv, w, h, t, s.variant);
            else if (s.style == 4) drawThermal(cv, w, h, t, s.variant);
            else if (s.style == 5) drawSonar(cv, w, h, t, s.variant);
            else if (s.style == 6) drawKinetic(cv, w, h, t, s.variant, s.watermark);
            if (at < 0 && getAlpha() > 0.01f) postInvalidateDelayed(33);
        }

        private void drawWrapped(Canvas cv, float w, float h, float t, int v, String wm) {
            int pat = Math.abs(v) % 6;
            float drift = (float) Math.sin(t * 0.55f) * Ui.dpf(10);
            float drift2 = (float) Math.cos(t * 0.45f) * Ui.dpf(12);
            p.setShader(null);
            boolean darkDots = pat == 0 || pat == 1 || pat == 3 || pat == 5;

            if (pat == 0) {
                // Kinetic checkerboard corners + bold magenta diagonal slash on acid lime
                cv.drawColor(LIME);
                p.setStyle(Paint.Style.FILL);
                p.setColor(PINK);
                path.reset();
                path.moveTo(-20, h * 0.72f + drift * 0.4f);
                path.lineTo(w + 20, h * 0.50f - drift * 0.3f);
                path.lineTo(w + 20, h * 0.64f - drift * 0.3f);
                path.lineTo(-20, h * 0.86f + drift * 0.4f);
                path.close();
                cv.drawPath(path, p);
                float sq = Ui.dpf(26);
                p.setColor(0x22111111);
                for (int r = 0; r < 5; r++) {
                    for (int c = 0; c < 5; c++) {
                        if ((r + c) % 2 == 0) {
                            cv.drawRect(w - (c + 1) * sq, r * sq, w - c * sq, (r + 1) * sq, p);
                            cv.drawRect(c * sq, h - (r + 1) * sq, (c + 1) * sq, h - r * sq, p);
                        }
                    }
                }
            } else if (pat == 1) {
                // Warm coral with bold geometric wedge + giant watermark typography
                cv.drawColor(CORAL);
                p.setStyle(Paint.Style.FILL);
                p.setColor(YELLOW);
                path.reset();
                path.moveTo(w * 0.58f + drift, 0);
                path.lineTo(w, 0);
                path.lineTo(w, h * 0.34f + drift2);
                path.close();
                cv.drawPath(path, p);
                p.setColor(0xFFFF2E7A);
                path.reset();
                path.moveTo(0, h * 0.76f - drift);
                path.lineTo(w * 0.48f, h);
                path.lineTo(0, h);
                path.close();
                cv.drawPath(path, p);
            } else if (pat == 2) {
                // Electric violet with crisp off-center concentric op-art target rings
                cv.drawColor(VIOLET);
                p.setStyle(Paint.Style.STROKE);
                float cx = w * 0.86f + drift * 0.6f, cy = h * 0.22f + drift2 * 0.5f;
                for (int i = 1; i <= 7; i++) {
                    p.setStrokeWidth(Ui.dpf(i % 2 == 0 ? 10f : 3f));
                    p.setColor(i % 2 == 0 ? 0x33FF3B8B : 0x3300E5FF);
                    cv.drawCircle(cx, cy, w * (0.14f * i), p);
                }
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x28C8FF2E);
                cv.drawCircle(w * 0.08f - drift, h * 0.90f, w * 0.28f, p);
            } else if (pat == 3) {
                // Swiss editorial cream with crisp graph-paper grid & coral top band
                cv.drawColor(CREAM);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(0.8f));
                p.setColor(0x16111111);
                float cell = Ui.dpf(34);
                for (float x = cell; x < w; x += cell) cv.drawLine(x, 0, x, h, p);
                for (float y = cell; y < h; y += cell) cv.drawLine(0, y, w, y, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(CORAL);
                cv.drawRect(0, h * 0.88f, w, h, p);
                p.setColor(VIOLET);
                cv.drawRect(w * 0.68f, h * 0.88f, w, h, p);
            } else if (pat == 4) {
                // Deep obsidian with angled neon cyber-ribbons
                cv.drawColor(0xFF0E0E16);
                p.setStyle(Paint.Style.STROKE);
                int[] cols = {0x44C8FF2E, 0x44FF3B8B, 0x4438BDF8};
                for (int i = 0; i < 6; i++) {
                    p.setStrokeWidth(Ui.dpf(i % 2 == 0 ? 18f : 4f));
                    p.setColor(cols[i % cols.length]);
                    float y = h * (0.12f + i * 0.16f) + (i % 2 == 0 ? drift : -drift);
                    cv.drawLine(-40, y + h * 0.10f, w + 40, y - h * 0.10f, p);
                }
            } else {
                // Acid yellow with bold stepped zig-zag color waves top & bottom
                cv.drawColor(YELLOW);
                p.setStyle(Paint.Style.FILL);
                p.setColor(CORAL);
                path.reset();
                path.moveTo(0, 0);
                path.lineTo(w, 0);
                int segs = 6;
                float sw = w / segs;
                for (int i = segs; i >= 0; i--) {
                    float yy = h * (i % 2 == 0 ? 0.15f : 0.09f) + drift * 0.35f;
                    path.lineTo(i * sw, yy);
                }
                path.close();
                cv.drawPath(path, p);
                p.setColor(0xFF16A34A);
                path.reset();
                path.moveTo(0, h);
                for (int i = 0; i <= segs; i++) {
                    float yy = h * (i % 2 == 0 ? 0.86f : 0.92f) - drift * 0.35f;
                    path.lineTo(i * sw, yy);
                }
                path.lineTo(w, h);
                path.close();
                cv.drawPath(path, p);
            }

            // Giant repeating background watermark text (e.g. total minutes)
            if (wm != null && !wm.isEmpty()) {
                tp.setTextSize(w * 0.28f);
                tp.setColor(darkDots ? 0x16000000 : 0x16FFFFFF);
                tp.setLetterSpacing(-0.04f);
                float lineH = w * 0.25f;
                float startY = h * 0.24f;
                for (int r = 0; r < 5; r++) {
                    float sx = (r % 2 == 0 ? -w * 0.05f : -w * 0.18f) + (float) Math.sin(t * 0.3 + r) * Ui.dpf(8);
                    cv.drawText(wm + "  " + wm, sx, startY + r * lineH, tp);
                }
            }
        }

        private void drawScrapbook(Canvas cv, float w, float h, float t, int v) {
            int pat = Math.abs(v) % 4;
            int[][] grads = {
                    {0xFF1D1333, 0xFF331546, 0xFF111827},   // plum dusk
                    {0xFF0E182E, 0xFF1D245A, 0xFF0B1120},   // midnight notebook
                    {0xFF2B1228, 0xFF441838, 0xFF111426},   // velvet paper-cut
                    {0xFF0D2426, 0xFF153746, 0xFF0D1422},   // forest film-strip
            };
            int[] g = grads[pat];
            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 0, w * 0.4f, h, g, new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, w, h, p);

            if (pat == 0) {
                float rx = w * (0.82f + 0.06f * (float) Math.sin(t * 0.35f));
                float ry = h * (0.18f + 0.04f * (float) Math.cos(t * 0.28f));
                drawGlow(cv, 0xFFEC4899, rx, ry, w * 0.65f, 0.38f);
                drawGlow(cv, 0xFF38BDF8, w * 0.15f, h * 0.85f, w * 0.62f, 0.28f);
            } else if (pat == 1) {
                drawGlow(cv, 0xFF38BDF8, w * 0.5f, h * 0.22f, w * 0.72f, 0.25f);
                // Delicate bullet-journal dot grid
                p.setShader(null);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x1EFFFFFF);
                float step = Ui.dpf(22);
                for (float y = step; y < h; y += step) {
                    for (float x = step; x < w; x += step) cv.drawCircle(x, y, Ui.dpf(1.2f), p);
                }
            } else if (pat == 2) {
                // Overlapping translucent paper-cut arcs
                drawGlow(cv, 0xFFF43F5E, w * 0.85f, h * 0.78f, w * 0.68f, 0.32f);
                p.setShader(null);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x12FFFFFF);
                cv.drawCircle(w * 0.12f, h * 0.20f, w * 0.48f, p);
                p.setColor(0x10F59E0B);
                cv.drawCircle(w * 0.92f, h * 0.76f, w * 0.54f, p);
            } else {
                // Vintage 35mm film-strip sprocket perforations on both edges
                drawGlow(cv, 0xFF34D399, w * 0.22f, h * 0.24f, w * 0.68f, 0.26f);
                p.setShader(null);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x1EFFFFFF);
                float pw = Ui.dpf(8), ph = Ui.dpf(14), gap = Ui.dpf(26);
                float off = (t * Ui.dpf(10)) % gap;
                for (float y = -gap + off; y < h + gap; y += gap) {
                    cv.drawRoundRect(Ui.dpf(6), y, Ui.dpf(6) + pw, y + ph, Ui.dpf(2), Ui.dpf(2), p);
                    cv.drawRoundRect(w - Ui.dpf(6) - pw, y, w - Ui.dpf(6), y + ph, Ui.dpf(2), Ui.dpf(2), p);
                }
            }
            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setShader(RecapAura.grain());
            cv.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }

        private void drawVinyl(Canvas cv, float w, float h, float t, int v) {
            int pat = Math.abs(v) % 3;
            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 0, 0, h, new int[]{0xFF1F1A15, VINYL_BG, 0xFF0D0B09},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, w, h, p);
            if (pat == 0) {
                drawGlow(cv, AMBER, w * 0.5f, h * 0.34f, w * 0.85f, 0.18f);
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(0.8f));
                p.setColor(0x12FFFFFF);
                for (int i = 0; i < 6; i++) cv.drawCircle(w * 0.92f, h * 0.18f, w * (0.28f + i * 0.09f), p);
            } else if (pat == 1) {
                // Studio oscilloscope grid + soft terracotta glow
                drawGlow(cv, TERRA, w * 0.25f, h * 0.65f, w * 0.85f, 0.16f);
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(0.7f));
                p.setColor(0x14F5B841);
                float step = Ui.dpf(32);
                for (float x = step; x < w; x += step) cv.drawLine(x, 0, x, h, p);
                for (float y = step; y < h; y += step) cv.drawLine(0, y, w, y, p);
            } else {
                // Warm sepia darkroom horizontal analog scanlines
                drawGlow(cv, AMBER, w * 0.78f, h * 0.22f, w * 0.72f, 0.16f);
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(0.7f));
                p.setColor(0x10F5EFE6);
                for (float y = Ui.dpf(6); y < h; y += Ui.dpf(6)) cv.drawLine(0, y, w, y, p);
            }
            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setShader(RecapAura.grain());
            cv.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }

        /** Dark grainy charcoal with iridescent multi-band thermal aurora plumes, contour arcs & telemetry marks. */
        private void drawThermal(Canvas cv, float w, float h, float t, int v) {
            cv.drawColor(0xFF0C0C12);
            int pat = Math.abs(v) % 3;
            int[][] sets = {
                    {0xFF00E5FF, 0xFFFF3DF0, 0xFF9BFF3D, 0xFFFF8A3D}, // cyan/magenta/lime/orange
                    {0xFF6366F1, 0xFFFF6B9D, 0xFFFFC145, 0xFF22D3EE}, // indigo/rose/amber/cyan
                    {0xFF10B981, 0xFF38BDF8, 0xFFC084FC, 0xFFF472B6}, // emerald/sky/lavender/pink
            };
            int[] cs = sets[pat];
            float dx = (float) Math.sin(t * 0.42f) * w * 0.08f;
            float dy = (float) Math.cos(t * 0.36f) * h * 0.03f;
            // Top & bottom iridescent thermal plumes
            drawGlow(cv, cs[0], w * 0.25f + dx, h * 0.05f + dy, w * 0.72f, 0.56f);
            drawGlow(cv, cs[1], w * 0.78f - dx, h * 0.11f - dy, w * 0.64f, 0.50f);
            drawGlow(cv, cs[2], w * 0.50f + dx * 0.5f, h * 0.17f, w * 0.46f, 0.34f);
            drawGlow(cv, cs[3], w * 0.76f - dx, h * 0.94f - dy, w * 0.72f, 0.56f);
            drawGlow(cv, cs[0], w * 0.20f + dx, h * 0.89f + dy, w * 0.62f, 0.46f);
            drawGlow(cv, cs[1], w * 0.52f - dx * 0.4f, h * 0.85f, w * 0.48f, 0.34f);
            // Crisp topographic thermal contour lines (adds deliberate graphic density!)
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(1.1f));
            for (int i = 0; i < 4; i++) {
                float rx = w * (0.36f + i * 0.16f);
                float ry = h * (0.08f + i * 0.045f);
                p.setColor(Ui.alpha(cs[i % cs.length], 0.24f - i * 0.04f));
                oval.set(w * 0.5f + dx * 0.4f - rx, h * 0.04f - ry, w * 0.5f + dx * 0.4f + rx, h * 0.04f + ry);
                cv.drawOval(oval, p);
                oval.set(w * 0.5f - dx * 0.4f - rx, h * 0.96f - ry, w * 0.5f - dx * 0.4f + rx, h * 0.96f + ry);
                cv.drawOval(oval, p);
            }
            // Subtle telemetry corner crosshairs & vertical side rails
            drawCrosshairs(cv, w, h, cs[2]);
            // Dark center contrast pocket so glowing chunky display numerals pop crisply
            drawGlow(cv, 0xFF0A0A10, w * 0.5f, h * 0.5f, w * 0.58f, 0.48f);
            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setShader(RecapAura.grain());
            cv.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }

        /** Dark grainy obsidian with sweeping concentric sonar/wave ribbons + pulse radar rings. */
        private void drawSonar(Canvas cv, float w, float h, float t, int v) {
            cv.drawColor(0xFF0E0D15);
            int pat = Math.abs(v) % 3;
            int[][] rings = {
                    {0xFF7B72F8, 0xFF9EA842, 0xFF5CE1E6}, // periwinkle/olive/cyan
                    {0xFF38BDF8, 0xFF818CF8, 0xFF34D399}, // ice-sky/indigo/mint
                    {0xFFFB7185, 0xFFC084FC, 0xFFF59E0B}, // rose/violet/amber
            };
            int[] cs = rings[pat];
            float pulse = (float) Math.sin(t * 0.55f) * Ui.dpf(12);
            drawGlow(cv, cs[0], w * 0.5f, h * 0.05f, w * 0.88f, 0.42f);
            drawGlow(cv, cs[1], w * 0.5f, h * 0.95f, w * 0.88f, 0.38f);

            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            // Layered wide translucent concentric arcs sweeping across top and bottom
            for (int i = 0; i < 6; i++) {
                float radX = w * (0.28f + i * 0.14f) + pulse * (i % 2 == 0 ? 1 : -0.6f);
                float radY = h * (0.06f + i * 0.048f);
                int col = cs[i % cs.length];
                p.setStrokeWidth(Ui.dpf(16f - i * 1.4f));
                p.setColor(Ui.alpha(col, 0.24f - i * 0.022f));
                oval.set(w * 0.5f - radX, h * 0.04f - radY, w * 0.5f + radX, h * 0.04f + radY);
                cv.drawOval(oval, p);
                oval.set(w * 0.5f - radX, h * 0.96f - radY, w * 0.5f + radX, h * 0.96f + radY);
                cv.drawOval(oval, p);
            }
            // Expanding crisp thin radar ripple around center
            float ripple = (t * 0.22f) % 1f;
            float rRad = w * (0.18f + ripple * 0.46f);
            p.setStrokeWidth(Ui.dpf(1.2f));
            p.setColor(Ui.alpha(cs[2], (1f - ripple) * 0.28f));
            cv.drawCircle(w * 0.5f, h * 0.5f, rRad, p);
            drawCrosshairs(cv, w, h, cs[2]);

            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setShader(RecapAura.grain());
            cv.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }

        /** Obsidian kinetic-typography canvas: angled scrolling ghost type bands + neon registration grid + corner flares. */
        private void drawKinetic(Canvas cv, float w, float h, float t, int v, String word) {
            cv.drawColor(0xFF0A0B12);
            int pat = Math.abs(v) % 3;
            int[][] pals = {
                    {0xFF00E5FF, 0xFFDCF888, 0xFFFF3DF0}, // cyber cyan / neon lime / hot magenta
                    {0xFFA6A6FF, 0xFFFF88B8, 0xFF38BDF8}, // periwinkle / hot rose / ice sky
                    {0xFF6EE7B7, 0xFF7DD3FC, 0xFFFDE68A}, // emerald / ice sky / gold cream
            };
            int[] cs = pals[pat];
            float drift = (float) Math.sin(t * 0.45f) * w * 0.06f;
            // Vivid asymmetric corner flares (no flat monotony)
            drawGlow(cv, cs[0], w * 0.14f + drift, h * 0.12f, w * 0.72f, 0.44f);
            drawGlow(cv, cs[2], w * 0.88f - drift, h * 0.86f, w * 0.74f, 0.44f);
            drawGlow(cv, cs[1], w * 0.82f, h * 0.20f, w * 0.44f, 0.22f);

            // Subtle architectural dot/line grid
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(0.75f));
            p.setColor(0x14FFFFFF);
            float cell = Ui.dpf(42);
            for (float x = cell; x < w; x += cell) cv.drawLine(x, 0, x, h, p);
            for (float y = cell; y < h; y += cell) cv.drawLine(0, y, w, y, p);

            // Giant diagonal scrolling kinetic ghost typography bands
            String label = (word == null || word.trim().isEmpty() ? "NOWANDTHEN" : word.trim()).toUpperCase(Locale.ROOT);
            String chunk = label + "  ✦  ";
            cv.save();
            cv.rotate(-10f, w * 0.5f, h * 0.5f);
            tp.setTextSize(w * 0.20f);
            tp.setLetterSpacing(-0.02f);
            float cw = Math.max(Ui.dpf(180), tp.measureText(chunk));
            float lineStep = w * 0.22f;
            for (int row = 0; row < 6; row++) {
                float dir = row % 2 == 0 ? 1f : -1f;
                float shift = ((t * Ui.dpf(26) * dir) % cw + cw) % cw;
                float y = h * 0.10f + row * lineStep;
                tp.setStyle(row % 2 == 0 ? Paint.Style.FILL : Paint.Style.STROKE);
                tp.setStrokeWidth(Ui.dpf(1.2f));
                tp.setColor(row % 2 == 0 ? Ui.alpha(cs[row % cs.length], 0.085f) : Ui.alpha(0xFFFFFFFF, 0.095f));
                for (float x = -cw * 1.5f + shift; x < w + cw * 1.5f; x += cw) {
                    cv.drawText(chunk, x, y, tp);
                }
            }
            tp.setStyle(Paint.Style.FILL);
            cv.restore();

            drawCrosshairs(cv, w, h, cs[1]);
            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setShader(RecapAura.grain());
            cv.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }

        private void drawCrosshairs(Canvas cv, float w, float h, int accent) {
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(1.1f));
            p.setColor(Ui.alpha(accent, 0.34f));
            float m = Ui.dpf(22), arm = Ui.dpf(6);
            float[][] pts = {{m, h * 0.24f}, {w - m, h * 0.24f}, {m, h * 0.78f}, {w - m, h * 0.78f}};
            for (float[] pt : pts) {
                cv.drawLine(pt[0] - arm, pt[1], pt[0] + arm, pt[1], p);
                cv.drawLine(pt[0], pt[1] - arm, pt[0], pt[1] + arm, p);
            }
        }

        private void drawGlow(Canvas cv, int col, float x, float y, float r, float a) {
            int rgb = col & 0xFFFFFF;
            int[] cs = {(Math.round(255 * a) << 24) | rgb, (Math.round(255 * a * 0.35f) << 24) | rgb, rgb};
            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new RadialGradient(x, y, r, cs, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(x, y, r, p);
            p.setShader(null);
        }
    }

    // ------------------------------------------------------------------ shared helpers

    /** Hard-bordered graphic box with crisp solid offset drop shadow (Spotify Wrapped signature). */
    static LinearLayout hardCard(Context c, int bgColor, int shadowColor, int borderDp, int shadowDp, int radiusDp) {
        final int sh = Ui.dp(shadowDp);
        final float bd = Ui.dpf(borderDp);
        final float rad = Ui.dpf(radiusDp);
        LinearLayout box = new LinearLayout(c) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF r = new RectF();
            { setWillNotDraw(false); }
            @Override protected void onDraw(Canvas cv) {
                float w = getWidth() - sh, h = getHeight() - sh;
                if (w <= 0 || h <= 0) return;
                p.setStyle(Paint.Style.FILL);
                p.setColor(shadowColor);
                r.set(sh, sh, w + sh, h + sh);
                cv.drawRoundRect(r, rad, rad, p);
                p.setColor(bgColor);
                r.set(0, 0, w, h);
                cv.drawRoundRect(r, rad, rad, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(bd);
                p.setColor(INK);
                float half = bd * 0.5f;
                r.inset(half, half);
                cv.drawRoundRect(r, Math.max(0, rad - half), Math.max(0, rad - half), p);
            }
        };
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(16), Ui.dp(14), Ui.dp(16) + sh, Ui.dp(14) + sh);
        return box;
    }

    /** Crisp tilted sticker badge (Wrapped). */
    static View stickerBadge(Context c, String text, int bg, int fg, float rotDeg) {
        LinearLayout b = hardCard(c, bg, INK, 2, 4, 4);
        b.setPadding(Ui.dp(12), Ui.dp(6), Ui.dp(12) + Ui.dp(4), Ui.dp(6) + Ui.dp(4));
        TextView tv = Ui.text(c, text, 12.5f, Ui.heavy, fg);
        tv.setLetterSpacing(0.03f);
        b.addView(tv);
        b.setRotation(rotDeg);
        b.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return b;
    }

    /** Vivid rounded pill tag (Scrapbook). */
    static TextView pillBadge(Context c, String text, int bg, int fg) {
        TextView tv = Ui.text(c, text, 12f, Ui.bold, fg);
        tv.setPadding(Ui.dp(13), Ui.dp(5), Ui.dp(13), Ui.dp(5));
        tv.setBackground(Ui.round(bg, 100));
        tv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return tv;
    }

    /** Monospace technical kicker (Vinyl). */
    static TextView monoLabel(Context c, String text, float sp, int color) {
        TextView tv = Ui.text(c, text, sp, Typeface.create(Typeface.MONOSPACE, Typeface.BOLD), color);
        tv.setLetterSpacing(0.12f);
        tv.setSingleLine(false);
        return tv;
    }

    /** Rounded gradient card (Scrapbook bento). */
    static LinearLayout bentoCard(Context c, int c1, int c2, int radiusDp) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{c1, c2});
        g.setCornerRadius(Ui.dpf(radiusDp));
        l.setBackground(g);
        l.setPadding(Ui.dp(16), Ui.dp(14), Ui.dp(16), Ui.dp(14));
        return l;
    }

    /** ArtView with a rich fallback gradient + initial so cards without network art still look designed. */
    static View coverOrTile(Context c, String url, String title, int sizePx, float radiusDp, boolean round, int fallbackIdx) {
        FrameLayout f = new FrameLayout(c);
        int[][] pals = {
                {0xFFE11D48, 0xFF311042}, {0xFF4F46E5, 0xFF0EA5E9}, {0xFF059669, 0xFF064E3B},
                {0xFFEA580C, 0xFF7C2D12}, {0xFF9333EA, 0xFF3B0764}, {0xFF0284C7, 0xFF1E1B4B}
        };
        int[] pal = pals[Math.abs(fallbackIdx) % pals.length];
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, pal);
        if (round) bg.setShape(GradientDrawable.OVAL);
        else bg.setCornerRadius(Ui.dpf(radiusDp));
        f.setBackground(bg);

        String ch = title != null && !title.isEmpty() ? title.substring(0, 1).toUpperCase(Locale.ROOT) : "♪";
        TextView init = Ui.text(c, ch, Math.max(16f, sizePx / Ui.density * 0.34f), Ui.heavy, 0x55FFFFFF);
        init.setGravity(Gravity.CENTER);
        f.addView(init, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (url != null && !url.isEmpty()) {
            Img.ArtView a = new Img.ArtView(c, round ? 0 : radiusDp);
            a.circle = round;
            a.setUrl(url);
            f.addView(a, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        f.setLayoutParams(new LinearLayout.LayoutParams(sizePx, sizePx));
        return f;
    }

    // ------------------------------------------------------------------ NEON custom views & HUD helpers

    /** Dark obsidian translucent HUD card with crisp neon accent rim (replaces bland Apple frosted glass). */
    static LinearLayout neonHudCard(Context c, int accentCol, int radiusDp) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0xC810121C);
        gd.setCornerRadius(Ui.dpf(radiusDp));
        gd.setStroke(Math.max(1, Ui.dp(1.2f)), Ui.alpha(accentCol, 0.58f));
        l.setBackground(gd);
        l.setPadding(Ui.dp(16), Ui.dp(13), Ui.dp(16), Ui.dp(13));
        return l;
    }

    /** Crisp glowing neon-outlined badge pill for Neon theme kickers & metadata. */
    static TextView neonPill(Context c, String text, int accentCol) {
        TextView tv = Ui.text(c, text, 12f, Ui.heavy, accentCol);
        tv.setLetterSpacing(0.06f);
        tv.setPadding(Ui.dp(13), Ui.dp(5), Ui.dp(13), Ui.dp(5));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Ui.alpha(accentCol, 0.14f));
        gd.setCornerRadius(Ui.dpf(100));
        gd.setStroke(Math.max(1, Ui.dp(1)), Ui.alpha(accentCol, 0.65f));
        tv.setBackground(gd);
        tv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return tv;
    }

    /** Animated neon equalizer strip with dual-hue spectrum bars inside a dark obsidian rimmed capsule. */
    static final class WaveStrip extends View {
        private static final int BARS = 28;
        private final float[] seeds = new float[BARS];
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long born = android.os.SystemClock.uptimeMillis();
        private final int accentA, accentB;
        long at = -1;

        WaveStrip(Context c) { this(c, NEON_LIME, ICE_SKY); }

        WaveStrip(Context c, int colA, int colB) {
            super(c);
            accentA = colA;
            accentB = colB;
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(0xBA0E1019);
            gd.setCornerRadius(Ui.dpf(18));
            gd.setStroke(Math.max(1, Ui.dp(1)), Ui.alpha(colA, 0.45f));
            setBackground(gd);
            for (int i = 0; i < BARS; i++) seeds[i] = 0.28f + 0.72f * (float) Math.abs(Math.sin(i * 0.72 + 0.5));
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float t = (at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born) / 1000f;
            float padX = Ui.dpf(16), padY = Ui.dpf(10);
            float usableW = w - padX * 2, maxH = h - padY * 2;
            float step = usableW / BARS;
            float bw = Math.max(Ui.dpf(2.6f), step * 0.46f);
            float cy = h / 2f;
            for (int i = 0; i < BARS; i++) {
                float wave = 0.42f + 0.58f * (float) Math.sin(t * 2.8f + i * 0.48f);
                float bh = Math.max(Ui.dpf(5), maxH * (0.24f + 0.76f * seeds[i] * wave));
                float x = padX + i * step + (step - bw) * 0.5f;
                p.setColor(i % 3 == 0 ? accentA : (i % 3 == 1 ? accentB : 0xCCFFFFFF));
                cv.drawRoundRect(x, cy - bh / 2f, x + bw, cy + bh / 2f, bw / 2f, bw / 2f, p);
            }
            if (at < 0) postInvalidateDelayed(33);
        }
    }

    /** Sleek neon glowing horizontal ticker strip (Neon opening / kinetic headers). */
    static final class KineticMarquee extends View {
        private final String chunk;
        private final int accent;
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        KineticMarquee(Context c, String label, int accentCol) {
            super(c);
            accent = accentCol;
            chunk = label.toUpperCase(Locale.ROOT) + "   ✦   SONAR EDITION   ✦   ";
            bg.setColor(0xC80D0F18);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(Ui.dpf(1));
            rim.setColor(Ui.alpha(accentCol, 0.55f));
            tp.setColor(accentCol);
            tp.setTypeface(fontGeo(c));
            tp.setTextSize(Ui.dpf(12f));
            tp.setLetterSpacing(0.14f);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            cv.drawRect(0, 0, w, h, bg);
            cv.drawLine(0, 0.5f, w, 0.5f, rim);
            cv.drawLine(0, h - 0.5f, w, h - 0.5f, rim);
            float cw = Math.max(Ui.dpf(150), tp.measureText(chunk));
            float t = (at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born) / 1000f;
            float off = (t * Ui.dpf(38)) % cw;
            float y = h * 0.67f;
            for (float x = -cw + (cw - off); x < w + cw; x += cw) cv.drawText(chunk, x, y, tp);
            if (at < 0) postInvalidateDelayed(33);
        }
    }

    /** Album/artist hero framed inside animated dual-hue neon sonar & spectrum halo rings. */
    static final class NeonSpectrumRing extends FrameLayout {
        private final int col1, col2;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        NeonSpectrumRing(Context c, String artUrl, String title, int artDp, boolean round, int c1, int c2) {
            super(c);
            col1 = c1;
            col2 = c2;
            setWillNotDraw(false);
            setClipChildren(false);
            int pad = Ui.dp(24);
            setPadding(pad, pad, pad, pad);
            View cov = coverOrTile(c, artUrl, title, Ui.dp(artDp), round ? artDp / 2f : 18f, round, 1);
            cov.setElevation(Ui.dpf(16));
            addView(cov, new LayoutParams(Ui.dp(artDp), Ui.dp(artDp), Gravity.CENTER));
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cx = w * 0.5f, cy = h * 0.5f;
            float baseR = Math.min(w, h) * 0.5f - Ui.dpf(18);
            float t = (at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born) / 1000f;
            // Outer soft radial glow
            p.setStyle(Paint.Style.FILL);
            int rgb1 = col1 & 0xFFFFFF;
            p.setShader(new RadialGradient(cx, cy, baseR + Ui.dpf(22),
                    new int[]{(0x55 << 24) | rgb1, (0x1A << 24) | rgb1, rgb1},
                    new float[]{0.55f, 0.82f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy, baseR + Ui.dpf(22), p);
            p.setShader(null);
            // Rotating dashed orbital ring + glowing audio ticks around perimeter
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(1.6f));
            p.setColor(Ui.alpha(col2, 0.72f));
            cv.drawCircle(cx, cy, baseR + Ui.dpf(7), p);
            int ticks = 36;
            p.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < ticks; i++) {
                double ang = (i / (double) ticks) * Math.PI * 2.0 + t * 0.35;
                float amp = 0.35f + 0.65f * (float) Math.abs(Math.sin(t * 2.6 + i * 0.55));
                float r0 = baseR + Ui.dpf(10);
                float r1 = r0 + Ui.dpf(3 + 8 * amp);
                p.setStrokeWidth(Ui.dpf(2.2f));
                p.setColor(Ui.alpha(i % 2 == 0 ? col1 : col2, 0.45f + 0.45f * amp));
                cv.drawLine(cx + (float) Math.cos(ang) * r0, cy + (float) Math.sin(ang) * r0,
                        cx + (float) Math.cos(ang) * r1, cy + (float) Math.sin(ang) * r1, p);
            }
            if (at < 0) postInvalidateDelayed(33);
        }
    }

    /** Tactile Neon leaderboard row with proportional glowing spectrum fill bar behind the track/artist info. */
    static View neonRankRow(Context c, int idx, RecapStats.Rank it, long topMs, boolean round, int accentCol) {
        final float frac = Math.max(0.18f, Math.min(1f, it.ms / (float) Math.max(1L, topMs)));
        final boolean first = idx == 0;
        final int fillCol = first ? accentCol : (idx % 2 == 1 ? ICE_SKY : PERIWINKLE);
        LinearLayout row = new LinearLayout(c) {
            private final Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF rf = new RectF();
            private final long born = android.os.SystemClock.uptimeMillis();
            { setWillNotDraw(false); }
            @Override protected void onDraw(Canvas cv) {
                float w = getWidth(), h = getHeight();
                if (w <= 0 || h <= 0) return;
                float dt = Math.min(1f, (android.os.SystemClock.uptimeMillis() - born) / 700f);
                float ease = 1f - (1f - dt) * (1f - dt) * (1f - dt);
                float rad = Ui.dpf(16);
                // Dark obsidian capsule base
                bp.setStyle(Paint.Style.FILL);
                bp.setColor(0xC810131E);
                rf.set(0, 0, w, h);
                cv.drawRoundRect(rf, rad, rad, bp);
                // Proportional glowing spectrum fill bar
                float fw = Math.max(rad * 2f, w * frac * ease);
                bp.setShader(new LinearGradient(0, 0, fw, 0,
                        Ui.alpha(fillCol, first ? 0.34f : 0.22f), Ui.alpha(fillCol, 0.06f), Shader.TileMode.CLAMP));
                rf.set(0, 0, fw, h);
                cv.drawRoundRect(rf, rad, rad, bp);
                bp.setShader(null);
                // Crisp neon rim
                bp.setStyle(Paint.Style.STROKE);
                bp.setStrokeWidth(Ui.dpf(first ? 1.5f : 0.9f));
                bp.setColor(Ui.alpha(fillCol, first ? 0.85f : 0.36f));
                rf.set(1, 1, w - 1, h - 1);
                cv.drawRoundRect(rf, rad, rad, bp);
                if (dt < 1f) postInvalidateOnAnimation();
            }
        };
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(12), Ui.dp(first ? 11 : 8), Ui.dp(14), Ui.dp(first ? 11 : 8));
        TextView num = Ui.text(c, String.format(Locale.US, "%02d", idx + 1), first ? 18f : 14.5f,
                first ? fontChunky(c) : fontGeo(c), fillCol);
        if (first) glow(num, fillCol, 8f);
        num.setMinWidth(Ui.dp(28));
        row.addView(num);
        View cov = coverOrTile(c, it.art, it.name, Ui.dp(first ? 48 : 40), round ? 24f : 10f, round, idx);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.dp(first ? 48 : 40), Ui.dp(first ? 48 : 40));
        clp.leftMargin = Ui.dp(6);
        row.addView(cov, clp);
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(12), 0, Ui.dp(8), 0);
        TextView nm = Ui.text(c, it.name, first ? 16.5f : 15f, first ? fontHeavy(c) : Ui.bold, 0xFFFFFFFF);
        nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(nm);
        String sub = round || it.sub == null ? RecapUi.minutes(it.ms) + c.getString(R.string.rc_minutes_word) : it.sub;
        TextView st = Ui.text(c, sub, 12f, Ui.medium, 0xBBFFFFFF);
        st.setSingleLine(true); st.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(st);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView dur = Ui.text(c, RecapUi.minutes(it.ms) + "m", 12.5f, fontGeo(c), fillCol);
        row.addView(dur);
        return row;
    }

    // ------------------------------------------------------------------ WRAPPED custom view: MarqueeRibbon

    /** Scrolling bold marquee banner tilted slightly across the top of Wrapped opening. */
    static final class MarqueeRibbon extends View {
        private final String chunk;
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        MarqueeRibbon(Context c, String label) {
            super(c);
            chunk = label.toUpperCase(Locale.ROOT) + "  ★  NOWANDTHEN  ★  ";
            bg.setColor(INK);
            tp.setColor(LIME);
            tp.setTypeface(Ui.heavy);
            tp.setTextSize(Ui.dpf(12.5f));
            tp.setLetterSpacing(0.1f);
            setRotation(-2.5f);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float bleed = Ui.dpf(48);
            cv.drawRect(-bleed, 0, w + bleed, h, bg);
            float cw = Math.max(Ui.dpf(120), tp.measureText(chunk));
            float t = (at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born) / 1000f;
            float shift = (t * Ui.dpf(42)) % cw;
            float baseline = h / 2f - (tp.ascent() + tp.descent()) / 2f;
            for (float x = -bleed - shift; x < w + bleed + cw; x += cw) cv.drawText(chunk, x, baseline, tp);
            if (at < 0) postInvalidateDelayed(33);
        }
    }

    // ------------------------------------------------------------------ SCRAPBOOK custom views: FanCards, ArchCover

    /** Top 3 covers fanned out like real photo prints on the Scrapbook opening slide. */
    static View fanCards(Context c, List<RecapStats.Rank> tracks) {
        FrameLayout f = new FrameLayout(c);
        f.setClipChildren(false);
        int w = Ui.dp(248), h = Ui.dp(196);
        f.setLayoutParams(new LinearLayout.LayoutParams(w, h));
        int sz = Ui.dp(146);
        float[] rots = {-13f, 13f, -2f};
        int[] dx = {-Ui.dp(36), Ui.dp(36), 0};
        int[] dy = {Ui.dp(14), Ui.dp(14), 0};
        int[] order = {1, 2, 0}; // back-left, back-right, front-center
        for (int idx = 0; idx < 3; idx++) {
            int rankIdx = order[idx];
            String url = rankIdx < tracks.size() ? tracks.get(rankIdx).art : null;
            String title = rankIdx < tracks.size() ? tracks.get(rankIdx).name : "♪";
            FrameLayout card = new FrameLayout(c);
            GradientDrawable border = new GradientDrawable();
            border.setColor(0xFFFFFFFF);
            border.setCornerRadius(Ui.dpf(18));
            card.setBackground(border);
            card.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(4), Ui.dp(4));
            card.setElevation(Ui.dpf(8 + idx * 5));
            card.addView(coverOrTile(c, url, title, sz - Ui.dp(8), 14f, false, rankIdx));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(sz, sz, Gravity.CENTER);
            lp.leftMargin = dx[idx];
            lp.topMargin = dy[idx];
            card.setRotation(rots[idx]);
            card.setTranslationY(Ui.dpf(34));
            card.setAlpha(0f);
            card.animate().alpha(1f).translationY(0).setStartDelay(160L + idx * 140L).setDuration(560).setInterpolator(Ui.DECEL).start();
            f.addView(card, lp);
        }
        return f;
    }

    /** Arch-framed portrait card (semicircular arch top, rounded base) for Scrapbook Top Artist. */
    static final class ArchCover extends View {
        private Bitmap bmp;
        private final String initial;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint frame = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        private final RectF rect = new RectF();

        ArchCover(Context c, String url, String name) {
            super(c);
            initial = name != null && !name.isEmpty() ? name.substring(0, 1).toUpperCase(Locale.ROOT) : "★";
            tp.setTypeface(Ui.heavy);
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setColor(0x55FFFFFF);
            if (url != null && !url.isEmpty()) Img.load(url, 640, b -> { bmp = b; invalidate(); });
        }

        private void buildArch(Path out, float l, float t, float r, float b, float botRad) {
            float w = r - l;
            float archR = w / 2f;
            out.reset();
            out.moveTo(l, b - botRad);
            out.lineTo(l, t + archR);
            rect.set(l, t, r, t + w);
            out.arcTo(rect, 180, 180, false);
            out.lineTo(r, b - botRad);
            rect.set(r - botRad * 2, b - botRad * 2, r, b);
            out.arcTo(rect, 0, 90, false);
            out.lineTo(l + botRad, b);
            rect.set(l, b - botRad * 2, l + botRad * 2, b);
            out.arcTo(rect, 90, 90, false);
            out.close();
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float pad = Ui.dpf(7);
            // Outer frosted arch frame
            buildArch(clip, 0, 0, w, h, Ui.dpf(26));
            frame.setStyle(Paint.Style.FILL);
            frame.setColor(0x26FFFFFF);
            cv.drawPath(clip, frame);
            frame.setStyle(Paint.Style.STROKE);
            frame.setStrokeWidth(Ui.dpf(1.2f));
            frame.setColor(0x4DFFFFFF);
            cv.drawPath(clip, frame);

            // Inner clipped artwork
            buildArch(clip, pad, pad, w - pad, h - pad, Ui.dpf(20));
            cv.save();
            cv.clipPath(clip);
            p.setShader(new LinearGradient(pad, pad, w - pad, h - pad, 0xFF6366F1, 0xFFEC4899, Shader.TileMode.CLAMP));
            cv.drawRect(pad, pad, w - pad, h - pad, p);
            p.setShader(null);
            if (bmp != null) {
                float iw = w - pad * 2, ih = h - pad * 2;
                float s = Math.max(iw / bmp.getWidth(), ih / bmp.getHeight());
                float bw = bmp.getWidth() * s, bh = bmp.getHeight() * s;
                RectF dst = new RectF(pad + (iw - bw) / 2f, pad + (ih - bh) * 0.3f, pad + (iw + bw) / 2f, pad + (ih - bh) * 0.3f + bh);
                cv.drawBitmap(bmp, null, dst, p);
            } else {
                tp.setTextSize(w * 0.36f);
                cv.drawText(initial, w / 2f, h * 0.56f, tp);
            }
            cv.restore();
        }
    }

    // ------------------------------------------------------------------ VINYL custom views: VinylDisc, SleeveDisc, VuMeter

    /** Continuously rotating vinyl LP record with micro-grooves, specular sheen, and center label (text or cover). */
    static final class VinylDisc extends View {
        private final String topLabel, centerLabel;
        private Bitmap labelBmp;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path labelClip = new Path();
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        VinylDisc(Context c, String topLabel, String centerLabel, String artUrl) {
            super(c);
            this.topLabel = topLabel;
            this.centerLabel = centerLabel;
            tp.setTextAlign(Paint.Align.CENTER);
            if (artUrl != null && !artUrl.isEmpty()) Img.load(artUrl, 320, b -> { labelBmp = b; invalidate(); });
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float r = Math.min(w, h) * 0.48f;
            if (r <= 0) return;
            float cx = w / 2f, cy = h / 2f;
            float t = (at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born) / 1000f;

            // Soft ground shadow
            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new RadialGradient(cx, cy + Ui.dpf(6), r * 1.06f, 0x80000000, 0x00000000, Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy + Ui.dpf(6), r * 1.06f, p);
            p.setShader(null);

            cv.save();
            cv.rotate(t * 28f, cx, cy);

            // Disc body
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF0D0C0B);
            cv.drawCircle(cx, cy, r, p);

            // Micro-grooves
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(0.8f));
            for (float frac = 0.44f; frac <= 0.94f; frac += 0.065f) {
                p.setColor(frac > 0.88f ? 0x26FFFFFF : 0x16FFFFFF);
                cv.drawCircle(cx, cy, r * frac, p);
            }

            // Center label
            float lr = r * 0.37f;
            p.setStyle(Paint.Style.FILL);
            if (labelBmp != null) {
                labelClip.reset();
                labelClip.addCircle(cx, cy, lr, Path.Direction.CW);
                cv.save();
                cv.clipPath(labelClip);
                p.setColor(0xFFFFFFFF);
                cv.drawBitmap(labelBmp, null, new RectF(cx - lr, cy - lr, cx + lr, cy + lr), p);
                cv.restore();
            } else {
                p.setColor(TERRA);
                cv.drawCircle(cx, cy, lr, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(1f));
                p.setColor(0x44171411);
                cv.drawCircle(cx, cy, lr * 0.84f, p);
                p.setStyle(Paint.Style.FILL);
                tp.setColor(VINYL_BG);
                tp.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
                tp.setTextSize(lr * 0.24f);
                if (topLabel != null) cv.drawText(topLabel, cx, cy - lr * 0.28f, tp);
                tp.setTypeface(Ui.heavy);
                if (centerLabel != null && !centerLabel.isEmpty()) {
                    String lbl = centerLabel.length() > 6 ? centerLabel.substring(0, 6) : centerLabel;
                    float ts = lr * 0.38f;
                    tp.setTextSize(ts);
                    float maxW = lr * 1.48f;
                    float tw = tp.measureText(lbl);
                    if (tw > maxW) tp.setTextSize(ts * (maxW / tw));
                    cv.drawText(lbl, cx, cy + lr * 0.48f, tp);
                }
            }
            // Spindle hole
            p.setColor(VINYL_BG);
            cv.drawCircle(cx, cy, r * 0.055f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(1));
            p.setColor(0x55FFFFFF);
            cv.drawCircle(cx, cy, r * 0.055f, p);
            cv.restore();

            // Fixed diagonal studio reflection sheen across vinyl surface
            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                    new int[]{0x00FFFFFF, 0x1EFFFFFF, 0x00FFFFFF, 0x14FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.35f, 0.52f, 0.72f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy, r, p);
            p.setShader(null);
            if (at < 0) postInvalidateDelayed(33);
        }
    }

    /** Square album sleeve on the left with a black vinyl disc smoothly sliding out to the right. */
    static View sleeveDisc(Context c, String artUrl, String title) {
        FrameLayout f = new FrameLayout(c);
        f.setClipChildren(false);
        int sz = Ui.dp(172);
        int totalW = Ui.dp(248);
        f.setLayoutParams(new LinearLayout.LayoutParams(totalW, sz));

        VinylDisc disc = new VinylDisc(c, "SIDE A", "#1", null);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(sz - Ui.dp(10), sz - Ui.dp(10), Gravity.START | Gravity.CENTER_VERTICAL);
        dlp.leftMargin = Ui.dp(12);
        f.addView(disc, dlp);
        disc.animate().translationX(Ui.dpf(66)).setStartDelay(280).setDuration(900).setInterpolator(Ui.DECEL).start();

        View sleeve = coverOrTile(c, artUrl, title, sz, 6f, false, 1);
        sleeve.setElevation(Ui.dpf(16));
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(sz, sz, Gravity.START | Gravity.CENTER_VERTICAL);
        f.addView(sleeve, slp);
        return f;
    }

    /** Animated dual-channel LED VU meter (green → amber → red) for Vinyl minutes slide. */
    static final class VuMeter extends View {
        private static final int SEG = 16;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        VuMeter(Context c) {
            super(c);
            tp.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            tp.setTextSize(Ui.dpf(11));
            tp.setColor(0xAAFFFFFF);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float t = (at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born) / 1000f;
            float left = Ui.dpf(22), gap = Ui.dpf(4);
            float segW = (w - left - gap * (SEG - 1)) / SEG;
            float rowH = (h - Ui.dpf(10)) / 2f;
            String[] ch = {"L", "R"};
            for (int r = 0; r < 2; r++) {
                float y = r * (rowH + Ui.dpf(10));
                cv.drawText(ch[r], 0, y + rowH * 0.72f, tp);
                float level = 0.68f + 0.24f * (float) Math.sin(t * (r == 0 ? 3.2f : 2.7f) + r * 1.4f);
                int lit = Math.round(SEG * level);
                for (int i = 0; i < SEG; i++) {
                    int col = i < 10 ? 0xFF34D399 : (i < 13 ? AMBER : 0xFFEF4444);
                    p.setColor(i < lit ? col : 0x1EFFFFFF);
                    float x = left + i * (segW + gap);
                    cv.drawRoundRect(x, y, x + segW, y + rowH, Ui.dpf(2), Ui.dpf(2), p);
                }
            }
            if (at < 0) postInvalidateDelayed(50);
        }
    }

    /** Animated dual-reel studio cassette tape for Vinyl Top Track (avoids repeating VinylDisc). */
    static final class CassetteTape extends View {
        private final String title, sub;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        CassetteTape(Context c, String title, String sub) {
            super(c);
            this.title = title == null ? "" : title;
            this.sub = sub == null ? "" : sub;
            tp.setTypeface(fontSerif(c));
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float t = (at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born) / 1000f;
            float rad = Ui.dpf(14);

            // Outer dark charcoal cassette shell
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF23201D);
            r.set(0, 0, w, h);
            cv.drawRoundRect(r, rad, rad, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(1.5f));
            p.setColor(0x44F5B841);
            r.inset(Ui.dpf(1), Ui.dpf(1));
            cv.drawRoundRect(r, rad, rad, p);

            // Warm cream paper label upper 58%
            float pad = Ui.dpf(12);
            p.setStyle(Paint.Style.FILL);
            p.setColor(CREAM);
            r.set(pad, pad, w - pad, h * 0.62f);
            cv.drawRoundRect(r, Ui.dpf(8), Ui.dpf(8), p);

            // Terracotta & amber accent stripe across label top
            p.setColor(TERRA);
            cv.drawRect(pad, pad + Ui.dpf(8), w - pad, pad + Ui.dpf(15), p);
            p.setColor(AMBER);
            cv.drawRect(pad, pad + Ui.dpf(15), w - pad, pad + Ui.dpf(19), p);

            // Printed track title + metadata on cream label
            tp.setColor(0xFF1C1917);
            tp.setTextAlign(Paint.Align.LEFT);
            tp.setTextSize(Ui.dpf(15.5f));
            String trimmed = title.length() > 22 ? title.substring(0, 21) + "…" : title;
            cv.drawText(trimmed, pad + Ui.dpf(12), pad + Ui.dpf(39), tp);
            tp.setColor(0xFF6B5E53);
            tp.setTextSize(Ui.dpf(10.5f));
            String sTrim = sub.length() > 30 ? sub.substring(0, 29) + "…" : sub;
            cv.drawText(sTrim, pad + Ui.dpf(12), pad + Ui.dpf(54), tp);

            // Tape viewing window in center with two spinning toothed hubs
            float winW = w * 0.62f, winH = h * 0.24f;
            float wx = (w - winW) / 2f, wy = h * 0.50f;
            p.setColor(0xFF12100E);
            r.set(wx, wy, wx + winW, wy + winH);
            cv.drawRoundRect(r, Ui.dpf(10), Ui.dpf(10), p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(1f));
            p.setColor(0x33FFFFFF);
            cv.drawRoundRect(r, Ui.dpf(10), Ui.dpf(10), p);

            float hubR = winH * 0.36f;
            float[] hx = {wx + winW * 0.26f, wx + winW * 0.74f};
            float hy = wy + winH * 0.5f;
            for (int k = 0; k < 2; k++) {
                // Tape pack ring
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF33261E);
                cv.drawCircle(hx[k], hy, hubR * (k == 0 ? 1.55f : 1.25f), p);
                // White hub ring + rotating spokes
                cv.save();
                cv.rotate(t * (k == 0 ? -55f : -70f), hx[k], hy);
                p.setColor(CREAM);
                cv.drawCircle(hx[k], hy, hubR, p);
                p.setColor(0xFF12100E);
                cv.drawCircle(hx[k], hy, hubR * 0.45f, p);
                p.setStrokeWidth(Ui.dpf(2f));
                for (int s = 0; s < 6; s++) {
                    double ang = s * Math.PI / 3.0;
                    cv.drawLine(hx[k], hy, hx[k] + (float) Math.cos(ang) * hubR * 0.85f,
                            hy + (float) Math.sin(ang) * hubR * 0.85f, p);
                }
                cv.restore();
            }

            // Bottom trapezoid head-mount bridge + 4 corner screw rivets
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF181512);
            Path trap = new Path();
            trap.moveTo(w * 0.22f, h);
            trap.lineTo(w * 0.27f, h * 0.80f);
            trap.lineTo(w * 0.73f, h * 0.80f);
            trap.lineTo(w * 0.78f, h);
            trap.close();
            cv.drawPath(trap, p);
            p.setColor(0x55F5EFE6);
            float sr = Ui.dpf(2.6f);
            cv.drawCircle(Ui.dpf(10), Ui.dpf(10), sr, p);
            cv.drawCircle(w - Ui.dpf(10), Ui.dpf(10), sr, p);
            cv.drawCircle(Ui.dpf(10), h - Ui.dpf(10), sr, p);
            cv.drawCircle(w - Ui.dpf(10), h - Ui.dpf(10), sr, p);
            if (at < 0) postInvalidateDelayed(33);
        }
    }

    /** Sleek horizontal tug-of-war split bar comparing previous vs current period listening. */
    static final class TugBar extends View {
        private final String prevLabel, curLabel;
        private final long prevMs, curMs;
        private final int prevCol, curCol, textCol;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        TugBar(Context c, String prevLabel, long prevMs, String curLabel, long curMs, int prevCol, int curCol, int textCol) {
            super(c);
            this.prevLabel = prevLabel;
            this.curLabel = curLabel;
            this.prevMs = prevMs;
            this.curMs = curMs;
            this.prevCol = prevCol;
            this.curCol = curCol;
            this.textCol = textCol;
            tp.setTypeface(Ui.bold);
            tp.setTextSize(Ui.dpf(12));
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            long dt = at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born;
            float prog = Math.min(1f, dt / 750f);
            float ease = 1f - (1f - prog) * (1f - prog) * (1f - prog);

            float sum = Math.max(1f, prevMs + curMs);
            float targetFrac = Math.max(0.18f, Math.min(0.82f, prevMs / sum));
            float split = w * (0.5f + (targetFrac - 0.5f) * ease);

            float barY = Ui.dpf(26), barH = Ui.dpf(22), gap = Ui.dpf(4), rad = barH / 2f;
            // Labels above
            tp.setColor(Ui.alpha(textCol, 0.72f));
            tp.setTextAlign(Paint.Align.LEFT);
            cv.drawText(prevLabel, 0, Ui.dpf(14), tp);
            tp.setColor(curCol);
            tp.setTextAlign(Paint.Align.RIGHT);
            cv.drawText(curLabel, w, Ui.dpf(14), tp);

            // Two opposing rounded bars
            p.setStyle(Paint.Style.FILL);
            p.setColor(prevCol);
            cv.drawRoundRect(0, barY, Math.max(barH, split - gap / 2f), barY + barH, rad, rad, p);
            p.setColor(curCol);
            cv.drawRoundRect(Math.min(w - barH, split + gap / 2f), barY, w, barY + barH, rad, rad, p);

            // Formatted values below
            tp.setColor(Ui.alpha(textCol, 0.85f));
            tp.setTextAlign(Paint.Align.LEFT);
            cv.drawText(RecapUi.minutes(prevMs) + "m", 0, barY + barH + Ui.dpf(18), tp);
            tp.setColor(textCol);
            tp.setTextAlign(Paint.Align.RIGHT);
            cv.drawText(RecapUi.minutes(curMs) + "m", w, barY + barH + Ui.dpf(18), tp);

            if (at < 0 && prog < 1f) postInvalidateOnAnimation();
        }
    }

    /** 24-hour vertical equalizer skyline highlighting the peak listening hour (alternative to circular Dial). */
    static final class PeakPillars extends View {
        private final long[] hourMs;
        private final int peak, barCol, peakCol, labelCol;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        PeakPillars(Context c, long[] hourMs, int peak, int barCol, int peakCol, int labelCol) {
            super(c);
            this.hourMs = hourMs;
            this.peak = peak;
            this.barCol = barCol;
            this.peakCol = peakCol;
            this.labelCol = labelCol;
            tp.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            tp.setTextSize(Ui.dpf(10.5f));
            tp.setTextAlign(Paint.Align.CENTER);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            long dt = at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born;
            float prog = Math.min(1f, dt / 800f);
            float ease = 1f - (1f - prog) * (1f - prog);

            long max = 1L;
            for (long v : hourMs) if (v > max) max = v;
            float foot = Ui.dpf(22), topPad = Ui.dpf(10);
            float usableH = h - foot - topPad;
            float step = w / 24f;
            float bw = Math.max(Ui.dpf(3f), step * 0.56f);

            for (int i = 0; i < 24; i++) {
                float frac = hourMs[i] / (float) max;
                float bh = Math.max(Ui.dpf(5), usableH * frac * ease);
                float x = i * step + (step - bw) / 2f;
                float y = topPad + usableH - bh;
                boolean isPeak = i == peak;
                p.setColor(isPeak ? peakCol : barCol);
                cv.drawRoundRect(x, y, x + bw, topPad + usableH, bw / 2f, bw / 2f, p);
                if (isPeak) {
                    p.setColor(Ui.alpha(peakCol, 0.32f));
                    cv.drawCircle(x + bw / 2f, y, bw * 1.15f, p);
                }
            }
            tp.setColor(labelCol);
            int[] ticks = {0, 6, 12, 18, 23};
            String[] lbls = {"00", "06", "12", "18", "23"};
            for (int k = 0; k < ticks.length; k++) {
                cv.drawText(lbls[k], ticks[k] * step + step / 2f, h - Ui.dpf(4), tp);
            }
            if (at < 0 && prog < 1f) postInvalidateOnAnimation();
        }
    }

    /** Horizontal punch-card / glowing chain-link streak meter (alternative to monthly dot calendar). */
    static final class StreakChain extends View {
        private final int streak, activeCol, idleCol, textCol;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        StreakChain(Context c, int streak, int activeCol, int idleCol, int textCol) {
            super(c);
            this.streak = Math.max(1, streak);
            this.activeCol = activeCol;
            this.idleCol = idleCol;
            this.textCol = textCol;
            tp.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            tp.setTextSize(Ui.dpf(10));
            tp.setTextAlign(Paint.Align.CENTER);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            long dt = at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born;
            int cols = 7, rows = 2, total = cols * rows;
            int litTarget = Math.min(total, streak);
            float gap = Ui.dpf(8);
            float cellW = (w - gap * (cols - 1)) / cols;
            float cellH = Math.min(Ui.dpf(34), (h - gap * (rows - 1)) / rows);
            float startY = (h - (cellH * rows + gap * (rows - 1))) / 2f;

            for (int i = 0; i < total; i++) {
                int r = i / cols, c = i % cols;
                float x = c * (cellW + gap);
                float y = startY + r * (cellH + gap);
                float pop = Math.max(0f, Math.min(1f, (dt - 120 - i * 45) / 240f));
                boolean on = i < litTarget;
                p.setStyle(Paint.Style.FILL);
                p.setColor(on ? Ui.alpha(activeCol, 0.22f + 0.78f * pop) : idleCol);
                cv.drawRoundRect(x, y, x + cellW, y + cellH, Ui.dpf(8), Ui.dpf(8), p);
                tp.setColor(on ? textCol : Ui.alpha(textCol, 0.35f));
                String lbl = (i == total - 1 && streak > total) ? ("+" + (streak - total + 1)) : String.valueOf(i + 1);
                cv.drawText(lbl, x + cellW / 2f, y + cellH * 0.64f, tp);
            }
            if (at < 0 && dt < 1200) postInvalidateOnAnimation();
        }
    }

    // ------------------------------------------------------------------ SUMMARY CARDS PER THEME

    /** Themed shareable summary card (Neon / Wrapped / Scrapbook / Vinyl). */
    static View summaryCard(Context c, int theme, RecapStats.Report r, Bitmap bg) {
        switch (theme) {
            case WRAPPED: return wrappedSummaryCard(c, r);
            case SCRAPBOOK: return scrapbookSummaryCard(c, r);
            case VINYL: return vinylSummaryCard(c, r);
            default: return neonSummaryCard(c, r);
        }
    }

    /** Neon Thermal/Sonar style: Obsidian iridescent HUD card with glowing neon rim, stat pods, top-5 & equalizer. */
    private static View neonSummaryCard(Context c, RecapStats.Report r) {
        LinearLayout card = new LinearLayout(c) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path clip = new Path();
            private final RectF rf = new RectF();
            { setWillNotDraw(false); }
            @Override protected void onDraw(Canvas cv) {
                float w = getWidth(), h = getHeight();
                if (w <= 0 || h <= 0) return;
                float rad = Ui.dpf(26);
                cv.save();
                clip.reset();
                clip.addRoundRect(0, 0, w, h, rad, rad, Path.Direction.CW);
                cv.clipPath(clip);
                cv.drawColor(0xFF0C0D16);
                // Iridescent thermal plumes top-left & bottom-right
                drawCardGlow(cv, 0xFF00E5FF, w * 0.14f, h * 0.08f, w * 0.72f, 0.44f);
                drawCardGlow(cv, 0xFFFF3DF0, w * 0.88f, h * 0.12f, w * 0.62f, 0.36f);
                drawCardGlow(cv, 0xFF9BFF3D, w * 0.82f, h * 0.92f, w * 0.68f, 0.36f);
                drawCardGlow(cv, 0xFF6366F1, w * 0.16f, h * 0.88f, w * 0.62f, 0.34f);
                // Crisp subtle sonar arcs behind the content
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(1));
                for (int i = 0; i < 3; i++) {
                    p.setColor(Ui.alpha(ICE_SKY, 0.18f - i * 0.04f));
                    float rx = w * (0.34f + i * 0.18f), ry = h * (0.09f + i * 0.05f);
                    rf.set(w * 0.5f - rx, -ry * 0.4f, w * 0.5f + rx, ry * 1.4f);
                    cv.drawOval(rf, p);
                }
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFFFFFFFF);
                p.setShader(RecapAura.grain());
                cv.drawRect(0, 0, w, h, p);
                p.setShader(null);
                cv.restore();
                // Luminous neon gradient border rim
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(1.6f));
                p.setShader(new LinearGradient(0, 0, w, h, new int[]{ICE_SKY, NEON_LIME, HOT_ROSE},
                        new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
                rf.set(1, 1, w - 1, h - 1);
                cv.drawRoundRect(rf, rad, rad, p);
                p.setShader(null);
                p.setStyle(Paint.Style.FILL);
            }
            private void drawCardGlow(Canvas cv, int col, float x, float y, float radius, float a) {
                int rgb = col & 0xFFFFFF;
                int[] cs = {(Math.round(255 * a) << 24) | rgb, (Math.round(255 * a * 0.3f) << 24) | rgb, rgb};
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFFFFFFFF);
                p.setShader(new RadialGradient(x, y, radius, cs, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
                cv.drawCircle(x, y, radius, p);
                p.setShader(null);
            }
        };
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(20), Ui.dp(20), Ui.dp(20), Ui.dp(18));
        card.setElevation(Ui.dpf(18));

        // Top header row: neon pill + cover thumbnail
        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleCol = new LinearLayout(c);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.addView(neonPill(c, "SONAR RECAP", ICE_SKY));
        TextView per = Ui.text(c, RecapUi.period(c, r.period), 30f, fontHeavy(c), NEON_LIME);
        glow(per, NEON_LIME, 12f);
        per.setLetterSpacing(-0.025f);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = Ui.dp(6);
        titleCol.addView(per, plp);
        top.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String artUrl = r.topTracks.isEmpty() ? null : r.topTracks.get(0).art;
        String artName = r.topTracks.isEmpty() ? "" : r.topTracks.get(0).name;
        top.addView(coverOrTile(c, artUrl, artName, Ui.dp(60), 14f, false, 0));
        card.addView(top, Widgets.MW);

        // 3 neon HUD stat pods
        LinearLayout pods = new LinearLayout(c);
        LinearLayout.LayoutParams podLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        podLp.topMargin = Ui.dp(14);
        pods.addView(neonStatPod(c, RecapUi.minutes(r.totalMs), c.getString(R.string.rc_minutes_word), NEON_LIME),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout p2 = neonStatPod(c, String.format(Locale.getDefault(), "%,d", r.plays), c.getString(R.string.rc_plays), PERIWINKLE);
        LinearLayout.LayoutParams p2lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p2lp.leftMargin = Ui.dp(8);
        pods.addView(p2, p2lp);
        LinearLayout p3 = neonStatPod(c, String.valueOf(r.artists), c.getString(R.string.rc_artists), HOT_ROSE);
        LinearLayout.LayoutParams p3lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p3lp.leftMargin = Ui.dp(8);
        pods.addView(p3, p3lp);
        card.addView(pods, podLp);

        // 2-column Top 5 Artists + Top 5 Tracks inside dark HUD panel
        LinearLayout cols = neonHudCard(c, ICE_SKY, 18);
        cols.setOrientation(LinearLayout.HORIZONTAL);
        cols.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
        cols.addView(neonTopList(c, c.getString(R.string.recap_top_artists), r.topArtists, ICE_SKY),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams cl2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cl2.leftMargin = Ui.dp(12);
        cols.addView(neonTopList(c, c.getString(R.string.recap_top_tracks), r.topTracks, HOT_ROSE), cl2);
        LinearLayout.LayoutParams colsLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        colsLp.topMargin = Ui.dp(12);
        card.addView(cols, colsLp);

        // Live spectrum strip + footer
        WaveStrip wave = new WaveStrip(c, NEON_LIME, ICE_SKY);
        wave.at = 1200L; // crisp static wave posture on shareable PNG
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(34));
        wlp.topMargin = Ui.dp(12);
        card.addView(wave, wlp);

        LinearLayout foot = new LinearLayout(c);
        foot.setPadding(0, Ui.dp(10), 0, 0);
        foot.addView(Ui.text(c, "NOWANDTHEN", 11f, fontGeo(c), ICE_SKY), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        foot.addView(Ui.text(c, c.getString(R.string.rc_summary_kicker), 11f, Ui.medium, 0x99FFFFFF));
        card.addView(foot, Widgets.MW);
        return card;
    }

    private static LinearLayout neonStatPod(Context c, String val, String label, int col) {
        LinearLayout pod = neonHudCard(c, col, 14);
        pod.setPadding(Ui.dp(10), Ui.dp(9), Ui.dp(10), Ui.dp(9));
        TextView n = Ui.text(c, val, 21f, fontChunky(c), col);
        glow(n, col, 8f);
        n.setSingleLine(true); n.setEllipsize(TextUtils.TruncateAt.END);
        pod.addView(n);
        TextView lb = Ui.text(c, label, 11f, Ui.semibold, 0xBBFFFFFF);
        lb.setSingleLine(true);
        pod.addView(lb);
        return pod;
    }

    private static LinearLayout neonTopList(Context c, String title, List<RecapStats.Rank> list, int accentCol) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        TextView hd = Ui.text(c, title, 11f, fontGeo(c), accentCol);
        hd.setLetterSpacing(0.05f);
        l.addView(hd);
        for (int i = 0; i < Math.min(5, list.size()); i++) {
            LinearLayout row = new LinearLayout(c);
            row.setPadding(0, Ui.dp(5), 0, 0);
            TextView rk = Ui.text(c, String.valueOf(i + 1), 12f, i == 0 ? fontChunky(c) : fontGeo(c), i == 0 ? accentCol : 0x88FFFFFF);
            rk.setMinWidth(Ui.dp(16));
            row.addView(rk);
            TextView nm = Ui.text(c, list.get(i).name, 13f, i == 0 ? Ui.bold : Ui.medium, i == 0 ? 0xFFFFFFFF : 0xCCFFFFFF);
            nm.setSingleLine(true); nm.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(nm, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            l.addView(row);
        }
        return l;
    }

    /** Spotify Wrapped style: Acid-lime brutalist concert pass with hard magenta shadow. */
    private static View wrappedSummaryCard(Context c, RecapStats.Report r) {
        LinearLayout card = hardCard(c, LIME, PINK, 2, 7, 10);
        card.setPadding(Ui.dp(20), Ui.dp(18), Ui.dp(20) + Ui.dp(7), Ui.dp(18) + Ui.dp(7));

        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView head = Ui.text(c, RecapUi.period(c, r.period).toUpperCase(Locale.ROOT), 22f, fontGeo(c), INK);
        head.setLetterSpacing(-0.02f);
        top.addView(head, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView pass = Ui.text(c, "PASS", 11f, Ui.heavy, LIME);
        pass.setBackgroundColor(INK);
        pass.setPadding(Ui.dp(8), Ui.dp(3), Ui.dp(8), Ui.dp(3));
        top.addView(pass);
        card.addView(top, Widgets.MW);

        View div = new View(c);
        div.setBackgroundColor(INK);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(2));
        dlp.topMargin = Ui.dp(10); dlp.bottomMargin = Ui.dp(14);
        card.addView(div, dlp);

        LinearLayout hero = new LinearLayout(c);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        String topArt = r.topTracks.isEmpty() ? null : r.topTracks.get(0).art;
        String topTitle = r.topTracks.isEmpty() ? "" : r.topTracks.get(0).name;
        View cov = coverOrTile(c, topArt, topTitle, Ui.dp(72), 4f, false, 0);
        FrameLayout covFrame = new FrameLayout(c);
        covFrame.setBackgroundColor(INK);
        covFrame.setPadding(Ui.dp(2), Ui.dp(2), Ui.dp(2), Ui.dp(2));
        covFrame.addView(cov);
        hero.addView(covFrame);

        LinearLayout stats = new LinearLayout(c);
        stats.setOrientation(LinearLayout.VERTICAL);
        stats.setPadding(Ui.dp(14), 0, 0, 0);
        stats.addView(Ui.text(c, c.getString(R.string.rc_summary_kicker), 11f, Ui.bold, 0xBB111111));
        TextView mins = Ui.text(c, RecapUi.minutes(r.totalMs) + " " + c.getString(R.string.rc_minutes_word), 25f, fontHeavy(c), INK);
        mins.setLetterSpacing(-0.02f);
        stats.addView(mins);
        String ar1 = r.topArtists.isEmpty() ? "" : "#1 " + r.topArtists.get(0).name;
        if (!ar1.isEmpty()) stats.addView(Ui.text(c, ar1, 13.5f, Ui.bold, INK));
        hero.addView(stats, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(hero, Widgets.MW);

        // Crisp white inner top-5 box
        LinearLayout inner = new LinearLayout(c);
        inner.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable ib = new GradientDrawable();
        ib.setColor(0xFFFFFFFF);
        ib.setStroke(Ui.dp(2), INK);
        ib.setCornerRadius(Ui.dpf(4));
        inner.setBackground(ib);
        inner.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(12), Ui.dp(10));
        inner.addView(Ui.text(c, c.getString(R.string.recap_top_tracks), 11f, Ui.heavy, 0x99111111));
        for (int i = 0; i < Math.min(5, r.topTracks.size()); i++) {
            RecapStats.Rank tr = r.topTracks.get(i);
            LinearLayout row = new LinearLayout(c);
            row.setPadding(0, Ui.dp(4), 0, 0);
            TextView left = Ui.text(c, (i + 1) + ". " + tr.name, 13f, i == 0 ? Ui.heavy : Ui.bold, INK);
            left.setSingleLine(true); left.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (tr.sub != null && !tr.sub.isEmpty()) {
                TextView right = Ui.text(c, tr.sub, 11.5f, Ui.medium, 0x99111111);
                right.setSingleLine(true); right.setMaxWidth(Ui.dp(100)); right.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(right);
            }
            inner.addView(row);
        }
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = Ui.dp(14);
        card.addView(inner, ilp);

        LinearLayout foot = new LinearLayout(c);
        foot.setPadding(0, Ui.dp(12), 0, 0);
        foot.addView(Ui.text(c, "NOWANDTHEN", 11f, Ui.heavy, INK), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        foot.addView(Ui.text(c, String.format(Locale.getDefault(), "%,d %s", r.plays, c.getString(R.string.rc_plays)), 11f, Ui.bold, INK));
        card.addView(foot);
        return card;
    }

    /** YouTube Music Scrapbook style: 4-cut photobooth card with 2x2 cover grid. */
    private static View scrapbookSummaryCard(Context c, RecapStats.Report r) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(0xFFFAF8F5, 22));
        card.setPadding(Ui.dp(16), Ui.dp(16), Ui.dp(16), Ui.dp(16));
        card.setElevation(Ui.dpf(18));

        // 2x2 photo grid of top covers
        List<RecapStats.Rank> picks = new ArrayList<>();
        for (RecapStats.Rank t : r.topTracks) if (picks.size() < 4) picks.add(t);
        for (RecapStats.Rank a : r.topArtists) if (picks.size() < 4) picks.add(a);
        int cell = Ui.dp(132);
        for (int row = 0; row < 2; row++) {
            LinearLayout rr = new LinearLayout(c);
            for (int col = 0; col < 2; col++) {
                int k = row * 2 + col;
                String url = k < picks.size() ? picks.get(k).art : null;
                String nm = k < picks.size() ? picks.get(k).name : "♪";
                View tile = coverOrTile(c, url, nm, cell, 12f, false, k);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, cell, 1f);
                if (col > 0) lp.leftMargin = Ui.dp(8);
                rr.addView(tile, lp);
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (row > 0) rlp.topMargin = Ui.dp(8);
            card.addView(rr, rlp);
        }

        View sep = new View(c);
        sep.setBackgroundColor(0x1F000000);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(1)));
        slp.topMargin = Ui.dp(14); slp.bottomMargin = Ui.dp(12);
        card.addView(sep, slp);

        TextView kicker = Ui.text(c, RecapUi.period(c, r.period) + " · 4-CUT RECAP", 11f, Ui.heavy, 0xFFE11D48);
        card.addView(kicker);
        String topAr = r.topArtists.isEmpty() ? "" : " · " + r.topArtists.get(0).name;
        TextView title = Ui.text(c, RecapUi.minutes(r.totalMs) + c.getString(R.string.rc_minutes_word) + topAr, 20f, fontRound(c), 0xFF18181B);
        title.setSingleLine(true); title.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(title);

        if (!r.topTracks.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(3, r.topTracks.size()); i++) {
                if (i > 0) sb.append("  ·  ");
                sb.append(i + 1).append(". ").append(r.topTracks.get(i).name);
            }
            TextView sub = Ui.text(c, sb.toString(), 12f, Ui.medium, 0xFF52525B);
            sub.setSingleLine(true); sub.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = Ui.dp(4);
            card.addView(sub, tlp);
        }

        LinearLayout foot = new LinearLayout(c);
        foot.setPadding(0, Ui.dp(10), 0, 0);
        foot.addView(Ui.text(c, String.format(Locale.getDefault(), "%,d %s · %d %s", r.plays, c.getString(R.string.rc_plays), r.artists, c.getString(R.string.rc_artists)),
                11f, Ui.medium, 0xFF71717A), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        foot.addView(Ui.text(c, "NowAndThen", 11f, Ui.bold, 0xFF71717A));
        card.addView(foot);
        return card;
    }

    /** Vinyl Original style: Warm thermal paper receipt with dashed dividers, barcode, and serrated zigzag edge. */
    private static View vinylSummaryCard(Context c, RecapStats.Report r) {
        final int paper = CREAM;
        final int ink = 0xFF1C1917;
        final int softInk = 0xFF57534E;
        final int zigH = Ui.dp(10);
        final Typeface mono = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL);
        final Typeface monoB = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);

        LinearLayout card = new LinearLayout(c) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path zig = new Path();
            { setWillNotDraw(false); }
            @Override protected void onDraw(Canvas cv) {
                float w = getWidth(), h = getHeight();
                if (w <= 0 || h <= 0) return;
                p.setStyle(Paint.Style.FILL);
                p.setColor(paper);
                float bodyH = h - zigH;
                cv.drawRect(0, 0, w, bodyH, p);
                // Serrated zigzag tear edge at the bottom
                zig.reset();
                zig.moveTo(0, bodyH);
                float step = Ui.dpf(12);
                int n = Math.max(4, Math.round(w / step));
                float dx = w / n;
                for (int i = 0; i < n; i++) {
                    zig.lineTo(i * dx + dx * 0.5f, h);
                    zig.lineTo((i + 1) * dx, bodyH);
                }
                zig.close();
                cv.drawPath(zig, p);
            }
        };
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(22), Ui.dp(20), Ui.dp(22), Ui.dp(16) + zigH);
        card.setElevation(Ui.dpf(16));

        TextView shop = Ui.text(c, "NOWANDTHEN RECORDS", 15f, monoB, ink);
        shop.setGravity(Gravity.CENTER_HORIZONTAL);
        shop.setLetterSpacing(0.14f);
        card.addView(shop, Widgets.MW);

        TextView ord = Ui.text(c, RecapUi.period(c, r.period).toUpperCase(Locale.ROOT) + "  ·  SIDE A", 11f, mono, softInk);
        ord.setGravity(Gravity.CENTER_HORIZONTAL);
        ord.setPadding(0, Ui.dp(2), 0, Ui.dp(10));
        card.addView(ord, Widgets.MW);

        card.addView(dashedLine(c, 0x551C1917));

        // Itemized Top 5 tracks
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, Ui.dp(10), 0, Ui.dp(10));
        for (int i = 0; i < Math.min(5, r.topTracks.size()); i++) {
            RecapStats.Rank tr = r.topTracks.get(i);
            LinearLayout row = new LinearLayout(c);
            row.setPadding(0, Ui.dp(3), 0, Ui.dp(3));
            TextView left = Ui.text(c, String.format(Locale.US, "%02d %s", i + 1, tr.name), 12.5f, i == 0 ? monoB : mono, ink);
            left.setSingleLine(true); left.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView right = Ui.text(c, RecapUi.minutes(tr.ms) + "m", 12f, mono, softInk);
            right.setPadding(Ui.dp(8), 0, 0, 0);
            row.addView(right);
            list.addView(row);
        }
        card.addView(list, Widgets.MW);
        card.addView(dashedLine(c, 0x551C1917));

        // Totals
        LinearLayout tot = new LinearLayout(c);
        tot.setOrientation(LinearLayout.VERTICAL);
        tot.setPadding(0, Ui.dp(10), 0, Ui.dp(10));
        tot.addView(receiptRow(c, "TOTAL TIME", RecapUi.minutes(r.totalMs) + " " + c.getString(R.string.rc_minutes_word), monoB, ink));
        if (!r.topArtists.isEmpty()) tot.addView(receiptRow(c, "TOP ARTIST", r.topArtists.get(0).name, mono, softInk));
        tot.addView(receiptRow(c, "PLAYS / ARTISTS", String.format(Locale.getDefault(), "%,d / %d", r.plays, r.artists), mono, softInk));
        card.addView(tot, Widgets.MW);
        card.addView(dashedLine(c, 0x551C1917));

        // Procedural barcode
        View barcode = new View(c) {
            private final Paint bp = new Paint();
            private final int[] bars = {2, 1, 3, 1, 2, 2, 1, 3, 1, 1, 2, 3, 1, 2, 1, 2, 3, 1, 2, 1, 3, 2, 1, 2, 1, 3, 1, 2};
            @Override protected void onDraw(Canvas cv) {
                float w = getWidth(), h = getHeight();
                if (w <= 0 || h <= 0) return;
                bp.setColor(ink);
                int units = 0;
                for (int b : bars) units += b + 1;
                float u = Math.min(Ui.dpf(2.4f), w / units);
                float totalW = units * u;
                float x = (w - totalW) / 2f;
                for (int b : bars) {
                    cv.drawRect(x, 0, x + b * u, h, bp);
                    x += (b + 1) * u;
                }
            }
        };
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(32));
        blp.topMargin = Ui.dp(14);
        card.addView(barcode, blp);

        TextView thx = Ui.text(c, "THANK YOU FOR LISTENING", 10f, mono, softInk);
        thx.setGravity(Gravity.CENTER_HORIZONTAL);
        thx.setLetterSpacing(0.16f);
        thx.setPadding(0, Ui.dp(8), 0, 0);
        card.addView(thx, Widgets.MW);
        return card;
    }

    private static View dashedLine(Context c, int color) {
        View v = new View(c) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            {
                p.setStyle(Paint.Style.STROKE);
                p.setColor(color);
                p.setStrokeWidth(Ui.dpf(1));
                p.setPathEffect(new DashPathEffect(new float[]{Ui.dpf(4), Ui.dpf(3)}, 0));
            }
            @Override protected void onDraw(Canvas cv) {
                cv.drawLine(0, getHeight() / 2f, getWidth(), getHeight() / 2f, p);
            }
        };
        v.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(4)));
        return v;
    }

    private static View receiptRow(Context c, String k, String v, Typeface tf, int color) {
        LinearLayout r = new LinearLayout(c);
        r.setPadding(0, Ui.dp(2), 0, Ui.dp(2));
        r.addView(Ui.text(c, k, 11.5f, tf, color), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView vt = Ui.text(c, v, 12f, tf, color);
        vt.setSingleLine(true); vt.setMaxWidth(Ui.dp(170)); vt.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(vt);
        return r;
    }
}
