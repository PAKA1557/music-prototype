package com.oneuibook.prism;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The equalizer settings as one plain config for the processing chain inside YouTube Music's web player
 * ({@code res/raw/ytm_fx.js}). Every gain is worked out here, with the same numbers Android's effects get for
 * songs on the phone, so the page only builds filters from it.
 */
final class SoundFx {
    private SoundFx() {}

    /** Multiband split points of the tone's dynamics (Hz) and the top band's edge. */
    static final float[] MBC_CUTS = {180f, 1600f, 7500f, 20000f};

    /** Last report from the web player: "on", "drm", "fail", "none" or "" (not hooked yet). */
    static volatile String webState = "";
    /** Per-song level: the song YouTube measured, its loudness (dB) and the change applied (dB). */
    static volatile String loudVid = "";
    static volatile float loudDb, loudApplied;

    /** 10-band EQ band edges: halfway (geometrically) between the band centres, like {@link Eq#apply}. */
    static float[] eqCuts() {
        float[] c = new float[Eq.FREQ.length];
        for (int b = 0; b < c.length; b++) c[b] = b == c.length - 1 ? 20000f : (float) Math.sqrt(Eq.FREQ[b] * (double) Eq.FREQ[b + 1]);
        return c;
    }

    private static JSONArray arr(float[] v) throws Exception {
        JSONArray a = new JSONArray();
        for (float x : v) a.put(Math.round(x * 100f) / 100.0);
        return a;
    }

    static JSONObject webConfig(Context c) {
        JSONObject o = new JSONObject();
        try {
            o.put("bypass", Tone.bypassHold);
            // tone curve, dynamics, width, limiter
            boolean toneOn = Tone.enabled(c);
            JSONObject t = new JSONObject().put("on", toneOn);
            if (toneOn) {
                float str = Tone.strength(c) / 100f;
                float dynK = (Tone.dyn(c) / 100f) * str;
                float spcK = (Tone.space(c) / 100f) * str;
                t.put("cuts", arr(Tone.EQ_CUTOFFS)).put("gains", arr(Tone.computeBandGains(c)));
                if (dynK > 0.01f) {
                    JSONArray mbc = new JSONArray();
                    for (int i = 0; i < MBC_CUTS.length; i++) {
                        mbc.put(new JSONObject()
                                .put("ratio", 1f + (i >= 2 ? 0.65f : 0.35f) * dynK)
                                .put("thr", -22)
                                .put("post", (i >= 2 ? 2.6f : 1.1f) * dynK));
                    }
                    t.put("mbc", mbc);
                }
                if (spcK > 0.02f) t.put("width", 1f + 0.6f * Math.min(1f, spcK));
                t.put("lim", Tone.limiter(c));
            }
            o.put("tone", t);
            // 10-band EQ
            boolean eqOn = Eq.on(c);
            JSONObject e = new JSONObject().put("on", eqOn);
            if (eqOn) {
                float[] g = new float[Eq.FREQ.length];
                boolean boost = false;
                for (int b = 0; b < g.length; b++) { g[b] = Eq.gain(c, b); if (g[b] > 0) boost = true; }
                e.put("cuts", arr(eqCuts())).put("gains", arr(g)).put("boost", boost);
            }
            o.put("eq", e);
            o.put("mono", BitPerfect.mono(c));
            o.put("xfeed", BitPerfect.crossfeed(c));
            o.put("norm", BitPerfect.replayGain(c));
            o.put("pan", BitPerfect.balance(c) / 100.0);
        } catch (Exception ignored) {}
        return o;
    }

    /** Sends the current settings to YouTube Music's player (no-op when it isn't open). */
    static void push(Context c) {
        if (c == null) return;
        YouTubeMusic.setFx(webConfig(c).toString());
    }

    /** Where YouTube Music's sound processing stands, in words. */
    static String webStatus(Context c) {
        switch (webState) {
            case "on": return c.getString(R.string.fx_status_ytm);
            case "drm": return c.getString(R.string.fx_status_drm);
            case "fail": case "none": return c.getString(R.string.fx_status_failed);
            default: return c.getString(R.string.fx_status_waiting);
        }
    }

    /** "This song: +3.0 dB" when per-song level is on and YouTube told us the song's loudness. */
    static String levelStatus(Context c) {
        if (!BitPerfect.replayGain(c) || loudVid.isEmpty() || !Player.ytm()) return "";
        return c.getString(R.string.fx_level_now, String.format(java.util.Locale.US, "%+.1f dB", loudApplied));
    }
}
