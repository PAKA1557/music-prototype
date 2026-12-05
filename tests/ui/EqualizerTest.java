package com.oneuibook.prism;

import static org.junit.Assert.*;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** The equalizer's settings as sent to YouTube Music's player, the badge text, and what no longer counts as Hi-Res. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "ko")
public class EqualizerTest {
    Context app;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        MainActivity.prefs(app).edit().clear().commit();
        Tone.bypassHold = false;
    }

    @Test public void toneCurveGoesToTheWebPlayerUnchanged() throws Exception {
        Tone.setProfile(app, 0);                       // 내추럴
        MainActivity.prefs(app).edit().putBoolean(Tone.PREF_ON, true).commit();
        JSONObject cfg = SoundFx.webConfig(app);
        JSONObject t = cfg.getJSONObject("tone");
        assertTrue(t.getBoolean("on"));
        float[] want = Tone.computeBandGains(app);
        JSONArray g = t.getJSONArray("gains"), cuts = t.getJSONArray("cuts");
        assertEquals(12, g.length());
        for (int i = 0; i < 12; i++) {
            assertEquals(want[i], g.getDouble(i), 0.006);
            assertEquals(Tone.EQ_CUTOFFS[i], cuts.getDouble(i), 0.01);
        }
        // natural preset: strength 60, dyn 45, space 25 -> dynamics and width as Android's effects get them
        JSONArray mbc = t.getJSONArray("mbc");
        assertEquals(4, mbc.length());
        float dynK = 0.45f * 0.6f;
        assertEquals(1 + 0.35f * dynK, mbc.getJSONObject(0).getDouble("ratio"), 1e-4);
        assertEquals(2.6f * dynK, mbc.getJSONObject(3).getDouble("post"), 1e-4);
        assertEquals(1 + 0.6f * 0.25f * 0.6f, t.getDouble("width"), 1e-4);
        assertTrue(t.getBoolean("lim"));
    }

    @Test public void offAndBypassAreSentAsSuch() throws Exception {
        JSONObject cfg = SoundFx.webConfig(app);
        assertFalse(cfg.getJSONObject("tone").getBoolean("on"));
        assertFalse(cfg.getJSONObject("eq").getBoolean("on"));
        assertFalse(cfg.getBoolean("mono"));
        Tone.bypassHold = true;
        assertTrue(SoundFx.webConfig(app).getBoolean("bypass"));
        Tone.bypassHold = false;
    }

    @Test public void tenBandsAndHeadphoneOptions() throws Exception {
        Eq.setPreset(app, 1);                          // 저음 강조
        Eq.setOn(app, true);
        MainActivity.prefs(app).edit().putBoolean(BitPerfect.PREF_CROSSFEED, true).putBoolean(BitPerfect.PREF_REPLAYGAIN, true)
                .putInt(BitPerfect.PREF_BALANCE, -20).commit();
        JSONObject cfg = SoundFx.webConfig(app);
        JSONObject e = cfg.getJSONObject("eq");
        assertTrue(e.getBoolean("on"));
        assertEquals(6.0, e.getJSONArray("gains").getDouble(0), 1e-6);
        assertTrue(e.getBoolean("boost"));
        assertEquals(Math.sqrt(31 * 62.0), e.getJSONArray("cuts").getDouble(0), 0.01);
        assertTrue(cfg.getBoolean("xfeed"));
        assertTrue(cfg.getBoolean("norm"));
        assertEquals(-0.2, cfg.getDouble("pan"), 1e-9);
    }

    @Test public void badgeShowsThePresetOrOriginal() {
        assertEquals("원음", NowPlaying.soundLabel(app));
        Tone.setProfile(app, 1);
        MainActivity.prefs(app).edit().putBoolean(Tone.PREF_ON, true).commit();
        assertEquals("스튜디오", NowPlaying.soundLabel(app));
        Tone.setParam(app, Tone.PREF_BASS, 80);       // a slider moved: one's own setting
        assertEquals("내 설정", NowPlaying.soundLabel(app));
        MainActivity.prefs(app).edit().putBoolean(Tone.PREF_ON, false).commit();
        Eq.setPreset(app, 4);
        Eq.setOn(app, true);
        assertEquals("록", NowPlaying.soundLabel(app));
    }

    @Test public void equalizerAloneIsNotHiRes() {
        MainActivity.prefs(app).edit().putBoolean(Tone.PREF_ON, true).commit();
        AudioInfo.OutputSpec spec = new AudioInfo.OutputSpec();
        spec.bits = 16; spec.khz = 48f;
        assertEquals(AudioInfo.TIER_NONE, AudioInfo.hiResTier(app, spec));
    }
}
