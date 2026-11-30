package com.oneuibook.prism;

import static org.junit.Assert.*;

import android.content.Context;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;

/** The listening log: what counts as a play, a skip, a full listen, and backups that never double up. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ListenTest {
    static final class FakeClock extends Listen.Clock {
        long now = 1_780_000_000_000L, el = 1_000_000L;
        @Override long now() { return now; }
        @Override long elapsed() { return el; }
        void advance(long ms) { now += ms; el += ms; }
    }

    Context app;
    FakeClock clock;
    boolean audible;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        clock = new FakeClock();
        Listen.clock = clock;
        Listen.audible = () -> audible;
        Listen.clearForTest(app);
        Player.repeat = "off";
        Player.shuffle = false;
    }

    static Player.Track track(String id, long dur) {
        Player.Track t = new Player.Track();
        t.id = "ytm:" + id; t.uri = "ytm:track:" + id; t.name = "Song " + id; t.artist = "Artist " + id; t.album = "Album"; t.duration = dur;
        return t;
    }

    /** Plays {@code t} audibly for {@code ms}, ticking every 2 s like the app does. */
    void listen(Player.Track t, long ms) {
        Player.track = t;
        Listen.onStart(app, t, 0);
        audible = true;
        Listen.tick();
        for (long done = 0; done < ms; done += 2000) { clock.advance(Math.min(2000, ms - done)); Listen.tick(); }
    }

    @Test public void playSkipAndFullListenAreToldApart() {
        Player.Track a = track("a", 200_000), b = track("b", 200_000), c = track("c", 200_000);
        listen(a, 10_000);                 // 10 s then Next: a skip
        Listen.willEnd(Listen.NEXT);
        listen(b, 185_000);                // 92 % then ends by itself
        Listen.willEnd(Listen.END);
        listen(c, 40_000);                 // 40 s then Next: a play, not a skip
        Listen.willEnd(Listen.NEXT);
        Player.track = null;
        Listen.tick();
        List<Listen.Event> ev = Listen.events(false);
        assertEquals(3, ev.size());
        assertTrue(ev.get(0).skipped());
        assertFalse(ev.get(0).counted());
        assertTrue(ev.get(1).counted());
        assertTrue(ev.get(1).completed());
        assertEquals(Listen.END, ev.get(1).end);
        assertTrue(ev.get(2).counted());
        assertFalse(ev.get(2).skipped());
        assertEquals(40_000, ev.get(2).ms);
    }

    @Test public void loadingPausedAndSeekingDoNotCount() {
        Player.Track a = track("a", 200_000);
        Player.track = a;
        Listen.onStart(app, a, 0);
        audible = false;                   // still loading
        Listen.tick();
        clock.advance(8_000);
        Listen.tick();
        audible = true;
        Listen.tick();
        listen0(a, 20_000);
        // seek to the end and let it end: still only 20 s heard
        Listen.willEnd(Listen.END);
        Player.track = null;
        Listen.tick();
        Listen.Event e = Listen.events(false).get(0);
        assertEquals(20_000, e.ms);
        assertFalse(e.completed());
        assertFalse(e.counted());          // under 30 s and under half
        assertFalse(e.skipped());          // not left with Next
    }

    @Test public void resumingTheSameSongContinuesTheRecord() {
        Player.Track a = track("a", 200_000);
        listen(a, 20_000);
        Listen.onStart(app, a, 20_000);    // reopened at its position
        listen0(a, 20_000);
        Player.track = null;
        Listen.tick();
        List<Listen.Event> ev = Listen.events(false);
        assertEquals(1, ev.size());
        assertEquals(40_000, ev.get(0).ms);
    }

    void listen0(Player.Track t, long ms) {
        for (long done = 0; done < ms; done += 2000) { clock.advance(2000); Listen.tick(); }
    }

    @Test public void killedAppKeepsWhatWasHeard() {
        Player.Track a = track("a", 200_000);
        listen(a, 34_000);                 // saved every 15 s
        Listen.resetForTest();             // process dies
        List<Listen.Event> ev = Listen.events(false);
        assertEquals(1, ev.size());
        assertEquals(Listen.CLOSED, ev.get(0).end);
        assertTrue(ev.get(0).ms >= 30_000);
    }

    @Test public void restoringTheSameBackupTwiceAddsNothing() throws Exception {
        listen(track("a", 200_000), 60_000);
        Listen.willEnd(Listen.NEXT);
        listen(track("b", 200_000), 60_000);
        Player.track = null;
        Listen.tick();
        JSONObject backup = new JSONObject(Listen.exportAll(app).toString());
        Listen.clearForTest(app);
        assertEquals(2, Listen.importAll(app, backup));
        assertEquals(0, Listen.importAll(app, backup));
        List<Listen.Event> ev = Listen.events(false);
        assertEquals(2, ev.size());
        assertEquals(120_000, ev.get(0).ms + ev.get(1).ms);
        assertEquals("Song a", Listen.songs().get("ytm:a").name);
    }
}
