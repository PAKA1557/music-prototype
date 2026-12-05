package com.oneuibook.prism;

import android.app.Application;
import android.os.SystemClock;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class PlaybackStabilityTest {

    private Application app;

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
        YouTubeMusic.app = app;
        YouTubeMusic.testFixtures = q -> Collections.emptyList();
        YouTubeMusic.testExternalAudioActive = false;
        PlaybackLog.init(app);
        PlaybackLog.clear(app);
        Player.repeat = "off";
        Player.shuffle = false;
    }

    @After
    public void tearDown() {
        YouTubeMusic.testExternalAudioActive = false;
        YouTubeMusic.testFixtures = null;
        YouTubeMusic.stopForOther();
        YouTubeMusic.stopWeb();
    }

    private int startSampleTrack() {
        Player.Track t1 = YouTubeMusic.buildItem("kJQP7kiw5Fk", "Despacito", "Luis Fonsi", "", "", 282000L).track;
        Player.Track t2 = YouTubeMusic.buildItem("7wtfhZwyrcc", "Believer", "Imagine Dragons", "", "", 204000L).track;
        YouTubeMusic.play(Arrays.asList(t1, t2), 0, "YouTube Music");
        return YouTubeMusic.playGen;
    }

    @Test
    public void bufferingMidSongDoesNotKillPlayback() {
        int gen = startSampleTrack();
        // Track starts playing normally at 45s
        YouTubeMusic.handleWebState(gen, true, 1, 45000L, 282000L, false, 0, false, false);
        assertTrue(Player.playing);
        assertTrue(YouTubeMusic.audioStarted());

        // Network stall puts YouTube player into pState=3 (BUFFERING) with isPlaying=false
        for (int i = 0; i < 10; i++) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(1000));
            YouTubeMusic.handleWebState(gen, false, 3, 45000L, 282000L, false, 0, false, true);
            assertTrue("Player.playing must remain true during buffering tick " + i, Player.playing);
        }

        // Playback resumes smoothly
        ShadowSystemClock.advanceBy(Duration.ofMillis(1000));
        YouTubeMusic.handleWebState(gen, true, 1, 46500L, 282000L, false, 0, false, true);
        assertTrue(Player.playing);
        assertEquals(46500L, Player.progress);
        assertTrue(PlaybackLog.report(app).contains("buffering"));
    }

    @Test
    public void spuriousBackgroundPauseRetriesThenRecovers() {
        int gen = startSampleTrack();
        YouTubeMusic.handleWebState(gen, true, 1, 30000L, 282000L, false, 0, false, false);
        assertTrue(Player.playing);

        // First two unexpected pauses in background must NOT drop Player.playing
        ShadowSystemClock.advanceBy(Duration.ofMillis(2000));
        YouTubeMusic.handleWebState(gen, false, 2, 30000L, 282000L, false, 0, false, true);
        assertTrue("1st unexpected pause keeps playing for auto-resume", Player.playing);

        ShadowSystemClock.advanceBy(Duration.ofMillis(1600));
        YouTubeMusic.handleWebState(gen, false, 2, 30000L, 282000L, false, 0, false, true);
        assertTrue("2nd unexpected pause keeps playing for auto-resume", Player.playing);

        // Auto-resume succeeds
        ShadowSystemClock.advanceBy(Duration.ofMillis(1000));
        YouTubeMusic.handleWebState(gen, true, 1, 31500L, 282000L, false, 0, false, true);
        assertTrue(Player.playing);
        assertTrue(PlaybackLog.report(app).contains("auto-resume succeeded"));
    }

    @Test
    public void persistentPauseEventuallyStopsCleanly() {
        int gen = startSampleTrack();
        YouTubeMusic.handleWebState(gen, true, 1, 30000L, 282000L, false, 0, false, false);
        assertTrue(Player.playing);

        // 3 bounded auto-resume retries, then 4th stops cleanly (no WebView reload when web==null)
        for (int i = 1; i <= 3; i++) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(1600));
            YouTubeMusic.handleWebState(gen, false, 2, 30000L, 282000L, false, 0, false, true);
            assertTrue("retry #" + i + " keeps playing", Player.playing);
        }
        ShadowSystemClock.advanceBy(Duration.ofMillis(1600));
        YouTubeMusic.handleWebState(gen, false, 2, 30000L, 282000L, false, 0, false, true);
        assertFalse("after retries exhausted, stops cleanly", Player.playing);
    }

    @Test
    public void externalAudioInterruptYieldsImmediately() {
        int gen = startSampleTrack();
        YouTubeMusic.handleWebState(gen, true, 1, 50000L, 282000L, false, 0, false, false);
        assertTrue(Player.playing);

        YouTubeMusic.testExternalAudioActive = true;
        ShadowSystemClock.advanceBy(Duration.ofMillis(1000));
        YouTubeMusic.handleWebState(gen, false, 2, 50000L, 282000L, false, 0, false, true);
        assertFalse("external audio/call must yield pause immediately", Player.playing);
        assertTrue(PlaybackLog.report(app).contains("external audio interrupt"));
    }

    @Test
    public void noisyPauseAndUserPauseSuppressStaleTicks() {
        int gen = startSampleTrack();
        YouTubeMusic.handleWebState(gen, true, 1, 60000L, 282000L, false, 0, false, false);
        assertTrue(Player.playing);

        // Headphones unplugged
        YouTubeMusic.pauseFromSystem("noisy");
        assertFalse(Player.playing);

        // Stale playing=true tick arriving 300ms later must NOT flip back to playing
        ShadowSystemClock.advanceBy(Duration.ofMillis(300));
        YouTubeMusic.handleWebState(gen, true, 1, 60300L, 282000L, false, 0, false, false);
        assertFalse("stale playing tick right after pause ignored", Player.playing);
        assertTrue(PlaybackLog.report(app).contains("system pause: noisy"));
    }

    @Test
    public void initialLoadGraceWindowSurvivesPast12Seconds() {
        int gen = startSampleTrack();
        // Still loading at 15s (e.g. during 12s safety reload): must NOT kill wantPlaying
        ShadowSystemClock.advanceBy(Duration.ofMillis(15000));
        YouTubeMusic.handleWebState(gen, false, -1, 0L, 282000L, false, 0, false, true);
        assertTrue("must stay playing during 12s safety reload grace window", Player.playing);
    }

    @Test
    public void playbackLogReportFormatAndClear() {
        startSampleTrack();
        PlaybackLog.add("TEST", "sample event");
        String report = PlaybackLog.report(app);
        assertTrue(report.contains("NowAndThen " + MainActivity.VERSION));
        assertTrue(report.contains("ytm: want=true"));
        assertTrue(report.contains("[TEST] sample event"));

        PlaybackLog.clear(app);
        assertEquals(0, PlaybackLog.size());
    }
}
