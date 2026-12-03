package com.oneuibook.prism;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Screen-filling effects for the Recap story: a field of glass bubbles sized by listening time, sticker captions,
 * twinkling sparkles, a period ticker that rolls between years, and growing comparison bars.
 */
final class RecapFx {
    private RecapFx() {}

    /** Glass tints behind the bubbles, picked in turn. */
    private static final int[] TINTS = {0xFF4FD1C5, 0xFF7C5CFF, 0xFFFF5A7A, 0xFF4F8CFF, 0xFFFFB547, 0xFF56D364, 0xFFB57CFF, 0xFFFF7A45};

    // ------------------------------------------------------------------ painted-in-code backgrounds

    static final int SKY = 0, CORAL = 1, LAVENDER = 2, PEACH = 3, MINT = 4, NIGHT = 5, GRID = 6,
            NEON = 7, POP = 8, PAPER = 9, GRAIN = 10, RETRO = 11;

    /** Whether text on this background should be dark. */
    static boolean light(int theme) { return theme == SKY || theme == LAVENDER || theme == PEACH || theme == MINT || theme == PAPER; }

    /**
     * A bright background drawn every frame: a vertical gradient and soft shapes near the edges that keep moving
     * (clouds drift, rays turn, bubbles rise, waves roll, stars twinkle), with a slow push-in like the pictures.
     */
    static final class Field extends View {
        private final int theme;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final long born = System.currentTimeMillis();
        private final Random rnd;
        private final float[][] dots;

        Field(Context c, int theme, long seed) {
            super(c);
            this.theme = theme;
            rnd = new Random(seed);
            dots = new float[theme == NIGHT ? 46 : 9][4];
            for (float[] d : dots) { d[0] = rnd.nextFloat(); d[1] = rnd.nextFloat(); d[2] = 0.5f + rnd.nextFloat(); d[3] = rnd.nextFloat(); }
        }

        private static final int[][] GRAD = {
                {0xFF6FBDFF, 0xFFA9DBFF, 0xFFC9E9FF, 0xFF7CC2FF},    // sky
                {0xFFE8304A, 0xFFFF5A6E, 0xFFFF7F7A, 0xFFF2455E},    // coral
                {0xFFA996FF, 0xFFCBBEFF, 0xFFDCD2FF, 0xFFB3A2FF},    // lavender
                {0xFFFFB79A, 0xFFFFD6C0, 0xFFFFE9DA, 0xFFFFC4AA},    // peach
                {0xFF5ED9B5, 0xFF9DEBD2, 0xFFC4F5E6, 0xFF6EDDBE},    // mint
                {0xFF141238, 0xFF2A2366, 0xFF3A2F80, 0xFF1A1645},    // night
                {0xFF050B26, 0xFF050B26, 0xFF050B26, 0xFF050B26},    // the dark room (the listener types)
                {0xFF07060F, 0xFF0E0B22, 0xFF120C2A, 0xFF07060F},    // neon: near black
                {0xFFFF5A1F, 0xFFFF3D6E, 0xFFFF2E8B, 0xFFFF6A2A},    // pop: hot orange to pink
                {0xFFF4EFE4, 0xFFF1EBDD, 0xFFEFE8D8, 0xFFF3EEE2},    // paper: warm off-white
                {0xFF16161A, 0xFF1D1C22, 0xFF222128, 0xFF121215},    // grain: charcoal
                {0xFF2B1055, 0xFF7A1E6E, 0xFFE0475B, 0xFFFF9A3C}};   // retro: dusk bands

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            float t = (System.currentTimeMillis() - born) / 1000f;
            float zoom = 1f + 0.04f * Math.min(1f, t / 6.5f);
            cv.save();
            cv.scale(zoom, zoom, w / 2f, h / 2f);
            p.setColor(0xFFFFFFFF);   // a shader still takes the paint's alpha: reset what the shapes left behind
            p.setStyle(Paint.Style.FILL);
            if (theme == GRID)   // the listener types' room, so it carries on past the page on wide screens
                p.setShader(new LinearGradient(0, 0, 0, h, new int[]{0xFF050B26, 0xFF08113A, 0xFF0B1748, 0xFF1A2C78, 0xFF1A2C78, 0xFF101D55},
                        new float[]{0f, 0.4f, 0.6f, 0.7f, 0.88f, 1f}, Shader.TileMode.CLAMP));
            else p.setShader(new LinearGradient(0, 0, 0, h, GRAD[theme], new float[]{0f, 0.4f, 0.62f, 1f}, Shader.TileMode.CLAMP));
            cv.drawRect(-w * 0.1f, -h * 0.1f, w * 1.1f, h * 1.1f, p);
            p.setShader(null);
            switch (theme) {
                case SKY: clouds(cv, w, h, t); break;
                case CORAL: rays(cv, w, h, t); break;
                case LAVENDER: bubbles(cv, w, h, t); break;
                case PEACH: blobs(cv, w, h, t); break;
                case MINT: waves(cv, w, h, t); break;
                case GRID: break;
                case NEON: neon(cv, w, h, t); break;
                case POP: pop(cv, w, h, t); break;
                case PAPER: paper(cv, w, h, t); break;
                case GRAIN: grain(cv, w, h, t); break;
                case RETRO: retro(cv, w, h, t); break;
                default: stars(cv, w, h, t);
            }
            cv.restore();
            // a light shade at the top keeps the progress bar and close button readable
            p.setColor(0xFFFFFFFF);
            p.setShader(new LinearGradient(0, 0, 0, h * 0.12f, 0x40000000, 0x00000000, Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, w, h * 0.12f, p);
            p.setShader(null);
            postInvalidateOnAnimation();
        }

        private void soft(Canvas cv, float x, float y, float r, int color) {
            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new RadialGradient(x, y, r, new int[]{color, Ui.alpha(color, 0.55f), color & 0x00FFFFFF},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(x, y, r, p);
            p.setShader(null);
        }

        private void clouds(Canvas cv, float w, float h, float t) {
            for (int i = 0; i < dots.length; i++) {
                float[] d = dots[i];
                boolean top = i % 2 == 0;
                float x = ((d[0] + t * 0.012f * d[2]) % 1.3f - 0.15f) * w;
                float y = top ? h * (0.02f + d[1] * 0.16f) : h * (0.84f + d[1] * 0.16f);
                float r = w * (0.22f + 0.12f * d[2]);
                soft(cv, x, y, r, 0xE6FFFFFF);
                soft(cv, x + r * 0.6f, y + r * 0.1f, r * 0.75f, 0xCCFFFFFF);
            }
            p.setColor(0x26FFFFFF);
            p.setStrokeWidth(w * 0.05f);
            p.setStrokeCap(Paint.Cap.ROUND);
            float off = (t * 0.03f) % 1f;
            cv.drawLine(-w * 0.2f + off * w * 0.3f, h * 0.35f, w * 0.5f + off * w * 0.3f, h * 0.12f, p);
            cv.drawLine(w * 0.5f - off * w * 0.3f, h * 0.92f, w * 1.2f - off * w * 0.3f, h * 0.70f, p);
        }

        private void rays(Canvas cv, float w, float h, float t) {
            float cx = w / 2f, cy = h * 0.45f, R = Math.max(w, h) * 1.2f;
            cv.save();
            cv.rotate(t * 4f, cx, cy);
            p.setColor(0x14FFFFFF);
            for (int i = 0; i < 16; i += 2) {
                path.reset();
                path.moveTo(cx, cy);
                double a1 = i * Math.PI / 8, a2 = (i + 1) * Math.PI / 8;
                path.lineTo(cx + (float) Math.cos(a1) * R, cy + (float) Math.sin(a1) * R);
                path.lineTo(cx + (float) Math.cos(a2) * R, cy + (float) Math.sin(a2) * R);
                path.close();
                cv.drawPath(path, p);
            }
            cv.restore();
            soft(cv, cx, cy, w * 0.75f, 0x40FFFFFF);
        }

        private void bubbles(Canvas cv, float w, float h, float t) {
            for (int i = 0; i < dots.length; i++) {
                float[] d = dots[i];
                float r = w * (0.08f + 0.14f * d[2] * d[2]);
                float x = (i % 2 == 0 ? d[0] * 0.28f : 0.72f + d[0] * 0.28f) * w;
                float y = h * 1.1f - ((d[1] + t * 0.025f * (1.4f - d[2] * 0.5f)) % 1.25f) * h;
                soft(cv, x, y, r, 0x33FFFFFF);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(2f, r * 0.05f));
                p.setColor(0x80FFFFFF);
                cv.drawCircle(x, y, r * 0.92f, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0x99FFFFFF);
                cv.drawCircle(x - r * 0.4f, y - r * 0.45f, r * 0.12f, p);
            }
        }

        private void blobs(Canvas cv, float w, float h, float t) {
            float b1 = 1f + 0.06f * (float) Math.sin(t * 0.9f), b2 = 1f + 0.06f * (float) Math.sin(t * 0.7f + 2f);
            soft(cv, w * 0.95f, h * 0.08f, w * 0.7f * b1, 0x99FF7A8A);
            soft(cv, w * 0.02f, h * 0.92f, w * 0.75f * b2, 0x8CFF9A7A);
            soft(cv, w * 0.15f, h * 0.18f, w * 0.35f, 0x66FFFFFF);
        }

        private void waves(Canvas cv, float w, float h, float t) {
            for (int band = 0; band < 4; band++) {
                boolean top = band < 2;
                float base = top ? h * (0.05f + band * 0.07f) : h * (0.80f + (band - 2) * 0.08f);
                float amp = h * 0.025f, ph = t * (0.6f + band * 0.15f) + band;
                path.reset();
                path.moveTo(-10, top ? -10 : h + 10);
                for (float x = -10; x <= w + 10; x += w / 24f)
                    path.lineTo(x, base + (float) Math.sin(x / w * Math.PI * 2 + ph) * amp);
                path.lineTo(w + 10, top ? -10 : h + 10);
                path.close();
                p.setColor(band % 2 == 0 ? 0x40FFFFFF : 0x2EFFFFFF);
                cv.drawPath(path, p);
            }
        }

        // ---- the darker, louder and textured ones

        /** Near black with big blurred neon glows (magenta, cyan, violet) drifting slowly, and faint scan lines. */
        private void neon(Canvas cv, float w, float h, float t) {
            int[] cols = {0xCCFF2BD6, 0xCC00E5FF, 0xAA7C4DFF};
            for (int i = 0; i < 3; i++) {
                float x = w * (0.2f + 0.6f * (float) (0.5 + 0.5 * Math.sin(t * 0.21 + i * 2.1)));
                float y = h * (0.15f + 0.7f * (float) (0.5 + 0.5 * Math.cos(t * 0.17 + i * 1.7)));
                soft(cv, x, y, w * 0.75f, Ui.alpha(cols[i], 0.42f));
            }
            p.setShader(null);
            p.setColor(0x10FFFFFF);
            float step = Ui.dpf(3);
            for (float y = (t * Ui.dpf(6)) % step; y < h; y += step) cv.drawRect(0, y, w, y + 1, p);
        }

        /** Hot orange to pink with comic halftone dots growing into two corners. */
        private void pop(Canvas cv, float w, float h, float t) {
            p.setShader(null);
            p.setColor(0x33FFF2B0);
            float g = Ui.dpf(14);
            float off = (t * Ui.dpf(4)) % g;
            for (float y = -g; y < h + g; y += g) {
                for (float x = -g; x < w + g; x += g) {
                    float px = x + ((int) (y / g) % 2 == 0 ? 0 : g / 2) + off, py = y;
                    float d1 = (float) Math.hypot(px, py) / (w * 1.1f), d2 = (float) Math.hypot(w - px, h - py) / (w * 1.1f);
                    float r = Math.max(0, 1 - Math.min(d1, d2)) * g * 0.46f;
                    if (r > 0.6f) cv.drawCircle(px, py, r, p);
                }
            }
            // a bold stripe across
            p.setColor(0x22FFFFFF);
            path.reset();
            float y0 = h * 0.62f + (float) Math.sin(t * 0.5) * h * 0.01f;
            path.moveTo(-10, y0); path.lineTo(w + 10, y0 - h * 0.18f); path.lineTo(w + 10, y0 - h * 0.1f); path.lineTo(-10, y0 + h * 0.08f); path.close();
            cv.drawPath(path, p);
        }

        private android.graphics.Bitmap noise;

        /** A tile of random grain, made once. */
        private android.graphics.BitmapShader grainShader(int dark) {
            if (noise == null) {
                int n = 192;
                int[] px = new int[n * n];
                Random r = new Random(11);
                for (int i = 0; i < px.length; i++) {
                    int v = r.nextInt(256);
                    px[i] = dark != 0 ? ((r.nextInt(100) < 50 ? 0xFFFFFFFF : 0xFF000000) & 0x00FFFFFF) | ((v * 40 / 255) << 24)
                            : (0x00000000) | ((v * 30 / 255) << 24);
                }
                noise = android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888);
            }
            return new android.graphics.BitmapShader(noise, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        }

        /** Warm paper with grain, and risograph shapes in two inks printed slightly out of register. */
        private void paper(Canvas cv, float w, float h, float t) {
            float wob = (float) Math.sin(t * 0.6) * Ui.dpf(2);
            p.setShader(null);
            p.setColor(0x55FF5A5F);   // red ink
            cv.drawCircle(w * 0.86f + wob, h * 0.12f, w * 0.34f, p);
            cv.drawRect(-w * 0.1f, h * 0.8f, w * 0.42f + wob, h * 1.1f, p);
            p.setColor(0x553B5BDB);   // blue ink, a little off
            cv.drawCircle(w * 0.86f - Ui.dpf(7), h * 0.12f + Ui.dpf(5) - wob, w * 0.3f, p);
            path.reset();
            path.moveTo(w * 0.55f, h * 1.05f); path.lineTo(w * 1.1f, h * 0.7f + wob); path.lineTo(w * 1.1f, h * 1.05f); path.close();
            cv.drawPath(path, p);
            p.setShader(grainShader(0));
            cv.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }

        /** Charcoal with moving film grain, a slow spotlight and a vignette. */
        private void grain(Canvas cv, float w, float h, float t) {
            float sx = w * (0.5f + 0.35f * (float) Math.sin(t * 0.35)), sy = h * 0.38f;
            soft(cv, sx, sy, w * 0.9f, 0x30FFE9C7);
            cv.save();
            cv.translate((t * 977) % 192, (t * 613) % 192);   // the grain dances
            p.setShader(grainShader(1));
            cv.drawRect(-192, -192, w + 192, h + 192, p);
            cv.restore();
            p.setShader(new android.graphics.RadialGradient(w / 2, h / 2, Math.max(w, h) * 0.75f, new int[]{0x00000000, 0x00000000, 0xAA000000},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            cv.drawRect(-w * 0.1f, -h * 0.1f, w * 1.1f, h * 1.1f, p);
            p.setShader(null);
        }

        /** Dusk in hard bands, a half sun sinking behind them, the bands rippling a little. */
        private void retro(Canvas cv, float w, float h, float t) {
            int[] band = {0xFF3A1466, 0xFF5E1A72, 0xFF8E2170, 0xFFC13466, 0xFFE8505B, 0xFFFF7A45, 0xFFFFA63D};
            float top = h * 0.74f, bh = (h - top) / band.length;   // low, under the page's object
            p.setShader(null);
            p.setColor(0xFFFFC24A);
            cv.drawCircle(w / 2, top + bh * 0.4f, w * 0.3f, p);
            for (int i = 0; i < band.length; i++) {
                float y = top + i * bh + (float) Math.sin(t * 0.8 + i) * Ui.dpf(2);
                p.setColor(band[i]);
                cv.drawRect(-10, y, w + 10, y + bh * (0.55f + 0.45f * i / band.length) , p);
            }
        }

        private void stars(Canvas cv, float w, float h, float t) {
            soft(cv, w * 0.5f, h * 0.05f, w * 0.8f, 0x408F7CFF);
            for (float[] d : dots) {
                float a = 0.35f + 0.65f * (float) Math.abs(Math.sin(t * (0.6f + d[2]) + d[3] * 6));
                p.setColor(Ui.alpha(0xFFFFFFFF, a));
                cv.drawCircle(d[0] * w, d[1] * h, Ui.dpf(0.8f + d[2] * 1.2f), p);
            }
        }
    }

    /** Dark ink for text that was white, for the bright backgrounds; views tagged "keep" (and below) stay as they are. */
    static final int INK = 0x1A1730;

    static void inkify(View v) {
        if ("keep".equals(v.getTag())) return;
        if (v instanceof Bars) { ((Bars) v).ink = true; return; }
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            int c = t.getCurrentTextColor();
            if ((c & 0xFFFFFF) == 0xFFFFFF) t.setTextColor((c & 0xFF000000) | INK);
            if (t.getBackground() == null && t.getShadowRadius() > 0) t.setShadowLayer(0, 0, 0, 0);
            return;
        }
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) inkify(((ViewGroup) v).getChildAt(i));
    }

    // ------------------------------------------------------------------ sticker caption

    /** A white box with a dark outline and bold dark text, like a label stuck on the screen. */
    static TextView sticker(Context c, String s, float sp) {
        TextView t = Ui.text(c, s, sp, Ui.heavy, 0xFF111111);
        t.setSingleLine(false);
        t.setGravity(Gravity.CENTER);
        t.setLineSpacing(0, 1.12f);
        t.setPadding(Ui.dp(18), Ui.dp(12), Ui.dp(18), Ui.dp(12));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(0xFFFFFFFF);
        g.setStroke(Ui.dp(2), 0xFF111111);
        g.setCornerRadius(Ui.dpf(4));
        t.setBackground(g);
        t.setElevation(Ui.dpf(6));
        return t;
    }

    // ------------------------------------------------------------------ bubbles

    /**
     * Artists as glass bubbles, area by listening time, packed from the middle outwards; the outer ones run off the
     * screen edges so the field fills it. Each pops in by rank, then drifts on its own.
     */
    static final class Bubbles extends FrameLayout {
        private final List<RecapStats.Rank> list;
        private final List<View> bubbles = new ArrayList<>();
        private final List<ValueAnimator> running = new ArrayList<>();
        private boolean placed;

        Bubbles(Context c, List<RecapStats.Rank> artists, int max) {
            super(c);
            setClipChildren(false);
            list = new ArrayList<>(artists.subList(0, Math.min(max, artists.size())));
            for (int i = 0; i < list.size(); i++) {
                FrameLayout b = new FrameLayout(c);
                b.setClipChildren(false);
                // the picture alone, no rim or gloss: a soft shadow lifts it off the background
                View back = new View(c);
                b.addView(back);
                Img.ArtView a = new Img.ArtView(c, 0);
                a.circle = true;
                a.setElevation(Ui.dpf(8));
                a.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
                android.graphics.drawable.GradientDrawable o = new android.graphics.drawable.GradientDrawable();
                o.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                o.setColor(0x33000000);
                a.setBackground(o);
                b.addView(a);
                b.addView(new View(c));
                b.setTag(a);
                bubbles.add(b);
                addView(b);
            }
        }

        private static android.graphics.drawable.GradientDrawable circle(int color) {
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            g.setColors(new int[]{Ui.mix(color, 0xFFFFFFFF, 0.35f), color});
            g.setGradientType(android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT);
            g.setGradientRadius(Ui.dpf(160));
            return g;
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int w = r - l, h = b - t;
            if (w == 0 || h == 0) return;
            if (!placed || changed) place(w, h);
        }

        /** Greedy packing: biggest first in the middle, each next one at the first free spot on a spiral. */
        private void place(int w, int h) {
            placed = true;
            int n = list.size();
            if (n == 0) return;
            double total = 0;
            for (RecapStats.Rank a : list) total += Math.max(1, a.ms);
            // fill about 70 % of the field; the biggest is never wider than 62 % of the width
            float[] rad = new float[n];
            double area = w * (double) h * 0.70;
            for (int i = 0; i < n; i++) rad[i] = (float) Math.sqrt(area * Math.max(1, list.get(i).ms) / total / Math.PI);
            float cap = w * 0.31f;
            if (rad[0] > cap) { float k = cap / rad[0]; for (int i = 0; i < n; i++) rad[i] *= k; }
            float minR = Ui.dpf(26);
            for (int i = 0; i < n; i++) rad[i] = Math.max(minR, rad[i]);
            float gap = Ui.dpf(5);
            float[] x = new float[n], y = new float[n];
            Random rnd = new Random(n * 31L + w);
            float cx = w / 2f, cy = h / 2f;
            for (int i = 0; i < n; i++) {
                if (i == 0) { x[0] = cx; y[0] = cy; continue; }
                boolean ok = false;
                double ang = rnd.nextDouble() * Math.PI * 2;
                for (float d = 0; d < Math.max(w, h) * 1.2f && !ok; d += Ui.dpf(3)) {
                    for (int k = 0; k < 12 && !ok; k++) {
                        double a2 = ang + k * Math.PI / 6 + d * 0.02;
                        float px = cx + (float) Math.cos(a2) * d, py = cy + (float) Math.sin(a2) * d * 1.15f;
                        // may run off the sides by up to 40 % of its size, never past the top or bottom
                        if (px < -rad[i] * 0.4f || px > w + rad[i] * 0.4f || py < rad[i] || py > h - rad[i]) continue;
                        boolean free = true;
                        for (int j = 0; j < i && free; j++) {
                            float dx = px - x[j], dy = py - y[j];
                            if (dx * dx + dy * dy < (rad[i] + rad[j] + gap) * (rad[i] + rad[j] + gap)) free = false;
                        }
                        if (free) { x[i] = px; y[i] = py; ok = true; }
                    }
                }
                if (!ok) { x[i] = -9999; y[i] = -9999; }
            }
            for (int i = 0; i < n; i++) {
                View b = bubbles.get(i);
                int s = Math.round(rad[i] * 2);
                if (x[i] < -9000) { b.setVisibility(GONE); continue; }
                b.measure(MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY));
                int bx = Math.round(x[i] - rad[i]), by = Math.round(y[i] - rad[i]);
                b.layout(bx, by, bx + s, by + s);
                ViewGroup g = (ViewGroup) b;
                int inset = 0;
                g.getChildAt(0).layout(0, 0, s, s);
                g.getChildAt(1).layout(inset, inset, s - inset, s - inset);
                g.getChildAt(2).layout(0, 0, s, s);
                Img.ArtView a = (Img.ArtView) b.getTag();
                a.radius = (s - 2 * inset) / 2f;
                a.setUrl(list.get(i).art);
            }
            animateIn();
        }

        @Override protected void onMeasure(int ws, int hs) {
            setMeasuredDimension(MeasureSpec.getSize(ws), MeasureSpec.getSize(hs));
        }

        private void animateIn() {
            for (ValueAnimator a : running) a.cancel();
            running.clear();
            for (int i = 0; i < bubbles.size(); i++) {
                View b = bubbles.get(i);
                b.setScaleX(0f); b.setScaleY(0f);
                final int k = i;
                b.animate().scaleX(1f).scaleY(1f).setStartDelay(150 + i * 70L).setDuration(560)
                        .setInterpolator(new Ui.Overshoot(1.6f)).withEndAction(() -> drift(b, k)).start();
            }
        }

        private void drift(View b, int k) {
            if (!isAttachedToWindow()) return;
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            a.setDuration(3600 + (k % 5) * 500L);
            a.setRepeatCount(ValueAnimator.INFINITE);
            a.setInterpolator(new LinearInterpolator());
            final float amp = Ui.dpf(3 + (k % 3) * 2);
            final double ph = k * 1.7;
            a.addUpdateListener(v -> {
                double t = (float) v.getAnimatedValue() * Math.PI * 2 + ph;
                b.setTranslationX((float) Math.cos(t) * amp * 0.6f);
                b.setTranslationY((float) Math.sin(t) * amp);
            });
            a.start();
            running.add(a);
        }

        @Override protected void onDetachedFromWindow() {
            for (ValueAnimator a : running) a.cancel();
            running.clear();
            super.onDetachedFromWindow();
        }
    }

    /** The glass: dark rim, soft inner shade, and a bright highlight at the top left. */
    static final class Gloss extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF o = new RectF();

        Gloss(Context c) { super(c); }

        @Override protected void onDraw(Canvas cv) {
            float s = getWidth(), r = s / 2f;
            if (s <= 0) return;
            p.setStyle(Paint.Style.FILL);
            p.setShader(new RadialGradient(r * 0.85f, r * 0.8f, r * 1.15f,
                    new int[]{0x00000000, 0x00000000, 0x40000000}, new float[]{0f, 0.72f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(r, r, r, p);
            p.setShader(new LinearGradient(0, 0, 0, s * 0.5f, 0xB3FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            o.set(s * 0.17f, s * 0.07f, s * 0.67f, s * 0.36f);
            cv.save();
            cv.rotate(-28, o.centerX(), o.centerY());
            cv.drawOval(o, p);
            cv.restore();
            p.setShader(null);
            p.setColor(0x99FFFFFF);
            cv.drawCircle(s * 0.74f, s * 0.78f, s * 0.035f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1.5f, s * 0.012f));
            p.setColor(0x66FFFFFF);
            cv.drawCircle(r, r, r - p.getStrokeWidth() / 2, p);
        }
    }

    // ------------------------------------------------------------------ sparkles

    /** Four-pointed stars that twinkle in and out across the page. */
    static final class Sparkles extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path star = new Path();
        private final float[] sx, sy, ss, sp;
        private final long born = System.currentTimeMillis();

        Sparkles(Context c, int n, long seed) { this(c, n, seed, 0xFFFFFFFF); }

        Sparkles(Context c, int n, long seed, int color) {
            super(c);
            Random r = new Random(seed);
            sx = new float[n]; sy = new float[n]; ss = new float[n]; sp = new float[n];
            for (int i = 0; i < n; i++) {
                sx[i] = r.nextFloat(); sy[i] = 0.08f + r.nextFloat() * 0.86f;
                ss[i] = 5 + r.nextFloat() * 9; sp[i] = r.nextFloat();
            }
            p.setColor(color);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float t = (System.currentTimeMillis() - born) / 1000f;
            for (int i = 0; i < sx.length; i++) {
                float phase = (t * 0.55f + sp[i]) % 1f;
                float a = (float) Math.max(0, Math.sin(phase * Math.PI));
                if (a <= 0.02f) continue;
                float s = Ui.dpf(ss[i]) * (0.5f + 0.5f * a);
                p.setAlpha(Math.round(235 * a));
                drawStar(cv, sx[i] * w, sy[i] * h, s, phase * 40f);
            }
            postInvalidateOnAnimation();
        }

        private void drawStar(Canvas cv, float x, float y, float s, float rot) {
            star.reset();
            float k = s * 0.22f;
            star.moveTo(0, -s);
            star.quadTo(k * 0.3f, -k * 0.3f, s, 0);
            star.quadTo(k * 0.3f, k * 0.3f, 0, s);
            star.quadTo(-k * 0.3f, k * 0.3f, -s, 0);
            star.quadTo(-k * 0.3f, -k * 0.3f, 0, -s);
            cv.save();
            cv.translate(x, y);
            cv.rotate(rot);
            cv.drawPath(star, p);
            cv.restore();
        }
    }

    // ------------------------------------------------------------------ period ticker

    /**
     * A lit sign showing a period label that rolls like a slot reel: through the given labels and back to the first,
     * landing with a little bounce.
     */
    static final class Ticker extends FrameLayout {
        private final TextView a, b;
        private final String[] seq;

        Ticker(Context c, String[] seq, float sp) {
            super(c);
            this.seq = seq;
            setClipChildren(true);
            setBackground(Ui.round(0xFFE8304A, 22));
            setElevation(Ui.dpf(10));
            setPadding(Ui.dp(22), Ui.dp(10), Ui.dp(22), Ui.dp(10));
            setTag("keep");
            a = Ui.text(c, seq[0], sp, Ui.heavy, 0xFFFFFFFF);
            b = Ui.text(c, seq[0], sp, Ui.heavy, 0xFFFFFFFF);
            for (TextView v : new TextView[]{a, b}) {
                v.setGravity(Gravity.CENTER);
                v.setLetterSpacing(-0.02f);
                v.setShadowLayer(Ui.dpf(8), 0, 0, 0x99FFD0D6);
                addView(v, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            }
            b.setVisibility(INVISIBLE);
        }

        /** Rolls through every label, then back to the first; {@code done} runs when it has landed. */
        void roll(long startDelay, Runnable done) {
            List<String> steps = new ArrayList<>();
            for (int i = 1; i < seq.length; i++) steps.add(seq[i]);
            for (int i = seq.length - 2; i >= 0; i--) steps.add(seq[i]);
            postDelayed(() -> step(steps, 0, done), startDelay);
        }

        private void step(List<String> steps, int i, Runnable done) {
            if (!isAttachedToWindow()) return;
            if (i >= steps.size()) { if (done != null) done.run(); return; }
            boolean last = i == steps.size() - 1;
            float h = getHeight();
            b.setText(steps.get(i));
            b.setVisibility(VISIBLE);
            b.setTranslationY(-h);
            long ms = last ? 420 : 240;
            a.animate().translationY(h).setDuration(ms).setInterpolator(Ui.STANDARD).start();
            b.animate().translationY(0).setDuration(ms).setInterpolator(last ? new Ui.Overshoot(2f) : Ui.STANDARD).withEndAction(() -> {
                a.setText(steps.get(i));
                a.setTranslationY(0);
                b.setVisibility(INVISIBLE);
                postDelayed(() -> step(steps, i + 1, done), last ? 0 : 520);
            }).start();
        }
    }

    // ------------------------------------------------------------------ comparison bars

    /** Two bars, the earlier period first; the current one grows after it, past it or short of it. */
    static final class Bars extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String[] labels, values;
        private final long[] ms;
        private float fPrev, fCur;
        /** Drawn on a bright background: dark labels. */
        boolean ink;

        Bars(Context c, String prevLabel, long prevMs, String curLabel, long curMs) {
            super(c);
            labels = new String[]{prevLabel, curLabel};
            ms = new long[]{prevMs, curMs};
            values = new String[]{RecapUi.dur(c, prevMs), RecapUi.dur(c, curMs)};
            tp.setTypeface(Ui.bold);
        }

        void play(long delay) {
            postDelayed(() -> Ui.animate(0f, 1f, 700, Ui.DECEL, a -> { fPrev = (float) a.getAnimatedValue(); invalidate(); }), delay);
            postDelayed(() -> Ui.animate(0f, 1f, 900, Ui.DECEL, a -> { fCur = (float) a.getAnimatedValue(); invalidate(); }), delay + 650);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), rowH = getHeight() / 2f;
            long max = Math.max(1, Math.max(ms[0], ms[1]));
            float labelW = Ui.dpf(0);
            for (int i = 0; i < 2; i++) {
                float f = i == 0 ? fPrev : fCur;
                float top = i * rowH + Ui.dpf(26), bh = Math.min(rowH - Ui.dpf(34), Ui.dpf(30));
                tp.setColor(ink ? 0xE6000000 | INK : RecapViews.SOFT);
                tp.setTypeface(Ui.regular);
                tp.setTextSize(Ui.dpf(14));
                cv.drawText(labels[i], labelW, top - Ui.dpf(8), tp);
                float full = (w - Ui.dpf(4)) * ms[i] / max;
                float bw = Math.max(bh, full * f);
                // flat: this period white, the one before faint
                p.setColor(ink ? (i == 0 ? 0x59000000 | INK : 0xFF000000 | INK) : (i == 0 ? 0x47FFFFFF : RecapViews.tint(0)));
                float rr = Ui.dpf(6);
                if (f > 0) cv.drawRoundRect(0, top, bw, top + bh, rr, rr, p);
                if (f > 0.2f) {
                    tp.setTextSize(Ui.dpf(15));
                    tp.setTypeface(Ui.bold);
                    float tw = tp.measureText(values[i]);
                    // inside the bar's end when it fits, else just after it
                    boolean inside = tw + Ui.dpf(28) <= bw;
                    tp.setColor(inside && i == 1 && !ink ? 0xFF111111 : (ink ? 0xFF000000 | INK : 0xFFFFFFFF));
                    tp.setAlpha(Math.round(255 * Math.min(1f, (f - 0.2f) * 2)));
                    float tx = inside ? bw - tw - Ui.dpf(14) : bw + Ui.dpf(10);
                    cv.drawText(values[i], tx, top + bh / 2 + Ui.dpf(5), tp);
                }
            }
        }
    }
}
