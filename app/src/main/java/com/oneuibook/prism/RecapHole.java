package com.oneuibook.prism;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * "Which one are you?": the seven listener types stand round a blue hole and say hello one by one, then jump in, one
 * after another (yours last). A card comes up out of the hole flicking through all seven faster than the eye can
 * read, slows down and stops on yours, and the hole closes under it.
 *
 * Everything runs off one clock ({@link #at}), so the page can be stopped at any moment and looked at.
 */
final class RecapHole extends FrameLayout {
    /** Page length the story should give this page. */
    static final long PAGE_MS = 12500;

    // the clock (ms from the first frame)
    private static final long HOLE_IN = 520, GREET0 = 320, GREET_STEP = 330, POP = 380, HOP = 360, BUBBLE = 760;
    private static final long DIVE0 = 3500, DIVE_STEP = 170, DIVE = 720;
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
    private final RectF oval = new RectF();

    // layout
    private float cx, cy, rx, ry, base;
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
        rx = w * 0.41f;
        ry = rx * 0.36f;
        base = w * 0.46f;
        for (int k = 0; k < 7; k++) {
            double a = Math.toRadians(ANGLES[spot[k]]);
            float depth = (float) (Math.sin(a) + 1) / 2f;
            fs[k] = base * (0.74f + 0.30f * depth);
            fx[k] = cx + rx * 1.02f * (float) Math.cos(a);
            fy[k] = cy + ry * 1.02f * (float) Math.sin(a);   // the feet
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

    @Override protected void dispatchDraw(Canvas cv) {
        long now = System.currentTimeMillis();
        if (start < 0) start = now;
        long t = frozen >= 0 ? frozen : now - start;
        update(t);
        drawHole(cv, t);
        super.dispatchDraw(cv);
        if (frozen < 0 && t < PAGE_MS) postInvalidateOnAnimation();
    }

    // ------------------------------------------------------------------ the moves

    private static float clamp(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
    private static float smooth(float v) { v = clamp(v); return v * v * (3 - 2 * v); }
    private static float outBack(float v, float k) { v = clamp(v) - 1; return v * v * ((k + 1) * v + k) + 1; }

    private void update(long t) {
        question.setAlpha(smooth(t / 400f) * (1 - smooth((t - DIVE0 - 5 * DIVE_STEP) / 400f)));
        float dp = Ui.dpf(1);
        for (int k = 0; k < 7; k++) {
            ImageView v = chars[k];
            float s = fs[k];
            v.setPivotX(s / 2f);
            v.setPivotY(s * 0.62f);
            float x = fx[k] - s / 2f, y = fy[k] - s * 0.93f;
            int n = 0;
            while (order[n] != k) n++;
            long g = GREET0 + (long) spot[k] * GREET_STEP;
            long d = DIVE0 + n * DIVE_STEP;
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
                if (u < 0.18f) {                        // crouch
                    float c = u / 0.18f;
                    sy = 1 - 0.2f * c; sx = 1 + 0.12f * c;
                    y += s * 0.3f * 0.2f * c;
                } else {                                // up, over, and in
                    float w = clamp((u - 0.18f) / 0.82f);
                    float side = fx[k] < cx ? 1 : -1;
                    float tx = cx - s / 2f + (fx[k] - cx) * 0.08f, ty = cy - s * 0.62f;
                    x = x + (tx - x) * w;
                    y = y + (ty - y) * w - 4 * w * (1 - w) * 80 * dp;
                    float st = 1 - smooth(w / 0.22f);
                    sy = 1 + 0.16f * st; sx = 1 - 0.1f * st;
                    float shrink = 1 - 0.9f * smooth((w - 0.42f) / 0.58f);
                    sx *= shrink; sy *= shrink;
                    rot = side * 380 * (float) Math.pow(w, 1.6);
                    alpha = 1 - smooth((w - 0.82f) / 0.18f);
                }
            }
            v.setTranslationX(x);
            v.setTranslationY(y);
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

        // the card
        float cw = card.getWidth(), ch = card.getHeight();
        float rise = (t - CARD0) / (float) RISE;
        if (rise <= 0) { card.setAlpha(0); card.setVisibility(INVISIBLE); }
        else {
            card.setVisibility(VISIBLE);
            float r = outBack(rise, 1.4f);
            float ty = getHeight() * 0.36f;
            card.setTranslationX(cx - cw / 2f);
            card.setTranslationY(cy + (ty - cy) * r - ch / 2f);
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

    // ------------------------------------------------------------------ the hole

    private void drawHole(Canvas cv, long t) {
        if (rx <= 0) return;
        float open = outBack(t / (float) HOLE_IN, 1.2f) * (1 - smooth((t - settles() - 200) / (float) CLOSE));
        if (open <= 0.01f) return;
        float k = Math.max(0f, open);
        cv.save();
        cv.translate(cx, cy);
        cv.scale(k, k * ry / rx);
        p.setStyle(Paint.Style.FILL);
        // shallow sand and reef round it
        p.setColor(0xFFFFFFFF);
        p.setShader(new RadialGradient(0, 0, rx * 1.55f, new int[]{0xFF9FF3EC, 0xCC9FF3EC, 0x00B8F7F0}, new float[]{0.6f, 0.75f, 1f}, Shader.TileMode.CLAMP));
        cv.drawCircle(0, 0, rx * 1.55f, p);
        // the hole: bright rim down to almost black in the middle
        p.setShader(new RadialGradient(0, -rx * 0.12f, rx, new int[]{0xFF020A2A, 0xFF06215E, 0xFF0C3F9A, 0xFF1E78D0, 0xFF52C8E6},
                new float[]{0f, 0.4f, 0.7f, 0.9f, 1f}, Shader.TileMode.CLAMP));
        cv.drawCircle(0, 0, rx, p);
        p.setShader(null);
        // the water turning slowly down into it
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        float sec = t / 1000f;
        for (int i = 0; i < 5; i++) {
            float f = ((sec * 0.22f + i / 5f) % 1f);
            float r = rx * (0.95f - 0.8f * f);
            p.setStrokeWidth(Ui.dpf(2.5f) * (1 - f) + Ui.dpf(0.5f));
            p.setColor(Ui.alpha(0xFFFFFFFF, 0.28f * (float) Math.sin(f * Math.PI)));
            oval.set(-r, -r, r, r);
            cv.drawArc(oval, (sec * 40 + i * 72) % 360, 110, false, p);
        }
        // splashes where they went in
        for (int n = 0; n < 7; n++) {
            float f = (t - (DIVE0 + n * DIVE_STEP + DIVE)) / 650f;
            if (f <= 0 || f >= 1) continue;
            float r = rx * (0.1f + 0.75f * f);
            p.setStrokeWidth(Ui.dpf(4) * (1 - f) + Ui.dpf(1));
            p.setColor(Ui.alpha(0xFFFFFFFF, 0.75f * (1 - f)));
            cv.drawCircle(0, 0, r, p);
        }
        // the rim catching the light
        p.setStrokeWidth(Ui.dpf(3));
        p.setColor(0xB3FFFFFF);
        oval.set(-rx, -rx, rx, rx);
        cv.drawArc(oval, 200, 140, false, p);
        p.setStyle(Paint.Style.FILL);
        cv.restore();
    }
}
