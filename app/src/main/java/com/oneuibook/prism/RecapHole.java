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
    /** Page length the story should give this page (normal 8-type run vs unlocked hidden-card run). */
    static final long PAGE_MS = 19000;
    static final long PAGE_MS_HIDDEN = 23000;

    static long pageMs(boolean hiddenUnlocked) { return hiddenUnlocked ? PAGE_MS_HIDDEN : PAGE_MS; }

    // the clock (ms from the first frame)
    private static final long HOLE_IN = 520, GREET0 = 320, GREET_STEP = 330, POP = 380, HOP = 360, SUMMON = 420;
    private static final long DIVE0 = 6300, DIVE_STEP = 360, DIVE = 900;
    /** Fast Follower (Zuck) immediately intrudes right after Amodei+Altman jump, shocking the remaining five. */
    private static final long ZUCK_IN = 6950, SUMMON_ZUCK = 260, SHOCK0 = 7120, SHOCK_DUR = 800, ZUCK_DIVE = 7320, AFTER_ZUCK = 8100;
    /**
     * They have just been summoned out of nowhere and find each other there: at SURPRISE they all notice one another
     * and each takes it in its own way (a mark over the head), for FUSS, then they settle and look at the hole.
     */
    private static final long SURPRISE = 2900, FUSS = 2600;
    /** Rim member count: all 8 regular listener types (original 7 + Fast Follower index 7). */
    private static final int RIM_N = 8;
    /** How late each notices (by rim character): Altman, GPT, Deep, Grok, Amodei, Gem, Cl, Zuck. */
    private static final long[] LATE = {200, 150, 0, 0, 100, 0, 250, 0};
    private static final int ALTMAN = 0, GPT = 1, DEEP = 2, GROK = 3, AMODEI = 4, GEM = 5, CL = 6, ZUCK = 7;
    private final float[] markX = new float[RIM_N], markY = new float[RIM_N], markA = new float[RIM_N], markS = new float[RIM_N];
    private final String[] markT = new String[RIM_N];
    /**
     * Hidden Card (Trendsetter Ahyeon, index 8): excluded from regular runs because her semi-realistic art style
     * stands apart; unlocked only once all 8 regular listener IDs have been collected.
     */
    private static final long LAST_DIVE_END = AFTER_ZUCK + 4 * DIVE_STEP + DIVE;
    private static final long OWN0 = LAST_DIVE_END + 260, WALK = 1500, PAUSE = 450, STAIRS = 2000,
            OWN_END = OWN0 + WALK + PAUSE + STAIRS;
    private static final long CARD0_NORMAL = LAST_DIVE_END + 500;
    private static final long CARD0_HIDDEN = OWN_END + 650;
    private static final long RISE = 640, SPIN = 2300, CLOSE = 520;
    private static final int O_WALK_A = 0, O_WALK_B = 1, O_STAND = 2, O_STEP_A = 3, O_STEP_B = 4;

    /** The places round the rim, left to right (degrees, 90 is nearest the viewer); 304 is Zuck's intrusion spot. */
    private static final float[] ANGLES = {160, 205, 235, 262, 290, 304, 318, 20};
    /** Who stands where, left to right (rim index): Deep, Amodei, Cl, Gem, GPi, Zuck(intrudes), Altman, Grok. */
    private static final int[] PLACES = {DEEP, AMODEI, CL, GEM, GPT, ZUCK, ALTMAN, GROK};
    /** Initial summon order (0..6) for the original seven so Zuck's spot leaves no summon gap. */
    private static final int[] GREET_ORDER = {5, 4, 0, 6, 1, 3, 2, -1};
    /** Dive sequence slot: 0=Amodei+Altman, -1=Zuck intrusion, 1..5=Gem, GPi, Cl, Deep, Grok. */
    private static final int[] SLOT = {0, 2, 4, 5, 0, 1, 3, -1};

    private static long diveAt(int k) {
        if (k == ZUCK) return ZUCK_DIVE;
        int n = SLOT[k];
        return n == 0 ? DIVE0 : AFTER_ZUCK + (long) (n - 1) * DIVE_STEP;
    }

    private final boolean hiddenUnlocked;
    private final long card0, pageMs;
    private final int mine;
    /** The runners-up (second and third best fit), small in the mouth of the hole once yours has stopped. */
    private final ImageView[] runners = new ImageView[2];
    /** The three best fits' figures, sharp enough to fill half the screen. */
    private final Bitmap[] big = new Bitmap[3];
    private final TextView name;
    private final String[] typeNames;
    /** The camera: zoom Z about P, P landing on T (Z, Px, Py, Tx, Ty). */
    private final float[] cam = {1, 0, 0, 0, 0};
    /** "1st", "2nd", "3rd" over each card once there are three. */
    private final TextView[] rankTags = new TextView[3];
    private final int[] top;
    private final float[] scores;
    /** Which of the three is up large (0 best), the one before it, and when that changed (page clock). */
    private int focus, lastFocus;
    private long swipedAt = -1;
    private final String status, note0;
    private final String[] notes;
    private final ImageView[] chars = new ImageView[RIM_N];
    private final ImageView owner;
    private final Bitmap[] ownPose = new Bitmap[5];
    private int ownShowing = -1;
    /** Where her feet are on her pictures' canvas, and her size and spot at the edge. */
    private float ownFeet = 0.986f, os, ox, oy;
    private final int[] spot = new int[RIM_N];      // rim character -> place on the rim
    private final Bitmap[] faces = new Bitmap[RecapStory.TYPES];
    /** Each rim character's drawn sprites: standing, greeting face, in the air, tucked in for the drop (same canvas, feet at FEET). */
    private final Bitmap[][] pose = new Bitmap[RIM_N][4];
    private final int[] showing = {-1, -1, -1, -1, -1, -1, -1, -1};
    private static final int STAND = 0, GREET = 1, AIR = 2, DROP = 3;
    /** Where the feet are on the sprites' square canvas. */
    private static final float FEET = 862f / 1024f;
    private final FrameLayout card;
    private final ImageView cardImg;
    /** The card that comes up is the type's listener ID (see {@link RecapIds.Card}). */
    private final RecapIds.Card face;
    private final RecapFx.Sparkles burst;
    private final TextView question;
    private final View[] reveal;
    /** The three best fits' shares of the whole, in percent. */
    private final int[] share;
    private final long[] flips;                 // when the card shows its next type
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Path path = new android.graphics.Path();
    private final float[] pt = new float[2];

    // layout: a floor seen in perspective (camera 1 unit above it, horizon at hy, focal length f), the funnel's
    // middle Z0 ahead, its rim R1 wide
    private static final float Z0 = 2.2f, A = 0.38f, RIM = 1.1f;
    private float cx, cy, rx, hy, f, R1, base;
    private final float[] fx = new float[RIM_N], fy = new float[RIM_N], fs = new float[RIM_N];
    private long start = -1, frozen = -1;
    private int shown = -2;   // -1: the one it stopped on, sharp

    RecapHole(Context c, int[] top, float[] scores, boolean gold, String status, String note, String extra) {
        this(c, top, scores, gold, status, note, extra, false);
    }

    RecapHole(Context c, int[] top, float[] scores, boolean gold, String status, String note, String extra, boolean hiddenUnlocked) {
        super(c);
        this.hiddenUnlocked = hiddenUnlocked;
        this.card0 = hiddenUnlocked ? CARD0_HIDDEN : CARD0_NORMAL;
        this.pageMs = pageMs(hiddenUnlocked);
        this.mine = top[0];
        this.top = top;
        this.scores = scores;
        this.status = status;
        this.note0 = note;
        this.notes = c.getResources().getStringArray(R.array.rc_persona_notes);
        final int mine = top[0];
        setClipChildren(false);
        setWillNotDraw(false);

        // back of the rim first, so the ones in front stand over them
        Integer[] byDepth = {0, 1, 2, 3, 4, 5, 6, 7};
        java.util.Arrays.sort(byDepth, (a, b) -> Float.compare((float) Math.sin(Math.toRadians(ANGLES[a])), (float) Math.sin(Math.toRadians(ANGLES[b]))));
        for (int place = 0; place < RIM_N; place++) spot[PLACES[place]] = place;
        int px = Ui.dp(150);
        for (int k = 0; k < RecapStory.TYPES; k++) faces[k] = RecapProps.bitmap(c, RecapProps.typeRes(k), px);
        // the camera comes in close, so the figures are loaded a little larger than they first stand
        for (int k = 0; k < RIM_N; k++) for (int q = 0; q < 4; q++) pose[k][q] = RecapProps.bitmap(c, poseRes(k, q), Ui.dp(170));
        for (int i = 0; i < 3; i++) big[i] = RecapProps.bitmap(c, RecapProps.typeRes(top[i]), Ui.dp(380));
        typeNames = c.getResources().getStringArray(R.array.rc_personas);
        int[] typeAt = new int[RIM_N];
        for (int k = 0; k < RIM_N; k++) typeAt[spot[k]] = k;
        for (int place : byDepth) {
            int k = typeAt[place];
            ImageView iv = new ImageView(c);
            iv.setImageBitmap(pose[k][STAND]);
            iv.setAlpha(0f);
            chars[k] = iv;
            addView(iv, new LayoutParams(0, 0));
        }
        // Hidden character Ahyeon (t9): loaded only when all 8 regular listener IDs have been collected.
        owner = new ImageView(c);
        owner.setAlpha(0f);
        owner.setVisibility(INVISIBLE);
        if (hiddenUnlocked) {
            int[] ownRes = ownerRes(c);
            Bitmap fig = RecapProps.bitmap(c, R.drawable.prop_type_9, Ui.dp(320));
            for (int q = 0; q < ownPose.length; q++) ownPose[q] = ownRes[q] != 0 ? RecapProps.bitmap(c, ownRes[q], Ui.dp(320)) : fig;
            if (ownRes[O_STAND] != 0) ownFeet = FEET;
        }
        addView(owner, new LayoutParams(0, 0));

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
        card.setBackground(null);
        card.setElevation(0f);
        // the figure itself comes up out of the hole, not a card with a small picture of it
        face = new RecapIds.Card(c);
        face.setTag(gold);
        face.setVisibility(GONE);
        card.addView(face, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.setAlpha(0f);
        card.setTag("keep");
        addView(card, new LayoutParams(0, 0));
        burst = new RecapFx.Sparkles(c, 16, 4242L + mine);
        burst.setAlpha(0f);
        addView(burst, new LayoutParams(0, 0));
        for (int i = 0; i < 2; i++) {
            ImageView rc = new ImageView(c);
            rc.setScaleType(ImageView.ScaleType.FIT_CENTER);
            rc.setImageBitmap(big[i + 1]);
            rc.setAlpha(0f);
            runners[i] = rc;
            addView(rc, new LayoutParams(0, 0));
        }
        // how much of each of the three best fits the period was: their weights split 100 between them
        share = shares(top, scores);
        for (int i = 0; i < 3; i++) {
            TextView tag = Ui.text(c, c.getString(R.string.rc_rank_n, i + 1) + " " + typeNames[top[i]] + " · " + share[i] + "%", 12f, Ui.medium, RecapViews.SOFT);
            tag.setTag("keep");
            tag.setShadowLayer(Ui.dpf(6), 0, Ui.dpf(1), 0x99000818);
            tag.setAlpha(0f);
            rankTags[i] = tag;
            addView(tag, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        question = text(c, c.getString(R.string.rc_type_q), 30f, Ui.heavy);
        question.setLetterSpacing(-0.035f);
        question.setPadding(Ui.dp(26), Ui.dp(12), Ui.dp(26), 0);
        addView(question, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        // under the figure, left-aligned as on the other pages: whether the ID went into the collection, the type's
        // name large, what it means, and the figures behind it
        name = text(c, typeNames[mine], 40f, Ui.heavy);
        name.setLetterSpacing(-0.035f);
        StringBuilder mix = new StringBuilder();
        for (int i = 0; i < 3; i++) mix.append(i > 0 ? "  ·  " : "").append(typeNames[top[i]]).append(' ').append(share[i]).append('%');
        this.extra = extra;
        reveal = new View[]{name, text(c, mix.toString(), 14.5f, Ui.semibold), text(c, joinNote(note), 15f, Ui.regular), text(c, status, 12.5f, Ui.regular)};
        ((TextView) reveal[2]).setTextColor(RecapViews.SOFT);
        ((TextView) reveal[3]).setTextColor(RecapViews.SOFT);
        for (View v : reveal) { v.setAlpha(0f); addView(v, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)); }

        // the card's flicks: quick at first, slower and slower, landing on yours
        java.util.List<Long> gaps = new java.util.ArrayList<>();
        long sum = 0;
        for (float gap = 55; sum < SPIN; gap *= 1.13f) { gaps.add((long) gap); sum += (long) gap; }
        flips = new long[gaps.size() + 1];
        long at = card0;
        flips[0] = at;
        for (int i = 0; i < gaps.size(); i++) { at += gaps.get(i); flips[i + 1] = at; }
    }

    private final String extra;

    /** The type's line, then the figures behind it on the next line. */
    /** The three best fits' weights as whole percents adding up to exactly 100 (largest remainders round up). */
    static int[] shares(int[] top, float[] weights) {
        float all = 0;
        float[] w = new float[3];
        for (int i = 0; i < 3; i++) { w[i] = Math.max(0f, weights[top[i]]); all += w[i]; }
        if (all <= 0) { w = new float[]{1, 1, 1}; all = 3; }
        int[] out = new int[3];
        float[] rest = new float[3];
        int sum = 0;
        for (int i = 0; i < 3; i++) { float v = w[i] / all * 100; out[i] = (int) Math.floor(v); rest[i] = v - out[i]; sum += out[i]; }
        while (sum < 100) {
            int b = 0;
            for (int i = 1; i < 3; i++) if (rest[i] > rest[b]) b = i;
            out[b]++; rest[b] = -1; sum++;
        }
        return out;
    }

    private String joinNote(String note) { return extra == null || extra.isEmpty() ? note : note + "\n" + extra; }

    private static TextView text(Context c, String s, float sp, android.graphics.Typeface tf) {
        TextView t = Ui.text(c, s, sp, tf, 0xFFFFFFFF);
        t.setSingleLine(false);
        t.setGravity(Gravity.START);
        t.setShadowLayer(Ui.dpf(10), 0, Ui.dpf(2), 0x88000818);
        t.setPadding(Ui.dp(26), 0, Ui.dp(26), 0);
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
        for (int k = 0; k < RIM_N; k++) {
            double a = Math.toRadians(ANGLES[spot[k]]);
            float z = foot(RIM, (float) a, 1f);
            fs[k] = base * (Z0 / z) * 0.86f;
            fx[k] = pt[0];
            fy[k] = pt[1];
            LayoutParams lp = (LayoutParams) chars[k].getLayoutParams();
            lp.width = lp.height = Math.round(fs[k]);
        }
        // her spot: on the right edge of the hole, a little to the front
        float zo = foot(RIM * 1.05f, (float) Math.toRadians(14), 1f);
        ox = pt[0]; oy = pt[1];
        float ref = base * (Z0 / zo) * 0.86f;
        os = ownFeet == FEET ? ref : ref * (684f / 1024f) / 0.97f;   // the figure fills its picture; sprites do not
        LayoutParams ol = (LayoutParams) owner.getLayoutParams();
        ol.width = ol.height = Math.round(os);
        // the figure that comes up fills close to half the screen
        int cw = Math.round(w * 0.9f), chh = Math.round(h * 0.40f);
        for (ImageView rc : runners) {
            LayoutParams rl = (LayoutParams) rc.getLayoutParams();
            rl.width = cw; rl.height = chh;   // full size, scaled down in the hole
        }
        LayoutParams cl = (LayoutParams) card.getLayoutParams();
        cl.width = cw; cl.height = chh;
        LayoutParams bl = (LayoutParams) burst.getLayoutParams();
        bl.width = Math.round(w * 0.9f); bl.height = Math.round(chh * 1.1f);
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
                {R.drawable.hole_t7_base, R.drawable.hole_t7_face, R.drawable.hole_t7_jump, R.drawable.hole_t7_dive},
                {R.drawable.hole_t8_base, R.drawable.hole_t8_face, R.drawable.hole_t8_jump, R.drawable.hole_t8_dive}};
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
        camera(t);
        update(t);
        cv.save();
        cv.translate(cam[3], cam[4]);
        cv.scale(cam[0], cam[0]);
        cv.translate(-cam[1], -cam[2]);
        drawSpace(cv, t);
        cv.restore();
        super.dispatchDraw(cv);
        drawMarks(cv);
        if (frozen < 0 && t < pageMs) postInvalidateOnAnimation();
    }

    // ------------------------------------------------------------------ the moves

    /** Which way j stands from k: 1 to the right, -1 to the left. */
    private float toward(int k, int j) { return fx[j] >= fx[k] ? 1 : -1; }

    /** Shows {@code text} over k's head from {@code from} ms to {@code to} ms of its fuss (pops in, fades out). */
    private boolean mark(int k, float u, float from, float to, String text) {
        if (u < from || u >= to) return false;
        markT[k] = text;
        markS[k] = clamp(outBack((u - from) / 220f, 2.2f));
        markA[k] = 1 - smooth((u - (to - 220)) / 220f);
        return true;
    }

    /**
     * How each of them takes finding the others there, u ms after noticing (the user's cast and who they are to
     * each other): {lift (dp), turn (deg, + leans right), width, height, face (1: the expression frame)}.
     */
    private float[] react(int k, float u) {
        float[] r = {0, 0, 1, 1, 0};
        markA[k] = 0;
        if (u < 0 || u > FUSS) return r;
        float fade = 1 - smooth((u - FUSS * 0.8f) / (FUSS * 0.2f));
        float sin;
        switch (k) {
            case ALTMAN:   // unruffled and sociable: a smooth smile, two easy nods round at everyone
                r[4] = u < 1700 ? 1 : 0;
                sin = (float) Math.sin(Math.min(u, 1600) / 800f * Math.PI * 2);
                r[3] = 1 - 0.035f * Math.max(0, sin);
                r[1] = -5 * smooth(u / 500f);
                mark(k, u, 0, 1400, "\u266A");
                break;
            case GPT:      // cool: no fuss at all, then a small lean towards her friends Gem and Cl
                r[1] = 4 * toward(k, GEM) * smooth((u - 900) / 500f);
                mark(k, u, 100, 1500, "\u2026");
                break;
            case DEEP:     // simple and friendly: bounces up happily at Amodei next to her...
                if (u < 1100) { r[0] = 9 * Math.abs((float) Math.sin(u / 550f * Math.PI * 2)); r[4] = 1; r[1] = 5 * toward(k, AMODEI); }
                // ...who acts as if she were not there (nor does Cl): no answer at all, so she tilts her head, puzzled
                else { float c = smooth((u - 1100) / 300f); r[1] = 5 * toward(k, AMODEI) * (1 - c) - 7 * toward(k, AMODEI) * c; }
                if (!mark(k, u, 0, 1050, "\u266A")) mark(k, u, 1250, 2300, "?");
                break;
            case GROK:     // acts as if she has seen it all... then it sinks in, late: a real jump
                if (u >= 1000 && u < 1450) { r[0] = 26 * (float) Math.sin((u - 1000) / 450f * Math.PI); r[4] = 1; }
                else if (u >= 1450) r[1] = 5 * toward(k, CL) * smooth((u - 1450) / 400f);   // and back to cool, leaning
                mark(k, u, 1000, 2000, "!?");
                break;
            case AMODEI:   // wary: leans in and studies the others, and only them. Deep, right beside him, he ignores
                // completely: not one glance her way, whatever she does
                r[1] = 7 * toward(k, CL) * smooth(u / 400f);
                mark(k, u, 0, 1600, "?");
                break;
            case GEM:      // jumps out of her skin first (all bluff)...
                if (u < 380) { r[0] = 16 * (float) Math.sin(u / 380f * Math.PI); r[1] = -8 * toward(k, CL); }
                // ...then puffs herself up as if nothing happened
                else { float c = smooth((u - 450) / 300f); r[2] = 1 + 0.05f * c; r[3] = 1 + 0.06f * c; r[1] = 6 * toward(k, CL) * c; r[4] = 1; }
                if (!mark(k, u, 0, 450, "!")) mark(k, u, 550, 2000, "\u266A");
                break;
            case CL:       // Cl: composed, a graceful sway towards Amodei, and stays turned to him. Deep does not exist
                // for her: no look, no reaction
                r[1] = 6 * toward(k, AMODEI) * smooth(u / 500f);
                mark(k, u, 0, 1600, "\u2661");
                break;
            case ZUCK:     // intrudes right after Amodei+Altman jump; holds eerie blank gaze before diving
                break;
        }
        r[0] *= fade; r[1] *= fade;
        r[2] = 1 + (r[2] - 1) * fade; r[3] = 1 + (r[3] - 1) * fade;
        return r;
    }

    /** The marks over their heads while they take each other in. */
    private void drawMarks(Canvas cv) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(Ui.heavy);
        p.setTextAlign(Paint.Align.CENTER);
        for (int k = 0; k < RIM_N; k++) {
            if (markA[k] <= 0.01f || chars[k].getVisibility() != VISIBLE) continue;
            float z = cam[0];
            float X = cam[3] + (markX[k] - cam[1]) * z, Y = cam[4] + (markY[k] - cam[2]) * z;
            p.setTextSize(fs[k] * 0.24f * z * markS[k]);
            p.setShadowLayer(Ui.dpf(8), 0, 0, Ui.alpha(0xFFFFD66B, 0.8f * markA[k]));
            p.setColor(Ui.alpha(0xFFFFF1C4, markA[k]));
            cv.drawText(markT[k], X, Y, p);
        }
        p.clearShadowLayer();
        p.setTextAlign(Paint.Align.LEFT);
    }

    private static float clamp(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
    private static float smooth(float v) { v = clamp(v); return v * v * (3 - 2 * v); }
    private static float outBack(float v, float k) { v = clamp(v) - 1; return v * v * ((k + 1) * v + k) + 1; }

    /** How deep the funnel is: it sinks open at the start and flattens out once the card has stopped. */
    private float open(long t) {
        return clamp(outBack(t / (float) HOLE_IN, 1.2f));   // it stays open: the runners-up spin in it
    }

    // ------------------------------------------------------------------ the camera

    /**
     * Where the camera is: moves in on the hole as they start to dive, glides closer to Ahyeon as she walks in
     * and pauses at the edge, pulls back cleanly as she descends the invisible stairs, and out again for the result.
     */
    private void camera(long t) {
        float w = getWidth(), h = getHeight();
        float[] s0 = {1, cx, cy, cx, cy};
        float[] s1 = {1.5f, cx, cy - rx * 0.25f, cx, h * 0.62f};
        long a0 = DIVE0 - 200, a1 = DIVE0 + 1600;
        float[] from, to;
        float k;
        if (!hiddenUnlocked) {
            long d0 = LAST_DIVE_END - 120, d1 = card0 + 360;
            if (t < a0) { from = s0; to = s0; k = 0; }
            else if (t < d0) { from = s0; to = s1; k = smooth((t - a0) / (float) (a1 - a0)); }
            else { from = s1; to = s0; k = smooth((t - d0) / (float) (d1 - d0)); }
        } else {
            float[] s2 = {2.7f, ox, oy - os * 0.42f, w * 0.54f, h * 0.50f};
            long b0 = OWN0 + WALK / 3, b1 = OWN0 + WALK + PAUSE;
            long c0 = OWN0 + WALK + PAUSE, c1 = OWN_END;
            long d0 = OWN_END, d1 = OWN_END + 900;
            if (t < a0) { from = s0; to = s0; k = 0; }
            else if (t < b0) { from = s0; to = s1; k = smooth((t - a0) / (float) (a1 - a0)); }
            else if (t < c0) { from = s1; to = s2; k = smooth((t - b0) / (float) (b1 - b0)); }
            else if (t < d0) { from = s2; to = s1; k = smooth((t - c0) / (float) (c1 - c0)); }
            else { from = s1; to = s0; k = smooth((t - d0) / (float) (d1 - d0)); }
        }
        for (int i = 0; i < 5; i++) cam[i] = from[i] + (to[i] - from[i]) * k;
    }

    /** Puts a figure standing (feet) at x, y in the room where the camera shows it, as large as it shows it. */
    private void place(View v, float s, float feet, float x, float y, float sx, float sy) {
        float z = cam[0];
        float X = cam[3] + (x - cam[1]) * z, Y = cam[4] + (y - cam[2]) * z;
        v.setTranslationX(X - s / 2f);
        v.setTranslationY(Y - s * feet);
        v.setScaleX(sx * z);
        v.setScaleY(sy * z);
    }

    private void update(long t) {
        if (f <= 0) return;   // not laid out yet
        question.setAlpha(smooth(t / 400f) * (1 - smooth((t - (AFTER_ZUCK + 4 * DIVE_STEP)) / 400f)));
        float dp = Ui.dpf(1);
        for (int k = 0; k < RIM_N; k++) {
            ImageView v = chars[k];
            float s = fs[k];
            v.setPivotX(s / 2f);
            v.setPivotY(s * FEET);           // the feet: they stay on the floor while squashing and shrinking
            float a0 = (float) Math.toRadians(ANGLES[spot[k]]);
            long d = diveAt(k);
            float x = fx[k], y = fy[k];
            float sx = 1, sy = 1, rot = 0, alpha;
            int frame = STAND;
            markA[k] = 0;
            if (k == ZUCK && t < ZUCK_IN) {
                alpha = 0f;
            } else if (t < d) {
                if (k == ZUCK) {
                    // sudden fast-follower intrusion right after Amodei & Altman dive
                    float k2 = smooth((t - ZUCK_IN) / (float) SUMMON_ZUCK);
                    alpha = k2;
                    sx = sy = 0.94f + 0.06f * k2;
                    frame = t >= ZUCK_IN + 120 ? GREET : STAND;
                    mark(k, t - ZUCK_IN, 100, 360, "\u2026");
                } else {
                    long g = GREET0 + (long) GREET_ORDER[k] * GREET_STEP;
                    alpha = smooth((t - g) / (float) SUMMON);
                    float k2 = smooth((t - g) / (float) SUMMON);
                    sx = sy = 0.97f + 0.03f * k2;
                    frame = t >= g + SUMMON && t < g + SUMMON + 900 ? GREET : STAND;
                    // original cast FUSS interactions
                    float u = t - SURPRISE - LATE[k];
                    float[] r = react(k, u);
                    y -= r[0] * dp;
                    rot = r[1];
                    sx *= r[2]; sy *= r[3];
                    if (r[4] > 0) frame = GREET;
                    // collective "!?" shock from the remaining five when Zuck suddenly intrudes
                    float su = t - SHOCK0;
                    if (su >= 0 && su < SHOCK_DUR) {
                        float sp = su / (float) SHOCK_DUR;
                        float hopS = su < 280 ? (float) Math.sin(su / 280f * Math.PI) : 0f;
                        float amp = (k == GEM || k == DEEP || k == GROK) ? 14f : 7f;
                        y -= amp * hopS * dp;
                        rot = 6f * toward(k, ZUCK) * (1f - smooth((sp - 0.65f) / 0.35f));
                        if (su < 420) frame = GREET;
                        mark(k, su, 0, SHOCK_DUR, "!?");
                    }
                }
                markX[k] = x;
                markY[k] = y - s * FEET * 0.92f * sy;
            } else {
                float u = clamp((t - d) / (float) DIVE);
                alpha = 1;
                float dir = (float) Math.cos(a0) < 0 ? 1 : -1;
                float tx = cx + (fx[k] - cx) * 0.12f, ty = cy + Ui.dpf(6);
                if (k == GROK) {
                    // Grok: hesitates trembling on the rim, reluctantly JUMPS up (AIR), then squeezes her eyes
                    // tightly shut in fear (DROP, >_< clutching knees) near the apex and drops straight in
                    float hop = 64 * dp;
                    if (u < 0.24f) {
                        float c = smooth(u / 0.24f);
                        frame = GREET;
                        sy = 1f - 0.22f * c;
                        sx = 1f + 0.13f * c;
                        x += (float) Math.sin(u * 125f) * 2.5f * dp * c;
                        rot = -dir * 4f * c;
                        mark(k, (t - d), 10, 260, "\u2026!");
                        markX[k] = x;
                        markY[k] = y - s * FEET * 0.88f * sy;
                    } else if (u < 0.62f) {
                        float c = (u - 0.24f) / 0.38f;
                        float e = 1f - (1f - c) * (1f - c);
                        // liftoff with scared sweating jump -> squeezes eyes shut tightly before falling
                        frame = u < 0.43f ? AIR : DROP;
                        x = fx[k] + (tx - fx[k]) * 0.42f * e + (float) Math.sin(u * 110f) * 1.4f * dp;
                        y = fy[k] - e * hop;
                        float grow = 1f + 0.12f * e;
                        if (u < 0.43f) {
                            float st = 1f - smooth(c / 0.5f);
                            sy = grow * (1f + 0.10f * st);
                            sx = grow * (1f - 0.06f * st);
                            rot = dir * 5f * e + 4f * (float) Math.sin(c * Math.PI * 3);
                        } else {
                            // scrunches tight with eyes squeezed shut (> <)
                            sy = grow * 0.96f;
                            sx = grow * 0.98f;
                            rot = dir * 6f * e;
                        }
                    } else {
                        float c = (u - 0.62f) / 0.38f;
                        float e = c * c;
                        float x1 = fx[k] + (tx - fx[k]) * 0.42f, y1 = fy[k] - hop;
                        frame = DROP;
                        x = x1 + (tx - x1) * e;
                        y = y1 + (ty - y1) * e;
                        float sc = 1.10f * (1f - 0.92f * smooth(c));
                        sx = sc * 0.98f;
                        sy = sc * (0.96f + 0.10f * c);
                        rot = dir * 6f * (1f - c);
                        alpha = 1f - smooth((c - 0.7f) / 0.3f);
                    }
                } else if (k == AMODEI) {
                    // Amodei: unathletic stiff nerd jump (low awkward hop + clumsy mid-air wobble)
                    float hop = 46 * dp;
                    frame = u < 0.18f ? STAND : u < 0.58f ? AIR : DROP;
                    if (u < 0.18f) {
                        float c = u / 0.18f;
                        sy = 1 - 0.22f * c; sx = 1 + 0.12f * c;
                        rot = -dir * 4 * c;
                    } else if (u < 0.58f) {
                        float c = (u - 0.18f) / 0.40f;
                        float e = 1 - (1 - c) * (1 - c);
                        x = fx[k] + (tx - fx[k]) * 0.42f * e;
                        y = fy[k] - e * hop;
                        float grow = 1 + 0.10f * e;
                        sx = grow * (1f + 0.05f * (float) Math.sin(c * Math.PI * 3));
                        sy = grow * (1f - 0.04f * (float) Math.sin(c * Math.PI * 3));
                        rot = dir * 7 * e + 11f * (float) Math.sin(c * Math.PI * 3);
                    } else {
                        float c = (u - 0.58f) / 0.42f;
                        float e = c * c;
                        float x1 = fx[k] + (tx - fx[k]) * 0.42f, y1 = fy[k] - hop;
                        x = x1 + (tx - x1) * e;
                        y = y1 + (ty - y1) * e;
                        float sc = 1.10f * (1 - 0.92f * smooth(c));
                        sx = sc; sy = sc * (1 + 0.08f * c);
                        rot = dir * 10 * (1 - c);
                        alpha = 1 - smooth((c - 0.7f) / 0.3f);
                    }
                } else {
                    float hop = k == ZUCK ? 44 * dp : 74 * dp;
                    frame = u < 0.14f ? STAND : u < 0.56f ? AIR : DROP;
                    if (u < 0.14f) {                        // crouch
                        float c = u / 0.14f;
                        sy = 1 - 0.18f * c; sx = 1 + 0.1f * c;
                    } else if (u < 0.56f) {                 // up and a little towards the viewer
                        float c = (u - 0.14f) / 0.42f;
                        float e = 1 - (1 - c) * (1 - c);
                        x = fx[k] + (tx - fx[k]) * 0.45f * e;
                        y = fy[k] - e * hop;
                        float st = 1 - smooth(c / 0.4f);
                        float grow = 1 + 0.15f * e;
                        sy = grow * (1 + 0.12f * st); sx = grow * (1 - 0.07f * st);
                        rot = dir * (k == ZUCK ? 3 : 6) * e;
                    } else {                                // and down into it, quickly smaller
                        float c = (u - 0.56f) / 0.44f;
                        float e = c * c;
                        float x1 = fx[k] + (tx - fx[k]) * 0.45f, y1 = fy[k] - hop;
                        x = x1 + (tx - x1) * e;
                        y = y1 + (ty - y1) * e;
                        float sc = 1.15f * (1 - 0.92f * smooth(c));
                        if (k == ZUCK) {
                            sx = sc * 1.15f; sy = sc * 1.05f;
                            rot = dir * 2 * (1 - c);
                        } else {
                            sx = sc; sy = sc * (1 + 0.1f * c);
                            rot = dir * 6 * (1 - c);
                        }
                        alpha = 1 - smooth((c - 0.7f) / 0.3f);
                    }
                }
            }
            if (showing[k] != frame) { showing[k] = frame; v.setImageBitmap(pose[k][frame]); }
            place(v, s, FEET, x, y, sx, sy);
            v.setRotation(rot);
            v.setAlpha(alpha);
            v.setVisibility(alpha <= 0.01f ? INVISIBLE : VISIBLE);
        }

        if (hiddenUnlocked) updateOwner(t, dp);
        else { owner.setAlpha(0f); owner.setVisibility(INVISIBLE); }

        // the card, up out of the bottom of the funnel
        // TODO(hidden-card-anim): when hiddenUnlocked, branch to dedicated Hidden ID card reveal animation once finalized.
        float cw = card.getWidth(), ch = card.getHeight();
        float rise = (t - card0) / (float) RISE;
        if (t < settles()) for (int j = 0; j < 2; j++) { runners[j].setVisibility(INVISIBLE); }
        if (t < settles()) for (TextView tg : rankTags) tg.setAlpha(0f);
        if (rise <= 0) { card.setAlpha(0); card.setVisibility(INVISIBLE); }
        else {
            card.setVisibility(VISIBLE);
            float from = cy;
            float r = outBack(rise, 1.4f);
            float ty = getHeight() * 0.265f;
            card.setTranslationX(cx - cw / 2f);
            card.setTranslationY(from + (ty - from) * r - ch / 2f);
            long end = settles();
            float land = (t - end) / 360f;
            float bump = land > 0 && land < 1 ? (float) Math.sin(land * Math.PI) * 0.1f : 0;
            float sc = (0.2f + 0.8f * clamp(r)) + bump;
            card.setScaleX(sc); card.setScaleY(sc);
            card.setRotation(t < end ? (float) Math.sin(t / 70.0) * 4 * (1 - clamp((t - card0) / (float) (end - card0))) : 0);
            card.setAlpha(smooth(rise * 3));
            int i = 0;
            while (i + 1 < flips.length && flips[i + 1] <= t) i++;
            int n = RecapStory.TYPES;
            int k = (mine - (flips.length - 1 - i) % n + n * 100) % n;
            // flicking through them small and fast, then the one it stops on sharp
            if (t >= settles()) k = -1;
            if (k != shown) { shown = k; cardImg.setImageBitmap(k < 0 ? big[0] : faces[k]); }
            burst.setTranslationX(cx - burst.getWidth() / 2f);
            burst.setTranslationY(ty - burst.getHeight() / 2f);
            burst.setAlpha(smooth((t - end) / 300f));
            float y = ty + ch / 2f + 10 * dp;
            for (int j = 0; j < reveal.length; j++) {
                float a = smooth((t - end - 250 - j * 160) / 420f);
                reveal[j].setAlpha(a);
                reveal[j].setTranslationY(y - reveal[j].getTop() + (1 - a) * 16 * dp);
                y += reveal[j].getHeight() + (j == 0 ? 4 : 8) * dp;
            }
            // after it stops: the three best fits, one large above, the other two turning in the hole; a swipe up
            // brings the next one up and sends the large one down into the hole (down goes back)
            if (t >= end) layoutTop3(t, end, ty, dp);
        }
    }

    /** Ahyeon (Trendsetter, 9th type): walks in regally, pauses at the rim, and steps calmly down invisible stairs. */
    private void updateOwner(long t, float dp) {
        ImageView v = owner;
        float s = os;
        if (s <= 0) return;
        long u = t - OWN0;
        if (u < 0 || u > WALK + PAUSE + STAIRS) { v.setAlpha(0f); v.setVisibility(INVISIBLE); return; }
        v.setVisibility(VISIBLE);
        float x = ox, y = oy, sc = 1f, alpha = 1f;
        int frame;
        if (u < WALK) {
            // poised walk from off the right edge to the rim
            float c = u / (float) WALK;
            float e = 1 - (1 - c) * (1 - c);
            x = getWidth() + s * 0.55f + (ox - getWidth() - s * 0.55f) * e;
            y = oy - (float) Math.abs(Math.sin(u / 280.0 * Math.PI)) * 2f * dp * (1 - c);
            frame = (u / 280) % 2 == 0 ? O_WALK_A : O_WALK_B;
        } else if ((u -= WALK) < PAUSE) {
            // calm ISTP pause at the edge looking down
            frame = O_STAND;
        } else {
            // four unhurried steps down invisible stairs into the blue hole (no jump, no flash)
            u -= PAUSE;
            int steps = 4;
            float stepMs = STAIRS / (float) steps;
            int stepIdx = Math.min(steps - 1, (int) (u / stepMs));
            float sf = clamp((u - stepIdx * stepMs) / stepMs);
            float stepped = (stepIdx + smooth(sf)) / (float) steps;
            float prog = clamp(u / (float) STAIRS);
            float tx = cx + (ox - cx) * 0.08f, ty = cy + 36 * dp;
            x = ox + (tx - ox) * smooth(prog);
            y = oy + (ty - oy) * stepped;
            sc = 1f - 0.76f * smooth(prog);
            alpha = 1f - smooth((prog - 0.70f) / 0.30f);
            frame = (stepIdx % 2 == 0) ? O_STEP_A : O_STEP_B;
        }
        if (ownShowing != frame) { ownShowing = frame; v.setImageBitmap(ownPose[frame]); }
        v.setPivotX(s / 2f);
        v.setPivotY(s * ownFeet);
        place(v, s, ownFeet, x, y, sc, sc);
        v.setRotation(0f);
        v.setAlpha(alpha);
    }

    /** Ahyeon's 5 drawn sprites (hole_t9_walk_a ... step_b), 0 where missing. */
    private static int[] ownerRes(Context c) {
        String[] names = {"hole_t9_walk_a", "hole_t9_walk_b", "hole_t9_base", "hole_t9_step_a", "hole_t9_step_b"};
        int[] r = new int[names.length];
        for (int i = 0; i < names.length; i++) r[i] = c.getResources().getIdentifier(names[i], "drawable", c.getPackageName());
        return r;
    }

    /** The page clock now (what {@link #at} froze it at, or the time since the first frame). */
    private long now() { return frozen >= 0 ? frozen : start < 0 ? 0 : android.os.SystemClock.uptimeMillis() - start; }

    /** A swipe up (+1) brings the next best fit up large; down (-1) goes back. False when there is nothing to do. */
    boolean swipe(int dir) {
        long t = now();
        if (t < settles() + 900) return false;
        int f = Math.max(0, Math.min(2, focus + dir));
        if (f == focus) return false;
        lastFocus = focus;
        focus = f;
        swipedAt = t;
        name.setText(typeNames[top[f]]);
        ((TextView) reveal[2]).setText(f == 0 ? joinNote(note0) : notes[top[f]]);
        invalidate();
        return true;
    }

    /** Where card {@code rank} is when {@code f} is up large: {x, y (centre), scale, spin weight}. */
    private float[] place(int rank, int f, float ty, float bigH) {
        if (rank == f) return new float[]{cx, ty, 1f, 0f};
        int slot = 0;
        for (int i = 0; i < rank; i++) if (i != f) slot++;
        float sc = 0.26f;
        return new float[]{cx + (slot == 0 ? -1 : 1) * rx * 0.5f, cy + bigH * sc * 0.1f, sc, 1f};
    }

    private void layoutTop3(long t, long end, float ty, float dp) {
        View[] views = {card, runners[0], runners[1]};
        float bigH = card.getHeight();
        float p = swipedAt < 0 ? 1f : smooth((t - swipedAt) / 650f);
        for (int rank = 0; rank < 3; rank++) {
            View v = views[rank];
            float[] a = place(rank, swipedAt < 0 ? focus : lastFocus, ty, bigH), b = place(rank, focus, ty, bigH);
            // the one going up rises in an arc; the one going down drops into the hole
            float x = a[0] + (b[0] - a[0]) * p, y = a[1] + (b[1] - a[1]) * p;
            if (swipedAt >= 0 && a[2] != b[2]) y -= (float) Math.sin(p * Math.PI) * 40 * dp * (b[2] > a[2] ? 1 : -0.4f);
            float sc = a[2] + (b[2] - a[2]) * p, spinW = a[3] + (b[3] - a[3]) * p;
            float appear = rank == 0 ? 1f : smooth((t - end - 700 - (rank - 1) * 220) / 500f);
            if (spinW > 0) y += (float) Math.sin((t + rank * 700) / 520.0) * 3 * dp * spinW + (1 - appear) * bigH * sc * 0.4f;
            float spin = 1f;   // figures don't turn like cards; they only bob
            float bump = 0f;
            if (rank == 0 && swipedAt < 0) { float land = (t - end) / 360f; bump = land > 0 && land < 1 ? (float) Math.sin(land * Math.PI) * 0.1f : 0; }
            v.setVisibility(appear <= 0.01f ? INVISIBLE : VISIBLE);
            v.setAlpha(appear);
            v.setTranslationX(x - v.getWidth() / 2f);
            v.setTranslationY(y - v.getHeight() / 2f);
            v.setScaleX((sc + bump) * spin);
            v.setScaleY(sc + bump);
            v.setRotation(0);
            v.setZ(sc > 0.6f ? Ui.dpf(4) : 0);
            TextView tag = rankTags[rank];
            float ta = sc > 0.6f ? 0f : appear;   // only the small ones are labelled; the large one has its name below
            tag.setAlpha(ta);
            tag.setTranslationX(x - tag.getWidth() / 2f);
            tag.setTranslationY(y + v.getHeight() * sc / 2f + 2 * dp);
        }
        // the large card's sparkles follow only the best one
        burst.setAlpha(burst.getAlpha() * (focus == 0 ? 1f : 0f));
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

        // where each one is summoned: a soft ring of light on the floor, flaring and fading
        for (int k = 0; k < RIM_N; k++) {
            long startAt = k == ZUCK ? ZUCK_IN : GREET0 + (long) GREET_ORDER[k] * GREET_STEP;
            float q = (t - startAt) / (k == ZUCK ? 650f : 900f);
            if (q <= 0 || q >= 1) continue;
            float a = (float) Math.sin(q * Math.PI) * (1 - q * 0.5f);
            float r0 = fs[k] * (0.22f + 0.18f * q);
            cv.save();
            cv.scale(1f, 0.32f, fx[k], fy[k]);
            int c0 = k == ZUCK ? 0xFFD8F0C4 : 0xFFBFD4FF;
            int c1 = k == ZUCK ? 0xFF84B878 : 0xFF7FA2FF;
            p.setShader(new RadialGradient(fx[k], fy[k], r0, new int[]{Ui.alpha(c0, 0.75f * a), Ui.alpha(c1, 0.35f * a), c1 & 0x00FFFFFF},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(fx[k], fy[k], r0, p);
            p.setShader(null);
            cv.restore();
        }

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
        // a ring of light down the shaft where each wave went in (Amodei+Altman, Zuck, remaining 5, optional Ahyeon)
        long[] splashes = hiddenUnlocked
                ? new long[]{DIVE0 + DIVE, ZUCK_DIVE + DIVE, AFTER_ZUCK + DIVE, AFTER_ZUCK + DIVE_STEP + DIVE,
                        AFTER_ZUCK + 2 * DIVE_STEP + DIVE, AFTER_ZUCK + 3 * DIVE_STEP + DIVE,
                        AFTER_ZUCK + 4 * DIVE_STEP + DIVE, OWN_END - 80}
                : new long[]{DIVE0 + DIVE, ZUCK_DIVE + DIVE, AFTER_ZUCK + DIVE, AFTER_ZUCK + DIVE_STEP + DIVE,
                        AFTER_ZUCK + 2 * DIVE_STEP + DIVE, AFTER_ZUCK + 3 * DIVE_STEP + DIVE,
                        AFTER_ZUCK + 4 * DIVE_STEP + DIVE};
        for (long sp : splashes) {
            float q = (t - sp) / 800f;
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
        drawIlluminati(cv, t, far, near);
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

    /**
     * Brief translucent pale-gold triangle + all-seeing eye with vertical slit pupil over the hole grid while Zuck
     * plunges in his lizard dive (7,824..8,220 ms). Drawn strictly from page clock {@code t} so {@link #at} reproduces it.
     */
    private void drawIlluminati(Canvas cv, long t, float far, float near) {
        long t0 = ZUCK_DIVE + Math.round(DIVE * 0.56f);
        long t1 = ZUCK_DIVE + DIVE;
        if (t < t0 || t > t1) return;
        float dt = t - t0, dur = t1 - t0;
        float a = dt < 90f ? smooth(dt / 90f) : 1f - smooth((dt - 90f) / (dur - 90f));
        if (a <= 0.01f) return;
        float prog = clamp(dt / dur);
        float my = (far + near) * 0.50f;
        float ry = Math.max(Ui.dpf(14), (near - far) * 0.44f);
        float r = Math.min(rx * 0.56f, ry * 1.35f) * (1f - 0.28f * prog);

        cv.save();
        // perspective compression to lie inside the hole grid
        cv.translate(cx, my);
        cv.scale(1f, 0.58f);

        // subtle translucent gold glow
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(0, 0, r * 1.4f,
                new int[]{Ui.alpha(0xFFFFE594, 0.24f * a), Ui.alpha(0xFFD6B25E, 0.08f * a), 0x00D6B25E},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        cv.drawCircle(0, 0, r * 1.4f, p);
        p.setShader(null);

        // equilateral triangle (apex up)
        float topY = -r * 0.96f, baseY = r * 0.66f, halfW = r * 0.94f;
        path.reset();
        path.moveTo(0, topY);
        path.lineTo(halfW, baseY);
        path.lineTo(-halfW, baseY);
        path.close();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.MITER);
        p.setStrokeWidth(Ui.dpf(1.8f));
        p.setColor(Ui.alpha(0xFFFFE594, 0.68f * a));
        cv.drawPath(path, p);

        // almond eye centered inside triangle
        float ey = r * 0.08f, ew = r * 0.46f, eh = r * 0.26f;
        path.reset();
        path.moveTo(-ew, ey);
        path.quadTo(0, ey - eh * 1.55f, ew, ey);
        path.quadTo(0, ey + eh * 1.55f, -ew, ey);
        path.close();
        p.setStrokeWidth(Ui.dpf(1.5f));
        p.setColor(Ui.alpha(0xFFFFEEB8, 0.72f * a));
        cv.drawPath(path, p);

        // iris ring + vertical reptilian slit pupil
        float ir = eh * 0.68f;
        cv.drawCircle(0, ey, ir, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Ui.alpha(0xFFFFF4CC, 0.78f * a));
        path.reset();
        path.moveTo(0, ey - ir * 0.86f);
        path.quadTo(ir * 0.28f, ey, 0, ey + ir * 0.86f);
        path.quadTo(-ir * 0.28f, ey, 0, ey - ir * 0.86f);
        path.close();
        cv.drawPath(path, p);

        cv.restore();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(Ui.dpf(1.1f));
    }

    /** A grid point, sunk where the funnel is. */
    private void point(float x, float z, float open) {
        float dz = Z0 - z;
        float r = (float) Math.sqrt(x * x + dz * dz) / R1;
        project(x, z, dip(r, open));
    }
}
