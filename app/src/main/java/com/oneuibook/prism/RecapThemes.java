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
 *   <li>{@link #REPLAY}: Cinematic album-art aura, blur-to-focus, frosted glass (Apple Music Replay mood).</li>
 *   <li>{@link #WRAPPED}: Bold per-slide color blocks, halftones, hard-shadow stickers, kinetic marquee (Spotify Wrapped mood).</li>
 *   <li>{@link #SCRAPBOOK}: Fanned photo cards, modular bento grid, arch portraits, 4-cut photobooth (YouTube Music mood).</li>
 *   <li>{@link #VINYL}: Spinning LP vinyl, sliding record sleeve, studio VU meter, thermal receipt (NowAndThen original).</li>
 * </ul>
 */
final class RecapThemes {
    private RecapThemes() {}

    static final int REPLAY = 0;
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
            default: return "replay";
        }
    }

    // ------------------------------------------------------------------ background specs & animated backdrop

    static final class BgSpec {
        final int style;     // 0 none (use aura), 1 wrapped, 2 scrapbook, 3 vinyl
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

    /**
     * Full-bleed themed backdrop placed directly over {@link RecapAura}. Smoothly fades out when entering the Blue
     * Hole (or Replay theme) so {@link RecapAura} takes over seamlessly.
     */
    static final class Backdrop extends View {
        private BgSpec spec;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        Backdrop(Context c) {
            super(c);
            setAlpha(0f);
            tp.setTypeface(Ui.heavy);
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
            if (at < 0 && getAlpha() > 0.01f) postInvalidateDelayed(33);
        }

        private void drawWrapped(Canvas cv, float w, float h, float t, int v, String wm) {
            int base, blob1, blob2;
            boolean darkDots = true;
            switch (v % 6) {
                case 0: base = LIME; blob1 = PINK; blob2 = VIOLET; break;
                case 1: base = CORAL; blob1 = YELLOW; blob2 = 0xFFFF2E7A; break;
                case 2: base = VIOLET; blob1 = PINK; blob2 = 0xFF00D4FF; darkDots = false; break;
                case 3: base = CREAM; blob1 = CORAL; blob2 = VIOLET; break;
                case 4: base = 0xFF121218; blob1 = 0xFF2828FF; blob2 = PINK; darkDots = false; break;
                default: base = YELLOW; blob1 = CORAL; blob2 = 0xFF16A34A; break;
            }
            cv.drawColor(base);
            float drift = (float) Math.sin(t * 0.55f) * Ui.dpf(10);
            float drift2 = (float) Math.cos(t * 0.45f) * Ui.dpf(12);
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(v % 6 == 3 ? Ui.alpha(blob1, 0.72f) : blob1);
            cv.drawCircle(w * 0.96f + drift, h * 0.14f + drift2, w * 0.42f, p);
            p.setColor(v % 6 == 3 ? Ui.alpha(blob2, 0.65f) : blob2);
            cv.drawCircle(w * 0.06f - drift, h * 0.88f - drift2, w * 0.36f, p);

            // Subtle crisp halftone dot matrix
            p.setColor(darkDots ? 0x1A000000 : 0x1AFFFFFF);
            float step = Ui.dpf(18);
            for (float y = step * 0.5f; y < h; y += step) {
                float off = ((int) (y / step) % 2 == 0) ? 0 : step * 0.5f;
                for (float x = off; x < w; x += step) {
                    cv.drawCircle(x, y, Ui.dpf(1.5f), p);
                }
            }

            // Bold diagonal graphic accent stripe
            p.setColor(darkDots ? 0x12000000 : 0x14FFFFFF);
            path.reset();
            float y0 = h * 0.68f + drift * 0.4f;
            path.moveTo(-20, y0);
            path.lineTo(w + 20, y0 - h * 0.16f);
            path.lineTo(w + 20, y0 - h * 0.08f);
            path.lineTo(-20, y0 + h * 0.08f);
            path.close();
            cv.drawPath(path, p);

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
            int[][] grads = {
                    {0xFF1D1333, 0xFF331546, 0xFF111827},   // plum dusk
                    {0xFF0E182E, 0xFF1D245A, 0xFF0B1120},   // midnight cobalt
                    {0xFF2B1228, 0xFF441838, 0xFF111426},   // burgundy velvet
                    {0xFF0D2426, 0xFF153746, 0xFF0D1422},   // deep emerald
            };
            int[] g = grads[Math.abs(v) % grads.length];
            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 0, w * 0.4f, h, g, new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, w, h, p);

            // Soft glowing jewel bokeh orbs
            int[] glowCols = {0xFFEC4899, 0xFF38BDF8, 0xFFF59E0B, 0xFF34D399};
            int c1 = glowCols[Math.abs(v) % glowCols.length];
            int c2 = glowCols[(Math.abs(v) + 1) % glowCols.length];
            float rx = w * (0.82f + 0.06f * (float) Math.sin(t * 0.35f));
            float ry = h * (0.18f + 0.04f * (float) Math.cos(t * 0.28f));
            drawGlow(cv, c1, rx, ry, w * 0.65f, 0.36f);
            drawGlow(cv, c2, w * 0.15f, h * 0.85f, w * 0.62f, 0.28f);

            // Subtle magazine ring motif
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(1f));
            p.setColor(0x1AFFFFFF);
            cv.drawCircle(w * 0.5f, h * 0.44f, w * 0.44f, p);
            cv.drawCircle(w * 0.5f, h * 0.44f, w * 0.58f, p);
            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setShader(RecapAura.grain());
            cv.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }

        private void drawVinyl(Canvas cv, float w, float h, float t, int v) {
            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 0, 0, h, new int[]{0xFF1F1A15, VINYL_BG, 0xFF0D0B09},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, w, h, p);
            // Warm studio lamp glow
            drawGlow(cv, v % 2 == 0 ? AMBER : TERRA, w * 0.5f, h * 0.34f, w * 0.85f, 0.18f);
            // Subtle large vinyl groove arcs in the background
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(0.8f));
            p.setColor(0x10FFFFFF);
            float cx = w * 0.5f, cy = h * 0.46f;
            for (int i = 0; i < 6; i++) cv.drawCircle(cx, cy, w * (0.34f + i * 0.085f), p);
            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setShader(RecapAura.grain());
            cv.drawRect(0, 0, w, h, p);
            p.setShader(null);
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

    // ------------------------------------------------------------------ REPLAY custom view: WaveStrip

    /** Animated frosted soundwave equalizer strip for the Replay minutes slide. */
    static final class WaveStrip extends View {
        private static final int BARS = 26;
        private final float[] seeds = new float[BARS];
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        WaveStrip(Context c) {
            super(c);
            setBackground(RecapViews.glass(20));
            for (int i = 0; i < BARS; i++) seeds[i] = 0.25f + 0.75f * (float) Math.abs(Math.sin(i * 0.72 + 0.5));
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float t = (at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born) / 1000f;
            float padX = Ui.dpf(18), padY = Ui.dpf(12);
            float usableW = w - padX * 2, maxH = h - padY * 2;
            float step = usableW / BARS;
            float bw = Math.max(Ui.dpf(2.6f), step * 0.42f);
            float cy = h / 2f;
            int tint = RecapViews.tint(0);
            for (int i = 0; i < BARS; i++) {
                float wave = 0.45f + 0.55f * (float) Math.sin(t * 2.4f + i * 0.48f);
                float bh = Math.max(Ui.dpf(6), maxH * (0.28f + 0.72f * seeds[i] * wave));
                float x = padX + i * step + (step - bw) * 0.5f;
                p.setColor(i % 4 == 0 ? tint : 0xD8FFFFFF);
                cv.drawRoundRect(x, cy - bh / 2f, x + bw, cy + bh / 2f, bw / 2f, bw / 2f, p);
            }
            if (at < 0) postInvalidateDelayed(33);
        }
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

    // ------------------------------------------------------------------ SUMMARY CARDS PER THEME

    /** Themed shareable summary card (Replay / Wrapped / Scrapbook / Vinyl). */
    static View summaryCard(Context c, int theme, RecapStats.Report r, Bitmap bg) {
        switch (theme) {
            case WRAPPED: return wrappedSummaryCard(c, r);
            case SCRAPBOOK: return scrapbookSummaryCard(c, r);
            case VINYL: return vinylSummaryCard(c, r);
            default: return RecapStory.summaryCard(c, r, bg);
        }
    }

    /** Spotify Wrapped style: Acid-lime brutalist concert pass with hard magenta shadow. */
    private static View wrappedSummaryCard(Context c, RecapStats.Report r) {
        LinearLayout card = hardCard(c, LIME, PINK, 2, 7, 10);
        card.setPadding(Ui.dp(20), Ui.dp(18), Ui.dp(20) + Ui.dp(7), Ui.dp(18) + Ui.dp(7));

        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView head = Ui.text(c, RecapUi.period(c, r.period).toUpperCase(Locale.ROOT), 22f, Ui.heavy, INK);
        head.setLetterSpacing(-0.03f);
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
        TextView mins = Ui.text(c, RecapUi.minutes(r.totalMs) + " " + c.getString(R.string.rc_minutes_word), 25f, Ui.heavy, INK);
        mins.setLetterSpacing(-0.03f);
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
        TextView title = Ui.text(c, RecapUi.minutes(r.totalMs) + c.getString(R.string.rc_minutes_word) + topAr, 20f, Ui.heavy, 0xFF18181B);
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
