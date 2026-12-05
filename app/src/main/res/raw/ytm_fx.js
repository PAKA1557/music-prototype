/*
 * NowAndThen: sound processing inside the YouTube player (Web Audio), so the app's equalizer reaches only this
 * app's playback and never the phone's other sounds.
 *
 *   video -> [mono / crossfeed] -> [tone curve] -> [10-band EQ] -> [4-band dynamics] -> [width] -> [balance]
 *         -> [per-song level] -> [limiter] -> speakers
 *
 * The app sends one plain config (all gains already worked out) with window.__prismFx.set(cfg); every stage at
 * its neutral setting passes the sound through unchanged. The graph is only wired to the <video> once something
 * is asked for, and never to a protected (DRM) stream, which Web Audio would turn silent.
 */
(function () {
  if (window.__prismFx) return;
  var FX = window.__prismFx = { cfg: null, graph: null, ctx: null, state: '', loudDb: null };

  function db(v) { return Math.pow(10, v / 20); }

  /** Step equalizer as a chain of high shelves: band i holds gains[i] up to cuts[i] (Android DynamicsProcessing style). */
  function stepEq(ctx, n) {
    var base = ctx.createGain(), shelves = [], last = base;
    for (var i = 0; i < n - 1; i++) {
      var s = ctx.createBiquadFilter();
      s.type = 'highshelf'; s.gain.value = 0; s.frequency.value = 1000;
      last.connect(s); last = s; shelves.push(s);
    }
    return {
      input: base, output: last,
      set: function (on, cuts, gains) {
        var g = (on && gains) ? gains : null;
        base.gain.value = g ? db(g[0]) : 1;
        for (var i = 0; i < shelves.length; i++) {
          shelves[i].frequency.value = cuts ? cuts[i] : 1000;
          shelves[i].gain.value = g ? (g[i + 1] - g[i]) : 0;
        }
      }
    };
  }

  /** Linkwitz-Riley (24 dB/oct) split: two cascaded Butterworth sections (Web Audio takes lowpass / highpass Q in dB). */
  var BUTTERWORTH_Q_DB = 20 * Math.log10(Math.SQRT1_2);
  function lr(ctx, type, f) {
    var a = ctx.createBiquadFilter(), b = ctx.createBiquadFilter();
    a.type = b.type = type; a.frequency.value = b.frequency.value = f; a.Q.value = b.Q.value = BUTTERWORTH_Q_DB;
    a.connect(b);
    return { input: a, output: b };
  }

  /**
   * Chromium's DynamicsCompressor adds a fixed make-up gain, (1 / gain at full scale)^0.6, worked out from its knee
   * curve. Same maths here (Blink DynamicsCompressorKernel), so it can be taken back out exactly.
   */
  function makeupDb(thrDb, kneeDb, ratio) {
    if (ratio <= 1) return 0;
    var lt = db(thrDb), kneeThrDb = thrDb + kneeDb, kneeThr = db(kneeThrDb), slope = 1 / ratio;
    function knee(x, k) { return x < lt ? x : lt + (1 - Math.exp(-k * (x - lt))) / k; }
    function lin2db(x) { return 20 * Math.log10(x); }
    function slopeAt(x, k) {
      if (x < lt) return 1;
      var x2 = x * 1.001;
      return (lin2db(knee(x2, k)) - lin2db(knee(x, k))) / (lin2db(x2) - lin2db(x));
    }
    var minK = 0.1, maxK = 10000, k = 5;
    for (var i = 0; i < 15; i++) {
      if (slopeAt(kneeThr, k) < slope) maxK = k; else minK = k;
      k = Math.sqrt(minK * maxK);
    }
    var yKneeDb = lin2db(knee(kneeThr, k));
    var full = 1 < kneeThr ? knee(1, k) : db(yKneeDb + slope * (0 - kneeThrDb));
    return 0.6 * -lin2db(full);
  }
  FX.makeupDb = makeupDb;

  /** Second-order all-pass with the phase of one Linkwitz-Riley crossover (keeps the bands lined up when summed). */
  function allpass(ctx, f) {
    var a = ctx.createBiquadFilter();
    a.type = 'allpass'; a.frequency.value = f; a.Q.value = Math.SQRT1_2;
    return a;
  }

  /** 4 bands (180 / 1600 / 7500 Hz), each with its own compressor and gain, summed back. */
  function multiband(ctx) {
    var input = ctx.createGain(), sum = ctx.createGain();
    var cuts = [180, 1600, 7500], bands = [];
    var rest = input;
    for (var i = 0; i < 4; i++) {
      var src;
      if (i < 3) {
        var lo = lr(ctx, 'lowpass', cuts[i]), hi = lr(ctx, 'highpass', cuts[i]);
        rest.connect(lo.input); rest.connect(hi.input);
        src = lo.output; rest = hi.output;
        // this band misses the later crossovers' phase turn: add it so the sum stays flat
        for (var j = i + 1; j < 3; j++) { var ap = allpass(ctx, cuts[j]); src.connect(ap); src = ap; }
      } else src = rest;
      var comp = ctx.createDynamicsCompressor(), gain = ctx.createGain();
      comp.threshold.value = 0; comp.ratio.value = 1; comp.knee.value = 6;
      comp.attack.value = 0.0025; comp.release.value = 0.055;
      src.connect(comp); comp.connect(gain); gain.connect(sum);
      bands.push({ comp: comp, gain: gain });
    }
    return {
      input: input, output: sum,
      set: function (on, cfg) {
        for (var i = 0; i < 4; i++) {
          var b = bands[i], c = on && cfg ? cfg[i] : null;
          var ratio = c ? Math.max(1, c.ratio) : 1, thr = c ? c.thr : 0, post = c ? c.post : 0;
          b.comp.ratio.value = ratio; b.comp.threshold.value = thr;
          b.gain.gain.value = db(post - makeupDb(thr, 6, ratio));
        }
      }
    };
  }

  /** 2x2 channel matrix: [l, r] -> [ll*l + rl*r, lr*l + rr*r], with an optional delayed low-passed cross path. */
  function matrix(ctx, withCross) {
    var split = ctx.createChannelSplitter(2), merge = ctx.createChannelMerger(2);
    var ll = ctx.createGain(), rr = ctx.createGain(), lr_ = ctx.createGain(), rl = ctx.createGain();
    split.connect(ll, 0); ll.connect(merge, 0, 0);
    split.connect(rr, 1); rr.connect(merge, 0, 1);
    split.connect(lr_, 0); lr_.connect(merge, 0, 1);
    split.connect(rl, 1); rl.connect(merge, 0, 0);
    var m = { input: split, output: merge, ll: ll, rr: rr, lr: lr_, rl: rl };
    if (withCross) {
      // crossfeed: the other ear hears each side ~0.3 ms later and duller, like speakers in a room
      ['xl', 'xr'].forEach(function (k, i) {
        var d = ctx.createDelay(0.01), f = ctx.createBiquadFilter(), g = ctx.createGain();
        d.delayTime.value = 0.0003; f.type = 'lowpass'; f.frequency.value = 700; f.Q.value = 20 * Math.log10(0.5); g.gain.value = 0;
        split.connect(d, i); d.connect(f); f.connect(g); g.connect(merge, 0, 1 - i);
        m[k] = g;
      });
    }
    m.set = function (a, b, cross) {
      ll.gain.value = rr.gain.value = a; lr_.gain.value = rl.gain.value = b;
      if (m.xl) m.xl.gain.value = m.xr.gain.value = cross || 0;
    };
    m.set(1, 0, 0);
    return m;
  }

  /** Builds the whole chain between input and output (also used by the tests with an offline context). */
  FX.build = function (ctx, input, output) {
    var g = {};
    g.chan = matrix(ctx, true);
    g.tone = stepEq(ctx, 12);
    g.eq = stepEq(ctx, 10);
    g.mbc = multiband(ctx);
    g.width = matrix(ctx, false);
    g.pan = ctx.createStereoPanner();
    g.level = ctx.createGain();
    g.lim = ctx.createDynamicsCompressor();
    g.lim.threshold.value = 0; g.lim.ratio.value = 1; g.lim.knee.value = 0; g.lim.attack.value = 0.001; g.lim.release.value = 0.045;
    g.limGain = ctx.createGain();
    input.connect(g.chan.input);
    g.chan.output.connect(g.tone.input);
    g.tone.output.connect(g.eq.input);
    g.eq.output.connect(g.mbc.input);
    g.mbc.output.connect(g.width.input);
    g.width.output.connect(g.pan);
    g.pan.connect(g.level);
    g.level.connect(g.lim);
    g.lim.connect(g.limGain);
    g.limGain.connect(output);
    g.update = function (c) {
      c = c || {};
      var by = !!c.bypass;
      // channels: mono wins over crossfeed
      if (!by && c.mono) g.chan.set(0.5, 0.5, 0);
      else if (!by && c.xfeed) g.chan.set(0.82, 0, 0.37);
      else g.chan.set(1, 0, 0);
      var t = c.tone || {};
      g.tone.set(!by && t.on, t.cuts, t.gains);
      g.mbc.set(!by && t.on && t.mbc, t.mbc);
      var w = (!by && t.on && t.width) ? t.width : 1;
      g.width.set((1 + w) / 2, (1 - w) / 2, 0);
      var e = c.eq || {};
      g.eq.set(!by && e.on, e.cuts, e.gains);
      g.pan.pan.value = Math.max(-1, Math.min(1, c.pan || 0));
      var lv = (!by && c.norm && typeof FX.loudDb === 'number') ? Math.max(-12, Math.min(6, -FX.loudDb)) : 0;
      g.level.gain.value = db(lv);
      FX.appliedLevel = lv;
      FX.sendLevel(false);
      var limOn = !by && ((t.on && t.lim) || lv > 0 || (e.on && e.boost));
      g.lim.ratio.value = limOn ? 10 : 1;
      g.lim.threshold.value = limOn ? -0.4 : 0;
      g.limGain.gain.value = limOn ? db(-makeupDb(-0.4, 0, 10)) : 1;
    };
    return g;
  };

  /** Anything other than plain pass-through asked for? */
  function wanted(c) {
    return !!(c && ((c.tone && c.tone.on) || (c.eq && c.eq.on) || c.mono || c.xfeed || c.norm || Math.abs(c.pan || 0) > 0.01));
  }

  function report(s) {
    if (FX.state === s) return;
    FX.state = s;
    try { PrismYtm.onFx(s); } catch (e) {}
  }

  /** Tells the app this song's loudness and the level change in use, whenever either changes. */
  FX.sendLevel = function (force) {
    if (!FX.loudVid) return;
    var lv = FX.appliedLevel || 0;
    if (!force && FX.sentVid === FX.loudVid && FX.sentLevel === lv) return;
    FX.sentVid = FX.loudVid; FX.sentLevel = lv;
    try { PrismYtm.onLoud(FX.loudVid, FX.loudDb, lv); } catch (e) {}
  };

  /** How much later than the player's clock the sound is heard because of this chain (ms). */
  function latencyMs() {
    if (!FX.ctx || !FX.graph) return 0;
    return Math.round(((FX.ctx.baseLatency || 0) + (FX.ctx.outputLatency || 0)) * 1000);
  }
  function sendLatency(force) {
    var l = latencyMs();
    if (!force && FX.sentLat !== undefined && Math.abs(l - FX.sentLat) < 10) return;
    FX.sentLat = l;
    try { PrismYtm.onLatency(l); } catch (e) {}
  }

  /** The page was reloaded or the app re-attached: say everything again. */
  FX.resend = function () {
    var s = FX.state; FX.state = null; report(s || '');
    FX.sendLevel(true);
    sendLatency(true);
  };

  /** Hooks the chain onto the YouTube <video> (once per element). */
  FX.wire = function (v) {
    if (!v) return false;
    if (v.__prismFxWired) return true;
    if (v.mediaKeys) { report('drm'); return false; }
    var AC = window.AudioContext || window.webkitAudioContext;
    if (!AC) { report('none'); return false; }
    try {
      var ctx = FX.ctx || new AC({ latencyHint: 'playback' });
      var src = ctx.createMediaElementSource(v);
      FX.ctx = ctx;
      FX.graph = FX.build(ctx, src, ctx.destination);
      v.__prismFxWired = true;
      if (!ctx.__prismStateHooked) {
        ctx.__prismStateHooked = true;
        ctx.onstatechange = function () {
          try {
            if (ctx.state !== 'running' && (window.__prismWantPlay || (v && !v.paused))) {
              try { PrismYtm.onLog('fx_ctx_' + ctx.state); } catch (e) {}
              ctx.resume().catch(function () {});
            }
          } catch (e) {}
        };
      }
      // a new song's data arrives with playback: read its loudness right away instead of on the next tick
      v.addEventListener('playing', function () { try { FX.tick(); } catch (e) {} });
      v.addEventListener('loadeddata', function () { try { FX.tick(); } catch (e) {} });
      FX.graph.update(FX.cfg);
      if (ctx.state !== 'running') ctx.resume();
      report('on');
      return true;
    } catch (e) {
      report('fail');
      return false;
    }
  };

  FX.set = function (cfg) {
    FX.cfg = cfg;
    if (FX.graph) FX.graph.update(cfg);
    else if (wanted(cfg)) FX.tick();
  };

  /** The song's loudness from YouTube's own player data (dB against YouTube's reference level), or null. */
  FX.readLoudness = function (p, vid) {
    try {
      var r = p && p.getPlayerResponse && p.getPlayerResponse();
      var a = r && r.playerConfig && r.playerConfig.audioConfig;
      if (a && typeof a.loudnessDb === 'number' && (!vid || !r.videoDetails || r.videoDetails.videoId === vid)) return a.loudnessDb;
    } catch (e) {}
    try {
      var y = window.ytInitialPlayerResponse;
      var b = y && y.playerConfig && y.playerConfig.audioConfig;
      if (b && typeof b.loudnessDb === 'number' && y.videoDetails && y.videoDetails.videoId === vid) return b.loudnessDb;
    } catch (e) {}
    return null;
  };

  /** Called twice a second by the bridge: wire when needed, keep the context running, follow the song's loudness. */
  FX.tick = function (p, v, vid, ad) {
    v = v || document.querySelector('video.html5-main-video') || document.querySelector('video');
    p = p || document.getElementById('movie_player');
    if (vid === undefined) {
      try { vid = (p && p.getVideoData && p.getVideoData() && p.getVideoData().video_id) || ''; } catch (e) { vid = ''; }
      ad = !!(p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting')));
    }
    if (!FX.graph && wanted(FX.cfg)) FX.wire(v);
    if (FX.ctx && FX.ctx.state !== 'running' && (window.__prismWantPlay || (v && !v.paused))) {
      try { FX.ctx.resume().catch(function () {}); } catch (e) {}
    }
    if (vid && vid !== FX.loudVid && !ad) {
      var l = FX.readLoudness(p, vid);
      if (l !== null) {
        FX.loudVid = vid; FX.loudDb = l;
        if (FX.graph) FX.graph.update(FX.cfg);
        else FX.sendLevel(false);
      }
    }
    sendLatency(false);
    // our own level replaces YouTube's: keep the element at the app's volume while it is on
    if (FX.cfg && FX.cfg.norm && v && !ad && typeof window.__prismVol === 'number') {
      var want = Math.max(0, Math.min(1, window.__prismVol / 100));
      if (Math.abs(v.volume - want) > 0.01) try { v.volume = want; } catch (e) {}
    }
  };
})();
