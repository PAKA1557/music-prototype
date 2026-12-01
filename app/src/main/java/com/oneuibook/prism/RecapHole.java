package com.oneuibook.prism;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * "Which one are you?": a grid floor in a dark digital space sinks into a funnel. The seven listener types stand round
 * its rim and say hello one by one, then hop in one after another (yours last) and are drawn down it in a spiral. A card comes up out of the hole flicking through all seven faster than the eye can
 * read, slows down and stops on yours, and the hole closes under it.
 *
 * Everything runs off one clock ({@link #at}), so the page can be stopped at any moment and looked at.
 */
final class RecapHole extends FrameLayout {
    /** Page length the story should give this page. */
    static final long PAGE_MS = 13500;

    // the clock (ms from the first frame)
    private static final long HOLE_IN = 520, GREET0 = 320, GREET_STEP = 330, POP = 380, HOP = 360, BUBBLE = 760;
    private static final long DIVE0 = 3500, DIVE_STEP = 240, DIVE = 1250;
    private static final long CARD0 = DIVE0 + 6 * DIVE_STEP + DIVE + 120, RISE = 640, SPIN = 2300, CLOSE = 520;

    /** Where each type stands on the rim (degrees, 90 is nearest the viewer); listed left to right. */
    private static final float[] ANGLES = {150, 198, 236, 270, 304, 342, 30};

    private final int mine;
    private final ImageView[] chars = new ImageView[7];
    private final TextView[] bubbles = new TextView[7];
    private final int[] spot = new int[7];      // type -> place on the rim
    private final int[] order = new int[7];     // n-th to jump -> type
    private final Bitmap[] faces = new Bitmap[7];
    private final FrameLayout card;
    private final ImageView cardImg;
    private final RecapFx.Sparkles burst;
    private final TextView question;
    private final View[] reveal;
    private final long[] flips;                 // when the card shows its next type
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Path path = new android.graphics.Path();
    private final float[] pt = new float[2];

    // layout: a floor seen in perspective (camera 1 unit above it, horizon at hy, focal length f), the funnel's
    // middle Z0 ahead, its rim R1 wide
    private static final float Z0 = 2.2f, A = 0.38f, RIM = 1.1f;
    private float cx, cy, rx, hy, f, R1, base;
    private final float[] fx = new float[7], fy = new float[7], fs = new float[7];
    private long start = -1, frozen = -1;
    private int shown = -1;

    RecapHole(Context c, int mine, String name, String note, String extra) {
        super(c);
        this.mine = mine;
        setClipChildren(false);
        setWillNotDraw(false);

        String[] hello = c.getResources().getStringArray(R.array.rc_type_hello);
        // back of the rim first, so the ones in front stand over them
        Integer[] byDepth = {3, 2, 4, 1, 5, 0, 6};
        java.util.Arrays.sort(byDepth, (a, b) -> Float.compare((float) Math.sin(Math.toRadians(ANGLES[a])), (float) Math.sin(Math.toRadians(ANGLES[b]))));
        for (int k = 0; k < 7; k++) spot[k] = k;
        int px = Ui.dp(150);
        for (int k = 0; k < 7; k++) faces[k] = RecapProps.bitmap(c, RecapProps.typeRes(k), px);
        int[] typeAt = new int[7];
        for (int k = 0; k < 7; k++) typeAt[spot[k]] = k;
        for (int place : byDepth) {
            int k = typeAt[place];
            ImageView iv = new ImageView(c);
            iv.setImageBitmap(faces[k]);
            iv.setAlpha(0f);
            chars[k] = iv;
            addView(iv, new LayoutParams(0, 0));
        }
        for (int k = 0; k < 7; k++) {
            TextView b = RecapFx.sticker(c, hello[k], 14f);
            b.setTag("keep");
            b.setAlpha(0f);
            bubbles[k] = b;
            addView(b, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        // jumping order: round the rim from the left, yours last
        int n = 0;
        for (int place = 0; place < 7; place++) if (typeAt[place] != mine) order[n++] = typeAt[place];
        order[6] = mine;

        card = new FrameLayout(c);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFFFFFFFF, 0xFFE4F7FF});
        g.setCornerRadius(Ui.dpf(26));
        g.setStroke(Ui.dp(4), 0xFFFFFFFF);
        card.setBackground(g);
        card.setElevation(Ui.dpf(18));
        cardImg = new ImageView(c);
        cardImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
        card.addView(cardImg, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.setAlpha(0f);
        card.setTag("keep");
        addView(card, new LayoutParams(0, 0));
        burst = new RecapFx.Sparkles(c, 16, 4242L + mine);
        burst.setAlpha(0f);
        addView(burst, new LayoutParams(0, 0));

        question = text(c, c.getString(R.string.rc_type_q), 24f, Ui.heavy);
        addView(question, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        TextView nm = text(c, name, 40f, Ui.heavy);
        nm.setLetterSpacing(-0.03f);
        reveal = new View[]{nm, text(c, note, 17f, Ui.medium), text(c, extra, 14f, Ui.regular)};
        for (View v : reveal) { v.setAlpha(0f); addView(v, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)); }

        // the card's flicks: quick at first, slower and slower, landing on yours
        java.util.List<Long> gaps = new java.util.ArrayList<>();
        long sum = 0;
        for (float gap = 55; sum < SPIN; gap *= 1.13f) { gaps.add((long) gap); sum += (long) gap; }
        flips = new long[gaps.size() + 1];
        long at = CARD0;
        flips[0] = at;
        for (int i = 0; i < gaps.size(); i++) { at += gaps.get(i); flips[i + 1] = at; }
    }

    private static TextView text(Context c, String s, float sp, android.graphics.Typeface tf) {
        TextView t = Ui.text(c, s, sp, tf, 0xFFFFFFFF);
        t.setSingleLine(false);
        t.setGravity(Gravity.CENTER);
        t.setShadowLayer(Ui.dpf(8), 0, Ui.dpf(2), 0x55003355);
        t.setPadding(Ui.dp(24), 0, Ui.dp(24), 0);
        return t;
    }

    /** Stops the clock at {@code ms} (for looking at one moment); a negative value lets it run again. */
    void at(long ms) { frozen = ms; invalidate(); }

    /** When the card stops on your type. */
    long settles() { return flips[flips.length - 1]; }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        cx = w / 2f;
        cy = h * 0.56f;
        rx = w * 0.40f;
        hy = h * 0.17f;
        f = (cy - hy) * Z0;
        R1 = rx * Z0 / f;
        base = w * 0.46f;
        for (int k = 0; k < 7; k++) {
            double a = Math.toRadians(ANGLES[spot[k]]);
            float z = foot(RIM, (float) a, 1f);
            fs[k] = base * (Z0 / z) * 0.86f;
            fx[k] = pt[0];
            fy[k] = pt[1];
            LayoutParams lp = (LayoutParams) chars[k].getLayoutParams();
            lp.width = lp.height = Math.round(fs[k]);
        }
        int cw = Math.round(w * 0.58f);
        LayoutParams cl = (LayoutParams) card.getLayoutParams();
        cl.width = cw; cl.height = Math.round(cw * 1.08f);
        LayoutParams bl = (LayoutParams) burst.getLayoutParams();
        bl.width = Math.round(w * 0.9f); bl.height = Math.round(cw * 1.5f);
        post(this::requestLayout);
    }

    /** How far below the floor the funnel is at {@code r} rims from its middle (floor units). */
    private float dip(float r, float open) {
        if (r >= 1f) return 0f;                      // the floor round it is flat; the funnel starts at the rim
        float edge = A * A / (1 + A * A);
        return 0.55f * R1 * open * (A * A / (r * r + A * A) - edge) / (1 - edge);
    }

    /** Puts on {@link #pt} where a floor point lands on screen (x across, z ahead of the camera, sunk by d). */
    private void project(float x, float z, float d) {
        pt[0] = cx + x * f / z;
        pt[1] = hy + (1f + d) * f / z;
    }

    /** A point on the funnel, {@code r} rims out from its middle at angle {@code a} (90 degrees: nearest). Returns its z. */
    private float foot(float r, float a, float open) {
        float x = r * R1 * (float) Math.cos(a), z = Z0 - r * R1 * (float) Math.sin(a);
        project(x, z, dip(r, open));
        return z;
    }

    @Override protected void dispatchDraw(Canvas cv) {
        long now = System.currentTimeMillis();
        if (start < 0) start = now;
        long t = frozen >= 0 ? frozen : now - start;
        update(t);
        drawSpace(cv, t);
        super.dispatchDraw(cv);
        if (frozen < 0 && t < PAGE_MS) postInvalidateOnAnimation();
    }

    // ------------------------------------------------------------------ the moves

    private static float clamp(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
    private static float smooth(float v) { v = clamp(v); return v * v * (3 - 2 * v); }
    private static float outBack(float v, float k) { v = clamp(v) - 1; return v * v * ((k + 1) * v + k) + 1; }

    /** How deep the funnel is: it sinks open at the start and flattens out once the card has stopped. */
    private float open(long t) {
        return clamp(outBack(t / (float) HOLE_IN, 1.2f)) * (1 - smooth((t - settles() - 200) / (float) CLOSE));
    }

    private void update(long t) {
        if (f <= 0) return;   // not laid out yet
        question.setAlpha(smooth(t / 400f) * (1 - smooth((t - DIVE0 - 5 * DIVE_STEP) / 400f)));
        float dp = Ui.dpf(1);
        float open = open(t);
        for (int k = 0; k < 7; k++) {
            ImageView v = chars[k];
            float s = fs[k];
            v.setPivotX(s / 2f);
            v.setPivotY(s * 0.93f);          // the feet: they stay on the floor while squashing and shrinking
            float a0 = (float) Math.toRadians(ANGLES[spot[k]]);
            int n = 0;
            while (order[n] != k) n++;
            long g = GREET0 + (long) spot[k] * GREET_STEP;
            long d = DIVE0 + n * DIVE_STEP;
            float x = fx[k], y = fy[k];
            float sx = 1, sy = 1, rot = 0, alpha;
            if (t < d) {
                float pop = outBack((t - g) / (float) POP, 2.2f);
                alpha = clamp((t - g) / 120f);
                sx = sy = Math.max(0f, pop);
                float hop = (t - g - POP) / (float) HOP;
                if (hop > 0 && hop < 1) y -= (float) Math.sin(hop * Math.PI) * 22 * dp;
            } else {
                float u = (t - d) / (float) DIVE;
                alpha = 1;
                float dir = (float) Math.cos(a0) < 0 ? -1 : 1;
                if (u < 0.12f) {                        // crouch
                    float c = u / 0.12f;
                    sy = 1 - 0.2f * c; sx = 1 + 0.12f * c;
                } else if (u < 0.32f) {                 // hop off the rim, onto the slope
                    float c = (u - 0.12f) / 0.2f;
                    float z = foot(RIM - 0.2f * c, a0, open);
                    x = pt[0]; y = pt[1] - (float) Math.sin(c * Math.PI) * 46 * dp;
                    float st = 1 - c;
                    sy = 1 + 0.14f * st; sx = 1 - 0.08f * st;
                    float sc = (Z0 / z) / (fs[k] / (base * 0.86f));
                    sx *= sc; sy *= sc;
                } else {                                // drawn down the funnel round and round
                    float b = clamp((u - 0.32f) / 0.68f);
                    float r = (RIM - 0.2f) * (float) Math.pow(1 - b, 1.25f);
                    float a = a0 + dir * (float) (2 * Math.PI * 1.3f * Math.pow(b, 1.15f));
                    float z = foot(r, a, open);
                    x = pt[0]; y = pt[1];
                    float sc = (Z0 / z) / (fs[k] / (base * 0.86f)) * (1 - 0.75f * (float) Math.pow(b, 1.2f));
                    sx = sy = sc;
                    rot = -dir * 28 * (float) Math.sin(Math.min(1f, b * 1.4f) * Math.PI);
                    alpha = 1 - smooth((b - 0.62f) / 0.3f);
                }
            }
            v.setTranslationX(x - s / 2f);
            v.setTranslationY(y - s * 0.93f);
            v.setScaleX(sx);
            v.setScaleY(sy);
            v.setRotation(rot);
            v.setAlpha(alpha);
            v.setVisibility(alpha <= 0.01f ? INVISIBLE : VISIBLE);

            // hello
            TextView b = bubbles[k];
            float bt = (t - g - POP) / (float) BUBBLE;
            float ba = bt < 0 || bt > 1 ? 0 : Math.min(smooth(bt * 8), 1 - smooth((bt - 0.82f) / 0.18f));
            if (t >= d) ba = 0;
            b.setAlpha(ba);
            b.setVisibility(ba <= 0.01f ? INVISIBLE : VISIBLE);
            if (ba > 0) {
                float bw = b.getWidth(), bh = b.getHeight();
                float bx = Math.max(4 * dp, Math.min(getWidth() - bw - 4 * dp, fx[k] - bw / 2f));
                b.setTranslationX(bx);
                b.setTranslationY(fy[k] - s * 0.95f - bh + (1 - smooth(bt * 6)) * 10 * dp);
                float bs = 0.8f + 0.2f * outBack(bt * 5, 2f);
                b.setScaleX(bs); b.setScaleY(bs);
            }
        }

        // the card, up out of the bottom of the funnel
        float cw = card.getWidth(), ch = card.getHeight();
        float rise = (t - CARD0) / (float) RISE;
        if (rise <= 0) { card.setAlpha(0); card.setVisibility(INVISIBLE); }
        else {
            card.setVisibility(VISIBLE);
            float from = cy;
            float r = outBack(rise, 1.4f);
            float ty = getHeight() * 0.36f;
            card.setTranslationX(cx - cw / 2f);
            card.setTranslationY(from + (ty - from) * r - ch / 2f);
            long end = settles();
            float land = (t - end) / 360f;
            float bump = land > 0 && land < 1 ? (float) Math.sin(land * Math.PI) * 0.1f : 0;
            float sc = (0.2f + 0.8f * clamp(r)) + bump;
            card.setScaleX(sc); card.setScaleY(sc);
            card.setRotation(t < end ? (float) Math.sin(t / 70.0) * 4 * (1 - clamp((t - CARD0) / (float) (end - CARD0))) : 0);
            card.setAlpha(smooth(rise * 3));
            int i = 0;
            while (i + 1 < flips.length && flips[i + 1] <= t) i++;
            int k = (mine - (flips.length - 1 - i) % 7 + 7 * 100) % 7;
            if (k != shown) { shown = k; cardImg.setImageBitmap(faces[k]); }
            burst.setTranslationX(cx - burst.getWidth() / 2f);
            burst.setTranslationY(ty - burst.getHeight() / 2f);
            burst.setAlpha(smooth((t - end) / 300f));
            float y = Math.max(ty + ch / 2f + 18 * dp, getHeight() * 0.64f);
            for (int j = 0; j < reveal.length; j++) {
                float a = smooth((t - end - 250 - j * 160) / 420f);
                reveal[j].setAlpha(a);
                reveal[j].setTranslationY(y - reveal[j].getTop() + (1 - a) * 16 * dp);
                y += reveal[j].getHeight() + 10 * dp;
            }
        }
    }

    // ------------------------------------------------------------------ the space

    /**
     * A plain dark room: the wall darker, the floor a little lighter, and only the hole in the floor shows the grid,
     * cut into it like a slit, sinking into a funnel. The grid inside drifts slowly towards the viewer so it seems to
     * pour down.
     */
    private void drawSpace(Canvas cv, long t) {
        float w = getWidth(), h = getHeight();
        if (f <= 0) return;
        float open = open(t);
        float sec = t / 1000f;
        float wallFoot = hy + f / 7f;               // where the back wall meets the floor
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);
        p.setShader(new android.graphics.LinearGradient(0, 0, 0, wallFoot, 0xFF080D18, 0xFF0D1524, Shader.TileMode.CLAMP));
        cv.drawRect(-w, -h, w * 2, wallFoot, p);
        p.setShader(new android.graphics.LinearGradient(0, wallFoot, 0, h, 0xFF1A2436, 0xFF283447, Shader.TileMode.CLAMP));
        cv.drawRect(-w, wallFoot, w * 2, h * 2, p);
        p.setShader(null);
        p.setColor(0x33000000);                      // a soft shadow where they meet
        cv.drawRect(-w, wallFoot, w * 2, wallFoot + Ui.dpf(3), p);

        if (open <= 0.01f) { p.setStyle(Paint.Style.FILL); return; }
        // the opening
        path.reset();
        for (int i = 0; i <= 64; i++) {
            foot(1f, (float) (i * Math.PI * 2 / 64), 1f);
            float px = cx + (pt[0] - cx) * open, py = cy + (pt[1] - cy) * open;
            if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
        }
        path.close();
        cv.save();
        cv.clipPath(path);
        p.setColor(0xFFFFFFFF);
        p.setShader(new RadialGradient(cx, cy, rx, new int[]{0xFF04070E, 0xFF0A111E, 0xFF121B2B}, new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRect(cx - rx * 1.2f, cy - rx, cx + rx * 1.2f, cy + rx, p);
        p.setShader(null);
        // the grid down the funnel
        android.graphics.Path grid = new android.graphics.Path();
        float g = R1 / 5f, drift = (sec * 0.25f * g) % g, ext = R1 * 1.05f;
        for (float x = -ext; x <= ext + 0.001f; x += g) {
            boolean first = true;
            for (float z = Z0 - ext; z <= Z0 + ext + 0.001f; z += g / 6f) {
                point(x, z, open);
                if (first) { grid.moveTo(pt[0], pt[1]); first = false; } else grid.lineTo(pt[0], pt[1]);
            }
        }
        for (float z = Z0 - ext + drift; z <= Z0 + ext + 0.001f; z += g) {
            boolean first = true;
            for (float x = -ext; x <= ext + 0.001f; x += g / 6f) {
                point(x, z, open);
                if (first) { grid.moveTo(pt[0], pt[1]); first = false; } else grid.lineTo(pt[0], pt[1]);
            }
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(Ui.dpf(1.1f));
        p.setColor(0x995B8FB8);
        cv.drawPath(grid, p);
        // rings of light down the funnel where each one went in
        for (int n = 0; n < 7; n++) {
            float q = (t - (DIVE0 + n * DIVE_STEP + DIVE)) / 700f;
            if (q <= 0 || q >= 1) continue;
            ring(cv, 0.1f + 0.85f * q, open, Ui.alpha(0xFF9CC4E4, 0.7f * (1 - q)), Ui.dpf(2f));
        }
        cv.restore();
        // the cut edge: the far lip catches a little light, the near lip is a sharp dark line
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Ui.dpf(1.5f));
        p.setColor(0x804E6480);
        cv.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** A grid point, sunk where the funnel is. */
    private void point(float x, float z, float open) {
        float dz = Z0 - z;
        float r = (float) Math.sqrt(x * x + dz * dz) / R1;
        project(x, z, dip(r, open));
    }

    private void ring(Canvas cv, float r, float open, int color, float width) {
        path.reset();
        for (int i = 0; i <= 48; i++) {
            foot(r, (float) (i * Math.PI * 2 / 48), open);
            if (i == 0) path.moveTo(pt[0], pt[1]); else path.lineTo(pt[0], pt[1]);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setColor(color);
        cv.drawPath(path, p);
    }
}
