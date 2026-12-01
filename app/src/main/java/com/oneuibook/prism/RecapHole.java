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
 * "Which one are you?": a grid floor in a dark digital space sinks into a funnel. The seven listener types stand round
 * its rim and greet one by one with a little hop, then hop in one after another (yours last) and are drawn down it in a spiral. A card comes up out of the hole flicking through all seven faster than the eye can
 * read, slows down and stops on yours, and the hole closes under it.
 *
 * Everything runs off one clock ({@link #at}), so the page can be stopped at any moment and looked at.
 */
final class RecapHole extends FrameLayout {
    /** Page length the story should give this page. */
    static final long PAGE_MS = 13500;

    // the clock (ms from the first frame)
    private static final long HOLE_IN = 520, GREET0 = 320, GREET_STEP = 330, POP = 380, HOP = 360;
    private static final long DIVE0 = 3500, DIVE_STEP = 240, DIVE = 900;
    private static final long CARD0 = DIVE0 + 5 * DIVE_STEP + DIVE + 120, RISE = 640, SPIN = 2300, CLOSE = 520;

    /** The places round the rim, left to right (degrees, 90 is nearest the viewer). */
    private static final float[] ANGLES = {160, 205, 235, 262, 290, 318, 20};
    /** Who stands where, left to right (type index): Deep, Amodei, Cl, Gem, GPi, Altman, Grok. */
    private static final int[] PLACES = {2, 4, 6, 5, 1, 0, 3};
    /** When each type jumps (slot by type index): Amodei and Altman together, then Gem, GPi, Cl, Deep, Grok. */
    private static final int[] SLOT = {0, 2, 4, 5, 0, 1, 3};

    private final int mine;
    private final ImageView[] chars = new ImageView[7];
    private final int[] spot = new int[7];      // type -> place on the rim
    private final Bitmap[] faces = new Bitmap[7];
    /** Each type's drawn sprites: standing, greeting face, in the air, tucked in for the drop (same canvas, feet at FEET). */
    private final Bitmap[][] pose = new Bitmap[7][4];
    private final int[] showing = {-1, -1, -1, -1, -1, -1, -1};
    private static final int STAND = 0, GREET = 1, AIR = 2, DROP = 3;
    /** Where the feet are on the sprites' square canvas. */
    private static final float FEET = 862f / 1024f;
    private final FrameLayout card;
    private final ImageView cardImg;
    /** Card designs being tried: 0 plain white, 1 trading card, 2 tarot, 3 ID badge. */
    static int cardStyle = 0;
    private CardFace face;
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

        // back of the rim first, so the ones in front stand over them
        Integer[] byDepth = {3, 2, 4, 1, 5, 0, 6};
        java.util.Arrays.sort(byDepth, (a, b) -> Float.compare((float) Math.sin(Math.toRadians(ANGLES[a])), (float) Math.sin(Math.toRadians(ANGLES[b]))));
        for (int place = 0; place < 7; place++) spot[PLACES[place]] = place;
        int px = Ui.dp(150);
        for (int k = 0; k < 7; k++) faces[k] = RecapProps.bitmap(c, RecapProps.typeRes(k), px);
        for (int k = 0; k < 7; k++) for (int q = 0; q < 4; q++) pose[k][q] = RecapProps.bitmap(c, poseRes(k, q), Ui.dp(140));
        int[] typeAt = new int[7];
        for (int k = 0; k < 7; k++) typeAt[spot[k]] = k;
        for (int place : byDepth) {
            int k = typeAt[place];
            ImageView iv = new ImageView(c);
            iv.setImageBitmap(pose[k][STAND]);
            iv.setAlpha(0f);
            chars[k] = iv;
            addView(iv, new LayoutParams(0, 0));
        }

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
        if (cardStyle != 0) {
            card.setBackground(null);
            cardImg.setVisibility(GONE);
            face = new CardFace(c, cardStyle, faces, c.getResources().getStringArray(R.array.rc_personas));
            card.addView(face, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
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
        cy = h * 0.79f;
        rx = w * 0.323f;   // the hole 5% smaller than at first (0.34)
        hy = h * 0.30f;
        f = (cy - hy) * Z0;
        R1 = rx * Z0 / f;
        base = w * 0.36f;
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

    /** The floor is flat right up to the hole's edge; the hole is a shaft straight down (see {@link #shaft}). */
    private float dip(float r, float open) { return 0f; }

    private static int poseRes(int k, int q) {
        int[][] r = {
                {R.drawable.hole_t1_base, R.drawable.hole_t1_face, R.drawable.hole_t1_jump, R.drawable.hole_t1_dive},
                {R.drawable.hole_t2_base, R.drawable.hole_t2_face, R.drawable.hole_t2_jump, R.drawable.hole_t2_dive},
                {R.drawable.hole_t3_base, R.drawable.hole_t3_face, R.drawable.hole_t3_jump, R.drawable.hole_t3_dive},
                {R.drawable.hole_t4_base, R.drawable.hole_t4_face, R.drawable.hole_t4_jump, R.drawable.hole_t4_dive},
                {R.drawable.hole_t5_base, R.drawable.hole_t5_face, R.drawable.hole_t5_jump, R.drawable.hole_t5_dive},
                {R.drawable.hole_t6_base, R.drawable.hole_t6_face, R.drawable.hole_t6_jump, R.drawable.hole_t6_dive},
                {R.drawable.hole_t7_base, R.drawable.hole_t7_face, R.drawable.hole_t7_jump, R.drawable.hole_t7_dive}};
        return r[k][q];
    }

    /** How deep the {@code u}-th ring of the shaft's grid is: big steps at the top, smaller and smaller below. */
    private static float ringDepth(float u) { return 0.34f * (1f - (float) Math.pow(0.72, u)); }

    /** A point on the shaft's wall at angle {@code a}, {@code d} below the floor; the wall closes in a little with depth. */
    private void shaft(float a, float d, float open) {
        // the mouth curves in sharply just under the edge, then the walls go straight down (only closing in a
        // little with distance), like falling into a pipe
        float sc = open * (0.5f + 0.5f * (float) Math.exp(-d / 0.07f)) / (1f + 0.3f * d);
        project(sc * R1 * (float) Math.cos(a), Z0 - sc * R1 * (float) Math.sin(a), d);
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
        long now = android.os.SystemClock.uptimeMillis();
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
            v.setPivotY(s * FEET);           // the feet: they stay on the floor while squashing and shrinking
            float a0 = (float) Math.toRadians(ANGLES[spot[k]]);
            int n = SLOT[k];
            long g = GREET0 + (long) spot[k] * GREET_STEP;
            long d = DIVE0 + n * DIVE_STEP;
            float x = fx[k], y = fy[k];
            float sx = 1, sy = 1, rot = 0, alpha;
            int frame = STAND;
            if (t < d) {
                float pop = outBack((t - g) / (float) POP, 2.2f);
                alpha = clamp((t - g) / 120f);
                sx = sy = Math.max(0f, pop);
                float hop = (t - g - POP) / (float) HOP;
                if (hop > 0 && hop < 1) y -= (float) Math.sin(hop * Math.PI) * 22 * dp;
                // the greeting face from the hop until a while after landing
                frame = t >= g + POP - 60 && t < g + POP + HOP + 700 ? GREET : STAND;
            } else {
                // a quick crouch, a pop up towards the viewer, and down into the hole: in it goes
                float u = clamp((t - d) / (float) DIVE);
                alpha = 1;
                float dir = (float) Math.cos(a0) < 0 ? 1 : -1;
                float tx = cx + (fx[k] - cx) * 0.12f, ty = cy + Ui.dpf(6);
                frame = u < 0.14f ? STAND : u < 0.56f ? AIR : DROP;
                if (u < 0.14f) {                        // crouch
                    float c = u / 0.14f;
                    sy = 1 - 0.18f * c; sx = 1 + 0.1f * c;
                } else if (u < 0.56f) {                 // up and a little towards the viewer
                    float c = (u - 0.14f) / 0.42f;
                    float e = 1 - (1 - c) * (1 - c);
                    x = fx[k] + (tx - fx[k]) * 0.45f * e;
                    y = fy[k] - e * 74 * dp;
                    float st = 1 - smooth(c / 0.4f);
                    float grow = 1 + 0.15f * e;
                    sy = grow * (1 + 0.12f * st); sx = grow * (1 - 0.07f * st);
                    rot = dir * 6 * e;
                } else {                                // and down into it, quickly smaller
                    float c = (u - 0.56f) / 0.44f;
                    float e = c * c;
                    float x1 = fx[k] + (tx - fx[k]) * 0.45f, y1 = fy[k] - 74 * dp;
                    x = x1 + (tx - x1) * e;
                    y = y1 + (ty - y1) * e;
                    float sc = 1.15f * (1 - 0.92f * smooth(c));
                    sx = sc; sy = sc * (1 + 0.1f * c);
                    rot = dir * 6 * (1 - c);
                    alpha = 1 - smooth((c - 0.7f) / 0.3f);
                }
            }
            if (showing[k] != frame) { showing[k] = frame; v.setImageBitmap(pose[k][frame]); }
            v.setTranslationX(x - s / 2f);
            v.setTranslationY(y - s * FEET);
            v.setScaleX(sx);
            v.setScaleY(sy);
            v.setRotation(rot);
            v.setAlpha(alpha);
            v.setVisibility(alpha <= 0.01f ? INVISIBLE : VISIBLE);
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
            if (k != shown) { shown = k; cardImg.setImageBitmap(faces[k]); if (face != null) face.set(k); }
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
     * A dark room seen from a little above: the wall deep navy, the floor a blue a step lighter (and lighter again
     * round the hole), the two meeting in a soft blend rather than a line. The hole is a shaft straight down with a
     * grid on its walls, the lines fading into the dark so its bottom can never be seen. The grid sinks slowly, as if
     * everything is drawn down.
     */
    private void drawSpace(Canvas cv, long t) {
        float w = getWidth(), h = getHeight();
        if (f <= 0) return;
        float open = open(t);
        float sec = t / 1000f;
        float meet = h * 0.62f;                       // where wall turns into floor
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);
        p.setShader(new android.graphics.LinearGradient(0, 0, 0, h, new int[]{0xFF050B26, 0xFF08113A, 0xFF0B1748, 0xFF1A2C78, 0xFF1A2C78, 0xFF101D55},
                new float[]{0f, 0.4f, (meet - h * 0.05f) / h, (meet + h * 0.05f) / h, 0.86f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRect(-w, -h, w * 2, h * 2, p);
        // the floor round the hole, a little lighter (about an eighth)
        cv.save();
        cv.scale(1f, 0.45f, cx, cy);
        p.setShader(new RadialGradient(cx, cy, rx * 1.9f, new int[]{0xFF22368A, 0xFF22368A, 0x001A2C78}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        cv.drawCircle(cx, cy, rx * 1.9f, p);
        cv.restore();
        p.setShader(null);

        if (open <= 0.01f) return;
        // the opening
        path.reset();
        for (int i = 0; i <= 72; i++) {
            shaft((float) (i * Math.PI * 2 / 72), 0f, open);
            if (i == 0) path.moveTo(pt[0], pt[1]); else path.lineTo(pt[0], pt[1]);
        }
        path.close();
        cv.save();
        cv.clipPath(path);
        shaft((float) (Math.PI / 2), 0f, open);
        float near = pt[1];
        shaft((float) (-Math.PI / 2), 0f, open);
        float far = pt[1];
        p.setShader(new android.graphics.LinearGradient(0, far, 0, near, new int[]{0xFF0E1A52, 0xFF040822, 0xFF000000}, new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRect(cx - rx * 1.3f, far - rx, cx + rx * 1.3f, near + rx, p);
        p.setShader(null);
        // the grid on the shaft's walls: rings sinking slowly, lines straight down, both fading into the dark
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(Ui.dpf(1.1f));
        // rings: the first cell under the edge is the biggest, each one below a step smaller (they crowd towards a
        // depth that is never reached); they sink slowly, so the grid keeps pouring down
        float phase = (sec * 0.35f) % 1f;
        for (int k = 0; k < 10; k++) {
            float u = k + phase;
            float d = ringDepth(u);
            float fade = (float) Math.pow(Math.max(0f, 1f - u / 9f), 1.6) * smooth(u * 2f);
            if (fade <= 0.01f) continue;
            path.reset();
            for (int i = 0; i <= 72; i++) {
                shaft((float) (i * Math.PI * 2 / 72), d, open);
                if (i == 0) path.moveTo(pt[0], pt[1]); else path.lineTo(pt[0], pt[1]);
            }
            p.setColor(Ui.alpha(0xFF5C7FD0, 0.75f * fade));
            cv.drawPath(path, p);
        }
        // lines down the walls, flaring out at the top
        for (int i = 0; i < 20; i++) {
            float a = (float) (i * Math.PI * 2 / 20);
            shaft(a, 0f, open);
            float x0 = pt[0], y0 = pt[1];
            for (int k = 1; k <= 36; k++) {
                float u = k / 4f;
                shaft(a, ringDepth(u), open);
                float fade = (float) Math.pow(Math.max(0f, 1f - u / 9f), 1.6);
                p.setColor(Ui.alpha(0xFF5C7FD0, 0.6f * fade));
                cv.drawLine(x0, y0, pt[0], pt[1], p);
                x0 = pt[0]; y0 = pt[1];
            }
        }
        // a ring of light down the shaft where each one went in
        for (int n = 0; n < 6; n++) {
            float q = (t - (DIVE0 + n * DIVE_STEP + DIVE)) / 800f;
            if (q <= 0 || q >= 1) continue;
            path.reset();
            for (int i = 0; i <= 72; i++) {
                shaft((float) (i * Math.PI * 2 / 72), ringDepth(0.3f + q * 5f), open);
                if (i == 0) path.moveTo(pt[0], pt[1]); else path.lineTo(pt[0], pt[1]);
            }
            p.setStrokeWidth(Ui.dpf(2f));
            p.setColor(Ui.alpha(0xFF9DB6F0, 0.65f * (1 - q)));
            cv.drawPath(path, p);
            p.setStrokeWidth(Ui.dpf(1.1f));
        }
        cv.restore();
        // the cut edge: a fine lighter lip
        path.reset();
        for (int i = 0; i <= 72; i++) {
            shaft((float) (i * Math.PI * 2 / 72), 0f, open);
            if (i == 0) path.moveTo(pt[0], pt[1]); else path.lineTo(pt[0], pt[1]);
        }
        p.setStrokeWidth(Ui.dpf(1.5f));
        p.setColor(0xB3405AA8);
        cv.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** A grid point, sunk where the funnel is. */
    private void point(float x, float z, float open) {
        float dz = Z0 - z;
        float r = (float) Math.sqrt(x * x + dz * dz) / R1;
        project(x, z, dip(r, open));
    }


    // ------------------------------------------------------------------ card designs (being tried)

    /** The card's face drawn in one of the designs; {@link #set} changes whose card it is. */
    static final class CardFace extends View {
        private static final int[] COL = {0xFF4A5368, 0xFF2F7DBF, 0xFF3446A8, 0xFF5B5566, 0xFF2B3E73, 0xFFB0406E, 0xFF8E3442};
        private static final String[] NUM = {"I", "II", "III", "IV", "V", "VI", "VII"};
        private final int style;
        private final Bitmap[] art;
        private final String[] names;
        private int k;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF r = new RectF();

        CardFace(Context c, int style, Bitmap[] art, String[] names) {
            super(c);
            this.style = style; this.art = art; this.names = names;
            setLayerType(LAYER_TYPE_HARDWARE, null);
        }

        void set(int k) { this.k = k; invalidate(); }

        private static int mix(int a, int b, float t) {
            int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255, br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
            return 0xFF000000 | (Math.round(ar + (br - ar) * t) << 16) | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
        }

        private void art(Canvas cv, float l, float t, float rr, float b) {
            Bitmap bm = art[k];
            if (bm == null) return;
            float s = Math.min((rr - l) / bm.getWidth(), (b - t) / bm.getHeight());
            float w = bm.getWidth() * s, h = bm.getHeight() * s;
            r.set((l + rr - w) / 2, (t + b - h) / 2, (l + rr + w) / 2, (t + b + h) / 2);
            cv.drawBitmap(bm, null, r, p);
        }

        private void text(Canvas cv, String s, float x, float y, float size, int color, android.graphics.Typeface tf, float spacing) {
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(color);
            p.setTextSize(size);
            p.setTypeface(tf);
            p.setLetterSpacing(spacing);
            p.setTextAlign(Paint.Align.CENTER);
            cv.drawText(s, x, y, p);
            p.setLetterSpacing(0);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0) return;
            int col = COL[k];
            float rad = w * 0.07f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFFFFF);
            if (style == 1) {
                // trading card: foil frame in the type's colour, a lit window, a name banner, and a sheen passing over
                r.set(0, 0, w, h);
                p.setShader(new android.graphics.LinearGradient(0, 0, w, h, new int[]{mix(col, 0xFFFFFF, 0.35f), col, mix(col, 0x000000, 0.35f)}, null, Shader.TileMode.CLAMP));
                cv.drawRoundRect(r, rad, rad, p);
                p.setShader(new android.graphics.SweepGradient(w / 2, h / 2, new int[]{0x40FF8A8A, 0x40FFE08A, 0x408AFFC0, 0x408AC8FF, 0x40D08AFF, 0x40FF8A8A}, null));
                cv.drawRoundRect(r, rad, rad, p);
                float in = w * 0.055f;
                r.set(in, in, w - in, h * 0.8f);
                p.setShader(new RadialGradient(w / 2, h * 0.38f, w * 0.6f, new int[]{mix(col, 0xFFFFFF, 0.75f), mix(col, 0xFFFFFF, 0.25f)}, null, Shader.TileMode.CLAMP));
                cv.drawRoundRect(r, rad * 0.6f, rad * 0.6f, p);
                p.setShader(null);
                art(cv, in, in + h * 0.04f, w - in, h * 0.8f);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(1.5f));
                p.setColor(0x99FFFFFF);
                cv.drawRoundRect(r, rad * 0.6f, rad * 0.6f, p);
                text(cv, "No." + (k + 1), in + w * 0.1f, in + h * 0.065f, h * 0.045f, mix(col, 0x000000, 0.4f), Ui.heavy, 0f);
                // banner
                r.set(in, h * 0.83f, w - in, h - in);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xE60B1230);
                cv.drawRoundRect(r, rad * 0.5f, rad * 0.5f, p);
                text(cv, names[k], w / 2, h * 0.915f, h * 0.07f, 0xFFFFFFFF, Ui.heavy, -0.02f);
                text(cv, "LISTENER TYPE", w / 2, h * 0.955f, h * 0.026f, 0x99FFFFFF, Ui.medium, 0.25f);
                // the sheen
                float ph = (android.os.SystemClock.uptimeMillis() % 2600) / 2600f;
                float sx = -w + ph * w * 3;
                p.setShader(new android.graphics.LinearGradient(sx, 0, sx + w * 0.5f, h * 0.5f, new int[]{0x00FFFFFF, 0x55FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
                r.set(0, 0, w, h);
                cv.drawRoundRect(r, rad, rad, p);
                p.setShader(null);
                postInvalidateOnAnimation();
            } else if (style == 2) {
                // tarot: deep navy, a gold double frame, a numeral, the figure on a halo of stars, a gold plaque
                r.set(0, 0, w, h);
                p.setShader(new android.graphics.LinearGradient(0, 0, 0, h, 0xFF0B1340, 0xFF1C2672, Shader.TileMode.CLAMP));
                cv.drawRoundRect(r, rad, rad, p);
                p.setShader(new RadialGradient(w / 2, h * 0.47f, w * 0.42f, new int[]{0x55E8C77A, 0x22E8C77A, 0x00E8C77A}, null, Shader.TileMode.CLAMP));
                cv.drawCircle(w / 2, h * 0.47f, w * 0.42f, p);
                p.setShader(null);
                java.util.Random rnd = new java.util.Random(7);
                p.setColor(0xCCF3E3B5);
                for (int i = 0; i < 26; i++) cv.drawCircle(w * (0.08f + 0.84f * rnd.nextFloat()), h * (0.1f + 0.68f * rnd.nextFloat()), Ui.dpf(0.6f + rnd.nextFloat() * 1.2f), p);
                p.setStyle(Paint.Style.STROKE);
                p.setColor(0xFFC9A75A);
                p.setStrokeWidth(Ui.dpf(2f));
                float a = w * 0.035f, b2 = w * 0.055f;
                r.set(a, a, w - a, h - a); cv.drawRoundRect(r, rad * 0.6f, rad * 0.6f, p);
                p.setStrokeWidth(Ui.dpf(0.8f));
                r.set(b2, b2, w - b2, h - b2); cv.drawRoundRect(r, rad * 0.45f, rad * 0.45f, p);
                p.setStyle(Paint.Style.FILL);
                android.graphics.Typeface serif = android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD);
                text(cv, NUM[k], w / 2, h * 0.115f, h * 0.06f, 0xFFE8C77A, serif, 0.1f);
                art(cv, b2, h * 0.14f, w - b2, h * 0.8f);
                r.set(w * 0.14f, h * 0.83f, w * 0.86f, h * 0.93f);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(1.2f));
                p.setColor(0xFFC9A75A);
                cv.drawRect(r, p);
                text(cv, names[k], w / 2, h * 0.9f, h * 0.055f, 0xFFE8C77A, serif, 0.05f);
            } else {
                // ID badge: white card, a strip in the type's colour with a slot, the photo, name, a barcode
                r.set(0, 0, w, h);
                p.setColor(0xFFF7F8FB);
                cv.drawRoundRect(r, rad, rad, p);
                cv.save();
                cv.clipRect(0, 0, w, h * 0.17f);
                p.setColor(col);
                cv.drawRoundRect(r, rad, rad, p);
                cv.restore();
                r.set(w * 0.4f, h * 0.03f, w * 0.6f, h * 0.055f);
                p.setColor(0xFFF7F8FB);
                cv.drawRoundRect(r, h * 0.02f, h * 0.02f, p);
                text(cv, "LISTENER ID", w / 2, h * 0.125f, h * 0.04f, 0xFFFFFFFF, Ui.heavy, 0.22f);
                r.set(w * 0.16f, h * 0.2f, w * 0.84f, h * 0.68f);
                p.setColor(mix(col, 0xFFFFFF, 0.85f));
                cv.drawRoundRect(r, rad * 0.5f, rad * 0.5f, p);
                art(cv, w * 0.16f, h * 0.21f, w * 0.84f, h * 0.68f);
                text(cv, names[k], w / 2, h * 0.765f, h * 0.065f, 0xFF1A1730, Ui.heavy, -0.02f);
                text(cv, "No." + String.format(java.util.Locale.US, "%03d", k + 1) + "  ·  NowAndThen", w / 2, h * 0.81f, h * 0.028f, 0xFF7A7F8F, Ui.medium, 0.05f);
                java.util.Random rnd = new java.util.Random(31 + k);
                p.setColor(0xFF1A1730);
                float x = w * 0.18f;
                while (x < w * 0.82f) {
                    float bw = Ui.dpf(1f + rnd.nextInt(3));
                    cv.drawRect(x, h * 0.85f, x + bw, h * 0.94f, p);
                    x += bw + Ui.dpf(1f + rnd.nextInt(3));
                }
            }
        }
    }
}
