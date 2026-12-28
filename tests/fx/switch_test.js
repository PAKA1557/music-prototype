// The page script while the player switches songs: the old song's position and length must not be reported as the new
// one's. Run after a build: node tests/fx/switch_test.js <folder with the compiled app classes>
const { execFileSync } = require('child_process');
const vm = require('vm');

const out = execFileSync('javap', ['-constants', '-private', '-cp', process.argv[2], 'com.oneuibook.prism.YouTubeMusic'], { maxBuffer: 1 << 26, stdio: ['ignore', 'pipe', 'ignore'] }).toString();
const line = out.split('\n').find(l => l.includes(' BRIDGE_JS = '));
const js = JSON.parse(line.slice(line.indexOf('= ') + 2).replace(/;\s*$/, '').replace(/\\'/g, "'"));

let now = 1e6, last = null, ended = 0;
let S = { vid: 'OLDvideo001', pDur: 260, vDur: 260, ct: 180, st: 1 };
const v = { get currentTime() { return S.ct; }, set currentTime(x) {}, get duration() { return S.vDur; }, paused: false, ended: false, readyState: 4,
  muted: false, volume: 1, addEventListener() {}, play() { return Promise.resolve(); }, pause() {}, removeAttribute() {}, setAttribute() {} };
const p = { classList: { contains: () => false }, getVideoData: () => ({ video_id: S.vid }), getPlayerState: () => S.st, getDuration: () => S.pDur,
  getCurrentTime: () => S.ct, loadVideoById() {}, playVideo() {}, pauseVideo() {}, setVolume() {}, unMute() {}, getPlaybackQuality: () => 'hd720', seekTo() {} };
const document = { getElementById: i => i === 'movie_player' ? p : null, querySelector: s => /video/.test(s) ? v : /player/.test(s) ? p : null,
  querySelectorAll: () => [], addEventListener() {}, hidden: false, visibilityState: 'visible', body: null };
class FakeDate extends Date { static now() { return now; } }
const w = { document, navigator: {}, location: { pathname: '/watch' }, setInterval() {}, setTimeout() {}, clearTimeout() {}, Date: FakeDate, addEventListener() {},
  HTMLMediaElement: function () {}, Event: function () {},
  PrismYtm: { onStateAt(g, playing, st, pos, dur, ad, rem, skip, hidden, wall) { last = [g, pos, dur, wall > 0]; }, onLog() {}, onEnded() { ended++; }, onPlayError() {} } };
w.window = w;
vm.createContext(w);
vm.runInContext(js, w);

let bad = 0;
function check(name, want) {
  last = null;
  w.__prismTick();
  const ok = JSON.stringify(last) === JSON.stringify(want);
  if (!ok) bad++;
  console.log((ok ? 'ok    ' : 'WRONG ') + name + ': ' + JSON.stringify(last) + (ok ? '' : ' instead of ' + JSON.stringify(want)));
}
w.__prismLoad('NEWvideo002', 0, 7);
check('still the old song', [7, -1, 0, false]);
now += 500; S = { ...S, vid: 'NEWvideo002', pDur: 0, st: 3 };
check('new song, no length yet', [7, -1, 0, false]);
now += 500; S = { vid: 'NEWvideo002', pDur: 200, vDur: 200, ct: 0.6, st: 1 };
check('new song', [7, 600, 200000, true]);
w.__prismLoad('ASKvideo003', 0, 8);
now += 4000; S = { vid: 'GOTvideo004', pDur: 180, vDur: 180, ct: 4, st: 1 };
check('YouTube plays another version for good', [8, 4000, 180000, true]);
if (ended) { bad++; console.log('WRONG ended ' + ended); }
process.exit(bad ? 1 : 0);
