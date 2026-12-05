// Checks app/src/main/res/raw/ytm_fx.js in a real Chromium: white noise through the chain (offline context),
// measured gain per frequency against what the app asked for. Run: node tests/fx/fx_test.js
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const FX = fs.readFileSync(path.join(__dirname, '../../app/src/main/res/raw/ytm_fx.js'), 'utf8');

async function measure(page, cfg, opts) {
  return page.evaluate(async ({ cfg, opts }) => {
    const sr = 48000, n = sr * 3;
    const ctx = new OfflineAudioContext(2, n, sr);
    const buf = ctx.createBuffer(2, n, sr);
    // a few pure tones at exactly the frequencies we read back (each with its own phase)
    const amp = (opts.amp || 0.02) / Math.sqrt(opts.freqs.length);
    const L = buf.getChannelData(0), R = buf.getChannelData(1);
    opts.freqs.forEach((f, j) => {
      const ph = j * 1.7;
      for (let i = 0; i < n; i++) {
        const v = amp * Math.sin(2 * Math.PI * f * i / sr + ph);
        L[i] += v; if (!opts.leftOnly) R[i] += v;
      }
    });
    const src = ctx.createBufferSource(); src.buffer = buf;
    const g = window.__prismFx.build(ctx, src, ctx.destination);
    window.__prismFx.loudDb = opts.loudDb === undefined ? null : opts.loudDb;
    g.update(cfg);
    src.start();
    const out = await ctx.startRendering();
    function power(data, f) {
      const N = 16384, off = sr; let re = 0, im = 0;
      for (let k = 0; k < N; k++) {
        const w = 0.5 - 0.5 * Math.cos(2 * Math.PI * k / (N - 1));
        const ph = 2 * Math.PI * f * k / sr;
        re += data[off + k] * w * Math.cos(ph); im -= data[off + k] * w * Math.sin(ph);
      }
      return re * re + im * im;
    }
    function bandDb(outCh, inCh, f) { return 10 * Math.log10(power(outCh, f) / power(inCh, f)); }
    const res = {};
    for (const f of opts.freqs) {
      res[f] = [bandDb(out.getChannelData(0), buf.getChannelData(0), f), bandDb(out.getChannelData(1), opts.leftOnly ? buf.getChannelData(0) : buf.getChannelData(1), f)];
    }
    return res;
  }, { cfg, opts });
}

module.exports = { measure, FX };
if (require.main === module) (async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage();
  await page.setContent('<html><body></body></html>');
  await page.addScriptTag({ content: FX });
  let fails = 0;
  const check = (name, got, want, tol) => {
    const ok = Math.abs(got - want) <= tol;
    if (!ok) fails++;
    console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}: ${got.toFixed(2)} dB (want ${want.toFixed(2)} ±${tol})`);
  };

  // 1) neutral: nothing changes
  let r = await measure(page, {}, { freqs: [60, 100, 150, 500, 3000, 7000, 12000] });
  for (const f in r) check(`neutral ${f} Hz`, r[f][0], 0, 0.1);

  // 2) tone curve: a step EQ like the app's 12 bands (Android DynamicsProcessing pre-EQ)
  const cuts = [45, 90, 180, 360, 700, 1400, 2800, 4800, 8000, 12000, 16000, 20000];
  const gains = [1.7, 1.2, 0.4, -1.0, -0.7, 0.3, 1.0, 1.2, 1.6, 2.2, 2.6, 2.4];
  // measure in the middle of each band (geometric centre between edges)
  const mids = [30, 64, 127, 254, 502, 990, 1980, 3700, 6200, 9800];
  r = await measure(page, { tone: { on: true, cuts, gains } }, { freqs: mids });
  mids.forEach((f, i) => check(`tone band ${i} @${f} Hz`, r[f][0], gains[i], 0.6));

  // 3) bypass (A/B hold) = untouched
  r = await measure(page, { bypass: true, tone: { on: true, cuts, gains }, mono: true }, { freqs: [64, 990, 9800] });
  for (const f in r) check(`bypass ${f} Hz`, r[f][0], 0, 0.1);

  // 4) 10-band EQ the same way
  const ecuts = [44, 88, 177, 354, 707, 1414, 2828, 5657, 11314, 20000];
  const egains = [6, 5, 4, 2, 0, 0, 0, 0, 0, 0];
  r = await measure(page, { eq: { on: true, cuts: ecuts, gains: egains, boost: true } }, { freqs: [31, 62, 125, 1000, 4000] });
  [[31, 6], [62, 5], [125, 4], [1000, 0], [4000, 0]].forEach(([f, g]) => check(`eq ${f} Hz`, r[f][0], g, 0.7));

  // 5) mono: only the left plays -> both sides get half
  r = await measure(page, { mono: true }, { freqs: [200, 2000], leftOnly: true });
  check('mono L', r[200][0], -6.02, 0.2); check('mono R', r[200][1], -6.02, 0.2);

  // 6) crossfeed: left only -> right gets a duller copy (bass much more than treble)
  r = await measure(page, { xfeed: true }, { freqs: [100, 8000], leftOnly: true });
  check('crossfeed direct L', r[100][0], 20 * Math.log10(0.82), 0.2);
  check('crossfeed bass into R', r[100][1], 20 * Math.log10(0.37), 1.0);
  if (!(r[8000][1] < r[100][1] - 15)) { fails++; console.log('FAIL crossfeed treble not dulled', r[8000][1]); } else console.log('ok   crossfeed treble dulled', r[8000][1].toFixed(1));

  // 7) dynamics at a quiet level (below threshold): only the band's post gain remains
  const mbc = [{ ratio: 1.2, thr: -22, post: 0.6 }, { ratio: 1.2, thr: -22, post: 0.6 }, { ratio: 1.4, thr: -22, post: 1.4 }, { ratio: 1.4, thr: -22, post: 1.4 }];
  r = await measure(page, { tone: { on: true, cuts, gains: new Array(12).fill(0), mbc } }, { freqs: [80, 600, 4000, 12000], amp: 0.001 });
  check('mbc low', r[80][0], 0.6, 0.35); check('mbc mid', r[600][0], 0.6, 0.35);
  check('mbc high', r[4000][0], 1.4, 0.35); check('mbc air', r[12000][0], 1.4, 0.35);
  // the compressor's own make-up gain is taken back out exactly (a lone compressor, quiet sine)
  const mk = await page.evaluate(async () => {
    const out = [];
    for (const [thr, knee, ratio] of [[-22, 6, 1.2], [-22, 6, 1.65], [-0.4, 0, 10], [-24, 30, 12]]) {
      const sr = 48000, n = sr; const ctx = new OfflineAudioContext(1, n, sr);
      const buf = ctx.createBuffer(1, n, sr); const d = buf.getChannelData(0);
      for (let i = 0; i < n; i++) d[i] = Math.sin(2 * Math.PI * 1000 * i / sr) * 0.0005;
      const s = ctx.createBufferSource(); s.buffer = buf; const c = ctx.createDynamicsCompressor();
      c.threshold.value = thr; c.knee.value = knee; c.ratio.value = ratio; s.connect(c); c.connect(ctx.destination); s.start();
      const o = (await ctx.startRendering()).getChannelData(0);
      let pi = 0, po = 0; for (let i = sr / 2; i < n; i++) { pi += d[i] * d[i]; po += o[i] * o[i]; }
      out.push([10 * Math.log10(po / pi), window.__prismFx.makeupDb(thr, knee, ratio)]);
    }
    return out;
  });
  mk.forEach(([got, est], i) => check(`compressor make-up ${i}`, est, got, 0.1));

  // 8) per-song level: a quiet song (-5 dB) is lifted by 5 dB
  r = await measure(page, { norm: true }, { freqs: [500], loudDb: -5 });
  check('level +5', r[500][0], 5, 0.3);
  r = await measure(page, { norm: true }, { freqs: [500], loudDb: 4 });
  check('level -4', r[500][0], -4, 0.3);

  // 9) width keeps the centre as it is
  r = await measure(page, { tone: { on: true, cuts, gains: new Array(12).fill(0), width: 1.3 } }, { freqs: [500] });
  check('width centre unchanged', r[500][0], 0, 0.2);

  // 10) the app hears the state again after a page change, and every level change
  const calls = await page.evaluate(() => {
    const log = [];
    window.PrismYtm = { onFx: s => log.push('fx:' + s), onLoud: (v, d, a) => log.push('loud:' + v + ':' + a), onLatency: ms => log.push('lat:' + ms) };
    const FX = window.__prismFx;
    FX.state = 'on';
    FX.resend();
    FX.loudVid = 'abc'; FX.loudDb = -3; FX.appliedLevel = 0;
    FX.sendLevel(false);
    FX.appliedLevel = 3; FX.sendLevel(false);      // per-song level switched on mid-song
    FX.sendLevel(false);                           // nothing new: nothing sent
    return log;
  });
  const want = ['fx:on', 'lat:0', 'loud:abc:0', 'loud:abc:3'];
  const okCalls = JSON.stringify(calls) === JSON.stringify(want);
  if (!okCalls) fails++;
  console.log(`${okCalls ? 'ok  ' : 'FAIL'} reports: ${JSON.stringify(calls)}`);

  await browser.close();
  console.log(fails ? `${fails} FAILED` : 'ALL OK');
  process.exit(fails ? 1 : 0);
})();
