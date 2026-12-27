package com.oneuibook.prism;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The app's colour themes. "system" follows the phone, "auto" follows the cover of the album being played (dark or
 * light still comes from the phone), anything else is one fixed theme.
 */
final class Theme {
    private Theme() {}

    static final String PREF = "theme", AUTO = "auto", SYSTEM = "system";
    /** The last cover's colour (index into {@link #AUTO_DARK}), so the app opens the way it was left. */
    private static final String PREF_AUTO = "theme_auto";

    static final String[] DARK = {"dark", "black", "navy", "purple", "forest", "wine", "coffee"};
    static final String[] LIGHT = {"light", "cream", "pink", "sky", "mint"};
    private static final String[] AUTO_DARK = {"dark", "navy", "purple", "forest", "wine", "coffee"};
    private static final String[] AUTO_LIGHT = {"light", "sky", "pink", "mint", "pink", "cream"};

    /** Places in a palette. No two places of one palette share a value: {@link #fade} tells them apart by it. */
    static final int BG = 0, GROUPED = 1, CARD = 2, TEXT = 3, TEXT2 = 4, CHIP = 5, EMPTY = 6, ACCENT = 7;

    private static final Map<String, int[]> COLORS = new HashMap<>();
    static {
        add("black", 0x000000, 0x121315, 0xECEDEF, 0x94959B, 0x1D1E21, 0x1F2023, 0xE92D44);
        add("navy", 0x0D1420, 0x172131, 0xE3E8F2, 0x8E9BB2, 0x212D41, 0x243147, 0x5B8FFF);
        add("purple", 0x15111F, 0x211A30, 0xE9E4F3, 0x9F95B4, 0x2C2340, 0x302745, 0xA483FF);
        add("forest", 0x0E1713, 0x17241E, 0xE2EBE6, 0x8CA197, 0x203128, 0x24362D, 0x3CC48C);
        add("wine", 0x1A0F13, 0x28181E, 0xF1E5E8, 0xAD929A, 0x362129, 0x3B252D, 0xF2587A);
        add("coffee", 0x19140F, 0x261F18, 0xEEE7DE, 0xA5988A, 0x332A21, 0x382E25, 0xE89A58);
        add("cream", 0xF3ECDF, 0xFBF7EE, 0x32291E, 0x7C6E5C, 0xE7DDCB, 0xE6DCCB, 0xC25A22);
        add("pink", 0xF9EAEE, 0xFFF7F9, 0x33232A, 0x856A74, 0xF0D9E0, 0xF0DAE1, 0xD63C70);
        add("sky", 0xE6EFF8, 0xF6FAFE, 0x1F2A36, 0x64748A, 0xD5E2F0, 0xD6E2EF, 0x1F6FE0);
        add("mint", 0xE4F1EB, 0xF5FBF8, 0x1D2C26, 0x5F766C, 0xD1E5DB, 0xD3E5DC, 0x128761);
    }

    private static void add(String key, int bg, int card, int text, int text2, int chip, int empty, int accent) {
        int[] c = {bg, bg ^ 1, card, text, text2, chip, empty, accent};
        for (int i = 0; i < c.length; i++) c[i] |= 0xFF000000;
        COLORS.put(key, c);
    }

    private static final int[] NEUTRAL_DARK = {0xFF18191B, 0xFF18191A, 0xFF222326, 0xFFE4E5E8, 0xFF96979C, 0xFF2B2C30, 0xFF2E2F33, Ui.ACCENT_DEFAULT};
    private static final int[] NEUTRAL_LIGHT = {0xFFF6F6F7, 0xFFECEDEF, 0xFFF6F6F6, 0xFF26272A, 0xFF76777C, 0xFFE6E7EA, 0xFFE3E4E7, Ui.ACCENT_DEFAULT};
    private static final int[] NEUTRAL_LIGHT_G = {0xFFECEDEE, 0xFFECEDEF, 0xFFF6F6F7, 0xFF26272A, 0xFF76777C, 0xFFE0E1E4, 0xFFE3E4E7, Ui.ACCENT_DEFAULT};

    /** The app's own greys: soft, no pure white or black, so neither mode glares. */
    static int[] neutral(boolean dark) { return dark ? NEUTRAL_DARK : Ui.gStyle ? NEUTRAL_LIGHT_G : NEUTRAL_LIGHT; }

    static int[] colors(String key) {
        int[] c = COLORS.get(key);
        return c != null ? c : neutral(!"light".equals(key));
    }

    static boolean isDark(String key) {
        for (String k : LIGHT) if (k.equals(key)) return false;
        return true;
    }

    static String chosen(Context c) { return MainActivity.prefs(c).getString(PREF, AUTO); }
    static boolean auto(Context c) { return AUTO.equals(chosen(c)); }

    /** The theme to show for the user's choice. */
    static String resolve(Context c, boolean phoneDark) {
        String k = chosen(c);
        if (AUTO.equals(k)) return autoKey(MainActivity.prefs(c).getInt(PREF_AUTO, 0), phoneDark);
        return COLORS.containsKey(k) || "dark".equals(k) || "light".equals(k) ? k : phoneDark ? "dark" : "light";
    }

    /** Puts a theme's colours in place for everything built or drawn from now on. */
    static void use(String key) {
        Ui.themeKey = key;
        Ui.dark = isDark(key);
        Ui.pal = COLORS.get(key);
    }

    static int label(String key) {
        switch (key) {
            case AUTO: return R.string.theme_auto;
            case SYSTEM: return R.string.accent_dynamic;
            case "light": return R.string.theme_light;
            case "black": return R.string.theme_black;
            case "navy": return R.string.theme_navy;
            case "purple": return R.string.theme_purple;
            case "forest": return R.string.theme_forest;
            case "wine": return R.string.theme_wine;
            case "coffee": return R.string.theme_coffee;
            case "cream": return R.string.theme_cream;
            case "pink": return R.string.theme_pink;
            case "sky": return R.string.theme_sky;
            case "mint": return R.string.theme_mint;
            default: return R.string.theme_dark;
        }
    }

    // ------------------------------------------------------------------ from the cover

    private static String autoKey(int i, boolean dark) {
        String[] a = dark ? AUTO_DARK : AUTO_LIGHT;
        return a[i >= 0 && i < a.length ? i : 0];
    }

    /** The theme for a cover, remembered for the next start. */
    static String fromCover(Context c, Bitmap cover) {
        int i = pick(cover);
        MainActivity.prefs(c).edit().putInt(PREF_AUTO, i).apply();
        return autoKey(i, Ui.dark);
    }

    /** The cover's strongest colour family; 0 when it has next to no colour. */
    static int pick(Bitmap b) {
        final int n = 24;
        Bitmap s = Bitmap.createScaledBitmap(b, n, n, true);
        int[] px = new int[n * n];
        s.getPixels(px, 0, n, 0, 0, n, n);
        float[] sum = new float[AUTO_DARK.length], hsv = new float[3];
        float all = 0;
        for (int p : px) {
            Color.colorToHSV(p, hsv);
            float w = hsv[1] * hsv[1] * hsv[2], h = hsv[0];
            int k = h < 14 || h >= 325 ? 4 : h < 62 ? 5 : h < 170 ? 3 : h < 250 ? 1 : 2;
            sum[k] += w;
            all += w;
        }
        if (all / px.length < 0.05f) return 0;
        int best = 1;
        for (int i = 2; i < sum.length; i++) if (sum[i] > sum[best]) best = i;
        return best;
    }

    // ------------------------------------------------------------------ changing while the app is open

    /** One colour of one view, on its way to the new theme. */
    private interface Dye { void at(int[] now); }

    private static ValueAnimator running;

    /**
     * Turns the open screens to another theme of the same brightness, once and in place: nothing is loaded again and
     * nothing moves. Colours are found by value, so views need not know about it.
     */
    static void fade(MainActivity a, String key) {
        if (running != null) running.end();
        final int[] from = Ui.palette().clone(), to = colors(key).clone();
        to[ACCENT] = Ui.THEME_ACCENT.equals(Ui.accentKey(MainActivity.prefs(a))) ? to[ACCENT] : Ui.ACCENT;
        from[ACCENT] = Ui.ACCENT;
        final View root = a.getWindow().getDecorView();
        final Map<Integer, Integer> seen = new HashMap<>();
        final List<Dye> dyes = new ArrayList<>();
        final List<View> live = new ArrayList<>();
        note(seen, from);
        collect(root, seen, dyes, live);
        final int[] now = from.clone();
        Ui.pal = now;
        Ui.themeKey = key;
        ValueAnimator v = ValueAnimator.ofFloat(0f, 1f);
        v.setDuration(700);
        v.setInterpolator(Ui.STANDARD);
        v.addUpdateListener(x -> {
            float t = (float) x.getAnimatedValue();
            for (int i = 0; i < now.length; i++) now[i] = Ui.mix(from[i], to[i], t);
            note(seen, now);
            Ui.ACCENT = now[ACCENT];
            for (Dye d : dyes) d.at(now);
            for (View w : live) w.invalidate();
        });
        v.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator x) {
                running = null;
                use(key);
                Ui.ACCENT = to[ACCENT];
                for (int c : to) seen.remove(c & 0xFFFFFF);
                // whatever was built while the colours were moving
                List<Dye> late = new ArrayList<>();
                live.clear();
                collect(root, seen, late, live);
                for (Dye d : late) d.at(to);
                for (View w : live) w.invalidate();
                a.themeChanged();
            }
        });
        running = v;
        v.start();
    }

    private static void note(Map<Integer, Integer> seen, int[] c) {
        for (int i = 0; i < c.length; i++) seen.putIfAbsent(c[i] & 0xFFFFFF, i);
    }

    private static int with(int old, int rgb) { return (old & 0xFF000000) | (rgb & 0xFFFFFF); }

    private static Integer place(Map<Integer, Integer> seen, int color) { return color >>> 24 == 0 ? null : seen.get(color & 0xFFFFFF); }

    private static void collect(View v, Map<Integer, Integer> seen, List<Dye> out, List<View> live) {
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            int c = t.getCurrentTextColor();
            Integer i = place(seen, c);
            if (i != null) out.add(n -> t.setTextColor(with(c, n[i])));
        } else if (v instanceof Icons.IconView) {
            Icons.IconView t = (Icons.IconView) v;
            int c = t.color;
            Integer i = place(seen, c);
            if (i != null) out.add(n -> { t.color = with(c, n[i]); t.invalidate(); });
        } else if (v instanceof Pages.DayIcon) {
            Pages.DayIcon t = (Pages.DayIcon) v;
            int c = t.p.getColor();
            Integer i = place(seen, c);
            if (i != null) out.add(n -> { t.p.setColor(with(c, n[i])); t.invalidate(); });
        } else if (v instanceof Img.ArtView ? ((Img.ArtView) v).bitmap() == null : !(v instanceof ViewGroup) || v instanceof Dock) {
            live.add(v);   // draws with the current colours by itself
        }
        paint(v.getBackground(), seen, out);
        if (v instanceof ViewGroup) for (int k = 0; k < ((ViewGroup) v).getChildCount(); k++) collect(((ViewGroup) v).getChildAt(k), seen, out, live);
    }

    private static void paint(Drawable d, Map<Integer, Integer> seen, List<Dye> out) {
        if (d instanceof ColorDrawable) {
            int c = ((ColorDrawable) d).getColor();
            Integer i = place(seen, c);
            if (i != null) out.add(n -> ((ColorDrawable) d).setColor(with(c, n[i])));
        } else if (d instanceof GradientDrawable) {
            GradientDrawable g = (GradientDrawable) d;
            int[] many = g.getColors();
            if (many != null) {
                Integer[] at = new Integer[many.length];
                boolean any = false;
                for (int k = 0; k < many.length; k++) any |= (at[k] = place(seen, many[k])) != null;
                if (any) out.add(n -> {
                    int[] c = many.clone();
                    for (int k = 0; k < c.length; k++) if (at[k] != null) c[k] = with(c[k], n[at[k]]);
                    g.setColors(c);
                });
            } else if (g.getColor() != null) {
                int c = g.getColor().getDefaultColor();
                Integer i = place(seen, c);
                if (i != null) out.add(n -> g.setColor(with(c, n[i])));
            }
        } else if (d instanceof LayerDrawable) {
            for (int k = 0; k < ((LayerDrawable) d).getNumberOfLayers(); k++) paint(((LayerDrawable) d).getDrawable(k), seen, out);
        } else if (d instanceof CoverBackdrop) {
            out.add(n -> ((CoverBackdrop) d).setPageColor(n[BG]));
        }
    }

    // ------------------------------------------------------------------ settings

    /** A theme in miniature: its background with a card and its accent; "auto" shows the colours it can take. */
    static final class Swatch extends View {
        private final String key;
        private final boolean on;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path clip = new Path();

        Swatch(Context c, String key, boolean on) {
            super(c);
            this.key = key;
            this.on = on;
        }

        private void mini(Canvas c, String k, float w, float h) {
            int[] col = colors(k);
            c.drawColor(col[BG]);
            p.setColor(col[CARD]);
            r.set(w * 0.14f, h * 0.2f, w * 0.86f, h * 0.8f);
            c.drawRoundRect(r, Ui.dpf(6), Ui.dpf(6), p);
            p.setColor(col[ACCENT]);
            c.drawCircle(w * 0.31f, h * 0.5f, h * 0.13f, p);
            p.setColor(col[TEXT]);
            r.set(w * 0.46f, h * 0.38f, w * 0.76f, h * 0.38f + Ui.dpf(3));
            c.drawRoundRect(r, Ui.dpf(2), Ui.dpf(2), p);
            p.setColor(col[TEXT2]);
            r.set(w * 0.46f, h * 0.56f, w * 0.68f, h * 0.56f + Ui.dpf(3));
            c.drawRoundRect(r, Ui.dpf(2), Ui.dpf(2), p);
        }

        @Override protected void onDraw(Canvas c) {
            float in = Ui.dpf(3.5f), w = getWidth() - 2 * in, h = getHeight() - 2 * in, rad = Ui.dpf(11);
            p.setStyle(Paint.Style.FILL);
            c.save();
            c.translate(in, in);
            clip.reset();
            clip.addRoundRect(0, 0, w, h, rad, rad, Path.Direction.CW);
            c.clipPath(clip);
            if (AUTO.equals(key)) {
                String[] k = Ui.dark ? AUTO_DARK : AUTO_LIGHT;
                int[] order = {1, 3, 5, 4, 2};
                for (int i = 0; i < order.length; i++) {
                    p.setColor(colors((Ui.dark ? k : AUTO_DARK)[order[i]])[ACCENT]);
                    c.drawRect(w * i / order.length, 0, w * (i + 1) / order.length + 1, h, p);
                }
                Icons.draw(c, Icons.NOTE, w / 2, h / 2, Ui.dpf(20), 0xFFFFFFFF);
            } else if (SYSTEM.equals(key)) {
                mini(c, "light", w, h);
                c.clipRect(w / 2, 0, w, h);
                mini(c, "dark", w, h);
            } else mini(c, key, w, h);
            c.restore();
            p.setStyle(Paint.Style.STROKE);
            float s = on ? Ui.dpf(2.2f) : Math.max(1f, Ui.dpf(0.8f)), o = on ? s / 2 : in;
            p.setStrokeWidth(s);
            p.setColor(on ? Ui.ACCENT : Ui.dark ? 0x2EFFFFFF : 0x1F000000);
            r.set(o, o, getWidth() - o, getHeight() - o);
            c.drawRoundRect(r, rad + in - o, rad + in - o, p);
        }
    }
}
