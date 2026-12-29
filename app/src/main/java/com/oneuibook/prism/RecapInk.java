package com.oneuibook.prism;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * A small drawing kit for the Recap's illustrated cards, on a canvas 360 units wide. Shapes are given as SVG path
 * data and colours as #rrggbb / #rrggbbaa, so the pictures can be kept as compactly as they were drawn.
 */
final class RecapInk {
    static final String IVORY = "#fff8e9", GOLD = "#ffdc8c", ICE = "#d2e8ff", MINT = "#90e7cf", LILA = "#bebaff", NAVY = "#16264c", K = "#181818";
    static final double PI = Math.PI;

    Canvas cv;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG),
            text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG), pic = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF box = new RectF();
    private double seed = 8724;
    /** Everything drawn is multiplied by this. */
    float alpha = 1f;
    /** Small print grows with the phone's text size, as far as the cards have room. */
    float grow = 1f;

    RecapInk(Canvas cv) {
        this.cv = cv;
        stroke.setStyle(Paint.Style.STROKE);
    }

    // ------------------------------------------------------------------ numbers

    void seed(double s) { seed = s; }

    /** 0..1, the same row of numbers for the same seed. */
    double rnd() { seed = seed * 16807 % 22.3283647; return seed / 22.3283647; }

    static float ease(double x) { x = x < 0 ? 0 : x > 1 ? 1 : x; return (float) (x * x * (3 - 2 * x)); }

    static float cl(double x) { return (float) (x < 0 ? 0 : x > 1 ? 1 : x); }

    static double sin(double x) { return Math.sin(x); }

    static double cos(double x) { return Math.cos(x); }

    private static final HashMap<String, Integer> COLORS = new HashMap<>();

    static int color(String s) {
        synchronized (COLORS) {
            Integer v = COLORS.get(s);
            if (v == null) {
                long n = Long.parseLong(s.substring(1), 16);
                v = s.length() == 9 ? (int) ((n >> 8) | (n & 0xFF) << 24) : (int) (n | 0xFF000000L);
                COLORS.put(s, v);
            }
            return v;
        }
    }

    private int tint(int c) { return alpha >= 1f ? c : (Math.round((c >>> 24) * Math.max(0f, alpha)) << 24) | (c & 0xFFFFFF); }

    // ------------------------------------------------------------------ groups

    RecapInk save() { cv.save(); return this; }

    RecapInk move(double x, double y) { cv.translate((float) x, (float) y); return this; }

    RecapInk rot(double a) { cv.rotate((float) a); return this; }

    RecapInk rot(double a, double x, double y) { cv.rotate((float) a, (float) x, (float) y); return this; }

    RecapInk scale(double s) { cv.scale((float) s, (float) s); return this; }

    RecapInk scale(double x, double y) { cv.scale((float) x, (float) y); return this; }

    void restore() { cv.restore(); }

    // ------------------------------------------------------------------ shapes

    void rect(double x, double y, double w, double h, String c) { rect(x, y, w, h, c, 0); }

    void rect(double x, double y, double w, double h, String c, double r) {
        fill.setColor(tint(color(c)));
        box.set((float) x, (float) y, (float) (x + w), (float) (y + h));
        if (r > 0) cv.drawRoundRect(box, (float) r, (float) r, fill); else cv.drawRect(box, fill);
    }

    void dot(double x, double y, double r, String c) {
        fill.setColor(tint(color(c)));
        cv.drawCircle((float) x, (float) y, (float) r, fill);
    }

    void ell(double x, double y, double rx, double ry, String c) {
        fill.setColor(tint(color(c)));
        box.set((float) (x - rx), (float) (y - ry), (float) (x + rx), (float) (y + ry));
        cv.drawOval(box, fill);
    }

    void ring(double x, double y, double r, String c, double w) {
        stroke.setColor(tint(color(c)));
        stroke.setStrokeWidth((float) w);
        cv.drawCircle((float) x, (float) y, (float) r, stroke);
    }

    void path(String d, String c) { path(svg(d), c); }

    void path(Path d, String c) { fill.setColor(tint(color(c))); cv.drawPath(d, fill); }

    void line(String d, String c, double w) { line(svg(d), c, w); }

    void line(Path d, String c, double w) {
        stroke.setColor(tint(color(c)));
        stroke.setStrokeWidth((float) w);
        cv.drawPath(d, stroke);
    }

    /** Round ends and corners for the lines that follow. */
    void round(boolean on) {
        stroke.setStrokeCap(on ? Paint.Cap.ROUND : Paint.Cap.BUTT);
        stroke.setStrokeJoin(on ? Paint.Join.ROUND : Paint.Join.MITER);
    }

    void star(double x, double y, double s, String c) {
        save().move(x, y).scale(s);
        path("M0 -1 Q.05 -.06 .77 0 Q.05 .06 0 1 Q-.05 .06 -.77 0 Q-.05 -.06 0 -1", c);
        restore();
    }

    void tree(double x, double y, double s, String c) {
        save().move(x, y).scale(s);
        path("M0 -84L-13 -50 -7 -53 -21 -27 -12 -31 -27 -5 -2 -9 -2 0 2 0 2 -9 27 -5 12 -31 21 -27 7 -53 13 -50Z", c);
        restore();
    }

    private static int[] colors(String... cs) { int[] out = new int[cs.length]; for (int i = 0; i < cs.length; i++) out[i] = color(cs[i]); return out; }

    /** A box filled from its top to its bottom with these colours, evenly spaced. */
    void fade(double x, double y, double w, double h, String... cs) {
        fill.setColor(tint(0xFF000000));
        fill.setShader(new LinearGradient(0, (float) y, 0, (float) (y + h), colors(cs), null, Shader.TileMode.CLAMP));
        cv.drawRect((float) x, (float) y, (float) (x + w), (float) (y + h), fill);
        fill.setShader(null);
    }

    void fade(Path d, String... cs) {
        d.computeBounds(box, true);
        fill.setColor(tint(0xFF000000));
        fill.setShader(new LinearGradient(0, box.top, 0, box.bottom, colors(cs), null, Shader.TileMode.CLAMP));
        cv.drawPath(d, fill);
        fill.setShader(null);
    }

    void glow(double x, double y, double r, String... cs) {
        fill.setColor(tint(0xFF000000));
        fill.setShader(new RadialGradient((float) x, (float) y, (float) r, colors(cs), null, Shader.TileMode.CLAMP));
        cv.drawCircle((float) x, (float) y, (float) r, fill);
        fill.setShader(null);
    }

    void bitmap(Bitmap b, double x, double y, double w, double h) {
        if (b == null || b.isRecycled()) return;
        box.set((float) x, (float) y, (float) (x + w), (float) (y + h));
        pic.setAlpha(Math.round(255 * cl(alpha)));
        cv.drawBitmap(b, null, box, pic);
        pic.setAlpha(255);
    }

    // ------------------------------------------------------------------ words

    static final int LEFT = 0, CENTRE = 1, RIGHT = 2;

    /** One line of text on its baseline. */
    void text(String s, double x, double y, double size, String c, Typeface tf, int side) { text(s, x, y, size, c, tf, side, 0); }

    void text(String s, double x, double y, double size, String c, Typeface tf, int side, double spacing) {
        style(size, tf, spacing);
        text.setColor(tint(color(c)));
        text.setTextAlign(side == LEFT ? Paint.Align.LEFT : side == RIGHT ? Paint.Align.RIGHT : Paint.Align.CENTER);
        cv.drawText(s, (float) x, (float) y, text);
    }

    private void style(double size, Typeface tf, double spacing) {
        text.setTypeface(tf);
        text.setTextSize((float) (size <= 20 ? size * grow : size));
        text.setLetterSpacing((float) (spacing / size));
    }

    float width(String s, double size, Typeface tf, double spacing) {
        style(size, tf, spacing);
        return text.measureText(s);
    }

    /** The largest size from {@code size} down to {@code min} at which the text fits the width. */
    double fit(String s, double size, double min, Typeface tf, double max) {
        for (int i = 0; i < 3 && size > min; i++) {   // more than once: small print is enlarged with the text size
            double w = width(s, size, tf, 0);
            if (w <= max) break;
            size = Math.max(min, size * max / w);
        }
        return size;
    }

    /** Cuts a text that is still too long, with an ellipsis. */
    String cut(String s, double size, Typeface tf, double max) {
        if (s == null) return "";
        if (width(s, size, tf, 0) <= max) return s;
        int n = text.breakText(s, true, (float) max - text.measureText("…"), null);
        if (n > 0 && n < s.length() && Character.isHighSurrogate(s.charAt(n - 1))) n--;
        return s.substring(0, Math.max(0, n)).trim() + "…";
    }

    /** A title in at most two lines: it first gets smaller, then breaks at a space (or anywhere), and only then is cut. */
    static final class Title { String[] lines; double size; double height() { return lines.length > 1 ? size * 1.16 : 0; } }

    Title title(String s, double size, double min, Typeface tf, double max) {
        Title t = new Title();
        String v = s == null ? "" : s.trim();
        double one = fit(v, size, min, tf, max);
        if (width(v, one, tf, 0) <= max + 0.5) { t.size = one; t.lines = new String[]{v}; return t; }
        t.size = min;
        style(min, tf, 0);
        int n = Math.max(1, text.breakText(v, true, (float) max, null));
        int sp = v.lastIndexOf(' ', Math.min(n, v.length() - 1));
        if (sp > n * 0.45) n = sp;
        else if (Character.isHighSurrogate(v.charAt(n - 1)) && n > 1) n--;
        t.lines = new String[]{v.substring(0, n).trim(), cut(v.substring(n).trim(), min, tf, max)};
        return t;
    }

    void draw(Title t, double x, double y, String c, Typeface tf, int side) {
        for (int i = 0; i < t.lines.length; i++) text(t.lines[i], x, y + i * t.size * 1.16, t.size, c, tf, side);
    }

    // ------------------------------------------------------------------ paths

    private static final HashMap<String, Path> PATHS = new HashMap<>();

    /** SVG path data as a path. Parsed ones are kept: the pictures use the same few over and over. */
    static Path svg(String d) {
        synchronized (PATHS) {
            Path p = PATHS.get(d);
            if (p != null) return p;
        }
        Path p = parse(d);
        synchronized (PATHS) { if (PATHS.size() > 600) PATHS.clear(); PATHS.put(d, p); }
        return p;
    }

    private static Path parse(String d) {
        Path p = new Path();
        int i = 0, n = d.length();
        char cmd = 0;
        float x = 0, y = 0, sx = 0, sy = 0, qx = 0, qy = 0;
        float[] v = new float[6];
        char last = 0;
        while (i < n) {
            char ch = d.charAt(i);
            if (ch == ' ' || ch == ',' || ch == '\n') { i++; continue; }
            if (Character.isLetter(ch)) {
                cmd = ch; i++;
                if (cmd == 'Z' || cmd == 'z') { p.close(); x = sx; y = sy; last = cmd; continue; }
            }
            char up = Character.toUpperCase(cmd);
            int want = up == 'M' || up == 'L' || up == 'T' ? 2 : up == 'H' || up == 'V' ? 1 : up == 'Q' ? 4 : up == 'C' ? 6 : 0;
            if (want == 0) throw new IllegalArgumentException("path: " + cmd);
            for (int k = 0; k < want; k++) {
                while (i < n && (d.charAt(i) == ' ' || d.charAt(i) == ',' || d.charAt(i) == '\n')) i++;
                int from = i;
                if (i < n && (d.charAt(i) == '-' || d.charAt(i) == '+')) i++;
                boolean point = false;
                while (i < n) {
                    char q = d.charAt(i);
                    if (q >= '0' && q <= '9') i++;
                    else if (q == '.' && !point) { point = true; i++; }
                    else break;
                }
                v[k] = Float.parseFloat(d.substring(from, i));
            }
            boolean rel = cmd != up;
            float ox = rel ? x : 0, oy = rel ? y : 0;
            switch (up) {
                case 'M': x = ox + v[0]; y = oy + v[1]; p.moveTo(x, y); sx = x; sy = y; cmd = rel ? 'l' : 'L'; break;
                case 'L': x = ox + v[0]; y = oy + v[1]; p.lineTo(x, y); break;
                case 'H': x = ox + v[0]; p.lineTo(x, y); break;
                case 'V': y = oy + v[0]; p.lineTo(x, y); break;
                case 'Q': qx = ox + v[0]; qy = oy + v[1]; x = ox + v[2]; y = oy + v[3]; p.quadTo(qx, qy, x, y); break;
                case 'T':
                    if (last == 'Q' || last == 'T') { qx = 2 * x - qx; qy = 2 * y - qy; } else { qx = x; qy = y; }
                    x = ox + v[0]; y = oy + v[1]; p.quadTo(qx, qy, x, y); break;
                default:
                    p.cubicTo(ox + v[0], oy + v[1], ox + v[2], oy + v[3], ox + v[4], oy + v[5]);
                    x = ox + v[4]; y = oy + v[5];
            }
            last = up;
        }
        return p;
    }

    /** The same path as an unsteady hand would draw it (a path of several strokes, or a very short one, stays as it is). */
    Path hand(String d, int j) {
        Path src = svg(d);
        if (d.indexOf('M', 1) > 0) return src;
        PathMeasure pm = new PathMeasure(src, false);
        float len = pm.getLength();
        if (len < 20) return src;
        int count = (int) Math.ceil(len / 2);
        double r = .28 + rnd() * .32;
        float[] at = new float[2];
        Path out = new Path();
        for (int k = 0; k <= count; k++) {
            double s = k * len / (double) count;
            pm.getPosTan((float) s, at, null);
            double f = Math.min(1, Math.min(k / 4.0, (count - k) / 4.0));
            float x = (float) (at[0] + f * r * (.73 * sin(s * .3 + j) + .46 * cos(s * .82 + j) + rnd() * .6));
            float y = (float) (at[1] + f * r * (.63 * cos(s * .42 + j) + .47 * sin(s * .89) + rnd() * .7));
            if (k == 0) out.moveTo(x, y); else out.lineTo(x, y);
        }
        if (d.endsWith("Z") || d.endsWith("z")) out.close();
        return out;
    }

    /** The strokes of a path one by one, so that they can be drawn as with a pen. */
    static List<Path> strokes(Path p) {
        List<Path> out = new ArrayList<>();
        PathMeasure pm = new PathMeasure(p, false);
        do { Path s = new Path(); pm.getSegment(0, pm.getLength(), s, true); out.add(s); } while (pm.nextContour());
        return out;
    }

    // ------------------------------------------------------------------ paper grain

    private static Bitmap grain;

    /** A fine paper grain over {@code w} x {@code h} pixels; {@code over}: only where something is drawn already. */
    static void grain(Canvas cv, int w, int h, float strength, boolean over) {
        synchronized (RecapInk.class) {
            if (grain == null) {
                int n = 230;
                int[] px = new int[n * n];
                java.util.Random rnd = new java.util.Random(8724);
                for (int i = 0; i < px.length; i++) {
                    int v = rnd.nextInt(256);
                    px[i] = (Math.abs(v - 128) << 24) | (v < 128 ? 0 : 0xFFFFFF);
                }
                grain = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
            }
        }
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        if (over) p.setBlendMode(android.graphics.BlendMode.SRC_ATOP);
        BitmapShader s = new BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        android.graphics.Matrix m = new android.graphics.Matrix();
        float k = Math.max(1f, w / 540f);
        m.setScale(k, k);
        s.setLocalMatrix(m);
        p.setShader(s);
        p.setAlpha(Math.round(255 * strength));
        cv.drawRect(0, 0, w, h, p);
    }
}
