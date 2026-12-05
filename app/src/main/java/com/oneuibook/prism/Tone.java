package com.oneuibook.prism;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.BassBoost;
import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.audiofx.Virtualizer;
import android.text.TextPaint;
import android.view.View;

import java.util.Locale;

/**
 * Tone (the equalizer's preset curve): a 12-band curve worked out from the preset, the sliders and the tone
 * character, plus 4-band dynamics, a limiter and stereo width.
 *
 * <p>Where it runs: songs on the phone get Android audio effects on their own MediaPlayer session; YouTube Music
 * gets the same numbers inside its web player (Web Audio, {@link SoundFx}), so it only ever touches this app's
 * sound. Nothing is attached to the phone's whole output. (It used to be called "NPU" enhancement; no NPU is
 * involved, it is ordinary equalizing.) Preference keys keep their old names so saved settings carry over.
 */
final class Tone {
    private Tone() {}

    static final String PREF_ON = "npu_audio_on";
    static final String PREF_PROFILE = "npu_profile";
    static final String PREF_STRENGTH = "npu_strength";
    static final String PREF_AIR = "npu_air";
    static final String PREF_DYN = "npu_dyn";
    static final String PREF_VOCAL = "npu_vocal";
    static final String PREF_BASS = "npu_bass";
    static final String PREF_SPACE = "npu_space";
    static final String PREF_HARMONICS = "npu_harmonics";
    static final String PREF_LIMITER = "npu_limiter";
    static final String PREF_PER_DEVICE = "npu_per_device";
    static final String PREF_HIRES_GLOW = "hires_glow";

    static final String[] PROFILES = {"natural", "studio", "vocal", "air"};
    static final int[] PROFILE_NAMES = {
            R.string.bpa_prof_natural, R.string.bpa_prof_studio, R.string.bpa_prof_vocal, R.string.bpa_prof_air
    };
    // {strength, air, dyn, vocal, bass, space}
    static final int[][] PROFILE_VALS = {
            {60, 55, 45, 35, 40, 25}, // natural
            {80, 75, 70, 50, 55, 40}, // studio master
            {70, 55, 50, 85, 35, 30}, // vocal clarity
            {85, 95, 65, 45, 50, 55}, // hi-res air
    };

    static final String[] HARMONICS = {"studio", "crystal", "tube"};
    static final int[] HARMONIC_NAMES = {
            R.string.bpa_harm_studio, R.string.bpa_harm_crystal, R.string.bpa_harm_tube
    };

    static final float[] EQ_CUTOFFS = {45f, 90f, 180f, 360f, 700f, 1400f, 2800f, 4800f, 8000f, 12000f, 16000f, 20000f};

    private static DynamicsProcessing dp;
    private static Equalizer eqFx;
    private static BassBoost bassFx;
    private static LoudnessEnhancer loudFx;
    private static Virtualizer virt;
    private static int dpSession = -1;
    private static int localSession = -1;
    private static boolean usingFallbackFx;
    private static String activeEngine = "";
    private static String lastDeviceKey = "";
    private static long lastWebApplyMs;
    /** True while the A/B button is held: everything off, to hear the original. */
    static volatile boolean bypassHold;

    /** Works on every phone (the old chipset check is gone). */
    static boolean isSupported() { return true; }

    static boolean enabled(Context c) { return MainActivity.prefs(c).getBoolean(PREF_ON, false); }
    static boolean glowEnabled(Context c) { return MainActivity.prefs(c).getBoolean(PREF_HIRES_GLOW, true); }
    static boolean perDevice(Context c) { return MainActivity.prefs(c).getBoolean(PREF_PER_DEVICE, true); }

    static void setEnabled(Context c, boolean on) {
        if (!isSupported()) on = false;
        MainActivity.prefs(c).edit().putBoolean(PREF_ON, on).apply();
        apply(c, true);
        Player.notifyAll0();
    }

    static void setBypassHold(Context c, boolean hold) {
        if (bypassHold == hold) return;
        bypassHold = hold;
        apply(c, true);
    }

    static String profile(Context c) { return MainActivity.prefs(c).getString(PREF_PROFILE, "studio"); }
    static String harmonics(Context c) { return MainActivity.prefs(c).getString(PREF_HARMONICS, "studio"); }
    static int strength(Context c) { return clampPct(MainActivity.prefs(c).getInt(PREF_STRENGTH, 75)); }
    static int air(Context c) { return clampPct(MainActivity.prefs(c).getInt(PREF_AIR, 70)); }
    static int dyn(Context c) { return clampPct(MainActivity.prefs(c).getInt(PREF_DYN, 60)); }
    static int vocal(Context c) { return clampPct(MainActivity.prefs(c).getInt(PREF_VOCAL, 45)); }
    static int bass(Context c) { return clampPct(MainActivity.prefs(c).getInt(PREF_BASS, 50)); }
    static int space(Context c) { return clampPct(MainActivity.prefs(c).getInt(PREF_SPACE, 35)); }
    static boolean limiter(Context c) { return MainActivity.prefs(c).getBoolean(PREF_LIMITER, true); }

    private static int clampPct(int v) { return Math.max(0, Math.min(100, v)); }

    static void setProfile(Context c, int idx) {
        if (idx < 0 || idx >= PROFILES.length) return;
        int[] v = PROFILE_VALS[idx];
        MainActivity.prefs(c).edit()
                .putString(PREF_PROFILE, PROFILES[idx])
                .putInt(PREF_STRENGTH, v[0])
                .putInt(PREF_AIR, v[1])
                .putInt(PREF_DYN, v[2])
                .putInt(PREF_VOCAL, v[3])
                .putInt(PREF_BASS, v[4])
                .putInt(PREF_SPACE, v[5])
                .apply();
        savePerDevice(c);
        apply(c, true);
    }

    static void setHarmonics(Context c, String mode) {
        MainActivity.prefs(c).edit().putString(PREF_HARMONICS, mode).apply();
        savePerDevice(c);
        apply(c, true);
    }

    static void setParam(Context c, String key, int pct) {
        MainActivity.prefs(c).edit()
                .putInt(key, clampPct(pct))
                .putString(PREF_PROFILE, "custom")
                .apply();
        savePerDevice(c);
        apply(c, false);
    }

    /** Saves current tuning under the connected Bluetooth / USB DAC name when per-device memory is enabled. */
    private static void savePerDevice(Context c) {
        if (!perDevice(c)) return;
        String dk = devicePrefKey(c);
        if (dk.isEmpty()) return;
        String pack = profile(c) + "|" + strength(c) + "|" + air(c) + "|" + dyn(c) + "|" + vocal(c)
                + "|" + bass(c) + "|" + space(c) + "|" + harmonics(c);
        MainActivity.prefs(c).edit().putString("npu_dev_" + dk, pack).apply();
    }

    /** Restores saved tuning automatically whenever the user switches to another remembered output device. */
    static void syncPerDevice(Context c) {
        if (!perDevice(c)) return;
        String dk = devicePrefKey(c);
        if (dk.isEmpty() || dk.equals(lastDeviceKey)) return;
        lastDeviceKey = dk;
        String pack = MainActivity.prefs(c).getString("npu_dev_" + dk, null);
        if (pack == null) return;
        String[] p = pack.split("\\|");
        if (p.length < 8) return;
        try {
            MainActivity.prefs(c).edit()
                    .putString(PREF_PROFILE, p[0])
                    .putInt(PREF_STRENGTH, Integer.parseInt(p[1]))
                    .putInt(PREF_AIR, Integer.parseInt(p[2]))
                    .putInt(PREF_DYN, Integer.parseInt(p[3]))
                    .putInt(PREF_VOCAL, Integer.parseInt(p[4]))
                    .putInt(PREF_BASS, Integer.parseInt(p[5]))
                    .putInt(PREF_SPACE, Integer.parseInt(p[6]))
                    .putString(PREF_HARMONICS, p[7])
                    .apply();
        } catch (Throwable ignored) {}
    }

    private static String devicePrefKey(Context c) {
        AudioInfo.OutputSpec s = AudioInfo.current(c);
        if (!s.external || s.deviceName == null || s.deviceName.isEmpty()) return "";
        return Integer.toHexString(s.deviceName.toLowerCase(Locale.US).hashCode());
    }

    /** The tone character's name as shown ("기본", "밝게", "따뜻하게"). */
    static String harmonyName(Context c) {
        String h = harmonics(c);
        for (int i = 0; i < HARMONICS.length; i++) if (HARMONICS[i].equals(h)) return c.getString(HARMONIC_NAMES[i]);
        return "";
    }

    /** The chosen preset's name ("내추럴", … or "내 설정" once a slider was moved). */
    static String presetName(Context c) {
        String p = profile(c);
        for (int i = 0; i < PROFILES.length; i++) if (PROFILES[i].equals(p)) return c.getString(PROFILE_NAMES[i]);
        return c.getString(R.string.bpa_prof_custom);
    }

    static String summary(Context c) {
        if (!enabled(c)) return c.getString(R.string.bpa_sub_off);
        return presetName(c) + " · " + strength(c) + "%";
    }

    /** Where the tone is being applied right now, in words. */
    static String status(Context c) {
        if (bypassHold) return c.getString(R.string.bpa_ab_bypassing);
        if (!enabled(c)) return c.getString(R.string.bpa_sub_off);
        if (BitPerfect.activeRate > 0) return c.getString(R.string.fx_status_bitperfect);
        if (Player.ytm()) return SoundFx.webStatus(c);
        if (Player.local()) return activeEngine.isEmpty() ? c.getString(R.string.fx_status_waiting) : c.getString(R.string.fx_status_local, activeEngine);
        return c.getString(R.string.fx_status_waiting);
    }

    /** Computes the 12-band Pre-EQ gain curve (dB) from current sliders + harmonic voicing mode. */
    static float[] computeBandGains(Context c) {
        float str = strength(c) / 100f;
        float airK = (air(c) / 100f) * str;
        float vocK = (vocal(c) / 100f) * str;
        float basK = (bass(c) / 100f) * str;
        String hm = harmonics(c);
        boolean crystal = "crystal".equals(hm);
        boolean tube = "tube".equals(hm);
        float airMul = crystal ? 1.32f : (tube ? 0.65f : 1.0f);
        float warmAdd = tube ? (2.6f * str) : (crystal ? -1.1f * str : 0f);
        // Oversampling filter voicing (Sharp / Slow / Minimum Phase) & headphone crossfeed low-mid compensation
        String flt = BitPerfect.filter(c);
        float flt16 = "slow".equals(flt) ? -0.9f : ("min".equals(flt) ? 0.45f : 0f);
        float flt20 = "slow".equals(flt) ? -1.8f : ("min".equals(flt) ? 0.35f : 0.4f);
        float xfeedWarm = BitPerfect.crossfeed(c) ? 0.65f : 0f;
        float ditherAir = "ns".equals(BitPerfect.dither(c)) ? 0.45f : 0f;
        return new float[]{
                clampDb(6.8f * basK + (tube ? 1.0f * str : 0f)),     // 45 Hz sub-bass
                clampDb(5.2f * basK + warmAdd * 0.4f + xfeedWarm),    // 90 Hz punch bass
                clampDb(1.8f * basK + warmAdd + xfeedWarm * 0.8f),    // 180 Hz warmth
                clampDb(-1.4f * str + warmAdd * 0.7f),                // 360 Hz mud cut / tube body
                clampDb(-0.6f * str + warmAdd * 0.35f),               // 700 Hz clean low-mid
                clampDb(1.8f * vocK),                                 // 1.4 kHz vocal body
                clampDb(4.8f * vocK),                                 // 2.8 kHz vocal presence
                clampDb(5.4f * vocK + (crystal ? 0.8f * str : 0f)),   // 4.8 kHz clarity
                clampDb(5.2f * airK * airMul),                        // 8 kHz brilliance
                clampDb(6.8f * airK * airMul + ditherAir),            // 12 kHz air
                clampDb(7.8f * airK * airMul + flt16 + ditherAir),    // 16 kHz ultra-air
                clampDb(6.2f * airK * airMul + flt20)                 // 20 kHz harmonic sheen
        };
    }

    private static float clampDb(float db) { return Math.max(-6f, Math.min(9.5f, db)); }
    static void attachLocalSession(Context c, int audioSessionId) {
        localSession = audioSessionId;
        apply(c, true);
    }

    static void apply(Context c) { apply(c, true); }

    /**
     * Real-time zero-latency DSP update:
     * 1) Commits full Eq / Mbc / Limiter objects to DynamicsProcessing (required on Samsung One UI HALs)
     *    and verifies {@code setEnabled(true) == AudioEffect.SUCCESS}.
     * 2) If DynamicsProcessing is unavailable or rejected on the target session, automatically attaches a
     *    5-band Equalizer + BassBoost + LoudnessEnhancer native DSP fallback chain so audible changes are real.
     * 3) During A/B bypassHold, immediately toggles all native effects off (0ms) without tearing down sessions.
     */
    static void apply(Context c, boolean immediateWeb) {
        if (c == null) return;
        syncPerDevice(c);
        boolean want = enabled(c) && !bypassHold && BitPerfect.activeRate <= 0;
        float str = strength(c) / 100f;
        float airK = (air(c) / 100f) * str;
        float dynK = (dyn(c) / 100f) * str;
        float vocK = (vocal(c) / 100f) * str;
        float basK = (bass(c) / 100f) * str;
        float spcK = (space(c) / 100f) * str;
        boolean limOn = limiter(c);

        long now = android.os.SystemClock.uptimeMillis();
        if (immediateWeb || now - lastWebApplyMs >= 45) {
            lastWebApplyMs = now;
            SpotifyWeb.setNpuEnhancer(want && !Player.local() && !Player.ytm(), 6.8f * airK, 4.8f * vocK, 5.8f * basK, dynK);
            // YouTube Music: the same tone inside its own player (and nothing on the phone's other sounds)
            SoundFx.push(c);
        }

        // Android effects only for songs on the phone, on their own player session
        if (!want || !Player.local() || localSession <= 0) {
            setAllFxEnabled(false);
            if (!bypassHold || !Player.local()) release();
            return;
        }
        int targetSession = localSession;
        if (dpSession != -1 && dpSession != targetSession) release();

        float[] gains = computeBandGains(c);
        boolean ok = false;
        StringBuilder eng = new StringBuilder();

        // Path A: 12-band DynamicsProcessing (full object commit for Samsung HAL live updates)
        if (!usingFallbackFx) {
            try {
                final float[] mbcCut = {180f, 1600f, 7500f, 20000f};
                if (dp == null) {
                    DynamicsProcessing.Config cfg = new DynamicsProcessing.Config.Builder(
                            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                            true, EQ_CUTOFFS.length,
                            true, mbcCut.length,
                            false, 0,
                            true).build();
                    try {
                        dp = new DynamicsProcessing(100, targetSession, cfg);
                    } catch (Throwable prioErr) {
                        dp = new DynamicsProcessing(0, targetSession, cfg);
                    }
                    dpSession = targetSession;
                }
                DynamicsProcessing.Eq preEq = new DynamicsProcessing.Eq(true, true, EQ_CUTOFFS.length);
                for (int i = 0; i < EQ_CUTOFFS.length; i++) {
                    preEq.setBand(i, new DynamicsProcessing.EqBand(true, EQ_CUTOFFS[i], gains[i]));
                }
                dp.setPreEqAllChannelsTo(preEq);

                DynamicsProcessing.Mbc mbc = new DynamicsProcessing.Mbc(true, dynK > 0.01f, mbcCut.length);
                for (int i = 0; i < mbcCut.length; i++) {
                    float ratio = 1f + (i >= 2 ? 0.65f : 0.35f) * dynK;
                    float postGain = (i >= 2 ? 2.6f : 1.1f) * dynK;
                    mbc.setBand(i, new DynamicsProcessing.MbcBand(
                            dynK > 0.01f, mbcCut[i], 2.5f, 55f, ratio, -22f, 6f, -65f, 1f + 0.35f * dynK, 0f, postGain));
                }
                dp.setMbcAllChannelsTo(mbc);

                DynamicsProcessing.Limiter lim = new DynamicsProcessing.Limiter(limOn, true, 0, 1f, 45f, 10f, -0.4f, 0f);
                dp.setLimiterAllChannelsTo(lim);
                int rc = dp.setEnabled(true);
                if (rc == AudioEffect.SUCCESS && dp.getEnabled()) {
                    ok = true;
                    eng.append("DynamicsProcessing 12-Band");
                } else {
                    try { dp.setEnabled(false); dp.release(); } catch (Throwable ignored) {}
                    dp = null;
                    usingFallbackFx = true;
                }
            } catch (Throwable t) {
                try { if (dp != null) { dp.setEnabled(false); dp.release(); } } catch (Throwable ignored) {}
                dp = null;
                usingFallbackFx = true;
            }
        }

        // Path B: Universal native fallback (Equalizer + BassBoost + LoudnessEnhancer)
        if (!ok) {
            ok = applyFallbackFx(targetSession, gains, basK, dynK, eng);
        }

        // Virtualizer stereo soundstage width (works alongside both Path A and Path B)
        try {
            if (spcK > 0.02f) {
                if (virt == null) virt = new Virtualizer(100, targetSession);
                if (virt.getStrengthSupported()) {
                    virt.setStrength((short) Math.round(Ui.clamp(spcK, 0f, 1f) * 1000f));
                }
                if (virt.setEnabled(true) == AudioEffect.SUCCESS) {
                    if (eng.length() > 0) eng.append(" + ");
                    eng.append("Spatial");
                    ok = true;
                }
            } else if (virt != null) {
                virt.setEnabled(false);
            }
        } catch (Throwable ignored) {}

        if (ok) {
            dpSession = targetSession;
            activeEngine = eng.toString();
        } else {
            activeEngine = "";
        }
    }

    private static boolean applyFallbackFx(int session, float[] gains12, float basK, float dynK, StringBuilder eng) {
        boolean any = false;
        // 1) Multi-band Equalizer mapped from our 12-band curve
        try {
            if (eqFx == null) eqFx = new Equalizer(100, session);
            short bands = eqFx.getNumberOfBands();
            short[] range = eqFx.getBandLevelRange();
            short minMb = range[0], maxMb = range[1];
            for (short b = 0; b < bands; b++) {
                float centerHz = eqFx.getCenterFreq(b) / 1000f;
                float gDb = sampleCurveDb(gains12, centerHz);
                short mb = (short) Math.max(minMb, Math.min(maxMb, Math.round(gDb * 100f)));
                eqFx.setBandLevel(b, mb);
            }
            if (eqFx.setEnabled(true) == AudioEffect.SUCCESS) {
                eng.append("EQ");
                any = true;
            }
        } catch (Throwable ignored) {}

        // 2) Sub-bass enhancer
        try {
            if (basK > 0.02f) {
                if (bassFx == null) bassFx = new BassBoost(100, session);
                if (bassFx.getStrengthSupported()) {
                    bassFx.setStrength((short) Math.round(Ui.clamp(basK, 0f, 1f) * 850f));
                }
                if (bassFx.setEnabled(true) == AudioEffect.SUCCESS) {
                    if (eng.length() > 0) eng.append("+");
                    eng.append("Bass");
                    any = true;
                }
            } else if (bassFx != null) {
                bassFx.setEnabled(false);
            }
        } catch (Throwable ignored) {}

        // 3) Dynamic range / loudness lift
        try {
            if (dynK > 0.02f) {
                if (loudFx == null) loudFx = new LoudnessEnhancer(session);
                loudFx.setTargetGain(Math.round(dynK * 380f)); // up to +3.8 dB crisp dynamic lift
                if (loudFx.setEnabled(true) == AudioEffect.SUCCESS) {
                    if (eng.length() > 0) eng.append("+");
                    eng.append("Dyn");
                    any = true;
                }
            } else if (loudFx != null) {
                loudFx.setEnabled(false);
            }
        } catch (Throwable ignored) {}
        return any;
    }

    private static float sampleCurveDb(float[] gains12, float hz) {
        if (hz <= EQ_CUTOFFS[0]) return gains12[0];
        for (int i = 1; i < EQ_CUTOFFS.length; i++) {
            if (hz <= EQ_CUTOFFS[i]) {
                float k = (hz - EQ_CUTOFFS[i - 1]) / Math.max(1f, EQ_CUTOFFS[i] - EQ_CUTOFFS[i - 1]);
                return Ui.lerp(gains12[i - 1], gains12[i], k);
            }
        }
        return gains12[gains12.length - 1];
    }

    private static void setAllFxEnabled(boolean on) {
        if (dp != null) { try { dp.setEnabled(on); } catch (Throwable ignored) {} }
        if (eqFx != null) { try { eqFx.setEnabled(on); } catch (Throwable ignored) {} }
        if (bassFx != null) { try { bassFx.setEnabled(on); } catch (Throwable ignored) {} }
        if (loudFx != null) { try { loudFx.setEnabled(on); } catch (Throwable ignored) {} }
        if (virt != null) { try { virt.setEnabled(on); } catch (Throwable ignored) {} }
    }

    static void release() {
        activeEngine = "";
        dpSession = -1;
        usingFallbackFx = false;
        if (dp != null) { try { dp.setEnabled(false); dp.release(); } catch (Throwable ignored) {} dp = null; }
        if (eqFx != null) { try { eqFx.setEnabled(false); eqFx.release(); } catch (Throwable ignored) {} eqFx = null; }
        if (bassFx != null) { try { bassFx.setEnabled(false); bassFx.release(); } catch (Throwable ignored) {} bassFx = null; }
        if (loudFx != null) { try { loudFx.setEnabled(false); loudFx.release(); } catch (Throwable ignored) {} loudFx = null; }
        if (virt != null) { try { virt.setEnabled(false); virt.release(); } catch (Throwable ignored) {} virt = null; }
    }

    // ================================================================ curve preview
    // ================================================================ Live Frequency Response Curve View
    /** Real-time interactive 12-band frequency response graph inside Bit-Perfect Assist. */
    static final class CurveView extends View {
        private final Paint gridP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint zeroP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint lineP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillP = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint lblP = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint badgeP = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Path curve = new Path(), area = new Path();

        CurveView(Context c) {
            super(c);
            gridP.setStyle(Paint.Style.STROKE);
            gridP.setStrokeWidth(Math.max(1f, Ui.dpf(0.7f)));
            zeroP.setStyle(Paint.Style.STROKE);
            zeroP.setStrokeWidth(Math.max(1f, Ui.dpf(1.0f)));
            zeroP.setPathEffect(new android.graphics.DashPathEffect(new float[]{Ui.dpf(4), Ui.dpf(4)}, 0));
            lineP.setStyle(Paint.Style.STROKE);
            lineP.setStrokeWidth(Ui.dpf(2.6f));
            lineP.setStrokeCap(Paint.Cap.ROUND);
            lineP.setStrokeJoin(Paint.Join.ROUND);
            dotP.setStyle(Paint.Style.FILL);
            fillP.setStyle(Paint.Style.FILL);
            lblP.setTextSize(Ui.sp(9.5f));
            lblP.setTypeface(Ui.medium);
            lblP.setTextAlign(Paint.Align.CENTER);
            badgeP.setTextSize(Ui.sp(10.5f));
            badgeP.setTypeface(Ui.semibold);
            badgeP.setTextAlign(Paint.Align.RIGHT);
        }

        @Override protected void onMeasure(int ws, int hs) {
            setMeasuredDimension(MeasureSpec.getSize(ws), Ui.dp(146));
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float padL = Ui.dpf(26), padR = Ui.dpf(16), padT = Ui.dpf(24), padB = Ui.dpf(24);
            float gw = w - padL - padR, gh = h - padT - padB;
            // dB range: -4 dB (bottom) to +10 dB (top) -> 0 dB sits at 10/14 = 71.4% down
            float minDb = -4f, maxDb = 10f;
            float zeroY = padT + gh * (maxDb / (maxDb - minDb));

            // Horizontal reference lines (+9, +4, 0, -4 dB)
            gridP.setColor(Ui.dark ? 0x1EFFFFFF : 0x14000000);
            zeroP.setColor(Ui.dark ? 0x44FFFFFF : 0x33000000);
            lblP.setColor(Ui.text3());
            lblP.setTextAlign(Paint.Align.RIGHT);
            for (int db : new int[]{9, 4, 0, -4}) {
                float y = padT + gh * ((maxDb - db) / (maxDb - minDb));
                c.drawLine(padL, y, w - padR, y, db == 0 ? zeroP : gridP);
                c.drawText((db > 0 ? "+" : "") + db, padL - Ui.dpf(5), y + Ui.dpf(3), lblP);
            }
            lblP.setTextAlign(Paint.Align.CENTER);
            String[] labels = {"45Hz", "200Hz", "1kHz", "4kHz", "16kHz"};
            float[] fracs = {0f, 0.25f, 0.50f, 0.75f, 1f};
            for (int i = 0; i < labels.length; i++) {
                float x = padL + gw * fracs[i];
                c.drawLine(x, padT, x, padT + gh, gridP);
                c.drawText(labels[i], x, h - Ui.dpf(6), lblP);
            }

            boolean bypassing = bypassHold;
            boolean on = enabled(getContext()) && !bypassing;
            float[] gains = on ? computeBandGains(getContext()) : new float[EQ_CUTOFFS.length];
            int n = gains.length;
            float[] xs = new float[n], ys = new float[n];
            float peakDb = 0f;
            for (int i = 0; i < n; i++) {
                if (gains[i] > peakDb) peakDb = gains[i];
                xs[i] = padL + gw * (i / (float) (n - 1));
                float db = Ui.clamp(gains[i], minDb, maxDb);
                ys[i] = padT + gh * ((maxDb - db) / (maxDb - minDb));
            }

            curve.reset();
            area.reset();
            curve.moveTo(xs[0], ys[0]);
            area.moveTo(xs[0], zeroY);
            area.lineTo(xs[0], ys[0]);
            for (int i = 0; i < n - 1; i++) {
                float mx = (xs[i] + xs[i + 1]) / 2f;
                curve.cubicTo(mx, ys[i], mx, ys[i + 1], xs[i + 1], ys[i + 1]);
                area.cubicTo(mx, ys[i], mx, ys[i + 1], xs[i + 1], ys[i + 1]);
            }
            area.lineTo(xs[n - 1], zeroY);
            area.close();

            int col = bypassing ? 0xFFFF9F0A : (on ? Ui.ACCENT : Ui.text3());
            fillP.setShader(new LinearGradient(0, padT, 0, padT + gh,
                    Ui.alpha(col, on ? 0.34f : 0.12f), 0x00000000, Shader.TileMode.CLAMP));
            c.drawPath(area, fillP);
            fillP.setShader(null);
            lineP.setColor(on || bypassing ? col : Ui.alpha(col, 0.55f));
            lineP.setPathEffect(bypassing ? new android.graphics.DashPathEffect(new float[]{Ui.dpf(6), Ui.dpf(4)}, 0) : null);
            c.drawPath(curve, lineP);
            lineP.setPathEffect(null);

            // Band anchor dots so every slider drag gives crisp visual feedback
            if (on) {
                dotP.setColor(col);
                for (int i = 0; i < n; i++) c.drawCircle(xs[i], ys[i], Ui.dpf(2.4f), dotP);
            }

            // Live readout badge at top-right
            badgeP.setColor(col);
            Context cx = getContext();
            String readout = bypassing ? cx.getString(R.string.bpa_ab_bypassing)
                    : (on ? cx.getString(R.string.tone_peak, String.format(Locale.US, "+%.1f dB", peakDb), harmonyName(cx))
                    : cx.getString(R.string.bpa_sub_off));
            c.drawText(readout, w - padR, Ui.dpf(15), badgeP);
        }
    }
}
